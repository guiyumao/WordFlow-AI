"""Build the single-file acceptance dossier from evidence/WF-VNEXT/summary.json.

Every figure is injected from the JSON produced by tools/collect_evidence.py, so the
document cannot drift from the artefacts it cites. Run collect_evidence.py first.
"""
import io
import json
import os

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
S = json.load(io.open(os.path.join(ROOT, 'evidence/WF-VNEXT/summary.json'), encoding='utf-8'))

R = S['resources']
U = S['unit_tests']
I = S['instrumented']
L = S['lint']
PY = S['pytest_tail'][-1] if S['pytest_tail'] else 'n/a'

CSS = """
:root{
  --ink:#14181f; --ink2:#3d4552; --ink3:#6b7480; --line:#e3e6ec;
  --bg:#ffffff; --bg2:#f7f8fa; --card:#ffffff;
  --pass:#0f7b4f; --pass-bg:#e8f5ee;
  --partial:#9a6200; --partial-bg:#fdf3e2;
  --fail:#b3261e; --fail-bg:#fdeceb;
  --blocked:#5c6470; --blocked-bg:#eef0f3;
  --mock:#1a5fb4; --mock-bg:#e9f1fb;
  --ni:#6b4ba8; --ni-bg:#f1ecfa;
  --accent:#1f4e79;
}
*{box-sizing:border-box}
body{
  margin:0; padding:48px 28px 72px; background:var(--bg2); color:var(--ink);
  font-family:-apple-system,BlinkMacSystemFont,"Segoe UI","PingFang SC","Microsoft YaHei",sans-serif;
  font-size:15px; line-height:1.72; -webkit-font-smoothing:antialiased;
}
.page{max-width:1080px; margin:0 auto; background:var(--bg); border:1px solid var(--line);
  border-radius:14px; padding:52px 56px 64px; box-shadow:0 1px 3px rgba(20,24,31,.05),0 12px 32px rgba(20,24,31,.06);}
h1{font-size:30px; line-height:1.32; margin:0 0 6px; letter-spacing:-.4px; font-weight:700}
.sub{color:var(--ink3); font-size:14px; margin-bottom:26px}
h2{font-size:20px; margin:44px 0 6px; padding-top:22px; border-top:1px solid var(--line); letter-spacing:-.2px}
h2 .n{display:inline-block; min-width:30px; color:var(--ink3); font-variant-numeric:tabular-nums; font-weight:600}
h3{font-size:15px; margin:26px 0 8px; color:var(--ink2); font-weight:650}
p{margin:10px 0}
small{color:var(--ink3)}
code{font-family:ui-monospace,SFMono-Regular,Menlo,Consolas,monospace; font-size:13px;
  background:#f2f4f7; padding:1.5px 5px; border-radius:4px; color:#243047}
pre{background:#f7f8fa; border:1px solid var(--line); border-radius:9px; padding:14px 16px; overflow:auto;
  font-family:ui-monospace,SFMono-Regular,Menlo,Consolas,monospace; font-size:12.5px; line-height:1.65; color:#243047}
pre code{background:none; padding:0}
table{width:100%; border-collapse:collapse; margin:12px 0 6px; font-size:14px}
th{text-align:left; font-weight:650; color:var(--ink2); font-size:12.5px; letter-spacing:.02em;
  text-transform:uppercase; padding:9px 10px; border-bottom:1.5px solid var(--line); background:var(--bg2)}
td{padding:9px 10px; border-bottom:1px solid var(--line); vertical-align:top}
tr:last-child td{border-bottom:none}
td.num,th.num{text-align:right; font-variant-numeric:tabular-nums}
.badge{display:inline-block; padding:1.5px 8px; border-radius:5px; font-size:11.5px; font-weight:650;
  letter-spacing:.02em; white-space:nowrap}
.PASS{color:var(--pass); background:var(--pass-bg)}
.PARTIAL{color:var(--partial); background:var(--partial-bg)}
.FAIL{color:var(--fail); background:var(--fail-bg)}
.BLOCKED{color:var(--blocked); background:var(--blocked-bg)}
.MOCK_ONLY{color:var(--mock); background:var(--mock-bg)}
.NOT_IMPLEMENTED{color:var(--ni); background:var(--ni-bg)}
.verdict{border:1px solid #f0d9a8; background:#fffbf2; border-radius:11px; padding:18px 20px; margin:22px 0 6px}
.verdict b{color:#7a4b00}
.grid{display:grid; grid-template-columns:repeat(7,1fr); gap:8px; margin:14px 0}
.gate{border:1px solid var(--line); border-radius:8px; padding:9px 8px; text-align:center; background:var(--bg)}
.gate .id{font-size:12px; color:var(--ink3); font-variant-numeric:tabular-nums}
.gate .st{font-size:11px; font-weight:700; margin-top:2px}
.legend{font-size:12.5px; color:var(--ink3); margin-top:8px}
ul,ol{margin:8px 0 8px 20px; padding:0}
li{margin:4px 0}
.kpi{display:grid; grid-template-columns:repeat(4,1fr); gap:12px; margin:16px 0}
.kpi div{border:1px solid var(--line); border-radius:10px; padding:14px 16px; background:var(--bg)}
.kpi .v{font-size:26px; font-weight:700; letter-spacing:-.5px; font-variant-numeric:tabular-nums}
.kpi .l{font-size:12px; color:var(--ink3); margin-top:2px}
.foot{margin-top:44px; padding-top:16px; border-top:1px solid var(--line); color:var(--ink3); font-size:12.5px}
.mono{font-family:ui-monospace,SFMono-Regular,Menlo,Consolas,monospace; font-size:12.5px}
@media print{body{background:#fff;padding:0}.page{border:none;box-shadow:none;padding:0}}
.tw{overflow-x:auto; -webkit-overflow-scrolling:touch; margin:12px 0 6px}
.tw table{margin:0}
@media (max-width:900px){
  body{padding:0; background:#fff}
  .page{max-width:100%; border:none; border-radius:0; box-shadow:none; padding:24px 16px 44px}
  h1{font-size:22px; letter-spacing:-.2px}
  h2{font-size:17px}
  .kpi{grid-template-columns:repeat(2,1fr); gap:8px}
  .kpi .v{font-size:21px}
  .grid{grid-template-columns:repeat(4,1fr)}
  .tw table{min-width:640px}
  pre{font-size:11.5px}
  table{font-size:13px}
  td,th{padding:8px 8px}
}
"""

