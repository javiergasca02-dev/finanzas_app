"""Análisis técnico explicable.

Cada resultado incluye el método usado y, para los patrones, por qué se ha
identificado o descartado. Nada de cajas negras: todo son reglas que se pueden
comprobar sobre el gráfico.
"""
from __future__ import annotations

import numpy as np
import pandas as pd

from .market import clean

PIVOT_WINDOW = 5  # sesiones a cada lado para considerar un máximo/mínimo local

METHOD_ES = (
    "Soportes y resistencias: se buscan máximos y mínimos locales (un día es mínimo local si es el más bajo de las "
    f"{PIVOT_WINDOW} sesiones anteriores y posteriores). Los que caen a menos de ~1% (o media ATR) entre sí se agrupan "
    "en una zona; cuantos más toques y más recientes, más fuerte la zona. "
    "Líneas de tendencia: se prueban todas las parejas de mínimos (o máximos) locales de los últimos 6 meses y se "
    "queda la línea que más veces toca el precio sin que los cierres la atraviesen. "
    "Indicadores: medias móviles 20/50/200, RSI 14 (Wilder), MACD 12/26/9, Bandas de Bollinger 20/2, volumen frente a "
    "su media de 20 sesiones y OBV. Los patrones se validan con reglas numéricas explícitas; los que no cumplen "
    "se listan como descartados con el motivo."
)


# ------------------------------------------------------------------ indicadores
def rsi(close: pd.Series, n: int = 14) -> pd.Series:
    d = close.diff()
    up = d.clip(lower=0).ewm(alpha=1 / n, adjust=False).mean()
    dn = (-d.clip(upper=0)).ewm(alpha=1 / n, adjust=False).mean()
    rs = up / dn.replace(0, np.nan)
    return 100 - 100 / (1 + rs)


def macd(close: pd.Series):
    e12 = close.ewm(span=12, adjust=False).mean()
    e26 = close.ewm(span=26, adjust=False).mean()
    line = e12 - e26
    sig = line.ewm(span=9, adjust=False).mean()
    return line, sig


def atr(df: pd.DataFrame, n: int = 14) -> pd.Series:
    h, l, c = df["high"], df["low"], df["close"]
    tr = pd.concat([h - l, (h - c.shift()).abs(), (l - c.shift()).abs()], axis=1).max(axis=1)
    return tr.ewm(alpha=1 / n, adjust=False).mean()


def pivots(series: pd.Series, kind: str, k: int = PIVOT_WINDOW) -> list[int]:
    vals = series.values
    out = []
    for i in range(k, len(vals) - k):
        win = vals[i - k : i + k + 1]
        if kind == "high" and vals[i] == win.max():
            out.append(i)
        elif kind == "low" and vals[i] == win.min():
            out.append(i)
    return out


def _d(idx) -> str:
    return pd.Timestamp(idx).strftime("%Y-%m-%d")


# ------------------------------------------------------------------ niveles
def levels(df: pd.DataFrame, cur: float, a: float) -> list[dict]:
    recent = df.tail(260)
    hi = pivots(recent["high"], "high")
    lo = pivots(recent["low"], "low")
    pts = [(float(recent["high"].iloc[i]), recent.index[i], "max") for i in hi]
    pts += [(float(recent["low"].iloc[i]), recent.index[i], "min") for i in lo]
    if not pts:
        return []
    tol = max(a * 0.5, cur * 0.01)
    pts.sort(key=lambda x: x[0])
    clusters: list[list] = [[pts[0]]]
    for p in pts[1:]:
        if p[0] - np.mean([q[0] for q in clusters[-1]]) <= tol:
            clusters[-1].append(p)
        else:
            clusters.append([p])
    n = len(recent)
    out = []
    for cl in clusters:
        prices = [c[0] for c in cl]
        dates = sorted(c[1] for c in cl)
        level = float(np.mean(prices))
        last = dates[-1]
        age = n - recent.index.get_loc(last)
        recency = max(0.0, 1 - age / n)
        strength = len(cl) + recency * 1.5
        kind = "soporte" if level < cur else "resistencia"
        dist = (level / cur - 1) * 100
        fechas = ", ".join(_d(x) for x in dates[-4:])
        expl = (
            f"Zona {level:.2f} (±{tol:.2f}): el precio giró aquí {len(cl)} "
            f"{'vez' if len(cl) == 1 else 'veces'} ({fechas}). Está a {dist:+.1f}% del precio actual. "
            + ("Por debajo del precio: actúa como soporte (zona donde en el pasado aparecieron compradores)."
               if kind == "soporte" else
               "Por encima del precio: actúa como resistencia (zona donde en el pasado aparecieron vendedores).")
            + (" Zona fuerte: varios toques." if len(cl) >= 3 else " Zona débil: pocos toques, fiabilidad baja." if len(cl) == 1 else "")
        )
        out.append({
            "price": clean(level), "low": clean(min(prices)), "high": clean(max(prices)), "kind": kind,
            "touches": len(cl), "last_touch": _d(last), "first_touch": _d(dates[0]),
            "strength": clean(strength), "distance_pct": clean(dist), "explanation": expl,
        })
    sup = sorted([x for x in out if x["kind"] == "soporte"], key=lambda x: (-x["price"]))
    res = sorted([x for x in out if x["kind"] == "resistencia"], key=lambda x: x["price"])
    # los 3 más cercanos y los 2 más fuertes adicionales de cada lado
    def pick(lst):
        near = lst[:3]
        strong = sorted([x for x in lst if x not in near], key=lambda x: -x["strength"])[:2]
        return near + strong
    return pick(sup) + pick(res)


