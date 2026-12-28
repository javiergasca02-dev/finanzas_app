"""Agenda: qué vigilar en los próximos días (resultados, dividendos, bancos centrales, datos macro, festivos)."""
from __future__ import annotations

import logging
import time
from concurrent.futures import ThreadPoolExecutor
from datetime import date, datetime, timedelta, timezone
from zoneinfo import ZoneInfo

import pandas as pd
import requests
import yfinance as yf

from .market import clean

log = logging.getLogger("agenda")
MAD = ZoneInfo("Europe/Madrid")
HORIZON_DAYS = 21

# Calendario revisado que publicó la Fed el 12-11-2026 (la reunión de octubre de 2027 no decide tipos).
FED = ["2027-01-27", "2027-03-17", "2027-04-28", "2027-06-09", "2027-07-28", "2027-09-15", "2027-11-17", "2028-01-26"]
# Calendario del BCE para 2027 (día de la decisión).
ECB = ["2027-02-04", "2027-03-18", "2027-04-29", "2027-06-10", "2027-07-22", "2027-09-09", "2027-10-28", "2027-12-16"]
NYSE_CLOSED = {
    "2027-01-01": "Año Nuevo", "2027-01-18": "Martin Luther King", "2027-02-15": "Día de los Presidentes",
    "2027-03-26": "Viernes Santo", "2027-05-31": "Memorial Day", "2027-06-18": "Juneteenth",
    "2027-07-05": "Día de la Independencia", "2027-09-06": "Día del Trabajo", "2027-11-25": "Acción de Gracias",
    "2027-12-24": "Navidad",
}

# (texto en el nombre del dato, nombre en español, por qué importa)
MACRO_ES = [
    ("cpi", "Inflación (IPC)", "Si sale más alta de lo esperado, se alejan las bajadas de tipos y la bolsa suele sufrir."),
    ("core pce", "Inflación PCE subyacente", "Es la medida de inflación que más mira la Fed."),
    ("ppi", "Precios de producción", "Adelanta hacia dónde va la inflación."),
    ("non-farm", "Empleo y paro", "El dato de empleo más seguido: mueve bolsa, dólar y tipos."),
    ("nonfarm", "Empleo y paro", "El dato de empleo más seguido: mueve bolsa, dólar y tipos."),
    ("unemployment rate", "Empleo y paro", "El dato de empleo más seguido: mueve bolsa, dólar y tipos."),
    ("unemployment claims", "Peticiones de subsidio de paro", "Termómetro semanal del empleo."),
    ("ism n-mfg", "Actividad de servicios (ISM)", "Los servicios son la mayor parte de la economía de EE. UU."),
    ("u mich sentiment", "Confianza del consumidor (Michigan)", "Anticipa el gasto de los hogares."),
    ("initial jobless", "Peticiones de subsidio de paro", "Termómetro semanal del empleo."),
    ("jolts", "Vacantes de empleo (JOLTS)", "Mide la demanda de trabajadores."),
    ("adp", "Empleo privado (ADP)", "Pista previa del dato oficial de empleo."),
    ("ism manufacturing", "Actividad industrial (ISM)", "Por encima de 50 la industria crece; por debajo se contrae."),
    ("ism services", "Actividad de servicios (ISM)", "Los servicios son la mayor parte de la economía de EE. UU."),
    ("retail sales", "Ventas minoristas", "Mide si el consumidor sigue gastando."),
    ("gdp", "PIB", "Ritmo de crecimiento de la economía."),
    ("fomc meeting minutes", "Actas de la Fed", "Dan pistas sobre los próximos movimientos de tipos."),
    ("fomc minutes", "Actas de la Fed", "Dan pistas sobre los próximos movimientos de tipos."),
    ("consumer confidence", "Confianza del consumidor", "Anticipa el gasto de los hogares."),
    ("consumer sentiment", "Confianza del consumidor (Michigan)", "Anticipa el gasto de los hogares."),
]


HIGH_MACRO = {"Inflación (IPC)", "Empleo y paro", "Inflación PCE subyacente", "PIB"}


def _today() -> date:
    return datetime.now(MAD).date()


def _macro_name(title: str) -> tuple[str, str] | None:
    low = title.lower()
    for k, es, why in MACRO_ES:
        if k in low:
            return es, why
    return None


# ------------------------------------------------------------------ empresas
def company_events(symbol: str) -> dict:
    """Próximos resultados y dividendo de una empresa (fechas ISO; hora de Madrid si se conoce)."""
    out: dict = {}
    try:
        t = yf.Ticker(symbol)
        cal = t.calendar or {}
        inf = t.info or {}
        ds = [d for d in (cal.get("Earnings Date") or []) if d and d >= _today()]
        if ds:
            out["earnings"] = str(min(ds))
        ts = inf.get("earningsTimestampStart") or inf.get("earningsTimestamp")
        if ts:
            when = datetime.fromtimestamp(ts, tz=timezone.utc).astimezone(MAD)
            if when.date() >= _today():
                out["earnings"] = str(when.date())
                out["earnings_time"] = when.strftime("%H:%M")
        out["estimate"] = bool(inf.get("isEarningsDateEstimate")) or len(ds) > 1
        out["eps"] = clean(cal.get("Earnings Average"))
        out["revenue"] = clean(cal.get("Revenue Average"))
        out["currency"] = inf.get("currency")
        ex = cal.get("Ex-Dividend Date")
        if ex and ex >= _today():
            out["ex_dividend"] = str(ex)
            out["dividend"] = clean(inf.get("lastDividendValue"))
    except Exception as e:  # noqa: BLE001
        log.warning("Eventos de %s: %s", symbol, e)
    return out


