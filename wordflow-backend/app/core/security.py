"""Password hashing and stateless JWT issuing.

Only the Python standard library is used: scrypt for passwords and HS256 for tokens,
so the deployment does not depend on native crypto wheels. Tokens carry no refresh
secret; the server stores a SHA-256 hash of each refresh token.
"""
import base64
import hashlib
import hmac
import json
import os
import secrets
import time
import uuid

from app.core.config import settings

SCRYPT_N = 2 ** 14
SCRYPT_R = 8
SCRYPT_P = 1
SCRYPT_DKLEN = 32


class InvalidToken(Exception):
    pass


def _b64url_encode(raw: bytes) -> str:
    return base64.urlsafe_b64encode(raw).rstrip(b"=").decode("ascii")


def _b64url_decode(text: str) -> bytes:
    padding = "=" * (-len(text) % 4)
    return base64.urlsafe_b64decode(text + padding)


def hash_password(password: str) -> str:
    salt = os.urandom(16)
    derived = hashlib.scrypt(
        password.encode("utf-8"), salt=salt, n=SCRYPT_N, r=SCRYPT_R, p=SCRYPT_P, dklen=SCRYPT_DKLEN
    )
    return f"scrypt${SCRYPT_N}${SCRYPT_R}${SCRYPT_P}${salt.hex()}${derived.hex()}"


def verify_password(password: str, stored: str) -> bool:
    try:
        scheme, n_raw, r_raw, p_raw, salt_hex, digest_hex = stored.split("$")
        if scheme != "scrypt":
            return False
        derived = hashlib.scrypt(
            password.encode("utf-8"),
            salt=bytes.fromhex(salt_hex),
            n=int(n_raw),
            r=int(r_raw),
            p=int(p_raw),
            dklen=len(bytes.fromhex(digest_hex)),
        )
        return hmac.compare_digest(derived.hex(), digest_hex)
    except (ValueError, TypeError):
        return False


def password_issue(password: str) -> str | None:
    if len(password) < settings.password_min_length:
        return f"密码至少需要 {settings.password_min_length} 位。"
    if password.isdigit() or password.isalpha():
        return "密码不能是纯数字或纯字母。"
    return None


def jwt_encode(claims: dict, secret: str | None = None) -> str:
    header = {"alg": "HS256", "typ": "JWT"}
    key = (secret if secret is not None else settings.jwt_secret).encode("utf-8")
    body = _b64url_encode(json.dumps(header, separators=(",", ":"), sort_keys=True).encode())
    payload = _b64url_encode(json.dumps(claims, separators=(",", ":"), sort_keys=True).encode())
    signing_input = f"{body}.{payload}".encode()
    signature = _b64url_encode(hmac.new(key, signing_input, hashlib.sha256).digest())
    return f"{body}.{payload}.{signature}"


def jwt_decode(token: str, secret: str | None = None, expected_kind: str = "access") -> dict:
    try:
        body, payload, signature = token.split(".")
    except ValueError as exc:
        raise InvalidToken("malformed token") from exc
    key = (secret if secret is not None else settings.jwt_secret).encode("utf-8")
    expected = _b64url_encode(
        hmac.new(key, f"{body}.{payload}".encode(), hashlib.sha256).digest()
    )
    if not hmac.compare_digest(expected, signature):
        raise InvalidToken("bad signature")
    try:
        claims = json.loads(_b64url_decode(payload))
    except (ValueError, TypeError) as exc:
        raise InvalidToken("bad payload") from exc
    now = int(time.time())
    if int(claims.get("exp", 0)) <= now:
        raise InvalidToken("expired")
    if claims.get("iss") != settings.jwt_issuer:
        raise InvalidToken("bad issuer")
    if claims.get("kind") != expected_kind:
        raise InvalidToken("wrong token kind")
    return claims


def new_id(prefix: str = "") -> str:
    return f"{prefix}{uuid.uuid4()}"


def new_refresh_token() -> str:
    return secrets.token_urlsafe(48)


def hash_token(token: str) -> str:
    return hashlib.sha256(token.encode("utf-8")).hexdigest()


def issue_access_token(user_id: str, device_id: str, session_id: str) -> str:
    now = int(time.time())
    return jwt_encode({
        "sub": user_id,
        "dev": device_id,
        "sid": session_id,
        "kind": "access",
        "iss": settings.jwt_issuer,
        "iat": now,
        "exp": now + settings.access_token_ttl_min * 60,
    })


def issue_refresh_token(user_id: str, device_id: str, session_id: str) -> str:
    now = int(time.time())
    return jwt_encode({
        "sub": user_id,
        "dev": device_id,
        "sid": session_id,
        "kind": "refresh",
        "iss": settings.jwt_issuer,
        "iat": now,
        "exp": now + settings.refresh_token_ttl_days * 86400,
        "jti": secrets.token_urlsafe(16),
    })
