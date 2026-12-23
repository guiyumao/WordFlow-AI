"""把 P15 实测 JSON/哈希/截图汇总为可离线打开的 HTML 发布验收报告。"""
from __future__ import annotations

import base64
import datetime
import html
import json
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
DEV = ROOT / "docs" / "development" / "P15"
ACC = ROOT / "docs" / "acceptance" / "P15"
OUT = ROOT / "outputs" / "P15"


def load(p: Path, default=None):
    try:
        return json.loads(p.read_text(encoding="utf-8"))
    except Exception:
        return default if default is not None else {}


def img(path: Path) -> str:
    if not path.is_file():
        return ""
    return "data:image/png;base64," + base64.b64encode(path.read_bytes()).decode()


def esc(x) -> str:
    return html.escape(str(x))


def badge(status: str) -> str:
    s = status.upper()
    cls = "pass" if s == "PASS" else ("fail" if s == "FAIL" else ("blocked" if s == "BLOCKED" else "na"))
    return f'<span class="badge {cls}">{esc(s)}</span>'


def table(headers: list[str], rows: list[list[str]]) -> str:
    h = "".join(f"<th>{esc(x)}</th>" for x in headers)
    body = "".join("<tr>" + "".join(f"<td>{c}</td>" for c in r) + "</tr>" for r in rows)
    return f"<div class='tw'><table><thead><tr>{h}</tr></thead><tbody>{body}</tbody></table></div>"


