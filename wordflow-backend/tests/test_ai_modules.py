from fastapi.testclient import TestClient
from app.main import app
from tests.auth_helpers import register


def test_dialogue_speaking_writing_reading_ocr():
    with TestClient(app) as client:
        client = register(client)
        # 1. Dialogue
        d_start = client.post(
            "/api/v1/ai/conversations",
            json={"scenario": "Job Interview", "role_name": "HR Manager", "cefr_level": "B2", "target_words": ["resilient"]},
        )
        assert d_start.status_code == 200
        conv_id = d_start.json()["data"]["conversation_id"]

        d_msg = client.post(
            f"/api/v1/ai/conversations/{conv_id}/messages",
            json={"content": "I am a resilient engineer.", "is_voice": False},
        )
        assert d_msg.status_code == 200
        assert "resilient" in d_msg.json()["data"]["used_target_words"]

        # 2. Speaking
        sp = client.post(
            "/api/v1/ai/speaking/analyze",
            json={"mode": "FREE_SPEAKING", "reference_text": "", "transcript": "I want to improve my English."},
        )
        assert sp.status_code == 200
        assert "pronunciation_note" in sp.json()["data"]

        # 3. Writing
        wr = client.post(
            "/api/v1/ai/writing/correct",
            json={"prompt_title": "AI in Education", "text": "AI helps students learn efficiently.", "exam_type": "KAOYAN_1"},
        )
        assert wr.status_code == 200
        assert "style_suggestions" in wr.json()["data"]

        # 4. Reading
        rd = client.post(
            "/api/v1/ai/reading/generate",
            json={"cefr_level": "B2", "exam_type": "KAOYAN_1", "include_words": ["resilient"]},
        )
        assert rd.status_code == 200
        assert len(rd.json()["data"]["quiz"]) >= 1

        # 5. OCR
        ocr = client.post(
            "/api/v1/ai/ocr/analyze",
            json={"context_text": "We must mitigate risks.", "unknown_words": ["mitigate"]},
        )
        assert ocr.status_code == 200
        assert ocr.json()["data"]["analyses"][0]["word"] == "mitigate"
