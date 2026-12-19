"""Use loopback services with a disposable DB; checks the scene-first Web home."""
import json
import os
import secrets
from pathlib import Path
from urllib.request import Request, urlopen

from playwright.sync_api import expect, sync_playwright

web, backend = os.environ["P2_WEB_URL"], os.environ["P2_API_URL"]
assert all(x.startswith("http://127.0.0.1:") for x in (web, backend))
assert os.environ["DATABASE_URL"].startswith("sqlite:////tmp/wordflow-p2-")
folder = Path(os.environ["P2_SCREENSHOTS"])
folder.mkdir(parents=True, exist_ok=True)
password = secrets.token_urlsafe(20) + "aA8"
username = "studyqa_" + secrets.token_hex(4)
android = {"device_id": "qa-android-" + secrets.token_hex(4), "platform": "android"}


def call(path, body=None, token=None):
    headers = {"Content-Type": "application/json"}
    if token:
        headers["Authorization"] = "Bearer " + token
    q = Request(backend + "/api/v1" + path, data=None if body is None else json.dumps(body).encode(), headers=headers)
    with urlopen(q, timeout=10) as r:
        return json.load(r)["data"]


call("/auth/register", {"username": username, "password": password, "device": android})
token = call("/auth/login", {"username": username, "password": password, "device": android})["access_token"]

