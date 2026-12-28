"""Prueba de extremo a extremo sin red: datos sintéticos e IA simulada.

Ejecutar: cd backend && python -m pytest -q   (o python tests/test_offline.py)
"""
import json
import os
import sys
from datetime import datetime, timezone

import numpy as np
import pandas as pd

sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))

from finanzas import agenda, analysts, crypto, funds, llm, main, market, news  # noqa: E402


def fake_history(symbol, period="1y", interval="1d", prepost=False):
    seed = abs(hash(symbol)) % 1000
    rng = np.random.default_rng(seed)
    n = 450
    idx = pd.bdate_range(end=pd.Timestamp.today().normalize(), periods=n)
    c = 100 * np.exp(np.cumsum(rng.normal(0.0006, 0.018, n))) + 8 * np.sin(np.arange(n) / 13)
    return pd.DataFrame({"open": c, "high": c * 1.012, "low": c * 0.988, "close": c,
                         "volume": rng.integers(1_000_000, 4_000_000, n)}, index=idx)


def fake_info(symbol):
    return {"longName": f"{symbol} Corp", "trailingPE": 38.2, "forwardPE": 27.5, "trailingPegRatio": 1.3,
            "recommendationMean": 1.8, "numberOfAnalystOpinions": 45, "targetMeanPrice": 260, "revenueGrowth": 0.5,
            "earningsGrowth": 0.6, "regularMarketPrice": 200, "postMarketPrice": 203, "postMarketChangePercent": 1.5,
            "preMarketPrice": 199, "preMarketChangePercent": -0.5, "currency": "USD"}


def fake_gather(stocks, entornos, general, full=True, drivers=None):
    now = datetime.now(timezone.utc).isoformat()
    base = []
    for s in stocks:
        base += [
            {"raw_id": s["symbol"] + "1", "title": f"{s['symbol']} beats earnings expectations, revenue surges",
             "url": "https://reuters.com/x", "source": "Reuters", "published": now, "snippet": "", "origin": "empresa", "hint": s["symbol"]},
            {"raw_id": s["symbol"] + "2", "title": f"{s['symbol']} beats earnings expectations as revenue surges",
             "url": "https://cnbc.com/x", "source": "CNBC", "published": now, "snippet": "", "origin": "yahoo", "hint": s["symbol"]},
            {"raw_id": s["symbol"] + "3", "title": "Trump reportedly considering new chip export ban to China",
             "url": "https://x.com/y", "source": "X", "published": now, "snippet": "", "origin": "figuras", "hint": s["symbol"]},
        ]
    for d in drivers or []:
        base.append({"raw_id": "d" + d["symbol"], "title": f"{d['name']} shares slide after weak iPhone demand",
                     "url": "https://reuters.com/z", "source": "Reuters", "published": now, "snippet": "", "origin": "fondo", "hint": d["symbol"]})
    base.append({"raw_id": "m1", "title": "Wall Street closes higher on tech rally", "url": "https://apnews.com",
                 "source": "AP News", "published": now, "snippet": "", "origin": "macro", "hint": None})
    return base


class FakeLLM(llm.LLMChain):
    def chat(self, messages, temperature=0.2, max_tokens=2500, skip=None):
        self.calls += 1
        u = messages[-1]["content"]
        if "Noticias:" in u:
            ids = [line.split('"id":"')[1].split('"')[0] for line in u.splitlines() if '"id":"' in line]
            res = []
            for i in ids:
                res.append({"id": i, "tickers": ["NVDA"], "relacion": "directa", "categoria": "resultados",
                            "sentimiento": 0.6, "impacto": "alto", "es_rumor": "Trump" in u and i.endswith("3"),
                            "figuras": [], "resumen_es": "Resumen", "por_que_es": "Porque sí"})
            return json.dumps(res), "fake/model"
        if "Empresa:" in u:
            return json.dumps({"clientes": ["Microsoft"], "proveedores": ["TSMC"], "materias": [], "competidores": ["AMD"],
                               "reguladores": ["BIS"], "figuras": ["Trump"], "keywords": ["AI chips"]}), "fake/model"
        if "texto" in u:
            return '{"texto": "El fondo subió por la tecnología."}', "fake/model"
        return json.dumps({"titular": "Ok", "situacion": "s", "grafico": "g", "fundamentales": "f",
                           "noticias_entorno": "n", "riesgos": "r", "vigilar": ["x"], "conclusion": "c",
                           "mercado": "m", "cartera": [], "agenda": [], "atencion": []}), "fake/model"


