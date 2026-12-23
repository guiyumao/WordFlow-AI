from contextlib import asynccontextmanager
from hmac import compare_digest
import logging
from pathlib import Path
import threading
import time
import uuid

from alembic import command
from alembic.autogenerate import compare_metadata
from alembic.config import Config
from alembic.migration import MigrationContext
from alembic.script import ScriptDirectory
from fastapi import FastAPI, Request
from fastapi.middleware.cors import CORSMiddleware
from fastapi.responses import JSONResponse
from sqlalchemy import inspect

from app.api.v1.router import api_router
from app.core.config import settings
from app.core.hardening import (
    BodySizeLimitMiddleware,
    RateLimitMiddleware,
    SecurityHeadersMiddleware,
    parse_origins,
    production_config_issues,
)
from app.core.exceptions import register_exception_handlers
from app.database.base import Base
from app.database.schema_gate import run_startup_gate
from app.database.session import data_backend_name, engine
from app.models import all_models  # noqa: F401


_MIGRATION_LOCK = threading.Lock()
logger = logging.getLogger("wordflow.startup")


def client_token_state(token: str, required: bool) -> str:
    """Decide what an empty/blank CLIENT_TOKEN means before the app starts serving.

    Returns ``"enforced"``, ``"disabled"`` or ``"required-missing"``. The check used to be
    a silent short circuit: ``if token and path.startswith(...)`` meant a deployment with
    an empty token served every private route with no shared secret and said nothing.
    """
    if token.strip():
        return "enforced"
    return "required-missing" if required else "disabled"


@asynccontextmanager
async def lifespan(_app: FastAPI):
    if settings.is_production and settings.jwt_secret == "wordflow-dev-only-secret-change-me":
        raise RuntimeError("APP_ENV=prod requires a unique JWT_SECRET; refusing to start with the placeholder.")
    if settings.is_production:
        issues = production_config_issues(settings)
        if issues:
            raise RuntimeError("生产环境安全配置不完整，拒绝启动: " + "; ".join(issues))
    if settings.is_production and not settings.client_token_required:
        logger.warning("production 环境要求 CLIENT_TOKEN_REQUIRED=true")
    state = client_token_state(settings.client_token, settings.client_token_required)
    if state == "required-missing":
        raise RuntimeError(
            "CLIENT_TOKEN_REQUIRED=true but CLIENT_TOKEN is empty: refusing to start with the "
            "/api/v1 token check silently disabled. Set CLIENT_TOKEN (and the matching value "
            "on the device) or unset CLIENT_TOKEN_REQUIRED for a local-only run."
        )
    if state == "disabled":
        logger.warning(
            "CLIENT_TOKEN is empty: /api/v1/* accepts requests without X-Client-Token. "
            "This is only acceptable on a local development box; lan_test/production must "
            "set CLIENT_TOKEN and CLIENT_TOKEN_REQUIRED=true."
        )
    config = Config(str(Path(__file__).resolve().parents[1] / "alembic.ini"))
    if data_backend_name() == "cloudbase":
        run_startup_gate(engine)
    # Serialise startup migration: several processes/threads (pytest clients, uvicorn workers)
    # must never run Alembic's env.py at the same time on one database.
    with _MIGRATION_LOCK:
        with engine.begin() as connection:
            config.attributes["connection"] = connection
            migration = MigrationContext.configure(connection, opts={"compare_server_default": True})
            head = ScriptDirectory.from_config(config).get_current_head()
            current = migration.get_current_revision()
            if current is None:
                tables = set(inspect(connection).get_table_names()) - {"alembic_version"}
                if tables:
                    # Pre-1.3 installs never stamped Alembic. Recover the revision from
                    # schema markers, but refuse a database that has columns the current
                    # models do not know about (never silently "upgrade" a foreign schema).
                    known = set(Base.metadata.tables)
                    legacy_tables = tables - known
                    if legacy_tables - {"wrong_question"}:
                        raise RuntimeError(f"Unrecognized unversioned WordFlow database schema: {legacy_tables}")
                    for table in tables & known:
                        actual = {column["name"] for column in inspect(connection).get_columns(table)}
                        modeled = {column.key for column in Base.metadata.tables[table].columns}
                        if actual - modeled:
                            raise RuntimeError(f"Unrecognized unversioned WordFlow database schema in {table}")
                    progress_columns = {c["name"] for c in inspect(connection).get_columns("user_word_progress")}
                    review_columns = {c["name"] for c in inspect(connection).get_columns("review_log")}
                    if "user_id" in progress_columns:
                        # Do not stamp "head" on old multiuser installations. Each
                        # revision adds data or constraints the next migration expects.
                        inspector = inspect(connection)
                        role_column = "users" in tables and "role" in {
                            c["name"] for c in inspector.get_columns("users")
                        }
                        role_audit = "account_role_audit" in tables
                        editorial_tables = {"editorial_scenes", "editorial_releases", "editorial_scene_audit"}
                        editorial_present = tables & editorial_tables
                        if role_column != role_audit or (editorial_present and not role_audit):
                            raise RuntimeError("Unrecognized unversioned WordFlow role schema")
                        if editorial_present:
                            if editorial_present != editorial_tables:
                                raise RuntimeError("Incomplete unversioned WordFlow scene schema")
                            for table in editorial_tables:
                                actual = {c["name"] for c in inspector.get_columns(table)}
                                expected = {c.name for c in Base.metadata.tables[table].columns}
                                if actual != expected:
                                    raise RuntimeError(f"Incomplete unversioned WordFlow scene schema in {table}")
                            recovered = "0008"
                            if "scene_practice_events" in tables:
                                actual = {c["name"] for c in inspector.get_columns("scene_practice_events")}
                                expected = {c.name for c in Base.metadata.tables["scene_practice_events"].columns}
                                if actual != expected:
                                    raise RuntimeError("Incomplete unversioned WordFlow scene practice schema")
                                recovered = "0009"
                        elif "scene_practice_events" in tables:
                            raise RuntimeError("Unversioned scene practice history is missing its prerequisite schema")
                        elif role_audit:
                            recovered = "0007"
                        elif "mastery_evidence" in tables:
                            evidence = {c["name"] for c in inspect(connection).get_columns("mastery_evidence")}
                            recovered = "0006" if {"attempt_id", "answered_at"} <= evidence else "0005"
                        else:
                            recovered = "0004"
                        personal_tables = {"user_saved_sentence", "user_word_note"}
                        present_personal = tables & personal_tables
                        if present_personal:
                            # Revision 0010 adds cloud sentences/notes; only stamp it when both
                            # tables exist with exactly the modeled columns, otherwise refuse.
                            if present_personal != personal_tables or recovered != "0009":
                                raise RuntimeError("Incomplete unversioned WordFlow personal content schema")
                            for table in sorted(personal_tables):
                                actual = {c["name"] for c in inspect(connection).get_columns(table)}
                                expected = {c.name for c in Base.metadata.tables[table].columns}
                                if actual != expected:
                                    raise RuntimeError(f"Incomplete unversioned WordFlow personal content schema in {table}")
                            recovered = "0010"
                        command.stamp(config, recovered)
                    elif "voided_at" in review_columns:
                        command.stamp(config, "0003")
                    else:
                        command.stamp(config, "0001")
            if current != head:
                command.upgrade(config, "head")
    yield


