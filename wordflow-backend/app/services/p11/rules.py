"""P11 pure planning rules. No database, no clock: every input is explicit so the
same inputs always produce the same plan (see tests/test_p11.py::test_plan_is_reproducible)."""
from __future__ import annotations

import hashlib
import json
from datetime import date, datetime, timedelta, timezone
from typing import Any

RULES_VERSION = "p11-plan-v1"

# Configurable defaults (seconds per task). Labelled as estimates, never measured durations.
ESTIMATE_SOURCE = "configurable_default_v1"
ESTIMATES = {"review": 20, "weak": 40, "unfinished": 30, "new": 45}

TYPE_ORDER = ("review", "weak", "unfinished", "new")
TYPE_LABELS = {"review": "到期复习", "weak": "薄弱项", "unfinished": "未完成任务", "new": "新词学习"}

WEAK_LABELS = {
    "spelling": "拼写问题",
    "meaning_confusion": "词义混淆",
    "collocation_error": "搭配错误",
    "scene_transfer": "场景迁移问题",
    "hint_dependent": "使用提示后答对",
    "repeated_forgetting": "反复遗忘",
    "unconfirmed": "待确认的错误类型",
}

WEAK_MODES = {
    "spelling": ["dictation", "recall"],
    "meaning_confusion": ["confusable", "recall"],
    "collocation_error": ["cloze", "confusable"],
    "scene_transfer": ["cloze", "recall"],
    "hint_dependent": ["recall", "dictation"],
    "repeated_forgetting": ["retry", "recall", "dictation"],
    "unconfirmed": ["retry"],
}

MODE_LABELS = {
    "recall": "回忆",
    "dictation": "听写",
    "cloze": "场景填空",
    "confusable": "易混词辨析",
    "retry": "错词重练",
}


def norm_word(value: str) -> str:
    return " ".join(str(value or "").strip().lower().split())


def fingerprint(payload: Any) -> str:
    raw = json.dumps(payload, ensure_ascii=False, sort_keys=True, separators=(",", ":"), default=str)
    return hashlib.sha256(raw.encode("utf-8")).hexdigest()[:32]


def task_id_for(plan_date: str, word: str) -> str:
    return "t_" + hashlib.sha1(f"{plan_date}|{norm_word(word)}".encode("utf-8")).hexdigest()[:12]


def local_date(now_ms: int, tz: str) -> str:
    try:
        from zoneinfo import ZoneInfo
        zone = ZoneInfo(tz or "Asia/Shanghai")
    except Exception:
        zone = timezone(timedelta(hours=8))
    return datetime.fromtimestamp(now_ms / 1000, tz=zone).date().isoformat()


def tz_offset_ms(now_ms: int, tz: str) -> int:
    try:
        from zoneinfo import ZoneInfo
        zone = ZoneInfo(tz or "Asia/Shanghai")
    except Exception:
        zone = timezone(timedelta(hours=8))
    dt = datetime.fromtimestamp(now_ms / 1000, tz=zone)
    offset = dt.utcoffset() or timedelta(0)
    return int(offset.total_seconds() * 1000)


def local_day_bounds_ms(day: str, tz: str) -> tuple[int, int]:
    """UTC-millisecond bounds of a local calendar date; handles DST via ZoneInfo."""
    try:
        from zoneinfo import ZoneInfo
        zone = ZoneInfo(tz or "Asia/Shanghai")
    except Exception:
        zone = timezone(timedelta(hours=8))
    start = datetime.combine(date.fromisoformat(day), datetime.min.time(), tzinfo=zone)
    end = start + timedelta(days=1)
    return int(start.timestamp() * 1000), int(end.timestamp() * 1000)


def weekday_of(day: str) -> int:
    return date.fromisoformat(day).weekday()  # Monday=0 .. Sunday=6


def default_budget(settings_row: dict | None = None) -> dict[str, Any]:
    """Budget defaults; user_settings supplies the initial minutes/new/review goals."""
    row = settings_row or {}
    minutes = int(row.get("daily_study_minutes") or 15)
    minutes = max(5, min(180, minutes))
    new_cap = int(row.get("daily_new_word_goal") or 10)
    review_cap = int(row.get("daily_review_goal") or 40)
    return {
        "minutes": minutes,
        "new_cap": max(0, min(100, new_cap)),
        "review_cap": max(0, min(300, review_cap)),
        "target_book": str(row.get("target_book") or row.get("target_exam") or "CET4"),
        "target_exam": str(row.get("target_exam") or "CET4"),
    }


