"""Datos de mercado gratuitos (Yahoo Finance vía yfinance)."""
from __future__ import annotations

import logging
import math
import re
from datetime import datetime, timezone

import pandas as pd
import yfinance as yf

log = logging.getLogger("market")

MARKET_SYMBOLS = [
    ("ES=F", "Futuro S&P 500"),
    ("NQ=F", "Futuro Nasdaq 100"),
    ("^GSPC", "S&P 500"),
    ("^IXIC", "Nasdaq"),
    ("^STOXX50E", "Euro Stoxx 50"),
    ("^IBEX", "IBEX 35"),
    ("^VIX", "VIX (miedo)"),
    ("EURUSD=X", "EUR/USD"),
    ("GC=F", "Oro"),
    ("CL=F", "Petróleo WTI"),
    ("^TNX", "Bono EE. UU. 10 años"),
]


SECTOR_ES = {
    "technology": "Tecnología", "financialservices": "Finanzas", "healthcare": "Salud", "consumercyclical": "Consumo cíclico",
    "consumerdefensive": "Consumo básico", "communicationservices": "Comunicación", "industrials": "Industria", "energy": "Energía",
    "utilities": "Servicios públicos", "realestate": "Inmobiliario", "basicmaterials": "Materiales",
}
COUNTRY_ES = {
    "United States": "EE. UU.", "Spain": "España", "Germany": "Alemania", "France": "Francia", "Netherlands": "Países Bajos",
    "United Kingdom": "Reino Unido", "Italy": "Italia", "Switzerland": "Suiza", "Japan": "Japón", "Taiwan": "Taiwán",
    "South Korea": "Corea del Sur", "Canada": "Canadá", "Ireland": "Irlanda", "Denmark": "Dinamarca", "Sweden": "Suecia",
    "Belgium": "Bélgica", "Finland": "Finlandia", "Norway": "Noruega", "Brazil": "Brasil", "Luxembourg": "Luxemburgo",
}


def sector_es(s: str | None) -> str | None:
    return SECTOR_ES.get(re.sub(r"[^a-z]", "", s.lower()), s) if s else None


def clean(v):
    """Convierte NaN/inf/numpy a tipos JSON."""
    try:
        if v is None:
            return None
        if isinstance(v, (int,)):
            return v
        f = float(v)
        if math.isnan(f) or math.isinf(f):
            return None
        return round(f, 6)
    except (TypeError, ValueError):
        return v


def history(symbol: str, period: str = "1y", interval: str = "1d", prepost: bool = False) -> pd.DataFrame:
    try:
        df = yf.Ticker(symbol).history(period=period, interval=interval, prepost=prepost, auto_adjust=False)
        if df is None or df.empty:
            return pd.DataFrame()
        df = df.rename(columns=str.lower)
        return df[[c for c in ("open", "high", "low", "close", "volume") if c in df.columns]].dropna(subset=["close"])
    except Exception as e:  # noqa: BLE001
        log.warning("history(%s) falló: %s", symbol, e)
        return pd.DataFrame()


def info(symbol: str) -> dict:
    try:
        return yf.Ticker(symbol).info or {}
    except Exception as e:  # noqa: BLE001
        log.warning("info(%s) falló: %s", symbol, e)
        return {}


def last_change(symbol: str) -> dict | None:
    df = history(symbol, period="5d", interval="1d")
    if len(df) < 2:
        return None
    last, prev = float(df["close"].iloc[-1]), float(df["close"].iloc[-2])
    return {"price": clean(last), "change_pct": clean((last / prev - 1) * 100)}


def market_snapshot() -> list[dict]:
    out = []
    for sym, name in MARKET_SYMBOLS:
        ch = last_change(sym)
        if ch:
            out.append({"symbol": sym, "name": name, **ch})
    return out


def fundamentals(symbol: str, inf: dict | None = None) -> dict:
    i = inf if inf is not None else info(symbol)
    pe = clean(i.get("trailingPE"))
    fpe = clean(i.get("forwardPE"))
    peg = clean(i.get("trailingPegRatio") or i.get("pegRatio"))
    out = {
        "name": i.get("longName") or i.get("shortName"),
        "sector": i.get("sector"),
        "sector_es": sector_es(i.get("sector")),
        "country": COUNTRY_ES.get(i.get("country"), i.get("country")),
        "industry": i.get("industry"),
        "currency": i.get("currency"),
        "market_cap": clean(i.get("marketCap")),
        "pe": pe,
        "forward_pe": fpe,
        "peg": peg,
        "price_to_book": clean(i.get("priceToBook")),
        "profit_margin": clean(i.get("profitMargins")),
        "revenue_growth": clean(i.get("revenueGrowth")),
        "earnings_growth": clean(i.get("earningsGrowth")),
        "debt_to_equity": clean(i.get("debtToEquity")),
        "dividend_yield": clean(i.get("dividendYield")),
        "beta": clean(i.get("beta")),
        "analyst_mean": clean(i.get("recommendationMean")),
        "analyst_key": i.get("recommendationKey"),
        "analyst_count": clean(i.get("numberOfAnalystOpinions")),
        "target_mean": clean(i.get("targetMeanPrice")),
        "target_high": clean(i.get("targetHighPrice")),
        "target_low": clean(i.get("targetLowPrice")),
        "fifty_two_high": clean(i.get("fiftyTwoWeekHigh")),
        "fifty_two_low": clean(i.get("fiftyTwoWeekLow")),
        "short_ratio": clean(i.get("shortRatio")),
    }
    # próxima presentación de resultados
    try:
        cal = yf.Ticker(symbol).calendar
        dates = cal.get("Earnings Date") if isinstance(cal, dict) else None
        if dates:
            out["next_earnings"] = str(dates[0])
    except Exception:  # noqa: BLE001
        pass
    out["pe_comment"] = pe_comment(pe, fpe, peg)
    return out


