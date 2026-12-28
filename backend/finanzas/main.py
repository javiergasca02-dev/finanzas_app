"""Orquestador. Se ejecuta cada ~15 min en GitHub Actions.

Uso: python -m finanzas.main --config config.enc.json --state state.enc.json --out out/
Lee la configuración cifrada que sube la app, actualiza análisis y noticias, y
escribe latest.enc.json (lo lee el móvil) y state.enc.json (memoria entre ejecuciones).
"""
from __future__ import annotations

import argparse
import hashlib
import json
import logging
import os
import re
import sys
import time
import traceback
from concurrent.futures import ThreadPoolExecutor
from datetime import datetime, timedelta, timezone
from pathlib import Path
from zoneinfo import ZoneInfo

from . import agenda, analysts
from . import funds as fundsmod
from . import market, news, technical
from .crypto import decrypt_json, encrypt_json
from .llm import PROVIDERS, LLMChain, LLMUnavailable
from .recommend import signal

log = logging.getLogger("main")
MAD = ZoneInfo("Europe/Madrid")
NY = ZoneInfo("America/New_York")

DEFAULT_GENERAL = [
    "stock market today Wall Street",
    "Federal Reserve interest rates",
    "Trump tariffs markets",
    "Bolsa hoy Ibex Wall Street",
]

ENTORNO_SYSTEM = (
    "Eres analista sectorial. Para una empresa cotizada describes su entorno económico: quién le compra, quién le "
    "suministra, materias primas críticas, competidores, reguladores y figuras públicas cuyas decisiones o "
    "declaraciones pueden moverla. Usa nombres concretos que aparezcan en titulares (en inglés si son empresas de EE. UU.)."
)


def now_mad() -> datetime:
    return datetime.now(MAD)


def us_market_open() -> bool:
    n = datetime.now(NY)
    if n.weekday() >= 5:
        return False
    return (n.hour, n.minute) >= (9, 30) and n.hour < 16


def us_extended() -> bool:
    n = datetime.now(NY)
    return n.weekday() < 5 and 4 <= n.hour < 20


def _hash(obj) -> str:
    return hashlib.sha1(json.dumps(obj, sort_keys=True, default=str).encode()).hexdigest()[:12]


# ------------------------------------------------------------------ entorno
def get_entorno(stock: dict, state: dict, llm: LLMChain) -> dict:
    sym = stock["symbol"]
    cache = state.setdefault("entorno", {})
    c = cache.get(sym)
    base = c["data"] if c and time.time() - c["ts"] < 30 * 86400 else None
    if base is None:
        user = (f"Empresa: {stock.get('name')} ({sym}). Devuelve JSON: "
                '{"clientes":[...], "proveedores":[...], "materias":[materias primas o insumos críticos], '
                '"competidores":[...], "reguladores":[organismos o leyes], "figuras":[personas públicas influyentes '
                '(políticos, altos cargos, banqueros centrales, CEOs clave)], "keywords":[3-6 temas que mueven la acción, en inglés], '
                '"resumen_es":"2 frases sobre de qué depende el negocio"}. Máximo 6 elementos por lista.')
        try:
            base, who = llm.chat_json(ENTORNO_SYSTEM, user, max_tokens=1200)
            if not isinstance(base, dict):
                raise LLMUnavailable("formato")
            base["generated_by"] = who
            cache[sym] = {"ts": time.time(), "data": base}
        except LLMUnavailable as e:
            log.warning("Entorno de %s sin IA: %s", sym, e)
            base = {}
    merged = dict(base)
    for k, v in (stock.get("entorno") or {}).items():  # lo que edites en la app manda
        if v:
            merged[k] = v
    merged["edited_by_user"] = bool(stock.get("entorno"))
    return merged


