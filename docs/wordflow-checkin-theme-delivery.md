# WordFlow AI 增量交付说明：签到系统 · 成就体系 · Java 主题引擎

> 本文件只记录**已实现并已在设备/测试中验证过**的内容；未验证或未实现的部分集中列在第 9 节，不作完成标记。
> 技术栈保持原状：Java + XML（无 Kotlin/Compose）、Room、Navigation 五栏、FastAPI 后端不变。

## 1. 交付概览

| 项目 | 结果 |
| --- | --- |
| Debug 构建 | `BUILD SUCCESSFUL`（`:app:assembleDebug`） |
| Release 构建（R8） | `BUILD SUCCESSFUL`（`:app:assembleRelease`，含 `minifyReleaseWithR8`） |
| 单元测试 | 18 / 18 通过 |
| 仪器化测试（模拟器 Android 17 / API 36） | 18 / 18 通过 |
| Room 版本 | v10 → v11（`MIGRATION_10_11`，`exportSchema=true`，`app/schemas`） |
| 删除数据库 | 无，迁移保留全部学习数据 |
| 主题数量 | 8 套 + 跟随系统 |

## 2. 工程检查结论（改前）

- 五栏导航定义在 `activity_main.xml`（`BottomNavigationView` + `NavHostFragment`），实际业务页在 `ui/home|vocab|exam|ai|profile`。
- 改前主题只有 `values/themes.xml` 的 light/dark 两套 + `values-night`，颜色大量硬编码为 `@color/wf_*`，没有主题属性层。
- 首页 `fragment_home.xml` 没有签到入口，统计口径散落在各 DAO。
- 结论：签到、成就、主题三块都是**空位**，不需要重建已有业务，只做增量。

复用而非重建的部分：
- `AppDatabase` 单例 + 既有 `MIGRATION_1_10` 链，新增迁移接在其后。
- `AppExecutors`、`WordFlowApp` 仓储入口、`LearningBackupRepository` 备份表清单。
- 既有 `review_log` / `exam_attempt` / `ai_practice_record` / `study_session` 作为唯一统计来源。

## 3. 数据层与迁移

### 3.1 新增表（v11）

| 表 | 关键约束 | 说明 |
| --- | --- | --- |
| `check_in_record` | `check_in_date` **唯一索引** | 每天至多一行；`insert` 用 `OnConflictStrategy.IGNORE`，返回 `-1` 表示重复签到 |
| `achievement` | `code` 主键 | 成就定义（13 条，迁移时播种） |
| `user_achievement` | `achievement_code` 唯一索引 + 外键级联 | 解锁状态、解锁时间、进度 |

### 3.2 迁移要点

- `MIGRATION_10_11`：建三张表 + 索引 + 播种 13 条成就定义，**不 DROP 任何既有表**。
- `LearningBackupRepository`：新表加入必需表清单，同时增加 `OPTIONAL_TABLES` 兼容升级前的旧备份文件。
- `ReviewPersistenceTest` 已把迁移链补到 11，断言版本号 11。

### 3.3 统计口径（不造假）

所有数字来自真实表：`review_log`（评分）、`exam_attempt`（已提交真题）、`ai_practice_record`（AI 学习次数）、`study_session`（时长）。签到本身**只影响签到指标**，不代表完成任务——首页目标卡明确写“签到不等于完成任务”。

## 4. 签到系统

