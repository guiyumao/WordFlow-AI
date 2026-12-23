"""P11 daily study plan: settings, generation, adjustment and task completion."""
from __future__ import annotations

import copy
import re
from typing import Any

from sqlalchemy.orm import Session

from app.core.exceptions import AppBusinessError
from app.models.all_models import UserProfileModel, UserSettingsModel, UserWordProgressModel
from app.services.p11 import analysis, lexicon, rules, store

DEFAULT_MINUTES = 15
DEFAULT_NEW_CAP = 10
DEFAULT_REVIEW_CAP = 40


def _user_settings_defaults(db: Session, user_id: str) -> dict[str, Any]:
    row = db.get(UserSettingsModel, user_id)
    profile = db.get(UserProfileModel, user_id)
    raw = {
        "daily_study_minutes": row.daily_study_minutes if row else None,
        "daily_new_word_goal": row.daily_new_word_goal if row else None,
        "daily_review_goal": row.daily_review_goal if row else None,
        "target_exam": (profile.target_exam if profile and profile.target_exam else "CET4"),
    }
    budget = rules.default_budget(raw)
    if not row:
        budget["minutes"] = DEFAULT_MINUTES
        budget["new_cap"] = DEFAULT_NEW_CAP
        budget["review_cap"] = DEFAULT_REVIEW_CAP
    return budget


def default_prefs(db: Session, user_id: str) -> dict[str, Any]:
    return {
        "personalization_enabled": True,
        "rest_weekdays": [],
        "rest_dates": [],
        "budget": _user_settings_defaults(db, user_id),
        "excluded_words": {},
        "rules_version": rules.RULES_VERSION,
    }


def get_prefs(db: Session, user_id: str) -> dict[str, Any]:
    saved = store.get(db, user_id, store.KIND_SETTINGS, "prefs")
    prefs = default_prefs(db, user_id)
    if saved:
        for key in ("personalization_enabled", "rest_weekdays", "rest_dates", "excluded_words", "rules_version"):
            if key in saved:
                prefs[key] = saved[key]
        if isinstance(saved.get("budget"), dict):
            prefs["budget"] = {**prefs["budget"], **saved["budget"]}
    return prefs


def _validate_budget(patch: dict[str, Any]) -> dict[str, Any]:
    out: dict[str, Any] = {}
    if "minutes" in patch and patch["minutes"] is not None:
        minutes = int(patch["minutes"])
        if minutes < 5 or minutes > 180:
            raise AppBusinessError(42201, "每日时间预算需在 5–180 分钟之间。", 422)
        out["minutes"] = minutes
    for key, hi in (("new_cap", 100), ("review_cap", 300)):
        if key in patch and patch[key] is not None:
            value = int(patch[key])
            if value < 0 or value > hi:
                raise AppBusinessError(42202, f"{key} 需在 0–{hi} 之间。", 422)
            out[key] = value
    if "target_book" in patch and patch["target_book"] is not None:
        book = str(patch["target_book"]).strip().upper()
        if book not in lexicon.PACKS:
            raise AppBusinessError(42203, f"不支持的词书：{book}（可选 {', '.join(lexicon.PACKS)}）。", 422)
        out["target_book"] = book
        out["target_exam"] = book
    if "target_exam" in patch and patch["target_exam"] is not None and "target_book" not in out:
        exam = str(patch["target_exam"]).strip().upper()
        if exam not in lexicon.PACKS:
            raise AppBusinessError(42203, f"不支持的考试方向：{exam}。", 422)
        out["target_exam"] = exam
        out["target_book"] = exam
    return out


def get_settings_payload(db: Session, user_id: str) -> dict[str, Any]:
    prefs = get_prefs(db, user_id)
    return {
        "personalization_enabled": bool(prefs.get("personalization_enabled", True)),
        "budget": prefs["budget"],
        "rest_weekdays": sorted(int(x) for x in prefs.get("rest_weekdays") or []),
        "rest_dates": sorted(str(x) for x in prefs.get("rest_dates") or []),
        "rules_version": rules.RULES_VERSION,
        "lexicon_available": lexicon.available(),
        "defaults": default_prefs(db, user_id),
        "notes": "设置只影响 P11 计划与建议；关闭个性化不会影响已有练习与历史记录。",
    }