# ------------------------------------------------------------------ análisis por acción
def analyze_stock(stock: dict, state: dict) -> dict:
    sym = stock["symbol"]
    inf = market.info(sym)
    out: dict = {"symbol": sym, "name": stock.get("name") or inf.get("longName") or sym}
    fcache = state.setdefault("fund_cache", {})
    fc = fcache.get(sym)
    if not fc or fc.get("v") != 2 or time.time() - fc["ts"] > 6 * 3600:
        # si esta cotización no trae analistas, las cuentas y opiniones se toman de la cotización principal de la empresa
        src, src_inf = sym, inf
        if not market.has_analysts(inf) and inf.get("quoteType") != "ETF":
            links = state.setdefault("main_listing2", {})
            ln = links.get(sym)
            if not ln or time.time() - ln["ts"] > (30 if ln["to"] else 2) * 86400:
                ln = links[sym] = {"ts": time.time(), "to": market.main_listing(sym, stock.get("name") or inf.get("longName") or "")}
            if ln["to"]:
                src, src_inf = ln["to"], market.info(ln["to"])
        data = market.fundamentals(src, src_inf)
        data["ref_price"] = market.clean(src_inf.get("regularMarketPrice") or src_inf.get("currentPrice"))
        fc = {"ts": time.time(), "data": data, "analysts": analysts.fetch(src), "data_symbol": src, "v": 2}
        fcache[sym] = fc
    out["fundamentals"] = fc["data"]
    out["data_symbol"] = fc["data_symbol"]
    out["overnight"] = market.overnight(sym, inf)
    df = market.history(sym, period="2y", interval="1d")
    out["technical"] = technical.analyze(df)
    out["analysts"] = analysts.assess(fc["analysts"], fc["data"], fc["data"].get("ref_price") or (out["technical"] or {}).get("price"))
    out["scorecard"] = analysts.scorecard(fc["data"], out["technical"], out["analysts"])
    return out


def narrative(sym: str, a: dict, rel_news: list[dict], state: dict, llm: LLMChain, force: bool) -> dict | None:
    t = a.get("technical") or {}
    f = a.get("fundamentals") or {}
    s = a.get("signal") or {}
    rel_news = sorted(rel_news, key=lambda n: -n.get("score", 0))
    key_data = {
        "score": t.get("score"), "bias": t.get("bias"), "action": s.get("action"),
        "pats": [p["name"] for p in t.get("patterns", []) if p["status"] == "identificado"],
        "news": [n["id"] for n in rel_news[:5]], "day": now_mad().strftime("%Y-%m-%d" if a.get("role") == "cartera" else "%G-%V"),
        "move": round(((a.get("overnight") or {}).get("regular_change_pct") or 0) / 1.5),
    }
    h = _hash(key_data)
    cache = state.setdefault("analysis", {})
    c = cache.get(sym)
    if c and c["hash"] == h and not force:
        return c["data"]
    ctx = {
        "empresa": a.get("name"), "simbolo": sym,
        "fundamentales": {k: f.get(k) for k in ("pe", "forward_pe", "peg", "revenue_growth", "earnings_growth",
                                                 "profit_margin", "analyst_mean", "analyst_count", "target_mean",
                                                 "next_earnings", "pe_comment")},
        "tecnico": {"precio": t.get("price"), "sesgo": t.get("bias"), "puntuacion": t.get("score"),
                    "indicadores": t.get("indicators"),
                    "senales": [x["text"] for x in t.get("signals", [])],
                    "patrones": [{"n": p["name"], "por_que": p["why"]} for p in t.get("patterns", []) if p["status"] == "identificado"],
                    "soportes": [l["price"] for l in t.get("levels", []) if l["kind"] == "soporte"][:3],
                    "resistencias": [l["price"] for l in t.get("levels", []) if l["kind"] == "resistencia"][:3]},
        "analistas": {k: (a.get("analysts") or {}).get(k) for k in ("label", "score", "trust", "pros", "cons", "upside_pct")},
        "senal_modelo": {k: s.get(k) for k in ("action", "score", "confidence", "reasons", "risks", "deteriorating")},
        "noticias": [{"id": n["id"], "titular": n.get("summary_es") or n["title"], "impacto": n.get("impact"),
                      "verificacion": n.get("verification"), "por_que": n.get("why_es")} for n in rel_news[:6]],
        "fuera_de_horario": a.get("overnight"),
        "variacion_hoy_pct": (a.get("overnight") or {}).get("regular_change_pct"),
    }
    user = (
        "Con estos datos (no inventes otros), escribe un análisis para un inversor particular. Devuelve JSON: "
        '{"titular":"una frase", "resumen_simple":"2 frases sin ningún tecnicismo: cómo le va a la empresa y a la acción", '
        '"opinion_analistas":"2 frases: qué opinan los analistas, si es razonable y cuánto fiarse", "resumen_hoy":"una línea: cuánto se mueve hoy y por qué (la noticia o causa principal)", '
        '"situacion":"...", "grafico":"qué dice el análisis técnico y por qué", '
        '"fundamentales":"...", "noticias_entorno":"...", "riesgos":"...", "vigilar":["niveles o eventos concretos"], '
        '"consecuencias":"qué podría implicar lo de hoy a corto/medio plazo, con prudencia", '
        '"noticias_clave":["ids de las noticias más importantes, de más a menos"], '
        '"conclusion":"mantener/comprar/vender o esperar y por qué, con prudencia"}. '
        "Español claro, frases cortas, cifras concretas. Indica cuando algo es incierto.\n\n"
        + json.dumps(ctx, ensure_ascii=False, default=str)
    )
    try:
        data, who = llm.chat_json("Eres un analista financiero prudente e independiente.", user, max_tokens=1800)
        if not isinstance(data, dict):
            return c["data"] if c else None
        data["generated_by"] = who
        data["generated_at"] = datetime.now(timezone.utc).isoformat()
        cache[sym] = {"hash": h, "data": data}
        return data
    except LLMUnavailable as e:
        log.warning("Narrativa %s sin IA: %s", sym, e)
        return c["data"] if c else None