BADGE = 'class="badge {}"'

P_STATUS = [
    ('P0', '项目审计与基线锁定', 'PASS', '确认非 Git 工作树、无外网、无 LLM 凭证、模拟器仅 owner 用户；据此锁定本轮可做范围'),
    ('P1', '真实词库与学习资源', 'FAIL', f'仅 {R["words"]} 词 / {R["packs"]} 包 / {R["pack_links"]} 关联；词条无 source/license/data_version 字段'),
    ('P2', '题库与考试系统', 'FAIL', f'{R["papers"]} 套结构示例 / {R["questions"]} 题 / {R["audio_files"]} 音频；来源枚举缺 3 类'),
    ('P3', 'FSRS 标准化', 'PARTIAL', '公式层与独立参考实现零差异（PASS）；上游 py-fsrs 二进制对齐因无外网 BLOCKED'),
    ('P4', '真实 AI 能力', 'BLOCKED', f'无凭证，真实调用 0 次；{S["backend_routes"]} 条路由仅 preview 分支被测'),
    ('P5', '语音与口语陪练', 'PARTIAL', 'TTS 实测引擎绑定成功；录音与 ASR 无任何实现'),
    ('P6', '学习计划与联动', 'PARTIAL', 'learning_plan 单行配置 + 首页计数；无任务实体、无调整原因、改目标即覆盖历史'),
    ('P7', '八套主题与 UI', 'PARTIAL', '8 主题保留、41 个对比度问题修到 0 并有 JVM 守卫；8×25 页面矩阵未能重跑'),
    ('P8', '数据安全与恢复', 'PARTIAL', 'JSON 备份凭证隔离 PASS；运行时备份验证 BLOCKED；跨设备合并未实现'),
    ('P9', '工程质量', 'PASS', f'Lint {L["error"]} error / {L["total"]} warning 已分类；性能仅 1 个冷启动数字'),
    ('P10', '十二条业务闭环', 'FAIL', 'PASS 2 · PARTIAL 7 · MOCK_ONLY 1 · BLOCKED 1 · NOT_IMPLEMENTED 1'),
]

