import requests
body = {"model": "openai", "messages": [{"role": "user", "content": "Responde solo: hola"}], "max_tokens": 20}
for url in ["https://text.pollinations.ai/openai", "https://text.pollinations.ai/openai/chat/completions",
            "https://gen.pollinations.ai/v1/chat/completions", "https://text.pollinations.ai/v1/chat/completions"]:
    try:
        r = requests.post(url, json=body, timeout=60, headers={"Content-Type": "application/json"})
        print("POLL", url, r.status_code, r.headers.get("content-type"), repr(r.text[:250]))
    except Exception as e:
        print("POLL", url, "EXC", e)
try:
    r = requests.get("https://text.pollinations.ai/models", timeout=30)
    print("POLLMODELS", r.status_code, repr(r.text[:400]))
except Exception as e:
    print("POLLMODELS EXC", e)
