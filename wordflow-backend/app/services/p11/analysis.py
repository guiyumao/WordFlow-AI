"""P11 learning profile, weak-item classification and 7/30-day statistics.

Every number is computed from existing verified tables; nothing is invented and
an empty source is reported as ``sufficient: false`` ("数据不足") instead of 0
being read as "cannot do it". Practice accuracy is never labelled as memory
probability.
"""
from __future__ import annotations

from datetime import date, datetime, timedelta
from typing import Any

from sqlalchemy.orm import Session

from app.models.all_models import (
    CheckinRecordModel,
    ExamAttemptModel,
    MasteryEvidenceModel,
    ReviewLogModel,
    UserProfileModel,
    UserSettingsModel,
    UserWordProgressModel,
    WrongQuestionModel,
)
from app.models.scene_practice import ScenePracticeModel
from app.services.p11 import lexicon, rules, store

WEAK_WINDOW_DAYS = 90
RULES_VERSION = rules.RULES_VERSION

DIMENSION_TO_WEAK = {
    "recognition": "meaning_confusion",
    "spelling": "spelling",
    "usage": "collocation_error",
    "reading": "scene_transfer",
    "listening": "unconfirmed",
}


def _safe_zone(tz: str):
    try:
        from zoneinfo import ZoneInfo
        return ZoneInfo(tz or "Asia/Shanghai")
    except Exception:
        from datetime import timezone
        return timezone(timedelta(hours=8))


def window_for(days: int, now_ms: int, tz: str) -> dict[str, Any]:
    zone = _safe_zone(tz)
    today = datetime.fromtimestamp(now_ms / 1000, tz=zone).date()
    days = max(1, min(365, int(days)))
    start_day = today - timedelta(days=days - 1)
    start_ms, _ = rules.local_day_bounds_ms(start_day.isoformat(), tz)
    _, end_ms = rules.local_day_bounds_ms(today.isoformat(), tz)
    return {
        "days": days,
        "tz": tz or "Asia/Shanghai",
        "from_date": start_day.isoformat(),
        "to_date": today.isoformat(),
        "start_ms": start_ms,
        "end_ms": end_ms,
    }


def _metric(key: str, label: str, value: Any, unit: str, *, source: str, sample_count: int,
            window: dict[str, Any], computed_at: int, definition: str,
            sufficient: bool | None = None, note: str = "") -> dict[str, Any]:
    if sufficient is None:
        sufficient = sample_count > 0
    return {
        "key": key, "label": label, "value": value, "unit": unit,
        "source": source, "sample_count": int(sample_count),
        "window": {"days": window["days"], "tz": window["tz"],
                   "from_date": window["from_date"], "to_date": window["to_date"]},
        "computed_at": computed_at, "definition": definition,
        "sufficient": bool(sufficient),
        "note": note if (note or sufficient) else "数据不足：该维度暂无可用记录",
    }


def _pct(numerator: int, denominator: int) -> float | None:
    return round(numerator / denominator * 100.0, 1) if denominator > 0 else None


