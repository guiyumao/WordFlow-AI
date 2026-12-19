import json
from abc import ABC, abstractmethod
from typing import Any
import httpx

from app.core.config import settings
from app.core.exceptions import AppBusinessError


class LLMResponse:
    def __init__(self, data: dict[str, Any], prompt_tokens: int = 0, completion_tokens: int = 0, is_fallback: bool = False):
        self.data = data
        self.prompt_tokens = prompt_tokens
        self.completion_tokens = completion_tokens
        self.is_fallback = is_fallback


class BaseLLMProvider(ABC):
    @abstractmethod
    async def generate_json(self, system_prompt: str, user_prompt: str) -> LLMResponse:
        raise NotImplementedError


class OpenAICompatibleProvider(BaseLLMProvider):
    def __init__(self, base_url: str, api_key: str, model: str, timeout_sec: int = 60):
        self.base_url = base_url.rstrip("/")
        self.api_key = api_key
        self.model = model
        self.timeout_sec = timeout_sec

    async def generate_json(self, system_prompt: str, user_prompt: str) -> LLMResponse:
        url = f"{self.base_url}/chat/completions"
        headers = {
            "Authorization": f"Bearer {self.api_key}",
            "Content-Type": "application/json",
        }
        payload = {
            "model": self.model,
            "messages": [
                {"role": "system", "content": system_prompt},
                {"role": "user", "content": user_prompt},
            ],
            "response_format": {"type": "json_object"},
            "temperature": 0.4,
        }
        if self.base_url == "https://api.deepseek.com":
            payload["thinking"] = {"type": "disabled"}
            payload["messages"][0]["content"] += "\nReturn a valid JSON object only."
        async with httpx.AsyncClient(timeout=self.timeout_sec) as client:
            for attempt in range(2):
                try:
                    resp = await client.post(url, headers=headers, json=payload)
                    resp.raise_for_status()
                    body = resp.json()
                    content = body["choices"][0]["message"]["content"]
                    parsed = json.loads(content)
                    if not isinstance(parsed, dict):
                        raise ValueError("Expected a JSON object")
                    break
                except httpx.TimeoutException as exc:
                    raise AppBusinessError(50201, "AI 服务响应超时，请重试。", 504) from exc
                except httpx.HTTPStatusError as exc:
                    status = exc.response.status_code
                    reason = {401: "模型密钥无效，请在服务端重新配置。",
                              402: "模型账户余额不足，请检查服务端账户。",
                              429: "模型请求过于频繁，请稍后再试。",
                              400: "模型参数无效，请检查服务端模型名称和输出格式。"}.get(status)
                    raise AppBusinessError(50202, reason or "模型服务暂时不可用，请稍后重试。", 502) from exc
                except httpx.HTTPError as exc:
                    raise AppBusinessError(50202, "暂时无法访问 AI 服务，请重试。", 502) from exc
                except (ValueError, TypeError, KeyError, IndexError) as exc:
                    if attempt == 1:
                        raise AppBusinessError(50203, "AI 服务返回了无效数据，请重试。", 502) from exc
                    payload["messages"] = [
                        *payload["messages"],
                        {"role": "user", "content": "Return one valid JSON object without Markdown."},
                    ]

        usage = body.get("usage") or {}
        if not isinstance(usage, dict):
            usage = {}
        return LLMResponse(
            data=parsed,
            prompt_tokens=usage.get("prompt_tokens", 0),
            completion_tokens=usage.get("completion_tokens", 0),
            is_fallback=False,
        )


def get_llm_provider() -> BaseLLMProvider | None:
    if settings.llm_api_key and settings.llm_api_key.strip():
        return OpenAICompatibleProvider(
            base_url=settings.llm_base_url,
            api_key=settings.llm_api_key,
            model=settings.llm_model,
            timeout_sec=settings.llm_timeout_sec,
        )
    return None