def default_prefs(settings_row: dict | None = None) -> dict[str, Any]:
    return {
        "personalization_enabled": True,
        "rest_weekdays": [],
        "budget": default_budget(settings_row),
        "excluded_words": {},
        "rules_version": RULES_VERSION,
    }


def build_plan(
    *,
    plan_date: str,
    budget: dict[str, Any],
    due_items: list[dict],
    weak_items: list[dict],
    unfinished_items: list[dict],
    new_candidates: list[dict],
    rest_day: bool = False,
    excluded_words: set[str] | None = None,
    carried_plan_date: str | None = None,
) -> dict[str, Any]:
    """Assemble today's tasks.

    Priority: due review → weak items → unfinished carry-over → new words.
    Same word appears once across every source. Time budget is a ceiling; a task
    that would exceed it is deferred, never truncated.
    """
    excluded = {norm_word(w) for w in (excluded_words or set())}
    minutes = max(5, int(budget.get("minutes") or 15))
    new_cap = max(0, int(budget.get("new_cap") or 0))
    review_cap = max(0, int(budget.get("review_cap") or 0))
    budget_sec = minutes * 60

    candidates: dict[str, list[dict[str, Any]]] = {k: [] for k in TYPE_ORDER}
    candidates["review"] = sorted(
        (i for i in due_items if norm_word(i.get("word", "")) not in excluded),
        key=lambda i: (-int(i.get("overdue_days") or 0), float(i.get("stability") or 0.0), norm_word(i.get("word", ""))),
    )
    candidates["weak"] = sorted(
        (i for i in weak_items if norm_word(i.get("word", "")) not in excluded),
        key=lambda i: (-int(i.get("evidence_count") or 0), norm_word(i.get("word", ""))),
    )
    candidates["unfinished"] = sorted(
        (i for i in unfinished_items if norm_word(i.get("word", "")) not in excluded),
        key=lambda i: (int(i.get("priority_rank") or 0), norm_word(i.get("word", ""))),
    )
    candidates["new"] = [i for i in new_candidates if norm_word(i.get("word", "")) not in excluded]

    tasks: list[dict[str, Any]] = []
    seen: set[str] = set()
    used_sec = 0
    deferred: list[dict[str, Any]] = []
    caps = {"review": review_cap, "new": new_cap}
    sources = {k: len(v) for k, v in candidates.items()}
    source_labels = {
        "review": "wordflow user_word_progress（due_at ≤ 当前时间且已学）",
        "weak": "错题/薄弱项分析（review_log 与 lapse 汇总）",
        "unfinished": "上一计划未完成任务",
        "new": "内置词库 ECDICT 词表（按词频排序）",
    }
    for kind in TYPE_ORDER:
        cap = caps.get(kind)
        added = 0
        pool = candidates[kind]
        for idx, item in enumerate(pool):
            word = norm_word(item.get("word", ""))
            if not word or word in seen:
                continue
            if cap is not None and added >= cap:
                deferred.append({
                    "type": kind, "count": len([p for p in pool[idx:] if norm_word(p.get("word", "")) not in seen and norm_word(p.get("word", "")) not in excluded]),
                    "reason": f"{TYPE_LABELS[kind]}超过上限 {cap} 个，顺延到下次",
                    "code": f"{kind}_cap",
                })
                break
            est = ESTIMATES[kind]
            if not rest_day and used_sec + est > budget_sec:
                remaining = len([p for p in pool[idx:] if norm_word(p.get("word", "")) not in seen])
                if remaining:
                    deferred.append({
                        "type": kind, "count": remaining,
                        "reason": f"今日时间预算 {minutes} 分钟已排满，{remaining} 个{TYPE_LABELS[kind]}任务顺延",
                        "code": f"{kind}_budget",
                    })
                break
            if rest_day:
                continue
            base = {"task_id": task_id_for(plan_date, word), "word": item.get("word", word), "type": kind,
                    "est_sec": est, "done": False, "done_at": 0, "priority": len(tasks) + 1,
                    "source_label": source_labels[kind]}
            if kind == "review":
                base.update({
                    "word_id": item.get("word_id"), "pack_id": item.get("pack_id", ""),
                    "meaning": item.get("meaning", ""), "due_at": item.get("due_at", 0),
                    "overdue_days": int(item.get("overdue_days") or 0),
                    "reason_code": "due_review",
                    "reason_text": f"到期复习：已到期 {int(item.get('overdue_days') or 0)} 天，稳定性 {float(item.get('stability') or 0):.1f}",
                })
            elif kind == "weak":
                weak_type = item.get("primary_type", "unconfirmed")
                weak_label = item.get("weak_label") or WEAK_LABELS.get(weak_type, WEAK_LABELS["unconfirmed"])
                base.update({
                    "word_id": item.get("word_id"), "meaning": item.get("meaning", ""),
                    "weak_type": weak_type, "weak_label": weak_label,
                    "reason_code": "weak_item",
                    "reason_text": f"薄弱项（{weak_label}）：近 {item.get('window_days', 90)} 天 {int(item.get('evidence_count') or 0)} 条错因证据",
                    "suggested_modes": WEAK_MODES.get(weak_type, ["retry"]),
                })
            elif kind == "unfinished":
                base.update({
                    "word_id": item.get("word_id"), "meaning": item.get("meaning", ""),
                    "carried_from": item.get("carried_from") or carried_plan_date,
                    "original_type": item.get("type") or "unfinished",
                    "est_sec": int(item.get("est_sec") or ESTIMATES["unfinished"]),
                    "reason_code": "unfinished_carry",
                    "reason_text": f"昨日未完成，顺延（原定 {item.get('carried_from') or carried_plan_date or '前一天'}）",
                })
            else:
                base.update({
                    "word_id": item.get("word_id"), "pack_id": item.get("pack_id", ""),
                    "meaning": item.get("meaning", ""), "rank": item.get("rank"),
                    "reason_code": "new_word",
                    "reason_text": f"新词（{item.get('pack_id', budget.get('target_book', ''))} 词表按词频，尚未学习）",
                })
            used_sec += int(base["est_sec"])
            tasks.append(base)
            seen.add(word)
            added += 1

    scheduled_by_type = {k: len([t for t in tasks if t["type"] == k]) for k in TYPE_ORDER}
    due_total = len(candidates["review"])
    weak_total = len(candidates["weak"])
    empty_note = ""
    if not tasks and not rest_day:
        has_any_candidate = bool(due_total or weak_total or candidates["unfinished"] or candidates["new"])
        if new_cap == 0 and review_cap == 0:
            empty_note = "新词上限与复习上限均为 0，未排入任何任务；请调高上限或恢复默认。"
        elif not has_any_candidate:
            empty_note = "没有可安排的任务：目标词书为空或已全部学过，且没有到期复习/薄弱项；请更换目标词书或恢复默认。"
        elif deferred:
            empty_note = "候选任务受时间预算上限限制未能排入：" + "；".join(str(d.get("reason", "")) for d in deferred[:3])
        else:
            empty_note = "没有可安排的任务：候选词可能已被暂不推荐排除，可恢复默认或明日再生成。"
    summary = {
        "empty_note": empty_note,
        "budget_sec": budget_sec,
        "budget_minutes": minutes,
        "used_sec": used_sec if not rest_day else 0,
        "est_total_sec": sum(int(t["est_sec"]) for t in tasks),
        "est_source": ESTIMATE_SOURCE,
        "estimates_sec": dict(ESTIMATES),
        "due_total": due_total,
        "due_scheduled": scheduled_by_type["review"],
        "due_backlog": max(0, due_total - scheduled_by_type["review"]),
        "weak_total": weak_total,
        "weak_scheduled": scheduled_by_type["weak"],
        "unfinished_total": len(candidates["unfinished"]),
        "unfinished_scheduled": scheduled_by_type["unfinished"],
        "new_scheduled": scheduled_by_type["new"],
        "new_cap": new_cap,
        "review_cap": review_cap,
        "sources": sources,
        "dedup": "同一单词在到期/薄弱/未完成/新词多个来源中只保留优先级最高的一条",
        "deferred": deferred,
        "rest_day": rest_day,
    }
    return {
        "rules_version": RULES_VERSION,
        "tasks": tasks,
        "summary": summary,
    }


def order_due_only(due_items: list[dict], limit: int) -> list[str]:
    """Baseline comparator for P11-08: pure due-time ordering (no weak/unfinished/new)."""
    ordered = sorted(due_items, key=lambda i: (int(i.get("due_at") or 0), norm_word(i.get("word", ""))))
    return [str(i.get("word", "")) for i in ordered[:limit]]


def task_state(tasks: list[dict], *, done_map: dict[str, bool] | None = None) -> list[dict]:
    done = done_map or {}
    for task in tasks:
        if task["task_id"] in done:
            task["done"] = bool(done[task["task_id"]])
    return tasks