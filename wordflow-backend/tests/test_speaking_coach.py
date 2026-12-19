from unittest.mock import AsyncMock

from fastapi.testclient import TestClient

from app.main import app
from app.services.ai.provider import LLMResponse
from tests.auth_helpers import register


class FakeSpeakingProvider:
    def __init__(self, responses):
        self.responses = list(responses)
        self.calls = 0

    async def generate_json(self, system_prompt: str, user_prompt: str) -> LLMResponse:
        idx = min(self.calls, len(self.responses) - 1)
        self.calls += 1
        item = self.responses[idx]
        if isinstance(item, Exception):
            raise item
        return LLMResponse(data=item, prompt_tokens=120, completion_tokens=80, is_fallback=False)


def _turn_payload(**overrides):
    base = {
        "relevance": 30,
        "grammar": 21,
        "vocabulary": 20,
        "clarity": 13,
        "highlighted_fragment": "I want one coffee big",
        "issues_zh": [
            "形容词位置不自然，英语里通常把大小放在名词前：a large coffee。",
            "点餐时用 I'd like 会比 I want 更礼貌自然。",
        ],
        "natural_rewrite": "I'd like a large coffee, please.",
        "summary_zh": "点单意图很清楚，调整语序和礼貌表达会更地道。",
        "reply": "Sure thing! Would you like that hot or iced?",
        "reply_zh": "好的！您要热的还是冰的？",
        "used_target_words": ["coffee"],
    }
    base.update(overrides)
    return base


def test_speaking_turn_unconfigured_provider_fails_honestly(monkeypatch):
    monkeypatch.setattr("app.api.v1.ai_extended.get_llm_provider", lambda: None)
    with TestClient(app) as client:
        client = register(client)
        start = client.post(
            "/api/v1/ai/conversations",
            json={"scenario": "点咖啡", "role_name": "Barista", "cefr_level": "A2"},
        )
        assert start.status_code == 200
        start_data = start.json()["data"]
        assert start_data["opening_zh"]
        assert start_data["is_preview"] is True
        conv_id = start_data["conversation_id"]

        res = client.post(
            f"/api/v1/ai/conversations/{conv_id}/speaking-turn",
            json={"request_id": "turn-unconf-1", "content": "I want one coffee big.", "is_voice": True},
        )
        assert res.status_code == 503
        assert res.json()["code"] == 50301

        hist = client.get(f"/api/v1/ai/conversations/{conv_id}")
        assert hist.status_code == 200
        # Only the opening message should exist; no fake score or reply persisted.
        assert len(hist.json()["data"]["messages"]) == 1


