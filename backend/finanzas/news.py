"""Recogida, agrupación, verificación y clasificación de noticias (fuentes gratuitas)."""
from __future__ import annotations

import hashlib
import html
import logging
import os
import re
import urllib.parse
from datetime import datetime, timedelta, timezone

import feedparser
import requests

from .llm import LLMChain, LLMUnavailable

log = logging.getLogger("news")
UA = os.environ.get("SEC_UA", "finanzas_app personal research bot admin@example.com")

OFFICIAL = ["sec.gov", "businesswire", "business wire", "prnewswire", "pr newswire", "globenewswire",
            "globe newswire", "cnmv", "investor relations", "nota de prensa", "boe.es", "whitehouse.gov",
            "federal register", "commerce.gov", "federalreserve.gov"]
TIER1 = ["reuters", "bloomberg", "wall street journal", "wsj", "financial times", "ft.com", "associated press",
         "ap news", "apnews", "cnbc", "barron", "economist", "expansión", "expansion", "cinco días", "cincodias",
         "el economista", "eleconomista", "europa press", "agencia efe", "efe.com", "marketwatch", "new york times", "nytimes",
         "washington post", "nikkei", "handelsblatt", "les echos", "el país", "elpais", "the information", "axios",
         "politico", "rtve", "el mundo", "abc.es", "abc", "la vanguardia", "cadena ser", "bbc", "the guardian",
         "al jazeera", "bloomberg línea", "investor's business daily", "the verge", "techcrunch", "semafor", "npr",
         "the times", "dw.com", "deutsche welle", "le monde", "der spiegel", "the hill", "cbs news", "nbc news", "abc news"]
TIER2 = ["yahoo", "benzinga", "investing.com", "business insider", "fortune", "forbes", "nasdaq",
         "seeking alpha", "zacks", "investopedia", "tipranks", "morningstar", "fox business", "cnn", "thestreet",
         "motley fool", "fool.com", "kiplinger", "tom's hardware", "digitimes", "electrek", "el confidencial",
         "la información", "bolsamania", "el español", "elespanol", "finect", "infobae", "20minutos", "el periódico",
         "el boletín", "eleconomista.es", "estrategias de inversión", "capital.es", "time", "wired", "ars technica",
         "gizmodo", "24/7 wall st", "decrypt", "coindesk", "the motley fool", "investorplace", "proactive", "quartz"]
RUMOR_WORDS = ["reportedly", "sources say", "sources said", "people familiar", "rumor", "rumour", "according to sources",
               "según fuentes", "fuentes consultadas", "rumores", "unconfirmed", "speculation", "sin confirmar",
               "anonymous source", "insiders say", "leaked"]

CATEGORIES = ["resultados", "analistas", "regulacion", "figura_publica", "cadena_suministro", "competencia",
              "macro", "producto", "tecnico", "operaciones_corporativas", "legal", "otro"]


def _id(s: str) -> str:
    return hashlib.sha1(s.encode("utf-8")).hexdigest()[:14]


def _clean_html(s: str) -> str:
    s = re.sub(r"<[^>]+>", " ", s or "")
    return re.sub(r"\s+", " ", html.unescape(s)).strip()


def _tokens(title: str) -> set[str]:
    words = re.findall(r"[a-záéíóúñ0-9]+", title.lower())
    stop = {"the", "a", "of", "to", "in", "and", "for", "on", "is", "as", "at", "with", "de", "la", "el", "en",
            "y", "los", "las", "del", "por", "un", "una", "que", "se", "its", "after", "from", "by"}
    return {w for w in words if w not in stop and len(w) > 2}


def _match(text: str, terms: list[str]) -> bool:
    for t in terms:
        if len(t) <= 4:  # términos cortos (abc, efe, bbc, cnn...): palabra completa
            if re.search(r"(?<![a-z0-9])" + re.escape(t) + r"(?![a-z0-9])", text):
                return True
        elif t in text:
            return True
    return False


def source_tier(name: str, url: str = "") -> str:
    host = urllib.parse.urlparse(url).netloc.lower() if url else ""
    if "news.google" in host or "yahoo.com" in host and name.lower() != "yahoo finance":
        host = ""  # el enlace es de un agregador: solo cuenta el nombre del medio
    s = f"{name.lower()} {host}"
    if _match(s, OFFICIAL):
        return "oficial"
    if _match(s, TIER1):
        return "alta"
    if _match(s, TIER2):
        return "media"
    if _match(s, ["twitter", "x.com", "reddit", "stocktwits", "truth social", "telegram", "tiktok"]):
        return "red_social"
    return "baja"


