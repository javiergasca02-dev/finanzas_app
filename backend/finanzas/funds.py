"""Explicación diaria de fondos indexados: qué empresas y qué efecto divisa explican el movimiento."""
from __future__ import annotations

import io
import logging
import time

import pandas as pd
import requests
import yfinance as yf

from .market import clean, history, sector_es

log = logging.getLogger("funds")

SPY_XLSX = "https://www.ssga.com/us/en/intermediary/library-content/products/fund-data/etfs/us/holdings-daily-us-en-spy.xlsx"


def sp500_holdings() -> list[dict]:
    """Pesos del S&P 500 a partir de la cartera publicada del ETF SPY (gratis, diaria)."""
    try:
        r = requests.get(SPY_XLSX, headers={"User-Agent": "Mozilla/5.0"}, timeout=40)
        r.raise_for_status()
        raw = pd.read_excel(io.BytesIO(r.content), header=None)
        hdr = None
        for i in range(min(len(raw), 40)):
            cells = {str(c).strip() for c in raw.iloc[i].tolist()}
            if {"Ticker", "Weight", "Name"} <= cells:
                hdr = i
                break
        if hdr is None:
            raise ValueError("cabecera no encontrada")
        df = raw.iloc[hdr + 1:].copy()
        df.columns = [str(c).strip() for c in raw.iloc[hdr].tolist()]
        df["Weight"] = pd.to_numeric(df["Weight"], errors="coerce")
        if "Sector" not in df.columns:
            df["Sector"] = None
        df = df[["Name", "Ticker", "Weight", "Sector"]].dropna(subset=["Ticker", "Weight"])
        df = df[df["Ticker"].astype(str).str.match(r"^[A-Z.]+$")]
        out = [{"symbol": str(t).replace(".", "-"), "name": str(n).title().replace(" + ", " & "), "weight": float(w) / 100, "sector": s}
               for n, t, w, s in df.itertuples(index=False)]
        return sorted(out, key=lambda x: -x["weight"])
    except Exception as e:  # noqa: BLE001
        log.warning("No se pudo descargar la cartera del SPY: %s", e)
        return etf_top_holdings("SPY")


def etf_top_holdings(etf: str) -> list[dict]:
    try:
        th = yf.Ticker(etf).funds_data.top_holdings
        out = []
        for sym, row in th.iterrows():
            out.append({"symbol": str(sym), "name": str(row.get("Name", sym)), "weight": float(row.iloc[-1]), "sector": None})
        return out
    except Exception as e:  # noqa: BLE001
        log.warning("top_holdings(%s) falló: %s", etf, e)
        return []


def etf_sectors(etf: str) -> dict[str, float]:
    """Peso de cada sector (en %) según el ETF que replica el índice."""
    try:
        sw = yf.Ticker(etf).funds_data.sector_weightings or {}
        return {sector_es(k): round(float(v) * 100, 2) for k, v in sw.items() if v}
    except Exception as e:  # noqa: BLE001
        log.warning("sector_weightings(%s) falló: %s", etf, e)
        return {}


def _returns(symbols: list[str]) -> dict[str, float]:
    if not symbols:
        return {}
    try:
        df = yf.download(symbols, period="5d", interval="1d", progress=False, auto_adjust=False, threads=True, group_by="column")
        close = df["Close"] if "Close" in df else df
        if isinstance(close, pd.Series):
            close = close.to_frame(symbols[0])
        ret = close.ffill().pct_change().iloc[-1]
        return {k: float(v) for k, v in ret.items() if pd.notna(v)}
    except Exception as e:  # noqa: BLE001
        log.warning("download de %d símbolos falló: %s", len(symbols), e)
        return {}


def _day_change(symbol: str) -> tuple[float | None, str | None]:
    df = history(symbol, period="7d", interval="1d")
    if len(df) < 2:
        return None, None
    return float(df["close"].iloc[-1] / df["close"].iloc[-2] - 1), df.index[-1].strftime("%Y-%m-%d")


