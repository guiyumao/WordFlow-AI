"""Cloud-mode acceptance tests. Skipped unless RUN_CLOUDBASE_TESTS=1.

These talk to the real CloudBase PostgreSQL gateway through the app's adapter, so
they are gated: ``pytest -q`` stays offline and green by default. Fixtures use a
``qa_t_`` username prefix and remove their own rows in teardown.
"""
from __future__ import annotations

import os
import uuid

import pytest
from fastapi.testclient import TestClient
from sqlalchemy import text

pytestmark = pytest.mark.skipif(
    os.getenv("RUN_CLOUDBASE_TESTS") != "1", reason="cloud tests gated by RUN_CLOUDBASE_TESTS=1"
)

DEVICE = {"device_id": "qa-t-suite", "device_name": "pytest", "platform": "windows", "app_version": "1.3.0"}
PASSWORD = "QaT!2026suite"


@pytest.fixture(scope="module")
def client():
    from app.database.session import data_backend_name

    if data_backend_name() != "cloudbase":
        pytest.skip("DATABASE_URL 未指向 cloudbase")

    from app.main import app

    with TestClient(app) as c:
        yield c


@pytest.fixture
def user(client):
    from app.database.session import engine

    name = f"qa_t_{uuid.uuid4().hex[:8]}"
    resp = client.post("/api/v1/auth/register", json={"username": name, "password": PASSWORD, "device": DEVICE})
    assert resp.status_code == 200, resp.text
    user_id = resp.json()["data"]["user"]["id"]
    yield {"name": name, "id": user_id, "token": resp.json()["data"]["access_token"]}

    with engine.begin() as conn:
        for table in ("user_devices", "auth_sessions", "user_profiles", "user_settings", "checkin_records",
                      "sync_operations", "sync_changes", "user_word_progress", "login_logs"):
            conn.execute(text(f'delete from "{table}" where user_id = :u'), {"u": user_id})
        conn.execute(text("delete from users where id = :u"), {"u": user_id})


def test_health_reports_cloudbase(client):
    health = client.get("/api/v1/health").json()["data"]
    ready = client.get("/api/v1/health/ready").json()["data"]
    assert health["data_backend"] == "cloudbase" and health["db_ok"] is True
    assert ready["database"] == "postgresql" and ready["data_backend"] == "cloudbase"


def test_login_and_me(client, user):
    auth = {"Authorization": f"Bearer {user['token']}"}
    me = client.get("/api/v1/auth/me", headers=auth)
    assert me.status_code == 200 and me.json()["data"]["user"]["username"] == user["name"]

    again = client.post("/api/v1/auth/login", json={"username": user["name"], "password": PASSWORD, "device": DEVICE})
    assert again.status_code == 200


def test_duplicate_username_conflicts(client, user):
    resp = client.post("/api/v1/auth/register", json={"username": user["name"], "password": PASSWORD, "device": DEVICE})
    assert resp.status_code == 409 and resp.json()["code"] == 40901


def test_admin_endpoints_are_role_guarded(client, user):
    auth = {"Authorization": f"Bearer {user['token']}"}
    assert client.get("/api/v1/admin/users").status_code == 401
    assert client.get("/api/v1/admin/users", headers=auth).status_code == 403
    assert client.get("/api/v1/admin/diagnostics", headers=auth).status_code == 403


def test_sync_push_is_idempotent(client, user):
    auth = {"Authorization": f"Bearer {user['token']}"}
    payload = {"checkins": [{"checkin_date": "2026-12-20"}], "operation_id": "qa-t-suite-op"}
    first = client.post("/api/v1/sync/push", headers=auth, json=payload)
    second = client.post("/api/v1/sync/push", headers=auth, json=payload)
    assert first.status_code == 200 and second.status_code == 200
    assert first.json()["data"]["replayed"] is False
    assert second.json()["data"]["replayed"] is True