def fund_brief(f: dict, fund_news: list[dict], macro_news: list[dict], state: dict, llm: LLMChain) -> dict:
    """Resumen del día del fondo: titular, porqué, posibles consecuencias y noticias clave."""
    top = sorted(fund_news, key=lambda n: -n.get("score", 0))[:8]
    key = _hash([f.get("session_date"), round(f.get("estimated_change_pct") or 0, 1), f.get("nav_date"), [n["id"] for n in top[:5]]])
    cache = state.setdefault("fund_brief", {})
    fid = f["id"] or f["name"]
    c = cache.get(fid)
    if c and c["hash"] == key:
        return c["data"]
    movers = f["contributors_neg"][:4] + f["contributors_pos"][:4]
    ctx = {
        "fondo": f["name"], "indice": f.get("proxy"), "variacion_indice_pct": f.get("index_change_pct"),
        "efecto_divisa_pts": f.get("fx_effect_pts"), "estimacion_fondo_eur_pct": f.get("estimated_change_pct"),
        "empresas_que_mas_mueven": [{"empresa": m["name"], "simbolo": m["symbol"], "variacion_pct": m["return_pct"],
                                     "aporta_pts": m["contribution_pts"]} for m in movers],
        "sectores": f.get("sectors"),
        "noticias": [{"id": n["id"], "titular": n.get("summary_es") or n["title"], "empresas": n.get("tickers") or n.get("hints"),
                      "impacto": n.get("impact"), "verificacion": n.get("verification")} for n in top],
        "mercado": [n.get("summary_es") or n["title"] for n in macro_news[:6]],
    }
    user = ("Explica a un inversor español qué le ha pasado hoy a su fondo indexado. Usa solo estos datos. Devuelve JSON: "
            '{"titular":"una línea tipo \'El S&P 500 cae un 0,8%: NVIDIA (-3%) y Microsoft (-2%) lastran por ...\'", '
            '"porque":"3-5 frases: qué empresas y sectores lo mueven y por qué (según las noticias), y el efecto euro/dólar", '
            '"consecuencias":"2-3 frases: qué podría implicar a corto/medio plazo, con prudencia; si es un movimiento normal dilo", '
            '"vigilar":["2-4 cosas concretas"], "noticias_clave":["ids de las noticias que lo explican, de más a menos importante"]}\n'
            + json.dumps(ctx, ensure_ascii=False, default=str))
    try:
        data, who = llm.chat_json("Eres un analista de mercados claro, concreto y prudente.", user, max_tokens=1200)
        if not isinstance(data, dict) or not data.get("titular"):
            raise LLMUnavailable("formato")
        data["generated_by"] = who
    except LLMUnavailable:
        data = c["data"] if c else fallback_fund_brief(f, top)
        return data
    ids = {n["id"] for n in fund_news}
    data["noticias_clave"] = [i for i in (data.get("noticias_clave") or []) if i in ids] or [n["id"] for n in top[:3]]
    data["generated_at"] = datetime.now(timezone.utc).isoformat()
    cache[fid] = {"hash": key, "data": data}
    return data


