# Android 与 Web 数据同步能力矩阵（22 项）

状态定义：

- **已完成**：本轮在真实云端上做了双端实测并有证据（接口/截图/数据库）。
- **部分完成**：一端已有、或仅有后端接口/单端页面，另一端未做或未实测。
- **未实现**：至少一端没有对应功能入口，未做跨端验证。
- **未验证**：代码或接口存在但本轮未在设备/真实云端上实测。

后端同步底座（既有，P9 迁移至 CloudBase）：`POST /api/v1/sync/push`（带 `operation_id` 幂等登记到 `sync_operations`，变更写 `sync_changes`）、`GET /api/v1/sync/pull?cursor=&limit=`、`GET /api/v1/sync/status`、`POST /api/v1/sync/bootstrap`。Android 的 Room 本地库按账号分文件（`wordflow_ai_<md5(userId)>.db`），Web 端无本地库（仅 `sessionStorage` 存会话）。

| # | 数据项 | Android 端 | Web 端 | 后端 | P10 状态 | 说明 |
|---|---|---|---|---|---|---|
| 1 | 用户基本资料 | 登录/注册/`/auth/me` | 登录后头部显示用户名、角色 | `/auth/*` | 部分完成 | 双端同源 `/auth/me`；尚无资料编辑跨端同步 |
| 2 | 当前学习词书 | 有（Room） | 无入口 | 通用 sync | 未实现 | Web 无词书选择/展示 |
| 3 | 每日学习计划 | 有（每日目标） | 无修改入口 | 通用 sync | 未实现 | 需求「Web 修改学习计划 → Android 更新」未做（E2E-05 NOT TESTED） |
| 4 | 每日新词目标 | 有 | 无 | 通用 sync | 未实现 | 同上 |
| 5 | 每日复习目标 | 有 | 无 | 通用 sync | 未实现 | 同上 |
| 6 | 单词学习进度 | 有 | 无词汇学习 | `/reviews/submit`、sync | 未实现 | Web 无词汇学习闭环（E2E-02 NOT TESTED） |
| 7 | FSRS 复习状态 | 有（FSRS 调度） | 无 | 同上 | 未实现 | Web 未实现 FSRS，未做语义一致性复验 |
| 8 | 生词本 | 有 | 无 | 通用 sync | 未实现 | |
| 9 | 收藏单词 | 有 | 无 | 通用 sync | 未实现 | 需求「Web 收藏 → Android 同步」未做（E2E-03 NOT TESTED） |
| 10 | 错词记录 | 有 | 无 | 通用 sync | 未实现 | |
| 11 | 场景练习记录 | 上传 `platform=android`；同步中心「云端记录」拉取 | `POST /scene-practice`；学习记录 tab 分页 + `/sync/pull` 合并 | `/scene-practice`、`/sync/*`、`scene_practice_events` | **已完成** | 模拟器 + 浏览器 + 查库实测（E2E-07、E2E-08，截图 `p10-android-13-cloud-records-android-and-web.png`） |
| 12 | 场景掌握情况 | 场景练习两阶段结果本地上传 | 记录列表显示两阶段结果 | `scene_practice_events` | 部分完成 | 记录级可见；汇总「掌握度」页面未做 |
| 13 | AI 生成学习记录 | 既有本地历史 | 无 | 既有 AI 路由 | 未实现 | 跨端 AI 历史未做（E2E-17 NOT TESTED） |
| 14 | 每日签到 | 有，调用 `/checkins/today` | 学习中心签到卡片 `/checkins?tz=` + `POST /checkins/today?tz=` | `web_checkins.py` | **已完成** | 双端共用接口；Web 实测 W-05、Android 实测签到 1 天；重复签到不重复计数（E2E-04） |
| 15 | 连续签到 | 有（首页「连续学习 N 天」） | 签到卡片显示连续天数 | `/statistics/dashboard`、`/checkins` | **已完成** | A 账号 Android 签到后 Web 显示已签到与连续天数 |
| 16 | 学习日历 | 有 | 无 | — | 未实现 | Web 学习日历未做 |
| 17 | 学习时长 | 有本地统计 | 无 | — | 未实现 | |
| 18 | 学习统计 | 有统计页 | 学习中心「学习概览」展示 `/statistics/dashboard` 真实字段 | `/statistics/dashboard` | 部分完成 | Web 仅展示概览关键数，无完整统计图表 |
| 19 | 真题练习记录 | 有 | 无 | 既有 | 未实现 | Web 无真题入口 |
| 20 | 错题本 | 有 | 无 | 通用 sync | 未实现 | |
| 21 | 学习成就 | 有 | 无 | — | 未实现 | Web 无成就展示 |
| 22 | 用户偏好设置 | 有（本地设置） | 无 | `user_settings` 表 | 部分完成 | 表与账号隔离已有；Web 无设置页，跨端偏好修改未实测 |

## 数据一致性要求逐条对照

| 要求 | 现状 |
|---|---|
| 服务端权威来源 | 场景内容以 `editorial_scenes` 发布版本为权威；场景练习记录、签到以云端表为权威；Android 本地数据库按账号隔离为离线缓存 |
| 唯一 operationId | `/sync/push` 以 `operation_id` 登记 `sync_operations` 幂等；Web `/scene-practice` 用前端 UUID 作记录 id，重试同 id 不重复 |
| 幂等上传 / 批量同步 / 增量拉取 / 同步游标 | 后端 `/sync/push`（批量 changes）、`/sync/pull?cursor=`（`sync_changes` 游标）；Web 学习记录合并已实测；Android 同步中心已用游标（实测游标 1→0） |
| 离线待上传队列 / 断点恢复 | Android 既有离线库；E2E-12（断网学习→恢复自动上传无重复）**NOT TESTED** |
| 删除标记 / 多设备冲突 | 下架采用状态下线并让学习端缓存失效（E2E-10 已验证）；多设备并发冲突（E2E-13）NOT TESTED |
| 时区与跨天 | Web 签到传 `tz=`（浏览器时区）；Android 签到同日不重复；跨时区跨天边界未专项实测 |
| 避免重复计数 / 重复复习 / 旧设备覆盖 / 串号 | 签到唯一键、场景记录 UUID 幂等、账号库文件与缓存作用域隔离（E2E-14 实测不串号）；旧设备覆盖与多设备并发未专项实测 |
| FSRS 语义一致 | 本轮未触及 FSRS 代码，两端未做 Web FSRS，故未验证 |

## 结论

22 项中：**已完成 3 项**（场景练习记录、每日签到、连续签到），**部分完成 4 项**（用户资料、场景掌握、学习统计、偏好设置），**未实现 15 项**。核心闭环「管理端发布 → 双端展示 → 双端练习 → 双端互见记录 → 签到互通 → 账号隔离」已打通；词汇/FSRS/计划/收藏类跨端同步未在 Web 端实现，不宣称完成。