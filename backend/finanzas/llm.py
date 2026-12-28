"""Cadena de IAs gratuitas con relevo automático.

Todas se llaman con la API compatible con OpenAI (/chat/completions). Si un
proveedor devuelve límite (429), error de servidor o no tiene clave, se pasa al
siguiente. Si un modelo ya no existe, se prueba el siguiente modelo del mismo
proveedor y, si se acaban, se consulta su lista de modelos para elegir otro.

Proveedores (todos con nivel gratuito):
  gemini      GEMINI_API_KEY        Google AI Studio
  groq        GROQ_API_KEY          Groq
  cerebras    CEREBRAS_API_KEY      Cerebras
  mistral     MISTRAL_API_KEY       Mistral (plan Experiment)
  openrouter  OPENROUTER_API_KEY    modelos ":free"
  huggingface HF_TOKEN              Hugging Face Inference Providers
  pollinations (sin clave)          Pollinations, acceso anónimo: último recurso
Orden configurable con LLM_ORDER="gemini,groq,...".
"""
from __future__ import annotations

import json
import logging
import os
import re
import time
from dataclasses import dataclass, field

import requests

log = logging.getLogger("llm")


@dataclass
class Provider:
    name: str
    base_url: str
    key_env: str
    models: list[str]
    prefer: list[str] = field(default_factory=list)  # palabras para elegir modelo dinámico
    extra_headers: dict = field(default_factory=dict)
    models_url: str | None = None
    free_only: bool = False
    keyless: bool = False  # funciona sin clave (con límites más bajos)

    @property
    def key(self) -> str | None:
        v = os.environ.get(self.key_env)
        return v.strip() if v and v.strip() else None

    @property
    def usable(self) -> bool:
        return bool(self.key) or self.keyless


PROVIDERS: dict[str, Provider] = {
    "gemini": Provider(
        "gemini", "https://generativelanguage.googleapis.com/v1beta/openai", "GEMINI_API_KEY",
        ["gemini-3.8-flash", "gemini-3.5-flash-lite", "gemini-3.6-flash", "gemini-3.5-flash", "gemini-3.1-flash-lite", "gemini-2.5-flash"],
        prefer=["flash"],
    ),
    "groq": Provider(
        "groq", "https://api.groq.com/openai/v1", "GROQ_API_KEY",
        ["openai/gpt-oss-120b", "llama-3.3-70b-versatile", "openai/gpt-oss-20b", "llama-3.1-8b-instant"],
        prefer=["gpt-oss-120b", "70b", "llama"],
    ),
    "cerebras": Provider(
        "cerebras", "https://api.cerebras.ai/v1", "CEREBRAS_API_KEY",
        ["gpt-oss-120b", "llama-3.3-70b", "qwen-3-235b-a22b-instruct-2507", "llama3.1-8b"],
        prefer=["gpt-oss", "70b", "qwen", "llama"],
    ),
    "mistral": Provider(
        "mistral", "https://api.mistral.ai/v1", "MISTRAL_API_KEY",
        ["mistral-small-latest", "open-mistral-nemo", "ministral-8b-latest"],
        prefer=["small", "nemo", "ministral"],
    ),
    "openrouter": Provider(
        "openrouter", "https://openrouter.ai/api/v1", "OPENROUTER_API_KEY",
        [],
        prefer=["llama-3.3-70b", "deepseek", "gemma", "qwen", "mistral"],
        extra_headers={"HTTP-Referer": "https://github.com/finanzas_app", "X-Title": "finanzas_app"},
        free_only=True,
    ),
    "huggingface": Provider(
        "huggingface", "https://router.huggingface.co/v1", "HF_TOKEN",
        ["meta-llama/Llama-3.3-70B-Instruct", "Qwen/Qwen2.5-72B-Instruct", "openai/gpt-oss-120b"],
        prefer=["70b", "72b", "gpt-oss"],
    ),
    "pollinations": Provider(
        "pollinations", "https://text.pollinations.ai/openai", "POLLINATIONS_API_KEY",
        ["openai", "openai-fast"],
        prefer=["openai"],
        models_url="https://text.pollinations.ai/models",
        keyless=True,
    ),
}

DEFAULT_ORDER = ["gemini", "groq", "cerebras", "mistral", "openrouter", "huggingface", "pollinations"]