def fallback_fund_brief(f: dict, top: list[dict]) -> dict:
    ch = f.get("estimated_change_pct")
    neg, pos = f["contributors_neg"][:2], f["contributors_pos"][:2]
    lead = neg if (ch or 0) < 0 else pos
    names = " y ".join(f"{m['name']} ({m['return_pct']:+.1f}%)" for m in lead if m.get("return_pct") is not None)
    verb = "cae" if (ch or 0) < 0 else "sube"
    tit = f"{f['name']} {verb} {abs(ch or 0):.2f}%" + (f": {'lastran' if (ch or 0) < 0 else 'empujan'} {names}" if names else "")
    fx = f.get("fx_effect_pts")
    porque = (f"El índice se mueve {f.get('index_change_pct') or 0:+.2f}%"
              + (f" y el cambio euro/dólar aporta {fx:+.2f} puntos." if fx is not None else "."))
    return {"titular": tit, "porque": porque, "consecuencias": "", "vigilar": [],
            "noticias_clave": [n["id"] for n in top[:3]], "generated_by": "plantilla"}


def morning_summary(out: dict, state: dict, llm: LLMChain) -> dict | None:
    today = now_mad().strftime("%Y-%m-%d")
    m = state.get("morning")
    h = now_mad().hour
    if m and m.get("date") == today:
        return m
    if not (6 <= h < 11) or now_mad().weekday() >= 5:
        return m
    over = []
    for sym, a in out["assets"].items():
        o = a.get("overnight") or {}
        over.append({"accion": a.get("name"), "post_pct": o.get("post_change_pct"), "pre_pct": o.get("pre_change_pct"),
                     "ultimo_dia_pct": o.get("regular_change_pct"),
                     "resultados_proximos": (a.get("fundamentals") or {}).get("next_earnings")})
    cutoff = datetime.now(timezone.utc) - timedelta(hours=14)
    night_news = [n for n in out["news"] if n.get("impact") in ("alto", "medio")
                  and datetime.fromisoformat(n["published"]) >= cutoff][:12]
    ctx = {"mercado": out["market"], "acciones": over,
           "noticias_noche": [{"t": n.get("summary_es") or n["title"], "tickers": n.get("tickers"),
                               "verif": n.get("verification"), "impacto": n.get("impact")} for n in night_news],
           "fondos": [{"n": f["name"], "est": f.get("estimated_change_pct")} for f in out["funds"].values()]}
    user = ("Prepara el resumen matinal (antes de la apertura) para un inversor español. JSON: "
            '{"titular":"...", "mercado":"qué ha pasado por la noche (futuros, Asia, divisa)", '
            '"cartera":[{"accion":"...","texto":"qué ha pasado y qué vigilar hoy"}], '
            '"agenda":["eventos de hoy: resultados, datos macro"], "atencion":["avisos importantes, rumores sin confirmar"]}\n'
            + json.dumps(ctx, ensure_ascii=False, default=str))
    try:
        data, who = llm.chat_json("Eres un analista que prepara briefings matinales concisos y prudentes.", user, max_tokens=1800)
        if not isinstance(data, dict):
            raise LLMUnavailable("formato")
        data["generated_by"] = who
    except LLMUnavailable:
        data = {"titular": "Resumen matinal (sin IA disponible)",
                "mercado": "; ".join(f"{x['name']} {x['change_pct']:+.2f}%" for x in out["market"] if x.get("change_pct") is not None),
                "cartera": [{"accion": o["accion"], "texto": f"Post-market {o['post_pct']}%, pre-market {o['pre_pct']}%"} for o in over],
                "agenda": [], "atencion": [], "generated_by": "plantilla"}
    data["date"] = today
    data["generated_at"] = datetime.now(timezone.utc).isoformat()
    state["morning"] = data
    return data


