"""P14 learning analytics: deduplicated event store, stats, reports, FSRS variant, challenges."""
from __future__ import annotations

import copy
import csv
import hashlib
import io
import json
import math
import os
import re
import sqlite3
import threading
import time
import uuid
from collections import Counter, defaultdict
from contextlib import contextmanager
from datetime import date, datetime, timedelta, timezone
from pathlib import Path
from typing import Any
from zoneinfo import ZoneInfo

from app.core.config import settings
from app.core.exceptions import AppBusinessError as _BaseBiz
from app.services.p14 import fsrs

_LOCK = threading.RLock()
DEFINITIONS_VERSION = "p14-defs-v1"
METRIC_SAMPLE_MIN = 3
DAY_MS = 86_400_000
CLOCK_SKEW_MS = 300_000
MAX_BATCH = 500

EVENT_TYPES = {
    "vocab_learn", "vocab_review", "answer", "scene_answer", "reading_answer", "exam_answer",
    "wrong_practice", "reading", "writing", "speaking", "ai_assist", "checkin", "challenge_complete",
    "sync_failure", "review_session", "undo",
}
ANSWER_EVENT_TYPES = {"answer", "scene_answer", "reading_answer", "exam_answer", "wrong_practice"}
LEARNING_TYPES = EVENT_TYPES - {"undo", "sync_failure", "challenge_complete"}


def biz(code: int, message: str, status_code: int = 422) -> _BaseBiz:
    return _BaseBiz(code=code, message=message, status_code=status_code)


def _uid(prefix: str) -> str:
    return f"{prefix}-{uuid.uuid4().hex[:12]}"


def _now_ms() -> int:
    return int(time.time() * 1000)


def _iso(ms: int | None = None) -> str:
    return datetime.fromtimestamp((ms if ms is not None else _now_ms()) / 1000, timezone.utc).isoformat()


def _round2(v: float | None) -> float | None:
    return None if v is None else round(float(v) + 1e-12, 2)


def _actor(user: Any) -> str:
    uid = getattr(user, "id", None) or (user.get("id") if isinstance(user, dict) else None)
    if not uid:
        raise biz(40190, "未登录", 401)
    return str(uid)


def _role(user: Any) -> str:
    r = getattr(user, "role", None) or (user.get("role") if isinstance(user, dict) else "")
    return str(r or "")


def data_root() -> Path:
    root = Path(getattr(settings, "p14_data_dir", "p14_data"))
    if not root.is_absolute():
        root = Path.cwd() / root
    root.mkdir(parents=True, exist_ok=True)
    return root


def _json_read(name: str, default: Any) -> Any:
    p = data_root() / name
    if not p.exists():
        return copy.deepcopy(default)
    try:
        return json.loads(p.read_text(encoding="utf-8"))
    except Exception:
        return copy.deepcopy(default)


def _json_write(name: str, obj: Any) -> None:
    p = data_root() / name
    tmp = p.with_suffix(p.suffix + ".tmp")
    tmp.write_text(json.dumps(obj, ensure_ascii=False, indent=2), encoding="utf-8")
    os.replace(tmp, p)


def _instance_id() -> str:
    obj = _json_read("instance.json", {})
    if not obj.get("instance_id"):
        obj = {"instance_id": _uid("inst"), "created_at": _iso()}
        _json_write("instance.json", obj)
    return obj["instance_id"]


SCHEMA = """
CREATE TABLE IF NOT EXISTS events (
  event_id TEXT PRIMARY KEY,
  user_id TEXT NOT NULL,
  device_id TEXT NOT NULL DEFAULT '',
  type TEXT NOT NULL,
  occurred_at INTEGER NOT NULL,
  occurred_at_reported INTEGER NOT NULL,
  received_at INTEGER NOT NULL,
  tz TEXT NOT NULL DEFAULT 'UTC',
  local_date TEXT NOT NULL,
  topic TEXT NOT NULL DEFAULT '',
  word TEXT NOT NULL DEFAULT '',
  book_id TEXT NOT NULL DEFAULT '',
  system_id TEXT NOT NULL DEFAULT '',
  question_type TEXT NOT NULL DEFAULT '',
  scenario TEXT NOT NULL DEFAULT '',
  content_version TEXT NOT NULL DEFAULT '',
  outcome TEXT NOT NULL DEFAULT '',
  independent INTEGER NOT NULL DEFAULT 0,
  hinted INTEGER NOT NULL DEFAULT 0,
  phase INTEGER NOT NULL DEFAULT 0,
  duration_sec INTEGER NOT NULL DEFAULT 0,
  quality INTEGER NOT NULL DEFAULT 0,
  due_at INTEGER,
  stability REAL,
  difficulty REAL,
  payload TEXT NOT NULL DEFAULT '{}',
  source TEXT NOT NULL DEFAULT 'client',
  revoked INTEGER NOT NULL DEFAULT 0,
  revoke_of TEXT,
  clock_skew_clamped INTEGER NOT NULL DEFAULT 0,
  created_at INTEGER NOT NULL,
  updated_at INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_p14_user_date ON events(user_id, local_date);
CREATE INDEX IF NOT EXISTS idx_p14_user_time ON events(user_id, occurred_at);
CREATE INDEX IF NOT EXISTS idx_p14_user_type ON events(user_id, type);
CREATE TABLE IF NOT EXISTS event_audit (
  id INTEGER PRIMARY KEY AUTOINCREMENT, user_id TEXT NOT NULL, event_id TEXT NOT NULL,
  action TEXT NOT NULL, old_json TEXT, new_json TEXT, at INTEGER NOT NULL
);
CREATE TABLE IF NOT EXISTS challenge_completions (
  user_id TEXT NOT NULL, local_date TEXT NOT NULL, challenge_id TEXT NOT NULL,
  event_id TEXT NOT NULL, created_at INTEGER NOT NULL, revoked INTEGER NOT NULL DEFAULT 0,
  PRIMARY KEY (user_id, local_date, challenge_id)
);
"""


@contextmanager
def _sql():
    conn = sqlite3.connect(data_root() / "events.sqlite", timeout=30)
    conn.row_factory = sqlite3.Row
    try:
        conn.executescript(SCHEMA)
        yield conn
        conn.commit()
    except Exception:
        conn.rollback()
        raise
    finally:
        conn.close()


def _check_tz(tz: str | None) -> str:
    name = (tz or "Asia/Shanghai").strip() or "Asia/Shanghai"
    try:
        ZoneInfo(name)
    except Exception as exc:
        raise biz(42270, f"无效时区：{name}") from exc
    return name


def _parse_dt_ms(value: Any, tzname: str, default_ms: int) -> int:
    if value is None or value == "":
        return default_ms
    if isinstance(value, (int, float)):
        v = int(value)
        return v if v > 10_000_000_000 else v * 1000
    s = str(value).strip()
    try:
        if s.endswith("Z"):
            s = s[:-1] + "+00:00"
        dt = datetime.fromisoformat(s)
    except Exception as exc:
        raise biz(42271, "发生时间格式无效，需为 ISO8601。") from exc
    if dt.tzinfo is None:
        dt = dt.replace(tzinfo=ZoneInfo(tzname))
    return int(dt.timestamp() * 1000)


def _norm_event(ev: dict, received_ms: int) -> dict:
    if not isinstance(ev, dict):
        raise biz(42272, "事件必须是对象。")
    eid = str(ev.get("event_id") or ev.get("operation_id") or "").strip()
    if not eid or len(eid) > 160:
        raise biz(42272, "事件需要 event_id/operation_id（1–160 字符）用于幂等去重。")
    etype = str(ev.get("type") or "").strip()
    if etype not in EVENT_TYPES:
        raise biz(42272, f"不支持的事件类型：{etype}")
    tzname = _check_tz(ev.get("tz"))
    reported = _parse_dt_ms(ev.get("occurred_at"), tzname, received_ms)
    clamped = reported > received_ms + CLOCK_SKEW_MS
    effective = received_ms if clamped else reported
    local_date = datetime.fromtimestamp(effective / 1000, ZoneInfo(tzname)).date().isoformat()
    payload = ev.get("payload") if isinstance(ev.get("payload"), dict) else {}
    outcome = str(ev.get("outcome") or payload.get("outcome") or "").strip().lower()
    if not outcome and isinstance(payload.get("correct"), bool):
        outcome = "correct" if payload["correct"] else "wrong"
    if not outcome and isinstance(ev.get("correct"), bool):
        outcome = "correct" if ev["correct"] else "wrong"
    if outcome in ("partial", "skipped"):
        outcome = "wrong" if outcome == "partial" else "skipped"
    if outcome not in ("", "correct", "wrong", "skipped"):
        raise biz(42272, f"无效作答结果：{outcome}")
    hinted = bool(ev.get("hinted") or payload.get("hinted") or payload.get("hint_used"))
    independent = bool(ev.get("independent") or payload.get("independent"))
    if hinted:
        independent = False
    if etype in ANSWER_EVENT_TYPES and outcome == "correct" and not ev.get("hinted") and not payload.get("hint_used"):
        if "independent" not in ev and "independent" not in payload:
            independent = True
    try:
        phase = int(ev.get("phase") or payload.get("phase") or 0)
    except Exception:
        phase = 0
    try:
        duration = int(ev.get("duration_sec") or payload.get("duration_sec") or 0)
    except Exception:
        duration = 0
    duration = max(0, min(14400, duration))
    try:
        quality = int(ev.get("quality") or payload.get("quality") or 0)
    except Exception:
        quality = 0
    if quality < 0 or quality > 4:
        raise biz(42272, "quality 必须在 0–4。")
    due_at = ev.get("due_at", payload.get("due_at"))
    try:
        due_at = int(due_at) if due_at not in (None, "") else None
    except Exception as exc:
        raise biz(42272, "due_at 无效") from exc
    def _f(v):
        try:
            return float(v) if v not in (None, "") else None
        except Exception:
            return None
    return {
        "event_id": eid, "device_id": str(ev.get("device_id") or "")[:120], "type": etype,
        "occurred_at": effective, "occurred_at_reported": reported, "received_at": received_ms,
        "tz": tzname, "local_date": local_date,
        "topic": str(ev.get("topic") or payload.get("topic") or payload.get("knowledge_point") or "")[:120],
        "word": str(ev.get("word") or payload.get("word") or "")[:80].strip().lower(),
        "book_id": str(ev.get("book_id") or payload.get("book_id") or "")[:80],
        "system_id": str(ev.get("system_id") or payload.get("system_id") or "")[:80],
        "question_type": str(ev.get("question_type") or payload.get("question_type") or "")[:60],
        "scenario": str(ev.get("scenario") or payload.get("scenario") or payload.get("scenario_id") or "")[:80],
        "content_version": str(ev.get("content_version") or payload.get("content_version") or "")[:80],
        "outcome": outcome, "independent": 1 if independent else 0, "hinted": 1 if hinted else 0,
        "phase": phase, "duration_sec": duration, "quality": quality, "due_at": due_at,
        "stability": _f(ev.get("stability", payload.get("stability"))),
        "difficulty": _f(ev.get("difficulty", payload.get("difficulty"))),
        "payload": payload, "source": str(ev.get("source") or "client")[:40],
        "revoked": 0, "revoke_of": str(ev.get("target_event_id") or "") or None,
        "clock_skew_clamped": 1 if clamped else 0,
    }