class LLMUnavailable(Exception):
    pass


class LLMChain:
    def __init__(self, order: list[str] | None = None, timeout: int = 90):
        env_order = os.environ.get("LLM_ORDER")
        if env_order:
            order = [x.strip() for x in env_order.split(",") if x.strip()]
        self.order = [p for p in (order or DEFAULT_ORDER) if p in PROVIDERS]
        self.timeout = timeout
        self.exhausted: set[str] = set()
        self.dead_models: set[tuple[str, str]] = set()
        self.dynamic_tried: set[str] = set()
        self.good_model: dict[str, str] = {}
        self._last_call: dict[str, float] = {}
        self._retries: dict[str, int] = {}
        self.cooling: dict[str, float] = {}  # límite por minuto: vuelve a estar disponible a esa hora
        self.bad_json: dict[str, int] = {}
        self._waited = 0.0
        self._neterr: dict[str, int] = {}
        self.stats: dict[str, dict] = {}
        self.calls = 0
        self.max_calls = int(os.environ.get("LLM_MAX_CALLS", "40"))

    # ---------------------------------------------------------------- utilidades
    def available(self) -> list[str]:
        now = time.time()
        return [p for p in self.order if PROVIDERS[p].usable and p not in self.exhausted and self.cooling.get(p, 0) <= now]

    def _wait_for_cooling(self) -> None:
        """Si todas las IAs con clave están en pausa por el límite por minuto, espera a la primera (5 min como mucho en total)."""
        keyed = [p for p in self.order if PROVIDERS[p].key and p not in self.exhausted]
        if not keyed or any(p in self.available() for p in keyed):
            return
        wait = min(self.cooling.get(p, 0) for p in keyed) - time.time()
        if 0 < wait <= 90 and self._waited + wait <= 420:
            self._waited += wait
            time.sleep(wait + 0.5)

    def only_anonymous(self) -> bool:
        av = self.available()
        return bool(av) and all(PROVIDERS[a].keyless and not PROVIDERS[a].key for a in av)

    def _stat(self, prov: str, key: str):
        s = self.stats.setdefault(prov, {"ok": 0, "fail": 0, "rate_limited": 0, "model": None})
        s[key] = s.get(key, 0) + 1

    def _headers(self, p: Provider) -> dict:
        h = {"Content-Type": "application/json"}
        if p.key:
            h["Authorization"] = f"Bearer {p.key}"
        h.update(p.extra_headers)
        return h

    def _list_models(self, p: Provider) -> list[str]:
        url = p.models_url or f"{p.base_url}/models"
        try:
            r = requests.get(url, headers=self._headers(p), timeout=30)
            r.raise_for_status()
            js = r.json()
            items = js.get("data", js) if isinstance(js, dict) else js
            ids = []
            for it in items:
                mid = (it.get("id") or it.get("name")) if isinstance(it, dict) else str(it)
                if not mid:
                    continue
                mid = mid.replace("models/", "")
                if p.free_only:
                    pr = (it.get("pricing") or {}) if isinstance(it, dict) else {}
                    if not (mid.endswith(":free") or str(pr.get("prompt", "1")) in ("0", "0.0")):
                        continue
                low = mid.lower()
                if any(b in low for b in ("embed", "tts", "whisper", "image", "vision", "audio", "guard", "live", "transcribe", "moderation")):
                    continue
                ids.append(mid)
            ranked = []
            for pref in p.prefer:
                ranked += [m for m in ids if pref.lower() in m.lower() and m not in ranked]
            ranked += [m for m in ids if m not in ranked]
            return ranked[:8]
        except Exception as e:  # noqa: BLE001
            log.warning("No se pudo listar modelos de %s: %s", p.name, e)
            return []

    def _candidates(self, p: Provider) -> list[str]:
        first = [self.good_model[p.name]] if p.name in self.good_model else []
        return [m for m in first + p.models if (p.name, m) not in self.dead_models]

    def _post(self, p: Provider, model: str, messages, temperature, max_tokens):
        if p.keyless and not p.key:  # acceso anónimo: ir despacio para no ser bloqueado
            wait = 46 - (time.time() - self._last_call.get(p.name, 0))  # límite anónimo: 1 respuesta cada 45 s
            if not self._last_call.get(p.name):
                wait = 0
            if wait > 0:
                time.sleep(wait)
            self._last_call[p.name] = time.time()
        body = {"model": model, "messages": messages, "temperature": temperature, "max_tokens": max_tokens}
        if p.name == "gemini":  # razona antes de contestar y eso gasta del mismo cupo: sin margen, corta el JSON
            body["max_tokens"] = max_tokens + 6000
            body["reasoning_effort"] = "low"
        return requests.post(f"{p.base_url}/chat/completions", headers=self._headers(p), json=body, timeout=self.timeout)

    # ---------------------------------------------------------------- llamada
    def chat(self, messages: list[dict], temperature: float = 0.2, max_tokens: int = 2500, skip: set[str] | None = None) -> tuple[str, str]:
        """Pregunta a la primera IA disponible; si todas están en pausa por el límite por minuto, espera y repite."""
        for attempt in range(3):
            try:
                return self._chat_once(messages, temperature, max_tokens, skip)
            except LLMUnavailable:
                waited = self._waited
                self._wait_for_cooling()
                if attempt == 2 or self._waited == waited:
                    raise
        raise LLMUnavailable("Ninguna IA gratuita disponible ahora mismo")

    def _chat_once(self, messages: list[dict], temperature: float, max_tokens: int, skip: set[str] | None) -> tuple[str, str]:
        """Devuelve (texto, "proveedor/modelo"). Lanza LLMUnavailable si todas fallan."""
        if self.calls >= self.max_calls:
            raise LLMUnavailable("Límite de llamadas por ejecución alcanzado")
        self._wait_for_cooling()
        avail = self.available()
        if avail and all(PROVIDERS[a].keyless and not PROVIDERS[a].key for a in avail):
            # solo queda la IA anónima (1 respuesta cada 45 s): limitar para no alargar la ejecución
            self._anon_calls = getattr(self, "_anon_calls", 0) + 1
            if self._anon_calls > int(os.environ.get("LLM_MAX_ANON_CALLS", "8")):
                raise LLMUnavailable("Límite de la IA anónima alcanzado en esta ejecución")
        self.calls += 1
        for name in self.available():
            if name in (skip or set()):
                continue
            p = PROVIDERS[name]
            tried_dynamic = False
            models = self._candidates(p)
            i = 0
            while i < len(models) or not tried_dynamic:
                if i >= len(models):
                    tried_dynamic = True
                    if name in self.dynamic_tried:
                        break
                    self.dynamic_tried.add(name)
                    models += [m for m in self._list_models(p) if m not in models and (name, m) not in self.dead_models]
                    if i >= len(models):
                        break
                model = models[i]
                i += 1
                try:
                    r = self._post(p, model, messages, temperature, max_tokens)
                except requests.RequestException as e:
                    log.warning("%s/%s error de red: %s", name, model, e)
                    self._stat(name, "fail")
                    self._neterr[name] = self._neterr.get(name, 0) + 1
                    if self._neterr[name] >= 4:
                        self.exhausted.add(name)
                    else:
                        self.cooling[name] = time.time() + 20  # un tropiezo de red no la descarta
                    break
                if r.status_code == 200:
                    try:
                        js = r.json()
                        msg = js["choices"][0]["message"]
                        text = msg.get("content") or msg.get("reasoning_content") or ""
                    except Exception:  # noqa: BLE001
                        text = ""
                    if not text.strip():
                        self.dead_models.add((name, model))
                        continue
                    self.good_model[name] = model
                    self._stat(name, "ok")
                    self.stats[name]["model"] = model
                    return strip_think(text), f"{name}/{model}"
                body = r.text[:300].lower()
                if r.status_code == 429 or "quota" in body or "rate limit" in body or "rate_limit" in body or "free_limit" in body:
                    self._stat(name, "rate_limited")
                    others = [x for x in self.available() if x != name]
                    retries = self._retries.get(name, 0)
                    self._retries[name] = retries + 1
                    pause = _retry_after(r)
                    if p.keyless and not p.key:
                        if not others and retries < 3:  # es la última IA: esperar y reintentar
                            time.sleep(46)
                            i -= 1
                            continue
                        self.exhausted.add(name)
                    elif pause > 120 or retries >= 6 or "per day" in body or "perday" in body or "daily" in body:
                        log.info("%s sin cupo por hoy, paso al siguiente proveedor", name)
                        self.exhausted.add(name)
                    else:
                        log.info("%s limitado; vuelvo a probarlo en %.0f s", name, pause)
                        self.cooling[name] = time.time() + pause
                    break
                if r.status_code == 402:
                    log.info("%s ya no es gratis para esta cuenta (402)", name)
                    self._stat(name, "fail")
                    self.exhausted.add(name)
                    break
                if r.status_code == 413:  # texto demasiado largo para esta IA, solo en esta llamada
                    log.info("%s: texto demasiado largo", name)
                    break
                if r.status_code in (401, 403) and "model" not in body:
                    log.warning("%s rechaza la clave (%s)", name, r.status_code)
                    self._stat(name, "fail")
                    self.exhausted.add(name)
                    break
                if r.status_code >= 500:
                    log.info("%s/%s error %s; pruebo otro modelo", name, model, r.status_code)
                    self._stat(name, "fail")
                    time.sleep(1)
                    continue
                # 400/404/otros: el modelo no vale
                log.info("%s/%s no disponible (%s): %s", name, model, r.status_code, r.text[:160])
                self.dead_models.add((name, model))
            else:
                continue
        raise LLMUnavailable("Ninguna IA gratuita disponible ahora mismo")

    def chat_json(self, system: str, user: str, max_tokens: int = 3000):
        """Pide JSON y lo parsea. Si la respuesta no es JSON válido, reintenta con otra IA."""
        msgs = [
            {"role": "system", "content": system + "\nResponde ÚNICAMENTE con JSON válido, sin texto adicional ni ```."},
            {"role": "user", "content": user},
        ]
        last_err = None
        skip: set[str] = set()
        for _ in range(3):
            text, who = self.chat(msgs, max_tokens=max_tokens, skip=skip)
            try:
                return extract_json(text), who
            except ValueError as e:
                last_err = e
                prov = who.split("/")[0]
                log.info("Respuesta no JSON de %s (%d caracteres)", who, len(text))
                self.bad_json[prov] = self.bad_json.get(prov, 0) + 1
                if [x for x in self.available() if x != prov]:
                    skip.add(prov)  # esta pregunta, a otra IA; solo se descarta si falla a menudo
                    if self.bad_json[prov] >= 5:
                        self.exhausted.add(prov)
        raise LLMUnavailable(f"Respuesta no JSON: {last_err}")


