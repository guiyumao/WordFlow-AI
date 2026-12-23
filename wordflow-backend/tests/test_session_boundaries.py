"""Session and practice boundaries — same assertions on SQLite and CloudBase.

Covers the T05 gaps: scene-practice submission (A-03), logout revoking an
already-issued access token (A-03), expired access + refresh rotation and
refresh-replay revocation (A-05). Fixtures use ``qa_sb_`` accounts and delete
every row they created, so the cloud dataset stays comparable to the snapshot.
"""
from __future__ import annotations

import time
import uuid

import pytest
from fastapi.testclient import TestClient
from sqlalchemy import text

PASSWORD = "QaSb!2026token"
DEVICE = {
    "device_id": "qa-sb-device",
    "device_name": "pytest",
    "platform": "windows",
    "app_version": "1.3.0",
}
USER_TABLES = (
    "scene_practice_events",
    "user_devices",
    "auth_sessions",
    "user_profiles",
    "user_settings",
    "login_logs",
)


@pytest.fixture(scope="module")
def client():
    from app.main import app

    with TestClient(app) as c:
        yield c


def _purge(user_id: str) -> None:
    from app.database.session import engine

    with engine.begin() as conn:
        for table in USER_TABLES:
            conn.execute(text(f'delete from "{table}" where user_id = :u'), {"u": user_id})
        conn.execute(text("delete from users where id = :u"), {"u": user_id})


@pytest.fixture
def account(client):
    name = f"qa_sb_{uuid.uuid4().hex[:8]}"
    resp = client.post(
        "/api/v1/auth/register",
        json={"username": name, "password": PASSWORD, "device": DEVICE},
    )
    assert resp.status_code == 200, resp.text
    data = resp.json()["data"]
    record = {
        "name": name,
        "id": data["user"]["id"],
        "access": data["access_token"],
        "refresh": data["refresh_token"],
        "auth": {"Authorization": f"Bearer {data['access_token']}"},
    }
    yield record
    _purge(record["id"])


def test_scene_practice_roundtrip(client, account):
    practice_id = str(uuid.uuid4())
    body = {
        "id": practice_id,
        "scene_key": "qa-sb-practice",
        "target": "qa",
        "phrase": "qa check",
        "first_independent": True,
        "second_independent": False,
        "completed_at": int(time.time() * 1000),
    }
    first = client.post("/api/v1/scene-practice", headers=account["auth"], json=body)
    assert first.status_code == 200, first.text
    saved = first.json()["data"]
    assert saved["id"] == practice_id
    # A non web/android device is normalized to "other" by the server.
    assert saved["platform"] == "other"

    replay = client.post("/api/v1/scene-practice", headers=account["auth"], json=body)
    assert replay.status_code == 200 and replay.json()["data"] == saved

    conflict = client.post(
        "/api/v1/scene-practice",
        headers=account["auth"],
        json={**body, "first_independent": False},
    )
    assert conflict.status_code == 409 and conflict.json()["code"] == 40991

    listing = client.get("/api/v1/scene-practice", headers=account["auth"])
    assert listing.status_code == 200
    assert any(item["id"] == practice_id for item in listing.json()["data"]["items"])


def test_logout_revokes_existing_access(client, account):
    out = client.post(
        "/api/v1/auth/logout",
        headers=account["auth"],
        json={"refresh_token": account["refresh"], "all_devices": False},
    )
    assert out.status_code == 200 and out.json()["data"]["logged_out"] is True

    me = client.get("/api/v1/auth/me", headers=account["auth"])
    assert me.status_code == 401 and me.json()["code"] == 40102


def test_expired_access_refreshes_then_replay_revokes(client, account):
    from app.core.security import jwt_decode, jwt_encode

    claims = jwt_decode(account["access"])
    expired = jwt_encode({**claims, "exp": int(time.time()) - 5})
    stale = client.get("/api/v1/auth/me", headers={"Authorization": f"Bearer {expired}"})
    assert stale.status_code == 401 and stale.json()["code"] == 40102

    refreshed = client.post(
        "/api/v1/auth/refresh",
        json={"refresh_token": account["refresh"], "device": DEVICE},
    )
    assert refreshed.status_code == 200, refreshed.text
    rotated = refreshed.json()["data"]
    fresh_auth = {"Authorization": f"Bearer {rotated['access_token']}"}
    assert client.get("/api/v1/auth/me", headers=fresh_auth).status_code == 200

    # Replaying the pre-rotation refresh token is treated as theft: the whole
    # session family is revoked, so even the freshly issued access token dies.
    replay = client.post(
        "/api/v1/auth/refresh",
        json={"refresh_token": account["refresh"], "device": DEVICE},
    )
    assert replay.status_code == 401 and replay.json()["code"] == 40106
    assert client.get("/api/v1/auth/me", headers=fresh_auth).status_code == 401

    # The rotated refresh token is dead too; the client must log in again.
    again = client.post(
        "/api/v1/auth/refresh",
        json={"refresh_token": rotated["refresh_token"], "device": DEVICE},
    )
    assert again.status_code == 401