def _insert_event(conn: sqlite3.Connection, user_id: str, ev: dict, received_ms: int) -> dict:
    row = _norm_event(ev, received_ms)
    if row["type"] == "undo":
        target = row["revoke_of"]
        if not target:
            raise biz(42273, "undo 事件需要 target_event_id。")
        existing = conn.execute("SELECT event_id FROM events WHERE event_id=?", (row["event_id"],)).fetchone()
        if existing:
            return {"event_id": row["event_id"], "status": "duplicate"}
        tgt = conn.execute("SELECT event_id,type FROM events WHERE event_id=? AND user_id=?", (target, user_id)).fetchone()
        if not tgt:
            raise biz(40470, "撤销目标事件不存在或无权访问。", 404)
        now = _now_ms()
        conn.execute("UPDATE events SET revoked=1, updated_at=? WHERE event_id=? AND user_id=?", (now, target, user_id))
        conn.execute("UPDATE challenge_completions SET revoked=1 WHERE event_id=? AND user_id=?", (target, user_id))
        conn.execute(
            "INSERT INTO events(event_id,user_id,device_id,type,occurred_at,occurred_at_reported,received_at,tz,local_date,payload,source,revoked,revoke_of,created_at,updated_at) "
            "VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
            (row["event_id"], user_id, row["device_id"], "undo", row["occurred_at"], row["occurred_at_reported"],
             row["received_at"], row["tz"], row["local_date"], json.dumps(row["payload"], ensure_ascii=False),
             row["source"], 1, target, now, now))
        conn.execute("INSERT INTO event_audit(user_id,event_id,action,old_json,new_json,at) VALUES(?,?,?,?,?,?)",
                     (user_id, target, "undo", json.dumps({"revoked": 0}), json.dumps({"revoked": 1, "undo_event": row["event_id"]}), now))
        return {"event_id": row["event_id"], "status": "undo_applied", "target_event_id": target}
    try:
        cur = conn.execute(
            "INSERT INTO events(event_id,user_id,device_id,type,occurred_at,occurred_at_reported,received_at,tz,local_date,"
            "topic,word,book_id,system_id,question_type,scenario,content_version,outcome,independent,hinted,phase,duration_sec,quality,"
            "due_at,stability,difficulty,payload,source,revoked,revoke_of,clock_skew_clamped,created_at,updated_at) "
            "VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
            (row["event_id"], user_id, row["device_id"], row["type"], row["occurred_at"], row["occurred_at_reported"],
             row["received_at"], row["tz"], row["local_date"], row["topic"], row["word"], row["book_id"], row["system_id"],
             row["question_type"], row["scenario"], row["content_version"], row["outcome"], row["independent"], row["hinted"],
             row["phase"], row["duration_sec"], row["quality"], row["due_at"], row["stability"], row["difficulty"],
             json.dumps(row["payload"], ensure_ascii=False), row["source"], 0, row["revoke_of"], row["clock_skew_clamped"],
             row["received_at"], row["received_at"]))
        _ = cur
    except sqlite3.IntegrityError:
        return {"event_id": row["event_id"], "status": "duplicate"}
    return {"event_id": row["event_id"], "status": "inserted", "local_date": row["local_date"],
            "occurred_at": row["occurred_at"], "clock_skew_clamped": bool(row["clock_skew_clamped"])}


def ingest_events(user: Any, body: dict, received_ms: int | None = None) -> dict:
    uid = _actor(user)
    recv = int(received_ms if received_ms is not None else _now_ms())
    single = not isinstance(body.get("events"), list)
    events = [body] if single else list(body["events"])
    if not events:
        raise biz(42272, "events 不能为空。")
    if len(events) > MAX_BATCH:
        raise biz(42272, f"单次最多接收 {MAX_BATCH} 条事件。")
    results = []
    with _LOCK:
        with _sql() as conn:
            for ev in events:
                try:
                    results.append(_insert_event(conn, uid, ev, recv))
                except _BaseBiz as exc:
                    if single:
                        raise
                    results.append({"event_id": str((ev or {}).get("event_id") or ""), "status": "invalid", "message": exc.message})
    counts = Counter(r["status"] for r in results)
    return {"results": results, "counts": dict(counts), "server_received_at": recv, "data_version": data_version(uid)}


def revoke_event(user: Any, event_id: str, body: dict | None = None) -> dict:
    uid = _actor(user)
    body = body or {}
    undo_id = str(body.get("client_event_id") or _uid("undo"))
    recv = int(body.get("received_at") or _now_ms())
    with _LOCK:
        with _sql() as conn:
            res = _insert_event(conn, uid, {"event_id": undo_id, "type": "undo", "target_event_id": event_id,
                                            "device_id": body.get("device_id") or "", "tz": body.get("tz") or "Asia/Shanghai",
                                            "occurred_at": body.get("occurred_at") or recv}, recv)
    return {"event_id": event_id, "undo_event_id": undo_id, "status": res["status"], "data_version": data_version(uid)}


def patch_event(user: Any, event_id: str, body: dict) -> dict:
    uid = _actor(user)
    allowed = {"outcome", "word", "topic", "book_id", "system_id", "question_type", "scenario", "payload", "duration_sec"}
    changes = {k: v for k, v in body.items() if k in allowed}
    if not changes:
        raise biz(42274, "没有可修正字段。")
    with _LOCK:
        with _sql() as conn:
            old = conn.execute("SELECT * FROM events WHERE event_id=? AND user_id=?", (event_id, uid)).fetchone()
            if not old or old["revoked"]:
                raise biz(40470, "事件不存在、已撤销或无权访问。", 404)
            new = dict(old)
            for k, v in changes.items():
                if k == "payload":
                    if not isinstance(v, dict):
                        raise biz(42274, "payload 必须是对象。")
                    p = json.loads(old["payload"] or "{}")
                    p.update(v)
                    new["payload"] = json.dumps(p, ensure_ascii=False)
                elif k == "duration_sec":
                    new["duration_sec"] = max(0, min(14400, int(v)))
                else:
                    new[k] = str(v or "")
            if "outcome" in changes:
                oc = str(changes["outcome"])
                if oc not in ("correct", "wrong", "skipped", ""):
                    raise biz(42274, "outcome 只能为 correct/wrong/skipped。")
                new["outcome"] = oc
            conn.execute("UPDATE events SET outcome=?,word=?,topic=?,book_id=?,system_id=?,question_type=?,scenario=?,payload=?,duration_sec=?,updated_at=? WHERE event_id=? AND user_id=?",
                         (new["outcome"], new["word"], new["topic"], new["book_id"], new["system_id"], new["question_type"],
                          new["scenario"], new["payload"], new["duration_sec"], _now_ms(), event_id, uid))
            conn.execute("INSERT INTO event_audit(user_id,event_id,action,old_json,new_json,at) VALUES(?,?,?,?,?,?)",
                         (uid, event_id, "patch", json.dumps(dict(old), ensure_ascii=False), json.dumps(new, ensure_ascii=False), _now_ms()))
    return {"event_id": event_id, "status": "patched", "data_version": data_version(uid)}


def _row_dict(row: sqlite3.Row) -> dict:
    d = dict(row)
    try:
        d["payload_obj"] = json.loads(d.get("payload") or "{}")
    except Exception:
        d["payload_obj"] = {}
    return d


def list_events(user: Any, limit: int = 50, offset: int = 0, event_type: str = "") -> dict:
    uid = _actor(user)
    limit = max(1, min(200, limit))
    with _sql() as conn:
        sql = "SELECT * FROM events WHERE user_id=? AND revoked=0"
        args: list[Any] = [uid]
        if event_type:
            sql += " AND type=?"
            args.append(event_type)
        total = conn.execute(sql.replace("SELECT *", "SELECT COUNT(*)"), args).fetchone()[0]
        rows = conn.execute(sql + " ORDER BY occurred_at DESC LIMIT ? OFFSET ?", args + [limit, max(0, offset)]).fetchall()
    return {"items": [_row_dict(r) for r in rows], "total": total, "limit": limit, "offset": max(0, offset)}


def data_version(uid: str) -> str:
    with _sql() as conn:
        r = conn.execute("SELECT COUNT(*) c, COALESCE(MAX(updated_at),0) m, COALESCE(SUM(revoked),0) rv FROM events WHERE user_id=?", (uid,)).fetchone()
        a = conn.execute("SELECT COUNT(*) c FROM event_audit WHERE user_id=?", (uid,)).fetchone()[0]
    return f"{r['c']}-{r['m']}-{r['rv']}-{a}"


