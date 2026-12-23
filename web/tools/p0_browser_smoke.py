"""Local-only, disposable-database WordFlow P0 management-console E2E.

Covers the four-role landing matrix, the refusal page, /learn redirects, the
full editorial workflow (draft -> submit -> approve -> publish -> revise ->
rollback), stale-revision conflicts, role governance and admin-only listings.
Requires Playwright and a freshly disposable SQLite backend on loopback.
"""
import json
import os
from pathlib import Path
import secrets
import shutil
import subprocess
import sys
from urllib.error import HTTPError
from urllib.parse import quote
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
ORIGINAL_TITLE = "玻璃回收课"
NEXT_TITLE = "玻璃回收课（修订）"
TARGET_DB = os.environ.get("DATABASE_URL", "")
if not TARGET_DB.startswith("sqlite:///") or "/wordflow-" not in TARGET_DB:
    raise SystemExit("Use a new explicitly disposable WordFlow SQLite file")
screens = Path(os.environ.get("P0_SCREENSHOTS", str(ROOT / "web" / "test-output")))
screens.mkdir(parents=True, exist_ok=True)
FIELDS = {
    "词头": WORD,
    "固定搭配": PHRASE,
    "中文释义": "回收玻璃瓶",
    "场景标题": ORIGINAL_TITLE,
    "例句一（英）": "We recycle glass bottles to reduce waste.",
    "例句一（中）": "我们回收玻璃瓶以减少废弃物。",
    "例句二（英）": "The school will recycle glass bottles after lunch.",
    "例句二（中）": "学校会在午饭后回收玻璃瓶。",
    "学习提示": "recycle 在这里作及物动词。",
}


def api(path, body=None, method=None, token=None):
    """Call the loopback API and return (status, parsed JSON body)."""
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
    """Register a fresh account (or sign in an existing one) and return it."""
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
                "--username", admin, "--reason", "isolated management console acceptance"],
               cwd=ROOT / "wordflow-backend", check=True, timeout=18)
_, admin_api = account("admin", existing=True)
for raw, role in ((editor_api, "content_editor"), (reviewer_api, "reviewer")):
    assert api("/admin/users/" + raw["user"]["id"] + "/role",
               {"role": role, "reason": "isolated management console acceptance"},
               "PATCH", admin_api["access_token"])[0] == 200

assert api("/admin/scenes", token=student_android["access_token"])[0] == 403
assert api("/admin/users", token=editor_api["access_token"])[0] == 403
assert api("/admin/users", token=reviewer_api["access_token"])[0] == 403
assert api("/admin/users", token=admin_api["access_token"])[0] == 200
assert api("/admin/users/" + admin_api["user"]["id"] + "/role",
           {"role": "student", "reason": "不能改自己"}, "PATCH", admin_api["access_token"])[0] == 409
print("PASS isolated API: learner/staff cannot list users, admin cannot change self")

def launch_browser(p):
    """Use P0_CHROMIUM, an installed Chromium/Chrome, or a Playwright channel."""
    candidates = []
    for path in (os.environ.get("P0_CHROMIUM"), shutil.which("chromium"), shutil.which("google-chrome"),
                 "/usr/bin/chromium", "/usr/bin/google-chrome",
                 "C:/Program Files/Google/Chrome/Application/chrome.exe",
                 "C:/Program Files (x86)/Google/Chrome/Application/chrome.exe",
                 "C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe"):
        if path and Path(path).is_file():
            candidates.append({"executable_path": path})
    candidates.extend([{"channel": "chrome"}, {"channel": "msedge"}])
    failures = []
    for options in candidates:
        try:
            return p.chromium.launch(headless=True, args=["--no-sandbox", "--disable-dev-shm-usage"], **options)
        except Exception as exc:  # try the next installed browser
            failures.append(exc)
    raise RuntimeError("No Chromium-compatible browser available: " + repr(failures))


