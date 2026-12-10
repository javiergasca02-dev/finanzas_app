import os, requests
t = os.environ["GITHUB_TOKEN"]
body = {"model": "openai/gpt-4.1-mini", "messages": [{"role": "user", "content": "di hola"}], "max_tokens": 20}
variants = {
  "json-accept": {"Authorization": f"Bearer {t}", "Accept": "application/json", "Content-Type": "application/json"},
  "no-accept": {"Authorization": f"Bearer {t}", "Content-Type": "application/json"},
  "gh-accept": {"Authorization": f"Bearer {t}", "Accept": "application/vnd.github+json", "X-GitHub-Api-Version": "2022-11-28", "Content-Type": "application/json"},
}
for name, h in variants.items():
    for url in ["https://models.github.ai/inference/chat/completions", "https://models.inference.ai.azure.com/chat/completions"]:
        b = dict(body)
        if "azure" in url: b["model"] = "gpt-4o-mini"
        try:
            r = requests.post(url, headers=h, json=b, timeout=60)
            print("CHAT", name, url.split('/')[2], r.status_code, r.headers.get("content-type"), repr(r.text[:250]))
        except Exception as e:
            print("CHAT", name, url, "EXC", e)
r = requests.get("https://models.github.ai/catalog/models", headers={"Authorization": f"Bearer {t}", "Accept": "application/json"}, timeout=30)
print("CATALOG2", r.status_code, r.headers.get("content-type"), repr(r.text[:300]))