# ============================================================ definitions
STAT_DEFINITIONS = [
    {"key": "valid_answers", "name": "有效作答次数", "numerator": "去重后 outcome 为 correct/wrong 的作答事件数", "denominator": "无（计数）", "dedup": "event_id/operation_id 唯一；撤销事件排除", "sample_min": 0},
    {"key": "first_independent_accuracy", "name": "首次独立答对率", "numerator": "independent=1 且 hinted=0 且 outcome=correct 的作答数", "denominator": "有效作答次数（correct+wrong）", "dedup": "每 event_id 一次；仅首次独立作答标记计入分子", "sample_min": 3, "note": "实际正确率，不是记忆概率。"},
    {"key": "hinted_accuracy", "name": "提示后答对率", "numerator": "hinted=1 且 outcome=correct 的作答数", "denominator": "有效作答次数", "dedup": "同上；使用提示不计入独立答对", "sample_min": 3},
    {"key": "overall_accuracy", "name": "总体答对率", "numerator": "独立答对 + 提示后答对", "denominator": "有效作答次数", "dedup": "同上", "sample_min": 3},
    {"key": "scene_phase_accuracy", "name": "场景两阶段独立答对率", "numerator": "scene_answer 且 phase=1/2、independent=1、hinted=0、correct", "denominator": "对应阶段有效 scene_answer 数", "dedup": "按 phase 分别计算", "sample_min": 3},
    {"key": "wrong_remastery_rate", "name": "错题再次掌握率", "numerator": "每个 question_id 最近一次 wrong_practice 为 correct 的数量", "denominator": "时间范围内出现过 wrong_practice 的不同 question_id 数", "dedup": "按 payload.question_id 取最近一次（occurred_at 最大）", "sample_min": 1},
    {"key": "review_completion_rate", "name": "复习完成率", "numerator": "review_session 事件 payload.done 之和", "denominator": "review_session 事件 payload.due 之和", "dedup": "仅汇总已去重且未撤销事件", "sample_min": 1},
    {"key": "effective_study_minutes", "name": "有效学习时长（分钟）", "numerator": "duration_sec 之和 / 60", "denominator": "无（计数）", "dedup": "每条事件 duration_sec 限制在 0–14400 秒；同一事件幂等", "sample_min": 0, "note": "由设备/客户端记录的上报时长汇总，不是屏幕监控时长。"},
    {"key": "checkin_streak", "name": "连续签到天数", "numerator": "按事件自身时区的 local_date 去重；截至今日（若今日未签到则截至昨日）连续天数", "denominator": "无（计数）", "dedup": "同一本地日多次签到只计 1 天", "sample_min": 0},
    {"key": "new_words_distinct", "name": "新词去重数", "numerator": "vocab_learn 事件中非空 word 的去重数", "denominator": "无（计数）", "dedup": "按小写 word 去重", "sample_min": 0},
    {"key": "review_words_distinct", "name": "复习词去重数", "numerator": "vocab_review 事件中非空 word 的去重数", "denominator": "无（计数）", "dedup": "按小写 word 去重", "sample_min": 0},
]
EVENT_SPEC = {
    "version": "p14-events-v1",
    "required": ["event_id (或 operation_id)", "type", "occurred_at 或由服务端接收时间补齐", "tz"],
    "scope": "所有事件按服务端鉴权后的 user_id 隔离；device_id 仅记录来源，不作为权限边界。",
    "time_rules": {
        "occurred_at": "学习实际发生时间（客户端记录，ISO8601，带时区或按 tz 解释）",
        "received_at": "服务端接收时间；批量补传不改变归属学习日",
        "clock_skew": "若 occurred_at 比 received_at 超前超过 5 分钟，按 received_at 计并标记 clock_skew_clamped，防止未来日期污染。",
        "local_date": "使用事件自带 IANA 时区换算本地日期；跨午夜/夏令时由 zoneinfo 处理。",
    },
    "dedup": "events.event_id 主键唯一；重试返回 duplicate；undo 事件以 target_event_id 撤销并保留审计。",
    "types": sorted(EVENT_TYPES),
    "timezone_rule": "统计区间按查询时区生成日期边界，事件归属仍以事件自身时区的 local_date 为准。",
}


def definitions() -> dict:
    return {"definitions_version": DEFINITIONS_VERSION, "metrics": STAT_DEFINITIONS, "events": EVENT_SPEC,
            "fsrs": {"model": fsrs.MODEL_ID, "note": fsrs.MODEL_NOTE, "params": fsrs.PARAMS},
            "note": "实际正确率与预测可提取性分开；没有数据返回 null 或 has_data=false，不填充演示统计。"}


# ============================================================ stats
def _range(tzname: str, range_name: str, as_of: str | None = None, date_from: str | None = None,
           date_to: str | None = None) -> tuple[str, str, str, str]:
    tz = ZoneInfo(tzname)
    if as_of:
        try:
            today = date.fromisoformat(as_of)
        except Exception as exc:
            raise biz(42275, "as_of 须为 YYYY-MM-DD") from exc
    else:
        today = datetime.now(tz).date()
    r = (range_name or "7d").lower()
    if r == "today":
        f, t = today, today
    elif r == "7d":
        f, t = today - timedelta(days=6), today
    elif r == "30d":
        f, t = today - timedelta(days=29), today
    elif r == "week":
        f = today - timedelta(days=today.weekday())
        t = f + timedelta(days=6)
    elif r == "month":
        f = today.replace(day=1)
        nxt = (f.replace(day=28) + timedelta(days=4)).replace(day=1)
        t = nxt - timedelta(days=1)
    elif r == "custom":
        try:
            f = date.fromisoformat(date_from or "")
            t = date.fromisoformat(date_to or date_from or "")
        except Exception as exc:
            raise biz(42275, "custom 范围需要 from/to（YYYY-MM-DD）") from exc
        if t < f or (t - f).days > 366:
            raise biz(42275, "自选范围无效或超过 366 天。")
    else:
        raise biz(42275, "range 支持 today/7d/30d/week/month/custom。")
    if (t - f).days > 366:
        raise biz(42275, "统计范围不能超过 366 天。")
    span = (t - f).days + 1
    pf, pt = f - timedelta(days=span), f - timedelta(days=1)
    return f.isoformat(), t.isoformat(), pf.isoformat(), pt.isoformat()


def _fetch_rows(uid: str, f: str, t: str, flt: dict) -> list[dict]:
    sql = "SELECT * FROM events WHERE user_id=? AND revoked=0 AND type!='undo' AND local_date>=? AND local_date<=?"
    args: list[Any] = [uid, f, t]
    for col in ("book_id", "system_id", "question_type", "scenario"):
        v = (flt.get(col) or "").strip()
        if v:
            sql += f" AND {col}=?"
            args.append(v)
    with _sql() as conn:
        rows = conn.execute(sql + " ORDER BY occurred_at ASC", args).fetchall()
    return [_row_dict(r) for r in rows]


def _rate(num: int, den: int) -> float | None:
    return _round2(num / den) if den > 0 else None


def _agg(rows: list[dict]) -> dict:
    by_type = Counter(r["type"] for r in rows)
    answers = [r for r in rows if r["type"] in ANSWER_EVENT_TYPES and r["outcome"] in ("correct", "wrong")]
    correct = [r for r in answers if r["outcome"] == "correct"]
    ind = [r for r in correct if r["independent"] and not r["hinted"]]
    hinted = [r for r in correct if r["hinted"]]
    wrong = [r for r in answers if r["outcome"] == "wrong"]
    scene = [r for r in rows if r["type"] == "scene_answer" and r["outcome"] in ("correct", "wrong")]
    phases = {}
    for ph in (1, 2):
        sub = [r for r in scene if int(r["phase"] or 0) == ph]
        c = [r for r in sub if r["outcome"] == "correct"]
        ic = [r for r in c if r["independent"] and not r["hinted"]]
        phases[f"phase_{ph}"] = {"attempts": len(sub), "independent_correct": len(ic),
                                 "independent_rate": _rate(len(ic), len(sub)), "sufficient": len(sub) >= METRIC_SAMPLE_MIN}
    scene_ind = [r for r in scene if r["outcome"] == "correct" and r["independent"] and not r["hinted"]]
    # wrong practice mastery by question_id latest
    wp = defaultdict(list)
    for r in rows:
        if r["type"] == "wrong_practice":
            qid = str(r["payload_obj"].get("question_id") or r["payload_obj"].get("qid") or r["word"] or r["event_id"])
            wp[qid].append(r)
    mastered = sum(1 for items in wp.values() if sorted(items, key=lambda x: x["occurred_at"])[-1]["outcome"] == "correct")
    # review session completion
    rs = [r for r in rows if r["type"] == "review_session"]
    done = sum(max(0, int(r["payload_obj"].get("done") or 0)) for r in rs)
    due = sum(max(0, int(r["payload_obj"].get("due") or 0)) for r in rs)
    duration = sum(int(r["duration_sec"] or 0) for r in rows if r["type"] in LEARNING_TYPES)
    new_words = sorted({r["word"] for r in rows if r["type"] == "vocab_learn" and r["word"]})
    review_words = sorted({r["word"] for r in rows if r["type"] == "vocab_review" and r["word"]})
    checkins = sorted({r["local_date"] for r in rows if r["type"] == "checkin"})
    # weak words
    wg = defaultdict(lambda: {"attempts": 0, "wrong": 0, "independent_correct": 0, "hinted_correct": 0})
    for r in answers:
        if not r["word"]:
            continue
        g = wg[r["word"]]
        g["attempts"] += 1
        if r["outcome"] == "wrong":
            g["wrong"] += 1
        elif r["independent"] and not r["hinted"]:
            g["independent_correct"] += 1
        elif r["hinted"]:
            g["hinted_correct"] += 1
    weak = [{"word": w, **g, "accuracy": _rate(g["independent_correct"] + g["hinted_correct"], g["attempts"]),
             "drill_event_type": "answer", "source": "event_rollup"} for w, g in wg.items() if g["wrong"] > 0]
    weak.sort(key=lambda x: (-x["wrong"], x["accuracy"] if x["accuracy"] is not None else 1, x["word"]))
    # heatmap by topic
    tg = defaultdict(lambda: {"attempts": 0, "correct": 0, "duration_sec": 0})
    for r in rows:
        if r["type"] in ANSWER_EVENT_TYPES and r["outcome"] in ("correct", "wrong"):
            key = r["topic"] or str(r["payload_obj"].get("knowledge_point") or "") or r["word"] or r["type"]
            tg[key]["attempts"] += 1
            if r["outcome"] == "correct":
                tg[key]["correct"] += 1
        if r["type"] in LEARNING_TYPES and r["duration_sec"] and not r["topic"] and not r["word"]:
            pass
    for r in rows:
        if r["type"] in LEARNING_TYPES and r["duration_sec"]:
            key = r["topic"] or r["word"] or r["type"]
            tg[key]["duration_sec"] += int(r["duration_sec"])
    heat = []
    for topic, g in tg.items():
        acc = _rate(g["correct"], g["attempts"]) if g["attempts"] else None
        level = 0 if not g["attempts"] else max(1, min(4, int(round((acc or 0) * 3 + (1 if g["attempts"] >= 3 else 0)))))
        heat.append({"topic": topic, "attempts": g["attempts"], "correct": g["correct"], "accuracy": acc,
                     "duration_sec": g["duration_sec"], "level": level,
                     "accessible_label": f"{topic}：作答 {g['attempts']} 次，答对 {g['correct']} 次，正确率 {('暂无' if acc is None else str(round(acc*100))+'%')}"})
    heat.sort(key=lambda x: (-x["attempts"], x["topic"]))
    # scene group
    sg = defaultdict(lambda: {"attempts": 0, "independent_correct": 0, "phase_1": 0, "phase_2": 0})
    for r in scene:
        key = r["scenario"] or "未分类场景"
        sg[key]["attempts"] += 1
        if int(r["phase"] or 0) == 1:
            sg[key]["phase_1"] += 1
        if int(r["phase"] or 0) == 2:
            sg[key]["phase_2"] += 1
        if r["outcome"] == "correct" and r["independent"] and not r["hinted"]:
            sg[key]["independent_correct"] += 1
    scenes = [{"scenario": k, **v, "independent_rate": _rate(v["independent_correct"], v["attempts"])} for k, v in sg.items()]
    scenes.sort(key=lambda x: (-x["attempts"], x["scenario"]))
    # exam/reading breakdown
    bg = defaultdict(lambda: {"attempts": 0, "correct": 0})
    for r in rows:
        if r["type"] in ("reading_answer", "exam_answer", "reading", "exam"):
            key = (r["type"], r["system_id"] or "GENERAL", r["question_type"] or "mixed")
            if r["type"] in ("reading", "exam"):
                bg[key]["attempts"] += 0
            else:
                bg[key]["attempts"] += 1
                if r["outcome"] == "correct":
                    bg[key]["correct"] += 1
    breakdown = [{"event_type": k[0], "system_id": k[1], "question_type": k[2], **v, "accuracy": _rate(v["correct"], v["attempts"])}
                 for k, v in bg.items()]
    breakdown.sort(key=lambda x: (-x["attempts"], x["event_type"]))
    metrics = {
        "valid_answers": {"value": len(answers), "num": len(answers), "den": None, "sufficient": len(answers) > 0},
        "first_independent_accuracy": {"value": _rate(len(ind), len(answers)), "num": len(ind), "den": len(answers), "sufficient": len(answers) >= METRIC_SAMPLE_MIN},
        "hinted_accuracy": {"value": _rate(len(hinted), len(answers)), "num": len(hinted), "den": len(answers), "sufficient": len(answers) >= METRIC_SAMPLE_MIN},
        "overall_accuracy": {"value": _rate(len(ind) + len(hinted), len(answers)), "num": len(ind) + len(hinted), "den": len(answers), "sufficient": len(answers) >= METRIC_SAMPLE_MIN},
        "scene_phase_accuracy": {"phase_1": phases["phase_1"], "phase_2": phases["phase_2"], "num": len(scene_ind),
                                 "den": len(scene), "value": _rate(len(scene_ind), len(scene)), "sufficient": len(scene) >= METRIC_SAMPLE_MIN},
        "wrong_remastery_rate": {"value": _rate(mastered, len(wp)), "num": mastered, "den": len(wp), "sufficient": len(wp) >= 1},
        "review_completion_rate": {"value": _rate(done, due), "num": done, "den": due, "sufficient": due > 0},
        "effective_study_minutes": {"value": _round2(duration / 60), "seconds": duration, "num": duration, "den": None, "sufficient": duration > 0},
        "new_words_distinct": {"value": len(new_words), "num": len(new_words), "den": None, "sufficient": len(new_words) > 0, "words": new_words},
        "review_words_distinct": {"value": len(review_words), "num": len(review_words), "den": None, "sufficient": len(review_words) > 0, "words": review_words},
        "vocab_learn_events": {"value": by_type.get("vocab_learn", 0), "num": by_type.get("vocab_learn", 0), "den": None, "sufficient": by_type.get("vocab_learn", 0) > 0},
        "vocab_review_events": {"value": by_type.get("vocab_review", 0), "num": by_type.get("vocab_review", 0), "den": None, "sufficient": by_type.get("vocab_review", 0) > 0},
        "checkins_distinct_days": {"value": len(checkins), "num": len(checkins), "den": None, "sufficient": len(checkins) > 0},
    }
    raw_counts = {"valid_answers": len(answers), "independent_correct": len(ind), "hinted_correct": len(hinted),
                  "wrong": len(wrong), "duration_sec": duration, "vocab_review": by_type.get("vocab_review", 0),
                  "checkin_days": len(checkins), "vocab_learn": by_type.get("vocab_learn", 0)}
    return {"by_type": dict(by_type), "metrics": metrics, "weak_words": weak[:12], "heatmap": heat,
            "scene_performance": scenes, "breakdown": breakdown, "raw_counts": raw_counts, "checkin_dates": checkins,
            "active_days": sorted({r["local_date"] for r in rows if r["type"] in LEARNING_TYPES})}


