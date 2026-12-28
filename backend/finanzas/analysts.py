"""Opinión de los analistas y valoración crítica de esa opinión. También las notas 0-100 para «antes de comprar»."""
from __future__ import annotations

import logging
from datetime import datetime, timedelta

import pandas as pd
import yfinance as yf

from .market import clean

log = logging.getLogger("analysts")

GRADE_ES = {
    "strong buy": "Compra fuerte", "buy": "Comprar", "outperform": "Mejor que el mercado", "overweight": "Sobreponderar",
    "positive": "Positivo", "accumulate": "Acumular", "sector outperform": "Mejor que el sector", "market outperform": "Mejor que el mercado",
    "hold": "Mantener", "neutral": "Neutral", "equal-weight": "Neutral", "equal weight": "Neutral", "market perform": "Neutral",
    "sector perform": "Neutral", "peer perform": "Neutral", "in-line": "Neutral", "sector weight": "Neutral", "perform": "Neutral",
    "underweight": "Infraponderar", "underperform": "Peor que el mercado", "sell": "Vender", "reduce": "Reducir",
    "strong sell": "Venta fuerte", "negative": "Negativo",
}
ACTION_ES = {"up": "mejora", "down": "rebaja", "init": "inicia", "main": "mantiene", "reit": "reitera"}


def fetch(symbol: str) -> dict:
    """Reparto de recomendaciones (ahora y hace 3 meses) y últimos cambios de firmas concretas."""
    out: dict = {"counts": None, "previous": None, "changes": []}
    try:
        t = yf.Ticker(symbol)
        df = t.recommendations_summary
        if df is not None and not df.empty:
            def row(period):
                r = df[df["period"] == period]
                if r.empty:
                    return None
                r = r.iloc[0]
                c = {k: int(r.get(k, 0) or 0) for k in ("strongBuy", "buy", "hold", "sell", "strongSell")}
                return c if sum(c.values()) else None
            out["counts"] = row("0m") or row("-1m")
            out["previous"] = row("-3m") or row("-2m")
    except Exception as e:  # noqa: BLE001
        log.warning("Recomendaciones de %s: %s", symbol, e)
    try:
        up = yf.Ticker(symbol).upgrades_downgrades
        if up is not None and not up.empty:
            up = up.reset_index()
            up["GradeDate"] = pd.to_datetime(up["GradeDate"]).dt.tz_localize(None)
            up = up[up["GradeDate"] >= datetime.now() - timedelta(days=90)].sort_values("GradeDate", ascending=False)
            for _, r in up.head(25).iterrows():
                g = str(r.get("ToGrade") or "")
                out["changes"].append({
                    "date": r["GradeDate"].strftime("%Y-%m-%d"), "firm": str(r.get("Firm") or ""),
                    "grade": GRADE_ES.get(g.lower(), g), "action": ACTION_ES.get(str(r.get("Action") or ""), str(r.get("Action") or "")),
                    "target": clean(r.get("currentPriceTarget")) or None, "prior_target": clean(r.get("priorPriceTarget")) or None,
                })
    except Exception as e:  # noqa: BLE001
        log.warning("Cambios de analistas de %s: %s", symbol, e)
    return out


def _bull(c: dict) -> float:
    return (c["strongBuy"] + c["buy"]) / sum(c.values()) * 100