# ------------------------------------------------------------------ alertas
def build_alerts(out: dict, state: dict, cfg: dict) -> list[dict]:
    alerts = []
    roles = {s["symbol"]: s.get("role", "cartera") for s in cfg.get("stocks", []) if s.get("role") != "consulta"}
    for n in out["news"]:
        if n.get("impact") == "alto" and n.get("relation") != "ninguna" and set(n.get("tickers") or []) & set(roles):
            alerts.append({"id": f"news-{n['id']}", "level": "alta" if n.get("warning_es") is None else "aviso",
                           "title": ("⚠️ Sin confirmar: " if n.get("warning_es") else "📰 ") + ", ".join(n["tickers"]),
                           "body": n.get("summary_es") or n["title"], "ticker": n["tickers"][0]})
    prev = state.setdefault("prev_levels", {})
    for sym, a in out["assets"].items():
        t = a.get("technical")
        if not t or sym not in roles:  # las consultas puntuales no generan avisos
            continue
        price = t["price"]
        old = prev.get(sym)
        if old:
            for lv in old.get("sup", []):
                if old["price"] >= lv > price:
                    alerts.append({"id": f"lvl-{sym}-{lv:.2f}-{t['as_of']}", "level": "alta", "ticker": sym,
                                   "title": f"📉 {a['name']} pierde soporte", "body": f"Ha perforado {lv:.2f}."})
            for lv in old.get("res", []):
                if old["price"] <= lv < price:
                    alerts.append({"id": f"lvl-{sym}-{lv:.2f}-{t['as_of']}", "level": "alta", "ticker": sym,
                                   "title": f"📈 {a['name']} supera resistencia", "body": f"Ha superado {lv:.2f}."})
        prev[sym] = {"price": price,
                     "sup": [l["price"] for l in t["levels"] if l["kind"] == "soporte"][:2],
                     "res": [l["price"] for l in t["levels"] if l["kind"] == "resistencia"][:2]}
        for p in t["patterns"]:
            if p["status"] == "identificado" and p.get("confidence") == "alta":
                alerts.append({"id": f"pat-{sym}-{p['name']}-{t['as_of']}", "level": "media", "ticker": sym,
                               "title": f"🔎 {a['name']}: {p['name']}", "body": p["why"][:180]})
        ne = (a.get("fundamentals") or {}).get("next_earnings")
        if ne:
            try:
                d = datetime.fromisoformat(str(ne)[:10]).date()
                if 0 <= (d - now_mad().date()).days <= 1:
                    alerts.append({"id": f"earn-{sym}-{d}", "level": "media", "ticker": sym,
                                   "title": f"📅 {a['name']} presenta resultados {'hoy' if d == now_mad().date() else 'mañana'}",
                                   "body": "Espera más volatilidad de lo normal."})
            except ValueError:
                pass
    if out.get("morning") and out["morning"].get("date") == now_mad().strftime("%Y-%m-%d"):
        alerts.append({"id": f"morning-{out['morning']['date']}", "level": "media", "ticker": None,
                       "title": "☀️ Resumen matinal listo", "body": out["morning"].get("titular", "")})
    return alerts