def test_speaking_turn_three_turns_idempotency_and_restore(monkeypatch):
    fake = FakeSpeakingProvider([
        _turn_payload(reply="Sure thing! Would you like that hot or iced?", reply_zh="好的！要热的还是冰的？"),
        _turn_payload(
            relevance=34, grammar=24, vocabulary=23, clarity=15,
            highlighted_fragment="", issues_zh=[],
            natural_rewrite="Iced, please, with oat milk.",
            summary_zh="表达简洁自然，没有明显问题。",
            reply="Got it, an iced oat milk latte. Anything to eat with that?",
            reply_zh="好的，一杯冰燕麦拿铁。需要配点吃的吗？",
        ),
        _turn_payload(
            relevance=32, grammar=22, vocabulary=22, clarity=14,
            highlighted_fragment="Just a muffin for eat",
            issues_zh=["这里不需要加 for eat，直接说 Just a muffin, please 就很自然。"],
            natural_rewrite="Just a muffin, please.",
            summary_zh="回答切题，去掉多余动词更地道。",
            reply="One blueberry muffin coming right up. That'll be $8.50.",
            reply_zh="好的，一个蓝莓马芬马上好，一共 8.50 美元。",
        ),
    ])
    monkeypatch.setattr("app.api.v1.ai_extended.get_llm_provider", lambda: fake)

    with TestClient(app) as client:
        client = register(client)
        start = client.post(
            "/api/v1/ai/conversations",
            json={"scenario": "点咖啡", "role_name": "Barista", "cefr_level": "B1", "target_words": ["coffee"]},
        )
        conv_id = start.json()["data"]["conversation_id"]

        # Turn 1
        t1 = client.post(
            f"/api/v1/ai/conversations/{conv_id}/speaking-turn",
            json={"request_id": "turn-req-001", "content": "I want one coffee big.", "is_voice": True},
        )
        assert t1.status_code == 200
        d1 = t1.json()["data"]
        assert d1["score"] == {"total": 84, "relevance": 30, "grammar": 21, "vocabulary": 20, "clarity": 13}
        assert d1["deduplicated"] is False
        assert "不包含发音" in d1["pronunciation_note"]
        assert d1["reply_zh"] == "好的！要热的还是冰的？"
        assert d1["used_target_words"] == ["coffee"]

        # Duplicate retry with the same request_id must NOT call LLM again or duplicate rows.
        t1_dup = client.post(
            f"/api/v1/ai/conversations/{conv_id}/speaking-turn",
            json={"request_id": "turn-req-001", "content": "I want one coffee big.", "is_voice": True},
        )
        assert t1_dup.status_code == 200
        assert t1_dup.json()["data"]["deduplicated"] is True
        assert t1_dup.json()["data"]["score"]["total"] == 84
        assert fake.calls == 1

        # Turn 2 & Turn 3
        t2 = client.post(
            f"/api/v1/ai/conversations/{conv_id}/speaking-turn",
            json={"request_id": "turn-req-002", "content": "Iced with oat milk, please.", "is_voice": True},
        )
        assert t2.status_code == 200
        assert t2.json()["data"]["score"]["total"] == 96
        assert t2.json()["data"]["issues_zh"] == []

        t3 = client.post(
            f"/api/v1/ai/conversations/{conv_id}/speaking-turn",
            json={"request_id": "turn-req-003", "content": "Just a muffin for eat.", "is_voice": False},
        )
        assert t3.status_code == 200
        assert t3.json()["data"]["score"]["total"] == 90

        # Restore history: 1 opening + 3 user + 3 AI = 7 messages in exact order.
        hist = client.get(f"/api/v1/ai/conversations/{conv_id}")
        assert hist.status_code == 200
        msgs = hist.json()["data"]["messages"]
        assert len(msgs) == 7
        assert [m["sender"] for m in msgs] == ["AI", "USER", "AI", "USER", "AI", "USER", "AI"]
        assert msgs[2]["score"]["total"] == 84
        assert msgs[4]["score"]["total"] == 96
        assert msgs[6]["score"]["total"] == 90

        # Conversation list shows 3 user turns.
        listed = client.get("/api/v1/ai/conversations")
        assert listed.status_code == 200
        items = listed.json()["data"]["items"]
        assert len(items) == 1
        assert items[0]["conversation_id"] == conv_id
        assert items[0]["turn_count"] == 3


def test_speaking_turn_rejects_invalid_scores_and_allows_explicit_skip(monkeypatch):
    bad_provider = FakeSpeakingProvider([
        _turn_payload(relevance=99),  # exceeds 35
        _turn_payload(grammar=-1),    # below 0
        _turn_payload(reply="   "),   # missing reply
        {"reply": "No worries! What kind of milk do you prefer?", "reply_zh": "没关系！您想要哪种奶？"},
    ])
    monkeypatch.setattr("app.api.v1.ai_extended.get_llm_provider", lambda: bad_provider)

    with TestClient(app) as client:
        client = register(client)
        conv_id = client.post(
            "/api/v1/ai/conversations",
            json={"scenario": "点咖啡", "role_name": "Barista", "cefr_level": "B1"},
        ).json()["data"]["conversation_id"]

        for req_id in ("bad-turn-1", "bad-turn-2", "bad-turn-3"):
            resp = client.post(
                f"/api/v1/ai/conversations/{conv_id}/speaking-turn",
                json={"request_id": req_id, "content": "A latte please.", "is_voice": True},
            )
            assert resp.status_code == 502
            assert resp.json()["code"] == 50203

        # Nothing invalid saved.
        assert len(client.get(f"/api/v1/ai/conversations/{conv_id}").json()["data"]["messages"]) == 1

        # Explicit skip_feedback succeeds without inventing a fake score.
        skipped = client.post(
            f"/api/v1/ai/conversations/{conv_id}/speaking-turn",
            json={
                "request_id": "skip-turn-4",
                "content": "A latte please.",
                "is_voice": True,
                "skip_feedback": True,
            },
        )
        assert skipped.status_code == 200
        sd = skipped.json()["data"]
        assert sd["feedback_skipped"] is True
        assert sd["score"] is None
        assert sd["reply"] == "No worries! What kind of milk do you prefer?"


def test_speaking_turn_account_isolation(monkeypatch):
    fake = FakeSpeakingProvider([_turn_payload()])
    monkeypatch.setattr("app.api.v1.ai_extended.get_llm_provider", lambda: fake)

    with TestClient(app) as client_a, TestClient(app) as client_b:
        client_a = register(client_a)
        client_b = register(client_b)

        conv_id = client_a.post(
            "/api/v1/ai/conversations",
            json={"scenario": "问路", "role_name": "Local Resident", "cefr_level": "A2"},
        ).json()["data"]["conversation_id"]

        # Account B cannot read, list, or post to Account A's conversation.
        assert client_b.get(f"/api/v1/ai/conversations/{conv_id}").status_code == 404
        assert client_b.post(
            f"/api/v1/ai/conversations/{conv_id}/speaking-turn",
            json={"request_id": "cross-acc-1", "content": "Where is the station?", "is_voice": False},
        ).status_code == 404
        assert client_b.get("/api/v1/ai/conversations").json()["data"]["items"] == []
        assert fake.calls == 0


