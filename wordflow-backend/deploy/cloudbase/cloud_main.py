"""Same-origin HTTP entry for WordFlow on CloudBase Run."""
from collections import deque
from contextlib import asynccontextmanager
from pathlib import Path
import time

from fastapi import FastAPI, Request
from fastapi.responses import FileResponse, JSONResponse
from fastapi.staticfiles import StaticFiles

from app.api.v1.router import api_router
from app.core.config import settings
from app.core.exceptions import register_exception_handlers
from app.database.schema_gate import run_startup_gate
from app.database.session import data_backend_name, engine
from app.models import all_models  # register all models for schema comparison


@asynccontextmanager
async def startup(app):
    if not settings.is_production or len(settings.jwt_secret) < 48 or data_backend_name() != "cloudbase":
        raise RuntimeError("Missing production settings")
    run_startup_gate(engine, allow_upgrade=False)
    try:
        yield
    finally:
        engine.dispose()


app = FastAPI(lifespan=startup, openapi_url=None, docs_url=None, redoc_url=None)
register_exception_handlers(app)
app.include_router(api_router)
web = Path(__file__).parent / "web"
app.mount("/assets", StaticFiles(directory=web / "assets"))
if (web / "scene-photos").is_dir():
    app.mount("/scene-photos", StaticFiles(directory=web / "scene-photos"))
recent = {"register": deque(), "login": deque(), "ai": deque(), "image": deque()}


def limited(group, maximum):
    # Per worker, rolling minute. No untrusted client/IP keys in the cache.
    now = time.monotonic()
    queue = recent[group]
    while queue and queue[0] <= now - 60:
        queue.popleft()
    if len(queue) >= maximum:
        return True
    queue.append(now)
    return False


@app.middleware("http")
async def protect(request: Request, call_next):
    path = request.url.path.rstrip("/")
    if path in ("/api/v1/auth/legacy-data", "/api/v1/auth/claim-legacy", "/api/v1/ai/scene-image/audit"):
        return JSONResponse({"code": 40301, "message": "此操作仅限本地管理。"}, 403)
    if ((path == "/api/v1/auth/register" and limited("register", 5))
            or (path == "/api/v1/auth/login" and limited("login", 60))
            or (path == "/api/v1/ai/scene-image" and limited("image", 60))
            or (path.startswith("/api/v1/ai/") and request.method == "POST" and limited("ai", 20))):
        return JSONResponse({"code": 42901, "message": "请求频繁，请稍后再试。"}, 429)
    response = await call_next(request)
    response.headers["X-Content-Type-Options"] = "nosniff"
    response.headers["X-Frame-Options"] = "DENY"
    if path.startswith("/assets/"):
        cache_control = "public, max-age=31536000, immutable"
    elif path.startswith("/scene-photos/"):
        cache_control = "public, max-age=86400"
    else:
        cache_control = "no-store"
    response.headers["Cache-Control"] = cache_control
    return response


@app.get("/")
@app.get("/login")
@app.get("/intro")
@app.get("/learn")
@app.get("/admin")
async def index():
    return FileResponse(web / "index.html")