def update_settings(db: Session, user_id: str, patch: dict[str, Any]) -> dict[str, Any]:
    prefs = get_prefs(db, user_id)
    changed = False
    if "personalization_enabled" in patch and patch["personalization_enabled"] is not None:
        prefs["personalization_enabled"] = bool(patch["personalization_enabled"])
        changed = True
    if isinstance(patch.get("budget"), dict):
        prefs["budget"].update(_validate_budget(patch["budget"]))
        changed = True
    if "rest_weekdays" in patch and patch["rest_weekdays"] is not None:
        days = sorted({int(d) for d in patch["rest_weekdays"]})
        if any(d < 0 or d > 6 for d in days):
            raise AppBusinessError(42204, "休息日需为 0–6（周一=0）。", 422)
        prefs["rest_weekdays"] = days
        changed = True
    if "rest_dates" in patch and patch["rest_dates"] is not None:
        import re
        dates = sorted({str(d) for d in patch["rest_dates"]})
        if any(not re.fullmatch(r"\d{4}-\d{2}-\d{2}", d) for d in dates):
            raise AppBusinessError(42205, "休息日期格式需为 YYYY-MM-DD。", 422)
        prefs["rest_dates"] = dates
        changed = True
    if changed:
        prefs["rules_version"] = rules.RULES_VERSION
        store.put(db, user_id, store.KIND_SETTINGS, "prefs", prefs)
        db.commit()
    return get_settings_payload(db, user_id)


def _is_rest_day(prefs: dict[str, Any], plan_date: str) -> bool:
    return rules.weekday_of(plan_date) in [int(x) for x in prefs.get("rest_weekdays") or []] \
        or plan_date in set(prefs.get("rest_dates") or [])