def analyze_fund(fund: dict, cache: dict) -> dict:
    """fund: {id, name, symbol, proxy: 'SP500'|<ETF>, hedged: bool}. cache: estado persistente."""
    proxy = (fund.get("proxy") or "SP500").upper()
    key = f"holdings:{proxy}"
    hc = cache.get(key)
    if not hc or time.time() - hc.get("ts", 0) > 5 * 86400:
        hold = sp500_holdings() if proxy == "SP500" else etf_top_holdings(proxy)
        hc = {"ts": time.time(), "data": hold[:120]}
        cache[key] = hc
    if not hc.get("sectors"):
        hc["sectors"] = etf_sectors("SPY" if proxy == "SP500" else proxy)
    holdings = hc["data"]
    index_sym = "^GSPC" if proxy == "SP500" else proxy
    idx_ret, session = _day_change(index_sym)
    fx_ret = None
    if not fund.get("hedged"):
        eurusd, _ = _day_change("EURUSD=X")
        if eurusd is not None:
            fx_ret = 1 / (1 + eurusd) - 1  # variación del dólar medida en euros
    rets = _returns([h["symbol"] for h in holdings[:100]])
    contribs = []
    covered_w = 0.0
    for h in holdings[:100]:
        r = rets.get(h["symbol"])
        if r is None:
            continue
        covered_w += h["weight"]
        contribs.append({"symbol": h["symbol"], "name": h["name"], "weight": clean(h["weight"] * 100),
                         "return_pct": clean(r * 100), "contribution_pts": clean(h["weight"] * r * 100),
                         "sector": h.get("sector")})
    pos = sorted([c for c in contribs if (c["contribution_pts"] or 0) > 0], key=lambda c: -c["contribution_pts"])[:8]
    neg = sorted([c for c in contribs if (c["contribution_pts"] or 0) < 0], key=lambda c: c["contribution_pts"])[:8]
    explained = sum(c["contribution_pts"] or 0 for c in contribs)
    sectors: dict[str, float] = {}
    for c in contribs:
        if c.get("sector"):
            sectors[c["sector"]] = sectors.get(c["sector"], 0) + (c["contribution_pts"] or 0)
    est = None
    if idx_ret is not None:
        est = ((1 + idx_ret) * (1 + (fx_ret or 0)) - 1) * 100
    nav_change, nav_date, nav = None, None, None
    if fund.get("symbol"):
        df = history(fund["symbol"], period="1mo", interval="1d")
        if len(df) >= 2:
            nav = clean(df["close"].iloc[-1])
            nav_change = clean((df["close"].iloc[-1] / df["close"].iloc[-2] - 1) * 100)
            nav_date = df.index[-1].strftime("%Y-%m-%d")
    return {
        "id": fund.get("id"), "name": fund.get("name"), "symbol": fund.get("symbol"), "proxy": proxy,
        "session_date": session, "index_change_pct": clean(idx_ret * 100) if idx_ret is not None else None,
        "fx_effect_pts": clean(fx_ret * 100) if fx_ret is not None else None,
        "estimated_change_pct": clean(est), "nav": nav, "nav_change_pct": nav_change, "nav_date": nav_date,
        "contributors_pos": pos, "contributors_neg": neg,
        "sector_weights": hc.get("sectors") or {},
        "top_holdings": [{"symbol": h["symbol"], "name": h["name"], "weight": clean(h["weight"] * 100)} for h in holdings[:25]],
        "explained_pts": clean(explained), "coverage_pct": clean(covered_w * 100),
        "rest_pts": clean((idx_ret * 100 - explained)) if idx_ret is not None else None,
        "sectors": sorted([{"sector": k, "pts": clean(v)} for k, v in sectors.items()], key=lambda x: x["pts"]),
        "method_es": (
            "Aportación de cada empresa = su peso en el índice × su variación del día. Se calculan las 100 mayores "
            f"posiciones ({covered_w * 100:.0f}% del índice); el resto se agrupa. "
            + ("El efecto divisa es la variación del dólar frente al euro: si el dólar baja, el fondo en euros baja aunque "
               "el índice no se mueva." if not fund.get("hedged") else "Fondo cubierto de divisa: sin efecto EUR/USD.")
            + " El valor liquidativo oficial se publica con un día de retraso; mientras tanto se muestra la estimación."
        ),
    }