def test_overlapping_requests_do_not_charge_twice_in_one_worker(monkeypatch):
    import asyncio
    import threading
    from concurrent.futures import ThreadPoolExecutor

    started = threading.Event()
    release = threading.Event()

    class SlowProvider(FakeSpeakingProvider):
        async def generate_json(self, *args):
            started.set()
            try:
                assert await asyncio.to_thread(release.wait, 5), "test did not release provider"
                return await super().generate_json(*args)
            finally:
                release.set()

    fake = SlowProvider([_turn_payload()])
    monkeypatch.setattr("app.api.v1.ai_extended.get_llm_provider", lambda: fake)
    with TestClient(app) as client:
        client = register(client)
        conv = client.post("/api/v1/ai/conversations", json={
            "scenario":"点咖啡", "role_name":"Barista", "cefr_level":"B1",
        }).json()["data"]["conversation_id"]
        path = f"/api/v1/ai/conversations/{conv}/speaking-turn"
        body = {"request_id":"parallel-one", "content":"A coffee, please.", "is_voice":True}
        with ThreadPoolExecutor(max_workers=2) as pool:
            first = pool.submit(client.post, path, json=body)
            try:
                assert started.wait(5)
                duplicate = pool.submit(client.post, path, json=body).result(timeout=4)
                assert duplicate.status_code == 409
                assert duplicate.json()["code"] == 40935
            finally:
                release.set()
            assert first.result(timeout=5).status_code == 200
        assert client.post(path,json=body).json()["data"]["deduplicated"] is True
        assert client.post(path,json={**body,"content":"Another sentence."}).status_code == 409
        assert len(client.get(f"/api/v1/ai/conversations/{conv}").json()["data"]["messages"]) == 3
        assert fake.calls == 1


def test_provider_whitespace_finish_stop_is_retryable_not_a_score(monkeypatch):
    import asyncio
    import httpx
    from app.core.exceptions import AppBusinessError
    from app.services.ai.provider import OpenAICompatibleProvider

    requests_seen = []

    def respond(request):
        requests_seen.append(request)
        return httpx.Response(200, json={"choices":[{"finish_reason":"stop","message":{"content":"   "}}]})

    client_class = httpx.AsyncClient
    monkeypatch.setattr(httpx, "AsyncClient", lambda **kw: client_class(transport=httpx.MockTransport(respond), **kw))
    provider = OpenAICompatibleProvider("https://api.deepseek.com", "test-placeholder-only", "deepseek-flash")
    try:
        asyncio.run(provider.generate_json("Return a JSON object.", "Test utterance only."))
    except AppBusinessError as e:
        assert e.code == 50203
    else:
        raise AssertionError("Whitespace-only model response was accepted.")
    assert len(requests_seen) == 2


def test_interrupted_turn_recovery_reuses_id_without_duplicate_history(monkeypatch):
    # HTTP simulation of a client losing a response and reopening the app.
    with TestClient(app) as client:
        a, b = register(client), register(client)
        start = a.post("/api/v1/ai/conversations", json={
            "scenario": "点咖啡", "role_name": "Barista", "cefr_level": "A2"
        })
        assert start.status_code == 200
        path = "/api/v1/ai/conversations/" + start.json()["data"]["conversation_id"]
        request = {"request_id": "resume-qa-001", "content": "I want one coffee big.", "is_voice": False}
        monkeypatch.setattr("app.api.v1.ai_extended.get_llm_provider", lambda: None)
        assert a.post(path + "/speaking-turn", json=request).status_code == 503
        assert len(a.get(path).json()["data"]["messages"]) == 1
        assert b.get(path).status_code == 404

        fake = FakeSpeakingProvider([_turn_payload()])
        monkeypatch.setattr("app.api.v1.ai_extended.get_llm_provider", lambda: fake)
        success = a.post(path + "/speaking-turn", json=request)
        assert success.status_code == 200
        history = a.get(path).json()["data"]["messages"]
        assert len(history) == 3
        assert history[-1]["request_id"] == request["request_id"]
        assert history[-1]["score"] == success.json()["data"]["score"]
        again = a.post(path + "/speaking-turn", json=request)
        assert again.status_code == 200 and again.json()["data"]["deduplicated"]
        assert fake.calls == 1
        assert a.get(path).json()["data"]["messages"] == history
