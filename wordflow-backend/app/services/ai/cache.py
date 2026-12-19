import hashlib
import json
from typing import Any
from sqlalchemy.orm import Session

from app.models.all_models import AIResponseCacheModel, TokenUsageLogModel
from app.core.config import settings


def make_cache_key(task_type: str, payload: dict[str, Any]) -> str:
    raw = json.dumps({"task": task_type, "payload": payload}, sort_keys=True, ensure_ascii=False)
    return hashlib.sha256(raw.encode("utf-8")).hexdigest()


def get_cached_response(db: Session, cache_key: str) -> dict[str, Any] | None:
    row = db.get(AIResponseCacheModel, cache_key)
    if row is None:
        return None
    return json.loads(row.response_json)


def save_cached_response(db: Session, cache_key: str, task_type: str, data: dict[str, Any]) -> None:
    existing = db.get(AIResponseCacheModel, cache_key)
    serialized = json.dumps(data, ensure_ascii=False)
    if existing:
        existing.response_json = serialized
    else:
        db.add(AIResponseCacheModel(cache_key=cache_key, task_type=task_type, response_json=serialized))
    db.commit()


def record_token_usage(db: Session, task_type: str, prompt_tokens: int, completion_tokens: int, is_fallback: bool) -> None:
    db.add(TokenUsageLogModel(
        task_type=task_type,
        model_name=settings.llm_model if not is_fallback else "local_fallback",
        prompt_tokens=prompt_tokens,
        completion_tokens=completion_tokens,
        is_fallback=is_fallback,
    ))
    db.commit()