_hide_docs = settings.is_production
app = FastAPI(
    title=settings.app_name,
    version=settings.app_version,
    lifespan=lifespan,
    docs_url=None if _hide_docs else "/docs",
    redoc_url=None if _hide_docs else "/redoc",
    openapi_url=None if _hide_docs else "/openapi.json",
)


@app.middleware("http")
async def trace_requests(request: Request, call_next):
    """Give every request an id so a 5xx log line can be matched to one call."""
    request_id = uuid.uuid4().hex[:12]
    request.state.request_id = request_id
    started = time.perf_counter()
    try:
        response = await call_next(request)
    except Exception:
        # Re-raised into the generic handler, which logs the same request id.
        logger.exception(
            "request crashed method=%s path=%s request_id=%s",
            request.method, request.url.path, request_id,
        )
        raise
    elapsed_ms = (time.perf_counter() - started) * 1000
    response.headers["X-Request-Id"] = request_id
    logger.log(
        logging.WARNING if response.status_code >= 500 else logging.INFO,
        "request method=%s path=%s status=%s duration_ms=%.1f request_id=%s",
        request.method, request.url.path, response.status_code, elapsed_ms, request_id,
    )
    return response


@app.middleware("http")
async def protect_private_api(request: Request, call_next):
    token = settings.client_token.strip()
    if token and request.url.path.startswith("/api/v1/") and request.url.path != "/api/v1/health":
        supplied = request.headers.get("X-Client-Token", "")
        if not compare_digest(token.encode(), supplied.encode()):
            return JSONResponse(
                status_code=401,
                content={"code": 40101, "message": "请检查客户端访问令牌。", "data": None},
            )
    return await call_next(request)


app.add_middleware(
    CORSMiddleware,
    allow_origins=parse_origins(settings.cors_allowed_origins),
    allow_origin_regex=None,
    allow_credentials=False,
    allow_methods=["GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"],
    allow_headers=["Authorization", "Content-Type", "Accept", "X-Client-Token", "X-Request-Id"],
    expose_headers=["X-Request-Id", "Retry-After"],
)
app.add_middleware(SecurityHeadersMiddleware, settings_getter=lambda: settings)
app.add_middleware(BodySizeLimitMiddleware, settings_getter=lambda: settings)
app.add_middleware(RateLimitMiddleware, settings_getter=lambda: settings)

register_exception_handlers(app)
app.include_router(api_router)