# ------------------------------------------------------------------ tendencias
def _best_line(df: pd.DataFrame, kind: str, lookback: int = 130):
    d = df.tail(lookback)
    col = "low" if kind == "soporte" else "high"
    piv = pivots(d[col], "low" if kind == "soporte" else "high", k=3)
    closes = d["close"].values
    vals = d[col].values
    best = None
    for a_i in range(len(piv)):
        for b_i in range(a_i + 1, len(piv)):
            i, j = piv[a_i], piv[b_i]
            if j - i < 8:
                continue
            slope = (vals[j] - vals[i]) / (j - i)
            xs = np.arange(i, len(d))
            line = vals[i] + slope * (xs - i)
            seg = closes[i:]
            if kind == "soporte":
                viol = np.sum(seg < line * 0.985)
            else:
                viol = np.sum(seg > line * 1.015)
            if viol > max(1, 0.04 * len(seg)):
                continue
            near = np.abs(vals[i:] - line) <= line * 0.012
            touches = int(near.sum())
            score = touches + j / len(d)  # preferir líneas con anclajes recientes
            if best is None or score > best[0]:
                best = (score, i, j, slope, touches, int(viol))
    if best is None:
        return None
    _, i, j, slope, touches, viol = best
    start_p = float(vals[i])
    end_idx = len(d) - 1
    end_p = start_p + slope * (end_idx - i)
    pct_month = slope * 21 / start_p * 100
    cur = float(closes[-1])
    broken = cur < end_p * 0.985 if kind == "soporte" else cur > end_p * 1.015
    direction = "alcista" if slope > 0 else "bajista" if slope < 0 else "lateral"
    expl = (
        f"Línea de {kind} {direction} que une los {'mínimos' if kind == 'soporte' else 'máximos'} del "
        f"{_d(d.index[i])} ({start_p:.2f}) y del {_d(d.index[j])} ({float(vals[j]):.2f}); "
        f"el precio se ha apoyado en ella {touches} veces y los cierres solo la han cruzado {viol} veces. "
        f"Pendiente {pct_month:+.1f}% al mes. Hoy pasa por {end_p:.2f}."
        + (" ⚠️ El precio la ha roto: la tendencia podría estar cambiando." if broken else "")
    )
    return {
        "kind": kind, "direction": direction,
        "start_date": _d(d.index[i]), "start_price": clean(start_p),
        "anchor_date": _d(d.index[j]), "anchor_price": clean(float(vals[j])),
        "end_date": _d(d.index[end_idx]), "end_price": clean(end_p),
        "slope_pct_month": clean(pct_month), "touches": touches, "broken": bool(broken), "explanation": expl,
    }


# ------------------------------------------------------------------ patrones
def _pattern(name, ok, confidence, explanation, why):
    return {"name": name, "status": "identificado" if ok else "descartado",
            "confidence": confidence if ok else None, "explanation": explanation, "why": why}