with sync_playwright() as p:
    browser = launch_browser(p)
    ctx = browser.new_context(viewport={"width": 1320, "height": 900})
    page = ctx.new_page()
    page.set_default_timeout(12_000)
    seen = []
    page.on("request", lambda r: seen.append(r.url))

    def login(username, expected=None):
        page.get_by_label("用户名").fill(username)
        page.get_by_label("密码", exact=True).fill(PASSWORD)
        page.get_by_role("button", name="登录 WordFlow").click()
        if expected:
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

    page.goto(WEB + "/login")
    page.screenshot(path=screens / "01-login.png", full_page=True)
    assert "注册" not in page.locator("body").inner_text()

    # Four-role landing matrix: three staff roles enter /admin, student is refused.
    page.goto(WEB + "/admin")
    seen.clear()
    login(student)
    expect(page.get_by_text("403 / 仅限内容管理")).to_be_visible()
    expect(page.get_by_text("Web 管理端仅面向内容管理员，学习请使用 Android 应用", exact=False)).to_be_visible()
    assert not any("/api/v1/admin/" in url for url in seen)
    assert not any("/baseline/" in url or "/learn" in url for url in seen)
    page.screenshot(path=screens / "02-denied.png", full_page=True)
    logout()
    for username in (editor, reviewer, admin):
        page.goto(WEB + "/")
        login(username, "admin")
        expect(page.get_by_role("heading", name="场景内容工作台")).to_be_visible()
        logout()

    # /learn is a legacy entry: a signed-in staff member is moved to /admin.
    page.goto(WEB + "/learn")
    login(admin, "admin")
    page.evaluate("history.pushState({}, '', '/learn');window.dispatchEvent(new PopStateEvent('popstate'))")
    page.wait_for_url("**/admin")
    logout()

    # Draft -> submit by the content editor.
    page.goto(WEB + "/login")
    login(editor, "admin")
    page.get_by_role("button", name="新建草稿").click()
    for label, value in FIELDS.items():
        page.get_by_label(label, exact=True).fill(value)
    page.get_by_role("button", name="保存草稿").click()
    expect(page.get_by_role("heading", name=PHRASE)).to_be_visible()
    status, response = api("/admin/scenes?q=" + quote(PHRASE), token=editor_api["access_token"])
    assert status == 200 and response["data"]["items"], (status, response)
    scene_id = response["data"]["items"][0]["id"]
    revision = response["data"]["items"][0]["revision"]
    stale = api("/admin/scenes/" + str(scene_id),
                {"revision": revision + 7, "content": FIELDS}, "PATCH", editor_api["access_token"])
    assert stale[0] == 409, stale
    submit_and_wait()
    logout()
    print("PASS Chromium: role matrix, refusal page, /learn redirect, draft and stale-revision 409")

    # Approve and publish, then revise and publish a second version.
    login(reviewer, "admin")
    open_draft()
    approve_and_publish()
    page.screenshot(path=screens / "03-published.png", full_page=True)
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
    status, response = api("/scenes?q=" + quote(WORD), token=student_android["access_token"])
    assert status == 200 and response["data"]["items"][0]["content"]["scene"] == ORIGINAL_TITLE
    logout()

    # Only the admin sees account governance; the self-account is not selectable.
    login(admin, "admin")
    expect(page.get_by_role("heading", name="账号角色")).to_be_visible()
    page.get_by_role("button", name="管理账号").click()
    target = page.get_by_label("目标账号")
    assert target.locator('option[value="' + admin_api["user"]["id"] + '"]').count() == 0
    target.select_option(other_api["user"]["id"])
    page.get_by_label("新角色").select_option("content_editor")
    page.get_by_label("变更原因").fill("验收角色提权")
    page.get_by_role("button", name="确认变更角色").click()
    expect(page.get_by_text("服务器已保存账号角色。")).to_be_visible()
    assert api("/admin/users", token=admin_api["access_token"])[1]["data"]
    page.screenshot(path=screens / "04-role-governance.png", full_page=True)
    logout()
    browser.close()

print("PASS Chromium management console: matrix, refusal, /learn redirect, publish/revise/rollback, revision 409, role governance")
