"""P15 隔离端到端验收：生产配置门禁、显式环境部署、API 安全链路、重启恢复、备份恢复对账。

仅使用临时 SQLite 与临时数据目录、假的 JWT/CLIENT_TOKEN、空 LLM key、mock AI；
不连接 .env 中的 CloudBase/真实模型，不输出任何密钥值。
"""
from __future__ import annotations

import base64
import hashlib
import hmac
import json
import os
import shutil
import signal
import socket
import sqlite3
import subprocess
import sys
import time
from datetime import datetime, timezone
from pathlib import Path

import httpx

ROOT = Path(__file__).resolve().parents[2]
BACKEND = ROOT / "wordflow-backend"
OUT = ROOT / "docs" / "acceptance" / "P15"
QA = BACKEND / "_p15_e2e"
PORT = 8035
BASE = f"http://127.0.0.1:{PORT}"
PYTHON = BACKEND / ".venv" / "Scripts" / "python.exe"
CLIENT_TOKEN = "p15-qa-client-token-not-a-real-secret-0123456789"
JWT_SECRET = "p15-qa-jwt-secret-not-a-real-secret-0123456789abcdef"
PASSWORD = "P15!QaSecure#2026"
DEVICE = {"device_id": "p15-device-a", "device_name": "p15-qa", "platform": "windows", "app_version": "1.7.2"}


def free_port() -> int:
    s = socket.socket()
    s.bind(("127.0.0.1", 0))
    p = s.getsockname()[1]
    s.close()
    return p


def base_env(extra: dict | None = None) -> dict:
    env = os.environ.copy()
    # 显式覆盖所有可能落到真实云服务/真实模型的配置。
    env.update({
        "APP_ENV": "production",
        "DATABASE_URL": "sqlite:///./_p15_e2e/wordflow.db",
        "JWT_SECRET": JWT_SECRET,
        "CLIENT_TOKEN": CLIENT_TOKEN,
        "CLIENT_TOKEN_REQUIRED": "true",
        "CORS_ALLOWED_ORIGINS": "http://127.0.0.1:4173",
        "MAX_REQUEST_BODY_BYTES": "65536",
        "RATE_LIMIT_ENABLED": "true",
        "RATE_LIMIT_PER_MINUTE": "6000",
        "AUTH_RATE_LIMIT_PER_MINUTE": "600",
        "P13_DATA_DIR": "./_p15_e2e/data/p13",
        "P14_DATA_DIR": "./_p15_e2e/data/p14",
        "P12_DATA_DIR": "./_p15_e2e/data/p12",
        "P13_IMPORT_MAX_BYTES": "1024",
        "P13_AI_MODE": "mock",
        "P14_AI_MODE": "mock",
        "LLM_API_KEY": "",
        "CLOUDBASE_API_KEY": "",
        "CLOUDBASE_ENV_ID": "",
        "LLM_WINDOWS_KEY": "false",
        "SCENE_IMAGE_GENERATE_FREE": "false",
    })
    if extra:
        env.update(extra)
    return env


def start_server(log_path: Path, env: dict, port: int) -> subprocess.Popen:
    log = log_path.open("ab")
    proc = subprocess.Popen(
        [str(PYTHON), "-m", "uvicorn", "app.main:app", "--host", "127.0.0.1", "--port", str(port), "--log-level", "info"],
        cwd=str(BACKEND), env=env, stdout=log, stderr=subprocess.STDOUT,
    )
    deadline = time.time() + 45
    while time.time() < deadline:
        if proc.poll() is not None:
            raise RuntimeError(f"server exited early code={proc.returncode}, log={log_path}")
        try:
            r = httpx.get(f"http://127.0.0.1:{port}/api/v1/health", timeout=1.5)
            if r.status_code == 200:
                return proc
        except Exception:
            pass
        time.sleep(0.3)
    proc.terminate()
    raise RuntimeError("server readiness timeout")


def stop_server(proc: subprocess.Popen) -> None:
    if proc.poll() is None:
        proc.terminate()
        try:
            proc.wait(timeout=8)
        except subprocess.TimeoutExpired:
            proc.kill()
            proc.wait(timeout=5)


def write_result(results: list, item_id: str, title: str, status: str, detail: str) -> None:
    results.append({"id": item_id, "title": title, "status": status, "detail": detail})
    print(f"[{status}] {item_id} {title}: {detail}")