- **首页融合式卡片**：今日状态 + 连续天数 + 本月天数 + 最近 7 天动态日期条（真实日期、真实签到状态）+ 今日目标进度 + 「查看签到日历」入口。
- **签到交互**：`Vibrate` 轻振 + `ParticleBurstView` 粒子（挂在 decor 层，结束自移除）+ 数字递增 + `BottomSheetDialog` 弹层（连续/本月/总签到/新解锁成就/双语励志语）。
- **独立日历** `CheckInCalendarActivity`：月切换、返回本月（已在当前月时自动隐藏）、7 列周表头、动态建行、日期圆点表示当天有真实学习、日期详情弹窗、下方成就列表。
- **连续算法** `StreakCalculator`（纯 Java，可单测）：当前连续允许“昨天签了今天还没签”仍算存活；历史最长独立计算；跨月跨年、漏签、去重、未来日都有用例覆盖。
- **时区统一**：`DayKeys` 统一 `yyyy-MM-dd` key 与日/月区间毫秒，全部基于同一 `ZoneId`。
- **重复/未来签到**：唯一索引 + `exists()` 双保险；未来日期只提示“不可提前签到”，不写库。
- **重启恢复**：全部状态来自 Room，冷启动直接还原；`assembleRelease` 与冷启动均在设备上验证过。

## 5. 成就系统

- 13 项：初次打卡、连续 3/7/15/30/100 天、掌握 100/500/1000 词、完成 1/10/50 套真题、50 次 AI 学习。
- 进度全部由真实数据推导（最长连续、掌握词数、已提交真题、AI 会话数）。
- 已解锁的成就**只增不退**（进度回退不会撤销已解锁状态与解锁时间）。
- 列表展示进度条 + `n/target`，点击详情显示描述、当前进度、解锁时间。

## 6. 签到提醒

- `WorkManager` 单次任务 + 唯一任务名 `REPLACE`，worker 执行后**自续期**到次日，因此**不申请精确闹钟权限**。
- 已签到当天不推送（worker 内查库）；关闭开关即取消任务。
- 通知渠道 `checkin_reminder`，点击深链进首页并自动打开签到日历（`EXTRA_OPEN_CHECKIN`）。
- `POST_NOTIFICATIONS` / `VIBRATE` 权限已声明；运行时权限只在用户主动开启提醒时申请。

## 7. Java 主题引擎与八套主题

- 8 套：深蓝科技（默认）、清新浅色、森林绿意、樱花粉暖、极简灰白、护眼墨绿、暖色纸质、梦幻紫渐变。
- **属性层**：`res/values/attrs.xml` 定义 22 个 `wf*` 颜色属性 + `wfThemeId`；`theme_palettes.xml` 每套主题落到具体 `@color/t_<theme>_<key>`；`themes.xml` 里每个主题同时设置 `wf*` 属性**与** Material 角色（`colorPrimary`/`colorSurface`/`colorOnSurfaceVariant`/`colorOutline` 等）。
  - 这一层是踩坑后定稿的：最初 Material 组件按资源 ID 解析 `?attr` 导致 `BottomNavigationView` 抛 `Resources$NotFoundException`，改成「属性给自绘/自定义布局用，Material 角色给组件用」后稳定。
- **作用域**：`ThemeManager.apply(activity)` 在 13 个 Activity 的 `super.onCreate` 前执行；`WordFlowApp` 注册 `ActivityLifecycleCallbacks` 在 `onActivityResumed` 补 `applyChrome` 与 `syncThemeIfNeeded`，因此**所有页面**（含 Activity 级页面：词汇详情、答题、AI 对话、日历、设置）都跟随主题。
- **动态背景** `ThemeBackgroundView`：8 种专属绘制（星空/光晕/花瓣/山林/云朵/墨绿光/纸纹/极简线），不可见时暂停动画。
- **设置页** `ThemeSettingsActivity`：四模式预览（首页/词汇/真题答题/AI 对话，矢量绘制）、8 张主题卡（色板、当前使用/预览中）、应用、恢复默认、跟随系统、动态背景/界面动画/触觉反馈/减少动态效果四个开关、玻璃强度/卡片透明度/字号/行距四个滑杆。
- **持久化**：SharedPreferences `wordflow_appearance`，同步读取 → `onCreate` 前 `setTheme`，避免闪一下默认主题；已用「切主题 → 强杀进程 → 冷启动」实测仍是所选主题。