# ------------------------------------------------------------------ fuentes
def _parse_feed(url: str, tag: str, ticker: str | None, default_source: str | None = None) -> list[dict]:
    try:
        r = requests.get(url, headers={"User-Agent": UA}, timeout=20)
        if r.status_code != 200:
            return []
        feed = feedparser.parse(r.content)
    except Exception as e:  # noqa: BLE001
        log.warning("Fuente de noticias (%s) falló: %s", tag, type(e).__name__)  # la dirección lleva nombres de empresas
        return []
    out = []
    for e in feed.entries[:40]:
        title = _clean_html(e.get("title", ""))
        src = default_source
        if "source" in e and isinstance(e.source, dict):
            src = e.source.get("title") or src
        m = re.match(r"^(.*) - ([^-]{2,60})$", title)
        if m and "news.google" in url:
            title, src = m.group(1).strip(), src or m.group(2).strip()
        pub = None
        for k in ("published_parsed", "updated_parsed"):
            if e.get(k):
                pub = datetime(*e[k][:6], tzinfo=timezone.utc)
                break
        link = e.get("link", "")
        out.append({
            "raw_id": _id(link or title), "title": title, "url": link, "source": src or "desconocida",
            "published": (pub or datetime.now(timezone.utc)).isoformat(),
            "snippet": _clean_html(e.get("summary", ""))[:400], "origin": tag, "hint": ticker,
        })
    return out


def google_news(query: str, tag: str, ticker: str | None, lang: str = "en") -> list[dict]:
    q = urllib.parse.quote(query + " when:2d")
    if lang == "es":
        url = f"https://news.google.com/rss/search?q={q}&hl=es&gl=ES&ceid=ES:es"
    else:
        url = f"https://news.google.com/rss/search?q={q}&hl=en-US&gl=US&ceid=US:en"
    return _parse_feed(url, tag, ticker)


def yahoo_news(symbol: str) -> list[dict]:
    url = f"https://feeds.finance.yahoo.com/rss/2.0/headline?s={urllib.parse.quote(symbol)}&region=US&lang=en-US"
    return _parse_feed(url, "yahoo", symbol, "Yahoo Finance")


def sec_filings(symbol: str) -> list[dict]:
    if "." in symbol or "=" in symbol or "^" in symbol:
        return []
    url = (f"https://www.sec.gov/cgi-bin/browse-edgar?action=getcompany&CIK={symbol}&type=8-K"
           f"&dateb=&owner=include&count=5&output=atom")
    items = _parse_feed(url, "sec", symbol, "SEC (oficial)")
    for it in items:
        it["title"] = f"{symbol}: hecho relevante presentado a la SEC — {it['title']}"
    return items


def finnhub_news(symbol: str) -> list[dict]:
    key = os.environ.get("FINNHUB_API_KEY")
    if not key or "." in symbol:
        return []
    today = datetime.now(timezone.utc).date()
    try:
        r = requests.get("https://finnhub.io/api/v1/company-news",
                         params={"symbol": symbol, "from": str(today - timedelta(days=2)), "to": str(today), "token": key},
                         timeout=20)
        r.raise_for_status()
        out = []
        for n in r.json()[:30]:
            out.append({
                "raw_id": _id(n.get("url") or n.get("headline", "")), "title": n.get("headline", ""),
                "url": n.get("url", ""), "source": n.get("source", "finnhub"),
                "published": datetime.fromtimestamp(n.get("datetime", 0), tz=timezone.utc).isoformat(),
                "snippet": (n.get("summary") or "")[:400], "origin": "finnhub", "hint": symbol,
            })
        return out
    except Exception as e:  # noqa: BLE001
        log.warning("finnhub: %s", type(e).__name__)
        return []


def _short(name: str) -> str:
    return re.sub(r"\b(inc|corp|corporation|co|ltd|plc|sa|s\.a\.|ag|nv|holdings?|group|class [a-c])\b\.?", "", name, flags=re.I).strip(" ,.")


