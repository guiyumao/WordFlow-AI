"""P15 安全加固回归：生产配置门禁、CORS、限流、请求体上限、安全头、注销与会话。"""
from __future__ import annotations

import json
import uuid
from types import SimpleNamespace

import pytest
from fastapi.testclient import TestClient
from sqlalchemy import text

PASSWORD = "QaP15!2026secure"
DEVICE = {"device_id": "qa-p15-device", "device_name": "pytest-p15", "platform": "windows", "app_version": "1.0.0"}


@pytest.fixture(scope="module")
def client():
    from app.main import app
    with TestClient(app) as c:
        yield c


@pytest.fixture(autouse=True)
def reset_limiter():
    from app.core.hardening import limiter
    limiter.reset()
    yield
    limiter.reset()


def _register(client, prefix="qa_p15"):
    name = f"{prefix}_{uuid.uuid4().hex[:8]}"
    resp = client.post("/api/v1/auth/register", json={"username": name, "password": PASSWORD, "device": DEVICE})
    assert resp.status_code == 200, resp.text
    d = resp.json()["data"]
    return name, d


def _purge(user_id: str):
    from app.database.session import engine
    for table in ("user_devices", "auth_sessions", "user_profiles", "user_settings", "login_logs"):
        with engine.begin() as conn:
            conn.execute(text(f'delete from "{table}" where user_id = :u'), {"u": user_id})
    with engine.begin() as conn:
        conn.execute(text("delete from users where id = :u"), {"u": user_id})


def test_production_config_rejects_unsafe_defaults():
    from app.core.hardening import production_config_issues
    bad = SimpleNamespace(
        jwt_secret="wordflow-dev-only-secret-change-me", client_token="", client_token_required=False,
        cors_allowed_origins="*", max_request_body_bytes=0, rate_limit_per_minute=0,
    )
    issues = production_config_issues(bad)
    joined = " ".join(issues)
    assert "JWT_SECRET" in joined and "CLIENT_TOKEN" in joined and "CORS_ALLOWED_ORIGINS" in joined
    assert "MAX_REQUEST_BODY_BYTES" in joined and "RATE_LIMIT_PER_MINUTE" in joined
    good = SimpleNamespace(
        jwt_secret="x" * 64, client_token="y" * 32, client_token_required=True,
        cors_allowed_origins="https://app.example.com", max_request_body_bytes=1024 * 1024,
        rate_limit_per_minute=600,
    )
    assert production_config_issues(good) == []


def test_security_headers_and_cors_are_explicit(client):
    r = client.get("/api/v1/health/live")
    assert r.status_code == 200
    assert r.headers["x-content-type-options"] == "nosniff"
    assert r.headers["x-frame-options"] == "DENY"
    assert r.headers["referrer-policy"] == "no-referrer"
    assert r.headers["cache-control"] == "no-store"
    ok = client.get("/api/v1/health/live", headers={"Origin": "http://127.0.0.1:5173"})
    assert ok.headers.get("access-control-allow-origin") == "http://127.0.0.1:5173"
    bad = client.get("/api/v1/health/live", headers={"Origin": "https://evil.example"})
    assert bad.headers.get("access-control-allow-origin") is None


def test_body_size_limit_returns_413_and_does_not_create_user(client, monkeypatch):
    from app.core.config import settings
    monkeypatch.setattr(settings, "max_request_body_bytes", 80)
    name = f"qa_p15_big_{uuid.uuid4().hex[:6]}"
    payload = {"username": name, "password": PASSWORD, "device": DEVICE, "padding": "x" * 200}
    r = client.post("/api/v1/auth/register", content=json.dumps(payload), headers={"Content-Type": "application/json"})
    assert r.status_code == 413
    assert r.json()["code"] == 413
    monkeypatch.setattr(settings, "max_request_body_bytes", 32 * 1024 * 1024)
    login = client.post("/api/v1/auth/login", json={"username": name, "password": PASSWORD, "device": DEVICE})
    assert login.status_code in (401, 404)


def test_rate_limit_returns_429_with_retry_after(client, monkeypatch):
    from app.core.config import settings
    monkeypatch.setattr(settings, "rate_limit_per_minute", 2)
    monkeypatch.setattr(settings, "auth_rate_limit_per_minute", 2)
    assert client.get("/api/v1/health/live").status_code == 200
    assert client.get("/api/v1/health/live").status_code == 200
    third = client.get("/api/v1/health/live")
    assert third.status_code == 429
    assert int(third.headers["retry-after"]) >= 1
    first_auth = client.post("/api/v1/auth/login", json={"username": "nobody_p15", "password": "badpassword"})
    second_auth = client.post("/api/v1/auth/login", json={"username": "nobody_p15", "password": "badpassword"})
    third_auth = client.post("/api/v1/auth/login", json={"username": "nobody_p15", "password": "badpassword"})
    assert first_auth.status_code in (401, 422, 409)
    assert second_auth.status_code in (401, 422, 409)
    assert third_auth.status_code == 429


def test_logout_and_refresh_reuse_revoke_sessions(client):
    name, d = _register(client)
    try:
        h = {"Authorization": f"Bearer {d['access_token']}"}
        assert client.get("/api/v1/auth/me", headers=h).status_code == 200
        assert client.post("/api/v1/auth/logout", headers=h, json={"all_devices": False}).status_code == 200
        assert client.get("/api/v1/auth/me", headers=h).status_code == 401
        # 重新登录后轮换 refresh，旧 refresh 重放必须撤销整个会话
        login = client.post("/api/v1/auth/login", json={"username": name, "password": PASSWORD, "device": DEVICE})
        ld = login.json()["data"]
        rotated = client.post("/api/v1/auth/refresh", json={
            "refresh_token": ld["refresh_token"], "device": {"device_id": "qa-p15-device-2"}})
        assert rotated.status_code == 200, rotated.text
        replay = client.post("/api/v1/auth/refresh", json={
            "refresh_token": ld["refresh_token"], "device": {"device_id": "qa-p15-device-2"}})
        assert replay.status_code == 401
        h2 = {"Authorization": f"Bearer {rotated.json()['data']['access_token']}"}
        assert client.get("/api/v1/auth/me", headers=h2).status_code == 401
    finally:
        _purge(d["user"]["id"])


def test_account_delete_revokes_access_and_blocks_admin_api(client):
    name, d = _register(client, "qa_p15_del")
    h = {"Authorization": f"Bearer {d['access_token']}"}
    try:
        assert client.get("/api/v1/p13/admin/papers", headers=h).status_code == 403
        assert client.delete("/api/v1/auth/account?purge_data=true", headers=h).status_code == 200
        assert client.get("/api/v1/auth/me", headers=h).status_code == 401
    finally:
        _purge(d["user"]["id"])


def test_production_health_hides_internals(client, monkeypatch):
    from app.core.config import settings
    monkeypatch.setattr(settings, "app_env", "production")
    health = client.get("/api/v1/health").json()["data"]
    assert health["db_ok"] is True
    for leaked in ("llm_model", "app_env", "data_backend", "driver", "llm_configured"):
        assert leaked not in health
    ready = client.get("/api/v1/health/ready").json()["data"]
    for leaked in ("database", "data_backend", "driver", "llm_configured"):
        assert leaked not in ready
    settings_resp = client.get("/api/v1/settings").json()["data"]
    assert "llm_model" not in settings_resp and "llm_provider" not in settings_resp