def pe_comment(pe, fpe, peg) -> str:
    parts = []
    if pe is None:
        parts.append("Sin PER (beneficios negativos o sin datos).")
    else:
        if pe < 12:
            parts.append(f"PER {pe:.1f}: bajo; el mercado paga poco por cada euro de beneficio (puede ser oportunidad o señal de problemas).")
        elif pe < 25:
            parts.append(f"PER {pe:.1f}: en la zona media del mercado.")
        elif pe < 45:
            parts.append(f"PER {pe:.1f}: elevado; el precio descuenta crecimiento.")
        else:
            parts.append(f"PER {pe:.1f}: muy elevado; exige un crecimiento fuerte para justificarse.")
        if fpe:
            if fpe < pe * 0.85:
                parts.append(f"El PER futuro ({fpe:.1f}) es menor: se esperan beneficios crecientes.")
            elif fpe > pe * 1.1:
                parts.append(f"El PER futuro ({fpe:.1f}) es mayor: se esperan beneficios a la baja.")
    if peg:
        if peg < 1:
            parts.append(f"PEG {peg:.2f} < 1: barato respecto a su crecimiento.")
        elif peg > 2:
            parts.append(f"PEG {peg:.2f} > 2: caro respecto a su crecimiento.")
        else:
            parts.append(f"PEG {peg:.2f}: razonable para su crecimiento.")
    return " ".join(parts)


def overnight(symbol: str, inf: dict | None = None) -> dict:
    """Movimiento fuera del horario regular (after-hours y pre-market de EE. UU.)."""
    i = inf if inf is not None else info(symbol)
    reg = clean(i.get("regularMarketPrice") or i.get("currentPrice"))
    prev = clean(i.get("regularMarketPreviousClose") or i.get("previousClose"))
    out = {
        "regular_price": reg,
        "previous_close": prev,
        "regular_change_pct": clean(i.get("regularMarketChangePercent")),
        "post_price": clean(i.get("postMarketPrice")),
        "post_change_pct": clean(i.get("postMarketChangePercent")),
        "pre_price": clean(i.get("preMarketPrice")),
        "pre_change_pct": clean(i.get("preMarketChangePercent")),
        "market_state": i.get("marketState"),
        "as_of": datetime.now(timezone.utc).isoformat(),
    }
    return out


_LEGAL = {"inc", "corp", "corporation", "co", "company", "ltd", "limited", "plc", "sa", "ag", "nv", "se", "the", "group", "holding", "holdings",
          "class", "adr", "ads", "registered", "shares", "common", "stock", "de", "spa", "oyj", "ab", "asa", "as", "a", "b", "c"}
_MAIN = ["NMS", "NYQ", "NGM", "NCM", "ASE", "MCE", "PAR", "AMS", "GER", "MIL", "LSE", "EBS", "BRU", "LIS", "STO", "CPH", "HEL", "OSL", "TOR", "JPX", "HKG"]


def _words(name: str) -> list[str]:
    return [w for w in re.findall(r"[a-z0-9]+", (name or "").lower()) if w not in _LEGAL]


def has_accounts(i: dict) -> bool:
    return bool(i.get("recommendationMean") or i.get("numberOfAnalystOpinions")) or (bool(i.get("trailingPE") or i.get("forwardPE")) and bool(i.get("totalRevenue")))


def main_listing(symbol: str, name: str) -> str | None:
    """Cotización principal de la misma empresa cuando la guardada (p. ej. una bolsa alemana) no trae cuentas ni analistas."""
    want = _words(name)
    if not want:
        return None
    try:
        quotes = yf.Search(" ".join(want[:3]), max_results=12).quotes or []
    except Exception as e:  # noqa: BLE001
        log.warning("Búsqueda de la cotización principal: %s", e)
        return None
    ok = []
    for q in quotes:
        got = _words(q.get("longname") or q.get("shortname") or "")
        # la primera palabra del nombre debe coincidir, y la segunda también si ambas existen
        if q.get("quoteType") != "EQUITY" or q.get("symbol") == symbol or not got or got[0] != want[0]:
            continue
        if len(want) > 1 and len(got) > 1 and got[1] != want[1]:
            continue
        if q.get("exchange") in _MAIN:
            ok.append((_MAIN.index(q["exchange"]), q["symbol"]))
    for _, cand in sorted(ok)[:4]:
        if has_accounts(info(cand)):
            return cand
    return None


def search_symbol(query: str) -> str | None:
    """Resuelve un ISIN o nombre a símbolo de Yahoo."""
    try:
        res = yf.Search(query, max_results=5)
        quotes = getattr(res, "quotes", []) or []
        if quotes:
            return quotes[0].get("symbol")
    except Exception as e:  # noqa: BLE001
        log.warning("search(%s) falló: %s", query, e)
    return None
