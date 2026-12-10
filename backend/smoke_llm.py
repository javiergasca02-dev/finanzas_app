import os, requests, json
t = os.environ["GITHUB_TOKEN"]
h = {"Authorization": f"Bearer {t}", "Accept": "application/vnd.github+json", "X-GitHub-Api-Version": "2022-11-28", "Content-Type": "application/json"}
for url in ["https://models.github.ai/catalog/models"]:
    r = requests.get(url, headers=h, timeout=30)
    print("CATALOG", r.status_code, r.headers.get("content-type"), r.text[:300].replace("\n", " "))
    try:
        ids = [m.get("id") for m in r.json()]
        print("IDS", ids[:60])
    except Exception as e:
        print("noparse", e)
for m in ["openai/gpt-4.1-mini", "openai/gpt-4o-mini", "openai/gpt-5-mini", "meta/Llama-3.3-70B-Instruct"]:
    r = requests.post("https://models.github.ai/inference/chat/completions", headers=h,
                      json={"model": m, "messages": [{"role": "user", "content": "di hola"}], "max_tokens": 20}, timeout=60)
    print("CHAT", m, r.status_code, r.text[:300].replace("\n", " "))