def _cached_company(symbol: str, cache: dict) -> dict:
    c = cache.get(symbol)
    if c and time.time() - c["ts"] < 18 * 3600:
        return c["data"]
    data = company_events(symbol)
    if data or not c:
        cache[symbol] = {"ts": time.time(), "data": data}
    return cache[symbol]["data"]


# ------------------------------------------------------------------ macro
def _forexfactory() -> list[dict]:
    out = []
    for week in ("thisweek", "nextweek"):
        try:
            r = requests.get(f"https://nfs.faireconomy.media/ff_calendar_{week}.json",
                             headers={"User-Agent": "Mozilla/5.0"}, timeout=20)
            if r.status_code != 200:
                continue
            for e in r.json():
                if e.get("country") not in ("USD", "EUR") or e.get("impact") not in ("High", "Medium"):
                    continue
                nm = _macro_name(e.get("title", ""))
                if not nm or (e["country"] == "EUR" and e["impact"] != "High"):
                    continue
                when = datetime.fromisoformat(e["date"]).astimezone(MAD)
                out.append({"when": when, "name": nm[0], "why": nm[1], "zone": "EE. UU." if e["country"] == "USD" else "zona euro",
                            "high": e["impact"] == "High", "forecast": e.get("forecast"), "previous": e.get("previous")})
        except Exception as e:  # noqa: BLE001
            log.warning("Calendario macro (%s): %s", week, e)
    return out


def _yahoo_macro() -> list[dict]:
    out = []
    try:
        start = _today()
        cal = yf.Calendars(start=str(start), end=str(start + timedelta(days=14)))
        pages = []
        for off in range(0, 1500, 100):  # vienen todos los países mezclados, de 100 en 100
            page = cal.get_economic_events_calendar(limit=100, offset=off, force=True)
            if page is None or page.empty:
                break
            pages.append(page.reset_index())
            if len(page) < 100:
                break
        if not pages:
            return out
        df = pd.concat(pages, ignore_index=True)
        cols = {str(c).lower().replace(" ", "_"): c for c in df.columns}
        ev, reg = cols.get("event"), cols.get("region") or cols.get("country")
        tm = cols.get("event_time") or cols.get("event_start_date") or cols.get("date")
        if not (ev and tm):
            log.warning("Calendario macro de Yahoo con columnas inesperadas: %s", list(df.columns))
            return out
        for _, row in df.iterrows():
            if reg and str(row[reg]).upper() not in ("US", "USA", "UNITED STATES"):
                continue
            nm = _macro_name(str(row[ev]))
            if not nm or pd.isna(row[tm]):
                continue
            ts = pd.Timestamp(row[tm])
            when = (ts.tz_localize("UTC") if ts.tzinfo is None else ts).tz_convert(MAD).to_pydatetime()
            out.append({"when": when, "name": nm[0], "why": nm[1], "zone": "EE. UU.", "high": nm[0] in HIGH_MACRO,
                        "forecast": None, "previous": None})
    except Exception as e:  # noqa: BLE001
        log.warning("Calendario macro de Yahoo: %s", e)
    return out


def macro_events(state: dict) -> list[dict]:
    c = state.get("macro_cache")
    if c and time.time() - c["ts"] < 6 * 3600:
        return c["data"]
    raw, seen = [], set()
    for e in _forexfactory() + _yahoo_macro():
        k = (e["when"].date(), e["name"], e["zone"])
        if k in seen:
            continue
        seen.add(k)
        fc = f" Se espera {e['forecast']}" + (f" (anterior {e['previous']})." if e.get("previous") else ".") if e.get("forecast") else ""
        raw.append({"date": str(e["when"].date()), "time": e["when"].strftime("%H:%M"), "title": f"{e['name']} · {e['zone']}",
                    "detail": e["why"] + fc, "importance": "alta" if e["high"] else "media"})
    if raw or not c:
        state["macro_cache"] = {"ts": time.time(), "data": raw}
    return state["macro_cache"]["data"]


# ------------------------------------------------------------------ montar la agenda
def _money(v, cur) -> str:
    if v is None:
        return ""
    a = abs(v)
    s = f"{v / 1e9:.1f} mil M" if a >= 1e9 else f"{v / 1e6:.0f} M" if a >= 1e6 else f"{v:.2f}"
    return f"{s} {cur or ''}".strip().replace(".", ",")


