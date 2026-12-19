"""Real browser + real disposable SQLite API. Android protocol only, not an APK test."""
import json
import os
import secrets
import time
from pathlib import Path
from urllib.request import Request, urlopen
from uuid import uuid4

from playwright.sync_api import expect, sync_playwright

web = os.environ["P1_WEB_URL"]
backend = os.environ["P1_API_URL"]
if not all(url.startswith("http://127.0.0.1:") for url in (web, backend)):
    raise SystemExit("Loopback only")
if not os.environ.get("DATABASE_URL", "").startswith("sqlite:////tmp/wordflow-p1-"):
    raise SystemExit("Explicit disposable database required")
username, other = ("qa_" + secrets.token_hex(6) for _ in range(2))
password = secrets.token_urlsafe(18) + "aB9"
screens = Path(os.environ.get("P1_SCREENSHOTS", "test-output"))
screens.mkdir(parents=True, exist_ok=True)


def api(path, data=None, token=""):
    headers = {"Content-Type": "application/json"}
    if token:
        headers["Authorization"] = "Bearer " + token
    with urlopen(Request(backend + "/api/v1" + path, headers=headers,
                         data=json.dumps(data).encode() if data is not None else None), timeout=10) as r:
        return json.load(r)["data"]


def make_account(name):
    return api("/auth/register", {"username": name, "password": password,
               "device": {"device_id": str(uuid4()), "platform": "android"}})["access_token"]


android, unrelated = make_account(username), make_account(other)
incoming = {
    "id": str(uuid4()), "scene_key": "apple|slice an apple", "target": "apple",
    "phrase": "slice an apple", "first_independent": True, "second_independent": False,
    "completed_at": int(time.time()*1000)-2000,
}
assert api("/scene-practice", incoming, android)["platform"] == "android"

with sync_playwright() as p:
    browser = p.chromium.launch(executable_path=os.environ["P1_CHROMIUM"],
                                args=["--no-sandbox", "--disable-dev-shm-usage"])
    context = browser.new_context(viewport={"width": 1320, "height": 900})
    page = context.new_page()
    page.goto(web + "/login")
    page.screenshot(path=screens / "01-login.png")

    def login(name):
        page.get_by_label("用户名").fill(name)
        page.get_by_label("密码").fill(password)
        page.get_by_role("button", name="登录 WordFlow").click()
        page.wait_for_url("**/learn")

    def logout():
        page.get_by_role("button", name="退出", exact=True).click()
        page.wait_for_url("**/login")

    login(username)
    expect(page.locator(".practice-history")).to_contain_text("slice an apple")
    expect(page.locator(".practice-history")).to_contain_text("安卓")
    page.get_by_label("搜索场景").fill("wind the usb cable")
    page.get_by_role("button", name="搜索", exact=True).click()
    home = next((x for x in page.request.get(web + "/baseline/scenes.json").json()["items"]
                 if x["content"]["phrase"] == "wind the usb cable"), None)
    assert home
    page.locator(".lesson").filter(has_text=home["content"]["phrase"]).first.click()
    page.get_by_role("button", name="打开助手").click()
    page.get_by_role("button", name="给个提示", exact=True).click()
    page.screenshot(path=screens / "02-study.png")
    page.get_by_label("问问助手").fill("直接告诉我答案")
    page.get_by_role("button", name="发送", exact=True).click()
    coaching = page.locator(".study-buddy-answer")
    expect(coaching).to_be_visible()
    assert "wind" not in coaching.inner_text().lower()
    page.get_by_label("填写空缺的英文").fill(home["content"]["target"])
    page.get_by_role("button", name="检查答案").click()
    page.get_by_label("问问助手").fill("讲解这个词")
    page.get_by_role("button", name="发送", exact=True).click()
    expect(coaching).to_contain_text(home["content"]["target"])
    page.get_by_role("button", name="进入第二个场景").click()
    page.get_by_label("填写空缺的英文").fill(home["content"]["phrase"])
    page.get_by_role("button", name="检查答案").click()

    # Block only the write leg to verify queued client storage and account switching.
    pattern = "**/api/v1/scene-practice"
    page.route(pattern, lambda route: route.abort() if route.request.method == "POST" else route.continue_())
    page.get_by_role("button", name="结束本次练习").click()
    expect(page.locator(".practice-save")).to_contain_text("保存在此浏览器")
    page.get_by_role("button", name="查看记录", exact=True).click()
    expect(page.get_by_role("alert")).to_contain_text("暂未完成同步")
    assert api("/scene-practice", token=android)["total"] == 1
    logout()
    login(other)
    expect(page.get_by_text("第一条学习足迹")).to_be_visible()
    assert api("/scene-practice", token=unrelated)["total"] == 0
    logout()
    page.reload()  # In-memory Web login ends, but same-account outbox remains.
    page.unroute(pattern)
    login(username)
    expect(page.locator(".practice-history")).to_contain_text(home["content"]["phrase"])
    events = api("/scene-practice", token=android)
    assert events["total"] == 2 and events["items"][0]["platform"] == "web"
    assert events["items"][0]["first_independent"] is False  # coach help
    assert events["items"][0]["second_independent"] is True
    page.get_by_role("navigation", name="学习导航").get_by_role("button", name="我的内容").click()
    page.get_by_role("button", name="刷新记录", exact=True).click()
    expect(page.get_by_role("button", name="刷新记录", exact=True)).to_be_enabled()
    assert api("/scene-practice", token=android)["total"] == 2
    assert api("/scene-practice", token=unrelated)["total"] == 0
    page.locator(".practice-history").scroll_into_view_if_needed()
    page.screenshot(path=screens / "03-sync-history.png")
    page.set_viewport_size({"width": 390, "height": 844})
    page.evaluate("scrollTo(0, 0)")
    assert page.evaluate("document.documentElement.scrollWidth <= innerWidth")
    page.screenshot(path=screens / "04-mobile.png")
    browser.close()

print("PASS: real Chromium login, assistant hint guard, Web→Android protocol, Android protocol→Web, outage retry/reload and account isolation")