## 8. 本轮实测发现并修复的缺陷

1. **成就状态从未落库（严重）**
   `user_achievement` 用 `@Upsert` + 自增主键：冲突发生在 `achievement_code` 唯一索引上，Room 生成的回落语句是 `UPDATE ... WHERE id = 0`，命中 0 行且不报错，导致 13 条状态永远是迁移播种的 `0/0`（签到弹层只在内存里算出“解锁”）。
   改为 `updateUserState(code,...) → int` + `insertUserState(...)`，未命中再插入；并补 `CheckInDaoTest.achievementStateIsWrittenAndUpdatedByCode` 作为回归护栏。修复后列表正确显示“已解锁 / 1-3 / 1-7 / 1-15 / 1-30”。
2. **日期详情弹窗双层背景**：`AlertDialog` 默认窗口背景与卡片背景叠加成错位矩形。改为窗口背景透明 + 卡片四角圆角（新增 `bg_dialog_wf.xml`）+ 窗口宽度收 48dp。
3. **弹窗按钮样式跑偏**：默认 Material 按钮底色与主题强调色冲突，改为主题渐变胶囊 + `wfOnPrimary` 文字。
4. **未来日期状态色硬编码**：`android.R.color.darker_gray` → `palette.textHint`。

## 9. 未验证 / 已知限制（不标记完成）

1. **FastAPI 后端未联调**：本机未启动后端，AI 六模块与云同步接口没有做真实联网端到端验证（页面渲染已验）。统计页「综合能力分析与薄弱点建议」停留在“正在加载学习诊断…”。
2. **音频播放状态**：主题热切换时 TTS 播放是否中断**未做端到端验证**（代码上 Activity 重建走系统状态保存，但没有实测播放中的切主题）。
3. **提醒精度**：用 WorkManager 普通任务，实际到达时间可能比设定晚数分钟；这是刻意不申请精确闹钟权限的代价。
4. **浅色主题强调色小字对比度**：accent（如整理标签、`本月 n 天`、链接词）在浅色卡面上约 2.8–3.2:1，低于 WCAG AA 的 4.5:1；因为色值来自你给定的色板，未擅自改动。`ThemeEngineTest` 只对 `textPrimary` 断言 ≥4.5、`textSecondary` 断言 ≥2.6。
5. **统计页空态**：无学习记录时柱状图为 0 高，图表区几近空白，未补“暂无数据”文案。
6. **横屏答题页**：内容与底部按钮偏拥挤（可滚动查看），未做横屏专属布局。
7. **日历文案**：浏览其他月份时左上角仍写“本月累计”，实际指当前展示月份，未改文案。
8. **后端地址**：仍为 `http://10.0.2.2:8000/`（模拟器默认），未改成真实服务地址。

## 10. 文件清单

### 新增 Java（`app/src/main/java/com/myapp/myapplication/`）

- `core/checkin/StreakCalculator.java`
- `core/time/DayKeys.java`
- `core/theme/ThemeType.java`、`ThemePreferences.java`、`ThemeManager.java`、`ThemePalette.java`、`ThemeBackgroundView.java`、`ThemePreviewView.java`
- `core/ui/ParticleBurstView.java`
- `data/local/entity/CheckInRecordEntity.java`、`AchievementEntity.java`、`UserAchievementEntity.java`
- `data/local/dao/CheckInDao.java`、`AchievementDao.java`、`StudyStatsDao.java`
- `data/repository/CheckInRepository.java`
- `ui/checkin/CheckInCalendarActivity.java`
- `ui/settings/ThemeSettingsActivity.java`
- `worker/CheckInReminder.java`、`CheckInReminderWorker.java`

### 修改 Java

