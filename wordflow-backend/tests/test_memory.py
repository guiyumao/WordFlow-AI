import json
from pathlib import Path

from fastapi.testclient import TestClient
import pytest

from app.main import app
from app.services.ai import memory
from app.services.ai.provider import LLMResponse
from tests.auth_helpers import register


def cards():
    path = Path(__file__).resolve().parents[2]/"app/src/main/res/raw/memory_lessons.json"
    return json.loads(path.read_text(encoding="utf-8"))


@pytest.mark.parametrize("card", cards(), ids=lambda c: c["target"])
def test_local_lessons(card):
    assert memory.validate(card, card["target"])["phrase"] == card["phrase"]


def test_memory_auth_source_cache_and_validation(monkeypatch):
    route = "/api/v1/ai/memory"
    request = dict(target="address", scene="社团活动")
    with TestClient(app) as client:
        a, b = register(client), register(client)
        assert client.post(route,json=request).status_code == 401
        monkeypatch.setattr(memory, "get_llm_provider", lambda: None)
        assert a.post(route,json=request).status_code == 503

        class Provider:
            calls = 0

            async def generate_json(self, system, user):
                self.calls += 1
                return LLMResponse(cards()[0])

        provider = Provider()
        monkeypatch.setattr(memory, "get_llm_provider", lambda: provider)
        for who in [a, a, b]:
            result = who.post(route,json=request)
            assert result.status_code == 200
            assert result.json()["data"]["phrase"] == "address the issue"
        assert provider.calls == 2
        assert a.post(route,json=dict(request,target="dress")).status_code == 502
        assert a.post(route,json=dict(request,target="put off")).status_code == 502
        assert a.post(route,json=dict(request,target="*")).status_code == 422

def test_synthetic_lesson_replay(monkeypatch):
    # Authored fixture, not a captured response from a live provider.
    path = Path(__file__).parent / "fixtures" / "memory-look-forward-to.json"
    fixture = json.loads(path.read_text(encoding="utf-8"))
    card = dict(fixture["model_output"], target=fixture["target"], scene=fixture["scene"], source="ai")

    class Replay:
        calls = 0

        async def generate_json(self, system, user):
            self.calls += 1
            return LLMResponse(fixture["model_output"])

    provider = Replay()
    monkeypatch.setattr(memory, "get_llm_provider", lambda: provider)
    with TestClient(app) as client:
        account = register(client)
        for _ in range(2):
            response = account.post("/api/v1/ai/memory", json={
                "target": fixture["target"], "scene": fixture["scene"]
            })
            assert response.status_code == 200
            assert response.json()["data"] == card
        assert provider.calls == 1
