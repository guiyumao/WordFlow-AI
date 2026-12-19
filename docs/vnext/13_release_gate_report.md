# 发布门禁结果（G01–G14）

- 日期：2026-12-09
- 判定口径：只有具备**本轮实测证据**才算 PASS；沿用历史证据的一律降级。

| 门禁 | 要求 | 结论 | 证据 / 原因 |
|---|---|---|---|
| **G01** | Android 实际构建成功 | **PASS** | `./gradlew assembleDebug lintDebug --offline` → `BUILD SUCCESSFUL`；APK 安装并在 API 37 上冷启动 1456 ms |
| **G02** | 原有核心功能回归通过 | **PASS** | 仪器测试 47 项：38 通过 / 0 失败 / 9 跳过（8 项主题矩阵需「一次性 Android 用户」、1 项通知测试需 `POST_NOTIFICATIONS`）；JVM 24 项全通过 |
| **G03** | 真实词库满足最低可用范围 | **FAIL** | 仍为 10 词 / 6 包 / 22 关联，覆盖率 < 0.3%（`04_vocabulary_data_audit.md`） |
| **G04** | 题库来源准确 + 完整考试流程通过 | **FAIL** | 来源标签未冒充官方（合规），但只有 2 套结构示例 / 3 题 / 0 音频 / 0 主观题；来源枚举缺 3 类 |
| **G05** | FSRS 标准算法兼容证据完整 | **PARTIAL** | 公式层：1000 序列 / 6000 步与独立参考实现零差异（PASS）；与上游 `py-fsrs` 二进制对齐 **BLOCKED**（无外网） |
| **G06** | 真实 AI 模型完成实际调用 | **BLOCKED** | 无 LLM 凭证（仅 `.env.example`），未调用、未伪造结果 |
| **G07** | 真实语音链路完成验证 | **BLOCKED** | TTS 已在本机实测可用（`Sucessfully bound to com.google.android.tts` + en-us 语音包加载，见 `08_voice_validation_report.md`）；**录音与 ASR 无任何实现**，无麦克风真机，故整条链路未验证 |
| **G08** | 学习计划与统计跨模块一致 | **PARTIAL** | 存在 `learning_plan`（活跃词包 / 每日新词 / 每日复习 / 目标考期）并被首页真实渲染；但**无每日任务实体、无调整原因、无统一学习事件**，且单行表覆盖写导致**历史目标丢失**（`09_learning_closed_loop_report.md` §2.1） |
| **G09** | 八套主题核心页面适配通过 | **PARTIAL** | 8 套全部保留；41 个对比度问题修复为 0 并有 JVM 守卫；**8×25 页面矩阵本轮未能重跑**（模拟器只有 owner 用户，`ThemePageMatrixTest` 要求 disposable user），历史 200 张截图不适用于新配色 |
| **G10** | 数据库迁移与备份恢复通过 | **PASS（迁移）** | Room v1–v12 → **v13** 共 12 条路径全部通过；`v13` schema 已导出；JSON 备份/恢复由既有 `ExamAndBackupTest` 覆盖并通过 |
| **G11** | 关键数据安全与隐私检查 | **PARTIAL** | 已核实：备份规则排除的 `wordflow_ai.db{,-wal,-shm}` 与设备真实文件名一致；JSON 备份按白名单只导出 `theme_mode`，测试含 `assertFalse(backup.contains("source-test-token"))` 且恢复不覆盖目标凭证。未做：运行时备份内容验证（无可用 transport）；凭证仍与学习数据同库同表（`11_security_backup_report.md`） |
| **G12** | 十二条核心业务闭环完成验收 | **FAIL** | 仅 E2E-02/03/05/06/11 有部分证据，E2E-01/04/07/08/09/10/12 无（详见 `14_final_acceptance.md`） |
| **G13** | Lint 无阻塞错误、无新增未处理高风险警告 | **PASS** | 0 error / 360 warning；无安全类；`DefaultLocale`、`SmallSp` 已修复；未使用 baseline/全局抑制 |
| **G14** | 性能满足预先记录的合理基线 | **PARTIAL** | 只有 Debug 冷启动 1456 ms 一个数字；无 Release 对照；无真实规模词库性能数据 |

## 汇总

| 状态 | 数量 | 门禁 |
|---|---:|---|
| PASS | **4** | G01 G02 G10 G13 |
| PARTIAL | **5** | G05 G08 G09 G11 G14 |
| FAIL | **3** | G03 G04 G12 |
| BLOCKED | **2** | G06 G07 |
| NOT_IMPLEMENTED | **0** | — |
| 合计 | **14** | G01–G14 |

> 上一版此处写「PASS 5」但只列出 4 项，且未计入 G08 之外的合计，属笔误，本版已按实际逐项重算（4+5+3+2=14）。

**存在 3 项 FAIL、2 项 BLOCKED，不能宣称完整发布候选。**
