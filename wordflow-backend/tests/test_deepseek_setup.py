import asyncio
import os

import httpx
import pytest

from app.core import deepseek_key
from app.core.config import Settings
from app.services.ai.provider import OpenAICompatibleProvider


@pytest.mark.skipif(os.name != "nt", reason="Windows only")
def test_protected_key_is_scoped_to_official_endpoint(monkeypatch, tmp_path):
    monkeypatch.setenv("LOCALAPPDATA", str(tmp_path))
    test_value = "sk-test-not-a-real-key"
    deepseek_key.save(test_value)
    assert test_value.encode() not in deepseek_key.keyfile().read_bytes()
    args = dict(_env_file=None, llm_provider="deepseek", llm_windows_key=True)
    config = Settings(llm_base_url="https://api.deepseek.com",**args)
    assert config.llm_api_key == test_value
    assert test_value not in repr(config)
    with pytest.raises(ValueError):
        Settings(llm_base_url="https://example.invalid",**args)
    deepseek_key.keyfile().write_bytes(b"bad")
    assert not deepseek_key.read()


def test_deepseek_uses_json_and_non_thinking(monkeypatch):
    async def post(client,url,**kwargs):
        assert url == "https://api.deepseek.com/chat/completions"
        data = kwargs["json"]
        assert data["model"] == "deepseek-flash"
        assert data["thinking"]["type"] == "disabled"
        assert data["response_format"]["type"] == "json_object"
        assert "JSON" in data["messages"][0]["content"]
        return httpx.Response(200, request=httpx.Request("POST",url),
                              json={"choices":[{"message":{"content":'{"ok":true}'}}]})
    monkeypatch.setattr(httpx.AsyncClient,"post",post)
    client = OpenAICompatibleProvider("https://api.deepseek.com","dummy","deepseek-flash")
    assert asyncio.run(client.generate_json("English teacher","look forward to")).data["ok"]