def _retry_after(r) -> float:
    """Segundos que pide esperar la IA (cabecera Retry-After o texto «retry in 23s»). Por defecto, 60."""
    try:
        v = (getattr(r, "headers", None) or {}).get("retry-after")
        if v:
            return max(2.0, float(v))
    except ValueError:
        pass
    m = re.search(r"(?:retry|try again) in (?:(\d+)h)?(?:(\d+)m(?!s))?(?:([\d.]+)s)?", r.text, re.I)
    if m and any(m.groups()):
        h, mi, sec = (float(x) if x else 0.0 for x in m.groups())
        return max(2.0, h * 3600 + mi * 60 + sec)
    return 60.0


def strip_think(text: str) -> str:
    return re.sub(r"<think>.*?</think>", "", text, flags=re.S).strip()


def extract_json(text: str):
    text = strip_think(text)
    text = re.sub(r"^```(?:json)?|```$", "", text.strip(), flags=re.M).strip()
    try:
        return json.loads(text)
    except json.JSONDecodeError:
        pass
    # lista cortada a medias (respuesta truncada): quedarse con los objetos completos
    start = text.find("[")
    if start != -1 and (text.find("{") == -1 or start < text.find("{")):
        body = text[start:]
        end = body.rfind("}")
        while end > 0:
            try:
                return json.loads(body[: end + 1] + "]")
            except json.JSONDecodeError:
                end = body.rfind("}", 0, end)
    for open_c, close_c in (("{", "}"), ("[", "]")):
        start = text.find(open_c)
        end = text.rfind(close_c)
        if start != -1 and end > start:
            try:
                return json.loads(text[start : end + 1])
            except json.JSONDecodeError:
                continue
    raise ValueError("No se encontró JSON en la respuesta")