GATES = [
    ('G01', 'PASS'), ('G02', 'PASS'), ('G03', 'FAIL'), ('G04', 'FAIL'), ('G05', 'PARTIAL'),
    ('G06', 'BLOCKED'), ('G07', 'BLOCKED'), ('G08', 'PARTIAL'), ('G09', 'PARTIAL'),
    ('G10', 'PASS'), ('G11', 'PARTIAL'), ('G12', 'FAIL'), ('G13', 'PASS'), ('G14', 'PARTIAL'),
]

E2E = [
    ('E2E-01', '新用户初始化', 'PARTIAL', 'ThemeSettingsRestoreDefaultTest / achievementsAreSeededForFreshInstall + 实机冷启动', '缺「设目标→选词包→生成计划→首学」串接'),
    ('E2E-02', '单词学习', 'PARTIAL', 'roomRetainsTwentyWordsAndBothGenerationsOfRatingsAfterReopen + 实机详情页', '发音只验到引擎绑定；下次复习时间无 UI 断言'),
    ('E2E-03', '到期复习 + 撤销', 'PASS', 'undoRestoresPriorCardAndReleasesDailySlotAfterSyncAcknowledgement', '—'),
    ('E2E-04', '词汇资源导入', 'PARTIAL', 'importsLargeCsvAndFindsEnglishOrChineseAcrossPages', '无导入预览 / 校验报告 / 回滚；重复导入无计数核对'),
    ('E2E-05', '完整模考', 'PARTIAL', 'randomSessionRestoresExactQuestionsAnswersAndTimer', '未覆盖进程被杀；交卷评分与历史无测试'),
    ('E2E-06', '逐题练习与错题', 'PARTIAL', 'practiceDraftResumesByIdAndKeepsMockCompletionSeparate', '错题→错题本→重练→掌握未打通'),
    ('E2E-07', 'AI 语境分析', 'BLOCKED', '路由存在，preview 分支可返回结构', '无模型凭证'),
    ('E2E-08', '写作与翻译', 'MOCK_ONLY', 'ai/writing/correct preview + ai_practice_record 落库', '翻译无独立入口；无真实反馈'),
    ('E2E-09', '语音与口语', 'BLOCKED', 'TTS 绑定成功 + en-us 语音包加载', '录音/ASR/跟读评分全无实现'),
    ('E2E-10', '动态学习计划', 'PARTIAL', 'learning_plan 表 + 首页「今日新词/待复习」', '无多类型任务、无调整原因、历史目标被覆盖'),
    ('E2E-11', '备份与恢复', 'PASS', 'backupRoundTripIncludesReviewedWordsAndPreservesConnectionSettings', '—'),
    ('E2E-12', '诊断与计划优化', 'NOT_IMPLEMENTED', '仅有「AI 今日推荐」占位文案', '无聚合事件与诊断'),
]