def build(stocks: list[dict], funds: dict, funds_cache: dict, state: dict) -> list[dict]:
    cache = state.setdefault("company_events", {})
    names = {s["symbol"]: (s.get("name") or s["symbol"], s.get("role", "cartera"), None) for s in stocks}
    for fa in funds.values():  # las empresas que más pesan en tus fondos
        for h in (fa.get("top_holdings") or [])[:15]:
            names.setdefault(h["symbol"], (h["name"], "fondo", h["weight"]))
    with ThreadPoolExecutor(max_workers=6) as ex:
        src = {s["symbol"]: s.get("data_symbol") or s["symbol"] for s in stocks}
        data = dict(zip(names, ex.map(lambda s: _cached_company(src.get(s, s), cache), names)))

    today, end = _today(), _today() + timedelta(days=HORIZON_DAYS)
    ev: list[dict] = []

    def add(d, kind, title, detail, importance, role="mercado", ticker=None, tm=None, estimate=False):
        if today <= date.fromisoformat(d) <= end:
            ev.append({"id": f"{kind}-{ticker or title}-{d}", "date": d, "time": tm, "type": kind, "title": title,
                       "detail": detail, "importance": importance, "role": role, "ticker": ticker, "estimate": estimate})

    for sym, (name, role, weight) in names.items():
        c = data.get(sym) or {}
        if c.get("earnings"):
            exp = [x for x in (f"beneficio por acción {_money(c.get('eps'), c.get('currency'))}" if c.get("eps") is not None else "",
                               f"ventas {_money(c.get('revenue'), c.get('currency'))}" if c.get("revenue") else "") if x]
            det = ("Se espera " + " y ".join(exp) + ". " if exp else "") + (
                f"Pesa un {weight:.1f}".replace(".", ",") + " % en tu fondo." if role == "fondo" and weight else
                "Suele moverse más de lo normal ese día.")
            add(c["earnings"], "resultados", f"{name} presenta resultados", det,
                "alta" if role == "cartera" or (weight or 0) >= 4 else "media", role, sym, c.get("earnings_time"), c.get("estimate", False))
        if c.get("ex_dividend") and role != "fondo":
            amt = f" (último: {_money(c['dividend'], c.get('currency'))} por acción)" if c.get("dividend") else ""
            add(c["ex_dividend"], "dividendo", f"{name}: fecha ex-dividendo",
                f"Para cobrar el dividendo hay que tener la acción antes de este día{amt}.", "media" if role == "cartera" else "baja", role, sym)
    for d in FED:
        add(d, "banco_central", "La Fed decide los tipos de interés",
            "Decisión a las 20:00 y rueda de prensa después. Suele mover toda la bolsa, incluido tu fondo.", "alta", tm="20:00")
    for d in ECB:
        add(d, "banco_central", "El BCE decide los tipos de interés", "Afecta al euro, a los bancos y a las hipotecas.", "alta", tm="14:15")
    for d, n in NYSE_CLOSED.items():
        add(d, "festivo", "Wall Street cerrado", f"Festivo: {n}. Sin movimiento en acciones de EE. UU.", "baja")
    for m in macro_events(state):
        add(m["date"], "macro", m["title"], m["detail"], m["importance"], tm=m["time"])
    order = {"alta": 0, "media": 1, "baja": 2}
    ev.sort(key=lambda e: (e["date"], order[e["importance"]], e["time"] or "99"))
    return ev


def week_summary(events: list[dict], state: dict, llm) -> dict:
    """Dos frases sobre lo que más importa en los próximos 7 días (con IA si hay; si no, plantilla)."""
    from .llm import LLMUnavailable
    import hashlib
    import json
    limit = str(_today() + timedelta(days=6))
    week = [e for e in events if e["date"] <= limit]
    mine = [e for e in week if e["type"] == "resultados" and e["role"] != "fondo"]
    key = hashlib.sha1(json.dumps([str(_today())] + [e["id"] for e in week]).encode()).hexdigest()[:12]
    c = state.get("week_summary")
    if c and c["hash"] == key:
        return c["data"]
    if not week:
        return {"texto": "Semana tranquila: no hay citas importantes previstas para tus valores.", "generated_by": "plantilla"}
    high = [e["title"] for e in week if e["importance"] == "alta"][:3]
    plain = {"texto": (f"{len(week)} citas en los próximos 7 días"
                       + (f", {len(mine)} de tus valores con resultados" if mine else "")
                       + ("." if not high else ". Lo más importante: " + "; ".join(high) + ".")), "generated_by": "plantilla"}
    try:
        data, who = llm.chat_json(
            "Eres un analista que explica la semana a un inversor particular, sin tecnicismos.",
            'Resume en 2-3 frases cortas qué debe vigilar los próximos 7 días y por qué, primero lo que afecta a sus valores '
            '(role cartera/favorito) y a su fondo (role fondo). No inventes citas. JSON {"texto":"..."}\n'
            + json.dumps([{k: e[k] for k in ("date", "time", "title", "detail", "role", "importance", "estimate")} for e in week[:25]],
                         ensure_ascii=False), max_tokens=500)
        if isinstance(data, dict) and data.get("texto"):
            plain = {"texto": str(data["texto"]), "generated_by": who}
            state["week_summary"] = {"hash": key, "data": plain}
    except LLMUnavailable:
        pass
    return plain