def test_end_to_end(monkeypatch=None):
    market.history = fake_history
    market.info = fake_info
    market.market_snapshot = lambda: [{"symbol": "ES=F", "name": "Futuro S&P 500", "price": 6000, "change_pct": 0.4}]
    main.market = market
    news.gather = fake_gather
    funds.sp500_holdings = lambda: [{"symbol": "NVDA", "name": "Nvidia", "weight": 0.07, "sector": "IT"},
                                    {"symbol": "AAPL", "name": "Apple", "weight": 0.06, "sector": "IT"}]
    funds._returns = lambda syms: {"NVDA": 0.03, "AAPL": -0.01}
    funds.history = fake_history
    main.LLMChain = FakeLLM
    funds.etf_sectors = lambda etf: {"Tecnología": 34.0, "Finanzas": 13.0}
    soon = str(agenda._today() + __import__("datetime").timedelta(days=3))
    agenda.company_events = lambda sym: {"earnings": soon, "earnings_time": "22:20", "eps": 0.84, "revenue": 54e9, "currency": "USD", "estimate": False}
    agenda._forexfactory = lambda: []
    agenda._yahoo_macro = lambda: []
    analysts.fetch = lambda sym: {"counts": {"strongBuy": 10, "buy": 40, "hold": 6, "sell": 1, "strongSell": 0},
                                  "previous": {"strongBuy": 8, "buy": 36, "hold": 12, "sell": 1, "strongSell": 0},
                                  "changes": [{"date": soon, "firm": "X", "grade": "Comprar", "action": "mejora", "target": 250, "prior_target": 200}]}
    cfg = {"stocks": [{"symbol": "NVDA", "name": "NVIDIA", "role": "cartera", "important": True},
                      {"symbol": "AMD", "name": "AMD", "role": "favorito"}],
           "funds": [{"id": "f1", "name": "Fondo S&P 500", "symbol": "0PTEST", "proxy": "SP500"}]}
    state = {}
    out = main.run(cfg, state)
    s = json.dumps(out, default=str)
    assert out["assets"]["NVDA"]["technical"]["levels"]
    assert out["assets"]["NVDA"]["signal"]["action"] in ("comprar", "mantener", "vender")
    assert out["news"], "debería haber noticias"
    merged = [n for n in out["news"] if len(n["sources"]) >= 2]
    assert merged and merged[0]["verification"] == "confirmado"
    rumor = [n for n in out["news"] if "Trump" in n["title"]]
    assert rumor and rumor[0]["verification"] == "rumor" and rumor[0]["warning_es"]
    assert out["funds"]["f1"]["contributors_pos"][0]["symbol"] == "NVDA"
    assert out["funds"]["f1"]["brief"]["titular"]
    assert all("score" in n for n in out["news"])
    drv = [n for n in out["news"] if "iPhone" in n["title"]]
    assert drv and "f1" in drv[0]["funds"], drv
    assert "AAPL" in out["funds"]["f1"]["drivers_news"]
    res = [e for e in out["agenda"] if e["type"] == "resultados"]
    assert {e["ticker"] for e in res} == {"NVDA", "AMD", "AAPL"} and [e for e in res if e["ticker"] == "AAPL"][0]["role"] == "fondo"
    assert out["week"]["texto"] and out["funds"]["f1"]["sector_weights"]["Tecnología"] == 34.0
    an = out["assets"]["NVDA"]["analysts"]
    assert an["n"] == 57 and 0 <= an["score"] <= 100 and an["trend_pts"] > 0
    assert len(out["assets"]["NVDA"]["scorecard"]) >= 4 and all(0 <= x["score"] <= 100 for x in out["assets"]["NVDA"]["scorecard"])
    env = crypto.encrypt_json(out, "clave de prueba")
    back = crypto.decrypt_json(env, "clave de prueba")
    assert back["assets"]["NVDA"]["symbol"] == "NVDA"
    # segunda ejecución: reutiliza estado y caché
    out2 = main.run(cfg, state)
    assert len(out2["news"]) == len(out["news"])
    # consulta puntual: solo se añade la nueva y no genera avisos
    cfg["stocks"].append({"symbol": "PLTR", "name": "Palantir", "role": "consulta"})
    before = json.dumps(out2["assets"]["NVDA"], default=str)
    q = main.run_quick(cfg, state, json.loads(json.dumps(out2, default=str)))
    assert set(q["assets"]) == {"NVDA", "AMD", "PLTR"} and q["assets"]["PLTR"]["analysis"] and q["assets"]["PLTR"]["scorecard"]
    assert json.dumps(q["assets"]["NVDA"], default=str) == before
    assert [e for e in q["agenda"] if e["ticker"] == "PLTR"]
    assert not [x for x in main.build_alerts(q, {}, cfg) if x["ticker"] == "PLTR"]
    print("OK", len(s), "bytes;", len(out["alerts"]), "alertas")


