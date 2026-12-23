"""P15 性能基线：本机隔离 FastAPI + SQLite，固定数据集，记录 API median/P95/错误率、启动时间与 Web 产物大小。"""
from __future__ import annotations

import gzip
import hashlib
import json
import os
import platform
import shutil
import sqlite3
import subprocess
import sys
import time
import uuid
from datetime import datetime, timezone
from pathlib import Path

import httpx

ROOT = Path(__file__).resolve().parents[2]
BACKEND = ROOT / "wordflow-backend"
OUT = ROOT / "docs" / "development" / "P15"
QA = BACKEND / "_p15_perf"
PORT = 8037
BASE = f"http://127.0.0.1:{PORT}"
PYTHON = BACKEND / ".venv" / "Scripts" / "python.exe"
CLIENT_TOKEN = "p15-perf-qa-token-not-real-0123456789"
JWT_SECRET = "p15-perf-qa-jwt-secret-not-real-0123456789abcdef"
PASSWORD = "P15!PerfSecure#2026"
DEVICE = {"device_id": "p15-perf-dev", "device_name": "p15-perf", "platform": "windows", "app_version": "1.7.2"}


def percentile(sorted_vals: list[float], p: float) -> float:
    if not sorted_vals:
        return 0.0
    idx = min(len(sorted_vals) - 1, max(0, int(round((p / 100.0) * (len(sorted_vals) - 1)))))
    return round(sorted_vals[idx], 2)


def env() -> dict:
    e = os.environ.copy()
    e.update({
        "APP_ENV": "production", "DATABASE_URL": "sqlite:///./_p15_perf/wordflow.db",
        "JWT_SECRET": JWT_SECRET, "CLIENT_TOKEN": CLIENT_TOKEN, "CLIENT_TOKEN_REQUIRED": "true",
        "CORS_ALLOWED_ORIGINS": "http://127.0.0.1:4177", "RATE_LIMIT_PER_MINUTE": "6000",
        "AUTH_RATE_LIMIT_PER_MINUTE": "600", "MAX_REQUEST_BODY_BYTES": "33554432",
        "P13_DATA_DIR": "./_p15_perf/data/p13", "P14_DATA_DIR": "./_p15_perf/data/p14", "P12_DATA_DIR": "./_p15_perf/data/p12",
        "P13_AI_MODE": "mock", "P14_AI_MODE": "mock", "LLM_API_KEY": "", "CLOUDBASE_API_KEY": "", "CLOUDBASE_ENV_ID": "",
        "LLM_WINDOWS_KEY": "false", "SCENE_IMAGE_GENERATE_FREE": "false",
    })
    return e


def start(port: int) -> tuple[subprocess.Popen, float]:
    log = (OUT / "perf-server.log").open("ab")
    t0 = time.perf_counter()
    proc = subprocess.Popen([str(PYTHON), "-m", "uvicorn", "app.main:app", "--host", "127.0.0.1", "--port", str(port), "--log-level", "warning"],
                            cwd=str(BACKEND), env=env(), stdout=log, stderr=subprocess.STDOUT)
    while time.perf_counter() - t0 < 45:
        if proc.poll() is not None:
            raise RuntimeError("perf server exited")
        try:
            if httpx.get(f"http://127.0.0.1:{port}/api/v1/health", timeout=1).status_code == 200:
                return proc, round((time.perf_counter() - t0) * 1000, 1)
        except Exception:
            pass
        time.sleep(0.1)
    proc.terminate()
    raise RuntimeError("perf server timeout")


def stop(proc: subprocess.Popen) -> None:
    if proc.poll() is None:
        proc.terminate()
        try:
            proc.wait(timeout=8)
        except subprocess.TimeoutExpired:
            proc.kill()


def timed(client: httpx.Client, method: str, path: str, n: int, **kw) -> dict:
    vals = []
    errors = 0
    for _ in range(n):
        t = time.perf_counter()
        r = client.request(method, path, **kw)
        vals.append((time.perf_counter() - t) * 1000)
        if r.status_code >= 400:
            errors += 1
    vals.sort()
    return {"n": n, "median_ms": percentile(vals, 50), "p95_ms": percentile(vals, 95), "max_ms": round(vals[-1], 2),
            "error_rate": round(errors / n, 4), "mean_ms": round(sum(vals) / n, 2)}