# ------------------------------------------------------------------ principal
def run(cfg: dict, state: dict) -> dict:
    llm = LLMChain()
    stocks = [s for s in cfg.get("stocks", []) if s.get("symbol")]
    fund_cfg = [f for f in cfg.get("funds", []) if f.get("name")]
    log.info("IAs con clave: %s", llm.available())
    out: dict = {"generated_at": datetime.now(timezone.utc).isoformat(), "version": 1,
                 "market_open": us_market_open(), "assets": {}, "news": [], "funds": {}, "alerts": []}
    out["market"] = market.market_snapshot()

    # 1) análisis por acción (en paralelo, I/O)
    with ThreadPoolExecutor(max_workers=6) as ex:
        results = list(ex.map(lambda s: analyze_stock(s, state), stocks))
    for s, a in zip(stocks, results):
        a["role"] = s.get("role", "cartera")
        out["assets"][s["symbol"]] = a

    # 2) entorno
    entornos = {s["symbol"]: get_entorno(s, state, llm) for s in stocks}
    for sym, e in entornos.items():
        out["assets"][sym]["entorno"] = e

    # 3) fondos: qué empresas los mueven hoy (sin IA todavía)
    fc = state.setdefault("funds_cache", {})
    drivers: dict[str, dict] = {}
    for f in fund_cfg:
        try:
            fa = fundsmod.analyze_fund(f, fc)
            fid = f.get("id") or f["name"]
            out["funds"][fid] = fa
            movers = sorted(fa["contributors_neg"][:4] + fa["contributors_pos"][:4],
                            key=lambda m: -abs(m.get("contribution_pts") or 0))[:5]
            for m in movers:
                if abs(m.get("contribution_pts") or 0) < 0.01:
                    continue
                d = drivers.setdefault(m["symbol"], {"symbol": m["symbol"], "name": m["name"], "funds": set(),
                                                     "role": "mueve tus fondos"})
                d["funds"].add(fid)
        except Exception as e:  # noqa: BLE001
            log.exception("Fondo %s falló: %s", f.get("name"), e)

    # 4) noticias (tus acciones, su entorno, las empresas que mueven tus fondos y el mercado)
    general = cfg.get("general_queries") or DEFAULT_GENERAL
    full = time.time() - state.get("last_full_news", 0) >= 28 * 60
    my_syms = {s["symbol"] for s in stocks}
    driver_list = [d for sym, d in drivers.items() if sym not in my_syms]
    raw = news.gather(stocks, entornos, general, full=full, drivers=driver_list)
    if full:
        state["last_full_news"] = time.time()
    clusters = news.cluster(raw)
    store = {n["id"]: n for n in state.get("news_store", [])}
    seen = state.setdefault("seen_news", {})
    new = [c for c in clusters if c["id"] not in store and c["id"] not in seen]
    for c in clusters:  # actualizar fuentes de noticias ya conocidas (puede pasar de rumor a confirmado)
        if c["id"] in store:
            old = store[c["id"]]
            names = {s["name"].lower() for s in old["sources"]}
            for s in c["sources"]:
                if s["name"].lower() not in names:
                    old["sources"].append(s)
            prev_v = old["verification"]
            old["verification"] = news.verification(old)
            if old["verification"] != prev_v:
                news.finalize(old)
    new = sorted(new, key=lambda c: (-len(c["sources"]), c["published"]))[:int(os.environ.get("MAX_NEW_NEWS", "60"))]
    news.classify(new, stocks + [{"symbol": d["symbol"], "name": d["name"], "role": d["role"]} for d in driver_list], entornos, llm)
    now_ts = time.time()
    for c in new:
        store[c["id"]] = c
        seen[c["id"]] = now_ts
    for k in [k for k, v in seen.items() if now_ts - v > 5 * 86400]:
        seen.pop(k)
    # las noticias caducan solas: cuanto menos importantes, antes desaparecen
    keep = [n for n in store.values()
            if not news.expired(n)
            and (n.get("relation") != "ninguna" or n.get("origins") and set(n["origins"]) & {"macro", "fondo"})]
    # importancia y fondos a los que afecta cada noticia
    fund_ids = list(out["funds"].keys())
    for n in keep:
        n["score"] = news.score(n)
        syms = set(n.get("tickers") or []) | set(n.get("hints") or [])
        fl = sorted({fid for sym in syms if sym in drivers for fid in drivers[sym]["funds"]})
        if not fl and "macro" in (n.get("origins") or []):
            fl = fund_ids
        n["funds"] = fl
    keep.sort(key=lambda n: n["published"], reverse=True)
    state["news_store"] = keep[:400]
    out["news"] = keep[:250]

    # 5) señal y narrativa por acción
    prio = {"cartera": 0, "consulta": 1}
    for sym, a in sorted(out["assets"].items(), key=lambda kv: prio.get(kv[1].get("role"), 2)):
        a["signal"] = signal(sym, a.get("technical"), a.get("fundamentals"), out["news"])
        rel = sorted([n for n in out["news"] if sym in (n.get("tickers") or [])], key=lambda n: -n.get("score", 0))
        a["news_ids"] = [n["id"] for n in rel[:30]]
        a["analysis"] = narrative(sym, a, rel, state, llm, force=False)

    # 6) resumen del día de cada fondo
    macro = sorted([n for n in out["news"] if "macro" in n.get("origins", [])], key=lambda n: -n.get("score", 0))
    for fid, fa in out["funds"].items():
        fnews = [n for n in out["news"] if fid in (n.get("funds") or []) and "macro" not in (n.get("origins") or [])]
        fa["drivers_news"] = {m["symbol"]: [n["id"] for n in sorted(fnews, key=lambda n: -n.get("score", 0))
                                            if m["symbol"] in (set(n.get("tickers") or []) | set(n.get("hints") or []))][:5]
                              for m in fa["contributors_neg"][:5] + fa["contributors_pos"][:5]}
        brief = fund_brief(fa, fnews, macro, state, llm)
        fa["brief"] = brief
        fa["explanation_es"] = brief.get("porque")

    # 7) agenda de los próximos días
    try:
        with_src = [{**s, "data_symbol": out["assets"][s["symbol"]].get("data_symbol")} for s in stocks]
        out["agenda"] = agenda.build(with_src, out["funds"], fc, state)
        out["week"] = agenda.week_summary(out["agenda"], state, llm)
    except Exception as e:  # noqa: BLE001
        log.exception("Agenda: %s", e)
        out["agenda"], out["week"] = [], None

    # 8) resumen matinal y alertas
    out["morning"] = morning_summary(out, state, llm)
    out["alerts"] = build_alerts(out, state, cfg)
    out["llm"] = {"available": [p for p in llm.order if PROVIDERS[p].usable],
                  "stats": llm.stats, "calls": llm.calls}
    return out


