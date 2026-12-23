#!/usr/bin/env python3
"""根据本轮 P12 实测 JSON 生成 HTML 验收报告（不联网，不含账号口令）。"""
import json, html
from pathlib import Path
ROOT = Path(__file__).resolve().parents[2]
OUT = ROOT / "docs" / "acceptance" / "P12"
live = json.loads((OUT / "p12-live-results.json").read_text(encoding="utf-8"))
audit = json.loads((OUT / "audit-summary.json").read_text(encoding="utf-8"))
mismatch = json.loads((OUT / "mismatch-missing.json").read_text(encoding="utf-8"))
shots = sorted(p.name for p in (OUT / "screenshots").glob("*.png"))

biz = [
 ("P12-01","strong wind / wind the USB cable 同词异义资源区分","PASS（Web+后端）","锁定隐藏；答后分别展示 a-wind-windsock@1 与 a-wind-coil@1、各自音频；无交叉串图。"),
 ("P12-02","同短语、不同例句绑定不同资源，逐阶段核对资源 ID","PASS（Web+后端）","understand/review → a-test-loop@1；recall/transfer → a-test-spool@1；改句阻断/重绑/diff 后端单测通过。"),
 ("P12-03","管理端上传、发布、双端展示、改版、回滚、下架","PASS（Web+后端；Android 未测）","真实 UI 走完上传→审核→绑定→发布→v2 替换/审核/重绑/发布→diff→回滚 v1→下架消失；后端另测许可撤销阻断回滚。"),
 ("P12-04","答题前隐藏、答题后展示媒体；缺图/损坏音频/错误视频/TTS 失败/权限拒绝","PASS（Web；Android 未测）","locked DOM 无媒体；损坏音频+视频 409 回退文字/TTS；禁用 TTS 与麦克风拒绝均有明确提示；不显示声学评分；提示后成绩如实标记。"),
 ("P12-05","快速切换 30 次：错图、叠播、后台播放、内存与资源释放","PASS（Web；Android 未测）","maxConcurrent=1；后台 hidden 暂停；切换后 playing/objectURL 归零；堆增量约 0.6–0.8MB（单轮观测）。"),
 ("P12-06","离线下载、断网、恢复、清理、低空间、切换账号","PASS（Web；Android 未测）","预取 2 项→拦截媒体并刷新仍离线回放；低空间/校验失败/重试/取消/Wi-Fi 限制/退出中止均实测。"),
 ("P12-07","抽查至少 20 场景或检查全部","PASS（样本不足，全部 5 个已发布场景 + 全量 legacy 清单核对）","P12 5 场景 20 阶段句子 20/20 有效；legacy 58 图+6 视频逐条核对但标记未绑定未复审，不计入覆盖。"),
 ("P12-08","来源授权与公开内容对应、统计未核实授权","PASS","P12 未核实授权 0；legacy 58 图/6 视频有元数据但未绑定 P12；Android res 5 文件与缓存审核底图 8 项缺授权元数据。"),
 ("P12-09","P11 推荐项进入确切场景并跨端检查结果","BLOCKED","QA 学生无 P11 薄弱项；Web 已接 open-p12 按钮；Android P11/P12 原生界面缺失，无法跨端验证。"),
]
status_cls = lambda s: "pass" if s.startswith("PASS") else ("blocked" if "BLOCKED" in s else ("fail" if s.startswith("FAIL") else "part"))

def esc(v): return html.escape(str(v))

rows_biz = "".join(f"<tr><td><b>{esc(a)}</b></td><td>{esc(b)}</td><td><span class='badge {status_cls(c)}'>{esc(c)}</span></td><td>{esc(d)}</td></tr>" for a,b,c,d in biz)
rows_live = "".join(f"<tr><td>{esc(r['status'])}</td><td>{esc(r['id'])}</td><td>{esc(r['name'])}</td><td class='mono'>{esc(r['detail'])}</td></tr>" for r in live.get("results", []))