def build_profile(db: Session, user_id: str, *, now_ms: int, tz: str, days: int = 30) -> dict[str, Any]:
    win = window_for(days, now_ms, tz)
    start_ms, end_ms = win["start_ms"], win["end_ms"]
    progress = db.query(UserWordProgressModel).filter(UserWordProgressModel.user_id == user_id).all()
    due_now = [p for p in progress if int(p.due_at or 0) > 0 and int(p.due_at or 0) <= now_ms and int(p.reps or 0) > 0]
    mastered = [p for p in progress if int(p.mastery_level or 0) >= 4]
    lapse_words = [p for p in progress if int(p.lapses or 0) >= 2]

    all_logs = db.query(ReviewLogModel).filter(ReviewLogModel.user_id == user_id).all()
    logs = [r for r in all_logs if int(r.voided_at or 0) == 0 and start_ms <= int(r.reviewed_at or 0) < end_ms]
    voided = [r for r in all_logs if int(r.voided_at or 0) != 0 and start_ms <= int(r.reviewed_at or 0) < end_ms]
    passed = [r for r in logs if int(r.rating or 0) >= 3]
    again = [r for r in logs if int(r.rating or 0) == 1]

    evidence = db.query(MasteryEvidenceModel).filter(
        MasteryEvidenceModel.user_id == user_id,
        MasteryEvidenceModel.answered_at >= start_ms, MasteryEvidenceModel.answered_at < end_ms,
    ).all()
    hint_success = [e for e in evidence if e.outcome and e.hint_used]
    hint_anything = [e for e in evidence if e.hint_used]

    scenes_all = db.query(ScenePracticeModel).filter(ScenePracticeModel.user_id == user_id).all()
    scenes = [s for s in scenes_all if start_ms <= int(s.completed_at or 0) < end_ms]
    scene_first = [s for s in scenes if s.first_independent]
    scene_second = [s for s in scenes if s.second_independent]

    attempts = db.query(ExamAttemptModel).filter(
        ExamAttemptModel.user_id == user_id, ExamAttemptModel.submitted_at > 0,
        ExamAttemptModel.submitted_at >= start_ms, ExamAttemptModel.submitted_at < end_ms,
    ).all()
    wrong = db.query(WrongQuestionModel).filter(
        WrongQuestionModel.user_id == user_id, WrongQuestionModel.is_resolved == False,  # noqa: E712
    ).all()
    checkins = db.query(CheckinRecordModel).filter(
        CheckinRecordModel.user_id == user_id, CheckinRecordModel.checkin_date >= win["from_date"],
        CheckinRecordModel.checkin_date <= win["to_date"],
    ).all()
    settings_row = db.get(UserSettingsModel, user_id)
    profile_row = db.get(UserProfileModel, user_id)
    prefs = store.get(db, user_id, store.KIND_SETTINGS, "prefs") or {}
    budget = dict(rules.default_budget(
        {"daily_study_minutes": settings_row.daily_study_minutes if settings_row else None,
         "daily_new_word_goal": settings_row.daily_new_word_goal if settings_row else None,
         "daily_review_goal": settings_row.daily_review_goal if settings_row else None,
         "target_exam": profile_row.target_exam if profile_row else None}
    ))
    budget.update(prefs.get("budget") or {})

    common = {"window": win, "computed_at": now_ms}
    words_metrics = [
        _metric("tracked_words", "已学单词", len(progress), "词", source="user_word_progress",
                sample_count=len(progress), definition="user_word_progress 中该用户的词条数（reps>0 或已建卡）",
                note="数据不足：尚未同步任何词汇进度" if not progress else "", **common),
        _metric("due_now", "当前到期", len(due_now), "词", source="user_word_progress",
                sample_count=len(progress), definition="due_at>0 且 due_at≤当前时间且 reps>0", **common),
        _metric("mastered", "已掌握（等级≥4）", len(mastered), "词", source="user_word_progress",
                sample_count=len(progress), definition="mastery_level≥4", **common),
        _metric("repeated_forgetting_words", "反复遗忘词（lapses≥2）", len(lapse_words), "词",
                source="user_word_progress", sample_count=len(progress), definition="FSRS lapses≥2", **common),
    ]
    review_metrics = [
        _metric("reviews_in_window", "有效评分次数", len(logs), "次", source="review_log",
                sample_count=len(logs), definition=f"{win['days']} 天内 voided_at=0 的 review_log 行数（按主键 id 去重）",
                note="数据不足：窗口内没有有效评分" if not logs else "", **common),
        _metric("voided_reviews_in_window", "已撤销评分（不计入）", len(voided), "次", source="review_log",
                sample_count=len(all_logs), definition="voided_at≠0 的评分不参与任何比率与计数",
                sufficient=True, **common),
        _metric("practice_pass_rate", "练习通过率（rating≥3 占比）", _pct(len(passed), len(logs)), "%",
                source="review_log", sample_count=len(logs),
                definition="rating≥3 次数 ÷ 有效评分次数；仅表示答题表现，不是记忆概率",
                note="" if logs else "数据不足：窗口内没有有效评分", **common),
        _metric("again_rate", "遗忘评分率（rating=1 占比）", _pct(len(again), len(logs)), "%",
                source="review_log", sample_count=len(logs), definition="rating=1 次数 ÷ 有效评分次数",
                note="" if logs else "数据不足：窗口内没有有效评分", **common),
        _metric("memory_probability", "FSRS 记忆概率", None, "", source="user_word_progress(fsrs)",
                sample_count=0, definition="不由练习正确率推算；需 FSRS 调度器按 stability/difficulty 计算",
                sufficient=False, note="本轮不提供：练习正确率不能冒充记忆概率；请参考 FSRS 稳定性与到期时间", **common),
    ]
    hint_metrics = [
        _metric("hint_used_attempts", "使用提示的作答次数", len(hint_anything), "次",
                source="mastery_evidence", sample_count=len(evidence),
                definition="mastery_evidence.hint_used=true 的作答", **common),
        _metric("hint_then_correct", "使用提示后答对次数", len(hint_success), "次",
                source="mastery_evidence", sample_count=len(evidence),
                definition="hint_used=true 且 outcome=true", **common),
    ]
    scene_metrics = [
        _metric("scene_practices", "场景练习次数", len(scenes), "次", source="scene_practice_events",
                sample_count=len(scenes), definition=f"{win['days']} 天内该用户的场景练习记录（按 (user_id,id) 去重）",
                note="数据不足：窗口内没有场景练习" if not scenes else "", **common),
        _metric("scene_first_independent_rate", "第一阶段独立答对率", _pct(len(scene_first), len(scenes)), "%",
                source="scene_practice_events", sample_count=len(scenes),
                definition="first_independent=true 次数 ÷ 场景练习次数", note="" if scenes else "数据不足：窗口内没有场景练习", **common),
        _metric("scene_second_independent_rate", "第二阶段（迁移）独立答对率", _pct(len(scene_second), len(scenes)), "%",
                source="scene_practice_events", sample_count=len(scenes),
                definition="second_independent=true 次数 ÷ 场景练习次数", note="" if scenes else "数据不足：窗口内没有场景练习", **common),
    ]
    exam_metrics = [
        _metric("exam_attempts", "真题作答次数", len(attempts), "次", source="exam_attempt",
                sample_count=len(attempts), definition="submitted_at>0 且位于窗口内", **common),
        _metric("unresolved_wrong_questions", "未解决真题错题", len(wrong), "题", source="user_wrong_question",
                sample_count=len(wrong), definition="is_resolved=false", **common),
    ]
    checkin_metrics = [
        _metric("checkin_days", "签到天数", len(checkins), "天", source="checkin_records",
                sample_count=len(checkins), definition=f"{win['from_date']}..{win['to_date']} 内签到日期数", **common),
    ]
    goal_metrics = [
        _metric("daily_minutes", "每日时间预算", budget["minutes"], "分钟", source="p11_settings/user_settings",
                sample_count=1, definition="P11 设置优先，否则取 user_settings.daily_study_minutes", sufficient=True, **common),
        _metric("daily_new_cap", "每日新词上限", budget["new_cap"], "词", source="p11_settings/user_settings",
                sample_count=1, definition="P11 设置优先，否则取 user_settings.daily_new_word_goal", sufficient=True, **common),
        _metric("daily_review_cap", "每日复习上限", budget["review_cap"], "词", source="p11_settings/user_settings",
                sample_count=1, definition="P11 设置优先，否则取 user_settings.daily_review_goal", sufficient=True, **common),
        _metric("target_book", "目标词书/考试方向", budget["target_book"], "", source="p11_settings/user_profiles",
                sample_count=1, definition="词书或考试方向，用于新词候选", sufficient=True, **common),
    ]
    return {
        "rules_version": RULES_VERSION,
        "computed_at": now_ms,
        "window": win,
        "privacy": "本画像仅返回聚合数值与来源元数据，不含用户名、Token、密码或账号标识；同一计算输入可复现。",
        "dimensions": {
            "words": {"label": "词书与词汇", "metrics": words_metrics},
            "reviews": {"label": "复习与评分", "metrics": review_metrics},
            "hints": {"label": "提示使用", "metrics": hint_metrics},
            "scenes": {"label": "场景练习", "metrics": scene_metrics},
            "exams": {"label": "阅读/真题", "metrics": exam_metrics},
            "checkins": {"label": "签到", "metrics": checkin_metrics},
            "goals": {"label": "目标与时间预算", "metrics": goal_metrics},
        },
    }