def run_quick(cfg: dict, state: dict, prev: dict) -> dict:
    """Analiza solo las consultas puntuales que aún no están en el último resultado y las añade a él."""
    out = prev
    out.setdefault("assets", {})
    out.setdefault("news", [])
    todo = [s for s in cfg.get("stocks", []) if s.get("symbol") and s.get("role") == "consulta" and s["symbol"] not in out["assets"]]
    log.info("Consultas nuevas: %d", len(todo))
    llm = LLMChain()
    for s in todo:
        sym = s["symbol"]
        a = analyze_stock(s, state)
        a["role"] = "consulta"
        a["entorno"] = get_entorno(s, state, llm)
        clusters = news.cluster(news.gather([s], {sym: a["entorno"]}, [], full=True))
        clusters = sorted(clusters, key=lambda c: (-len(c["sources"]), c["published"]))[:18]
        news.classify(clusters, [s], {sym: a["entorno"]}, llm)
        rel = [c for c in clusters if c.get("relation") != "ninguna" and sym in (c.get("tickers") or [])]
        known = {n["id"] for n in out["news"]}
        for c in rel:
            c["score"], c["funds"] = news.score(c), []
        rel.sort(key=lambda n: -n["score"])
        fresh = [c for c in rel if c["id"] not in known]
        out["news"] = sorted(out["news"] + fresh, key=lambda n: n["published"], reverse=True)
        state["news_store"] = fresh + state.get("news_store", [])
        a["signal"] = signal(sym, a.get("technical"), a.get("fundamentals"), rel)
        a["news_ids"] = [n["id"] for n in rel[:30]]
        a["analysis"] = narrative(sym, a, rel, state, llm, force=True)
        out["assets"][sym] = a
        extra = [e for e in agenda.build([{**s, "data_symbol": a.get("data_symbol")}], {}, {}, state) if e.get("ticker") == sym]
        out["agenda"] = sorted(out.get("agenda", []) + extra, key=lambda e: e["date"])
    return out


class Redactor(logging.Filter):
    """El repositorio es público y los logs de Actions también: se ocultan tus valores en los logs."""

    def __init__(self):
        super().__init__()
        self.patterns: list[re.Pattern] = []

    def set_words(self, words):
        ws = sorted({w.strip() for w in words if w and len(w.strip()) >= 2}, key=len, reverse=True)
        self.patterns = [re.compile(r"(?<![A-Za-z0-9])" + re.escape(w) + r"(?![A-Za-z0-9])", re.I) for w in ws]

    def filter(self, record: logging.LogRecord) -> bool:
        if not self.patterns:
            return True
        msg = record.getMessage()
        if record.exc_info:
            msg += "\n" + "".join(traceback.format_exception(*record.exc_info))
            record.exc_info = None
            record.exc_text = None
        for p in self.patterns:
            msg = p.sub("***", msg)
        record.msg, record.args = msg, ()
        return True