def b64(data: bytes) -> str:
    return base64.urlsafe_b64encode(data).rstrip(b"=").decode()


def make_expired_access(access: str) -> str:
    h, p, _ = access.split(".")
    claims = json.loads(base64.urlsafe_b64decode(p + "=" * (-len(p) % 4)))
    claims["exp"] = int(time.time()) - 60
    payload = b64(json.dumps(claims, separators=(",", ":"), sort_keys=True).encode())
    sig = b64(hmac.new(JWT_SECRET.encode(), f"{h}.{payload}".encode(), hashlib.sha256).digest())
    return f"{h}.{payload}.{sig}"


def main() -> int:
    OUT.mkdir(parents=True, exist_ok=True)
    if QA.exists():
        shutil.rmtree(QA)
    QA.mkdir(parents=True)
    results = []
    log_path = OUT / "p15-isolated-server.log"
    if log_path.exists():
        log_path.unlink()
    env = base_env()

    # ---------- 生产配置门禁：缺密钥/占位/通配 CORS 必须拒绝启动 ----------
    bad_cases = {
        "placeholder_jwt": {"JWT_SECRET": "wordflow-dev-only-secret-change-me"},
        "missing_client_token": {"CLIENT_TOKEN": "", "CLIENT_TOKEN_REQUIRED": "false"},
        "wildcard_cors": {"CORS_ALLOWED_ORIGINS": "*"},
    }
    gate_results = {}
    for name, over in bad_cases.items():
        e = base_env({**over, "DATABASE_URL": "sqlite:///./_p15_e2e/gate.db"})
        p = subprocess.run(
            [str(PYTHON), "-c", "from fastapi.testclient import TestClient; from app.main import app\nwith TestClient(app): pass"],
            cwd=str(BACKEND), env=e, capture_output=True, text=True, timeout=40,
        )
        gate_results[name] = {"exit": p.returncode, "rejected": p.returncode != 0}
    write_result(results, "P15-GATE", "生产配置缺密钥/弱配置拒绝启动",
                 "PASS" if all(v["rejected"] for v in gate_results.values()) else "FAIL",
                 json.dumps(gate_results, ensure_ascii=False))

    proc = start_server(log_path, env, PORT)
    client = httpx.Client(base_url=BASE, timeout=20, headers={"X-Client-Token": CLIENT_TOKEN})
    try:
        # 基础响应头、docs 隐藏、health 收敛
        r = client.get("/api/v1/health")
        h = r.json()["data"]
        docs = client.get("/docs")
        openapi = client.get("/openapi.json")
        write_result(results, "P15-12", "生产 docs 隐藏/health 不泄露内部配置/安全头",
                     "PASS" if (r.status_code == 200 and docs.status_code == 404 and openapi.status_code == 404
                                and "llm_model" not in h and "data_backend" not in h
                                and r.headers.get("x-content-type-options") == "nosniff"
                                and r.headers.get("x-frame-options") == "DENY") else "FAIL",
                     f"health_keys={sorted(h.keys())} docs={docs.status_code} openapi={openapi.status_code}")

        # P15-01 注册/登录/登出/刷新
        name_a = "p15_a_" + uuid_hex()
        name_b = "p15_b_" + uuid_hex()
        reg_a = client.post("/api/v1/auth/register", json={"username": name_a, "password": PASSWORD, "device": DEVICE}).json()["data"]
        reg_b = client.post("/api/v1/auth/register", json={"username": name_b, "password": PASSWORD, "device": DEVICE}).json()["data"]
        ha = {"Authorization": f"Bearer {reg_a['access_token']}"}
        hb = {"Authorization": f"Bearer {reg_b['access_token']}"}
        me_ok = client.get("/api/v1/auth/me", headers=ha).status_code == 200
        logout = client.post("/api/v1/auth/logout", headers=ha, json={"all_devices": False})
        me_after = client.get("/api/v1/auth/me", headers=ha).status_code
        login1 = client.post("/api/v1/auth/login", json={"username": name_a, "password": PASSWORD, "device": DEVICE}).json()["data"]
        rot = client.post("/api/v1/auth/refresh", json={"refresh_token": login1["refresh_token"], "device": {"device_id": "p15-device-a"}})
        replay = client.post("/api/v1/auth/refresh", json={"refresh_token": login1["refresh_token"], "device": {"device_id": "p15-device-a"}})
        rot_me = client.get("/api/v1/auth/me", headers={"Authorization": f"Bearer {rot.json()['data']['access_token']}"}).status_code if rot.status_code == 200 else -1
        write_result(results, "P15-01", "注册/登录/登出/刷新令牌轮换与重放撤销",
                     "PASS" if (me_ok and logout.status_code == 200 and me_after == 401 and rot.status_code == 200
                                and replay.status_code == 401 and rot_me == 401) else "FAIL",
                     f"me={me_ok} logout={logout.status_code} after_logout={me_after} rotate={rot.status_code} replay={replay.status_code} rotated_after_reuse={rot_me}")
        # 重新登录 A 供后续用例
        login_a = client.post("/api/v1/auth/login", json={"username": name_a, "password": PASSWORD, "device": DEVICE}).json()["data"]
        ha = {"Authorization": f"Bearer {login_a['access_token']}"}

        # P15-02 A/B 隔离 + 缓存删除/恢复 + 乱序重复事件幂等
        paper_a = client.post("/api/v1/p13/papers", headers=ha, json={"visibility": "private", "content": qa_paper("P15 Private A")}).json()["data"]
        b_get_paper = client.get(f"/api/v1/p13/papers/{paper_a['id']}", headers=hb)
        b_list = client.get("/api/v1/p13/papers", headers=hb).json()["data"]
        evs = [
            {"event_id": "p15-e1", "type": "answer", "occurred_at": "2026-12-20T09:00:00Z", "tz": "UTC", "device_id": "p15-device-a", "outcome": "correct", "independent": True, "word": "wind", "topic": "vocab", "duration_sec": 30},
            {"event_id": "p15-e2", "type": "answer", "occurred_at": "2026-12-20T09:01:00Z", "tz": "UTC", "device_id": "p15-device-a", "outcome": "wrong", "independent": True, "word": "rain", "topic": "vocab", "duration_sec": 30},
        ]
        ev1 = client.post("/api/v1/p14/events", headers=ha, json={"events": list(reversed(evs)) + [evs[0]]}).json()["data"]
        ov_a = client.get("/api/v1/p14/stats/overview?range=30d&tz=UTC&as_of=2026-12-20", headers=ha).json()["data"]
        ov_b0 = client.get("/api/v1/p14/stats/overview?range=30d&tz=UTC&as_of=2026-12-20", headers=hb).json()["data"]
        del_cache = client.delete("/api/v1/p14/cache", headers=ha)
        ov_a2 = client.get("/api/v1/p14/stats/overview?range=30d&tz=UTC&as_of=2026-12-20", headers=ha).json()["data"]
        b_events = client.get("/api/v1/p14/events", headers=hb).json()["data"].get("items", [])
        rec = client.get("/api/v1/p14/reconcile?range=30d&tz=UTC&as_of=2026-12-20", headers=ha).json()["data"]
        ok2 = (b_get_paper.status_code in (403, 404) and paper_a["id"] not in [x["id"] for x in b_list]
               and ev1["counts"].get("inserted") == 2 and ev1["counts"].get("duplicate") == 1
               and ov_a["summary"]["valid_answers"] == 2 and ov_b0["empty"] is True
               and del_cache.status_code == 200 and ov_a2["summary"]["valid_answers"] == 2
               and not b_events and rec["match"] is True)
        write_result(results, "P15-02", "A/B 数据隔离、缓存重建、乱序/重复事件幂等",
                     "PASS" if ok2 else "FAIL",
                     f"b_paper={b_get_paper.status_code} a_events={ov_a['summary']['valid_answers']} b_empty={ov_b0['empty']} dup={ev1['counts'].get('duplicate')} reconcile={rec['match']}")

        # P15-07 并发重复同步：同一 event_id 四线程同时提交，仅插入一次
        from concurrent.futures import ThreadPoolExecutor
        conc_event = {"event_id": "p15-concurrent-1", "type": "answer", "occurred_at": "2026-12-20T09:05:00Z", "tz": "UTC",
                      "device_id": "p15-device-a", "outcome": "correct", "independent": True, "word": "wind", "topic": "vocab", "duration_sec": 20}
        def post_conc(_):
            rr = httpx.post(f"{BASE}/api/v1/p14/events", headers={"X-Client-Token": CLIENT_TOKEN, "Authorization": f"Bearer {login_a['access_token']}"},
                            json={"events": [conc_event]}, timeout=20)
            return rr.status_code, rr.json()
        with ThreadPoolExecutor(max_workers=4) as ex:
            conc = list(ex.map(post_conc, range(4)))
        inserted = sum(x[1].get("data", {}).get("counts", {}).get("inserted", 0) for x in conc if x[0] == 200)
        duplicates = sum(x[1].get("data", {}).get("counts", {}).get("duplicate", 0) for x in conc if x[0] == 200)
        ok7 = all(x[0] == 200 for x in conc) and inserted == 1 and duplicates == 3
        write_result(results, "P15-07", "并发/重复/乱序同步幂等（4 线程同 event_id 仅插入 1 次；冲突 409 由 P13/P14 自动化测试覆盖）",
                     "PASS" if ok7 else "FAIL", f"http={[x[0] for x in conc]} inserted={inserted} duplicate={duplicates}")

