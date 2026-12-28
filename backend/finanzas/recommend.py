"""Combina técnico + fundamentales + noticias en una señal explicada.

La regla personal de "no vender por debajo de X% de beneficio" se aplica en el
móvil, que es el único que conoce tus precios de compra.
"""
from __future__ import annotations

from datetime import datetime, timedelta, timezone

IMPACT_W = {"alto": 3, "medio": 2, "bajo": 1}
VERIF_W = {"oficial": 1.0, "confirmado": 1.0, "una_fuente": 0.6, "rumor": 0.3}


def _clamp(x, lo=-1.0, hi=1.0):
    return max(lo, min(hi, x))


def news_sentiment(symbol: str, news: list[dict]) -> tuple[float | None, list[dict]]:
    cutoff = datetime.now(timezone.utc) - timedelta(hours=48)
    rel = []
    for n in news:
        if symbol not in (n.get("tickers") or []) or n.get("relation") == "ninguna":
            continue
        try:
            if datetime.fromisoformat(n["published"]) < cutoff:
                continue
        except Exception:  # noqa: BLE001
            pass
        rel.append(n)
    if not rel:
        return None, []
    tw, acc = 0.0, 0.0
    for n in rel:
        w = IMPACT_W.get(n.get("impact"), 1) * VERIF_W.get(n.get("verification"), 0.5)
        if n.get("relation") == "indirecta":
            w *= 0.6
        tw += w
        acc += w * float(n.get("sentiment") or 0)
    return (acc / tw if tw else None), sorted(rel, key=lambda n: -IMPACT_W.get(n.get("impact"), 1))[:5]


def signal(symbol: str, tech: dict | None, fund: dict | None, news: list[dict]) -> dict:
    reasons, risks, parts = [], [], {}
    # técnico
    t = None
    if tech:
        t = _clamp(tech["score"] / 4)
        parts["tecnico"] = round(t, 2)
        top = sorted(tech["signals"], key=lambda s: -abs(s["weight"]))[:3]
        for s in top:
            (reasons if s["weight"] > 0 else risks).append(f"Técnico: {s['text']}")
    # fundamentales
    f = None
    if fund:
        comps = []
        am = fund.get("analyst_mean")
        if am:
            comps.append(_clamp((3 - am) / 2))
            label = {1: "compra fuerte", 2: "compra", 3: "mantener", 4: "venta", 5: "venta fuerte"}.get(round(am), "")
            (reasons if am < 2.6 else risks if am > 3.4 else reasons).append(
                f"Consenso de {int(fund.get('analyst_count') or 0)} analistas: {am:.1f}/5 ({label}).")
        price = fund.get("ref_price") or (tech or {}).get("price")
        tgt = fund.get("target_mean")
        if price and tgt:
            up = (tgt / price - 1)
            comps.append(_clamp(up / 0.3))
            (reasons if up > 0.1 else risks if up < -0.05 else reasons).append(
                f"Precio objetivo medio {tgt:.2f} ({up * 100:+.0f}% sobre el precio actual, en la divisa de cotización).")
        peg = fund.get("peg")
        if peg:
            comps.append(0.3 if peg < 1 else -0.3 if peg > 2.5 else 0)
        eg, rg = fund.get("earnings_growth"), fund.get("revenue_growth")
        if eg is not None and rg is not None:
            if eg < 0 and rg < 0:
                comps.append(-0.6)
                risks.append(f"Beneficios ({eg * 100:+.0f}%) y ventas ({rg * 100:+.0f}%) cayendo.")
            elif eg > 0.15 and rg > 0.1:
                comps.append(0.4)
                reasons.append(f"Crecimiento sólido: beneficios {eg * 100:+.0f}%, ventas {rg * 100:+.0f}%.")
        if comps:
            f = _clamp(sum(comps) / len(comps))
            parts["fundamental"] = round(f, 2)
    # noticias
    n, top_news = news_sentiment(symbol, news)
    if n is not None:
        parts["noticias"] = round(n, 2)
        for x in top_news[:2]:
            txt = f"Noticia ({x.get('impact')}, {x.get('verification')}): {x.get('summary_es') or x.get('title')}"
            (reasons if (x.get("sentiment") or 0) > 0 else risks).append(txt)
    weights = {"tecnico": 0.45, "fundamental": 0.35, "noticias": 0.2}
    used = {k: v for k, v in parts.items()}
    tw = sum(weights[k] for k in used) or 1
    total = sum(weights[k] * v for k, v in used.items()) / tw if used else 0
    action = "comprar" if total >= 0.35 else "vender" if total <= -0.35 else "mantener"
    agree = len({1 if v > 0.15 else -1 if v < -0.15 else 0 for v in used.values()}) == 1 and len(used) > 1
    conf = "alta" if abs(total) > 0.5 and agree else "media" if abs(total) > 0.25 else "baja"
    deteriorating = bool(
        (fund and (fund.get("earnings_growth") or 0) < 0 and (fund.get("revenue_growth") or 0) < 0)
        or (tech and tech["bias"] == "bajista" and any(tl.get("broken") and tl["kind"] == "soporte" for tl in tech["trendlines"]))
        or (n is not None and n < -0.5)
    )
    return {
        "action": action, "score": round(total, 3), "confidence": conf, "components": parts,
        "reasons": reasons[:6], "risks": risks[:6], "deteriorating": deteriorating,
        "method_es": ("Puntuación = 45% técnico + 35% fundamentales (consenso, precio objetivo, PEG, crecimiento) + 20% "
                      "noticias (sentimiento ponderado por impacto y fiabilidad). ≥0,35 comprar, ≤-0,35 vender, en medio "
                      "mantener. Tu regla de beneficio mínimo se aplica después en el móvil."),
    }