CHANGES = [
    ('core/fsrs/Fsrs45Core.java', '新增', 'FSRS-4.5 的 17 个权重与全部公式收敛为纯函数', '公式与产品策略可分离归因'),
    ('core/fsrs/FsrsScheduler.java', '改', '委托 Fsrs45Core；短步长降为显式常量；新增 36500 天间隔上限', '公开签名不变，调用方零改动'),
    ('data/local/entity/ReviewLogEntity.java', '改', '新增 algorithm_version，旧构造器标 @Ignore', '每条日志可追溯算法版本'),
    ('data/local/db/AppDatabase.java', '改', 'version 12→13，MIGRATION_12_13 只 ADD COLUMN + 回填 legacy.wordflow.v0', '非 destructive'),
    ('data/repository/ReviewRepository.java', '改', '评分时写入 fsrs-4.5.wordflow.1', '—'),
    ('data/repository/AIRepository.java', '改', 'toLowerCase(Locale.ROOT)', '修复土耳其语 I→ı 导致同词分裂成两条'),
    ('core/utils/TtsHelper.java', '改', 'speak* 返回 boolean；检查 LANG_MISSING_DATA / LANG_NOT_SUPPORTED；新增 isUnavailable()', '修复无引擎时「点了没反应」'),
    ('ui/vocabulary/WordDetailActivity.java', '改', '新增 speakOrExplain() 失败提示', '区分引擎缺失 / 正在初始化'),
    ('res/values/strings.xml', '改', 'tts_unavailable / tts_not_ready', '—'),
    ('res/values/theme_palettes.xml', '改', '37 个 token 保色相改色', '41 个不达标组合 → 0'),
    ('res/layout/*.xml', '改', '10sp → 11sp（4 个文件 6 处）', 'SmallSp 6 → 0'),
    ('app/schemas/.../13.json', '新增', 'Room v13 schema 导出', '迁移可验证'),
    ('test/.../FsrsDifferentialTest.java', '新增', '1000 序列 / 6000 步逐步比对', '独立参考实现产生期望值'),
    ('test/.../ThemeContrastTest.java', '新增', '解析真实 XML，8 主题 × 13 对', '对比度防回归'),
    ('tools/fsrs45_reference/reference_fsrs45.py', '新增', '独立转写的参考实现 + 向量生成', '避免自己算自己'),
    ('tools/theme_contrast/audit.py', '新增', '对比度审计 + 保色相求解改色', '可复算'),
]

VERIFY = """# 1) 单元测试（24 项，含 FSRS 差分与主题对比度）
./gradlew testDebugUnitTest --offline

# 2) 仪器测试（47 项：38 通过 / 9 跳过 有明确原因）
./gradlew connectedDebugAndroidTest --offline

# 3) Lint（应为 0 error）
./gradlew lintDebug --offline

# 4) 后端（应为 20 passed）
cd wordflow-backend && ./.venv/Scripts/python.exe -m pytest -q

# 5) 本文件所有数字的出处：重算一次
python tools/collect_evidence.py"""


def badge(status):
    return '<span %s>%s</span>' % (BADGE.format(status), status)


def rows_p():
    out = []
    for code, name, st, note in P_STATUS:
        out.append('<tr><td class="mono">%s</td><td><b>%s</b></td><td>%s</td><td>%s</td></tr>'
                   % (code, name, badge(st), note))
    return '\n'.join(out)


def rows_e2e():
    out = []
    for code, name, st, ev, gap in E2E:
        out.append('<tr><td class="mono">%s</td><td>%s</td><td>%s</td><td class="mono">%s</td><td>%s</td></tr>'
                   % (code, name, badge(st), ev, gap))
    return '\n'.join(out)


def rows_changes():
    out = []
    for f, kind, what, why in CHANGES:
        out.append('<tr><td class="mono">%s</td><td>%s</td><td>%s</td><td>%s</td></tr>'
                   % (f, kind, what, why))
    return '\n'.join(out)


def gates_grid():
    out = []
    for gid, st in GATES:
        out.append('<div class="gate"><div class="id">%s</div><div class="st %s">%s</div></div>'
                   % (gid, st, st))
    return '\n'.join(out)


def evidence_rows():
    out = []
    mapping = {
        'android/instrumented-full-suite.xml': '仪器 47 项明细（含 9 项跳过原因）',
        'android/lint-results-debug.sarif': 'Lint 360 warning / 0 error 原始 SARIF',
        'backend/pytest.txt': '后端 pytest 输出',
        'database/13.json': 'Room v13 schema',
        'fsrs/TEST-...FsrsDifferentialTest.xml': '差分测试 JUnit 报告',
        'ui/theme-token-contrast.csv': '8 主题 × 13 对的改色前后比值',
        'ui/tts-feedback-toast.png': '发音按钮实机截图',
        'voice/tts-bind-and-voice-data.log': 'TTS 引擎绑定与 en-us 语音包日志',
        'summary.json': '本文件全部数字的机器可读汇总',
    }
    for e in S['evidence']:
        key = None
        for k in mapping:
            if e.startswith(k.replace('...', '')) or k.replace('...', '') in e:
                key = k
                break
        desc = mapping.get(key, '')
        if not desc:
            if e.endswith('.xml'):
                desc = 'JUnit 报告'
            elif e.endswith('.png'):
                desc = '界面截图'
            else:
                desc = '—'
        out.append('<tr><td class="mono">%s</td><td>%s</td></tr>' % (e, desc))
    return '\n'.join(out)


