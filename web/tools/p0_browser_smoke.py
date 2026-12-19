"""Local-only, disposable database WordFlow P0 real-browser acceptance.

Run with Playwright available and the backend + Vite on loopback with an empty
disposable DB. The operator command uses that same backend environment.
"""
import json
import os
from pathlib import Path
import secrets
import subprocess
import sys
from urllib.error import HTTPError
from urllib.request import Request, urlopen
from playwright.sync_api import sync_playwright, expect

WEB = os.environ.get("P0_WEB_URL", "http://127.0.0.1:5173")
BACKEND = os.environ.get("P0_API_URL", "http://127.0.0.1:8001")
assert WEB.startswith("http://127.0.0.1:") and BACKEND.startswith("http://127.0.0.1:")
ROOT = Path(__file__).resolve().parents[2]
SALT = secrets.token_hex(4)
PASSWORD = secrets.token_urlsafe(18) + "aB9"
WORD = "recycle"
PHRASE = "recycle glass bottles"
NEXT_TITLE = "玻璃回收课（修订）"
ORIGINAL_TITLE = "玻璃回收课"
TARGET_DB = os.environ.get("DATABASE_URL", "")
if not TARGET_DB.startswith("sqlite:///") or "/wordflow-" not in TARGET_DB:
    raise SystemExit("Use a new explicitly disposable WordFlow SQLite file")
screens = Path(os.environ.get("P0_SCREENSHOTS", str(ROOT / "web" / "test-output")))
screens.mkdir(parents=True, exist_ok=True)


def api(path, body=None, method=None, token=None):
    headers = {"Content-Type": "application/json"}
    if token:
        headers["Authorization"] = "Bearer " + token
    try:
        with urlopen(Request(BACKEND + "/api/v1" + path,
                             data=json.dumps(body).encode() if body is not None else None,
                             headers=headers, method=method), timeout=15) as response:
            return response.status, json.load(response)
    except HTTPError as exc:
        return exc.code, json.load(exc)


def account(name, existing=False, platform="web"):
    nickname = "qa_" + name + "_" + SALT
    status, response = api("/auth/login" if existing else "/auth/register", {
        "username": nickname, "password": PASSWORD,
        "device": {"device_id": "qa-" + name + "-" + platform + "-" + SALT,
                   "device_name": "WordFlow QA", "platform": platform},
    })
    assert status == 200, (status, response)
    return nickname, response["data"]


student, student_android = account("student", platform="android")
other, other_api = account("other")
editor, editor_api = account("editor")
reviewer, reviewer_api = account("reviewer")
admin, admin_api = account("admin")
subprocess.run([os.environ.get("P0_BACKEND_PYTHON", sys.executable), "-m", "tools.bootstrap_first_admin",
                "--username", admin, "--reason", "isolated browser acceptance"],
               cwd=ROOT / "wordflow-backend", check=True, timeout=18)
_, admin_api = account("admin", True)
for raw, role in ((editor_api, "content_editor"), (reviewer_api, "reviewer")):
    assert api("/admin/users/" + raw["user"]["id"] + "/role", {"role": role, "reason": "isolated browser acceptance"},
               "PATCH", admin_api["access_token"])[0] == 200
assert api("/admin/scenes", token=student_android["access_token"])[0] == 403
payload = {"operation_id": "qa-sync-" + SALT,
           "review_logs": [{"id": "review-" + SALT, "progress_id": "progress-" + SALT, "rating": 3,
                            "state_before": 0, "stability_before": 0, "difficulty_before": 5, "elapsed_days": 0,
                            "scheduled_days": 3, "review_duration_ms": 800, "reviewed_at": 1797600000000}]}
for replayed in [False, True]:
    status, response = api("/sync/push", payload, token=student_android["access_token"])
    assert status == 200 and response["data"]["replayed"] is replayed
assert api("/sync/status", token=other_api["access_token"])[1]["data"]["counts"]["review_logs"] == 0
print("PASS isolated API: same record retries deduplicated; unrelated user has zero")