def gather(stocks: list[dict], entornos: dict, general_queries: list[str], full: bool = True,
           drivers: list[dict] | None = None) -> list[dict]:
    """stocks: [{symbol, name, important}] ; entornos: {symbol: {...}}"""
    items: list[dict] = []
    for s in stocks:
        sym, name = s["symbol"], s.get("name") or s["symbol"]
        base = sym.split(".")[0]
        short = re.sub(r"\b(inc|corp|corporation|co|ltd|plc|sa|s\.a\.|ag|nv|holdings?|group)\b\.?", "", name, flags=re.I).strip(" ,.")
        items += yahoo_news(sym)
        items += finnhub_news(base)
        items += sec_filings(base)
        items += google_news(f'"{short}" stock OR shares', "empresa", sym)
        items += google_news(f'"{short}" acciones OR bolsa', "empresa_es", sym, "es")
        ent = entornos.get(sym) or {}
        if not full:
            continue
        groups = [
            ("clientes", ent.get("clientes", [])), ("proveedores", ent.get("proveedores", [])),
            ("competidores", ent.get("competidores", [])), ("materias", ent.get("materias", [])),
        ]
        for tag, ents in groups:
            ents = [e for e in ents if e][:4]
            if ents:
                q = " OR ".join(f'"{e}"' for e in ents)
                ctx = " ".join((ent.get("keywords") or [])[:2])
                items += google_news(f"({q}) {ctx}".strip(), f"entorno:{tag}", sym)
        figs = [f for f in (ent.get("figuras") or []) if f][:5] or ["Trump", "Secretary of Commerce", "Federal Reserve"]
        fq = " OR ".join(f'"{f}"' for f in figs)
        items += google_news(f'({fq}) "{short}"', "figuras", sym)
        regs = [r for r in (ent.get("reguladores") or []) if r][:3]
        kws = [k for k in (ent.get("keywords") or []) if k][:3]
        if regs or kws:
            q = " OR ".join(f'"{x}"' for x in regs + kws)
            items += google_news(f"({q})", "entorno:regulacion", sym)
    # empresas que más están moviendo tus fondos hoy (p. ej. las que más pesan en la caída del S&P 500)
    for d in drivers or []:
        sym, short = d["symbol"], _short(d.get("name") or d["symbol"])
        for it in yahoo_news(sym) + google_news(f'"{short}" stock OR shares', "fondo", sym):
            it["origin"] = "fondo"
            it["hint"] = sym
            items.append(it)
    for q in general_queries:
        items += google_news(q, "macro", None)
    # filtrar antigüedad (48h)
    cutoff = datetime.now(timezone.utc) - timedelta(hours=48)
    fresh = []
    for it in items:
        try:
            if datetime.fromisoformat(it["published"]) >= cutoff and it["title"]:
                fresh.append(it)
        except Exception:  # noqa: BLE001
            fresh.append(it)
    return fresh


# ------------------------------------------------------------------ agrupar y verificar
def cluster(items: list[dict]) -> list[dict]:
    clusters: list[dict] = []
    for it in sorted(items, key=lambda x: x["published"]):
        tk = _tokens(it["title"])
        target = None
        for c in clusters:
            inter = len(tk & c["_tk"])
            union = len(tk | c["_tk"]) or 1
            if inter / union >= 0.5 or it["raw_id"] == c["raw_id"]:
                target = c
                break
        if target is None:
            clusters.append({**it, "_tk": tk, "sources": [], "hints": set(), "origins": set()})
            target = clusters[-1]
        if not any(s["name"].lower() == it["source"].lower() for s in target["sources"]):
            target["sources"].append({"name": it["source"], "url": it["url"], "tier": source_tier(it["source"], it["url"])})
        if it.get("hint"):
            target["hints"].add(it["hint"])
        target["origins"].add(it["origin"])
    for c in clusters:
        c.pop("_tk")
        c["hints"] = sorted(c["hints"])
        c["origins"] = sorted(c["origins"])
        c["id"] = c["raw_id"]
        c["verification"] = verification(c)
    return clusters


def verification(c: dict) -> str:
    tiers = [s["tier"] for s in c["sources"]]
    rumor = any(w in (c["title"] + " " + c.get("snippet", "")).lower() for w in RUMOR_WORDS)
    if "oficial" in tiers:
        return "oficial"
    n_alta = tiers.count("alta")
    n_media = tiers.count("media")
    if (n_alta >= 2 or (n_alta >= 1 and (n_media >= 1 or len(tiers) >= 3)) or n_alta + n_media >= 3
            or (len(tiers) >= 5 and n_alta + n_media >= 1)):
        return "rumor" if rumor and n_alta == 0 else "confirmado"
    if rumor or set(tiers) == {"red_social"}:
        return "rumor"
    return "una_fuente"


