import json
import uuid

from fastapi.testclient import TestClient

from app.main import app
from tests.auth_helpers import register


def device(name="dev"):
    return {"device_id": f"{name}-{uuid.uuid4().hex[:8]}", "device_name": name,
            "platform": "test", "app_version": "1.3.0"}


def test_register_login_me_and_duplicate_username():
    with TestClient(app) as client:
        username = f"acc{uuid.uuid4().hex[:8]}"
        first = client.post("/api/v1/auth/register",
                            json={"username": username, "password": "Passw0rd!", "device": device()})
        assert first.status_code == 200
        assert first.json()["data"]["user"]["username"] == username
        duplicate = client.post("/api/v1/auth/register",
                                json={"username": username.upper(), "password": "Passw0rd!", "device": device()})
        assert duplicate.status_code == 409
        login = client.post("/api/v1/auth/login",
                            json={"username": username, "password": "Passw0rd!", "device": device("phone")})
        assert login.status_code == 200
        headers = {"Authorization": "Bearer " + login.json()["data"]["access_token"]}
        me = client.get("/api/v1/auth/me", headers=headers)
        assert me.status_code == 200
        assert me.json()["data"]["user"]["username"] == username
        assert client.get("/api/v1/auth/me").status_code == 401


def test_password_hash_is_never_stored_in_plain_text():
    with TestClient(app) as client:
        username = f"hash{uuid.uuid4().hex[:8]}"
        client.post("/api/v1/auth/register",
                    json={"username": username, "password": "Passw0rd!", "device": device()})
    from app.database.session import SessionLocal
    from app.models.all_models import UserModel

    db = SessionLocal()
    try:
        user = db.query(UserModel).filter(UserModel.username == username).one()
        assert user.password_hash.startswith("scrypt$")
        assert "Passw0rd!" not in user.password_hash
    finally:
        db.close()


def test_refresh_rotation_and_logout_revoke():
    with TestClient(app) as client:
        session = register(client)
        refresh = session.data["refresh_token"]
        rotated = client.post("/api/v1/auth/refresh",
                              json={"refresh_token": refresh, "device": device("phone")})
        assert rotated.status_code == 200
        assert rotated.json()["data"]["refresh_token"] != refresh
        rotated_token = rotated.json()["data"]["refresh_token"]
        headers = {"Authorization": "Bearer " + rotated.json()["data"]["access_token"]}
        logout = client.post("/api/v1/auth/logout", json={"refresh_token": rotated_token}, headers=headers)
        assert logout.status_code == 200
        after_logout = client.post("/api/v1/auth/refresh", json={"refresh_token": rotated_token})
        assert after_logout.status_code == 401
        # replaying an already-rotated refresh token revokes the whole session
        replay = client.post("/api/v1/auth/refresh",
                             json={"refresh_token": refresh, "device": device("phone")})
        assert replay.status_code == 401


def test_refresh_token_replay_revokes_session():
    with TestClient(app) as client:
        session = register(client)
        first_refresh = session.data["refresh_token"]
        rotated = client.post("/api/v1/auth/refresh",
                              json={"refresh_token": first_refresh, "device": device("phone")})
        assert rotated.status_code == 200
        rotated_token = rotated.json()["data"]["refresh_token"]
        replay = client.post("/api/v1/auth/refresh",
                             json={"refresh_token": first_refresh, "device": device("phone")})
        assert replay.status_code == 401
        assert client.post("/api/v1/auth/refresh",
                           json={"refresh_token": rotated_token}).status_code == 401


def test_user_data_isolation_between_two_accounts():
    with TestClient(app) as client:
        user_a = register(client, "iso_a")
        user_b = register(client, "iso_b")
        progress = {
            "id": "shared-progress-id", "word_id": 42, "pack_id": "CET4", "is_in_wordbook": True,
            "mastery_level": 4, "fsrs_state": 2, "difficulty": 4.5, "stability": 10.0,
            "reps": 2, "last_review_at": 1700000000000, "updated_at": 1700000000000,
        }
        push = user_a.post("/api/v1/sync/push", json={"progress_items": [progress]})
        assert push.status_code == 200, push.text

        dashboard_a = user_a.get("/api/v1/statistics/dashboard").json()["data"]["vocab"]["tracked"]
        dashboard_b = user_b.get("/api/v1/statistics/dashboard").json()["data"]["vocab"]["tracked"]
        assert dashboard_a == 1 and dashboard_b == 0

        hijack = user_b.post("/api/v1/sync/push", json={"progress_items": [progress]})
        assert hijack.status_code == 200
        assert hijack.json()["data"]["conflicts"][0]["reason"] == "owned_by_other_user"
        assert user_b.get("/api/v1/statistics/dashboard").json()["data"]["vocab"]["tracked"] == 0

        story = user_a.post("/api/v1/ai/stories",
                            json={"target_words": ["address"], "theme": "isolation",
                                  "exam_system": "CET4", "cefr_level": "B2"}).json()["data"]
        assert user_b.get(f"/api/v1/ai/stories/{story['story_id']}").status_code == 404
        assert user_a.get(f"/api/v1/ai/stories/{story['story_id']}").status_code == 200

        from app.database.session import SessionLocal
        from app.models.all_models import ExamPaperModel

        db = SessionLocal()
        try:
            db.add(ExamPaperModel(
                id="local-paper", system_id="CET4", year=2025, month=6, paper_no=1,
                title="public paper", payload_json='{"sections": [{"name": "Reading", '
                '"questions": [{"id": "q1", "stem": "Choose A", "options": ["A", "B"], '
                '"score": 2.0, "answer": "A"}]}]}',
            ))
            db.commit()
        finally:
            db.close()

        attempt = user_a.post("/api/v1/exams/attempts",
                              json={"paper_id": "local-paper", "mode": "FULL_EXAM"}).json()["data"]["attempt_id"]
        assert user_b.post(f"/api/v1/exams/attempts/{attempt}/answers",
                           json={"answers": [{"question_id": "q1", "user_answer": "A"}]}).status_code == 404