with sync_playwright() as p:
    browser = p.chromium.launch(executable_path=os.environ.get("P0_CHROMIUM", "/usr/bin/chromium"),
                                headless=True, args=["--no-sandbox", "--disable-dev-shm-usage"])
    ctx = browser.new_context(viewport={"width": 1320, "height": 900})
    page = ctx.new_page()
    page.set_default_timeout(12_000)
    page.goto(WEB + "/login")
    page.screenshot(path=screens / "01-login.png", full_page=True)

    def login(username, expected):
        page.get_by_label("用户名").fill(username)
        page.get_by_label("密码").fill(PASSWORD)
        page.get_by_role("button", name="登录 WordFlow").click()
        page.wait_for_url("**/" + expected)
        expect(page.get_by_role("heading", level=1)).to_be_visible()

    def logout():
        page.get_by_role("button", name="退出", exact=True).click()
        page.wait_for_url("**/login")

    def open_draft():
        page.get_by_role("button", name=PHRASE).click()
        expect(page.get_by_role("heading", name=PHRASE)).to_be_visible()

    def submit_and_wait():
        page.get_by_role("button", name="提交审核").click()
        expect(page.get_by_role("button", name="提交审核")).to_have_count(0)

    def approve_and_publish():
        page.get_by_role("button", name="审核通过").click()
        page.get_by_role("button", name="发布到学习端").click()
        page.get_by_role("button", name="确认操作").click()
        expect(page.get_by_role("button", name="发布到学习端")).to_have_count(0)

    login(editor, "admin")
    page.get_by_role("button", name="新建草稿").click()
    fields = {
        "词头": WORD, "固定搭配": PHRASE, "中文释义": "回收玻璃瓶",
        "场景标题": ORIGINAL_TITLE, "例句一（英）": "We recycle glass bottles to reduce waste.",
        "例句一（中）": "我们回收玻璃瓶以减少废弃物。",
        "例句二（英）": "The school will recycle glass bottles after lunch.",
        "例句二（中）": "学校会在午饭后回收玻璃瓶。", "学习提示": "recycle 在这里作及物动词。",
    }
    for label, value in fields.items():
        page.get_by_label(label, exact=True).fill(value)
    page.get_by_role("button", name="保存草稿").click()
    submit_and_wait()
    logout()

    login(student, "learn")
    page.get_by_role("navigation", name="学习导航").get_by_role("button", name="学堂").click()
    page.get_by_role("button", name="后台发布", exact=True).click()
    expect(page.get_by_text("还没有已发布的场景")).to_be_visible()
    page.get_by_role("navigation", name="学习导航").get_by_role("button", name="仪表盘").click()
    expect(page.get_by_text("累计复习", exact=True)).to_be_visible()
    page.get_by_role("navigation", name="学习导航").get_by_role("button", name="首页").click()
    page.get_by_role("navigation", name="学习导航").get_by_role("button", name="学堂").click()
    expect(page.get_by_text("819 个词头", exact=False)).to_be_visible()
    page.get_by_role("button", name="场景速练", exact=False).click()
    page.get_by_label("搜索场景").fill(WORD)
    page.get_by_label("内容来源").select_option("remote")
    expect(page.get_by_text("没有匹配的场景", exact=False)).to_be_visible()
    expect(page.get_by_role("button", name=PHRASE)).to_have_count(0)
    page.evaluate("history.pushState({}, '', '/admin');window.dispatchEvent(new PopStateEvent('popstate'))")
    expect(page.get_by_text("此处仅面向内容管理员")).to_be_visible()
    page.get_by_role("button", name="回到学习工作台").click()
    page.get_by_role("navigation", name="学习导航").get_by_role("button", name="学堂").click()
    page.get_by_role("button", name="场景速练", exact=False).click()
    page.get_by_label("搜索场景").fill("wind")
    expect(page.locator("button.lesson strong").get_by_text("strong wind", exact=True)).to_be_visible()
    expect(page.locator("button.lesson strong").get_by_text("wind the usb cable", exact=True)).to_be_visible()
    page.locator("button.lesson strong").get_by_text("wind the usb cable", exact=True).click()
    expect(page.get_by_role("img")).to_have_count(0)
    page.get_by_role("button", name="查看答案").click()
    expect(page.get_by_role("img")).to_be_visible()
    expect(page.get_by_role("link", name="原图")).to_be_visible()
    page.screenshot(path=screens / "02-learner.png", full_page=True)
    logout()

    login(reviewer, "admin")
    open_draft()
    approve_and_publish()
    page.screenshot(path=screens / "03-editorial.png", full_page=True)
    logout()

    login(editor, "admin")
    open_draft()
    page.get_by_label("场景标题", exact=True).fill(NEXT_TITLE)
    page.get_by_role("button", name="保存草稿").click()
    submit_and_wait()
    logout()
    login(reviewer, "admin")
    open_draft()
    approve_and_publish()
    page.get_by_role("button", name="回滚版本").click()
    page.get_by_label("历史版本").select_option("1")
    page.get_by_label("操作原因").fill("验收回到第一版")
    page.get_by_role("button", name="确认操作").click()
    expect(page.get_by_text("发布记录：v3", exact=False)).to_be_visible()
    assert api("/scenes?q=recycle", token=student_android["access_token"])[1]["data"]["items"][0]["content"]["scene"] == ORIGINAL_TITLE
    logout()

    login(other, "learn")
    page.get_by_role("navigation", name="学习导航").get_by_role("button", name="学堂").click()
    page.get_by_role("button", name="后台发布", exact=True).click()
    expect(page.locator(".discovery-card")).to_contain_text(ORIGINAL_TITLE)
    expect(page.locator(".discovery-card")).to_contain_text("后台已发布 · v3")
    page.screenshot(path=screens / "05-online-published-home.png", full_page=True)
    page.get_by_role("navigation", name="学习导航").get_by_role("button", name="仪表盘").click()
    expect(page.get_by_text("累计复习", exact=True)).to_be_visible()
    page.get_by_role("navigation", name="学习导航").get_by_role("button", name="学堂").click()
    page.get_by_role("button", name="场景速练", exact=False).click()
    page.get_by_label("搜索场景").fill(WORD)
    page.get_by_label("内容来源").select_option("remote")
    page.get_by_role("button", name=PHRASE).click()
    page.get_by_label("填写空缺的英文").fill(WORD)
    page.get_by_role("button", name="检查答案").click()
    page.get_by_role("button", name="进入第二个场景").click()
    page.get_by_label("填写空缺的英文").fill(PHRASE)
    page.get_by_role("button", name="检查答案").click()
    page.get_by_role("button", name="结束本次练习").click()
    expect(page.get_by_text("两轮练习已完成")).to_be_visible()
    page.set_viewport_size({"width": 390, "height": 844})
    assert page.locator("body").evaluate("(el) => el.scrollWidth <= window.innerWidth + 1")
    page.screenshot(path=screens / "04-learner-mobile.png", full_page=True)
    logout()
    login(admin, "admin")
    expect(page.get_by_role("heading", name="账号角色")).to_be_visible()
    browser.close()
print("PASS Chromium: three roles and private records, exact photo credit, independent publishing, rollback, two-stage practice")
