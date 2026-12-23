"""Cloud-mode concurrency / optimistic-lock tests. Skipped unless RUN_CLOUDBASE_TESTS=1.

Covered (see docs/cloudbase-split/02_ARCH.md §2.4):
* the same editorial revision claimed twice concurrently -> exactly one 200, the rest 409;
* two concurrent registrations of one username -> exactly one 200, the other 409;
* repeated check-in pushes converge (idempotent) instead of raising.
"""
from __future__ import annotations

import os
import uuid
from concurrent.futures import ThreadPoolExecutor

import pytest
from fastapi.testclient import TestClient
from sqlalchemy import text

pytestmark = pytest.mark.skipif(
    os.getenv("RUN_CLOUDBASE_TESTS") != "1", reason="cloud tests gated by RUN_CLOUDBASE_TESTS=1"
)

DEVICE = {"device_id": "qa-t-race", "device_name": "race", "platform": "windows", "app_version": "1.3.0"}
PASSWORD = "QaRace!2026"
CONTENT = {
    "target": "race",
    "phrase": "race condition",
    "meaning": "concurrency probe",
    "scene": "Office",
    "first": "We hit a race condition in the test.",
    "firstZh": "我们在测试里撞到了竞态条件。",
    "second": "A race condition is hard to reproduce.",
    "secondZh": "竞态条件很难复现。",
    "tip": "cloud concurrency probe",
}


@pytest.fixture(scope="module")
def client():
    from app.database.session import data_backend_name

    if data_backend_name() != "cloudbase":
        pytest.skip("DATABASE_URL 未指向 cloudbase")
    from app.main import app

    with TestClient(app) as c:
        yield c


@pytest.fixture(scope="module")
def assets(client):
    """Two throw-away staff users (admin author + reviewer) with full row cleanup."""
    from app.database.session import engine

    suffix = uuid.uuid4().hex[:6]
    people = {}
    for role, label in (("admin", "admin"), ("reviewer", "reviewer")):
        name = f"qa_t_race_{label}_{suffix}"
        resp = client.post("/api/v1/auth/register", json={"username": name, "password": PASSWORD, "device": DEVICE})
        assert resp.status_code == 200, resp.text
        user_id = resp.json()["data"]["user"]["id"]
        with engine.begin() as conn:
            conn.execute(text("update users set role = :r where id = :u"), {"r": role, "u": user_id})
        login = client.post("/api/v1/auth/login", json={"username": name, "password": PASSWORD, "device": DEVICE})
        people[label] = {
            "id": user_id,
            "name": name,
            "auth": {"Authorization": f"Bearer {login.json()['data']['access_token']}"},
        }

    yield people

    with engine.begin() as conn:
        for person in people.values():
            scenes = [
                r[0]
                for r in conn.execute(
                    text("select id from editorial_scenes where author_id = :u"), {"u": person["id"]}
                ).all()
            ]
            for sid in scenes:
                for table in ("editorial_scene_audit", "editorial_releases"):
                    conn.execute(text(f"delete from {table} where scene_id = :s"), {"s": sid})
                conn.execute(text("delete from editorial_scenes where id = :s"), {"s": sid})
            for table in ("user_devices", "auth_sessions", "user_profiles", "user_settings", "checkin_records",
                          "sync_operations", "sync_changes", "user_word_progress", "login_logs"):
                conn.execute(text(f'delete from "{table}" where user_id = :u'), {"u": person["id"]})
            conn.execute(text("delete from users where id = :u"), {"u": person["id"]})


def test_concurrent_publish_of_same_revision(client, assets):
    auth = assets["admin"]["auth"]
    reviewer = assets["reviewer"]["auth"]
    created = client.post("/api/v1/admin/scenes", headers=auth, json={"content": CONTENT})
    assert created.status_code == 200, created.text
    scene_id = created.json()["data"]["id"]

    assert client.post(f"/api/v1/admin/scenes/{scene_id}/submit", headers=auth, json={"revision": 1}).status_code == 200
    approved = client.post(f"/api/v1/admin/scenes/{scene_id}/approve", headers=reviewer, json={"revision": 2})
    assert approved.status_code == 200, approved.text

    def publish(_):
        return client.post(f"/api/v1/admin/scenes/{scene_id}/publish", headers=auth, json={"revision": 3}).status_code

    with ThreadPoolExecutor(max_workers=4) as pool:
        codes = list(pool.map(publish, range(4)))

    assert codes.count(200) == 1, codes
    assert set(codes) - {200} == {409}, codes


def test_concurrent_duplicate_register(client):
    from app.database.session import engine

    name = f"qa_t_dup_{uuid.uuid4().hex[:6]}"

    def register(_):
        return client.post(
            "/api/v1/auth/register", json={"username": name, "password": PASSWORD, "device": DEVICE}
        ).status_code

    with ThreadPoolExecutor(max_workers=3) as pool:
        codes = list(pool.map(register, range(3)))

    assert codes.count(200) == 1 and codes.count(409) == 2, codes

    with engine.begin() as conn:
        uid = conn.execute(text("select id from users where username = :n"), {"n": name}).scalar()
        for table in ("user_devices", "auth_sessions", "user_profiles", "user_settings", "login_logs"):
            conn.execute(text(f'delete from "{table}" where user_id = :u'), {"u": uid})
        conn.execute(text("delete from users where id = :u"), {"u": uid})


def test_repeated_checkin_converges(client, assets):
    auth = assets["admin"]["auth"]
    payload = {"checkins": [{"checkin_date": "2026-12-20"}], "operation_id": "qa-race-checkin"}
    codes = [client.post("/api/v1/sync/push", headers=auth, json=payload).status_code for _ in range(3)]
    assert codes == [200, 200, 200], codes