def _streak(dates: list[str], today: date) -> dict:
    ds = sorted(set(dates))
    if not ds:
        return {"current": 0, "longest": 0, "last_checkin": None, "today_checked": False}
    s = {date.fromisoformat(d) for d in ds}
    longest = cur = 1
    for i in range(1, len(ds)):
        gap = (date.fromisoformat(ds[i]) - date.fromisoformat(ds[i - 1])).days
        cur = cur + 1 if gap == 1 else 1
        longest = max(longest, cur)
    today_checked = today in s
    start = today if today_checked else today - timedelta(days=1)
    current = 0
    while start in s:
        current += 1
        start -= timedelta(days=1)
    return {"current": current, "longest": longest, "last_checkin": ds[-1], "today_checked": today_checked}


def _prefs(uid: str) -> dict:
    db = _json_read("prefs.json", {})
    return db.get(uid) or {"reminders_enabled": True, "dnd_start": "22:00", "dnd_end": "07:00",
                           "daily_goal_minutes": 20, "daily_new_words": 10, "weekly_goal_answers": 30,
                           "updated_at": None}


def get_prefs(user: Any) -> dict:
    p = _prefs(_actor(user))
    p = copy.deepcopy(p)
    p["valid_ranges"] = {"dnd": "HH:MM 或空字符串表示关闭免打扰", "daily_goal_minutes": "1–600",
                         "daily_new_words": "0–500", "weekly_goal_answers": "1–2000"}
    return p


def set_prefs(user: Any, body: dict) -> dict:
    uid = _actor(user)
    cur = _prefs(uid)
    new = copy.deepcopy(cur)
    if "reminders_enabled" in body:
        new["reminders_enabled"] = bool(body["reminders_enabled"])
    for k, lo, hi in (("daily_goal_minutes", 1, 600), ("daily_new_words", 0, 500), ("weekly_goal_answers", 1, 2000)):
        if k in body:
            try:
                v = int(body[k])
            except Exception as exc:
                raise biz(42276, f"{k} 必须是整数") from exc
            if v < lo or v > hi:
                raise biz(42276, f"{k} 须在 {lo}–{hi}")
            new[k] = v
    for k in ("dnd_start", "dnd_end"):
        if k in body:
            v = str(body[k] or "").strip()
            if v and not re.match(r"^([01]\d|2[0-3]):[0-5]\d$", v):
                raise biz(42276, f"{k} 格式须为 HH:MM 或留空")
            new[k] = v
    if new.get("dnd_start") and new.get("dnd_end") and new["dnd_start"] == new["dnd_end"]:
        raise biz(42276, "免打扰开始和结束时间不能相同。")
    new["updated_at"] = _iso()
    with _LOCK:
        db = _json_read("prefs.json", {})
        db[uid] = new
        _json_write("prefs.json", db)
    return get_prefs(user)


def _schedule_history(uid: str, flt: dict) -> list[dict]:
    with _sql() as conn:
        rows = conn.execute("SELECT * FROM events WHERE user_id=? AND revoked=0 AND type!='undo' ORDER BY occurred_at ASC", (uid,)).fetchall()
    out = []
    for r in rows:
        d = _row_dict(r)
        for col in ("book_id", "system_id", "question_type", "scenario"):
            if (flt.get(col) or "").strip() and d.get(col) != flt[col]:
                break
        else:
            out.append(d)
    return out


def _forecast(history: list[dict], today: date) -> dict:
    latest: dict[str, dict] = {}
    for r in history:
        if r["due_at"] is None and r["stability"] is None:
            continue
        key = r["word"] or r["payload_obj"].get("card_id") or r["event_id"]
        latest[str(key)] = r
    if not latest:
        empty = [{"window": w, "due": None} for w in ("7d", "14d", "30d")]
        return {"sufficient": False, "reason": "当前统计范围内没有带 due_at/stability 的复习调度记录，无法预测到期分布。",
                "windows": empty, "backlog": None, "scheduled_cards": 0, "retrievability_examples": [],
                "generated_at": _iso(), "model": fsrs.MODEL_ID, "assumptions": fsrs.MODEL_NOTE}
    today_utc = datetime(today.year, today.month, today.day, tzinfo=timezone.utc)
    start_ms = int(today_utc.timestamp() * 1000)
    due_ms = [int(r["due_at"]) for r in latest.values() if r["due_at"] is not None]
    backlog = sum(1 for d in due_ms if d <= start_ms + DAY_MS)
    windows = []
    for days in (7, 14, 30):
        end = start_ms + days * DAY_MS
        windows.append({"window": f"{days}d", "due": sum(1 for d in due_ms if start_ms < d <= end)})
    examples = []
    for key, r in list(latest.items()):
        if r["stability"] in (None, 0):
            continue
        state = {"stability": r["stability"], "last_review_at": r["occurred_at"], "difficulty": r["difficulty"],
                 "due_at": r["due_at"]}
        pred = fsrs.predict(state, start_ms)
        examples.append({"card": key, "due_at": r["due_at"], **pred})
    examples.sort(key=lambda x: x["due_at"] or 0)
    return {"sufficient": True, "windows": windows, "backlog": backlog, "scheduled_cards": len(latest),
            "retrievability_examples": examples[:8], "generated_at": _iso(), "model": fsrs.MODEL_ID,
            "params": fsrs.PARAMS, "assumptions": fsrs.MODEL_NOTE,
            "note": "到期分布来自最近一次带 due_at 的调度事件；可提取性仅为固定参数变体预测，不等同于正确率。"}