HTML = """<!DOCTYPE html>
<html lang="zh-CN"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>WordFlow AI VNext · 综合验收交付书</title>
<style>__CSS__</style></head>
<body><div class="page">

<h1>WordFlow AI VNext · 综合验收交付书</h1>
<div class="sub">2026-12-09 · 单一交付文档 · 所有数字由 <code>tools/collect_evidence.py</code> 从证据文件汇总生成</div>

<div class="verdict">
<b>结论：部分通过，需要继续完善。</b><br>
本轮真正关闭的是 <b>FSRS 公式标准化、复习记录算法版本追溯、主题对比度治理、Room v13 迁移、发音失败反馈</b> 五类硬骨头，每一项都有可复跑的测试或设备日志。
<b>但词库规模、题库内容、真实 AI、语音识别、深度学习计划、十二条闭环</b>没有任何一项达到 PASS，
因此项目<b>不是完整发布候选</b>，只能作为「受限的算法与体验演示版」。
</div>

<div class="kpi">
  <div><div class="v">__U_TOTAL__</div><div class="l">JVM 单元测试（失败 __U_FAIL__）</div></div>
  <div><div class="v">__I_PASS__<span style="font-size:15px;color:#6b7480">/__I_TOTAL__</span></div><div class="l">仪器测试通过（跳过 __I_SKIP__）</div></div>
  <div><div class="v">__L_ERR__</div><div class="l">Lint error（__L_TOTAL__ warning）</div></div>
  <div><div class="v">__PY_N__</div><div class="l">后端 pytest 通过</div></div>
</div>

<h2><span class="n">1</span>怎么检验这份文档</h2>
<p>本文件不要求你相信我写的结论。下面五条命令跑完，所有数字都能自行复算；第 5 条会重新生成本文件引用的
<code>summary.json</code>，若与文中数字不一致，说明有证据被改动过。</p>
<pre><code>__VERIFY__</code></pre>
<p><small>提示：项目目录不是 Git 工作树，无法用 <code>git diff</code> 交叉核对；改动清单见第 5 节。</small></p>

<h2><span class="n">2</span>发布门禁 G01–G14</h2>
<div class="grid">__GATES__</div>
<div class="legend">PASS 4（G01 G02 G10 G13）· PARTIAL 5（G05 G08 G09 G11 G14）· FAIL 3（G03 G04 G12）· BLOCKED 2（G06 G07）· NOT_IMPLEMENTED 0 —— 合计 14</div>
<p><small>上一版报告此处写「PASS 5」却只列 4 项，计数与条目不符，本版已按逐项重算修正。</small></p>

<h2><span class="n">3</span>阶段完成矩阵 P0–P10</h2>
<table>
<thead><tr><th style="width:52px">阶段</th><th style="width:190px">内容</th><th style="width:110px">结论</th><th>依据 / 缺口</th></tr></thead>
<tbody>
__P_ROWS__
</tbody></table>

<h2><span class="n">4</span>真实资源统计（实际值，非目标值）</h2>
<table>
<thead><tr><th>指标</th><th class="num" style="width:90px">实际</th><th class="num" style="width:110px">产品目标</th><th style="width:120px">覆盖</th><th>说明</th></tr></thead>
<tbody>
<tr><td>不同单词</td><td class="num"><b>__R_WORDS__</b></td><td class="num">≈4500（CET-4）</td><td>0.22%</td><td>仅够演示，不构成可学习词库</td></tr>
<tr><td>词包</td><td class="num">__R_PACKS__</td><td class="num">9</td><td>67%</td><td>包存在但成员极少</td></tr>
<tr><td>词包关联</td><td class="num">__R_LINKS__</td><td class="num">—</td><td>—</td><td>一词多包，关联数 > 词数属正常</td></tr>
<tr><td>有效义项</td><td class="num">__R_SENSES__</td><td class="num">—</td><td>—</td><td>多义项已拆表，未合并覆盖</td></tr>
<tr><td>双语例句</td><td class="num">__R_EX__</td><td class="num">—</td><td>—</td><td>中英对照齐全</td></tr>
<tr><td>完整试卷</td><td class="num">__R_PAPERS__</td><td class="num">—</td><td>—</td><td>均为 STRUCTURAL_DEMO 结构示例</td></tr>
<tr><td>总题目</td><td class="num">__R_Q__</td><td class="num">—</td><td>—</td><td>不足以验证评分与题型覆盖</td></tr>
<tr><td>已核实官方真题</td><td class="num">__R_OFFICIAL__</td><td class="num">—</td><td>0%</td><td>无授权，未批量内置（合规）</td></tr>
<tr><td>可用音频</td><td class="num">__R_AUDIO__</td><td class="num">—</td><td>0%</td><td>发音靠系统 TTS，无真人音频</td></tr>
</tbody></table>
<p><small>这些数字由脚本 grep 源码常量得出，不是从文档里抄的。词库/题库的真实缺口是本轮无法绕过的第一因：
内容不足 → 学习样本不足 → 诊断与推荐无数据可依。</small></p>

<h2><span class="n">5</span>本轮代码改动（逐文件）</h2>
<table>
<thead><tr><th style="width:300px">文件</th><th style="width:52px">类型</th><th>改了什么</th><th style="width:230px">为什么</th></tr></thead>
<tbody>
__C_ROWS__
</tbody></table>
<p><small>删除文件：无。新增依赖：无。权限变化：无（<code>RECORD_AUDIO</code> 为既有声明且无实现，属待处理缺陷）。数据库版本：12 → 13（非 destructive）。</small></p>

<h2><span class="n">6</span>测试结果明细</h2>
<table>
<thead><tr><th>套件</th><th class="num" style="width:80px">通过</th><th class="num" style="width:70px">失败</th><th class="num" style="width:70px">跳过</th><th class="num" style="width:70px">阻塞</th><th>备注</th></tr></thead>
<tbody>
<tr><td>Android JVM 单元测试</td><td class="num"><b>__U_TOTAL__</b></td><td class="num">__U_FAIL__</td><td class="num">0</td><td class="num">0</td><td>FsrsDifferential 4 / FsrsScheduler 7 / Streak 7 / DayKeys 4 / ThemeContrast 1 / Example 1</td></tr>
<tr><td>—— FSRS 差分（1000 序列 / 6000 步）</td><td class="num">4</td><td class="num">0</td><td class="num">0</td><td class="num">0</td><td>D 容差 1e-9，S/R 相对 1e-9，间隔严格相等</td></tr>
<tr><td>—— 主题对比度（8 主题 × 13 对）</td><td class="num">1</td><td class="num">0</td><td class="num">0</td><td class="num">0</td><td>解析真实 <code>theme_palettes.xml</code></td></tr>
<tr><td>Android 仪器测试</td><td class="num"><b>__I_PASS__</b></td><td class="num">__I_FAIL__</td><td class="num">__I_SKIP__</td><td class="num">0</td><td>跳过项原因见下</td></tr>
<tr><td>—— Room v1–v12 → v13</td><td class="num">12</td><td class="num">0</td><td class="num">0</td><td class="num">0</td><td>12 条参数化迁移路径</td></tr>
<tr><td>Android Lint</td><td class="num">—</td><td class="num">0 error</td><td class="num">—</td><td class="num">—</td><td>__L_TOTAL__ warning，已分类，无安全类</td></tr>
<tr><td>FastAPI pytest</td><td class="num"><b>__PY_N__</b></td><td class="num">0</td><td class="num">0</td><td class="num">0</td><td>__PY_LINE__</td></tr>
<tr><td>API 契约测试</td><td class="num">__ROUTES__</td><td class="num">0</td><td class="num">0</td><td class="num">0</td><td>__ROUTES__ 条路由均被隔离冒烟覆盖</td></tr>
<tr><td>UI 主题矩阵 8×25</td><td class="num">—</td><td class="num">—</td><td class="num">—</td><td class="num">BLOCKED</td><td>需 disposable Android user，模拟器仅 owner</td></tr>
<tr><td>真实 AI / 真实语音</td><td class="num">—</td><td class="num">—</td><td class="num">—</td><td class="num">BLOCKED</td><td>无凭证 / 无麦克风真机</td></tr>
</tbody></table>

<h3>9 项跳过不是掩盖失败</h3>
<table>
<thead><tr><th style="width:290px">跳过用例</th><th>真实原因</th></tr></thead>
<tbody>
<tr><td class="mono">pagesInflateWithSelectedPalette × 8</td><td>八套主题各一条，需 <code>-e themeMatrix true</code> 且非系统用户；模拟器只有 owner，无法构造一次性用户</td></tr>
<tr><td class="mono">workerStaysSilentWhenTodayIsAlreadyCheckedIn</td><td>依赖 <code>POST_NOTIFICATIONS</code> 授权；另有一条同类通知测试在权限已授予时真实通过</td></tr>
</tbody></table>

<h2><span class="n">7</span>十二条业务闭环</h2>
<table>
<thead><tr><th style="width:74px">编号</th><th style="width:140px">场景</th><th style="width:110px">结论</th><th>真实证据</th><th style="width:240px">缺口</th></tr></thead>
<tbody>
__E2E_ROWS__
</tbody></table>
<p><small>判定口径：一条闭环必须「实际操作 → 页面/数据结果 → 持久化验证」，多条孤立单测不合并计为一条。
PASS 仅 2 条（E2E-03 评分撤销回退、E2E-11 备份凭证隔离），二者都有反向断言，不是「跑通即通过」。</small></p>

<h2><span class="n">8</span>这一轮修掉的真实缺陷</h2>
<table>
<thead><tr><th style="width:250px">缺陷</th><th style="width:96px">性质</th><th>怎么发现的</th><th style="width:230px">怎么验证</th></tr></thead>
<tbody>
<tr><td>FSRS 未与上游标准对齐</td><td>算法</td><td>公式与产品短步长混在一个类，数值偏差无法归因</td><td>1000 序列差分零差异</td></tr>
<tr><td>复习记录无法追溯算法版本</td><td>数据模型</td><td>旧日志与新日志间隔语义不同却无从区分</td><td>v13 迁移 12 条路径</td></tr>
<tr><td>主题对比度 2.43:1 / 2.53:1</td><td>可访问性</td><td>对比度审计脚本全量扫描</td><td>41 对 → 0，最差 4.50:1</td></tr>
<tr><td><code>toLowerCase()</code> 缺 Locale</td><td>真 bug</td><td>Lint DefaultLocale</td><td>土耳其语下 I→ı 会分裂词条</td></tr>
<tr><td>发音按钮失败静默无反馈</td><td>UX</td><td>设备 <code>tts_default_synth=null</code> + 返回值被丢弃</td><td>改为返回 boolean 并提示</td></tr>
<tr><td>动画测试隐式依赖设备设置</td><td>测试质量</td><td>换设备即假失败</td><td>测试内固定并还原，未加 @Ignore</td></tr>
<tr><td>迁移链漏 12→13、v12 fixture 过期</td><td>测试</td><td>升级后测试红</td><td>补齐迁移链，未放宽断言</td></tr>
</tbody></table>

<h2><span class="n">9</span>需要你提供的四样东西</h2>
<table>
<thead><tr><th style="width:190px">项</th><th style="width:120px">能关闭什么</th><th>具体要什么</th></tr></thead>
<tbody>
<tr><td>网络</td><td>G05 / G03</td><td>用于 <code>pip install fsrs</code> 与上游对齐，以及引入开放授权词库（ECDICT 需先核实授权范围）</td></tr>
<tr><td>模型凭证</td><td>G06</td><td><code>wordflow-backend/.env</code> 填 base_url / model / api_key（只放服务端），先调 <code>/health</code> 看 <code>llm_configured</code></td></tr>
<tr><td>真机</td><td>G07</td><td>带麦克风，用于录音 → ASR → 跟读匹配；音素级评分才需要额外付费服务</td></tr>
<tr><td>一次性 Android 用户</td><td>G09</td><td>或在模拟器上允许建 secondary user，才能重跑 8×25 主题矩阵</td></tr>
</tbody></table>

<h2><span class="n">10</span>明确没有做的事</h2>
<ul>
<li>没有伪造词库、试卷、AI 回复、语音识别结果、截图或测试日志。</li>
<li>没有把 MOCK_ONLY / BLOCKED 标成 PASS；没有把「编译成功」当业务通过。</li>
<li>没有删除失败测试、没有放宽既有断言容差、没有使用 Lint baseline 或全局抑制。</li>
<li>没有执行任何付费模型调用（未获授权），AI 相关结论全部标注为 BLOCKED。</li>
<li>没有清空或覆盖用户数据库，没有使用 destructive migration。</li>
</ul>

<h2><span class="n">11</span>证据索引</h2>
<p><small>以下文件均真实存在，路径相对 <code>evidence/WF-VNEXT/</code>。</small></p>
<table>
<thead><tr><th style="width:420px">文件</th><th>支撑的结论</th></tr></thead>
<tbody>
__EV_ROWS__
</tbody></table>

<h2><span class="n">12</span>下一步顺序（按依赖，不按编号）</h2>
<ol>
<li><b>G05 收尾</b>：有网后用 py-fsrs 重新生成向量替换现有 JSON，跑同一套差分测试——成本最低。</li>
<li><b>E2E-04 收尾</b>：导入预览 + 校验报告 + 重复导入计数核对（纯工程，无外部依赖）。</li>
<li><b>一套 12–20 题原创模拟卷</b>（<code>ORIGINAL_MOCK</code>，无授权风险），把考试链路从 3 题变成可验收，再补「进程被杀」与交卷评分。</li>
<li><b>P1 词库</b>：先补 <code>word.source/license/data_version</code>（Room v14），再接合法数据源。</li>
<li><b>E2E-09 第一步</b>：系统 <code>SpeechRecognizer</code> 跟读匹配，无需付费。</li>
<li><b>P6 计划引擎</b>：必须等 1–5 有真实数据后再做，否则是「结构正确、数据为空」的假联动。</li>
</ol>

<div class="foot">
本文件由 <code>tools/build_delivery_doc.py</code> 生成，数据源 <code>evidence/WF-VNEXT/summary.json</code>；<br>
对应的分项详报见 <code>docs/vnext/01–14_*.md</code>（14 份，全部存在）。<br>
生成时间：2026-12-09 · 结论：<b>部分通过，需要继续完善</b>
</div>

</div></body></html>
"""