c = audit["counts"]; iss = audit["issues"]; lic = audit["license_summary"]; cov = audit["coverage"]
cards = [
 ("P12 发布场景", f"{c['p12_scenes_published_clean']}/{c['p12_scenes_published']} 干净", "5 个已发布场景；p12-admin-ui 已下架不计"),
 ("P12 发布绑定", f"{c['p12_published_bindings_ok']}/{c['p12_published_bindings']} 有效", "逐句指纹/角色/许可/文件校验全部通过"),
 ("P12 阶段句子", f"{c['p12_stage_sentence_counts']}", "理解/回忆/迁移/复盘各 5 条"),
 ("P12 资源", f"{c['p12_assets_approved_current']}/{c['p12_assets_total']} 当前审核通过", f"共 {c['p12_asset_versions_total']} 个版本"),
 ("缺失 / 错配 / 损坏", f"{iss['missing_count']} / {iss['mismatches_count']} / {iss['corrupted_count']}", "重复 2 组为故意故障回退测试副本"),
 ("P12 未核实授权", f"{lic['p12_unverified_count']}", "legacy res 5 + 缓存审核底图 8 项未核实，不进学习端"),
 ("legacy 图片/视频", f"{c['legacy_scene_photos_present']} 图 / {c['legacy_clips']} 视频", "均未绑定 P12 scene/version/sense，需复审"),
 ("后端缓存 media/scene", f"{c['backend_scene_cache_files']} 文件 / {c['backend_scene_cache_bytes']} 字节", f"含 {c['backend_scene_cache_media_files']} 张媒体；audit index {c['backend_scene_cache_audit_index_entries']} 项"),
]
cards_html = "".join(f"<div class='card'><div class='k'>{esc(k)}</div><div class='v'>{esc(v)}</div><div class='s'>{esc(s)}</div></div>" for k,v,s in cards)
shot_html = "".join(f"<figure><a href='screenshots/{esc(n)}' target='_blank'><img loading='lazy' src='screenshots/{esc(n)}' alt='{esc(n)}'></a><figcaption>{esc(n)}</figcaption></figure>" for n in shots)