def patterns(df: pd.DataFrame, ind: dict, lvls: list[dict], tsup, tres) -> list[dict]:
    out = []
    c = df["close"]
    cur = float(c.iloc[-1])
    d = df.tail(120)
    hi = pivots(d["high"], "high")
    lo = pivots(d["low"], "low")
    H = [(i, float(d["high"].iloc[i])) for i in hi]
    L = [(i, float(d["low"].iloc[i])) for i in lo]

    # 1. Estructura de tendencia (máximos y mínimos crecientes/decrecientes)
    if len(H) >= 2 and len(L) >= 2:
        hh = H[-1][1] > H[-2][1]
        hl = L[-1][1] > L[-2][1]
        if hh and hl:
            out.append(_pattern("Tendencia alcista (máximos y mínimos crecientes)", True, "media",
                                "Los dos últimos máximos y mínimos locales son cada vez más altos (teoría de Dow).",
                                f"Máximos {H[-2][1]:.2f}→{H[-1][1]:.2f} y mínimos {L[-2][1]:.2f}→{L[-1][1]:.2f}, ambos subiendo."))
        elif not hh and not hl:
            out.append(_pattern("Tendencia bajista (máximos y mínimos decrecientes)", True, "media",
                                "Los dos últimos máximos y mínimos locales son cada vez más bajos (teoría de Dow).",
                                f"Máximos {H[-2][1]:.2f}→{H[-1][1]:.2f} y mínimos {L[-2][1]:.2f}→{L[-1][1]:.2f}, ambos bajando."))
        else:
            out.append(_pattern("Tendencia definida", False, None,
                                "Para hablar de tendencia, máximos y mínimos deben moverse en la misma dirección.",
                                f"Máximos {'suben' if hh else 'bajan'} pero mínimos {'suben' if hl else 'bajan'}: estructura mixta/lateral."))

    # 2. Cruces de medias
    s50, s200 = ind["_s50"], ind["_s200"]
    if s200.notna().sum() > 20:
        diff = (s50 - s200).dropna().tail(20)
        crossed_up = len(diff) > 1 and diff.iloc[0] < 0 < diff.iloc[-1]
        crossed_dn = len(diff) > 1 and diff.iloc[0] > 0 > diff.iloc[-1]
        out.append(_pattern("Cruce dorado (media 50 cruza al alza la 200)", crossed_up, "media",
                            "Señal clásica de cambio a tendencia alcista de medio plazo; es lenta y llega tarde.",
                            "La media de 50 sesiones ha pasado por encima de la de 200 en el último mes." if crossed_up
                            else "No ha habido cruce al alza de la media 50 sobre la 200 en las últimas 20 sesiones."))
        out.append(_pattern("Cruce de la muerte (media 50 cruza a la baja la 200)", crossed_dn, "media",
                            "Señal clásica de deterioro de medio plazo; es lenta y llega tarde.",
                            "La media de 50 ha caído por debajo de la de 200 en el último mes." if crossed_dn
                            else "No ha habido cruce a la baja en las últimas 20 sesiones."))

    # 3. Doble suelo / doble techo
    def double(points, kind):
        name = "Doble suelo" if kind == "low" else "Doble techo"
        if len(points) < 2:
            return _pattern(name, False, None, "", "No hay suficientes giros en los últimos 6 meses.")
        (i1, p1), (i2, p2) = sorted(points, key=lambda x: x[1] if kind == "low" else -x[1])[:2]
        if i1 > i2:
            (i1, p1), (i2, p2) = (i2, p2), (i1, p1)
        sep = i2 - i1
        diff_pct = abs(p1 / p2 - 1) * 100
        between = d["high"].iloc[i1:i2 + 1].max() if kind == "low" else d["low"].iloc[i1:i2 + 1].min()
        depth = (between / max(p1, p2) - 1) * 100 if kind == "low" else (1 - between / min(p1, p2)) * 100
        conds = [diff_pct <= 3, sep >= 10, depth >= 5]
        ok = all(conds)
        confirmed = ok and (cur > between if kind == "low" else cur < between)
        why = (f"Los dos {'mínimos' if kind == 'low' else 'máximos'} más extremos ({p1:.2f} el {_d(d.index[i1])} y "
               f"{p2:.2f} el {_d(d.index[i2])}) difieren un {diff_pct:.1f}% (regla ≤3%: {'sí' if conds[0] else 'no'}), "
               f"separados {sep} sesiones (regla ≥10: {'sí' if conds[1] else 'no'}) y con un "
               f"{'rebote' if kind == 'low' else 'retroceso'} intermedio del {depth:.1f}% (regla ≥5%: {'sí' if conds[2] else 'no'}).")
        if ok:
            why += (f" Línea clave (neckline) en {between:.2f}: " +
                    ("ya superada, patrón confirmado." if confirmed else "aún no superada, patrón pendiente de confirmar."))
        expl = ("Dos caídas a un mismo nivel que no logran perforarlo: suele indicar agotamiento vendedor."
                if kind == "low" else
                "Dos subidas a un mismo nivel que no logran superarlo: suele indicar agotamiento comprador.")
        p = _pattern(name, ok, "alta" if confirmed else "baja", expl, why)
        p["confirmed"] = bool(confirmed)
        p["neckline"] = clean(between)
        return p

    out.append(double(L, "low"))
    out.append(double(H, "high"))

    # 4. Hombro-cabeza-hombro
    if len(H) >= 3:
        (i1, l), (i2, h), (i3, r) = H[-3:]
        cond = [h > l * 1.03 and h > r * 1.03, abs(l / r - 1) <= 0.05]
        ok = all(cond)
        neck = float(d["low"].iloc[i1:i3 + 1].min())
        why = (f"Últimos tres máximos: {l:.2f}, {h:.2f}, {r:.2f}. Cabeza ≥3% sobre ambos hombros: "
               f"{'sí' if cond[0] else 'no'}; hombros parecidos (±5%): {'sí' if cond[1] else 'no'}.")
        if ok:
            why += f" Neckline {neck:.2f}: " + ("perforada, patrón activado." if cur < neck else "sin perforar todavía.")
        out.append(_pattern("Hombro-cabeza-hombro (giro bajista)", ok, "alta" if ok and cur < neck else "baja",
                            "Tres picos con el central más alto: patrón de agotamiento de una subida.", why))

    # 5. Triángulos / canal (usa las líneas de tendencia)
    if tsup and tres:
        ss, rs = tsup["slope_pct_month"] or 0, tres["slope_pct_month"] or 0
        name, ok, why = "Triángulo / canal", False, ""
        if abs(rs) < 1 and ss > 1:
            name, ok, why = "Triángulo ascendente", True, f"Resistencia plana ({rs:+.1f}%/mes) y soporte subiendo ({ss:+.1f}%/mes): compradores cada vez más agresivos; suele romper al alza."
        elif rs < -1 and abs(ss) < 1:
            name, ok, why = "Triángulo descendente", True, f"Soporte plano ({ss:+.1f}%/mes) y resistencia bajando ({rs:+.1f}%/mes): vendedores presionan; suele romper a la baja."
        elif rs < -1 and ss > 1:
            name, ok, why = "Triángulo simétrico", True, f"Soporte subiendo ({ss:+.1f}%/mes) y resistencia bajando ({rs:+.1f}%/mes): compresión; la ruptura marca la dirección."
        elif abs(ss - rs) < 1.5 and abs(ss) >= 1:
            name, ok, why = f"Canal {'alcista' if ss > 0 else 'bajista'}", True, f"Soporte ({ss:+.1f}%/mes) y resistencia ({rs:+.1f}%/mes) casi paralelos."
        else:
            why = f"Pendientes soporte {ss:+.1f}%/mes y resistencia {rs:+.1f}%/mes: ni convergen ni son paralelas."
        out.append(_pattern(name, ok, "media", "Figura formada por las dos líneas de tendencia.", why))

    # 6. Ruptura de resistencia con volumen
    prev = df.iloc[:-3]
    if len(prev) > 60:
        prev_res = [x for x in levels(prev, float(prev["close"].iloc[-1]), float(atr(prev).iloc[-1])) if x["kind"] == "resistencia"]
        vr = ind.get("volume_ratio") or 0
        if prev_res:
            r0 = prev_res[0]["price"]
            ok = cur > r0 * 1.01 and vr >= 1.5
            why = (f"Resistencia previa en {r0:.2f}; precio actual {cur:.2f} ({(cur / r0 - 1) * 100:+.1f}%), "
                   f"volumen {vr:.1f}× su media (regla: superar >1% con volumen ≥1,5×).")
            out.append(_pattern("Ruptura de resistencia con volumen", ok, "alta" if vr >= 2 else "media",
                                "Una ruptura con volumen alto es más fiable: indica participación real de compradores.", why))

    # 7. RSI extremos y divergencias
    r = ind["_rsi"]
    rv = float(r.iloc[-1]) if r.notna().any() else 50
    out.append(_pattern("Sobrecompra (RSI > 70)", rv > 70, "media",
                        "Subida muy rápida; aumenta la probabilidad de recogida de beneficios a corto plazo.", f"RSI 14 = {rv:.0f}."))
    out.append(_pattern("Sobreventa (RSI < 30)", rv < 30, "media",
                        "Caída muy rápida; aumenta la probabilidad de rebote técnico a corto plazo.", f"RSI 14 = {rv:.0f}."))
    if len(L) >= 2:
        (a_i, a_p), (b_i, b_p) = L[-2], L[-1]
        ra, rb = float(r.iloc[-len(d) + a_i]), float(r.iloc[-len(d) + b_i])
        ok = b_p < a_p and rb > ra
        out.append(_pattern("Divergencia alcista RSI", ok, "media",
                            "El precio marca un mínimo más bajo pero el RSI no: la fuerza vendedora se agota.",
                            f"Mínimos de precio {a_p:.2f}→{b_p:.2f}; RSI {ra:.0f}→{rb:.0f}."))
    if len(H) >= 2:
        (a_i, a_p), (b_i, b_p) = H[-2], H[-1]
        ra, rb = float(r.iloc[-len(d) + a_i]), float(r.iloc[-len(d) + b_i])
        ok = b_p > a_p and rb < ra
        out.append(_pattern("Divergencia bajista RSI", ok, "media",
                            "El precio marca un máximo más alto pero el RSI no: la fuerza compradora se agota.",
                            f"Máximos de precio {a_p:.2f}→{b_p:.2f}; RSI {ra:.0f}→{rb:.0f}."))

    # 8. Compresión de Bollinger
    bw = ind["_bw"].dropna()
    if len(bw) > 120:
        pct = (bw.tail(126) < bw.iloc[-1]).mean() * 100
        ok = pct <= 10
        out.append(_pattern("Compresión de volatilidad (Bollinger)", ok, "media",
                            "Las bandas muy estrechas suelen preceder a un movimiento fuerte (sin indicar dirección).",
                            f"Ancho de bandas actual en el percentil {pct:.0f} de los últimos 6 meses (regla ≤10)."))
    return out


