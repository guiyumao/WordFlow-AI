from fastapi.testclient import TestClient
from app.main import app
from tests.auth_helpers import register


def test_sync_and_dashboard_stats():
    with TestClient(app) as client:
        client = register(client)
        sync_resp = client.post(
            "/api/v1/reviews/submit",
            json={
                "progress_items": [
                    {
                        "id": "prog-sync-1",
                        "word_id": 1,
                        "pack_id": "KAOYAN_1",
                        "is_in_wordbook": True,
                        "mastery_level": 4,
                        "fsrs_state": 2,
                        "difficulty": 4.8,
                        "stability": 12.5,
                        "reps": 3,
                        "lapses": 0,
                        "last_review_at": 1700000000000,
                        "due_at": 1701000000000,
                        "updated_at": 1700000000000,
                    }
                ],
                "review_logs": [
                    {
                        "id": "log-sync-1",
                        "progress_id": "prog-sync-1",
                        "rating": 3,
                        "state_before": 1,
                        "stability_before": 3.1,
                        "difficulty_before": 5.0,
                        "elapsed_days": 1.0,
                        "scheduled_days": 5.0,
                        "review_duration_ms": 2400,
                        "reviewed_at": 1700000000000,
                    }
                ],
            },
        )
        assert sync_resp.status_code == 200
        assert "prog-sync-1" in sync_resp.json()["data"]["synced_progress_ids"]
        assert "log-sync-1" in sync_resp.json()["data"]["synced_log_ids"]

        stats_resp = client.get("/api/v1/statistics/dashboard")
        assert stats_resp.status_code == 200
        data = stats_resp.json()["data"]
        assert data["vocab"]["tracked"] >= 1
        # 样本不足（只有 1 条评分、没有待巩固错题）时不返回任何填充文案。
        assert data["weak_points"] == []

        # 评分样本达到 5 条且正确率低于 75% 时才给出薄弱项提示。
        low_ratings = [
            {
                "id": f"log-low-{i}",
                "progress_id": "prog-sync-1",
                "rating": 1,
                "state_before": 2,
                "stability_before": 1.2,
                "difficulty_before": 6.0,
                "elapsed_days": 1.0,
                "scheduled_days": 1.0,
                "review_duration_ms": 2600,
                "reviewed_at": 1700000000000 + i * 60000,
            }
            for i in range(5)
        ]
        assert client.post("/api/v1/reviews/submit", json={"review_logs": low_ratings}).status_code == 200
        data = client.get("/api/v1/statistics/dashboard").json()["data"]
        assert data["vocab"]["total_reviews"] >= 6
        assert data["vocab"]["retention_rate"] < 75.0
        assert any("正确率低于 75%" in p for p in data["weak_points"])


def test_replayed_rating_cannot_reactivate_undone_log():
    rating = {
        "id": "undo-rating", "progress_id": "undo-progress", "rating": 3, "state_before": 0,
        "stability_before": 0, "difficulty_before": 5, "elapsed_days": 0, "scheduled_days": 3,
        "review_duration_ms": 2000, "reviewed_at": 1796640000000
    }
    with TestClient(app) as client:
        client = register(client)
        url = "/api/v1/reviews/submit"
        def review_count():
            return client.get("/api/v1/statistics/dashboard").json()["data"]["vocab"]["total_reviews"]

        before = review_count()
        assert client.post(url, json={"review_logs": [rating, rating]}).status_code == 200
        assert review_count() == before + 1
        voided = {**rating, "voided_at": 1796640003000}
        assert client.post(url, json={"review_logs": [voided]}).status_code == 200
        assert client.post(url, json={"review_logs": [rating]}).status_code == 200
        assert review_count() == before


def test_submitted_attempt_and_wrong_question_sync_are_idempotent():
    attempt = {"id": "sync-exam", "mode": "FULL_EXAM", "paper_id": "local-cet4", "objective_score": 6.5,
               "elapsed_sec": 45, "answers_json": '{"q1":"A"}', "submitted_at": 1796640000000}
    wrong = {"question_id": "sync-wrong", "system_id": "CET4", "paper_year": 2025,
             "question_type": "SINGLE_CHOICE", "wrong_count": 1, "last_user_answer": "A",
             "ai_diagnosis": "", "is_resolved": False, "updated_at": 1796640000000}
    with TestClient(app) as client:
        client = register(client)
        url = "/api/v1/reviews/submit"
        before = client.get("/api/v1/statistics/dashboard").json()["data"]["exam"]
        payload = {"exam_attempts": [attempt], "wrong_questions": [wrong]}
        for _ in range(2):
            received = client.post(url, json=payload).json()["data"]
            assert received["synced_attempt_ids"] == ["sync-exam"]
            assert received["synced_wrong_ids"] == ["sync-wrong"]
        after = client.get("/api/v1/statistics/dashboard").json()["data"]["exam"]
        assert after["attempts"] == before["attempts"] + 1
        assert after["unresolved_wrong"] == before["unresolved_wrong"] + 1
        resolved = {**wrong, "is_resolved": True, "updated_at": wrong["updated_at"] + 1000}
        client.post(url, json={"wrong_questions": [resolved]})
        client.post(url, json=payload)
        assert client.get("/api/v1/statistics/dashboard").json()["data"]["exam"]["unresolved_wrong"] == before["unresolved_wrong"]
