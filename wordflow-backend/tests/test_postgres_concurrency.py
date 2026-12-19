"""Real PostgreSQL integration checks (concurrency + constraints).

Run only against a dedicated PostgreSQL test database:

    $env:DATABASE_URL="postgresql+psycopg://wordflow_test_user:...@127.0.0.1:5432/wordflow_test"
    $env:RUN_PG_TESTS="1"
    .venv\Scripts\python.exe -m pytest tests\test_postgres_concurrency.py -q

They are skipped under SQLite because SQLite cannot reproduce PostgreSQL locking,
unique-index and ON CONFLICT behaviour faithfully.
"""
import os
import threading
import uuid
from concurrent.futures import ThreadPoolExecutor

import pytest
from fastapi.testclient import TestClient

from app.main import app
from tests.auth_helpers import register

pytestmark = pytest.mark.skipif(
    os.environ.get("RUN_PG_TESTS") != "1", reason="PostgreSQL-only test; set RUN_PG_TESTS=1"
)


def _client():
    return TestClient(app)


def test_postgres_dialect_is_really_postgres():
    from app.database.session import engine

    assert engine.dialect.name == "postgresql"
    with engine.connect() as conn:
        assert conn.exec_driver_sql("SELECT version()").scalar().startswith("PostgreSQL")


def test_concurrent_duplicate_username_only_one_wins():
    username = f"race{uuid.uuid4().hex[:8]}"

    def attempt(_):
        with _client() as client:
            return client.post("/api/v1/auth/register", json={
                "username": username, "password": "Passw0rd!",
                "device": {"device_id": f"r{uuid.uuid4().hex[:6]}", "device_name": "race",
                           "platform": "test", "app_version": "1.3.0"},
            }).status_code

    with ThreadPoolExecutor(max_workers=4) as pool:
        codes = list(pool.map(attempt, range(4)))
    assert codes.count(200) == 1, codes
    assert set(codes) <= {200, 409}


def test_concurrent_checkin_one_row_and_same_visible_state():
    with _client() as client:
        user = register(client, "pg_checkin")
        barrier = threading.Barrier(2)
        results = []

        def push():
            barrier.wait()
            results.append(user.post("/api/v1/sync/push", json={
                "operation_id": f"ci-{uuid.uuid4()}", "checkins": [{"checkin_date": "2026-12-11"}]
            }).status_code)

        threads = [threading.Thread(target=push) for _ in range(2)]
        for t in threads:
            t.start()
        for t in threads:
            t.join()
        assert results == [200, 200]
        status = user.get("/api/v1/sync/status").json()["data"]
        assert status["counts"]["checkins"] == 1


def test_concurrent_same_progress_push_keeps_single_row():
    with _client() as client:
        user = register(client, "pg_progress")
        item = {
            "id": f"p-{uuid.uuid4().hex[:10]}", "word_id": 101, "word_text": "abandon",
            "pack_id": "CET4", "is_in_wordbook": True, "mastery_level": 3, "reps": 1,
            "last_review_at": 1796640000000, "updated_at": 1796640000000,
        }

        def push(_):
            return user.post("/api/v1/sync/push", json={"progress_items": [item]}).status_code

        with ThreadPoolExecutor(max_workers=3) as pool:
            codes = list(pool.map(push, range(3)))
        assert all(code == 200 for code in codes), codes
        dashboard = user.get("/api/v1/statistics/dashboard").json()["data"]["vocab"]
        assert dashboard["tracked"] == 1


def test_cross_user_write_is_rejected_by_database_state():
    with _client() as client:
        a = register(client, "pg_a")
        b = register(client, "pg_b")
        progress = {"id": f"iso-{uuid.uuid4().hex[:8]}", "word_id": 55, "pack_id": "CET4",
                    "is_in_wordbook": True, "updated_at": 1796640000000}
        assert a.post("/api/v1/sync/push", json={"progress_items": [progress]}).status_code == 200
        hijack = b.post("/api/v1/sync/push", json={"progress_items": [progress]}).json()["data"]
        assert hijack["conflicts"][0]["reason"] == "owned_by_other_user"
        assert b.get("/api/v1/statistics/dashboard").json()["data"]["vocab"]["tracked"] == 0