# ------------------------------------------------------------------ principal
def analyze(df: pd.DataFrame) -> dict | None:
    if df is None or len(df) < 60:
        return None
    c = df["close"]
    cur = float(c.iloc[-1])
    s20, s50, s200 = c.rolling(20).mean(), c.rolling(50).mean(), c.rolling(200).mean()
    r = rsi(c)
    ml, ms = macd(c)
    a = atr(df)
    std = c.rolling(20).std()
    bb_u, bb_l = s20 + 2 * std, s20 - 2 * std
    vol = df["volume"] if "volume" in df else pd.Series(0, index=df.index)
    vavg = vol.rolling(20).mean()
    vr = float(vol.iloc[-1] / vavg.iloc[-1]) if vavg.iloc[-1] else None
    obv = (np.sign(c.diff().fillna(0)) * vol).cumsum()
    obv_slope = np.polyfit(np.arange(20), obv.tail(20).values, 1)[0] if len(obv) >= 20 else 0
    ind = {
        "price": clean(cur),
        "sma20": clean(s20.iloc[-1]), "sma50": clean(s50.iloc[-1]), "sma200": clean(s200.iloc[-1]),
        "rsi": clean(r.iloc[-1]), "macd": clean(ml.iloc[-1]), "macd_signal": clean(ms.iloc[-1]),
        "bb_upper": clean(bb_u.iloc[-1]), "bb_lower": clean(bb_l.iloc[-1]), "atr": clean(a.iloc[-1]),
        "volume_ratio": clean(vr), "obv_trend": "acumulación" if obv_slope > 0 else "distribución",
        "change_1d": clean((c.iloc[-1] / c.iloc[-2] - 1) * 100),
        "change_1w": clean((c.iloc[-1] / c.iloc[-6] - 1) * 100) if len(c) > 6 else None,
        "change_1m": clean((c.iloc[-1] / c.iloc[-22] - 1) * 100) if len(c) > 22 else None,
        "change_ytd": None,
        "_s50": s50, "_s200": s200, "_rsi": r, "_bw": (bb_u - bb_l) / s20,
    }
    try:
        y0 = c[c.index.year == c.index[-1].year].iloc[0]
        ind["change_ytd"] = clean((cur / y0 - 1) * 100)
    except Exception:  # noqa: BLE001
        pass

    lv = levels(df, cur, float(a.iloc[-1]))
    tsup = _best_line(df, "soporte")
    tres = _best_line(df, "resistencia")
    pats = patterns(df, ind, lv, tsup, tres)

    # ------------------------------------------------ señales y puntuación
    sig = []

    def add(w, txt):
        sig.append({"weight": w, "text": txt})

    if ind["sma200"]:
        add(1 if cur > ind["sma200"] else -1,
            f"Precio {'por encima' if cur > ind['sma200'] else 'por debajo'} de la media de 200 sesiones ({ind['sma200']:.2f}): "
            f"tendencia de fondo {'alcista' if cur > ind['sma200'] else 'bajista'}.")
    if ind["sma50"] and ind["sma200"]:
        add(0.5 if ind["sma50"] > ind["sma200"] else -0.5,
            f"Media 50 {'sobre' if ind['sma50'] > ind['sma200'] else 'bajo'} la media 200.")
    if ind["macd"] is not None and ind["macd_signal"] is not None:
        up = ind["macd"] > ind["macd_signal"]
        add(0.5 if up else -0.5, f"MACD {'por encima' if up else 'por debajo'} de su señal: impulso {'positivo' if up else 'negativo'}.")
    rv = ind["rsi"] or 50
    if rv < 30:
        add(1, f"RSI {rv:.0f}: sobreventa, posible rebote.")
    elif rv > 70:
        add(-1, f"RSI {rv:.0f}: sobrecompra, posible corrección.")
    sups = [x for x in lv if x["kind"] == "soporte"]
    ress = [x for x in lv if x["kind"] == "resistencia"]
    if sups and abs(sups[0]["distance_pct"]) <= 2:
        add(0.5, f"Cerca de soporte ({sups[0]['price']:.2f}): zona donde históricamente aparecen compradores.")
    if ress and abs(ress[0]["distance_pct"]) <= 2:
        add(-0.5, f"Cerca de resistencia ({ress[0]['price']:.2f}): zona donde históricamente aparecen vendedores.")
    if tsup and tsup["broken"]:
        add(-1, "Rotura de la línea de tendencia de soporte.")
    if tres and tres["broken"]:
        add(1, "Rotura al alza de la línea de tendencia de resistencia.")
    weights = {
        "Tendencia alcista (máximos y mínimos crecientes)": 1, "Tendencia bajista (máximos y mínimos decrecientes)": -1,
        "Cruce dorado (media 50 cruza al alza la 200)": 1, "Cruce de la muerte (media 50 cruza a la baja la 200)": -1,
        "Doble suelo": 1.5, "Doble techo": -1.5, "Hombro-cabeza-hombro (giro bajista)": -1.5,
        "Ruptura de resistencia con volumen": 1, "Divergencia alcista RSI": 0.75, "Divergencia bajista RSI": -0.75,
        "Triángulo ascendente": 0.5, "Triángulo descendente": -0.5,
    }
    for p in pats:
        if p["status"] == "identificado" and p["name"] in weights:
            w = weights[p["name"]]
            if p["name"] in ("Doble suelo", "Doble techo") and not p.get("confirmed"):
                w *= 0.4
            add(w, f"Patrón: {p['name']}.")
    if vr and vr >= 1.8 and ind["change_1d"] is not None:
        add(0.5 if ind["change_1d"] > 0 else -0.5,
            f"Volumen {vr:.1f}× la media en un día {'alcista' if ind['change_1d'] > 0 else 'bajista'}: movimiento con convicción.")
    score = round(sum(s["weight"] for s in sig), 2)
    for k in [k for k in ind if k.startswith("_")]:
        ind.pop(k)
    return {
        "as_of": _d(df.index[-1]),
        "price": clean(cur),
        "indicators": ind,
        "levels": lv,
        "trendlines": [t for t in (tsup, tres) if t],
        "patterns": sorted(pats, key=lambda p: p["status"] != "identificado"),
        "signals": sig,
        "score": score,
        "bias": "alcista" if score >= 1.5 else "bajista" if score <= -1.5 else "neutral",
        "method_es": METHOD_ES,
    }