def classify_weakness(db: Session, user_id: str, *, now_ms: int, tz: str,
                      window_days: int = WEAK_WINDOW_DAYS) -> dict[str, Any]:
    """Group per-word failures into verifiable error types with evidence."""
    win = window_for(window_days, now_ms, tz)
    start_ms, end_ms = win["start_ms"], win["end_ms"]
    progress = db.query(UserWordProgressModel).filter(UserWordProgressModel.user_id == user_id).all()
    prog_by_id = {p.id: p for p in progress}
    word_info: dict[str, dict[str, Any]] = {}

    def slot(word: str, word_id: int | None = None, pack_id: str = "", meaning: str = "") -> dict[str, Any]:
        key = rules.norm_word(word)
        if key not in word_info:
            entry = lexicon.lookup(word) or {}
            word_info[key] = {
                "word": word, "word_key": key, "word_id": word_id,
                "pack_id": pack_id or entry.get("pack_id", ""),
                "meaning": meaning or entry.get("meaning", ""),
                "evidence": {}, "last_at": 0,
            }
        item = word_info[key]
        if word_id and not item["word_id"]:
            item["word_id"] = word_id
        return item

    for p in progress:
        if p.word_text:
            item = slot(p.word_text, p.word_id, p.pack_id)
            if p.lapses and int(p.lapses) >= 2:
                item["evidence"].setdefault("repeated_forgetting", []).append({
                    "source": "user_word_progress", "detail": f"FSRS lapses={int(p.lapses)}，reps={int(p.reps or 0)}，稳定性 {float(p.stability or 0):.1f}",
                    "at": int(p.last_review_at or p.updated_at or 0), "count": int(p.lapses),
                })
                item["last_at"] = max(item["last_at"], int(p.last_review_at or 0))

    logs = db.query(ReviewLogModel).filter(
        ReviewLogModel.user_id == user_id, ReviewLogModel.voided_at == 0,
        ReviewLogModel.reviewed_at >= start_ms, ReviewLogModel.reviewed_at < end_ms,
    ).order_by(ReviewLogModel.reviewed_at.asc()).all()
    again_by_word: dict[str, list[ReviewLogModel]] = {}
    for log in logs:
        prog = prog_by_id.get(log.progress_id)
        if prog is None or not prog.word_text:
            continue
        if int(log.rating or 0) == 1:
            again_by_word.setdefault(rules.norm_word(prog.word_text), []).append(log)
    for wkey, rows in again_by_word.items():
        prog = prog_by_id.get(rows[0].progress_id)
        item = slot(prog.word_text, prog.word_id, prog.pack_id)
        lapses = int(prog.lapses or 0)
        at = max(int(r.reviewed_at or 0) for r in rows)
        item["last_at"] = max(item["last_at"], at)
        if len(rows) >= 2 or lapses >= 2:
            item["evidence"].setdefault("repeated_forgetting", []).append({
                "source": "review_log", "detail": f"窗口内 rating=1 共 {len(rows)} 次；累计 lapses={lapses}",
                "at": at, "count": len(rows),
            })
        else:
            item["evidence"].setdefault("unconfirmed", []).append({
                "source": "review_log", "detail": f"窗口内出现 {len(rows)} 次 rating=1（遗忘），仅单次证据，无法可靠判断错因",
                "at": at, "count": len(rows),
            })

    evidence_rows = db.query(MasteryEvidenceModel).filter(
        MasteryEvidenceModel.user_id == user_id,
        MasteryEvidenceModel.answered_at >= start_ms, MasteryEvidenceModel.answered_at < end_ms,
    ).all()
    for ev in evidence_rows:
        if not ev.word_text:
            continue
        item = slot(ev.word_text, ev.word_id)
        at = int(ev.answered_at or 0)
        item["last_at"] = max(item["last_at"], at)
        dim = str(ev.dimension or "").lower()
        if ev.outcome and ev.hint_used:
            item["evidence"].setdefault("hint_dependent", []).append({
                "source": "mastery_evidence", "detail": f"维度 {dim} 使用提示后答对",
                "at": at, "count": 1,
            })
        elif not ev.outcome:
            weak_type = DIMENSION_TO_WEAK.get(dim, "unconfirmed")
            item["evidence"].setdefault(weak_type, []).append({
                "source": "mastery_evidence", "detail": f"维度 {dim} 作答错误（作答：{ev.answered_text[:40]}）",
                "at": at, "count": 1,
            })

    scenes = db.query(ScenePracticeModel).filter(
        ScenePracticeModel.user_id == user_id,
        ScenePracticeModel.completed_at >= start_ms, ScenePracticeModel.completed_at < end_ms,
    ).all()
    for s in scenes:
        target = (s.target or "").strip()
        if not target:
            continue
        item = slot(target)
        at = int(s.completed_at or 0)
        item["last_at"] = max(item["last_at"], at)
        if not s.second_independent:
            item["evidence"].setdefault("scene_transfer", []).append({
                "source": "scene_practice_events", "detail": f"场景「{s.scene_key}」第二阶段未独立答对（短语 {s.phrase}）",
                "at": at, "count": 1,
            })
        elif not s.first_independent:
            item["evidence"].setdefault("unconfirmed", []).append({
                "source": "scene_practice_events", "detail": f"场景「{s.scene_key}」第一阶段未独立答对、第二阶段独立答对（可能为提示后答对）",
                "at": at, "count": 1,
            })

    priority = ["spelling", "meaning_confusion", "collocation_error", "scene_transfer",
                "hint_dependent", "repeated_forgetting", "unconfirmed"]
    items: list[dict[str, Any]] = []
    for entry in word_info.values():
        ev = entry["evidence"]
        if not ev:
            continue
        counts = {k: sum(int(x.get("count") or 1) for x in v) for k, v in ev.items()}
        specific = [k for k in priority if k in counts and k != "unconfirmed"]
        hard = [k for k in specific if k != "hint_dependent"]
        if not specific and "unconfirmed" in counts:
            primary = "unconfirmed"
        elif specific:
            primary = max(specific, key=lambda k: (counts[k], -priority.index(k)))
        else:
            primary = "unconfirmed"
        total_evidence = sum(counts.values())
        status = "unconfirmed" if primary == "unconfirmed" else "weak"
        if primary == "unconfirmed":
            confidence = "low"
        elif total_evidence >= 2 or counts.get(primary, 0) >= 2:
            confidence = "high"
        else:
            confidence = "medium"
        evidence_list = []
        for kind, rows in ev.items():
            evidence_list.append({
                "type": kind, "label": rules.WEAK_LABELS.get(kind, kind),
                "count": counts[kind], "last_at": max(int(r.get("at") or 0) for r in rows),
                "details": [r["detail"] for r in rows][:3],
                "sources": sorted({r["source"] for r in rows}),
            })
        evidence_list.sort(key=lambda x: (-x["count"], priority.index(x["type"]) if x["type"] in priority else 99))
        items.append({
            "word": entry["word"], "word_key": entry["word_key"], "word_id": entry["word_id"],
            "meaning": entry["meaning"],
            "primary_type": primary,
            "primary_label": rules.WEAK_LABELS[primary],
            "types": [k for k in priority if k in counts],
            "status": status,
            "confidence": confidence,
            "evidence_count": total_evidence,
            "last_practiced_at": entry["last_at"],
            "evidence": evidence_list,
            "suggested_modes": rules.WEAK_MODES.get(primary, ["retry"]),
            "suggested_mode_labels": [rules.MODE_LABELS[m] for m in rules.WEAK_MODES.get(primary, ["retry"])],
        })
    items.sort(key=lambda i: (i["status"] != "weak", -i["evidence_count"], -i["last_practiced_at"], i["word_key"]))
    by_type: dict[str, int] = {}
    for item in items:
        by_type[item["primary_type"]] = by_type.get(item["primary_type"], 0) + 1
    return {
        "rules_version": RULES_VERSION,
        "computed_at": now_ms,
        "window": win,
        "summary": {
            "total": len(items),
            "weak": sum(1 for i in items if i["status"] == "weak"),
            "unconfirmed": sum(1 for i in items if i["status"] == "unconfirmed"),
            "by_type": by_type,
            "sufficient": len(items) > 0,
            "note": "" if items else "数据不足：近 90 天没有可归类的错题证据（未练过的内容不计入薄弱项）",
        },
        "items": items,
    }