VERIF_TXT = {
    "oficial": "Fuente oficial (regulador o comunicado de la empresa).",
    "confirmado": "Confirmado por varios medios fiables.",
    "una_fuente": "Pocas fuentes o poco contrastadas: pendiente de confirmación.",
    "rumor": "Rumor o información sin confirmar: comprueba las fuentes antes de decidir.",
}


# ------------------------------------------------------------------ clasificación con IA
SYSTEM = (
    "Eres un analista financiero riguroso que trabaja para un inversor particular español. Clasificas noticias por su "
    "posible impacto en acciones concretas. Eres prudente: no exageras, distingues hechos de rumores y explicas en "
    "español claro por qué una noticia afecta (directa o indirectamente) a cada empresa: clientes, proveedores, "
    "materias primas, regulación, competencia, figuras públicas (políticos, banqueros centrales, grandes inversores)."
)


def classify(clusters: list[dict], portfolio: list[dict], entornos: dict, llm: LLMChain, batch: int = 15) -> None:
    """Añade a cada cluster: tickers, relation, category, sentiment, impact, summary_es, why_es, figures."""
    ctx_lines = []
    for s in portfolio:
        e = entornos.get(s["symbol"], {})
        rel = "; ".join(f"{k}: {', '.join(v[:6])}" for k, v in e.items() if isinstance(v, list) and v and k != "keywords")
        ctx_lines.append(f"- {s['symbol']} ({s.get('name')}) [{s.get('role', 'cartera')}] {rel}")
    ctx = "\n".join(ctx_lines)
    if llm.only_anonymous():
        batch = 5  # la IA anónima corta las respuestas largas
        clusters.sort(key=lambda c: -len(c["sources"]))  # primero las noticias con más fuentes
    for i in range(0, len(clusters), batch):
        chunk = clusters[i : i + batch]
        listing = "\n".join(
            f'{{"id":"{c["id"]}","titular":{_js(c["title"])},"fuente":{_js(c["sources"][0]["name"])},'
            f'"resumen":{_js(c.get("snippet", "")[:250])},"pista":{_js(",".join(c["hints"]))}}}'
            for c in chunk)
        user = (
            f"Acciones seguidas (con su entorno):\n{ctx}\n\nNoticias:\n{listing}\n\n"
            "Para CADA noticia devuelve un objeto en una lista JSON con: "
            '{"id", "tickers": [símbolos afectados de la lista anterior, vacío si ninguno], '
            '"relacion": "directa"|"indirecta"|"ninguna", '
            f'"categoria": uno de {CATEGORIES}, '
            '"sentimiento": número de -1 (muy negativo) a 1 (muy positivo) para las acciones afectadas, '
            '"impacto": "alto"|"medio"|"bajo", '
            '"es_rumor": true/false (lenguaje especulativo, fuentes anónimas, sin confirmar), '
            '"figuras": [personas públicas relevantes citadas], '
            '"resumen_es": "1-2 frases en español", '
            '"corto_es": "qué ha pasado en 5 palabras como mucho, sin el nombre de la empresa (p. ej. \"Sube por acuerdo con Arabia\")", '
            '"por_que_es": "por qué afecta (o no) a cada ticker, mencionando la cadena causal si es indirecta"}. '
            "Si la noticia no tiene relación real con ninguna acción, usa relacion \"ninguna\" e impacto \"bajo\"."
        )
        try:
            res, who = llm.chat_json(SYSTEM, user, max_tokens=4000)
        except LLMUnavailable as e:
            log.warning("Clasificación sin IA (%s)", e)
            for c in chunk:
                heuristic(c)
            continue
        if isinstance(res, dict):
            res = res.get("noticias") or res.get("items") or next((v for v in res.values() if isinstance(v, list)), [])
        by_id = {str(r.get("id")): r for r in res if isinstance(r, dict)}
        for c in chunk:
            r = by_id.get(c["id"])
            if not r:
                heuristic(c)
                continue
            c["tickers"] = [t for t in (r.get("tickers") or []) if isinstance(t, str)] or c["hints"]
            c["relation"] = r.get("relacion", "directa")
            c["category"] = r.get("categoria", "otro")
            try:
                c["sentiment"] = max(-1.0, min(1.0, float(r.get("sentimiento", 0))))
            except (TypeError, ValueError):
                c["sentiment"] = 0.0
            c["impact"] = r.get("impacto", "bajo")
            c["figures"] = r.get("figuras") or []
            c["summary_es"] = r.get("resumen_es") or c["title"]
            c["short_es"] = " ".join(str(r.get("corto_es") or "").split()[:5])
            c["why_es"] = r.get("por_que_es") or ""
            c["classified_by"] = who
            if r.get("es_rumor") and c["verification"] in ("una_fuente", "confirmado"):
                c["verification"] = "rumor" if c["verification"] == "una_fuente" else c["verification"]
            finalize(c)


