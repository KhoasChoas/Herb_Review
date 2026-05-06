from __future__ import annotations

import datetime as dt
import hashlib
import hmac
import secrets

from jose import JWTError, jwt

from app.config import settings

_PBKDF2_ALGO = "sha256"
_PBKDF2_ITERATIONS = 120_000
_PBKDF2_PREFIX = "pbkdf2_sha256"


def create_access_token(subject: str) -> str:
    expire = dt.datetime.now(dt.timezone.utc) + dt.timedelta(minutes=settings.jwt_expire_minutes)
    payload = {"sub": subject, "exp": expire}
    return jwt.encode(payload, settings.jwt_secret, algorithm=settings.jwt_algorithm)


def decode_access_token(token: str) -> str | None:
    try:
        payload = jwt.decode(token, settings.jwt_secret, algorithms=[settings.jwt_algorithm])
        sub = payload.get("sub")
        return str(sub) if sub is not None else None
    except JWTError:
        return None


def hash_password(password: str) -> str:
    salt = secrets.token_hex(16)
    dk = hashlib.pbkdf2_hmac(
        _PBKDF2_ALGO,
        password.encode("utf-8"),
        salt.encode("utf-8"),
        _PBKDF2_ITERATIONS,
    )
    return f"{_PBKDF2_PREFIX}${_PBKDF2_ITERATIONS}${salt}${dk.hex()}"


def verify_password(password: str, credential: str | None) -> bool:
    if not credential:
        return False
    parts = credential.split("$")
    if len(parts) == 4 and parts[0] == _PBKDF2_PREFIX:
        _, iter_text, salt, expected_hex = parts
        try:
            iterations = int(iter_text)
        except ValueError:
            return False
        digest = hashlib.pbkdf2_hmac(
            _PBKDF2_ALGO,
            password.encode("utf-8"),
            salt.encode("utf-8"),
            iterations,
        ).hex()
        return hmac.compare_digest(digest, expected_hex)

    # Backward compatibility for existing imported plaintext credentials.
    return hmac.compare_digest(credential, password)
