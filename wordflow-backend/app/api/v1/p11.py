"""P11 HTTP API: learning profile, daily plan, weak-item drills, AI coach, stats."""
from __future__ import annotations

import re
from typing import Any

from fastapi import APIRouter, Depends, Query
from pydantic import BaseModel, ConfigDict, Field
from sqlalchemy.orm import Session

from app.api.deps import get_current_user
from app.core.config import settings
from app.core.exceptions import AppBusinessError
from app.database.session import get_db
from app.models.all_models import UserModel
from app.services.p11 import analysis, coach, drills, plan as plan_service, rules, store

router = APIRouter(prefix="/p11", tags=["P11 Personalized Learning"])

MAX_NOW_MS = 4_102_444_800_000  # 2100-01-01


def _tz(value: str | None) -> str:
    tz = (value or "Asia/Shanghai").strip() or "Asia/Shanghai"
    if len(tz) > 64 or not re.fullmatch(r"[A-Za-z0-9_+\-/]+", tz):
        raise AppBusinessError(42231, "无效的时区参数。", 422)
    return tz


def _now(value: int | None) -> int:
    if value is None or value == 0:
        return store.now_ms()
    if value < 1_000_000_000_000 or value > MAX_NOW_MS:
        raise AppBusinessError(42232, "无效的时间参数。", 422)
    return int(value)


class BudgetBody(BaseModel):
    model_config = ConfigDict(extra="forbid")
    minutes: int | None = Field(default=None)
    new_cap: int | None = None
    review_cap: int | None = None
    target_book: str | None = None
    target_exam: str | None = None


class SettingsBody(BaseModel):
    model_config = ConfigDict(extra="forbid")
    personalization_enabled: bool | None = None
    budget: BudgetBody | None = None
    rest_weekdays: list[int] | None = None
    rest_dates: list[str] | None = None


class GenerateBody(BaseModel):
    model_config = ConfigDict(extra="forbid")
    tz: str | None = None
    now_ms: int | None = None
    budget: BudgetBody | None = None


class AdjustBody(BaseModel):
    model_config = ConfigDict(extra="forbid")
    action: str
    word: str | None = None
    rest_day: bool | None = None
    budget: BudgetBody | None = None
    tz: str | None = None
    now_ms: int | None = None


class CompleteBody(BaseModel):
    model_config = ConfigDict(extra="forbid")
    done: bool = True
    now_ms: int | None = None


class DrillBody(BaseModel):
    model_config = ConfigDict(extra="forbid")
    word: str
    mode: str = "recall"
    sentence: str | None = None
    tz: str | None = None
    now_ms: int | None = None


class DrillSubmitBody(BaseModel):
    model_config = ConfigDict(extra="forbid")
    answer: Any = ""
    elapsed_ms: int = 0
    now_ms: int | None = None
    tz: str | None = None


class CoachBody(BaseModel):
    model_config = ConfigDict(extra="forbid")
    request_id: str
    kind: str
    word: str | None = None
    tz: str | None = None
    now_ms: int | None = None


def _ok(data: Any) -> dict[str, Any]:
    return {"code": 0, "message": "ok", "data": data}


@router.get("/meta")
def p11_meta():
    return _ok({
        "rules_version": rules.RULES_VERSION,
        "estimate_source": rules.ESTIMATE_SOURCE,
        "estimates_sec": rules.ESTIMATES,
        "task_types": rules.TYPE_LABELS,
        "weak_labels": rules.WEAK_LABELS,
        "weak_modes": rules.WEAK_MODES,
        "mode_labels": rules.MODE_LABELS,
        "coach_kinds": coach.KIND_LABELS,
        "coach_mode": settings.p11_ai_mode,
        "lexicon_available": plan_service.lexicon.available(),
        "priority_rule": "到期复习 → 薄弱项 → 未完成任务 → 新词；同词去重；时间预算为上限",
    })


@router.get("/profile")
def p11_profile(
    days: int = Query(30, ge=1, le=365),
    tz: str | None = Query(None),
    now_ms: int | None = Query(None),
    user: UserModel = Depends(get_current_user),
    db: Session = Depends(get_db),
):
    return _ok(analysis.build_profile(db, user.id, now_ms=_now(now_ms), tz=_tz(tz), days=days))


@router.get("/settings")
def p11_get_settings(user: UserModel = Depends(get_current_user), db: Session = Depends(get_db)):
    return _ok(plan_service.get_settings_payload(db, user.id))


@router.put("/settings")
def p11_put_settings(body: SettingsBody, user: UserModel = Depends(get_current_user), db: Session = Depends(get_db)):
    patch: dict[str, Any] = body.model_dump(exclude_none=True)
    if "budget" in patch and isinstance(patch["budget"], dict):
        patch["budget"] = {k: v for k, v in patch["budget"].items() if v is not None}
    return _ok(plan_service.update_settings(db, user.id, patch))