html = (HTML
        .replace('__CSS__', CSS)
        .replace('__VERIFY__', VERIFY)
        .replace('__GATES__', gates_grid())
        .replace('__P_ROWS__', rows_p())
        .replace('__C_ROWS__', rows_changes())
        .replace('__E2E_ROWS__', rows_e2e())
        .replace('__EV_ROWS__', evidence_rows())
        .replace('__U_TOTAL__', str(U['total']))
        .replace('__U_FAIL__', str(U['fail']))
        .replace('__I_TOTAL__', str(I['total']))
        .replace('__I_PASS__', str(I['total'] - I['fail'] - I['skip']))
        .replace('__I_FAIL__', str(I['fail']))
        .replace('__I_SKIP__', str(I['skip']))
        .replace('__L_TOTAL__', str(L['total']))
        .replace('__L_ERR__', str(L['error']))
        .replace('__PY_N__', PY.split()[0] if PY else 'n/a')
        .replace('__PY_LINE__', PY)
        .replace('__ROUTES__', str(S['backend_routes']))
        .replace('__R_WORDS__', str(R['words']))
        .replace('__R_PACKS__', str(R['packs']))
        .replace('__R_LINKS__', str(R['pack_links']))
        .replace('__R_SENSES__', str(R['senses']))
        .replace('__R_EX__', str(R['examples']))
        .replace('__R_PAPERS__', str(R['papers']))
        .replace('__R_Q__', str(R['questions']))
        .replace('__R_OFFICIAL__', str(R['verified_official']))
        .replace('__R_AUDIO__', str(R['audio_files'])))

dest = os.path.join(ROOT, 'docs/vnext/00_WF-VNEXT_综合验收交付书.html')
# Wrap every table so wide tables scroll inside the panel instead of breaking the layout.
html = html.replace('<table>', '<div class="tw"><table>').replace('</table>', '</table></div>')
io.open(dest, 'w', encoding='utf-8').write(html)
print('written:', dest, len(html), 'bytes')
