"""P15 发布安全加固组件（纯 ASGI 中间件，无新增第三方依赖）。

设计原则：
- 生产环境配置缺项时拒绝启动，而不是静默放宽；
- 限流只在进程内生效，多实例部署需由网关/Redis 统一限流（见 P15 文档）；
- 请求体上限采用完整缓冲后重放，确保分块上传同样受限。
"""
from __future__ import annotations

import json
import threading
import time
from collections import defaultdict, deque
from typing import Any, Callable

from starlette.types import ASGIApp, Message, Receive, Scope, Send

PLACEHOLDER_JWT_SECRETS = {
    "wordflow-dev-only-secret-change-me",
    "REPLACE_WITH_RANDOM_48_BYTES",
    "change-me",
    "secret",
}


def parse_origins(raw: str | list[str] | tuple[str, ...] | None) -> list[str]:
    if raw is None:
        return []
    if isinstance(raw, (list, tuple)):
        items = [str(x).strip() for x in raw]
    else:
        items = [x.strip() for x in str(raw).split(",")]
    return [x.rstrip("/") for x in items if x.strip()]


def production_config_issues(settings: Any) -> list[str]:
    """返回生产环境阻断启动的配置问题；空列表表示通过。"""
    issues: list[str] = []
    jwt = (getattr(settings, "jwt_secret", "") or "").strip()
    if not jwt or jwt in PLACEHOLDER_JWT_SECRETS or len(jwt) < 32:
        issues.append("JWT_SECRET 必须为长度>=32的非占位随机值")
    token = (getattr(settings, "client_token", "") or "").strip()
    if not token:
        issues.append("CLIENT_TOKEN 不能为空（禁止以空值静默关闭客户端令牌校验）")
    elif len(token) < 16 or token in {"local-test-token", "changeme"}:
        issues.append("CLIENT_TOKEN 长度必须>=16且不能使用示例值")
    if not bool(getattr(settings, "client_token_required", False)):
        issues.append("CLIENT_TOKEN_REQUIRED 必须为 true")
    origins = parse_origins(getattr(settings, "cors_allowed_origins", ""))
    if not origins:
        issues.append("CORS_ALLOWED_ORIGINS 必须显式配置")
    for origin in origins:
        if origin == "*" or origin.endswith("/*"):
            issues.append("CORS_ALLOWED_ORIGINS 禁止通配符 *")
        elif not (origin.startswith("https://") or origin.startswith("http://127.0.0.1") or origin.startswith("http://localhost")):
            issues.append("CORS_ALLOWED_ORIGINS 必须为 https:// 源（本地回环调试除外）")
    max_body = int(getattr(settings, "max_request_body_bytes", 0) or 0)
    if max_body <= 0 or max_body > 64 * 1024 * 1024:
        issues.append("MAX_REQUEST_BODY_BYTES 必须在 1..64MiB 之间")
    if int(getattr(settings, "rate_limit_per_minute", 0) or 0) <= 0:
        issues.append("RATE_LIMIT_PER_MINUTE 必须大于 0")
    return issues


class SlidingWindowLimiter:
    """线程安全滑动窗口计数器（单进程）。"""

    def __init__(self) -> None:
        self._lock = threading.Lock()
        self._hits: dict[str, deque[float]] = defaultdict(deque)

    def reset(self) -> None:
        with self._lock:
            self._hits.clear()

    def check(self, key: str, limit: int, window_sec: int, now: float | None = None) -> tuple[bool, int]:
        if limit <= 0:
            return True, 0
        now = time.monotonic() if now is None else now
        cutoff = now - window_sec
        with self._lock:
            q = self._hits[key]
            while q and q[0] <= cutoff:
                q.popleft()
            if len(q) >= limit:
                retry = max(1, int(q[0] + window_sec - now) + 1)
                return False, retry
            q.append(now)
            if len(self._hits) > 5000:
                for k in list(self._hits.keys()):
                    if not self._hits[k]:
                        del self._hits[k]
            return True, 0


limiter = SlidingWindowLimiter()


def client_ip(scope: Scope, trust_proxy: bool = False) -> str:
    if trust_proxy:
        for k, v in scope.get("headers", []):
            if k.lower() == b"x-forwarded-for":
                return v.decode("latin-1").split(",")[0].strip()[:64]
    client = scope.get("client")
    return str(client[0]) if client else "unknown"


async def _send_json(send: Send, status: int, payload: dict[str, Any], extra_headers: list[tuple[bytes, bytes]] | None = None) -> None:
    body = json.dumps(payload, ensure_ascii=False).encode("utf-8")
    headers = [
        (b"content-type", b"application/json; charset=utf-8"),
        (b"content-length", str(len(body)).encode()),
    ]
    if extra_headers:
        headers.extend(extra_headers)
    await send({"type": "http.response.start", "status": status, "headers": headers})
    await send({"type": "http.response.body", "body": body})


