"""Cifrado AES-256-GCM compatible con la app Android (CryptoBox.kt).

Formato del sobre (JSON):
{"v":1,"kdf":"PBKDF2-SHA256","iter":200000,"salt":b64,"iv":b64,"ct":b64}
ct = ciphertext || tag(16 bytes), igual que javax.crypto "AES/GCM/NoPadding".
"""
from __future__ import annotations

import base64
import json
import os
from functools import lru_cache

from cryptography.hazmat.primitives import hashes
from cryptography.hazmat.primitives.ciphers.aead import AESGCM
from cryptography.hazmat.primitives.kdf.pbkdf2 import PBKDF2HMAC

ITERATIONS = 200_000


@lru_cache(maxsize=8)
def _derive(passphrase: str, salt: bytes, iterations: int) -> bytes:
    kdf = PBKDF2HMAC(algorithm=hashes.SHA256(), length=32, salt=salt, iterations=iterations)
    return kdf.derive(passphrase.encode("utf-8"))


def encrypt_json(obj, passphrase: str) -> str:
    salt = os.urandom(16)
    iv = os.urandom(12)
    key = _derive(passphrase, salt, ITERATIONS)
    data = json.dumps(obj, ensure_ascii=False, separators=(",", ":"), default=str).encode("utf-8")
    ct = AESGCM(key).encrypt(iv, data, None)
    env = {
        "v": 1,
        "kdf": "PBKDF2-SHA256",
        "iter": ITERATIONS,
        "salt": base64.b64encode(salt).decode(),
        "iv": base64.b64encode(iv).decode(),
        "ct": base64.b64encode(ct).decode(),
    }
    return json.dumps(env)


def decrypt_json(envelope: str, passphrase: str):
    env = json.loads(envelope)
    salt = base64.b64decode(env["salt"])
    iv = base64.b64decode(env["iv"])
    ct = base64.b64decode(env["ct"])
    key = _derive(passphrase, salt, int(env.get("iter", ITERATIONS)))
    data = AESGCM(key).decrypt(iv, ct, None)
    return json.loads(data.decode("utf-8"))
