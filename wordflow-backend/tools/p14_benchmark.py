"""P14 performance benchmark: 10k and 100k synthetic events in a throwaway SQLite store."""
from __future__ import annotations

import json
import os
import platform
import shutil
import statistics
import sys
import tempfile
import time
from datetime import datetime, timedelta, timezone
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT))

from app.core.config import settings  # noqa: E402
from app.services.p14 import fsrs, store  # noqa: E402


def run(size: int) -> dict:
    tmp = Path(tempfile.mkdtemp(prefix=f"wf_p14_bench_{size}_"))
    old = settings.p14_data_dir
    settings.p14_data_dir = str(tmp)
    try:
        base = int(datetime(2026, 1, 1, 8, 0, tzinfo=timezone.utc).timestamp() * 1000)
        rows = []
        for i in range(size):
            day = i % 365
            ms = base + day * store.DAY_MS + (i % 600) * 1000
            ok = i % 5 != 0
            rows.append((
                f"bench-{size}-{i}", "bench-user", f"dev-{i % 3}", "answer",
                ms, ms, ms, "UTC", (datetime(2026, 1, 1, tzinfo=timezone.utc) + timedelta(days=day)).date().isoformat(),
                "vocab", f"word{i % 500}", "cet4", "CET4", "single_choice", "", "v1",
                "correct" if ok else "wrong", 1 if ok else 0, 0, 0, 20, 0, None, None, None,
                json.dumps({"question_id": f"q{i % 2000}"}), "bench", 0, None, 0, ms, ms,
            ))
        t0 = time.perf_counter()
        with store._sql() as conn:
            conn.executemany(
                "INSERT OR IGNORE INTO events(event_id,user_id,device_id,type,occurred_at,occurred_at_reported,received_at,tz,local_date,"
                "topic,word,book_id,system_id,question_type,scenario,content_version,outcome,independent,hinted,phase,duration_sec,quality,"
                "due_at,stability,difficulty,payload,source,revoked,revoke_of,clock_skew_clamped,created_at,updated_at) "
                "VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)", rows)
        ingest_s = time.perf_counter() - t0
        db_bytes = (tmp / "events.sqlite").stat().st_size
        db_size_after_insert = db_bytes
        timings = []
        result_counts = {}
        for _ in range(3):
            store.cache_clear({"id": "bench-user", "role": "student"})
            t = time.perf_counter()
            out = store.stats_overview({"id": "bench-user", "role": "student"},
                                       {"range": "30d", "tz": "Asia/Shanghai", "as_of": "2026-12-31", "nocache": True})
            timings.append((time.perf_counter() - t) * 1000)
            result_counts = out["summary"] | {"by_type": out["by_type"]}
        t = time.perf_counter()
        rec = store.reconcile({"id": "bench-user", "role": "student"},
                              {"range": "30d", "tz": "Asia/Shanghai", "as_of": "2026-12-31"})
        reconcile_ms = (time.perf_counter() - t) * 1000
        t = time.perf_counter()
        store.stats_overview({"id": "bench-user", "role": "student"},
                             {"range": "30d", "tz": "Asia/Shanghai", "as_of": "2026-12-31"})
        store.stats_overview({"id": "bench-user", "role": "student"},
                             {"range": "30d", "tz": "Asia/Shanghai", "as_of": "2026-12-31"})
        cache_ms = (time.perf_counter() - t) * 1000
        return {"events": size, "insert_seconds_incl_batch": round(ingest_s, 3),
                "db_size_bytes_after_insert": db_size_after_insert, "query_30d_ms_runs": [round(x, 2) for x in timings],
                "query_30d_ms_median": round(statistics.median(timings), 2), "reconcile_ms": round(reconcile_ms, 2),
                "reconcile_match": rec["match"], "two_cached_overviews_ms": round(cache_ms, 2),
                "summary_30d": {k: result_counts.get(k) for k in ("valid_answers", "independent_correct", "wrong", "duration_sec")}}
    finally:
        settings.p14_data_dir = old
        shutil.rmtree(tmp, ignore_errors=True)


def main():
    sizes = [10_000, 100_000]
    if len(sys.argv) > 1 and sys.argv[1] == "--quick":
        sizes = [10_000]
    out = {"environment": {"os": platform.platform(), "python": platform.python_version(), "cpu_count": os.cpu_count(),
                           "sqlite": __import__("sqlite3").sqlite_version},
           "storage": "throwaway SQLite per size; indexes user_id+local_date/time/type; Python reducer after indexed SELECT",
           "fsrs_model": fsrs.MODEL_ID, "runs": []}
    for s in sizes:
        t0 = time.perf_counter()
        out["runs"].append(run(s))
        print(f"benchmark {s}: {out['runs'][-1]}")
    out["total_seconds"] = round(time.perf_counter() - t0, 2)
    dest = Path(sys.argv[2]) if len(sys.argv) > 2 else ROOT.parent / "docs" / "development" / "P14" / "performance.json"
    dest.parent.mkdir(parents=True, exist_ok=True)
    dest.write_text(json.dumps(out, ensure_ascii=False, indent=2), encoding="utf-8")
    print(f"saved {dest}")


if __name__ == "__main__":
    main()