def test_sync_push_is_idempotent_and_pull_is_user_scoped():
    with TestClient(app) as client:
        user_a = register(client, "sync_a")
        user_b = register(client, "sync_b")
        operation = f"op-{uuid.uuid4()}"
        payload = {
            "operation_id": operation,
            "review_logs": [{
                "id": "log-v13", "progress_id": "progress-v13", "rating": 3, "state_before": 0,
                "stability_before": 0.0, "difficulty_before": 5.0, "elapsed_days": 0.0,
                "scheduled_days": 3.0, "review_duration_ms": 2000, "reviewed_at": 1796640000000,
            }],
            "checkins": [{"checkin_date": "2026-12-11"}],
        }
        first = user_a.post("/api/v1/sync/push", json=payload)
        second = user_a.post("/api/v1/sync/push", json=payload)
        assert first.status_code == second.status_code == 200
        assert first.json()["data"]["replayed"] is False
        assert second.json()["data"]["replayed"] is True
        assert second.json()["data"]["synced_log_ids"] == ["log-v13"]

        status = user_a.get("/api/v1/sync/status").json()["data"]
        assert status["counts"]["review_logs"] == 1
        assert status["counts"]["checkins"] == 1

        pull_a = user_a.get("/api/v1/sync/pull", params={"cursor": 0}).json()["data"]
        pull_b = user_b.get("/api/v1/sync/pull", params={"cursor": 0}).json()["data"]
        assert {c["entity_type"] for c in pull_a["changes"]} >= {"review_log", "checkin"}
        assert pull_b["changes"] == []


def test_concurrent_checkin_keeps_one_row():
    with TestClient(app) as client:
        user = register(client, "checkin_user")
        for _ in range(2):
            resp = user.post("/api/v1/sync/push", json={
                "operation_id": f"checkin-{uuid.uuid4()}", "checkins": [{"checkin_date": "2026-12-11"}]
            })
            assert resp.status_code == 200
        assert user.get("/api/v1/sync/status").json()["data"]["counts"]["checkins"] == 1


def test_legacy_claim_moves_only_unowned_rows():
    from app.database.session import SessionLocal
    from app.models.all_models import UserWordProgressModel

    with TestClient(app) as client:
        user = register(client, "claim_user")
        db = SessionLocal()
        try:
            db.add(UserWordProgressModel(id="legacy-progress", user_id="legacy", word_id=7, pack_id="CET4"))
            db.commit()
        finally:
            db.close()
        summary = user.get("/api/v1/auth/legacy-data").json()["data"]
        assert summary["word_progress"] >= 1
        claimed = user.post("/api/v1/auth/claim-legacy", json={"confirm": True}).json()["data"]
        assert claimed["claimed"] >= 1
        after = user.get("/api/v1/auth/legacy-data").json()["data"]
        assert after["word_progress"] == 0
        assert user.get("/api/v1/statistics/dashboard").json()["data"]["vocab"]["tracked"] >= 1


def test_admin_endpoints_require_admin_role():
    with TestClient(app) as client:
        user = register(client, "plain_user")
        assert user.get("/api/v1/admin/diagnostics").status_code == 403
        me = user.get("/api/v1/auth/me").json()["data"]["user"]
        assert me["is_admin"] is False


def test_account_deletion_revokes_access():
    with TestClient(app) as client:
        user = register(client, "delete_user")
        deleted = user.delete("/api/v1/auth/account?purge_data=false")
        assert deleted.status_code == 200
        assert user.get("/api/v1/auth/me").status_code == 401


def test_device_list_and_remote_logout(monkeypatch):
    from app.api.v1.auth import settings
    monkeypatch.setattr(settings, "server_instance_id", "test-instance")
    with TestClient(app) as client:
        primary = register(client)
        assert primary.data["server_instance_id"] == "test-instance"
        other = device("tablet")
        secondary = client.post("/api/v1/auth/login", json={
            "username": primary.data["user"]["username"], "password": "Passw0rd!", "device": other
        }).json()["data"]
        path = "/api/v1/auth/devices"
        rows = primary.get(path).json()["data"]
        assert {row["device_id"] for row in rows} == {primary.data["device_id"], other["device_id"]}
        assert primary.delete(path + "/" + other["device_id"]).status_code == 200
        assert client.post("/api/v1/auth/refresh", json={
            "refresh_token": secondary["refresh_token"], "device": other
        }).status_code == 401
        assert primary.get("/api/v1/auth/me").status_code == 200
        assert next(r["status"] for r in primary.get(path).json()["data"]
                    if r["device_id"] == other["device_id"]) == "logged_out"