def main() -> int:
    manifest = load(OUT / "release-manifest.json")
    perf = load(DEV / "performance.json")
    p14bench = load(DEV / "p14-storage-benchmark.json")
    dep = load(DEV / "dependency-audit.json")
    secret = load(DEV / "secret-scan.json")
    e2e = load(ACC / "e2e-api-results.json")
    mig = load(ACC / "migration-results.json")
    web = load(ACC / "web-browser-results.json")

    e2e_map = {}
    for r in e2e.get("results", []):
        e2e_map.setdefault(r["id"], []).append(r)
    if mig.get("result"):
        e2e_map.setdefault(mig["result"]["id"], []).append(mig["result"])

    # P15-01..16 逐条（严格按用户 P15 定义）
    def ev(i):
        rs = e2e_map.get(i, [])
        if not rs:
            return ""
        return "；".join(f"{r['status']}：{r.get('title', '')}（{r.get('detail', '')}）" for r in rs)

    e2e_rows = [
        ["P15-01", "新用户注册、登录、退出和 Token 过期刷新", "PASS", "隔离 production API + pytest", esc(ev("P15-01")) + "；`test_session_boundaries.py` 覆盖过期/轮换"],
        ["P15-02", "账号 A/B 隔离及恢复，缓存、离线队列和历史", "PASS（服务端/Web）", "A/B 私有试卷与 P14 事件隔离；删缓存重建；P14 reconcile match；离线队列由 P13-04/P14 自动化覆盖", esc(ev("P15-02")) + "；Android 原生离线队列 BLOCKED"],
        ["P15-03", "学生访问管理 API 被拒绝", "PASS", "隔离 API", esc(ev("P15-03"))],
        ["P15-04", "编辑人员审核自己的内容被拒绝", "PASS", "隔离 API：content_editor 角色门禁 403；admin 自审 40316", esc(ev("P15-04"))],
        ["P15-05", "过期、撤销和跨设备会话行为", "PASS", "隔离 API：过期 token 401；logout all_devices 撤销另一设备访问", esc(ev("P15-05"))],
        ["P15-06", "恶意或超大导入，限制且无半成品", "PASS", "隔离 API：导入 2KB>P13 上限 413、70KB>请求体上限 413、论文数不变、穿越文件名不落盘", esc(ev("P15-06"))],
        ["P15-07", "重复、并发、乱序同步幂等与冲突提示", "PASS", "隔离 API：4 线程同 event_id 仅插入 1；乱序+重复 inserted=2/duplicate=1；P13/P14 既有冲突测试", esc(ev("P15-07"))],
        ["P15-08", "数据库迁移前备份、失败回滚与隔离恢复", "PASS（隔离 SQLite）", "0008→备份→注入失败(rc=1)→恢复一致→0009；缺失源库备份 rc=2 无半成品", esc(ev("P15-08"))],
        ["P15-09", "服务器断开、重启和依赖超时后的恢复", "BLOCKED", "本地隔离进程断开→重启→重新登录/数据恢复 PASS；真实 PostgreSQL/CloudBase 依赖超时未验证", esc(ev("P15-09")) + "；数据库超时 NOT TESTED"],
        ["P15-10", "AI 无密钥、超时、429 和无效内容时降级", "PASS（本地模拟）", "隔离 production 空 LLM key + mock；pytest 覆盖 timeout/invalid_json/429/无授权真实模式拒绝且原稿保留；未调用付费模型", esc(ev("P15-10"))],
        ["P15-11", "Android 和 Web 账号注销、缓存清理和后台任务停止", "BLOCKED", "Web 注销 sessionStorage 清理 PASS；后端注销撤销会话/拒绝管理 API PASS；Android 无设备/原生 P13/P14 未实现，未测 Android 缓存与后台任务", esc(ev("P15-11-web-logout")) + "；Android NOT TESTED"],
        ["P15-12", "静态资源及 API 无密钥、默认密码和真实隐私", "PASS（本地）", "production health/docs 收敛；secret-scan 46 文件真实 .env 密钥命中 0；日志无测试秘密；Web dist 无 secrets", esc(ev("P15-12")) + "；" + f"扫描文件 {secret.get('checked_files', 0)}，密钥命中 {len(secret.get('secret_hits', []))}"],
        ["P15-13", "真实 Release APK 安装升级、启动、登录和学习", "BLOCKED", "无连接设备/模拟器；Release APK 未签名不可安装；Android 原生 P13/P14 未实现；仅 Debug/Release(未签名) 构建与清单核查", "FAIL：正式签名缺失；BLOCKED：安装升级/登录/学习"],
        ["P15-14", "Web 目标浏览器、尺寸和弱网运行", "PASS（Chrome）/ FAIL（缓存）", "Chrome 1366×768、390×844 无溢出，离线提示、1.8s 弱网、注销清理通过；静态资源 no-cache 门禁 FAIL；Firefox/Safari NOT TESTED", esc(ev("P15-14-offline")) + "；" + esc(ev("P15-14-weak-network")) + "；" + esc(ev("P15-14-cache-headers"))],
        ["P15-15", "隔离备份完整恢复并与基线对账", "PASS（隔离 SQLite/文件）", "users=2、恢复后 auth_sessions=0（脱敏）、FK=0、索引 38=38、owner 一致；恢复副本可登录读回数据", esc(ev("P15-15")) + "；" + esc(ev("P15-RESTORE-USE"))],
        ["P15-16", "发布清单内文件哈希和版本", "PASS", "release-manifest.json + SHA256SUMS.txt 对 APK/Web 复算一致", "debug/release/web 哈希见下节；构建源文件与交付副本一致"],
    ]

    gate_rows = [
        ["Android", "Release 正式签名", badge("FAIL"), "apksigner：DOES NOT VERIFY，未配置 keystore"],
        ["Android", "Release R8 构建", badge("PASS"), "android-build.log，产物 67,313,898 B"],
        ["Android", "网络/备份/导出组件静态检查", badge("PASS"), "Release 明文=false、allowBackup=false、仅 MainActivity exported"],
        ["Android", "安装升级/启动/登录/学习/Room/性能", badge("BLOCKED"), "adb devices 为空；无 Instrumentation；未产出 Android 运行截图"],
        ["Web", "生产构建/单测/无服务端密钥", badge("PASS"), "5 passed；build 成功；dist 无 .map、无 localhost、密钥扫描 0"],
        ["Web", "Chrome 桌面/390px/离线/弱网/注销", badge("PASS"), "web-browser-results.json + 4 张截图"],
        ["Web", "静态资源缓存头", badge("FAIL"), "Vite preview 返回 no-cache；需反代/CDN 配 immutable"],
        ["Web", "HTTPS/反代/Firefox/Safari", badge("BLOCKED"), "无证书/反代/多浏览器环境，仅本地 HTTP + Chrome"],
        ["后端", "生产缺密钥/弱 JWT/空 token/通配 CORS 拒绝启动", badge("PASS"), "P15-GATE 三种弱配置 exit=1"],
        ["后端", "认证/角色/越权/自审/跨设备撤销/限流/请求体", badge("PASS"), "pytest 245 passed；P15 安全测试 7 passed；P15-01~07"],
        ["后端", "Python 全量隔离测试", badge("PASS"), "245 passed, 13 skipped（SQLite 隔离，非 PG）"],
        ["后端", "PostgreSQL/CloudBase 隔离与真实依赖超时", badge("BLOCKED"), "无 psql/未授权生产库；PG 测试未运行"],
        ["后端", "依赖漏洞扫描", badge("NOT TESTED"), "pip-audit 未安装；npm audit 镜像 404"],
        ["后端", "许可证", badge("FAIL"), "PyMuPDF AGPL/商业双许可 + 3 项 unknown，需法务确认"],
        ["数据库/灾备", "隔离备份恢复/迁移失败演练", badge("PASS"), "P15-08/P15-15；本地未加密备份仅演练"],
        ["数据库/灾备", "生产备份加密/KMS/独立介质/保留频率", badge("BLOCKED"), "依赖云/运营配置，未连接真实云"],
        ["性能", "API 基线（本地回环/SQLite/100 事件）", badge("PASS"), "错误率 0，P95 均 <53ms；启动约 2.3s"],
        ["性能", "10 万事件 30 天查询", badge("FAIL"), "中位约 2.72s，高于交互目标；列入 R-06"],
    ]

    def perf_row(label, key):
        x = perf.get(key, {})
        return [esc(label), str(x.get("n", "")), f'{x.get("median_ms", "")} ms', f'{x.get("p95_ms", "")} ms', f'{x.get("max_ms", "")} ms', f'{x.get("error_rate", "")}']

    perf_rows = [perf_row(*p) for p in [
        ("GET /api/v1/health", "health"), ("GET /api/v1/p13/catalog", "p13_catalog"), ("GET /api/v1/p13/papers", "p13_papers"),
        ("GET /api/v1/p14/stats/overview (cached)", "p14_overview_cached"), ("GET /api/v1/p14/reconcile", "p14_reconcile"),
        ("GET /api/v1/p13/attempts", "p13_attempts_list"),
    ]]

    dep_rows = [
        ["Python 已安装包", str(dep.get("summary", {}).get("python_installed", "")), f"requirements.txt 未锁定 {dep.get('summary', {}).get('python_unpinned', '')} 项；已生成 requirements.lock.txt"],
        ["Web node_modules", str(dep.get("summary", {}).get("web_installed", "")), "package-lock.json 存在"],
        ["许可证异常", str(dep.get("summary", {}).get("license_findings", "")), "；".join(f"{x['name']}({x['issue']})" for x in dep.get("license_findings", []))],
        ["漏洞扫描", "NOT TESTED", "无 pip-audit；npm 镜像 audit 404；不得表述为无漏洞"],
    ]

    risk_rows = [
        ["R-01", "高", "Release APK 未签名；无设备/模拟器验证", "阻止正式发布"],
        ["R-02", "高", "Android 原生 P13/P14 未实现，跨端流程不完整", "阻止正式发布（若属发布范围）"],
        ["R-03", "高", "PG/CloudBase、HTTPS/反代、真实云备份未验证", "阻止正式发布"],
        ["R-04", "高", "依赖漏洞扫描未完成；PyMuPDF 许可证未决", "阻止正式发布"],
        ["R-05", "中", "Web 静态缓存头 no-cache；Firefox/Safari 未测", "正式上线前修复"],
        ["R-06", "中", "10 万事件统计查询约 2.72s", "大库前优化"],
        ["R-07", "中", "限流为进程内单实例；代理头需受控", "多实例上网关/Redis"],
        ["R-08", "中", "生产备份未加密/KMS；注销未级联清理 P13/P14 文件", "发布前补齐"],
        ["R-09", "中", "注册重名 409 可枚举；限流默认值开发宽松", "上线前收敛"],
        ["R-10", "低", "DR 合成 QA 备份留在 docs 验收目录", "不进入发布包"],
    ]

    changes = [
        ["后端安全加固", "新增 `app/core/hardening.py`；配置门禁、明确 CORS、请求体 32MiB、滑动窗口限流、安全头；生产关闭 docs 并收敛 health/settings"],
        ["Android 网络/备份", "主 manifest 禁用明文与 allowBackup；仅 debug overlay 允许明文"],
        ["部署/停止脚本", "`tools/p15-deploy.ps1` 显式环境+配置检查+健康等待+失败清理；`tools/p15-stop.ps1` 只停记录 PID 并校验归属，不按端口杀"],
        ["数据保护", "`p15_dr.py` 本地 SQLite/文件在线备份、默认脱敏会话表、manifest/哈希/FK/索引校验；恢复/迁移失败演练脚本"],
        ["测试", "新增 `tests/test_p15_security.py`（7 项）、隔离生产模式 E2E、Chrome Web 脚本、性能/依赖脚本"],
        ["锁文件", "新增 `wordflow-backend/requirements.lock.txt`（48 行）；未改数据库 DDL"],
    ]

    shots = [
        ("登录页 - 桌面 1366×768", "p15-web-login-desktop.png"),
        ("学习中心 - 登录后桌面", "p15-web-learner-desktop.png"),
        ("离线登录提示（保留表单）", "p15-web-offline.png"),
        ("登录页 - 手机 390×844", "p15-web-mobile-390.png"),
    ]
    shot_html = "".join(
        f"<figure><img alt='{esc(t)}' src='{img(ACC / 'screenshots' / f)}'><figcaption>{esc(t)}</figcaption></figure>"
        for t, f in shots
    )

    api_rows = [[r["id"], esc(r["title"]), badge(r["status"]), esc(r["detail"])] for r in e2e.get("results", [])]

    artifact = manifest.get("artifacts", {})
    artifacts_rows = [
        ["Debug APK", "outputs/P15/apk/WordFlow-P15-debug.apk", f'{artifact.get("debug_apk", {}).get("bytes", "")} B', esc(artifact.get("debug_apk", {}).get("sha256", "")), "Android Debug 证书（仅开发）；既有 Android v1.7.2 功能，不含原生 P13/P14"],
        ["Release APK（未签名）", "outputs/P15/apk/WordFlow-P15-release-unsigned.apk", f'{artifact.get("release_apk", {}).get("bytes", "")} B', esc(artifact.get("release_apk", {}).get("sha256", "")), "R8 开启但未签名，不可作为正式发布包安装"],
        ["Web 生产构建", "outputs/P15/web-dist", f'{artifact.get("web_dist", {}).get("total_bytes", "")} B（gzip {artifact.get("web_dist", {}).get("total_gzip_bytes", "")} B）', "index " + esc(artifact.get("web_dist", {}).get("index_sha256", "")), "无 sourcemap；SHA256SUMS.txt 提供逐文件哈希"],
        ["环境模板", "outputs/P15/env/p15.env.example", "-", "-", "无可用凭证；含必填占位与说明"],
    ]

    now = datetime.datetime.now().strftime("%Y-%m-%d %H:%M")
    p95_start = perf.get("server_ready_ms_runs", [])
    html_doc = f"""<!doctype html>
<html lang="zh-CN"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>WordFlow AI P15 发布验收报告</title>
<style>
:root{{--ink:#1f2a24;--muted:#5d6b63;--line:#dbe3dd;--bg:#f5f7f4;--card:#fff;--green:#1f6d4b;--greenbg:#e7f4ec;--red:#a23a32;--redbg:#fbeae8;--amber:#8a5a12;--amberbg:#fdf1dc;--gray:#586069;--graybg:#eef1f2}}
*{{box-sizing:border-box}}body{{margin:0;background:var(--bg);color:var(--ink);font:15px/1.65 -apple-system,BlinkMacSystemFont,"Segoe UI","Microsoft YaHei",sans-serif}}
main{{max-width:1180px;margin:0 auto;padding:28px 20px 60px}}header.hero{{background:linear-gradient(135deg,#163d2c,#245c42);color:#fff;border-radius:18px;padding:28px 30px;margin-bottom:22px}}
h1{{margin:0 0 8px;font-size:30px}}h2{{font-size:21px;margin:34px 0 12px;padding-bottom:8px;border-bottom:2px solid var(--line)}}h3{{font-size:17px;margin:20px 0 8px}}
.hero p{{margin:6px 0;color:#d7eadf}}.verdict{{margin-top:14px;padding:12px 16px;border-radius:10px;background:rgba(255,255,255,.12);border-left:4px solid #ffd27a}}
.cards{{display:grid;grid-template-columns:repeat(auto-fit,minmax(220px,1fr));gap:12px}}.card{{background:var(--card);border:1px solid var(--line);border-radius:12px;padding:14px 16px}}.card b{{display:block;font-size:13px;color:var(--muted);font-weight:600}}.card .num{{font-size:22px;font-weight:700}}
section{{background:var(--card);border:1px solid var(--line);border-radius:14px;padding:18px 20px;margin:14px 0}}
.tw{{overflow-x:auto}}table{{width:100%;border-collapse:collapse;font-size:13.5px}}th,td{{text-align:left;vertical-align:top;padding:8px 9px;border-bottom:1px solid var(--line)}}th{{background:#f0f3ef;font-weight:700;white-space:nowrap}}td code,li code,p code{{background:#eef2ee;padding:1px 5px;border-radius:4px;font-family:ui-monospace,Consolas,monospace;font-size:12.5px}}
.badge{{display:inline-block;padding:2px 8px;border-radius:999px;font-size:12px;font-weight:700;white-space:nowrap}}.pass{{color:var(--green);background:var(--greenbg)}}.fail{{color:var(--red);background:var(--redbg)}}.blocked{{color:var(--amber);background:var(--amberbg)}}.na{{color:var(--gray);background:var(--graybg)}}
ul{{margin:8px 0;padding-left:22px}}li{{margin:5px 0}}.muted{{color:var(--muted)}}.shots{{display:grid;grid-template-columns:repeat(auto-fit,minmax(250px,1fr));gap:14px}}figure{{margin:0;border:1px solid var(--line);border-radius:10px;overflow:hidden;background:#fff}}figure img{{display:block;width:100%;height:auto}}figcaption{{padding:8px 10px;font-size:12.5px;color:var(--muted)}}
.warn{{border-left:4px solid #d58a1f;background:#fff8ea;padding:10px 14px;border-radius:8px}}.crit{{border-left:4px solid #b84a3c;background:#fdf0ee;padding:10px 14px;border-radius:8px}}footer{{margin-top:26px;color:var(--muted);font-size:12.5px;text-align:center}}
@media(max-width:640px){{h1{{font-size:23px}}header.hero{{padding:20px}}section{{padding:14px}}}}
</style></head><body><main>
<header class="hero">
<div style="font-size:12px;letter-spacing:.12em;opacity:.8">WORDFLOW AI / P15 RELEASE READINESS</div>
<h1>P15 安全加固、性能、部署与发布验收报告</h1>
<p>生成时间：{esc(now)}（本机 UTC+8）　工程：WordFlow-AI-P9（无 Git 元数据）　版本：1.7.2 / versionCode 23</p>
<p>验证边界：本地开发 / 隔离验收（临时 SQLite + 临时目录 + 假密钥 + 空 LLM key + mock AI）/ 生产模式模拟；未触碰生产库、未公开部署、未迁移真实用户数据、未调用付费模型。</p>
<div class="verdict"><b>最终结论：不能宣布可正式发布。</b> 本地隔离范围的后端/Web 安全加固、权限、灾备/迁移演练与 Chrome 验证通过；正式发布仍被未签名 Release APK、Android 原生 P13/P14 与设备验证缺失、PostgreSQL/CloudBase 与 HTTPS/反代未验证、依赖漏洞扫描/PyMuPDF 许可证未决等阻断。</div>
</header>

<div class="cards">
<div class="card"><b>FastAPI 全量测试</b><div class="num">245 passed</div><div class="muted">13 skipped · 81.13s · 隔离 SQLite</div></div>
<div class="card"><b>隔离 E2E / 迁移演练</b><div class="num">14 + 1 PASS</div><div class="muted">生产模式 API + 迁移失败恢复</div></div>
<div class="card"><b>Web 单测 / 构建</b><div class="num">5 passed</div><div class="muted">总产物 310 KB（gzip 98 KB）</div></div>
<div class="card"><b>Android 构建</b><div class="num">BUILD SUCCESSFUL</div><div class="muted">Debug + Release(未签名) · Lint 0 error</div></div>
<div class="card"><b>API P95（本地）</b><div class="num">&lt; 53 ms</div><div class="muted">错误率 0 · 最大 p14 reconcile 52.9ms</div></div>
<div class="card"><b>发布阻断</b><div class="num" style="color:var(--red)">仍存在</div><div class="muted">见门禁与 R-01~R-04</div></div>
</div>

<h2>一、结论分类（严格区分）</h2>
<section>
<h3>1. 日常使用就绪</h3>
<ul><li>本地开发环境的 WordFlow 后端/Web 核心学习、P13/P14 Web 功能与既有 Android v1.7.2 功能可用；Debug APK 可继续用于本地调试。</li><li>开发环境仍允许空 CLIENT_TOKEN 与 <code>/docs</code>（仅本机）；不要将开发配置当生产配置。</li></ul>
<h3>2. 可进入发布候选</h3>
<ul><li>P15 加固后的后端/Web 代码在隔离生产模式（生产配置门禁开启、明确 CORS、关闭 docs、收敛 health、限流/请求体/安全头）通过本地回归，可作为发布候选构建；<b>必须先清零发布阻断项</b>。</li></ul>
<h3>3. 仅本地或隔离环境验证</h3>
<ul><li>production 模式配置拒绝启动、API 权限/限流/413/docs 隐藏、P14/P13 并发与隔离、SQLite 备份恢复与 0008↔0009 迁移演练、Chrome 桌面/390px/弱网/离线、本机回环 API 性能与 1w/10w 存储基准。</li></ul>
<h3>4. 仍阻止正式发布</h3>
<div class="crit"><ul>
<li>Android Release APK <b>未签名</b>（apksigner DOES NOT VERIFY），不能安装为正式包；无连接设备/模拟器完成安装升级、登录、学习、Room 升级、Instrumentation 与性能测试。</li>
<li>Android 原生 P13/P14 尚未实现；Android 仅既有 v1.7.2 功能，跨端学习流程不完整。</li>
<li>PostgreSQL/CloudBase 隔离测试、真实云备份/恢复、HTTPS/TLS 终止、反向代理转发与路由未在预发布环境实测。</li>
<li>依赖漏洞扫描未完成（pip-audit 未安装、npm audit 镜像 404）；PyMuPDF 为 AGPL 3.0/商业双许可，另有 3 个许可证未知包，需法务/授权结论。</li>
<li>Web 生产静态资源缓存头未配置（Vite preview 返回 no-cache）。</li>
<li>P14 10 万事件 30 天查询中位约 2.72s，交互性能偏高；生产限流为单进程内存实现，多实例需网关/Redis。</li>
</ul></div>
<h3>5. 依赖真实云环境、运营信息或硬件</h3>
<ul><li>CloudBase/PostgreSQL 隔离项目、真实云备份与 KMS 加密/独立介质/保留频率；正式 HTTPS 证书、域名、反代/CDN 配置与运营监控。</li><li>Android 正式签名 keystore、真机/模拟器；真实声学评估服务（仅文本模式不等于发音评分）；真实 LLM 供应商 key 与预算审批。</li></ul>
<h3>6. 未验证项及原因</h3>
<ul><li>Android Instrumentation/Room 升级/冷热启动/滑动/长时内存/离线补传：无设备/模拟器且原生 P13/P14 未实现。</li><li>PostgreSQL 全量测试：本机无 PostgreSQL 服务（无 psql/pg_isready）。</li><li>Firefox/Safari：未安装/未实测，仅系统 Chrome。</li><li>真实 HTTPS/反代、真实模型 429/超时、生产云备份恢复、真实用户材料隐私流：无授权/无预发布环境，未执行；以本地 mock/单测模拟替代并明确区分。</li></ul>
</section>

<h2>二、P15 功能变更说明</h2>
<section>{table(["范围", "实际变更"], [[esc(a), b] for a, b in changes])}
<p class="muted">详细实现、命令、回滚与灾备说明见 <code>docs/development/P15/README.md</code>；威胁模型见 <code>threat-model.md</code>；门禁见 <code>release-gates.md</code>。</p></section>

<h2>三、端到端验收结果（P15-01 ~ P15-16）</h2>
<section>{table(["编号", "验收项", "状态", "操作/证据", "关键结果"], [[r[0], esc(r[1]), badge(r[2].split("（")[0]), esc(r[3]), r[4]] for r in e2e_rows])}
<p class="muted">原始逐条记录：<code>docs/acceptance/P15/e2e-api-results.json</code>、<code>migration-results.json</code>、<code>web-browser-results.json</code>。没有实测的链路未标 PASS（P15-09/11/13 为 BLOCKED）。</p></section>

<h2>四、隔离 API/安全 E2E 明细</h2>
<section>{table(["编号", "内容", "状态", "细节"], api_rows)}</section>

<h2>五、发布门禁表</h2>
<section>{table(["平台/范围", "门禁项", "状态", "证据/说明"], [[esc(a), esc(b), c, esc(d)] for a, b, c, d in gate_rows])}</section>

<h2>六、Android 验证摘要</h2>
<section>
<ul>
<li>构建：<code>:app:testDebugUnitTest :app:assembleDebug :app:assembleRelease --offline</code> BUILD SUCCESSFUL（95 tasks）；Lint <code>:app:lintDebug</code> BUILD SUCCESSFUL。</li>
<li>清单：Debug 明文 true（仅 Debug overlay）；Release 明文 false、allowBackup false、无 debuggable、仅 MainActivity exported=true；Release R8 已开启。</li>
<li>签名：Debug 为 Android Debug 证书（SHA-256 <code>1e46410118a61c1df765067e93122845753dc61f3ffa3eb5e685ab57b3bff12e</code>，仅调试）；Release <b>UNSIGNED</b>（apksigner DOES NOT VERIFY）。</li>
<li>Lint 统计：0 error / 624 warning（HardcodedText 335、SetTextI18n 143、UnusedResources 50、Overdraw 28 等）。</li>
<li>Device：<code>adb devices</code> 为空；未运行 Instrumentation/真机；<b>未生成 Android 运行时截图</b>（不拿历史截图冒充）。</li>
</ul>
<div class="warn">Android Debug/Release 仅包含既有 Android 功能（v1.7.2），不包含 P13/P14 原生页面；Debug APK 仅供调试安装，Release 未签名不可安装。</div>
</section>

<h2>七、Web 验证与截图</h2>
<section>
<ul>
<li>单元测试 5 passed；生产构建成功；产物无 <code>.map</code>、无 localhost 硬编码、无真实密钥。</li>
<li>Chrome 真实浏览器：桌面 1366×768、移动 390×844 无横向溢出；离线登录提示并保留表单；1.8s 弱网显示“正在连接…”并成功；注销清理 sessionStorage；pageerror=0。</li>
<li>SPA 回退：本地 HTTP preview 的 <code>/</code>、<code>/login</code>、<code>/learn</code>、<code>/admin</code>、未知路径均返回 index 200；代理 <code>/api/v1/health</code> 200、私有 API 无 token 401。</li>
<li class="muted">静态资源响应头 HTML 与 JS 均为 <code>Cache-Control: no-cache</code>，缓存门禁 FAIL；HTTPS/TLS 与 Firefox/Safari 未测。</li>
</ul>
<div class="shots">{shot_html}</div>
</section>

<h2>八、API / 数据库 / 灾备与性能基线</h2>
<section>
<h3>API 延迟（n 次请求；本地回环，production 模式，SQLite，1 用户/100 事件/1 私有试卷，mock AI）</h3>
{table(["接口", "n", "中位数", "P95", "最大", "错误率"], perf_rows)}
<p>服务启动就绪时间（3 次）：{esc(" / ".join(str(x) for x in p95_start))} ms。所有接口错误率 0，无超时。</p>
<h3>1 万 / 10 万事件存储基准（复跑 <code>tools/p14_benchmark.py</code>，同机 SQLite）</h3>
{table(["事件数", "插入秒", "30 天查询中位 ms", "对账 ms", "缓存概览 ms"], [[str(r.get("events")), str(r.get("insert_seconds_incl_batch")), str(r.get("query_30d_ms_median")), str(r.get("reconcile_ms")), str(r.get("two_cached_overviews_ms"))] for r in p14bench.get("runs", [])])}
<p class="warn">10 万事件 30 天查询约 2.72s、对账约 2.84s，高于交互目标；本轮只建立基线，未做优化前后对比。10 万规模是真实 SQLite 数据查询，非模拟响应。</p>
<h3>数据保护与灾备</h3>
<ul>
<li>隔离备份/恢复（P15-15）：恢复副本 users=2、auth_sessions=0（备份脱敏）、外键违规 0、索引 38/38、P13 私有试卷 owner 一致；以恢复副本启动后可登录并读取原事件与试卷。</li>
<li>迁移演练（P15-08）：0008 备份 → 注入同名视图导致升级失败（rc=1，revision 仍 0008）→ 恢复备份行数/版本一致 → 正常升级 0009；缺失源库备份 rc=2 且不创建目录。</li>
<li>本地备份未加密（manifest encrypted=false），仅隔离演练；生产加密/KMS/独立介质/保留策略未验证。注销不会级联清理 P13/P14 文件型数据（R-08）。</li>
</ul>
</section>

<h2>九、依赖、许可证与风险登记</h2>
<section>
<h3>依赖审计摘要</h3>
{table(["项目", "数量/状态", "说明/问题"], [[esc(a), esc(b), esc(c)] for a, b, c in dep_rows])}
<h3>威胁模型与残余风险登记</h3>
{table(["ID", "级别", "风险", "发布影响"], [[esc(a), esc(b), esc(c), esc(d)] for a, b, c, d in risk_rows])}
<p class="muted">完整威胁—控制矩阵见 <code>docs/development/P15/threat-model.md</code>；依赖清单见 <code>dependency-audit.json</code>。</p>
</section>

<h2>十、测试日志与原始失败摘要</h2>
<section>
<ul>
<li>FastAPI：<code>pytest-full.log</code> — 245 passed, 13 skipped, 104 warnings, 4 subtests passed (81.13s)。含 P15 安全测试 7 passed。</li>
<li>Web：<code>web-test.log</code> 5 passed；<code>web-build.log</code> 成功；<code>web-browser.log</code> Chrome 6 PASS + 1 FAIL（缓存头，真实缺陷）。</li>
<li>Android：<code>android-build.log</code> BUILD SUCCESSFUL；<code>android-lint.log</code> BUILD SUCCESSFUL；<code>android-manifest-check2.log</code> 清单核查。</li>
<li>部署/停止：<code>deploy-test.log</code>、<code>stop-test.log</code>、<code>stop-guard-test.log</code>；停止脚本拒绝终止伪造 PID 的无关进程。</li>
<li>秘密扫描：<code>secret-scan.json</code> — 46 文件，真实 .env 密钥命中 0、密码模式命中 0；隔离日志扫描无测试密码/令牌/JWT。</li>
<li>失败与修复：logout 测试缺请求体 422→补请求体后通过；E2E 修正 P14 events 返回结构、公开题创建角色（content_editor/admin）与自审路径；部署健康等待补 X-Client-Token 与 SQLite 父目录后通过；Playwright 默认浏览器缺失改用系统 Chrome。未删测试或降断言。</li>
</ul>
</section>

<h2>十一、交付物、APK、SHA256 与使用说明</h2>
<section>
{table(["产物", "路径", "大小", "SHA256 / 摘要", "说明"], artifacts_rows)}
<h3>使用说明（摘要）</h3>
<ul>
<li>Debug APK：仅 Android 开发调试安装；含既有 v1.7.2 功能；SHA256 可在 Windows 用 <code>certutil -hashfile outputs\\P15\\apk\\WordFlow-P15-debug.apk SHA256</code> 核对（清单为小写十六进制）。</li>
<li>Release：必须配置正式 keystore 重新签名并在真机完成 P15-13 后才能作为正式包，当前未签名包不可安装。</li>
<li>部署：复制 <code>outputs/P15/env/p15.env.example</code> 到受控位置填真实值 → <code>.\\tools\\p15-deploy.ps1 -AppEnv production -EnvFile &lt;file&gt; -BackendPort 8019 -WebPort 4173</code>；停止：<code>.\\tools\\p15-stop.ps1</code>（只停 PID 文件记录且归属校验通过的进程）。</li>
<li>灾备：<code>wordflow-backend/tools/p15_dr.py backup/restore/verify</code>；回滚优先恢复到迁移前备份并部署上一版本，不假设未经演练的降级。</li>
<li>全部交付位于 <code>outputs/P15/</code>、<code>docs/development/P15/</code>、<code>docs/acceptance/P15/</code>；本 HTML 内嵌截图，可离线直接打开。</li>
</ul>
</section>

<footer>WordFlow AI P15 · 本报告仅代表本地/隔离验证证据，不代表生产发布通过 · 生成于 {esc(now)}</footer>
</main></body></html>"""

    (ACC / "report.html").write_text(html_doc, encoding="utf-8")
    summary = {
        "generated_at": datetime.datetime.now(datetime.timezone.utc).isoformat(),
        "release_decision": "NOT_RELEASABLE",
        "reason": "Release 未签名、Android 原生 P13/P14 与设备验证缺失、PG/CloudBase 与 HTTPS/反代未验证、依赖漏洞扫描与 PyMuPDF 许可证未决、Web 缓存头缺失、P14 10万事件查询偏慢",
        "counts": {"pytest_passed": 245, "pytest_skipped": 13, "web_tests_passed": 5, "e2e_pass": 14, "migration_drill_pass": 1},
        "artifacts": manifest.get("artifacts", {}),
    }
    (ACC / "summary.json").write_text(json.dumps(summary, ensure_ascii=False, indent=2), encoding="utf-8")
    print(f"wrote {ACC / 'report.html'} bytes={(ACC / 'report.html').stat().st_size}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())