# P15-03 学生访问管理 API 拒绝
        s13 = client.get("/api/v1/p13/admin/papers", headers=ha).status_code
        s14 = client.get("/api/v1/p14/admin/analytics", headers=ha).status_code
        write_result(results, "P15-03", "学生访问 P13/P14 管理 API 被拒绝", "PASS" if s13 == 403 and s14 == 403 else "FAIL", f"p13={s13} p14={s14}")

        # P15-04 编辑/管理员提交公开试卷后不能审核自己的内容（角色门禁 + 自审检查）
        ed_name = "p15_ed_" + uuid_hex()
        ed = client.post("/api/v1/auth/register", json={"username": ed_name, "password": PASSWORD, "device": {**DEVICE, "device_id": "p15-ed"}}).json()["data"]
        rv_name = "p15_rv_" + uuid_hex()
        rv = client.post("/api/v1/auth/register", json={"username": rv_name, "password": PASSWORD, "device": {**DEVICE, "device_id": "p15-rv"}}).json()["data"]
        with sqlite3.connect(QA / "wordflow.db") as conn:
            conn.execute("update users set role='content_editor' where id=?", (ed["user"]["id"],))
            conn.execute("update users set role='admin' where id=?", (rv["user"]["id"],))
            conn.commit()
        hed = {"Authorization": f"Bearer {ed['access_token']}"}
        hrv = {"Authorization": f"Bearer {rv['access_token']}"}
        ed_title = "P15 Editor Self Paper"
        ed_pub = {"title": ed_title, "system_id": "CET4", "duration_min": 20, "source_type": "ORIGINAL_MOCK",
                  "license_status": "SELF_AUTHORED", "source_note": "P15 QA original editor", "authorization_note": "", "sections": qa_paper()["sections"]}
        ep = client.post("/api/v1/p13/papers", headers=hed, json={"visibility": "public", "content": ed_pub})
        esubmit = client.post(f"/api/v1/p13/papers/{ep.json()['data']['id']}/submit", headers=hed) if ep.status_code == 200 else None
        ed_self_review = client.post(f"/api/v1/p13/papers/{ep.json()['data']['id']}/review", headers=hed, json={"decision": "approve"}) if ep.status_code == 200 else None
        pub = {"title": "P15 Reviewer Self Paper", "system_id": "CET4", "duration_min": 20, "source_type": "ORIGINAL_MOCK",
               "license_status": "SELF_AUTHORED", "source_note": "P15 QA original admin", "authorization_note": "", "sections": qa_paper()["sections"]}
        pp = client.post("/api/v1/p13/papers", headers=hrv, json={"visibility": "public", "content": pub})
        submit = client.post(f"/api/v1/p13/papers/{pp.json()['data']['id']}/submit", headers=hrv) if pp.status_code == 200 else None
        self_review = client.post(f"/api/v1/p13/papers/{pp.json()['data']['id']}/review", headers=hrv, json={"decision": "approve"}) if pp.status_code == 200 else None
        ok4 = (ep.status_code == 200 and esubmit.status_code == 200 and ed_self_review.status_code == 403
               and pp.status_code == 200 and submit.status_code == 200 and self_review.status_code == 403 and self_review.json()["code"] == 40316)
        write_result(results, "P15-04", "编辑/管理员不能审核自己提交的内容（角色门禁+自审 40316）",
                     "PASS" if ok4 else "FAIL",
                     f"editor_create={ep.status_code} submit={getattr(esubmit,'status_code',None)} editor_review={getattr(ed_self_review,'status_code',None)}; admin_create={pp.status_code} admin_self_review={getattr(self_review,'status_code',None)} code={getattr(self_review,'json',lambda:{})().get('code') if self_review else None}")

        # P15-05 过期 access token 与跨设备撤销
        expired = make_expired_access(login_a["access_token"])
        exp_status = client.get("/api/v1/auth/me", headers={"Authorization": f"Bearer {expired}"}).status_code
        dev2 = client.post("/api/v1/auth/login", json={"username": name_a, "password": PASSWORD, "device": {**DEVICE, "device_id": "p15-device-b"}}).json()["data"]
        hb2 = {"Authorization": f"Bearer {dev2['access_token']}"}
        before = client.get("/api/v1/auth/me", headers=hb2).status_code
        out_all = client.post("/api/v1/auth/logout", headers=ha, json={"all_devices": True})
        after = client.get("/api/v1/auth/me", headers=hb2).status_code
        write_result(results, "P15-05", "过期 access token 拒绝、跨设备全会话撤销",
                     "PASS" if exp_status == 401 and before == 200 and out_all.status_code == 200 and after == 401 else "FAIL",
                     f"expired={exp_status} device2_before={before} logout_all={out_all.status_code} device2_after={after}")
        login_a = client.post("/api/v1/auth/login", json={"username": name_a, "password": PASSWORD, "device": DEVICE}).json()["data"]
        ha = {"Authorization": f"Bearer {login_a['access_token']}"}

        # P15-06 恶意超大导入与路径穿越文件名
        before_count = len(client.get("/api/v1/p13/papers", headers=ha).json()["data"])
        def preview(name: str, raw: bytes):
            return client.post("/api/v1/p13/imports/preview", headers=ha,
                               data={"system_id": "CET4", "year": "2026", "title": "P15 Malicious", "duration_min": "20"},
                               files={"file": (name, raw, "application/octet-stream")})
        big_store = preview("huge.json", b"x" * 2000)
        big_body = preview("huge-body.json", b"x" * 70000)
        trav_raw = json.dumps({"title": "P15 Traversal Original", "sections": [{"title": "R", "questions": [
            {"id": "q1", "type": "single_choice", "stem": "Wind power is?", "options": [{"key": "A", "text": "Renewable"}, {"key": "B", "text": "Fossil"}],
             "correct_answer": "A", "score": 2, "knowledge_point": "reading.detail", "difficulty": 1, "explanation": "Stated in text."}]}]}).encode()
        trav = preview("../../p15_evil.json", trav_raw)
        after_count = len(client.get("/api/v1/p13/papers", headers=ha).json()["data"])
        evil_exists = any(BACKEND.glob("p15_evil*")) or (QA / "p15_evil.json").exists()
        ok6 = big_store.status_code == 413 and big_body.status_code == 413 and after_count == before_count and not evil_exists
        write_result(results, "P15-06", "超大导入/超限请求体拒绝且不落半套题、文件名不当路径使用",
                     "PASS" if ok6 else "FAIL",
                     f"import_oversize={big_store.status_code} body_oversize={big_body.status_code} papers={before_count}->{after_count} traversal_preview={trav.status_code} evil_file={evil_exists}")

        # P15-09 AI：空 LLM key + mock 模式可用且不产生付费调用；真实模式无授权由自动化测试覆盖
        wdrafts = client.get("/api/v1/p13/writing/prompts", headers=ha)
        prompt_id = wdrafts.json()["data"][0]["id"] if wdrafts.status_code == 200 else None
        sub = client.post("/api/v1/p13/writing/submissions", headers=ha, json={"prompt_id": prompt_id, "content": "Wind power is renewable. It changes with weather."}) if prompt_id else None
        fb = sub.json().get("data", {}) if sub is not None and sub.status_code == 200 else {}
        write_result(results, "P15-10", "AI 无真实 key 时仅走本地 mock/降级，不发出付费请求",
                     "PASS" if (sub is not None and sub.status_code == 200 and fb.get("content") == "Wind power is renewable. It changes with weather."
                                and fb.get("feedbacks") and fb["feedbacks"][0].get("source") == "mock") else "FAIL",
                     f"llm_key_present=False p13_ai_mode=mock feedback_source={fb.get('feedbacks',[{}])[0].get('source') if fb.get('feedbacks') else None}; timeout/429/无效结构测试见 pytest")

        # 保存关键指标到文件供 DR/报告
        pre_metrics = {
            "user_a": reg_a["user"]["id"], "user_b": reg_b["user"]["id"],
            "paper_a": paper_a["id"], "a_valid_answers": ov_a["summary"]["valid_answers"],
            "papers_a": after_count,
        }
        (QA / "pre_metrics.json").write_text(json.dumps(pre_metrics), encoding="utf-8")
    finally:
        client.close()
        stop_server(proc)

    # ---------- 服务器断开/重启恢复（P15-08） ----------
    down = False
    try:
        httpx.get(f"{BASE}/api/v1/health", timeout=1)
    except Exception:
        down = True
    proc = start_server(log_path, env, PORT)
    c2 = httpx.Client(base_url=BASE, timeout=20, headers={"X-Client-Token": CLIENT_TOKEN})
    try:
        login_a = c2.post("/api/v1/auth/login", json={"username": name_a, "password": PASSWORD, "device": DEVICE})
        ha = {"Authorization": f"Bearer {login_a.json()['data']['access_token']}"} if login_a.status_code == 200 else {}
        ov_after = c2.get("/api/v1/p14/stats/overview?range=30d&tz=UTC&as_of=2026-12-20", headers=ha) if ha else None
        ok8 = down and login_a.status_code == 200 and ov_after is not None and ov_after.status_code == 200 and ov_after.json()["data"]["summary"]["valid_answers"] == 3
        write_result(results, "P15-09", "服务进程断开后重启，登录与已有学习数据恢复（数据库依赖超时未在真实 PG/云环境验证）",
                     "PASS" if ok8 else "FAIL",
                     f"observed_down={down} relogin={login_a.status_code} overview_after_restart={ov_after.status_code if ov_after is not None else None}")
    finally:
        c2.close()
        stop_server(proc)

    # ---------- P15-15 隔离备份/恢复/对账 ----------
    backup_dir = OUT / "dr" / "backup"
    restore_dir = OUT / "dr" / "restore"
    for d in (backup_dir, restore_dir):
        if d.exists():
            shutil.rmtree(d)
    dr_script = BACKEND / "tools" / "p15_dr.py"
    b = subprocess.run([str(PYTHON), str(dr_script), "backup", "--db", str(QA / "wordflow.db"),
                        "--data-dir", str(QA / "data" / "p13"), "--data-dir", str(QA / "data" / "p14"),
                        "--out", str(backup_dir)], capture_output=True, text=True)
    r = subprocess.run([str(PYTHON), str(dr_script), "restore", "--backup", str(backup_dir), "--target", str(restore_dir)], capture_output=True, text=True)
    manifest = json.loads((backup_dir / "manifest.json").read_text(encoding="utf-8")) if (backup_dir / "manifest.json").exists() else {}
    pre = json.loads((QA / "pre_metrics.json").read_text(encoding="utf-8"))
    rec_ok = False
    rec_detail = {}
    if r.returncode == 0:
        with sqlite3.connect(restore_dir / "db" / "wordflow.db") as conn:
            conn.row_factory = sqlite3.Row
            users = conn.execute("select count(*) from users where id in (?,?)", (pre["user_a"], pre["user_b"])).fetchone()[0]
            sess = conn.execute("select count(*) from auth_sessions").fetchone()[0]
            fk = len(conn.execute("pragma foreign_key_check").fetchall())
            idx = conn.execute("select count(*) from sqlite_master where type='index' and name not like 'sqlite_%'").fetchone()[0]
            rec_detail = {"users": users, "restored_sessions": sess, "fk": fk, "indexes": idx,
                          "manifest_indexes": manifest.get("db", {}).get("index_count")}
            rec_ok = users == 2 and sess == 0 and fk == 0 and idx == manifest.get("db", {}).get("index_count")
        # 验证 P13 私有试卷 owner 仍为 A 且数据文件恢复
        p13_json = restore_dir / "data" / "p13" / "papers.json"
        if p13_json.exists():
            papers = json.loads(p13_json.read_text(encoding="utf-8")).get("papers", {})
            rec_detail["paper_owner"] = papers.get(pre["paper_a"], {}).get("owner_id")
            rec_ok = rec_ok and rec_detail["paper_owner"] == pre["user_a"]
    write_result(results, "P15-15", "隔离副本备份→恢复→数量/主外键/索引/所有权对账（备份已脱敏会话表）",
                 "PASS" if b.returncode == 0 and r.returncode == 0 and rec_ok else "FAIL",
                 f"backup_rc={b.returncode} restore_rc={r.returncode} {json.dumps(rec_detail, ensure_ascii=False)}")

    # ---------- 用恢复副本启动并核对业务数据可用 ----------
    if rec_ok:
        renv = base_env({
            "DATABASE_URL": "sqlite:///./_p15_e2e_restored/wordflow.db",
            "P13_DATA_DIR": "./_p15_e2e_restored/data/p13",
            "P14_DATA_DIR": "./_p15_e2e_restored/data/p14",
        })
        restored_run = BACKEND / "_p15_e2e_restored"
        if restored_run.exists():
            shutil.rmtree(restored_run)
        (restored_run / "db").mkdir(parents=True)
        shutil.copy2(restore_dir / "db" / "wordflow.db", restored_run / "wordflow.db")
        if (restore_dir / "data").exists():
            shutil.copytree(restore_dir / "data", restored_run / "data")
        rp = start_server(log_path, renv, PORT)
        c3 = httpx.Client(base_url=BASE, timeout=20, headers={"X-Client-Token": CLIENT_TOKEN})
        try:
            lr = c3.post("/api/v1/auth/login", json={"username": name_a, "password": PASSWORD, "device": DEVICE})
            h3 = {"Authorization": f"Bearer {lr.json()['data']['access_token']}"} if lr.status_code == 200 else {}
            ov3 = c3.get("/api/v1/p14/stats/overview?range=30d&tz=UTC&as_of=2026-12-20", headers=h3)
            papers3 = c3.get("/api/v1/p13/papers", headers=h3)
            ok_restored = lr.status_code == 200 and ov3.status_code == 200 and ov3.json()["data"]["summary"]["valid_answers"] == 3 and any(p["id"] == pre["paper_a"] for p in papers3.json()["data"])
            write_result(results, "P15-RESTORE-USE", "使用恢复副本启动后可登录并读取原 P13/P14 数据",
                         "PASS" if ok_restored else "FAIL",
                         f"login={lr.status_code} overview={ov3.status_code} paper_visible={papers3.status_code}")
        finally:
            c3.close()
            stop_server(rp)
            shutil.rmtree(restored_run, ignore_errors=True)

    # ---------- 日志敏感信息扫描 ----------
    log_text = log_path.read_text(encoding="utf-8", errors="ignore") if log_path.exists() else ""
    leaks = {"password": PASSWORD in log_text, "client_token": CLIENT_TOKEN in log_text, "jwt_secret": JWT_SECRET in log_text}
    write_result(results, "P15-LOG", "隔离服务日志不含测试密码/客户端令牌/JWT 密钥",
                 "PASS" if not any(leaks.values()) else "FAIL", json.dumps(leaks))

    (OUT / "e2e-api-results.json").write_text(json.dumps({
        "generated_at": datetime.now(timezone.utc).isoformat(),
        "environment": "isolated production-mode SQLite + temporary data + fake secrets + mock AI",
        "results": results,
    }, ensure_ascii=False, indent=2), encoding="utf-8")
    failed = [x for x in results if x["status"] != "PASS"]
    print(f"SUMMARY total={len(results)} pass={len(results)-len(failed)} fail={len(failed)}")
    return 1 if failed else 0


def uuid_hex() -> str:
    import uuid
    return uuid.uuid4().hex[:8]


def qa_paper(title: str = "P15 Original") -> dict:
    return {"title": title, "system_id": "CET4", "duration_min": 20, "sections": [{"type": "READING", "title": "Reading Part", "questions": [
        {"id": "q1", "type": "single_choice", "stem": "What is wind power?", "options": [{"key": "A", "text": "Renewable energy"}, {"key": "B", "text": "Coal"}],
         "correct_answer": "A", "score": 2.0, "answer_status": "verified", "explanation_status": "verified", "knowledge_point": "reading.detail", "difficulty": 1, "explanation": "Original P15 fixture."},
        {"id": "q2", "type": "single_choice", "stem": "Does wind supply vary?", "options": [{"key": "A", "text": "Never"}, {"key": "B", "text": "With weather"}],
         "correct_answer": "B", "score": 2.0, "answer_status": "verified", "explanation_status": "verified", "knowledge_point": "reading.detail", "difficulty": 1, "explanation": "Original P15 fixture."},
    ]}]}


if __name__ == "__main__":
    raise SystemExit(main())