def _overview(uid: str, tzname: str, range_name: str, as_of: str | None, date_from: str | None,
              date_to: str | None, flt: dict, as_of_ms: int | None, nocache: bool) -> dict:
    f, t, pf, pt = _range(tzname, range_name, as_of, date_from, date_to)
    today = date.fromisoformat(t)
    if range_name == "week" and date.fromisoformat(f) < today:
        pass
    # clamp 'today' concept for streak/goals to as_of date if supplied else range end
    ref_today = date.fromisoformat(as_of) if as_of else datetime.now(ZoneInfo(tzname)).date()
    rows = _fetch_rows(uid, f, t, flt)
    prev_rows = _fetch_rows(uid, pf, pt, flt)
    core = _agg(rows)
    prev = _agg(prev_rows)
    history = _schedule_history(uid, flt)
    all_checkins = sorted({r["local_date"] for r in history if r["type"] == "checkin"})
    streak = _streak(all_checkins, ref_today)
    forecast = _forecast(history, today)
    prefs = _prefs(uid)
    today_rows = _fetch_rows(uid, ref_today.isoformat(), ref_today.isoformat(), flt)
    today_agg = _agg(today_rows)
    goals = {"date": ref_today.isoformat(), "daily_goal_minutes": prefs["daily_goal_minutes"],
             "daily_new_words": prefs["daily_new_words"], "weekly_goal_answers": prefs["weekly_goal_answers"],
             "today_minutes": today_agg["metrics"]["effective_study_minutes"]["value"],
             "today_new_words": today_agg["metrics"]["new_words_distinct"]["value"],
             "today_minutes_completion": _rate(today_agg["raw_counts"]["duration_sec"], prefs["daily_goal_minutes"] * 60),
             "week_answers": sum(1 for r in rows if r["type"] in ANSWER_EVENT_TYPES and r["outcome"] in ("correct", "wrong"))}
    # calendar/trends for range
    days = []
    start_d, end_d = date.fromisoformat(f), date.fromisoformat(t)
    byd = defaultdict(list)
    for r in rows:
        byd[r["local_date"]].append(r)
    cur = start_d
    while cur <= end_d:
        ds = cur.isoformat()
        agg = _agg(byd.get(ds, []))
        days.append({"date": ds, "has_data": bool(byd.get(ds)), "events": len(byd.get(ds, [])),
                     "valid_answers": agg["raw_counts"]["valid_answers"],
                     "independent_correct": agg["raw_counts"]["independent_correct"],
                     "hinted_correct": agg["raw_counts"]["hinted_correct"],
                     "wrong": agg["raw_counts"]["wrong"],
                     "duration_sec": agg["raw_counts"]["duration_sec"],
                     "review_events": agg["by_type"].get("vocab_review", 0),
                     "checkin": "checkin" in agg["by_type"],
                     "independent_rate": agg["metrics"]["first_independent_accuracy"]["value"]})
        cur += timedelta(days=1)
    trend_note = "样本不足，不做趋势判断" if (core["raw_counts"]["valid_answers"] < METRIC_SAMPLE_MIN or
                                       prev["raw_counts"]["valid_answers"] < METRIC_SAMPLE_MIN) else "基于两周期实际作答对比"
    cur_ans, prev_ans = core["raw_counts"]["valid_answers"], prev["raw_counts"]["valid_answers"]
    comparison = {"previous_range": {"from": pf, "to": pt}, "current_answers": cur_ans, "previous_answers": prev_ans,
                  "answers_delta": cur_ans - prev_ans,
                  "current_independent_rate": core["metrics"]["first_independent_accuracy"]["value"],
                  "previous_independent_rate": prev["metrics"]["first_independent_accuracy"]["value"],
                  "independent_rate_delta": (_round2((core["metrics"]["first_independent_accuracy"]["value"] or 0) -
                                                     (prev["metrics"]["first_independent_accuracy"]["value"] or 0))
                                             if trend_note == "基于两周期实际作答对比" else None),
                  "trend_note": trend_note, "prediction_used": False}
    return {
        "definitions_version": DEFINITIONS_VERSION, "generated_at": _iso(), "range": {"key": range_name, "from": f, "to": t, "timezone": tzname},
        "filters": {k: v for k, v in flt.items() if v}, "empty": not rows,
        "metrics": core["metrics"], "summary": core["raw_counts"], "by_type": core["by_type"],
        "calendar": days, "heatmap": core["heatmap"], "weak_words": core["weak_words"],
        "scene_performance": core["scene_performance"], "exam_reading_breakdown": core["breakdown"],
        "trends": [{k: d[k] for k in ("date", "valid_answers", "independent_rate", "review_events", "duration_sec")} for d in days],
        "due_forecast": forecast, "streak": streak, "goals": goals, "today": {"date": ref_today.isoformat(),
        "summary": today_agg["raw_counts"], "metrics": today_agg["metrics"], "calendar": today_agg["active_days"]},
        "comparison": comparison, "fsrs_model": {"model": fsrs.MODEL_ID, "note": fsrs.MODEL_NOTE},
        "cache": {"hit": False, "data_version": data_version(uid), "instance_id": _instance_id()},
    }


def stats_overview(user: Any, params: dict | None = None) -> dict:
    uid = _actor(user)
    p = params or {}
    tzname = _check_tz(p.get("tz"))
    range_name = str(p.get("range") or "7d").lower()
    flt = {k: str(p.get(k) or "").strip() for k in ("book_id", "system_id", "question_type", "scenario")}
    as_of = p.get("as_of") or None
    date_from, date_to = p.get("from") or None, p.get("to") or None
    as_of_ms = p.get("as_of_ms")
    nocache = bool(p.get("nocache"))
    f, t, _, _ = _range(tzname, range_name, as_of, date_from, date_to)
    ver = data_version(uid)
    cache_key = hashlib.sha256(json.dumps({"u": uid, "tz": tzname, "r": range_name, "f": f, "t": t, "flt": flt,
                                           "as_of": as_of, "as_of_ms": as_of_ms}, sort_keys=True).encode()).hexdigest()[:24]
    cdb = _json_read("cache.json", {})
    inst = _instance_id()
    entry = (cdb.get(uid) or {}).get(cache_key)
    if not nocache and entry and entry.get("data_version") == ver and entry.get("instance_id") == inst:
        out = copy.deepcopy(entry["payload"])
        out["cache"] = {"hit": True, "key": cache_key, "data_version": ver, "instance_id": inst}
        return out
    out = _overview(uid, tzname, range_name, as_of, date_from, date_to, flt, as_of_ms, nocache)
    out["cache"] = {"hit": False, "key": cache_key, "data_version": ver, "instance_id": inst}
    with _LOCK:
        cdb = _json_read("cache.json", {})
        per = cdb.setdefault(uid, {})
        per[cache_key] = {"data_version": ver, "instance_id": inst, "payload": copy.deepcopy(out), "stored_at": _iso()}
        if len(per) > 24:
            for k in sorted(per, key=lambda k: per[k].get("stored_at", ""))[:-24]:
                per.pop(k, None)
        _json_write("cache.json", cdb)
    return out


def cache_clear(user: Any, all_users: bool = False) -> dict:
    uid = _actor(user)
    if all_users:
        if _role(user) not in ("admin", "reviewer"):
            raise biz(40370, "仅管理员可清空全部统计缓存。", 403)
        _json_write("cache.json", {})
        return {"cleared": "all", "instance_id": _instance_id()}
    with _LOCK:
        cdb = _json_read("cache.json", {})
        n = len(cdb.pop(uid, {}))
        _json_write("cache.json", cdb)
    return {"cleared": n, "user_scope": True, "instance_id": _instance_id()}


def reconcile(user: Any, params: dict | None = None) -> dict:
    p = params or {}
    uid = _actor(user)
    out = stats_overview(user, {**p, "nocache": True})
    f, t = out["range"]["from"], out["range"]["to"]
    flt = out["filters"]
    where = "user_id=? AND revoked=0 AND type!='undo' AND local_date>=? AND local_date<=?"
    args: list[Any] = [uid, f, t]
    for col in ("book_id", "system_id", "question_type", "scenario"):
        if flt.get(col):
            where += f" AND {col}=?"
            args.append(flt[col])
    ans_in = "('answer','scene_answer','reading_answer','exam_answer','wrong_practice')"
    with _sql() as conn:
        sql_counts = {
            "valid_answers": conn.execute(f"SELECT COUNT(*) FROM events WHERE {where} AND type IN {ans_in} AND outcome IN ('correct','wrong')", args).fetchone()[0],
            "independent_correct": conn.execute(f"SELECT COUNT(*) FROM events WHERE {where} AND type IN {ans_in} AND outcome='correct' AND independent=1 AND hinted=0", args).fetchone()[0],
            "hinted_correct": conn.execute(f"SELECT COUNT(*) FROM events WHERE {where} AND type IN {ans_in} AND outcome='correct' AND hinted=1", args).fetchone()[0],
            "wrong": conn.execute(f"SELECT COUNT(*) FROM events WHERE {where} AND type IN {ans_in} AND outcome='wrong'", args).fetchone()[0],
            "duration_sec": conn.execute(f"SELECT COALESCE(SUM(duration_sec),0) FROM events WHERE {where} AND type NOT IN ('sync_failure','challenge_complete')", args).fetchone()[0],
            "vocab_review": conn.execute(f"SELECT COUNT(*) FROM events WHERE {where} AND type='vocab_review'", args).fetchone()[0],
            "vocab_learn": conn.execute(f"SELECT COUNT(*) FROM events WHERE {where} AND type='vocab_learn'", args).fetchone()[0],
            "checkin_days": conn.execute(f"SELECT COUNT(DISTINCT local_date) FROM events WHERE {where} AND type='checkin'", args).fetchone()[0],
        }
    py = out["summary"]
    # duration in reducer excludes non-learning types; align SQL exactly with LEARNING_TYPES via explicit NOT IN
    with _sql() as conn:
        placeholders = ",".join("?" for _ in LEARNING_TYPES)
        sql_counts["duration_sec"] = conn.execute(f"SELECT COALESCE(SUM(duration_sec),0) FROM events WHERE {where} AND type IN ({placeholders})", args + sorted(LEARNING_TYPES)).fetchone()[0]
    diffs = [{"metric": k, "python": py.get(k), "sql": sql_counts.get(k)} for k in sql_counts if py.get(k) != sql_counts[k]]
    return {"range": out["range"], "filters": flt, "independent_sql": sql_counts, "overview_summary": py,
            "match": not diffs, "diffs": diffs, "reconciled_at": _iso(), "cache_hit": False}


# ============================================================ reports
def _csv_safe(v: Any) -> str:
    s = "" if v is None else str(v)
    if s and s[0] in ("=", "+", "-", "@", "\t", "\r"):
        return "'" + s
    return s