with sync_playwright() as p:
    browser = p.chromium.launch(executable_path=os.environ["P2_CHROMIUM"],
                                args=["--no-sandbox","--disable-dev-shm-usage"])
    context = browser.new_context(viewport={"width":1440,"height":900},timezone_id="Asia/Shanghai")
    page = context.new_page()
    page.goto(web + "/login")
    page.get_by_label("用户名").fill(username)
    page.get_by_label("密码").fill(password)
    page.get_by_role("button",name="登录 WordFlow").click()
    page.wait_for_url("**/learn")
    expect(page.get_by_role("heading",name="今天的学习")).to_be_visible()
    expect(page.get_by_role("button",name="签到",exact=True)).to_be_enabled()
    page.get_by_role("button",name="签到",exact=True).click()
    expect(page.get_by_role("button",name="今日已签到",exact=False)).to_be_disabled()
    assert call("/checkins?tz=Asia%2FShanghai",token=token)["checked_today"] is True
    nav = page.get_by_role("navigation",name="学习导航")
    page.screenshot(path=folder/"00-home-checkin.png",full_page=True)
    nav.get_by_role("button",name="仪表盘").click()
    expect(page.get_by_role("heading",name="近 7 天签到")).to_be_visible()
    assert page.locator(".dashboard-days li.checked").count() == 1
    page.screenshot(path=folder/"07-dashboard.png",full_page=True)
    nav.get_by_role("button",name="首页").click()
    expect(page.get_by_text("第一条学习足迹")).to_be_visible()
    page.screenshot(path=folder/"01-new-home.png",full_page=True)
    page.get_by_role("button",name="Learn · 学新场景",exact=False).click()
    cta = page.locator(".discovery-card").first
    expect(cta).to_be_enabled()
    expect(page.get_by_role("button",name="开始一个场景")).to_have_count(0)
    page.get_by_role("button",name="后台发布",exact=True).click()
    expect(page.get_by_text("还没有已发布的场景")).to_be_visible()
    page.get_by_role("button",name="场景精选",exact=True).click()
    page.screenshot(path=folder/"08-academy.png",full_page=True)
    nav.get_by_role("button",name="首页").click()
    page.get_by_label("搜索场景").fill("wind")
    page.get_by_role("button",name="搜索",exact=True).click()
    expect(page.get_by_role("heading",name="语境练习库")).to_be_visible()
    expect(page.locator(".lesson").filter(has_text="strong wind").first).to_be_visible()
    expect(page.locator(".lesson").filter(has_text="wind the usb cable").first).to_be_visible()
    nav.get_by_role("button",name="首页").click()

    nav.get_by_role("button",name="学堂").click()
    pick = page.locator(".discovery-card").first
    phrase = pick.locator(".discovery-phrase").inner_text().strip()
    batch = page.request.get(web + "/baseline/scenes.json").json()["items"]
    picked = next(row["content"] for row in batch if row["content"]["phrase"]==phrase)
    cta.click()
    expect(page.get_by_role("heading",name=picked["scene"],exact=True)).to_be_visible()
    page.get_by_role("button",name="打开助手").click()
    page.get_by_role("button",name="给个提示").click()
    expect(page.locator(".study-buddy-answer")).to_be_visible()
    assert picked["target"].lower() not in page.locator(".study-buddy-answer").inner_text().lower()
    page.get_by_label("填写空缺的英文").fill(picked["target"])
    page.get_by_role("button",name="检查答案").click()
    page.get_by_role("button",name="进入第二个场景").click()
    nav.get_by_role("button",name="首页").click()
    expect(page.get_by_text("第 2 轮")).to_be_visible()
    page.get_by_role("button",name="Learn · 学新场景",exact=False).click()
    page.locator(".discovery-card").nth(1).click()
    expect(page.get_by_role("heading",name="要换一个场景吗？")).to_be_visible()
    page.get_by_role("button",name="继续当前练习",exact=True).click()
    expect(page.get_by_text("第二轮 · 回忆搭配")).to_be_visible()
    page.get_by_label("填写空缺的英文").fill(picked["phrase"])
    page.get_by_role("button",name="检查答案").click()
    page.get_by_role("button",name="结束本次练习").click()
    expect(page.locator(".practice-save")).to_contain_text("练习已同步")
    expect(page.get_by_text("独立完成 1/2")).to_be_visible()
    page.screenshot(path=folder/"02-completion.png")
    page.get_by_role("button",name="返回首页").click()
    expect(page.locator(".practice-history")).to_contain_text(phrase)
    expect(page.locator(".practice-history")).to_contain_text("网页")
    android_page = call("/scene-practice",token=token)
    assert android_page["total"]==1 and android_page["items"][0]["phrase"]==phrase
    page.screenshot(path=folder/"03-home-synced.png",full_page=True)

    backend_read = "**/api/v1/scene-practice?limit=*"
    page.route(backend_read,lambda r:r.abort())
    nav.get_by_role("button",name="我的内容").click()
    page.get_by_role("button",name="刷新记录").click()
    expect(page.get_by_role("alert")).to_contain_text("暂未完成同步")
    nav.get_by_role("button",name="首页").click()
    expect(page.get_by_role("button",name="Learn · 学新场景",exact=False)).to_be_visible()
    expect(page.locator(".practice-history")).to_contain_text(phrase)
    page.screenshot(path=folder/"04-home-outage.png",full_page=True)
    page.unroute(backend_read)
    page.get_by_role("button",name="重试同步").click()
    expect(page.locator(".study-history-error")).to_have_count(0)

    page.set_viewport_size({"width":390,"height":844})
    page.evaluate("window.scrollTo(0,0)")
    assert page.evaluate("document.documentElement.scrollWidth <= innerWidth")
    assert page.get_by_role("button",name="Learn · 学新场景",exact=False).bounding_box()["y"] < 650
    assert page.get_by_label("搜索场景").bounding_box()["y"] < 350
    page.screenshot(path=folder/"05-mobile-home.png")
    page.get_by_role("button",name="打开助手").click()
    expect(page.get_by_label("问问助手")).to_be_focused()
    assert page.evaluate("document.documentElement.scrollWidth <= innerWidth")
    page.screenshot(path=folder/"06-mobile-coach.png",full_page=True)
    nav.get_by_role("button",name="学堂").click()
    expect(page.get_by_role("heading",name="WordFlow 学堂")).to_be_visible()
    assert page.evaluate("document.documentElement.scrollWidth <= innerWidth")
    page.screenshot(path=folder/"10-mobile-academy.png",full_page=True)
    nav.get_by_role("button",name="仪表盘").click()
    expect(page.get_by_role("heading",name="近 7 天签到")).to_be_visible()
    assert page.evaluate("document.documentElement.scrollWidth <= innerWidth")
    page.screenshot(path=folder/"11-mobile-dashboard.png",full_page=True)
    nav.get_by_role("button",name="我的内容").click()
    expect(page.get_by_role("button",name="再练 "+phrase)).to_be_visible()
    page.screenshot(path=folder/"09-my-content.png",full_page=True)
    page.get_by_role("button",name="再练 "+phrase).click()
    expect(page.get_by_role("heading",name=picked["scene"],exact=True)).to_be_visible()
    browser.close()

print("PASS: home check-in, academy search, resume guard, sync, account records/replay, dashboard, outage retry and mobile layout")