def test_news_expiry():
    from datetime import timedelta
    old = lambda h, i: {"published": (datetime.now(timezone.utc) - timedelta(hours=h)).isoformat(), "impact": i}  # noqa: E731
    assert news.expired(old(40, "bajo")) and not news.expired(old(40, "medio"))
    assert news.expired(old(80, "medio")) and not news.expired(old(80, "alto")) and news.expired(old(130, "alto"))
    # sin datos o con beneficios negativos no debe fallar
    assert analysts.assess({"counts": None}, {}, 10) is None
    analysts.scorecard({"pe": None, "forward_pe": -4}, None, None)
    print("OK caducidad")


def test_main_listing():
    class S:
        def __init__(self, q, max_results=0):
            self.quotes = [{"symbol": "NVD.F", "quoteType": "EQUITY", "exchange": "FRA", "longname": "NVIDIA Corporation"},
                           {"symbol": "NVDL", "quoteType": "ETF", "exchange": "NMS", "longname": "GraniteShares NVDA"},
                           {"symbol": "NVEC", "quoteType": "EQUITY", "exchange": "NMS", "longname": "NVE Corporation"},
                           {"symbol": "NVDA", "quoteType": "EQUITY", "exchange": "NMS", "longname": "NVIDIA Corporation"}]
    old = market.yf.Search, market.info
    market.yf.Search, market.info = S, lambda s: {"recommendationMean": 1.5}
    try:
        assert market.main_listing("NVD.SG", "NVIDIA Corp.") == "NVDA"
        assert market.main_listing("X", "Banco Santander SA") is None
    finally:
        market.yf.Search, market.info = old
    print("OK cotización principal")


def test_llm_fallback():
    """Si el primer proveedor da 429, debe pasar al siguiente."""
    import requests

    class R:
        def __init__(self, code, body):
            self.status_code, self._b = code, body
            self.text = json.dumps(body)

        def json(self):
            return self._b

    calls = []

    def fake_post(url, headers=None, json=None, timeout=None):
        calls.append(url)
        if "groq" in url:
            return R(429, {"error": "rate limit"})
        if "cerebras" in url and json["model"] == "gpt-oss-120b":
            return R(404, {"error": "model not found"})
        return R(200, {"choices": [{"message": {"content": '{"ok": true}'}}]})

    old = requests.post
    requests.post = fake_post
    try:
        os.environ["GROQ_API_KEY"] = "x"
        os.environ["CEREBRAS_API_KEY"] = "y"
        ch = llm.LLMChain(order=["groq", "cerebras"])
        data, who = ch.chat_json("s", "u")
        assert data == {"ok": True}
        assert who == "cerebras/llama-3.3-70b", who
        assert "groq" not in ch.available() and "groq" not in ch.exhausted  # pausa, no descarte
        R429 = R(429, {"error": "Please try again in 1m5.5s"})
        assert llm._retry_after(R429) == 65.5 and llm._retry_after(R(429, {"error": "x"})) == 60
        # si la única IA está en pausa, espera y vuelve a preguntar
        ch3 = llm.LLMChain(order=["groq"])
        seq = iter([R(429, {"error": "rate limit, try again in 2s"}), R(200, {"choices": [{"message": {"content": "hola"}}]})])
        requests.post = lambda *a, **k: next(seq)
        assert ch3.chat([{"role": "user", "content": "x"}])[0] == "hola"
        # una respuesta cortada no descarta a la IA para el resto de la ejecución
        ch2 = llm.LLMChain(order=["cerebras"])
        answers = iter(['{"a": 1, "b', '{"ok": 1}'])
        requests.post = lambda *a, **k: R(200, {"choices": [{"message": {"content": next(answers)}}]})
        assert ch2.chat_json("s", "u")[0] == {"ok": 1} and "cerebras" in ch2.available()
    finally:
        requests.post = old
        os.environ.pop("GROQ_API_KEY")
        os.environ.pop("CEREBRAS_API_KEY")
    print("OK relevo:", who)


if __name__ == "__main__":
    test_llm_fallback()
    test_news_expiry()
    test_main_listing()
    test_end_to_end()