def sensitive_words(cfg: dict) -> list[str]:
    words = []
    for s in cfg.get("stocks", []):
        sym = s.get("symbol", "")
        name = s.get("name") or ""
        words += [sym, sym.split(".")[0], name, name.split(" ")[0]]
    for f in cfg.get("funds", []):
        words += [f.get("symbol") or "", f.get("name") or "", f.get("isin") or ""]
    return words


def main(argv=None):
    logging.basicConfig(level=logging.INFO, format="%(levelname)s %(name)s: %(message)s")
    redactor = Redactor()
    if os.environ.get("REDACT_LOGS") == "1":
        for h in logging.getLogger().handlers:
            h.addFilter(redactor)
    ap = argparse.ArgumentParser()
    ap.add_argument("--config", default="config.enc.json")
    ap.add_argument("--state", default="state.enc.json")
    ap.add_argument("--out", default="out")
    ap.add_argument("--quick", help="último resultado cifrado: solo añade las consultas nuevas")
    args = ap.parse_args(argv)
    key = os.environ.get("FINANZAS_KEY")
    if not key:
        log.error("Falta el secreto FINANZAS_KEY (la misma clave que pusiste en Ajustes de la app).")
        return 2
    cfg_path, st_path, out_dir = Path(args.config), Path(args.state), Path(args.out)
    out_dir.mkdir(parents=True, exist_ok=True)
    if cfg_path.exists():
        try:
            cfg = decrypt_json(cfg_path.read_text(), key)
        except Exception:  # noqa: BLE001
            log.error("No se pudo descifrar la configuración: ¿la clave de la app coincide con FINANZAS_KEY?")
            return 3
    else:
        log.warning("Aún no hay configuración de la app: analizo solo el mercado.")
        cfg = {"stocks": [], "funds": []}
    redactor.set_words(sensitive_words(cfg))
    state = {}
    if st_path.exists():
        try:
            state = decrypt_json(st_path.read_text(), key)
        except Exception:  # noqa: BLE001
            log.warning("Estado ilegible; empiezo de cero.")
    t0 = time.time()
    prev = None
    if args.quick and Path(args.quick).exists():
        try:
            prev = decrypt_json(Path(args.quick).read_text(), key)
        except Exception:  # noqa: BLE001
            log.warning("Resultado anterior ilegible: hago el análisis completo.")
    try:
        out = run_quick(cfg, state, prev) if prev else run(cfg, state)
    except Exception:  # noqa: BLE001
        log.exception("La ejecución falló")
        return 1
    out["run_seconds"] = round(time.time() - t0, 1)
    (out_dir / "latest.enc.json").write_text(encrypt_json(out, key))
    (out_dir / "state.enc.json").write_text(encrypt_json(state, key))
    if os.environ.get("DEBUG_PLAIN") == "1":
        (out_dir / "latest.debug.json").write_text(json.dumps(out, ensure_ascii=False, indent=1, default=str))
    out.setdefault("funds", {})
    log.info("Cotización principal usada en %d valores; sin analistas: %s", sum(1 for k, a in out["assets"].items() if a.get("data_symbol") not in (None, k)),
             [f"{a.get('role')}/{'cuentas' if (a.get('fundamentals') or {}).get('pe') else 'sin cuentas'}" for a in out["assets"].values() if not a.get("analysts")])
    log.info("Listo en %.1fs: %d activos (%d con analistas), %d noticias, %d fondos (%d con sectores), %d alertas, %d citas %s",
             out["run_seconds"], len(out["assets"]), sum(1 for a in out["assets"].values() if a.get("analysts")), len(out["news"]),
             len(out["funds"]), sum(1 for f in out["funds"].values() if f.get("sector_weights")), len(out["alerts"]), len(out["agenda"]),
             {t: sum(1 for e in out["agenda"] if e["type"] == t) for t in sorted({e["type"] for e in out["agenda"]})})
    return 0


if __name__ == "__main__":
    sys.exit(main())