def _narrative(ov: dict) -> tuple[str, list[dict]]:
    m = ov["metrics"]
    if ov["empty"]:
        facts = [{"key": "has_data", "value": False, "sample": 0}]
        return "本周期没有有效学习事件。可以完成一次词义复习或阅读练习后再生成报告。", facts
    va = m["valid_answers"]["value"]
    ind = m["first_independent_accuracy"]
    ht = m["hinted_accuracy"]
    wrong = ov["summary"]["wrong"]
    minutes = m["effective_study_minutes"]["value"]
    parts = [f"本周期共有 {va} 次有效作答，其中独立答对 {ind['num']} 次（独立答对率 {round((ind['value'] or 0)*100)}%），"
             f"提示后答对 {ht['num']} 次，错误 {wrong} 次。"]
    if ind["den"] and ind["den"] < METRIC_SAMPLE_MIN:
        parts.append(f"作答样本不足 {METRIC_SAMPLE_MIN} 次，正确率仅供参考。")
    parts.append(f"累计有效学习时长约 {minutes} 分钟，完成词汇复习 {m['vocab_review_events']['value']} 次。")
    if ov["weak_words"]:
        names = "、".join(w["word"] for w in ov["weak_words"][:3])
        parts.append(f"当前错误较多的词：{names}。")
    cmp = ov["comparison"]
    if cmp["trend_note"] == "基于两周期实际作答对比":
        parts.append(f"与上一周期相比，有效作答变化 {cmp['answers_delta']} 次，独立答对率变化 {round((cmp['independent_rate_delta'] or 0)*100)} 个百分点。")
    else:
        parts.append("两周期样本不足，不做趋势判断。")
    parts.append("以上数字均由已去重事件计算；不包含记忆概率或官方考试分数。")
    facts = [{"key": "valid_answers", "value": va}, {"key": "independent_correct", "value": ind["num"], "denominator": ind["den"]},
             {"key": "hinted_correct", "value": ht["num"], "denominator": ht["den"]}, {"key": "wrong", "value": wrong},
             {"key": "effective_study_minutes", "value": minutes}, {"key": "comparison", "value": cmp}]
    return " ".join(parts), facts


def _report_store() -> dict:
    db = _json_read("reports.json", {"reports": {}, "shares": {}})
    db.setdefault("reports", {})
    db.setdefault("shares", {})
    return db


def generate_report(user: Any, body: dict | None = None) -> dict:
    uid = _actor(user)
    b = body or {}
    period = str(b.get("period") or "weekly").lower()
    if period not in ("daily", "weekly", "monthly", "custom"):
        raise biz(42280, "period 支持 daily/weekly/monthly/custom")
    range_map = {"daily": "today", "weekly": "week", "monthly": "month", "custom": "custom"}
    tzname = _check_tz(b.get("tz"))
    ov = stats_overview(user, {"range": range_map[period], "tz": tzname, "as_of": b.get("as_of"),
                               "from": b.get("from"), "to": b.get("to"), "nocache": True})
    narrative, facts = _narrative(ov)
    mode = str(getattr(settings, "p14_ai_mode", "mock") or "mock").lower()
    warning = None
    if mode == "real":
        warning = "未授权真实付费模型调用；已使用确定性规则摘要，未发送任何外部请求。"
    rid = _uid("rep")
    ts = _iso()
    rep = {"report_id": rid, "owner_id": uid, "period": period, "title": f"学习{ {'daily':'日报','weekly':'周报','monthly':'月报','custom':'报告'}[period] }",
           "range": ov["range"], "timezone": tzname, "generated_at": ts, "updated_at": ts,
           "narrative": narrative, "narrative_source": "p14_rules_mock", "ai_mode": mode, "ai_used": False,
           "ai_warning": warning, "validated_facts": facts, "definitions_version": DEFINITIONS_VERSION,
           "stats_snapshot": ov, "summary": ov["summary"], "metrics": ov["metrics"],
           "sample_note": "数值由程序根据已验证、去重并排除撤销后的事件生成；AI 仅做规则摘要，不编造分数或趋势。"}
    with _LOCK:
        db = _report_store()
        db["reports"][rid] = rep
        _json_write("reports.json", db)
    return rep


def list_reports(user: Any) -> list[dict]:
    uid = _actor(user)
    db = _report_store()
    out = [{k: v for k, v in r.items() if k not in ("stats_snapshot",)} for r in db["reports"].values() if r["owner_id"] == uid]
    return sorted(out, key=lambda r: r["generated_at"], reverse=True)


def _get_report(db: dict, user: Any, rid: str) -> dict:
    rep = db["reports"].get(rid)
    if not rep or rep["owner_id"] != _actor(user):
        raise biz(40480, "报告不存在或无权访问。", 404)
    return rep


def get_report(user: Any, rid: str) -> dict:
    return copy.deepcopy(_get_report(_report_store(), user, rid))


def delete_report(user: Any, rid: str) -> dict:
    uid = _actor(user)
    with _LOCK:
        db = _report_store()
        rep = _get_report(db, user, rid)
        for tok, sh in list(db["shares"].items()):
            if sh.get("report_id") == rid:
                db["shares"].pop(tok, None)
        del db["reports"][rid]
        _json_write("reports.json", db)
    return {"deleted": True, "report_id": rid}


def recompute_report(user: Any, rid: str) -> dict:
    uid = _actor(user)
    old = get_report(user, rid)
    body = {"period": old["period"], "tz": old["timezone"], "as_of": old["stats_snapshot"]["range"]["to"],
            "from": old["range"]["from"], "to": old["range"]["to"]}
    new = generate_report(user, body)
    with _LOCK:
        db = _report_store()
        rep = _get_report(db, user, rid)
        new["report_id"] = rid
        new["created_original_at"] = rep["generated_at"]
        new["recomputed_at"] = _iso()
        db["reports"][rid] = new
        _json_write("reports.json", db)
    return new


def export_report_csv(user: Any, rid: str) -> str:
    rep = get_report(user, rid)
    buf = io.StringIO()
    w = csv.writer(buf, lineterminator="\n")
    w.writerow(["section", "metric", "value", "numerator", "denominator", "definition"])
    w.writerow([_csv_safe("meta"), _csv_safe("title"), _csv_safe(rep["title"]), "", "", ""])
    w.writerow([_csv_safe("meta"), _csv_safe("period"), _csv_safe(rep["period"]), "", "", ""])
    w.writerow([_csv_safe("meta"), _csv_safe("range"), _csv_safe(f"{rep['range']['from']}..{rep['range']['to']}"), "", "", ""])
    w.writerow([_csv_safe("meta"), _csv_safe("timezone"), _csv_safe(rep["timezone"]), "", "", ""])
    w.writerow([_csv_safe("meta"), _csv_safe("generated_at"), _csv_safe(rep["generated_at"]), "", "", ""])
    for d in rep["stats_snapshot"].get("calendar", []):
        w.writerow([_csv_safe("calendar"), _csv_safe(d["date"]), _csv_safe(d["valid_answers"]), _csv_safe(d["independent_correct"]),
                    _csv_safe(d["valid_answers"]), _csv_safe("按学习日 local_date")])
    for k, m in rep["metrics"].items():
        if isinstance(m.get("value"), (dict, list)):
            continue
        w.writerow([_csv_safe("metric"), _csv_safe(k), _csv_safe(m.get("value")), _csv_safe(m.get("num")),
                    _csv_safe(m.get("den")), _csv_safe("见统计字典 " + DEFINITIONS_VERSION)])
    w.writerow([_csv_safe("narrative"), _csv_safe("summary"), _csv_safe(rep["narrative"]), "", "", _csv_safe(rep["sample_note"])])
    for cell in ("=cmd|' /C calc'!A0",):
        _ = cell  # sanitizer tested in test_p14
    return "\ufeff" + buf.getvalue()


def export_report_pdf(user: Any, rid: str) -> bytes:
    import fitz
    rep = get_report(user, rid)
    doc = fitz.open()
    page = doc.new_page(width=595, height=842)
    y = 56
    font = "china-s"

    def new_page():
        nonlocal page, y
        page = doc.new_page(width=595, height=842)
        y = 56

    def text_line(s: str, size: int = 11, color=(0.1, 0.1, 0.1)):
        nonlocal y
        if y > 780:
            new_page()
        page.insert_text((48, y), s[:42], fontsize=size, fontname=font, color=color)
        y += size + 8

    text_line(f"WordFlow AI · {rep['title']}", 18)
    text_line(f"时间范围：{rep['range']['from']} 至 {rep['range']['to']}（{rep['timezone']}）", 10)
    text_line(f"生成时间：{rep['generated_at']}；口径：{rep['definitions_version']}", 9)
    y += 8
    text_line("一、文字摘要", 13)
    # wrap narrative by approx width
    narr = rep["narrative"]
    for i in range(0, len(narr), 36):
        text_line(narr[i:i + 36], 10)
    y += 8
    text_line("二、核心指标", 13)
    for k, m in rep["metrics"].items():
        if isinstance(m.get("value"), (dict, list)):
            continue
        val = "无数据" if m.get("value") is None else str(m.get("value"))
        text_line(f"{k}: {val}  (分子 {m.get('num')} / 分母 {m.get('den')})", 9)
    y += 8
    text_line("三、近 7 日作答趋势", 13)
    cal = rep["stats_snapshot"].get("calendar", [])[-14:]
    if cal:
        maxv = max(1, max(d["valid_answers"] for d in cal))
        base_y = min(y + 90, 740)
        bar_w = 24
        for i, d in enumerate(cal):
            h = int(70 * d["valid_answers"] / maxv)
            x = 54 + i * 34
            page.draw_rect(fitz.Rect(x, base_y - h, x + bar_w, base_y), color=(0.18, 0.44, 0.78), fill=(0.18, 0.44, 0.78))
            page.insert_text((x, base_y + 12), d["date"][5:], fontsize=8, fontname=font)
            if d["valid_answers"]:
                page.insert_text((x + 3, base_y - h - 4), str(d["valid_answers"]), fontsize=8, fontname=font)
        text_line(f"单位：有效作答次数；区间 {cal[0]['date']} 至 {cal[-1]['date']}", 8)
    else:
        text_line("该范围没有趋势数据。", 9)
    y += 8
    text_line("四、说明", 12)
    for i in range(0, len(rep["sample_note"]), 38):
        text_line(rep["sample_note"][i:i + 38], 9)
    for pi, p in enumerate(doc):
        p.insert_text((48, 816), f"WordFlow AI P14 · 第 {pi + 1}/{doc.page_count} 页 · 仅本人可见数据", fontsize=8, fontname=font)
    data = doc.tobytes()
    doc.close()
    return data


def share_report(user: Any, rid: str) -> dict:
    with _LOCK:
        db = _report_store()
        _get_report(db, user, rid)
        token = "shr-" + uuid.uuid4().hex[:20]
        db["shares"][token] = {"report_id": rid, "owner_id": _actor(user), "created_at": _iso()}
        _json_write("reports.json", db)
    return {"report_id": rid, "share_token": token, "url": f"/api/v1/p14/shared/{token}",
            "note": "由用户主动触发；分享内容不包含账号、邮箱、Token 或其他用户数据。"}