def build_stats(db: Session, user_id: str, *, days: int, now_ms: int, tz: str) -> dict[str, Any]:
    days = 30 if int(days) == 30 else 7
    win = window_for(days, now_ms, tz)
    start_ms, end_ms = win["start_ms"], win["end_ms"]
    from_date, to_date = win["from_date"], win["to_date"]

    plans = store.latest_map(db, user_id, store.KIND_PLAN)
    day_plans = {d: p for d, p in plans.items() if from_date <= d <= to_date}
    total_tasks = 0
    done_tasks = 0
    planned_sec = 0
    budget_sec = 0
    rest_days = 0
    plan_days = 0
    seen_tasks: set[tuple[str, str]] = set()
    for day, plan in sorted(day_plans.items()):
        if plan.get("date") != day:
            continue
        plan_days += 1
        if (plan.get("status") == "rest") or (plan.get("summary") or {}).get("rest_day"):
            rest_days += 1
        budget_sec += int((plan.get("budget") or {}).get("minutes") or 0) * 60
        for task in plan.get("tasks") or []:
            key = (day, str(task.get("task_id")))
            if key in seen_tasks:
                continue
            seen_tasks.add(key)
            total_tasks += 1
            planned_sec += int(task.get("est_sec") or 0)
            if task.get("done"):
                done_tasks += 1

    drills = store.latest_map(db, user_id, store.KIND_DRILL)
    drill_rows = [d for d in drills.values() if start_ms <= int(d.get("created_at") or 0) < end_ms]
    attempts_submitted = [d for d in drill_rows if d.get("result")]
    first_correct = [d for d in attempts_submitted if (d.get("result") or {}).get("correct")]
    correct_words: dict[str, int] = {}
    for d in attempts_submitted:
        if (d.get("result") or {}).get("correct"):
            correct_words[d.get("word_key", "")] = correct_words.get(d.get("word_key", ""), 0) + 1
    consolidated = sorted(w for w, n in correct_words.items() if w and n >= 2)

    progress = db.query(UserWordProgressModel).filter(UserWordProgressModel.user_id == user_id).all()
    due_now = [p for p in progress if int(p.due_at or 0) > 0 and int(p.due_at or 0) <= now_ms and int(p.reps or 0) > 0]
    overdue_7d = [p for p in due_now if int(p.due_at or 0) <= now_ms - 7 * 86_400_000]

    logs_window = db.query(ReviewLogModel).filter(
        ReviewLogModel.user_id == user_id,
        ReviewLogModel.reviewed_at >= start_ms, ReviewLogModel.reviewed_at < end_ms,
    ).all()
    valid_logs = [r for r in logs_window if int(r.voided_at or 0) == 0]
    voided_logs = [r for r in logs_window if int(r.voided_at or 0) != 0]
    passed = [r for r in valid_logs if int(r.rating or 0) >= 3]

    weak_now = classify_weakness(db, user_id, now_ms=now_ms, tz=tz)
    window_meta = {"days": days, "tz": win["tz"], "from_date": from_date, "to_date": to_date}
    computed_at = now_ms
    metrics = {
        "plan_completion": {
            "label": "计划完成率", "value": _pct(done_tasks, total_tasks), "unit": "%",
            "numerator": done_tasks, "denominator": total_tasks,
            "windows": window_meta, "computed_at": computed_at,
            "sources": ["p11_plan（sync_changes 中最新版本）"],
            "dedup": "每个自然日只取最新计划版本；同一任务 ID 只计一次（已完成项跨版本保留不重复）",
            "definition": "窗口内每日最新计划中 done=true 的任务数 ÷ 计划任务总数；无计划时显示数据不足",
            "sufficient": total_tasks > 0,
            "note": "" if total_tasks > 0 else "数据不足：窗口内没有生成过学习计划",
        },
        "weak_trend": {
            "label": "薄弱项变化", "value": {
                "current_weak": weak_now["summary"]["weak"],
                "unconfirmed": weak_now["summary"]["unconfirmed"],
                "drills_submitted": len(attempts_submitted),
                "drill_first_correct": len(first_correct),
                "consolidated_words": len(consolidated),
            },
            "unit": "词/次", "numerator": len(first_correct), "denominator": len(attempts_submitted),
            "windows": window_meta, "computed_at": computed_at,
            "sources": ["user_word_progress", "review_log", "mastery_evidence", "scene_practice_events", "p11_drill"],
            "dedup": "同一单词在多个来源只归并为一个薄弱项；专项训练按 drill id 去重；巩固词=窗口内至少 2 次独立答对的词",
            "definition": "当前薄弱项与待确认数量为分析时点快照；训练提交数与首次答对数按窗口统计不重复计数",
            "sufficient": weak_now["summary"]["total"] > 0 or bool(attempts_submitted),
            "note": "" if (weak_now["summary"]["total"] > 0 or attempts_submitted) else "数据不足：窗口内没有错题证据或专项训练",
        },
        "due_backlog": {
            "label": "到期积压", "value": len(due_now), "unit": "词",
            "overdue_7d": len(overdue_7d), "numerator": len(overdue_7d), "denominator": len(due_now),
            "windows": window_meta, "computed_at": computed_at,
            "sources": ["user_word_progress"],
            "dedup": "按 user_word_progress 主键一行一词去重",
            "definition": "当前到期词数（due_at≤当前且 reps>0）；超过 7 天未复习计为严重积压",
            "sufficient": len(progress) > 0,
            "note": "" if progress else "数据不足：尚未同步词汇进度",
        },
        "study_load": {
            "label": "学习负荷", "value": round(planned_sec / 60.0, 1), "unit": "分钟（累计估算）",
            "budget_minutes": round(budget_sec / 60.0, 1),
            "avg_daily_minutes": round(planned_sec / 60.0 / plan_days, 1) if plan_days else None,
            "planned_days": plan_days, "rest_days": rest_days,
            "est_source": rules.ESTIMATE_SOURCE, "estimates_sec": rules.ESTIMATES,
            "windows": window_meta, "computed_at": computed_at,
            "sources": ["p11_plan"],
            "dedup": "每个自然日只计最新计划；任务按 (日期, task_id) 去重",
            "definition": "窗口内已排任务估算时长合计与预算合计；时长为可配置估算值而非实测",
            "sufficient": plan_days > 0,
            "note": "" if plan_days else "数据不足：窗口内没有生成过学习计划",
        },
        "review_activity": {
            "label": "评分活动（去重口径）", "value": len(valid_logs), "unit": "次",
            "voided_excluded": len(voided_logs), "numerator": len(passed), "denominator": len(valid_logs),
            "practice_pass_rate": _pct(len(passed), len(valid_logs)),
            "windows": window_meta, "computed_at": computed_at,
            "sources": ["review_log"],
            "dedup": "按 review_log 主键 id 去重（离线重传/重复提交同一 id 只保留一条）；voided_at≠0 的撤销评分不计入分子分母",
            "definition": "窗口内有效评分次数与通过率（rating≥3）；通过率仅表示答题表现，不等于记忆概率",
            "sufficient": len(valid_logs) > 0,
            "note": "" if valid_logs else "数据不足：窗口内没有有效评分",
        },
    }
    return {
        "rules_version": RULES_VERSION,
        "window": win,
        "metrics": metrics,
        "definitions": "所有指标均带时间范围、分子/分母、数据来源与去重规则；无数据时 sufficient=false 并提示数据不足。",
    }