def main() -> int:
    OUT.mkdir(parents=True, exist_ok=True)
    if QA.exists():
        shutil.rmtree(QA)
    QA.mkdir(parents=True)
    starts = []
    proc, ready_ms = start(PORT)
    starts.append(ready_ms)
    c = httpx.Client(base_url=BASE, timeout=30, headers={"X-Client-Token": CLIENT_TOKEN})
    result = {}
    try:
        name = "p15_perf_" + uuid.uuid4().hex[:8]
        reg = c.post("/api/v1/auth/register", json={"username": name, "password": PASSWORD, "device": DEVICE}).json()["data"]
        h = {"Authorization": f"Bearer {reg['access_token']}"}
        paper = {"title": "P15 Perf Original", "system_id": "CET4", "duration_min": 20, "sections": [{"type": "READING", "title": "R", "questions": [
            {"id": "q1", "type": "single_choice", "stem": "Wind power is?", "options": [{"key": "A", "text": "Renewable"}, {"key": "B", "text": "Fossil"}],
             "correct_answer": "A", "score": 2, "answer_status": "verified", "explanation_status": "verified", "knowledge_point": "reading.detail", "difficulty": 1, "explanation": "Perf fixture."}]}]}
        c.post("/api/v1/p13/papers", headers=h, json={"visibility": "private", "content": paper}).raise_for_status()
        # 固定 100 条事件（2026-12-01..2026-12-20）
        events = []
        for i in range(100):
            day = 1 + (i % 20)
            events.append({"event_id": f"perf-{i}", "type": "answer", "occurred_at": f"2026-12-{day:02d}T09:{i % 60:02d}:00Z", "tz": "UTC",
                           "device_id": "p15-perf-dev", "outcome": "correct" if i % 4 else "wrong", "independent": True,
                           "word": f"word{i % 50}", "topic": "vocab", "duration_sec": 30})
        for i in range(0, 100, 25):
            c.post("/api/v1/p14/events", headers=h, json={"events": events[i:i + 25]}).raise_for_status()
        # 预热统计缓存
        c.get("/api/v1/p14/stats/overview?range=30d&tz=UTC&as_of=2026-12-20", headers=h).raise_for_status()

        result["health"] = timed(c, "GET", "/api/v1/health", 120)
        result["p13_catalog"] = timed(c, "GET", "/api/v1/p13/catalog", 80, headers=h)
        result["p13_papers"] = timed(c, "GET", "/api/v1/p13/papers", 80, headers=h)
        result["p14_overview_cached"] = timed(c, "GET", "/api/v1/p14/stats/overview?range=30d&tz=UTC&as_of=2026-12-20", 80, headers=h)
        result["p14_reconcile"] = timed(c, "GET", "/api/v1/p14/reconcile?range=30d&tz=UTC&as_of=2026-12-20", 15, headers=h)
        result["p13_attempts_list"] = timed(c, "GET", "/api/v1/p13/attempts", 80, headers=h)
    finally:
        c.close()
        stop(proc)
    # 重启就绪时间再测两次
    for _ in range(2):
        p, ms = start(PORT)
        starts.append(ms)
        stop(p)
    result["server_ready_ms_runs"] = starts
    # Web 产物
    dist = ROOT / "web" / "dist"
    assets = []
    total = 0
    gz_total = 0
    for f in sorted(dist.rglob("*")):
        if f.is_file():
            raw = f.read_bytes()
            gz = gzip.compress(raw, compresslevel=6)
            total += len(raw)
            gz_total += len(gz)
            assets.append({"path": str(f.relative_to(dist)).replace("\\", "/"), "bytes": len(raw), "gzip_bytes": len(gz),
                           "sha256": hashlib.sha256(raw).hexdigest()})
    result["web_dist"] = {"files": assets, "total_bytes": total, "total_gzip_bytes": gz_total}
    result["environment"] = {
        "os": platform.platform(), "cpu_count": os.cpu_count(), "python": platform.python_version(),
        "sqlite": sqlite3.sqlite_version, "timestamp_utc": datetime.now(timezone.utc).isoformat(),
        "deployment": "isolated production-mode uvicorn single worker + local SQLite + temporary data; fake secrets; mock AI",
        "dataset": {"users": 1, "p14_events": 100, "p13_private_papers": 1},
        "limitations": ["本机回环网络，非真实公网/代理/PostgreSQL", "未包含 TLS 终止与 CDN", "未测 Android 冷热启动/滑动（无设备）"],
    }
    (OUT / "performance.json").write_text(json.dumps(result, ensure_ascii=False, indent=2), encoding="utf-8")
    print(json.dumps({k: v for k, v in result.items() if k != "web_dist"}, ensure_ascii=False, indent=2))
    print("web_dist_total", total, "gzip", gz_total)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())