def _js(s: str) -> str:
    import json
    return json.dumps(s or "", ensure_ascii=False)


POS = ["beat", "beats", "surge", "soar", "record", "upgrade", "raises", "rally", "jump", "gana", "sube", "récord", "mejora"]
NEG = ["miss", "plunge", "fall", "drop", "downgrade", "cut", "probe", "ban", "lawsuit", "tariff", "cae", "baja",
       "desploma", "investigación", "restricción", "sanción", "aranceles"]


def heuristic(c: dict) -> None:
    t = c["title"].lower()
    s = sum(w in t for w in POS) - sum(w in t for w in NEG)
    c["tickers"] = c["hints"]
    c["relation"] = "directa" if c["origins"] and any(o.startswith(("empresa", "yahoo", "sec", "finnhub")) for o in c["origins"]) else "indirecta"
    cat = "otro"
    if re.search(r"earnings|results|revenue|quarter|resultados|beneficio", t):
        cat = "resultados"
    elif re.search(r"upgrade|downgrade|price target|analyst|analista|precio objetivo", t):
        cat = "analistas"
    elif re.search(r"tariff|ban|export|regulat|antitrust|arancel|restricci", t):
        cat = "regulacion"
    elif re.search(r"trump|biden|secretary|fed |powell|lagarde|minister", t):
        cat = "figura_publica"
    c["category"] = cat
    c["sentiment"] = max(-1.0, min(1.0, s * 0.4))
    c["impact"] = "medio" if cat in ("resultados", "regulacion", "figura_publica") else "bajo"
    c["figures"] = []
    c["summary_es"] = c["title"]
    c["why_es"] = "Clasificación automática por palabras clave (no había IA disponible en este momento)."
    c["classified_by"] = "heuristica"
    finalize(c)


IMPACT_W = {"alto": 3.0, "medio": 2.0, "bajo": 1.0}
VERIF_W = {"oficial": 1.0, "confirmado": 1.0, "una_fuente": 0.7, "rumor": 0.5}
REL_W = {"directa": 1.0, "indirecta": 0.6, "ninguna": 0.15}


MAX_AGE_H = {"alto": 5 * 24, "medio": 3 * 24, "bajo": 36}


def expired(c: dict) -> bool:
    """Una noticia de impacto bajo dura 36 h; una media, 3 días; una alta, 5 días."""
    age = datetime.now(timezone.utc) - datetime.fromisoformat(c["published"])
    return age > timedelta(hours=MAX_AGE_H.get(c.get("impact"), 36))


def score(c: dict) -> float:
    """Importancia de 0 a ~3: impacto × fiabilidad × relación × actualidad × fuerza del sentimiento."""
    try:
        age_h = max(0.0, (datetime.now(timezone.utc) - datetime.fromisoformat(c["published"])).total_seconds() / 3600)
    except Exception:  # noqa: BLE001
        age_h = 24
    rec = 0.5 ** (age_h / 18)
    sent = 0.6 + 0.4 * min(1.0, abs(float(c.get("sentiment") or 0)))
    srcs = 1 + min(0.3, 0.06 * (len(c.get("sources") or []) - 1))
    return round(IMPACT_W.get(c.get("impact"), 1) * VERIF_W.get(c.get("verification"), 0.6)
                 * REL_W.get(c.get("relation"), 0.6) * rec * sent * srcs, 3)


def finalize(c: dict) -> None:
    c["verification_text"] = VERIF_TXT[c["verification"]]
    c["warning_es"] = None
    if c.get("impact") == "alto" and c["verification"] in ("rumor", "una_fuente"):
        c["warning_es"] = ("⚠️ Noticia de alto impacto SIN CONFIRMAR. Verifica las fuentes y no tomes decisiones "
                           "precipitadas: los rumores suelen corregirse o desmentirse.")