def revoke_share(user: Any, token: str) -> dict:
    with _LOCK:
        db = _report_store()
        sh = db["shares"].get(token)
        if not sh or sh["owner_id"] != _actor(user):
            raise biz(40481, "分享不存在或无权撤销。", 404)
        db["shares"].pop(token, None)
        _json_write("reports.json", db)
    return {"revoked": True, "share_token": token}


def get_shared(token: str) -> dict:
    db = _report_store()
    sh = db["shares"].get(token)
    if not sh:
        raise biz(40481, "分享不存在或已撤销。", 404)
    rep = db["reports"].get(sh["report_id"])
    if not rep:
        raise biz(40481, "分享的原始报告已删除。", 404)
    return {"title": rep["title"], "period": rep["period"], "range": rep["range"], "timezone": rep["timezone"],
            "generated_at": rep["generated_at"], "narrative": rep["narrative"], "summary": rep["summary"],
            "definitions_version": rep["definitions_version"], "shared": True}


# ============================================================ challenges & achievements
CHALLENGES = [
    {"id": "chk-daily", "title": "每日签到", "target": 1, "unit": "次签到",
     "rule": "当天记录 1 次签到事件即完成；不要求补签，不鼓励超额学习。", "kind": "checkin"},
    {"id": "ans-daily", "title": "今日轻练", "target": 3, "unit": "次有效作答",
     "rule": "当天完成 3 次有效作答（阅读、考试、场景或错题重练）；提示后答对计入练习次数，但仍不计为独立答对。", "kind": "answers"},
    {"id": "rev-daily", "title": "复习回顾", "target": 5, "unit": "次词汇事件",
     "rule": "当天完成 5 次词汇复习或新词学习事件；休息日可跳过，不强制连续。", "kind": "vocab"},
]
ACHIEVEMENTS = [
    {"code": "first_checkin", "title": "第一次签到", "rule": "至少 1 个有效签到日", "kind": "checkin", "target": 1},
    {"code": "streak_3", "title": "连续签到 3 天", "rule": "有效签到最长连续 3 天（允许休息日中断，不显示夸张措辞）", "kind": "longest_checkin", "target": 3},
    {"code": "answers_10", "title": "完成 10 次有效作答", "rule": "去重、未撤销的有效作答累计 10 次", "kind": "answers", "target": 10},
    {"code": "reviews_20", "title": "完成 20 次词汇复习", "rule": "去重、未撤销的 vocab_review 事件累计 20 次", "kind": "reviews", "target": 20},
]


def _today_for(user: Any, tz: str | None, as_of: str | None) -> tuple[str, str]:
    tzname = _check_tz(tz)
    d = date.fromisoformat(as_of) if as_of else datetime.now(ZoneInfo(tzname)).date()
    return tzname, d.isoformat()


def _challenge_progress(conn: sqlite3.Connection, uid: str, day: str, tzname: str) -> list[dict]:
    rows = conn.execute("SELECT * FROM events WHERE user_id=? AND revoked=0 AND type!='undo' AND local_date=?", (uid, day)).fetchall()
    rows = [_row_dict(r) for r in rows]
    by_type = Counter(r["type"] for r in rows)
    ans = sum(1 for r in rows if r["type"] in ANSWER_EVENT_TYPES and r["outcome"] in ("correct", "wrong"))
    vocab = by_type.get("vocab_review", 0) + by_type.get("vocab_learn", 0)
    done_row = {}
    for r in rows:
        if r["type"] == "challenge_complete":
            cid = str(r["payload_obj"].get("challenge_id") or "")
            done_row[cid] = r
    out = []
    for ch in CHALLENGES:
        progress = by_type.get("checkin", 0) if ch["kind"] == "checkin" else (ans if ch["kind"] == "answers" else vocab)
        if ch["kind"] == "checkin" and progress > 1:
            progress = 1
        comp = done_row.get(ch["id"])
        out.append({**ch, "date": day, "timezone": tzname, "progress": progress, "condition_met": progress >= ch["target"],
                    "completed": comp is not None, "completed_at": _iso(comp["occurred_at"]) if comp else None,
                    "message": "今天的小目标已完成，可以按自己的节奏休息。" if comp else "按自己的节奏完成即可，不需要超量学习。"})
    return out


def get_today_challenges(user: Any, tz: str | None = None, as_of: str | None = None) -> dict:
    uid = _actor(user)
    tzname, day = _today_for(user, tz, as_of)
    with _sql() as conn:
        items = _challenge_progress(conn, uid, day, tzname)
    return {"date": day, "timezone": tzname, "challenges": items, "rules_url": "/api/v1/p14/definitions"}


def complete_challenge(user: Any, challenge_id: str, body: dict) -> dict:
    uid = _actor(user)
    ch = next((c for c in CHALLENGES if c["id"] == challenge_id), None)
    if not ch:
        raise biz(40482, "挑战不存在。", 404)
    tzname, day = _today_for(user, body.get("tz"), body.get("as_of"))
    device_id = str(body.get("device_id") or "")
    eid_client = str(body.get("client_event_id") or "").strip()
    recv = int(body.get("received_at") or _now_ms())
    with _LOCK:
        with _sql() as conn:
            items = _challenge_progress(conn, uid, day, tzname)
            cur = next(x for x in items if x["id"] == challenge_id)
            if cur["completed"]:
                return {"challenge": cur, "unlocked_once": True, "already_completed": True,
                        "message": "该挑战今日已解锁一次；重复请求未重复计数。"}
            if not cur["condition_met"]:
                raise biz(42282, f"尚未达到挑战条件：{ch['rule']}（当前进度 {cur['progress']}/{ch['target']}）")
            prev = conn.execute("SELECT * FROM challenge_completions WHERE user_id=? AND local_date=? AND challenge_id=?",
                                (uid, day, challenge_id)).fetchone()
            if prev and not prev["revoked"]:
                return {"challenge": cur | {"completed": True}, "unlocked_once": True, "already_completed": True}
            event_id = eid_client or (f"chal-{uid[:8]}-{day}-{challenge_id}-{uuid.uuid4().hex[:6]}")
            default_occ = int(datetime.combine(date.fromisoformat(day), datetime.min.time().replace(hour=12), tzinfo=ZoneInfo(tzname)).timestamp() * 1000)
            ev = {"event_id": event_id, "type": "challenge_complete", "device_id": device_id, "tz": tzname,
                  "occurred_at": body.get("occurred_at") or default_occ, "payload": {"challenge_id": challenge_id, "date": day}}
            res = _insert_event(conn, uid, ev, recv)
            if res["status"] == "inserted":
                now = _now_ms()
                if prev:
                    conn.execute("UPDATE challenge_completions SET event_id=?, revoked=0, created_at=? WHERE user_id=? AND local_date=? AND challenge_id=?",
                                 (event_id, now, uid, day, challenge_id))
                else:
                    conn.execute("INSERT INTO challenge_completions(user_id,local_date,challenge_id,event_id,created_at,revoked) VALUES(?,?,?,?,?,0)",
                                 (uid, day, challenge_id, event_id, now))
            items2 = _challenge_progress(conn, uid, day, tzname)
            cur2 = next(x for x in items2 if x["id"] == challenge_id)
    return {"challenge": cur2, "unlocked_once": True, "already_completed": False, "event_id": event_id,
            "data_version": data_version(uid), "message": "挑战已解锁一次并同步到账号；跨设备不会再次解锁。"}


def _achievement_derived(uid: str) -> dict[str, tuple[bool, int]]:
    with _sql() as conn:
        rows = conn.execute("SELECT * FROM events WHERE user_id=? AND revoked=0 AND type!='undo'", (uid,)).fetchall()
    rows = [_row_dict(r) for r in rows]
    check_dates = sorted({r["local_date"] for r in rows if r["type"] == "checkin"})
    longest = _streak(check_dates, date.fromisoformat(datetime.now(timezone.utc).date().isoformat()))["longest"]
    answers = sum(1 for r in rows if r["type"] in ANSWER_EVENT_TYPES and r["outcome"] in ("correct", "wrong"))
    reviews = sum(1 for r in rows if r["type"] == "vocab_review")
    vals = {"first_checkin": (len(check_dates) >= 1, len(check_dates)), "streak_3": (longest >= 3, longest),
            "answers_10": (answers >= 10, answers), "reviews_20": (reviews >= 20, reviews)}
    return vals


def evaluate_achievements(user: Any) -> dict:
    uid = _actor(user)
    derived = _achievement_derived(uid)
    unlocked_new, removed = [], []
    with _LOCK:
        db = _json_read("achievements.json", {})
        mine = db.setdefault(uid, {})
        now = _iso()
        for a in ACHIEVEMENTS:
            met, progress = derived[a["code"]]
            if met and a["code"] not in mine:
                mine[a["code"]] = {"code": a["code"], "title": a["title"], "unlocked_at": now, "rule": a["rule"]}
                unlocked_new.append(mine[a["code"]])
            elif not met and a["code"] in mine:
                mine.pop(a["code"], None)
                removed.append(a["code"])
        _json_write("achievements.json", db)
    out = [{**a, "unlocked": a["code"] in mine, "progress": derived[a["code"]][1],
            "unlocked_at": (mine.get(a["code"]) or {}).get("unlocked_at"),
            "message": "已解锁一次并记入账号，跨端幂等。" if a["code"] in mine else "继续按自己的节奏学习即可。"} for a in ACHIEVEMENTS]
    return {"achievements": out, "newly_unlocked": unlocked_new, "revoked_recalculated_removed": removed,
            "note": "成就按当前未撤销事件重算；撤销事件后不再满足条件的成就会被移除。"}


def list_achievements(user: Any) -> dict:
    uid = _actor(user)
    db = _json_read("achievements.json", {})
    mine = db.get(uid, {})
    return {"achievements": [{**a, "unlocked": a["code"] in mine, "unlocked_at": (mine.get(a["code"]) or {}).get("unlocked_at")} for a in ACHIEVEMENTS]}