- `WordFlowApp.java`（主题 install + 生命周期回调 + 提醒排程）、`MainActivity.java`（setTheme + 深链）
- 其余 12 个 Activity：注入 `ThemeManager.apply(this)`
- `data/local/db/AppDatabase.java`（`version = 11`、3 实体 3 DAO、`MIGRATION_10_11`）
- `data/repository/LearningBackupRepository.java`（备份表 + 旧备份兼容）
- `ui/home/HomeFragment.java`、`ui/profile/ProfileFragment.java`（重写）
- 10 个文件：`getColor(R.color.wf_*)` → `themeColor(R.attr.wf*)`
- `ui/ai/AIStoryActivity.java`、`ui/ai/AIReadingActivity.java`（字号/行距偏好）

### 新增资源

- `values/attrs.xml`、`values/theme_palettes.xml`、`values/themes.xml`（重写）、`color/wf_nav_item.xml`
- drawable：`bg_checkin_orb`、`bg_checkin_action`、`bg_checkin_done`、`bg_progress_wf`、`bg_sheet_wf`、`bg_dialog_wf`、`bg_chip_wf`、`bg_legend_done`、`bg_legend_today`、`bg_checkin_day`、`ic_flame`、`ic_check_circle`、`ic_calendar`、`ic_back`
- layout：`item_checkin_day`、`item_calendar_day`、`item_achievement`、`item_theme_card`、`dialog_checkin_result`、`dialog_day_detail`、`activity_checkin_calendar`、`activity_theme_settings`
- 重写：`fragment_home.xml`、`fragment_profile.xml`、`activity_main.xml`
- 删除：`values-night/themes.xml`（与主题引擎冲突）
- `AndroidManifest.xml`：`POST_NOTIFICATIONS`、`VIBRATE`，注册两个新 Activity
- `app/build.gradle.kts` + `gradle/libs.versions.toml`：`androidTest` assets 指向 `schemas`；`room-testing`、`work-testing`、`androidx.test:rules`

### 测试

- 单元：`StreakCalculatorTest`(7)、`DayKeysTest`(4)、`FsrsSchedulerTest`(6)、`ExampleUnitTest`(1)
- 仪器化：`CheckInDaoTest`(4)、`CheckInMigrationTest`(1)、`CheckInReminderTest`(2)、`ThemeEngineTest`(2)、`ReviewPersistenceTest`(5)、`ExamAndBackupTest`(3)、`ExampleInstrumentedTest`(1)

## 11. 截图索引（`docs/screenshots/`）

| 文件 | 内容 |
| --- | --- |
| 01-home-tech-dark | 深蓝科技首页（签到卡 / 7 天条 / 目标 / 计划 / 周统计） |
| 02-checkin-result-sheet | 签到成功弹层（连续、本月、总签到、解锁成就、励志语） |
| 03-checkin-calendar | 学习日历（统计头 + 月切换 + 网格 + 成就列表） |
| 04-day-detail-dialog | 日期详情：已签到、尚未学习 |
| 05-future-date-dialog | 未来日期：不可提前签到 |
| 06-month-cross-year | 切到 2027 年 1 月（跨年） |
| 07-theme-settings | 主题与风格（预览 + 8 卡） |
| 08-theme-settings-display | 开关与四个滑杆、恢复默认 |
| 09-preview-exam / 10-preview-ai | 四模式预览中的真题、AI 对话 |
| 11–17 | 8 套主题首页：浅色 / 森林 / 樱花 / 极简 / 墨绿 / 纸质 / 梦幻紫（深蓝见 01） |
| 18-vocab-light、19-word-detail-light | 词汇列表、单词详情（浅色） |
| 20-exam-list-light、21-exam-session-light | 真题列表、答题页（浅色） |
| 22-exam-state-after-recreate | 旋转（配置变更重建）后选项 B 仍选中、倒计时继续 |
| 23-ai-hub-light、24-stats-light | AI 学习中心、学习数据中心（浅色） |
| 25-profile-dark | 我的页面（深色） |
| 26-theme-after-cold-start | 强杀进程后冷启动仍是樱花粉暖（主题持久化） |