def assess(raw: dict, fund: dict, price: float | None) -> dict | None:
    """Convierte los datos en una valoración: qué dicen, cuánto fiarse y por qué."""
    counts = raw.get("counts")
    tgt, hi, lo = fund.get("target_mean"), fund.get("target_high"), fund.get("target_low")
    n = sum(counts.values()) if counts else int(fund.get("analyst_count") or 0)
    if not n:
        return None
    pros, cons, score = [], [], 50.0
    bull = _bull(counts) if counts else None
    if bull is not None:
        score += (bull - 55) * 0.5  # lo habitual es ~55-60 % de «comprar»: solo suma lo que pasa de ahí
        (pros if bull >= 65 else cons if bull < 45 else pros).append(f"{bull:.0f} % recomienda comprar ({n} analistas).")
    ch = raw.get("changes") or []
    # El objetivo medio incluye informes viejos: si las firmas que lo han revisado hace poco dicen otra cosa, mandan ellas.
    since = (datetime.now() - timedelta(days=60)).strftime("%Y-%m-%d")
    latest: dict[str, dict] = {}
    for c in ch:
        if c.get("target") and c["date"] >= since:
            latest.setdefault(c["firm"], c)
    recent = sorted(c["target"] for c in latest.values())
    recent_tgt = recent[len(recent) // 2] if len(recent) >= 3 and tgt and 0.2 < recent[len(recent) // 2] / tgt < 5 else None
    ref = recent_tgt or tgt
    if recent_tgt and abs(recent_tgt / tgt - 1) >= 0.1:
        cur = fund.get("currency") or ""
        (cons if recent_tgt < tgt else pros).append(
            f"El objetivo medio ({tgt:.0f} {cur}) va con retraso: las {len(recent)} firmas que lo han revisado en los últimos 60 días "
            f"lo ponen en torno a {recent_tgt:.0f} {cur}. Uso este dato.")
    cuts = sum(1 for c in latest.values() if c.get("prior_target") and c["target"] < c["prior_target"])
    raises = sum(1 for c in latest.values() if c.get("prior_target") and c["target"] > c["prior_target"])
    if cuts + raises >= 2 and cuts != raises:
        score += max(-10, min(10, (raises - cuts) * 2.5))
        (pros if raises > cuts else cons).append(f"Últimas revisiones de precio objetivo: {raises} al alza y {cuts} a la baja.")
    upside = (ref / price - 1) * 100 if ref and price else None
    if upside is not None:
        score += max(-25, min(25, upside * 0.8))
        if upside >= 10:
            pros.append(f"Ven margen de subida: {upside:+.0f} % hasta el precio que calculan.")
        elif upside <= 0:
            cons.append(f"El precio ya supera el objetivo medio ({upside:+.0f} %).")
        else:
            cons.append(f"Poco margen hasta el objetivo medio ({upside:+.0f} %).")
    trend = None
    if counts and raw.get("previous"):
        trend = bull - _bull(raw["previous"])
        if abs(trend) >= 4:
            score += max(-8, min(8, trend * 0.6))
            (pros if trend > 0 else cons).append(f"Su opinión {'mejora' if trend > 0 else 'empeora'} respecto a hace 3 meses ({trend:+.0f} puntos).")
    ups = sum(1 for c in ch if c["action"] == "mejora")
    downs = sum(1 for c in ch if c["action"] == "rebaja")
    if ups != downs:
        score += max(-6, min(6, (ups - downs) * 3))
        (pros if ups > downs else cons).append(f"Últimos 90 días: {ups} mejora{'s' if ups != 1 else ''} y {downs} rebaja{'s' if downs != 1 else ''} de recomendación.")
    spread = (hi - lo) / tgt * 100 if hi and lo and tgt else None
    trust = "alta"
    if n < 5:
        trust = "baja"
        cons.append(f"Solo {n} analista{'s' if n != 1 else ''}: opinión poco representativa.")
    elif spread is not None and spread > 90:
        trust = "baja"
        cons.append("Están muy en desacuerdo entre ellos: los objetivos van de un extremo a otro.")
    elif n < 12 or (spread or 0) > 55:
        trust = "media"
    score = round(max(0, min(100, score)))
    label = ("Muy favorable" if score >= 75 else "Favorable" if score >= 60 else "Mixta" if score >= 42 else "Desfavorable")
    return {
        "score": score, "label": label, "trust": trust, "n": n, "counts": counts, "bull_pct": clean(bull), "trend_pts": clean(trend),
        "upside_pct": clean(upside), "target_mean": tgt, "target_recent": clean(recent_tgt), "target_ref": clean(ref), "target_high": hi, "target_low": lo, "price": price,
        "changes": ch[:10], "pros": pros, "cons": cons,
        "note": ("Los analistas suelen ser optimistas: en la mayoría de empresas domina «comprar». Por eso la nota solo sube cuando "
                 "destacan sobre lo habitual, hay margen de precio y su opinión no empeora."),
    }


def _lerp(v, pairs) -> float:
    if v <= pairs[0][0]:
        return pairs[0][1]
    for (a, ya), (b, yb) in zip(pairs, pairs[1:]):
        if v <= b:
            return ya + (yb - ya) * (v - a) / (b - a)
    return pairs[-1][1]


def scorecard(f: dict, tech: dict | None, analyst: dict | None) -> list[dict]:
    """Seis notas de 0 a 100 (más alto = mejor para comprar) con su explicación en una frase."""
    out = []

    def add(key, name, vals, text):
        vals = [v for v in vals if v is not None]
        if vals:
            out.append({"key": key, "name": name, "score": round(sum(vals) / len(vals)), "text": text})

    pe, fpe, peg = f.get("pe"), f.get("forward_pe"), f.get("peg")
    p = fpe or pe
    if p and p > 0:
        add("precio", "Precio", [_lerp(p, [(8, 95), (15, 75), (22, 55), (35, 30), (60, 10)]),
                                 _lerp(peg, [(0.5, 95), (1, 80), (1.5, 60), (2.5, 30), (4, 10)]) if peg and peg > 0 else None],
            f"Pagas {p:.0f} veces el beneficio" + (" esperado" if fpe else "") + (f"; ajustado a su crecimiento (PEG {peg:.1f}) es "
            + ("barato." if peg < 1 else "razonable." if peg < 2 else "caro.") if peg and peg > 0 else "."))
    elif pe is None and fpe is None or (p or 0) <= 0:
        add("precio", "Precio", [20], "No tiene beneficios ahora mismo: no se puede medir con el PER.")
    rg, eg = f.get("revenue_growth"), f.get("earnings_growth")
    if rg is not None or eg is not None:
        parts = [x for x in (f"ventas {rg * 100:+.0f} %" if rg is not None else "", f"beneficio {eg * 100:+.0f} %" if eg is not None else "") if x]
        add("crecimiento", "Crecimiento", [_lerp(rg * 100, [(-10, 5), (0, 35), (8, 60), (20, 85), (40, 100)]) if rg is not None else None,
                                           _lerp(eg * 100, [(-25, 5), (0, 40), (10, 60), (30, 85), (60, 100)]) if eg is not None else None],
            "Respecto a hace un año: " + " y ".join(parts) + ".")
    pm, de = f.get("profit_margin"), f.get("debt_to_equity")
    if pm is not None or de is not None:
        parts = [x for x in (f"se queda {pm * 100:.0f} € de cada 100 que vende" if pm is not None else "",
                             ("deuda baja" if de < 50 else "deuda moderada" if de < 150 else "deuda alta") if de is not None else "") if x]
        add("calidad", "Solidez", [_lerp(pm * 100, [(-5, 5), (0, 25), (10, 55), (20, 80), (35, 100)]) if pm is not None else None,
                                   _lerp(de, [(20, 95), (60, 75), (120, 50), (250, 20), (400, 5)]) if de is not None else None],
            "; ".join(parts).capitalize() + ".")
    if analyst:
        add("analistas", "Analistas", [analyst["score"]], f"Opinión {analyst['label'].lower()}, fiabilidad {analyst['trust']}.")
    if tech:
        add("momento", "Momento", [_lerp(tech["score"], [(-4, 5), (-1.5, 30), (0, 50), (1.5, 70), (4, 95)])],
            {"alcista": "La tendencia del precio acompaña.", "bajista": "El precio viene cayendo.",
             "neutral": "Sin tendencia clara."}[tech["bias"]])
    beta = f.get("beta")
    price = (tech or {}).get("price")
    atr = ((tech or {}).get("indicators") or {}).get("atr")
    vol = atr / price * 100 if atr and price else None
    if beta is not None or vol is not None:
        add("estabilidad", "Estabilidad", [_lerp(beta, [(0.5, 95), (1, 70), (1.5, 45), (2.2, 15)]) if beta is not None else None,
                                           _lerp(vol, [(1, 95), (2, 70), (3.5, 40), (6, 10)]) if vol is not None else None],
            f"Se mueve de media un {vol:.1f} % al día." if vol is not None else f"Beta {beta:.1f} (1 = como el mercado).")
    for s in out:
        s["text"] = s["text"].replace(".0 ", " ")
    return out