class BodySizeLimitMiddleware:
    def __init__(self, app: ASGIApp, settings_getter: Callable[[], Any]) -> None:
        self.app = app
        self.settings_getter = settings_getter

    async def __call__(self, scope: Scope, receive: Receive, send: Send) -> None:
        if scope["type"] != "http":
            await self.app(scope, receive, send)
            return
        max_bytes = int(getattr(self.settings_getter(), "max_request_body_bytes", 0) or 0)
        if max_bytes <= 0:
            await self.app(scope, receive, send)
            return
        headers = {k.lower(): v for k, v in scope.get("headers", [])}
        declared_raw = headers.get(b"content-length")
        if declared_raw:
            try:
                if int(declared_raw) > max_bytes:
                    await _send_json(send, 413, {"code": 413, "message": "请求体超过大小限制", "data": None})
                    return
            except ValueError:
                await _send_json(send, 400, {"code": 400, "message": "Content-Length 无效", "data": None})
                return
        if scope.get("method") not in {"POST", "PUT", "PATCH"}:
            await self.app(scope, receive, send)
            return
        chunks: list[bytes] = []
        total = 0
        while True:
            message = await receive()
            if message["type"] == "http.disconnect":
                break
            body = message.get("body", b"")
            if body:
                total += len(body)
                if total > max_bytes:
                    await _send_json(send, 413, {"code": 413, "message": "请求体超过大小限制", "data": None})
                    return
                chunks.append(body)
            if not message.get("more_body", False):
                break
        full = b"".join(chunks)
        sent = False

        async def replay() -> Message:
            nonlocal sent
            if not sent:
                sent = True
                return {"type": "http.request", "body": full, "more_body": False}
            return {"type": "http.disconnect"}

        await self.app(scope, replay, send)


SECURITY_HEADERS = [
    (b"x-content-type-options", b"nosniff"),
    (b"x-frame-options", b"DENY"),
    (b"referrer-policy", b"no-referrer"),
    (b"permissions-policy", b"geolocation=(), microphone=(), camera=()"),
    (b"cross-origin-resource-policy", b"same-site"),
]


class SecurityHeadersMiddleware:
    def __init__(self, app: ASGIApp, settings_getter: Callable[[], Any]) -> None:
        self.app = app
        self.settings_getter = settings_getter

    async def __call__(self, scope: Scope, receive: Receive, send: Send) -> None:
        if scope["type"] != "http" or not getattr(self.settings_getter(), "security_headers_enabled", True):
            await self.app(scope, receive, send)
            return
        path = scope.get("path", "")
        is_docs = path.startswith("/docs") or path.startswith("/redoc") or path.startswith("/openapi")

        async def wrapped(message: Message) -> None:
            if message["type"] == "http.response.start":
                headers = list(message.get("headers", []))
                existing = {k.lower() for k, _ in headers}
                for k, v in SECURITY_HEADERS:
                    if k not in existing:
                        headers.append((k, v))
                if not is_docs and b"content-security-policy" not in existing:
                    headers.append((b"content-security-policy", b"default-src 'none'; frame-ancestors 'none'"))
                if b"cache-control" not in existing and path.startswith("/api/"):
                    headers.append((b"cache-control", b"no-store"))
                message["headers"] = headers
            await send(message)

        await self.app(scope, receive, wrapped)


class RateLimitMiddleware:
    AUTH_PREFIXES = (
        "/api/v1/auth/login",
        "/api/v1/auth/register",
        "/api/v1/auth/refresh",
        "/api/v1/auth/password",
    )

    def __init__(self, app: ASGIApp, settings_getter: Callable[[], Any]) -> None:
        self.app = app
        self.settings_getter = settings_getter

    async def __call__(self, scope: Scope, receive: Receive, send: Send) -> None:
        if scope["type"] != "http":
            await self.app(scope, receive, send)
            return
        settings = self.settings_getter()
        path = scope.get("path", "")
        if scope.get("method") == "OPTIONS" or not path.startswith("/api/"):
            await self.app(scope, receive, send)
            return
        if not bool(getattr(settings, "rate_limit_enabled", True)):
            await self.app(scope, receive, send)
            return
        ip = client_ip(scope, bool(getattr(settings, "trust_proxy_headers", False)))
        window = int(getattr(settings, "rate_limit_window_sec", 60) or 60)
        is_auth = any(path.startswith(p) for p in self.AUTH_PREFIXES)
        limit = int(getattr(settings, "auth_rate_limit_per_minute" if is_auth else "rate_limit_per_minute", 600))
        bucket = "auth" if is_auth else "general"
        ok, retry = limiter.check(f"{bucket}:{ip}", limit, window)
        if not ok:
            await _send_json(
                send, 429,
                {"code": 429, "message": "请求过于频繁，请稍后再试", "data": None},
                [(b"retry-after", str(retry).encode())],
            )
            return
        await self.app(scope, receive, send)