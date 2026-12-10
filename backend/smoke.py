"""Prueba real con red (solo para verificar en CI): datos de ejemplo, clave temporal."""
import json, logging, os, sys, time
sys.path.insert(0, os.path.dirname(__file__))
from finanzas import main
logging.basicConfig(level=logging.INFO)
cfg = {"stocks": [{"symbol": "NVDA", "name": "NVIDIA Corporation", "role": "cartera", "important": True},
                  {"symbol": "SAN.MC", "name": "Banco Santander", "role": "favorito"}],
       "funds": [{"id": "1", "name": "Fondo S&P 500", "symbol": "0P0000KSPA.F", "proxy": "SP500"}]}
state = {}
t = time.time()
out = main.run(cfg, state)
a = out["assets"]["NVDA"]
print("SEGUNDOS", round(time.time() - t))
print("MERCADO", [(m["name"], m["change_pct"]) for m in out["market"]])
print("PRECIO", a["technical"]["price"] if a["technical"] else None, "PER", a["fundamentals"].get("pe"))
print("NIVELES", [(l["kind"], l["price"], l["touches"]) for l in (a["technical"] or {}).get("levels", [])])
print("PATRONES", [p["name"] for p in (a["technical"] or {}).get("patterns", []) if p["status"] == "identificado"])
print("SEÑAL", a["signal"]["action"], a["signal"]["score"], a["signal"]["components"])
print("OVERNIGHT", a["overnight"])
print("ENTORNO", json.dumps(a.get("entorno"), ensure_ascii=False)[:600])
print("ANALISIS", json.dumps(a.get("analysis"), ensure_ascii=False)[:600])
from collections import Counter
print("NOTICIAS", len(out["news"]), Counter(n["verification"] for n in out["news"]), Counter(n.get("classified_by", "?").split("/")[0] for n in out["news"]))
for n in out["news"][:6]:
    print(" -", n["verification"], n.get("impact"), n.get("tickers"), (n.get("summary_es") or n["title"])[:120], "|", [s["name"] for s in n["sources"]])
f = out["funds"].get("1", {})
print("FONDO", f.get("nav"), f.get("nav_change_pct"), f.get("estimated_change_pct"), f.get("fx_effect_pts"), [c["name"] for c in f.get("contributors_pos", [])[:3]], [c["name"] for c in f.get("contributors_neg", [])[:3]])
print("FONDO_TXT", (f.get("explanation_es") or "")[:400])
print("LLM", out["llm"])
print("ALERTAS", [x["title"] for x in out["alerts"]][:8])
assert a["technical"] and out["news"]
