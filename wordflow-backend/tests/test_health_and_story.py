import httpx
import json
from fastapi.testclient import TestClient
import pytest

from app.core.config import settings
from app.main import app
from tests.auth_helpers import register


def test_health_endpoint():
    with TestClient(app) as client:
        resp = client.get("/api/v1/health")
        assert resp.status_code == 200
        body = resp.json()
        assert body["code"] == 0
        assert body["data"]["db_ok"] is True


def test_optional_private_token_does_not_block_health(monkeypatch):
    monkeypatch.setattr(settings, "client_token", "local-test-token")
    with TestClient(app) as client:
        assert client.get("/api/v1/health").status_code == 200
        assert client.get("/api/v1/settings").status_code == 401
        valid = client.get("/api/v1/settings", headers={"X-Client-Token": "local-test-token"})
        assert valid.status_code == 200


def test_client_token_rejects_missing_and_wrong_and_accepts_the_right_one(monkeypatch):
    """The minimal regression pair: no token / wrong token -> 401, right token -> 200."""
    monkeypatch.setattr(settings, "client_token", "local-test-token")
    with TestClient(app) as client:
        assert client.get("/api/v1/health").status_code == 200, "health stays public"
        missing = client.get("/api/v1/settings")
        assert missing.status_code == 401
        assert missing.json()["code"] == 40101
        wrong = client.get("/api/v1/settings", headers={"X-Client-Token": "not-the-token"})
        assert wrong.status_code == 401
        assert wrong.json()["code"] == 40101
        right = client.get("/api/v1/settings", headers={"X-Client-Token": "local-test-token"})
        assert right.status_code == 200


def test_empty_client_token_is_reported_instead_of_silently_disabled():
    """An empty token short-circuits the check; the state must be visible, not implicit."""
    from app.main import client_token_state
    assert client_token_state("", required=False) == "disabled"
    assert client_token_state("   ", required=False) == "disabled"
    assert client_token_state("", required=True) == "required-missing"
    assert client_token_state(" real-token ", required=True) == "enforced"


def test_story_generation_and_fetch():
    with TestClient(app) as client:
        client = register(client)
        resp = client.post(
            "/api/v1/ai/stories",
            json={
                "target_words": ["resilient", "address", "feasible"],
                "exam_system": "KAOYAN_1",
                "cefr_level": "B2",
                "theme": "Academic Growth",
            },
        )
        assert resp.status_code == 200
        data = resp.json()["data"]
        story_id = data["story_id"]
        assert "content_en" in data
        assert len(data["sentences"]) >= 1
        assert len(data["quiz"]) >= 1

        get_resp = client.get(f"/api/v1/ai/stories/{story_id}")
        assert get_resp.status_code == 200
        assert get_resp.json()["data"]["story_id"] == story_id


def test_context_analyze():
    with TestClient(app) as client:
        client = register(client)
        resp = client.post(
            "/api/v1/ai/context",
            json={
                "context_text": "We must address the underlying causes of climate change.",
                "target_words": ["address"],
            },
        )
        assert resp.status_code == 200
        assert resp.json()["data"]["is_preview"] is True
        analyses = resp.json()["data"]["analyses"]
        assert len(analyses) == 1
        assert analyses[0]["word"] == "address"


@pytest.mark.parametrize(("path", "request_body", "response_body"), [
    ("/api/v1/ai/context", {"context_text": "She addressed the committee.", "target_words": ["address"]},
     {"analyses": [{"word": "address", "context_meaning_zh": "发表演说"}]}),
    ("/api/v1/ai/exam/explain", {"question_id": "preview-contract", "question_stem": "Which option fits?",
                               "options": ["A", "B"], "answer_status": "OFFICIAL_VERIFIED", "official_answer": "B"},
     {"correct_answer": "A", "passage_location": "Mocked provider"}),
])
def test_preview_cache_cannot_mask_configured_model(monkeypatch, path, request_body, response_body):
    calls = []

    async def fake_post(_client, url, **kwargs):
        calls.append(url)
        content = json.dumps({**response_body, "is_preview": True})
        return httpx.Response(200, request=httpx.Request("POST", url),
                              json={"choices": [{"message": {"content": content}}]})

    monkeypatch.setattr(httpx.AsyncClient, "post", fake_post)
    with TestClient(app) as client:
        client = register(client)
        preview = client.post(path, json=request_body)
        assert preview.status_code == 200
        assert preview.json()["data"]["is_preview"] is True
        assert not calls

        monkeypatch.setattr(settings, "llm_api_key", "test-only")
        monkeypatch.setattr(settings, "llm_base_url", "https://preview-contract.invalid/v1")
        configured = client.post(path, json=request_body)
        assert configured.status_code == 200
        assert configured.json()["data"]["is_preview"] is False
        if "official_answer" in request_body:
            assert configured.json()["data"]["correct_answer"] == request_body["official_answer"]
        assert client.post(path, json=request_body).json() == configured.json()
        assert len(calls) == 1


@pytest.mark.parametrize(
    ("upstream", "status", "code", "calls"),
    [("timeout", 504, 50201, 1), ("invalid_json", 502, 50203, 2), ("invalid_schema", 502, 50203, 1)],
)
def test_story_provider_failures_have_stable_error_codes(monkeypatch, upstream, status, code, calls):
    monkeypatch.setattr(settings, "llm_api_key", "test-key")
    monkeypatch.setattr(settings, "llm_base_url", "https://provider.invalid/v1")
    requests = []

    async def mock_post(_client, url, **kwargs):
        requests.append(kwargs["json"])
        request = httpx.Request("POST", url)
        if upstream == "timeout":
            raise httpx.ReadTimeout("internal timeout detail", request=request)
        raw = "not valid JSON" if upstream == "invalid_json" else '{"quiz": []}'
        return httpx.Response(
            200, request=request, json={"choices": [{"message": {"content": raw}}]}
        )

    monkeypatch.setattr(httpx.AsyncClient, "post", mock_post)
    with TestClient(app) as client:
        client = register(client)
        response = client.post("/api/v1/ai/stories", json={"target_words": ["address"], "theme": upstream})

    assert response.status_code == status
    assert response.json()["code"] == code
    assert response.json()["data"] is None
    assert len(requests) == calls
    assert "internal timeout detail" not in response.text