# ============================================================ admin analytics
def admin_analytics(user: Any, params: dict | None = None) -> dict:
    role = _role(user)
    if role not in ("admin", "reviewer"):
        raise biz(40380, "仅管理员/审核员可查看聚合分析。", 403)
    p = params or {}
    ref_ms = int(p.get("as_of_ms") or _now_ms())
    k_min = 5
    with _sql() as conn:
        rows = [_row_dict(r) for r in conn.execute("SELECT * FROM events WHERE revoked=0 AND type!='undo'").fetchall()]
    active = {}
    for days in (1, 7, 30):
        users_d = {r["user_id"] for r in rows if r["type"] in LEARNING_TYPES and ref_ms - days * DAY_MS <= r["occurred_at"] <= ref_ms}
        active[f"{days}d"] = len(users_d)
    # weekly cohort retention (first event ISO week -> activity in following week)
    first_week: dict[str, date] = {}
    weeks_by_user: dict[str, set[date]] = defaultdict(set)
    for r in rows:
        if r["type"] not in LEARNING_TYPES:
            continue
        d = datetime.fromtimestamp(r["occurred_at"] / 1000, timezone.utc).date()
        monday = d - timedelta(days=d.weekday())
        weeks_by_user[r["user_id"]].add(monday)
        if r["user_id"] not in first_week or monday < first_week[r["user_id"]]:
            first_week[r["user_id"]] = monday
    cohorts = defaultdict(lambda: {"cohort": 0, "returned": 0})
    for u, w0 in first_week.items():
        c = cohorts[w0.isoformat()]
        c["cohort"] += 1
        if w0 + timedelta(days=7) in weeks_by_user[u]:
            c["returned"] += 1
    retention = []
    for wk, c in sorted(cohorts.items()):
        if c["cohort"] < k_min:
            retention.append({"week": wk, "cohort": "<5", "returned": "<5", "rate": None, "suppressed": True})
        else:
            retention.append({"week": wk, "cohort": c["cohort"], "returned": c["returned"],
                              "rate": _round2(c["returned"] / c["cohort"]), "suppressed": False})
    # content usage with k-anonymity by distinct users
    usage = defaultdict(lambda: {"count": 0, "users": set()})
    for r in rows:
        if r["type"] in LEARNING_TYPES:
            key = (r["book_id"] or "", r["system_id"] or "", r["scenario"] or "", r["type"])
            usage[key]["count"] += 1
            usage[key]["users"].add(r["user_id"])
    content_usage, suppressed = [], 0
    for key, v in sorted(usage.items(), key=lambda kv: -kv[1]["count"]):
        if len(v["users"]) < k_min:
            suppressed += 1
            continue
        content_usage.append({"book_id": key[0] or None, "system_id": key[1] or None, "scenario": key[2] or None,
                              "event_type": key[3], "count": v["count"], "distinct_users": len(v["users"])})
    ans = [r for r in rows if r["type"] in ANSWER_EVENT_TYPES and r["outcome"] in ("correct", "wrong")]
    wrong_n = sum(1 for r in ans if r["outcome"] == "wrong")
    err_rate = _round2(wrong_n / len(ans)) if len(ans) >= k_min else None
    sync_fail = sum(1 for r in rows if r["type"] == "sync_failure" or r["payload_obj"].get("sync_failed"))
    ai = [r for r in rows if r["type"] == "ai_assist"]
    cost = round(sum(float(r["payload_obj"].get("cost_usd") or 0) for r in ai), 4)
    budget = float(getattr(settings, "p14_ai_budget_usd", 0.0) or 0.0)
    return {"generated_at": _iso(ref_ms), "role": role, "windows": {"active": "1d/7d/30d 滚动窗口，按 occurred_at 与参考时间比较；仅统计学习类事件", "retention": "首次学习所在 ISO 周为队列，下一自然周有学习事件记为留存"},
            "active_users": active, "retention": retention, "event_volume": {"total": len(rows), "by_type": dict(Counter(r["type"] for r in rows))},
            "content_usage": content_usage, "content_usage_suppressed_groups": suppressed, "k_min": k_min,
            "question_error_rate": {"value": err_rate, "wrong": wrong_n if len(ans) >= k_min else None,
                                    "total": len(ans), "suppressed": len(ans) < k_min},
            "sync_failures": sync_fail, "ai_usage": {"calls": len(ai), "budget_used_usd": cost, "budget_limit_usd": budget,
                                                       "over_budget": budget > 0 and cost > budget, "mode": getattr(settings, "p14_ai_mode", "mock")},
            "privacy_note": "仅返回聚合计数；内容分组在独立用户数 <5 时抑制；不返回用户 ID、邮箱或单条记录。"}


# ============================================================ P13 import
def import_p13_events(user: Any, body: dict | None = None) -> dict:
    """Derive stable P14 events from existing P13 submissions/attempts; idempotent by event_id."""
    from app.services.p13 import store as p13
    uid = _actor(user)
    b = body or {}
    tzname = _check_tz(b.get("tz"))
    recv = int(b.get("received_at") or _now_ms())
    events = []

    def add_ev(eid, etype, iso_ts, **kw):
        events.append({"event_id": eid, "type": etype, "occurred_at": iso_ts or recv, "tz": tzname, **kw})

    try:
        adb = p13._attempts_db()
        for att in adb.get("attempts", {}).values():
            if att.get("user_id") != uid or att.get("status") != "submitted" or not att.get("result"):
                continue
            snap = att.get("paper_snapshot") or {}
            ts = att.get("submitted_at") or att.get("updated_at") or recv
            items = att["result"].get("questions") or []
            for idx, it in enumerate(items):
                if it["status"] not in ("correct", "wrong", "partial"):
                    continue
                add_ev(f"p13:attempt:{att['attempt_id']}:{it['question_id']}", "answer", ts,
                       device_id=att.get("device_owner") or "", system_id=snap.get("system_id") or "",
                       question_type=it.get("type") or "", word=str((it.get("user_answer") if isinstance(it.get("user_answer"), str) else "") or "").strip(),
                       outcome="correct" if it["status"] == "correct" else "wrong", independent=True,
                       duration_sec=int(att.get("elapsed_sec") or 0) if idx == 0 else 0,
                       payload={"source_attempt": att["attempt_id"], "question_id": it["question_id"],
                                "partial": it["status"] == "partial", "paper_version": att.get("paper_version")})
    except Exception:
        pass
    try:
        ldb = p13._learning_db()
        for s in ldb.get("sessions", {}).values():
            if s.get("owner_id") != uid or s.get("mode") != "dialogue":
                continue
            add_ev(f"p13:speaking:{s['session_id']}", "speaking", s.get("updated_at") or s.get("created_at") or recv,
                   device_id="", scenario=s.get("scenario_id") or "", payload={"session_id": s["session_id"], "mode": "dialogue"})
    except Exception:
        pass
    try:
        for pkey, d in (p13._writing_db().get("drafts") or {}).items():
            if not str(pkey).startswith(uid + "|"):
                continue
            for v in d.get("versions") or []:
                if v.get("revision") == 1:
                    add_ev(f"p13:writing:draft:{pkey}:r1", "writing", v.get("created_at") or recv,
                           device_id=v.get("device_id") or "", payload={"prompt_id": d.get("prompt_id"), "source": "p13_draft"})
        for s in (p13._writing_db().get("submissions") or {}).values():
            if s.get("owner_id") != uid:
                continue
            add_ev(f"p13:writing:sub:{s['submission_id']}", "writing", s.get("created_at") or recv,
                   device_id=s.get("device_id") or "", payload={"prompt_id": s.get("prompt_id"), "submission_id": s["submission_id"]})
    except Exception:
        pass
    if not events:
        return {"inserted": 0, "duplicate": 0, "skipped": 0, "results": [], "note": "P13 中没有该账号可导入的已提交记录。"}
    res = ingest_events(user, {"events": events}, received_ms=recv)
    return {"inserted": res["counts"].get("inserted", 0), "duplicate": res["counts"].get("duplicate", 0),
            "invalid": res["counts"].get("invalid", 0), "results": res["results"], "data_version": res["data_version"]}


# ============================================================ FSRS simulation state (never touches real review tables)
def _fsrs_db() -> dict:
    db = _json_read("fsrs.json", {"cards": {}, "logs": {}})
    db.setdefault("cards", {})
    db.setdefault("logs", {})
    return db


def fsrs_get(user: Any, card_id: str) -> dict:
    uid = _actor(user)
    card = (_fsrs_db()["cards"].get(uid) or {}).get(card_id)
    return {"card_id": card_id, "model": fsrs.MODEL_ID, "state": copy.deepcopy(card),
            "prediction": fsrs.predict(card), "note": "P14 模拟卡状态仅存于 p14_data/fsrs.json，不写入真实 FSRS 复习表。"}


def fsrs_review(user: Any, body: dict) -> dict:
    uid = _actor(user)
    card_id = str(body.get("card_id") or "").strip()
    if not card_id or len(card_id) > 120:
        raise biz(42283, "需要 card_id。")
    try:
        rating = int(body.get("rating"))
    except Exception as exc:
        raise biz(42283, "rating 必须为 1–4") from exc
    now_ms = int(body.get("now_ms") or _now_ms())
    with _LOCK:
        db = _fsrs_db()
        state = (db["cards"].get(uid) or {}).get(card_id)
        try:
            result = fsrs.schedule(state, rating, now_ms)
        except fsrs.SchedulerError as exc:
            raise biz(42283, str(exc)) from exc
        db["cards"].setdefault(uid, {})[card_id] = copy.deepcopy(result["state_after"])
        log = {"log_id": _uid("fsrslog"), "card_id": card_id, "rating": rating, "now_ms": now_ms, **result}
        db["logs"].setdefault(uid, []).append(log)
        _json_write("fsrs.json", db)
    return {"log_id": log["log_id"], **{k: v for k, v in log.items() if k != "log_id"}}


def fsrs_undo(user: Any, body: dict | None = None) -> dict:
    uid = _actor(user)
    card_id = str((body or {}).get("card_id") or "").strip()
    with _LOCK:
        db = _fsrs_db()
        logs = db["logs"].setdefault(uid, [])
        idx = None
        for i in range(len(logs) - 1, -1, -1):
            if not card_id or logs[i]["card_id"] == card_id:
                idx = i
                break
        if idx is None:
            raise biz(40483, "没有可撤销的模拟复习记录。", 404)
        log = logs.pop(idx)
        if log.get("state_before") is None:
            (db["cards"].get(uid) or {}).pop(log["card_id"], None)
        else:
            db["cards"].setdefault(uid, {})[log["card_id"]] = log["state_before"]
        _json_write("fsrs.json", db)
    return {"undone": True, "log_id": log["log_id"], "card_id": log["card_id"],
            "restored_state": copy.deepcopy(log.get("state_before"))}


def fsrs_history(user: Any, card_id: str = "") -> list[dict]:
    uid = _actor(user)
    logs = _fsrs_db()["logs"].get(uid) or []
    if card_id:
        logs = [x for x in logs if x["card_id"] == card_id]
    return copy.deepcopy(logs[-100:])