doc = f"""<!doctype html><html lang='zh-CN'><head><meta charset='utf-8'><meta name='viewport' content='width=device-width,initial-scale=1'>
<title>WordFlow AI P12 验收报告 · 图片、音频、视频与语境记忆</title>
<style>
:root{{--ink:#16202b;--muted:#5c6b7a;--line:#dfe5ec;--bg:#f5f7fa;--card:#fff;--ok:#0f7a43;--bad:#b42318;--blk:#8a5a00;--accent:#1e4e79}}
*{{box-sizing:border-box}}body{{margin:0;font-family:"Segoe UI","Microsoft YaHei",system-ui,sans-serif;color:var(--ink);background:var(--bg);line-height:1.6}}
header{{background:linear-gradient(120deg,#13293d,#1e4e79);color:#fff;padding:28px 32px}}header h1{{margin:0 0 6px;font-size:24px}}header p{{margin:2px 0;color:#d7e5f3;font-size:14px}}
main{{max-width:1180px;margin:0 auto;padding:22px}}section{{background:var(--card);border:1px solid var(--line);border-radius:12px;padding:18px 20px;margin:16px 0}}
h2{{margin:0 0 12px;font-size:18px;color:var(--accent)}}h3{{font-size:15px;margin:16px 0 8px}}
.cards{{display:grid;grid-template-columns:repeat(auto-fit,minmax(210px,1fr));gap:10px}}.card{{border:1px solid var(--line);border-radius:10px;padding:12px;background:#fbfcfe}}.card .k{{font-size:12px;color:var(--muted)}}.card .v{{font-size:19px;font-weight:700;margin:4px 0}}.card .s{{font-size:12px;color:var(--muted)}}
table{{width:100%;border-collapse:collapse;font-size:13px}}th,td{{border:1px solid var(--line);padding:8px;text-align:left;vertical-align:top}}th{{background:#eef2f7}}
.badge{{display:inline-block;padding:2px 8px;border-radius:999px;font-size:12px;font-weight:700;white-space:nowrap}}.pass{{background:#e4f5ea;color:var(--ok)}}.blocked{{background:#fff1d6;color:var(--blk)}}.fail{{background:#fde8e8;color:var(--bad)}}.part{{background:#e8eef5;color:var(--accent)}}
.mono{{font-family:Consolas,monospace;font-size:11px;word-break:break-all}}ul{{margin:6px 0 0 20px;padding:0}}li{{margin:3px 0}}
.shots{{display:grid;grid-template-columns:repeat(auto-fit,minmax(220px,1fr));gap:12px}}figure{{margin:0;border:1px solid var(--line);border-radius:10px;overflow:hidden;background:#fff}}figure img{{width:100%;height:150px;object-fit:cover;object-position:top;display:block}}figcaption{{font-size:11px;padding:6px 8px;color:var(--muted);word-break:break-all}}
.note{{background:#fff8e6;border-left:4px solid #d99a00;padding:10px 12px;border-radius:6px;font-size:13px;margin:10px 0}}
a{{color:var(--accent)}}code{{background:#eef2f7;padding:1px 5px;border-radius:4px;font-size:12px}}@media print{{body{{background:#fff}}section{{break-inside:avoid}}}}
</style></head><body>
<header><h1>WordFlow AI P12 验收报告</h1><p>图片、音频、视频与语境记忆 · 验收日期 2026-12-21</p><p>范围：Web 学习端 / Web 管理端 / FastAPI 后端 / 媒体审计；Android 原生端未完成并如实标为 BLOCKED / NOT TESTED</p></header>
<main>
<section><h2>1. 总体结论</h2>
<div class='cards'>{cards_html}</div>
<div class='note'><b>结论：</b>后端 6 个 P12 单测全部通过；Web 构建通过；真实后端浏览器验收 15 PASS / 1 BLOCKED（P12-09）/ 0 FAIL；媒体审计工具退出码 0（缺失/错配/损坏 0，P12 未核实授权 0）。<br><b>未完成：</b>Android P12 原生四阶段/媒体播放/离线管理/管理端未实现；C 盘可用约 {round(773017600/1024/1024)} MB，模拟器启动受阻；P12-09 因 QA 学生无 P11 薄弱项且 Android 缺界面而 BLOCKED。</div>
</section>
<section><h2>2. 必验业务链 P12-01…09</h2><table><thead><tr><th style='width:80px'>编号</th><th>验收项</th><th style='width:170px'>结果</th><th>证据摘要</th></tr></thead><tbody>{rows_biz}</tbody></table>
</section>
<section><h2>3. 浏览器真实后端验收明细（自动生成自 p12-live-results.json）</h2>
<table><thead><tr><th style='width:64px'>状态</th><th style='width:90px'>编号</th><th style='width:260px'>名称</th><th>证据/断言</th></tr></thead><tbody>{rows_live}</tbody></table>
</section>
<section><h2>4. 媒体审计（当前清单实时重算）</h2>
<ul>
<li>P12 发布库：资源 {c['p12_assets_total']} 个 / 版本 {c['p12_asset_versions_total']} 个；已发布场景 {c['p12_scenes_published']} 个（干净 {c['p12_scenes_published_clean']}），绑定 {c['p12_published_bindings_ok']}/{c['p12_published_bindings']} 有效；{c['p12_distinct_words']} 个词头 / {c['p12_distinct_senses']} 个义项。</li>
<li>缺失 {iss['missing_count']}、错配 {iss['mismatches_count']}、损坏 {iss['corrupted_count']}、重复 {iss['duplicates_count']}（均为故意故障回退测试副本）；P12 资源未核实授权 {lic['p12_unverified_count']}。</li>
<li>legacy 随包：{c['legacy_scene_photos_entries']} 张 scene_photos（存在 {c['legacy_scene_photos_present']}，first {c['legacy_scene_photos_stage_counts'].get('first',0)} / second {c['legacy_scene_photos_stage_counts'].get('second',0)}）、{c['legacy_clips']} 个视频片段（{c['legacy_clip_sentence_rows']} 条字幕行，{c['legacy_clips_total_bytes']} 字节，CC BY 3.0）；均未绑定 P12 scene/version/sense，标记 LEGACY_UNBOUND_REVIEW_REQUIRED，不计入 P12 覆盖。</li>
<li>其他未核实授权：{lic['android_res_unverified_count']} 个 Android res 媒体缺来源/作者/许可/依据；{lic['media_scene_cache_unverified_count']} 个后端自动审核候选底图（REJECTED_SEMANTIC）索引无 license/author/source。</li>
<li>词库清单：{c['vocab_manifest_packs']} 个 packs / 声明 {c['vocab_manifest_declared_words']} 词，状态 {c['vocab_manifest_status']}，目标 5000 状态 {c['vocab_manifest_target_status']}；未伪造官方词表。</li>
<li>后端 media/scene 缓存：{c['backend_scene_cache_files']} 个文件 / {c['backend_scene_cache_bytes']} 字节；index {c['backend_scene_cache_audit_index_entries']} 项；slots {c['backend_scene_cache_slots']} 个；未见自动过期清理实现。</li>
<li>覆盖率：P12 已发布场景可靠媒体 {cov['published_scene_with_reliable_media_ratio']}；有效绑定 {cov['published_binding_valid_ratio']}；legacy 图片绑定 P12 {cov['legacy_scene_photos_bound_to_p12']}；legacy 视频绑定 P12 {cov['legacy_clips_bound_to_p12']}。</li>
</ul>
<p>明细文件：<a href='media-inventory.json'>media-inventory.json</a> · <a href='source-license-table.csv'>source-license-table.csv</a> · <a href='mismatch-missing.json'>mismatch-missing.json</a> · <a href='audit-summary.json'>audit-summary.json</a> · 校验工具 <code>wordflow-backend/tools/p12_media_audit.py</code></p>
</section>
<section><h2>5. 缓存、内存与离线验证</h2>
<ul>
<li>Web Cache Storage <code>wordflow-p12-offline-v1</code>；key <code>p12:{{asset_id}}@{{version}}</code>；SHA-256 校验；容量上限/低空间/仅 Wi-Fi/取消/重试/清空实测通过。</li>
<li>断网（拦截 <code>/api/v1/p12/assets/**</code>）整页刷新后离线缓存回放成功；退出/卸载中止迟到下载且索引为空。</li>
<li>30 次快速切换：<code>maxConcurrent=1</code>；后台 hidden 后播放数 0；切阶段后 playingAudios=0、videoPlaying=0、liveObjectUrls=0；堆增量约 0.6–0.8MB（单轮，不声称无泄漏）。</li>
<li>损坏音频/视频（发布后磁盘破坏）由服务端每次校验拦截：文件接口 409，answer 返回 <code>checksum_mismatch</code> 并回退文字/TTS；测试后已恢复。</li>
</ul>
</section>
<section><h2>6. 截图证据（Web）</h2><div class='shots'>{shot_html}</div>
<p class='note'>Android 四阶段/小屏截图：<b>未生成</b>（Android P12 原生界面未实现，模拟器因 C 盘空间不足受阻，证据 <a href='emulator-blocked.log'>emulator-blocked.log</a>）。</p>
</section>
<section><h2>7. 依赖缺口与未完成项</h2>
<ul>
<li>Android P12 原生四阶段、媒体播放器、跟读录音、离线资源管理、管理端：未实现；未运行 Android 单测/APK/模拟器/真机。</li>
<li>P11 未完成项（不作为 P12 证据）：Android P11 原生界面、模拟器/真机受磁盘阻塞、AI real 付费模式未接入、memory_probability 恒 null、Firefox/WebKit 未测、压测未做。</li>
<li>P12-09：仅完成 Web P11→P12 事件接线；无 P11 薄弱项真实数据、无 Android 界面，BLOCKED。</li>
<li>未接入声学模型/转写模型：不显示声学评分；未做离线题目整包缓存；未做 Range 断点续传/移动端全屏横竖屏手势；未调用付费模型，无模型生成媒体进入发布库。</li>
</ul>
</section>
<section><h2>8. 交付物索引</h2>
<ul>
<li>验收总报告：<code>docs/acceptance/P12/00_验收总报告.md</code>；开发文档：<code>docs/development/P12/</code>（需求矩阵、架构与接口、离线说明、测试复现）</li>
<li>测试素材：<code>docs/acceptance/P12/test-media/</code>（含 test-media-sources.json）</li>
<li>原始结果：<a href='p12-live-results.json'>p12-live-results.json</a> · <a href='p12-live-run.log'>p12-live-run.log</a></li>
<li>打包输出与校验和：<code>outputs/P12/</code>；交接记录：<code>DEV_STATE.md</code> 末尾 P12 章节</li>
</ul>
</section>
</main></body></html>"""
(OUT / "acceptance-report.html").write_text(doc, encoding="utf-8")
print("wrote", OUT / "acceptance-report.html", "screenshots", len(shots))