@router.post("/plans/generate")
def p11_generate_plan(body: GenerateBody | None = None, user: UserModel = Depends(get_current_user),
                      db: Session = Depends(get_db)):
    body = body or GenerateBody()
    patch = {k: v for k, v in body.budget.model_dump(exclude_none=True).items()} if body.budget else None
    data = plan_service.generate_plan(db, user.id, now_ms=_now(body.now_ms), tz=_tz(body.tz), budget_patch=patch)
    return _ok(data)


@router.get("/plans/today")
def p11_today(tz: str | None = Query(None), now_ms: int | None = Query(None),
              user: UserModel = Depends(get_current_user), db: Session = Depends(get_db)):
    return _ok(plan_service.today_plan(db, user.id, now_ms=_now(now_ms), tz=_tz(tz)))


@router.patch("/plans/{plan_date}")
def p11_adjust_plan(plan_date: str, body: AdjustBody, user: UserModel = Depends(get_current_user),
                    db: Session = Depends(get_db)):
    if not re.fullmatch(r"\d{4}-\d{2}-\d{2}", plan_date):
        raise AppBusinessError(42233, "日期格式需为 YYYY-MM-DD。", 422)
    params: dict[str, Any] = {}
    if body.word is not None:
        params["word"] = body.word
    if body.rest_day is not None:
        params["rest_day"] = body.rest_day
    if body.budget is not None:
        params["budget"] = body.budget.model_dump(exclude_none=True)
    data = plan_service.adjust_plan(db, user.id, plan_date, body.action.strip().lower(), params,
                                    now_ms=_now(body.now_ms), tz=_tz(body.tz))
    return _ok(data)


@router.post("/plans/{plan_date}/tasks/{task_id}/complete")
def p11_complete_task(plan_date: str, task_id: str, body: CompleteBody,
                      user: UserModel = Depends(get_current_user), db: Session = Depends(get_db)):
    data = plan_service.complete_task(db, user.id, plan_date, task_id, body.done, now_ms=_now(body.now_ms))
    return _ok(data)


@router.get("/weak-items")
def p11_weak_items(
    tz: str | None = Query(None),
    now_ms: int | None = Query(None),
    window_days: int = Query(analysis.WEAK_WINDOW_DAYS, ge=7, le=365),
    user: UserModel = Depends(get_current_user),
    db: Session = Depends(get_db),
):
    return _ok(analysis.classify_weakness(db, user.id, now_ms=_now(now_ms), tz=_tz(tz), window_days=window_days))


@router.post("/drills")
def p11_create_drill(body: DrillBody, user: UserModel = Depends(get_current_user), db: Session = Depends(get_db)):
    data = drills.create_drill(db, user.id, word=body.word, mode=body.mode, sentence=body.sentence,
                               now_ms=_now(body.now_ms), tz=_tz(body.tz))
    return _ok(data)


@router.post("/drills/{drill_id}/submit")
def p11_submit_drill(drill_id: str, body: DrillSubmitBody, user: UserModel = Depends(get_current_user),
                     db: Session = Depends(get_db)):
    data = drills.submit_drill(db, user.id, drill_id, answer=body.answer, elapsed_ms=body.elapsed_ms,
                               now_ms=_now(body.now_ms), tz=_tz(body.tz))
    return _ok(data)


@router.get("/drills/history")
def p11_drill_history(limit: int = Query(30, ge=1, le=100), user: UserModel = Depends(get_current_user),
                      db: Session = Depends(get_db)):
    return _ok({"items": drills.drill_history(db, user.id, limit=limit)})


@router.post("/coach/suggest")
def p11_coach_suggest(body: CoachBody, user: UserModel = Depends(get_current_user), db: Session = Depends(get_db)):
    data = coach.suggest(db, user.id, request_id=body.request_id, kind=body.kind, word=body.word,
                         now_ms=_now(body.now_ms), tz=_tz(body.tz))
    return _ok(data)


@router.post("/coach/requests/{request_id}/cancel")
def p11_coach_cancel(request_id: str, user: UserModel = Depends(get_current_user), db: Session = Depends(get_db)):
    return _ok(coach.cancel_request(db, user.id, request_id, now_ms=store.now_ms()))


@router.get("/coach/history")
def p11_coach_history(limit: int = Query(20, ge=1, le=50), user: UserModel = Depends(get_current_user),
                      db: Session = Depends(get_db)):
    return _ok({"items": coach.history(db, user.id, limit=limit)})


@router.delete("/coach/history")
def p11_coach_history_delete(user: UserModel = Depends(get_current_user), db: Session = Depends(get_db)):
    return _ok(coach.delete_history(db, user.id))


@router.get("/stats")
def p11_stats(days: int = Query(7), tz: str | None = Query(None), now_ms: int | None = Query(None),
              user: UserModel = Depends(get_current_user), db: Session = Depends(get_db)):
    if days not in (7, 30):
        raise AppBusinessError(42234, "统计范围仅支持 7 或 30 天。", 422)
    return _ok(analysis.build_stats(db, user.id, days=days, now_ms=_now(now_ms), tz=_tz(tz)))