import json, logging, os, sys
sys.path.insert(0, os.path.dirname(__file__))
logging.basicConfig(level=logging.INFO)
from finanzas.llm import LLMChain
from finanzas import news
ch = LLMChain()
items = [{"id": f"n{i}", "title": t, "sources": [{"name": "Reuters", "url": "", "tier": "alta"}], "snippet": "", "hints": ["NVDA"], "origins": ["empresa"], "verification": "una_fuente"}
         for i, t in enumerate(["Nvidia beats earnings estimates", "US weighs new chip export curbs to China", "TSMC raises prices for 3nm wafers"])]
text, who = ch.chat([{"role": "system", "content": news.SYSTEM + "\nResponde ÚNICAMENTE con JSON válido."},
                     {"role": "user", "content": "Devuelve una lista JSON con {\"id\",\"sentimiento\"} para: " + json.dumps([{"id": c["id"], "t": c["title"]} for c in items])}], max_tokens=800)
print("RAW", who, repr(text[:800]))
news.classify(items, [{"symbol": "NVDA", "name": "NVIDIA"}], {}, ch, batch=12)
for c in items: print("CLS", c.get("classified_by"), c.get("impact"), c.get("sentiment"), c.get("why_es", "")[:120])
