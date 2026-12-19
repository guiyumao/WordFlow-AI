import json
import uuid
from typing import Any
from pydantic import ValidationError
from sqlalchemy.orm import Session

from app.core.config import settings
from app.core.exceptions import AppBusinessError
from app.models.all_models import AIStoryModel
from app.schemas.ai_schemas import ContextAnalyzeRequest, StoryContent, StoryGenerateRequest
from app.services.ai.cache import (
    get_cached_response,
    make_cache_key,
    record_token_usage,
    save_cached_response,
)
from app.services.ai.prompt_manager import PromptManager
from app.services.ai.provider import get_llm_provider


async def generate_story(db: Session, req: StoryGenerateRequest, user_id: str) -> dict[str, Any]:
    provider = get_llm_provider()
    source = {"url": settings.llm_base_url, "model": settings.llm_model} if provider else "preview"
    cache_key = make_cache_key("story", {"user": user_id, "request": req.model_dump(), "source": source})
    cached = get_cached_response(db, cache_key)
    if cached:
        return cached

    if provider is not None:
        sys_p, usr_p = PromptManager.render(
            "story",
            exam_system=req.exam_system,
            cefr_level=req.cefr_level,
            theme=req.theme,
            target_words=", ".join(req.target_words),
        )
        llm_res = await provider.generate_json(sys_p, usr_p)
        try:
            data = StoryContent.model_validate(llm_res.data).model_dump()
        except ValidationError as exc:
            raise AppBusinessError(50203, "AI 故事缺少有效的正文、翻译或测验，请重试。", 502) from exc
        record_token_usage(db, "story", llm_res.prompt_tokens, llm_res.completion_tokens, False)
    else:
        data = _fallback_story(req)
        record_token_usage(db, "story", 0, 0, True)

    story_id = str(uuid.uuid4())
    data["story_id"] = story_id
    data["target_words"] = req.target_words
    data["exam_system"] = req.exam_system
    data["cefr_level"] = req.cefr_level
    data["is_preview"] = provider is None

    db.add(AIStoryModel(
        id=story_id,
        user_id=user_id,
        pack_id=req.exam_system,
        theme=req.theme,
        cefr_level=req.cefr_level,
        target_words_json=json.dumps(req.target_words, ensure_ascii=False),
        content_en=data.get("content_en", ""),
        sentences_json=json.dumps(data.get("sentences", []), ensure_ascii=False),
        quiz_json=json.dumps(data.get("quiz", []), ensure_ascii=False),
    ))
    db.commit()
    save_cached_response(db, cache_key, "story", data)
    return data


async def analyze_context(db: Session, req: ContextAnalyzeRequest, user_id: str) -> dict[str, Any]:
    provider = get_llm_provider()
    source = {"url": settings.llm_base_url, "model": settings.llm_model} if provider else "preview"
    cache_key = make_cache_key("context_analyze", {"user": user_id, "request": req.model_dump(),
                                                   "source": source})
    cached = get_cached_response(db, cache_key)
    if cached:
        return cached

    if provider is not None:
        sys_p, usr_p = PromptManager.render(
            "context_analyze",
            context_text=req.context_text,
            target_words=", ".join(req.target_words),
        )
        llm_res = await provider.generate_json(sys_p, usr_p)
        data = llm_res.data
        record_token_usage(db, "context_analyze", llm_res.prompt_tokens, llm_res.completion_tokens, False)
    else:
        data = {
            "analyses": [
                {
                    "word": w,
                    "pos": "context",
                    "context_meaning_zh": f"在当前语境中表示“{w}”的特定用法（当前为离线/未配置 LLM Key 预览模式，请在 .env 配置 LLM_API_KEY 获取深度语境解析）",
                    "grammar_role": "核心实词",
                    "common_mistake_zh": "注意区分该词在真题语境中的引申义与基础词义。",
                }
                for w in req.target_words
            ]
        }
        record_token_usage(db, "context_analyze", 0, 0, True)

    data["is_preview"] = provider is None
    save_cached_response(db, cache_key, "context_analyze", data)
    return data


def _fallback_story(req: StoryGenerateRequest) -> dict[str, Any]:
    words = req.target_words
    w0 = words[0] if len(words) > 0 else "resilient"
    w1 = words[1] if len(words) > 1 else "address"
    w2 = words[2] if len(words) > 2 else "feasible"
    joined = ", ".join(words)
    sentences = [
        {
            "en": f"When facing complex challenges in {req.theme}, a {w0} learner refuses to give up easily.",
            "zh": f"当面对{req.theme}中的复杂挑战时，有韧性的学习者不会轻易放弃。",
            "grammar_note": "When facing... 为时间状语从句的省略结构。",
        },
        {
            "en": f"Instead of ignoring difficulties, they {w1} each obstacle with a {w2} plan.",
            "zh": "他们不会忽视困难，而是用可行的计划去解决每一个障碍。",
            "grammar_note": "Instead of + doing 构成方式状语。",
        },
        {
            "en": f"Key focus words practiced here include: {joined}.",
            "zh": f"本段重点练习的目标词汇包括：{joined}。（提示：在后端 .env 配置 LLM_API_KEY 后将由大模型实时创作完整定制短文）",
            "grammar_note": "include 后接并列名词短语。",
        },
    ]
    return {
        "title": f"Navigating {req.theme}",
        "content_en": " ".join(s["en"] for s in sentences),
        "sentences": sentences,
        "key_expressions": [
            {"phrase": "refuse to give up", "meaning_zh": "拒绝放弃"},
            {"phrase": "instead of", "meaning_zh": "而不是"},
        ],
        "quiz": [
            {
                "question": f"In this passage, what does '{w1}' most likely mean?",
                "options": ["A. Deal with or handle", "B. Forget completely", "C. Write an email", "D. Postpone"],
                "answer_index": 0,
                "explanation_zh": f"结合上下文，{w1} each obstacle 表示“处理/解决障碍”。",
            }
        ],
    }