def _due_items(db: Session, user_id: str, now_ms: int) -> list[dict[str, Any]]:
    rows = db.query(UserWordProgressModel).filter(UserWordProgressModel.user_id == user_id).all()
    day_ms = 86_400_000
    due: list[dict[str, Any]] = []
    for p in rows:
        due_at = int(p.due_at or 0)
        if due_at <= 0 or due_at > now_ms or int(p.reps or 0) <= 0:
            continue
        meaning = (lexicon.lookup(p.word_text) or {}).get("meaning", "")
        due.append({
            "word": p.word_text, "word_id": p.word_id, "pack_id": p.pack_id, "meaning": meaning,
            "due_at": due_at, "stability": float(p.stability or 0.0),
            "overdue_days": max(0, (now_ms - due_at) // day_ms),
            "lapses": int(p.lapses or 0), "reps": int(p.reps or 0),
        })
    return due


def _unfinished_items(db: Session, user_id: str, plan_date: str, tz: str) -> list[dict[str, Any]]:
    """Tasks left undone on the most recent earlier plan (within 7 days)."""
    plans = store.latest_map(db, user_id, store.KIND_PLAN)
    earlier = sorted((d for d in plans if d < plan_date), reverse=True)
    if not earlier:
        return []
    latest_date = earlier[0]
    try:
        from datetime import date
        gap = (date.fromisoformat(plan_date) - date.fromisoformat(latest_date)).days
    except ValueError:
        gap = 99
    if gap > 7:
        return []
    items: list[dict[str, Any]] = []
    for idx, task in enumerate(plans[latest_date].get("tasks") or []):
        if task.get("done"):
            continue
        items.append({
            "word": task.get("word", ""), "word_id": task.get("word_id"),
            "meaning": task.get("meaning", ""), "type": task.get("type"),
            "carried_from": latest_date, "est_sec": int(task.get("est_sec") or rules.ESTIMATES["unfinished"]),
            "priority_rank": idx,
        })
    return items


def _new_candidates(db: Session, user_id: str, budget: dict[str, Any], exclude: set[str],
                    limit: int) -> list[dict[str, Any]]:
    known = {rules.norm_word(p.word_text) for p in
             db.query(UserWordProgressModel).filter(UserWordProgressModel.user_id == user_id).all()}
    return lexicon.new_candidates(budget.get("target_book", "CET4"), known | exclude, limit=limit)


def build_candidates(db: Session, user_id: str, *, plan_date: str, prefs: dict[str, Any],
                     now_ms: int, tz: str, exclude_words: set[str] | None = None) -> dict[str, Any]:
    budget = prefs["budget"]
    exclude = {rules.norm_word(w) for w in (exclude_words or set())}
    excluded_today = prefs.get("excluded_words", {}).get(plan_date) or []
    exclude |= {rules.norm_word(w) for w in excluded_today}
    due = _due_items(db, user_id, now_ms)
    weak_doc = analysis.classify_weakness(db, user_id, now_ms=now_ms, tz=tz)
    weak = [{
        "word": i["word"], "word_id": i.get("word_id"), "meaning": i.get("meaning", ""),
        "primary_type": i["primary_type"], "weak_label": i["primary_label"],
        "evidence_count": i["evidence_count"], "window_days": analysis.WEAK_WINDOW_DAYS,
    } for i in weak_doc["items"]]
    unfinished = _unfinished_items(db, user_id, plan_date, tz)
    exclude_for_new = exclude | {rules.norm_word(i["word"]) for i in due + weak + unfinished}
    new_need = max(1, int(budget.get("new_cap") or 0)) + 5
    new = _new_candidates(db, user_id, budget, exclude_for_new, limit=new_need)
    return {"due": due, "weak": weak, "unfinished": unfinished, "new": new}


def generate_plan(db: Session, user_id: str, *, now_ms: int, tz: str,
                  budget_patch: dict[str, Any] | None = None,
                  exclude_words: set[str] | None = None,
                  adjustment: dict[str, Any] | None = None,
                  force_version: bool = False,
                  plan_date: str | None = None) -> dict[str, Any]:
    prefs = get_prefs(db, user_id)
    if budget_patch:
        prefs["budget"].update(_validate_budget(budget_patch))
        store.put(db, user_id, store.KIND_SETTINGS, "prefs", prefs)
    plan_date = plan_date or rules.local_date(now_ms, tz)
    if not re.fullmatch(r"\d{4}-\d{2}-\d{2}", plan_date):
        raise AppBusinessError(42233, "日期格式需为 YYYY-MM-DD。", 422)
    existing = store.get(db, user_id, store.KIND_PLAN, plan_date)
    rest_day = _is_rest_day(prefs, plan_date)

    done_old = [copy.deepcopy(t) for t in (existing or {}).get("tasks", []) if t.get("done")]
    done_words = {rules.norm_word(t.get("word", "")) for t in done_old}
    # The fingerprint is computed WITHOUT the done-word exclusion so that completing a
    # task and refreshing again returns the same plan version (done tasks are re-attached).
    candidates = build_candidates(db, user_id, plan_date=plan_date, prefs=prefs, now_ms=now_ms,
                                  tz=tz, exclude_words=set(exclude_words or set()))
    gen_key = rules.fingerprint({
        "rules_version": rules.RULES_VERSION, "date": plan_date, "tz": tz,
        "budget": prefs["budget"], "rest_day": rest_day,
        "excluded": sorted(prefs.get("excluded_words", {}).get(plan_date) or []),
        "due": [(i["word"], i["due_at"]) for i in candidates["due"]],
        "weak": [(i["word"], i["primary_type"], i["evidence_count"]) for i in candidates["weak"]],
        "unfinished": [(i["word"], i["carried_from"]) for i in candidates["unfinished"]],
        "new": [i["word"] for i in candidates["new"]],
    })
    if existing and not force_version and existing.get("generation_key") == gen_key:
        return serialize_plan(existing)
    fresh = {k: [i for i in v if rules.norm_word(i["word"]) not in done_words] for k, v in candidates.items()}
    built = rules.build_plan(
        plan_date=plan_date, budget=prefs["budget"], due_items=fresh["due"],
        weak_items=fresh["weak"], unfinished_items=fresh["unfinished"],
        new_candidates=fresh["new"], rest_day=rest_day,
        excluded_words={rules.norm_word(w) for w in (prefs.get("excluded_words", {}).get(plan_date) or [])},
    )
    new_tasks = [t for t in built["tasks"] if rules.norm_word(t.get("word", "")) not in done_words]
    tasks = done_old + new_tasks
    for idx, task in enumerate(tasks):
        task["priority"] = idx + 1
    summary = built["summary"]
    summary["done"] = len(done_old)
    summary["total"] = len(tasks)
    summary["new_candidates_available"] = len(candidates["new"])
    summary["candidate_counts"] = {k: len(v) for k, v in candidates.items()}
    summary["rest_day"] = rest_day
    payload = {
        "plan_id": f"plan-{plan_date}",
        "date": plan_date,
        "tz": tz,
        "version": int((existing or {}).get("version") or 0) + 1,
        "rules_version": rules.RULES_VERSION,
        "status": "rest" if rest_day else ("empty" if not tasks else "active"),
        "generated_at": int((existing or {}).get("generated_at") or 0) if not force_version else now_ms,
        "updated_at": now_ms,
        "generation_key": gen_key,
        "input_fingerprint": gen_key,
        "budget": dict(prefs["budget"]),
        "rest_day": rest_day,
        "tasks": tasks,
        "summary": summary,
        "postponed": list((existing or {}).get("postponed") or []),
        "adjustments": list((existing or {}).get("adjustments") or []) + ([adjustment] if adjustment else []),
        "reproducibility": {
            "rules_version": rules.RULES_VERSION,
            "rule": "优先级：到期复习 → 薄弱项 → 未完成任务 → 新词；同词去重；时间预算为上限，超时顺延",
            "candidate_sources": {
                "due": "user_word_progress（due_at≤now 且 reps>0）",
                "weak": "classify_weakness（review_log / mastery_evidence / scene_practice_events）",
                "unfinished": "上一份计划未完成任务（7 天内）",
                "new": "ECDICT 词表按词频排序",
            },
            "estimates": {"source": rules.ESTIMATE_SOURCE, "seconds": rules.ESTIMATES},
        },
    }
    if not payload["generated_at"]:
        payload["generated_at"] = now_ms
    if payload["status"] == "empty":
        payload["message"] = summary.get("empty_note") or "当前没有可安排的任务。"
    saved = store.put(db, user_id, store.KIND_PLAN, plan_date, payload)
    db.commit()
    return serialize_plan(saved)


def serialize_plan(plan: dict[str, Any]) -> dict[str, Any]:
    out = {k: v for k, v in plan.items() if not str(k).startswith("_")}
    tasks = out.get("tasks") or []
    out["progress"] = {"done": sum(1 for t in tasks if t.get("done")), "total": len(tasks)}
    out["version"] = int(out.get("version") or 1)
    out["rest_day"] = bool(out.get("rest_day"))
    return out


def today_plan(db: Session, user_id: str, *, now_ms: int, tz: str) -> dict[str, Any]:
    plan_date = rules.local_date(now_ms, tz)
    prefs = get_prefs(db, user_id)
    plan = store.get(db, user_id, store.KIND_PLAN, plan_date)
    return {
        "date": plan_date,
        "tz": tz,
        "weekday": rules.weekday_of(plan_date),
        "is_rest_day": _is_rest_day(prefs, plan_date),
        "settings": {
            "personalization_enabled": bool(prefs.get("personalization_enabled", True)),
            "budget": prefs["budget"],
            "rest_weekdays": prefs.get("rest_weekdays") or [],
            "rest_dates": prefs.get("rest_dates") or [],
        },
        "plan": serialize_plan(plan) if plan else None,
        "continue_last": {
            "note": "继续上次学习：沿用当前计划中第一个未完成任务",
            "next_task": next((dict(t) for t in (plan or {}).get("tasks", []) if not t.get("done")), None),
        } if plan else None,
    }


def _require_plan(db: Session, user_id: str, plan_date: str) -> dict[str, Any]:
    plan = store.get(db, user_id, store.KIND_PLAN, plan_date)
    if not plan:
        raise AppBusinessError(40441, "尚未生成该日学习计划，请先生成今日计划。", 404)
    return plan


def _bump(plan: dict[str, Any], action: str, detail: str, now_ms: int) -> dict[str, Any]:
    plan = {k: v for k, v in plan.items() if not str(k).startswith("_")}
    plan["version"] = int(plan.get("version") or 1) + 1
    plan["updated_at"] = now_ms
    plan.setdefault("adjustments", []).append({"at": now_ms, "action": action, "detail": detail, "version": plan["version"]})
    return plan


def _refresh_plan_meta(plan: dict[str, Any]) -> dict[str, Any]:
    tasks = plan.get("tasks") or []
    summary = plan.setdefault("summary", {})
    summary["total"] = len(tasks)
    summary["done"] = sum(1 for t in tasks if t.get("done"))
    summary["est_total_sec"] = sum(int(t.get("est_sec") or 0) for t in tasks)
    summary["used_sec"] = 0 if plan.get("rest_day") else summary["est_total_sec"]
    plan["status"] = "rest" if plan.get("rest_day") else ("empty" if not tasks else "active")
    return plan


def adjust_plan(db: Session, user_id: str, plan_date: str, action: str, params: dict[str, Any],
                *, now_ms: int, tz: str) -> dict[str, Any]:
    plan = _require_plan(db, user_id, plan_date)
    plan = {k: v for k, v in plan.items() if not str(k).startswith("_")}
    prefs = get_prefs(db, user_id)
    tasks: list[dict[str, Any]] = list(plan.get("tasks") or [])

    if action == "reduce":
        budget_sec = int((plan.get("budget") or {}).get("minutes") or 15) * 60
        done_sec = sum(int(t.get("est_sec") or 0) for t in tasks if t.get("done"))
        total = sum(int(t.get("est_sec") or 0) for t in tasks)
        # "减少任务": shrink today's estimated load to about 60% of the smaller of the
        # current plan total and the budget; finished tasks are never dropped.
        target = max(int(min(budget_sec, total) * 0.6), done_sec)
        dropped: list[dict[str, Any]] = []
        for kind in ("new", "unfinished", "weak", "review"):
            for task in list(reversed([t for t in tasks if t.get("type") == kind and not t.get("done")])):
                if total <= target:
                    break
                tasks.remove(task)
                total -= int(task.get("est_sec") or 0)
                dropped.append({"word": task.get("word"), "type": task.get("type"), "est_sec": task.get("est_sec"),
                                "reason": "用户选择减少今日任务"})
        plan["tasks"] = tasks
        plan["summary"] = {**plan.get("summary", {})}
        plan.setdefault("summary", {})["deferred"] = list(plan.get("summary", {}).get("deferred") or []) + dropped
        plan = _bump(plan, "reduce", f"减少今日任务：移除 {len(dropped)} 项，保留已完成 {sum(1 for t in tasks if t.get('done'))} 项", now_ms)
        plan = _refresh_plan_meta(plan)
        saved = store.put(db, user_id, store.KIND_PLAN, plan_date, plan)
        db.commit()
        return serialize_plan(saved)

    if action == "replace":
        word = rules.norm_word(params.get("word", ""))
        targets = [t for t in tasks if not t.get("done") and t.get("type") == "new" and (not word or rules.norm_word(t.get("word", "")) == word)]
        if not targets:
            raise AppBusinessError(40943, "当前没有可更换的新词任务。", 409)
        target_task = targets[-1]
        present = {rules.norm_word(t.get("word", "")) for t in tasks}
        excluded = set(present) | {rules.norm_word(w) for w in prefs.get("excluded_words", {}).get(plan_date) or []}
        budget = plan.get("budget") or prefs["budget"]
        replacement = _new_candidates(db, user_id, budget, excluded, limit=1)
        if not replacement:
            raise AppBusinessError(40944, "词书中没有其他可选新词。", 409)
        rep = replacement[0]
        new_task = {
            "task_id": rules.task_id_for(plan_date, rep["word"]), "word": rep["word"], "type": "new",
            "word_id": None, "pack_id": rep.get("pack_id", ""), "meaning": rep.get("meaning", ""),
            "rank": rep.get("rank"), "est_sec": int(target_task.get("est_sec") or rules.ESTIMATES["new"]),
            "done": False, "done_at": 0, "priority": target_task.get("priority"),
            "source_label": target_task.get("source_label", ""),
            "reason_code": "replaced_new_word",
            "reason_text": f"用户更换推荐内容（替代 {target_task.get('word')}）；新词（{rep.get('pack_id', '')} 词表按词频）",
        }
        idx = tasks.index(target_task)
        tasks[idx] = new_task
        plan["tasks"] = tasks
        plan = _bump(plan, "replace", f"更换推荐内容：{target_task.get('word')} → {rep['word']}", now_ms)
        plan = _refresh_plan_meta(plan)
        saved = store.put(db, user_id, store.KIND_PLAN, plan_date, plan)
        db.commit()
        return serialize_plan(saved)

    if action in ("exclude", "snooze"):
        word = rules.norm_word(params.get("word", ""))
        if not word:
            raise AppBusinessError(42206, "缺少单词。", 422)
        target = next((t for t in tasks if rules.norm_word(t.get("word", "")) == word and not t.get("done")), None)
        if target is None:
            raise AppBusinessError(40442, "任务不存在或已完成。", 404)
        tasks.remove(target)
        plan["tasks"] = tasks
        if action == "exclude":
            excluded = dict(prefs.get("excluded_words") or {})
            day_list = list(excluded.get(plan_date) or [])
            if word not in day_list:
                day_list.append(word)
            excluded[plan_date] = day_list
            prefs["excluded_words"] = excluded
            store.put(db, user_id, store.KIND_SETTINGS, "prefs", prefs)
            plan = _bump(plan, "exclude", f"暂不推荐：{target.get('word')}（今日不再推荐，次日恢复）", now_ms)
        else:
            plan.setdefault("postponed", []).append({
                "word": target.get("word"), "type": target.get("type"), "reason": "用户主动延期",
                "postponed_at": now_ms, "date": plan_date,
            })
            plan = _bump(plan, "snooze", f"延期：{target.get('word')} 顺延，原因：用户主动延期", now_ms)
        plan = _refresh_plan_meta(plan)
        saved = store.put(db, user_id, store.KIND_PLAN, plan_date, plan)
        db.commit()
        return serialize_plan(saved)

    if action == "rest_day":
        rest = bool(params.get("rest_day", True))
        rest_dates = set(prefs.get("rest_dates") or [])
        if rest:
            rest_dates.add(plan_date)
        else:
            rest_dates.discard(plan_date)
        prefs["rest_dates"] = sorted(rest_dates)
        store.put(db, user_id, store.KIND_SETTINGS, "prefs", prefs)
        plan["budget"] = dict(prefs["budget"])
        db.commit()
        return generate_plan(db, user_id, now_ms=now_ms, tz=tz, force_version=True, plan_date=plan_date,
                             adjustment={"at": now_ms, "action": "rest_day", "detail": "设为休息日" if rest else "取消休息日"})

    if action == "restore_defaults":
        prefs = default_prefs(db, user_id)
        store.put(db, user_id, store.KIND_SETTINGS, "prefs", prefs)
        db.commit()
        return generate_plan(db, user_id, now_ms=now_ms, tz=tz, force_version=True, plan_date=plan_date,
                             adjustment={"at": now_ms, "action": "restore_defaults", "detail": "恢复默认推荐设置"})

    if action == "adjust":
        patch = params.get("budget") or {}
        if not patch:
            raise AppBusinessError(42207, "缺少要调整的预算字段。", 422)
        return generate_plan(db, user_id, now_ms=now_ms, tz=tz, budget_patch=patch, force_version=True, plan_date=plan_date,
                             adjustment={"at": now_ms, "action": "adjust", "detail": f"调整预算：{rules.fingerprint(patch)[:8]}"})

    raise AppBusinessError(42208, f"不支持的计划操作：{action}", 422)


def complete_task(db: Session, user_id: str, plan_date: str, task_id: str, done: bool,
                  *, now_ms: int) -> dict[str, Any]:
    plan = _require_plan(db, user_id, plan_date)
    plan = {k: v for k, v in plan.items() if not str(k).startswith("_")}
    task = next((t for t in plan.get("tasks", []) if t.get("task_id") == task_id), None)
    if task is None:
        raise AppBusinessError(40442, "任务不存在。", 404)
    if bool(task.get("done")) == bool(done):
        return serialize_plan(plan)
    task["done"] = bool(done)
    task["done_at"] = now_ms if done else 0
    plan = _bump(plan, "complete" if done else "uncomplete",
                 f"{'完成' if done else '取消完成'}任务：{task.get('word')}", now_ms)
    plan = _refresh_plan_meta(plan)
    saved = store.put(db, user_id, store.KIND_PLAN, plan_date, plan)
    db.commit()
    return serialize_plan(saved)