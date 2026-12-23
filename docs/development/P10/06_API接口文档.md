# P10 API 接口文档（FastAPI，基址 `http://127.0.0.1:8019`）

- 统一响应包装：`{"code": 0, "message": "ok", "data": …}`；业务错误 `code≠0`（HTTP 状态码随错误语义，如 401/403/404/409/422/500）。
- 鉴权：`Authorization: Bearer <access_token>`；access 过期用 `POST /api/v1/auth/refresh` 换新。
- 时间戳字段均为毫秒整数（如 `published_at: 1797781870389`）。
- 请求体/响应体示例中的 `<…>` 为占位说明，不含任何真实账号或密钥。

## 1. 健康检查

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/api/v1/health` | `data: {status:"healthy"|"degraded", db_ok, llm_configured, llm_model, app_version, app_env, data_backend, driver}` |
| GET | `/api/v1/health/live` | 存活探针 |
| GET | `/api/v1/health/ready` | 就绪探针：`data.status` 为 `ready` 或 `not_ready`（注意 DB 失败时 HTTP 仍为 200，需看 `data.status`） |

## 2. 认证 `/api/v1/auth`

| 方法 | 路径 | 请求体 | 响应 data | 备注 |
|---|---|---|---|---|
| POST | `/auth/register` | `{username, password, device:{device_id, device_name, platform, app_version}}` | `{user:{id,username,role,…}, access_token, refresh_token}` | 用户名唯一；role 默认 student |
| POST | `/auth/login` | `{username, password, device:{…}}` | 同上 | 写 `login_logs`、`auth_sessions`、`user_devices` |
| POST | `/auth/refresh` | `{refresh_token}` | `{access_token, refresh_token}` | 失败返回 401 |
| GET | `/auth/me` | — | 当前用户资料 | 需 Bearer |
| POST | `/auth/logout` | `{}` 或 `{refresh_token?}` | — | 撤销当前会话 |

## 3. 已发布场景（学习端可见内容）

| 方法 | 路径 | 参数 | 响应 | 说明 |
|---|---|---|---|---|
| GET | `/api/v1/scenes?limit=&offset=` | `limit` 默认 20（分页上限按服务端），`offset` | `data: {items:[{id, version, content, published_at}], total}` | 只返回 `status=published` 的场景当前发布版本；`content` 含 `target, phrase, meaning, scene, first, firstZh, second, secondZh, tip`；下架后该场景不再出现，详情 404；无需登录即可读（学习端登录态同样可读） |

## 4. 管理端场景工作流 `/api/v1/admin/scenes`（需 staff 角色）

通用请求体：`{revision: <当前修订号>, reason?: <原因>, version?: <目标版本>}`。并发保护：`revision` 不匹配返回 409（防覆盖他人修改）。

| 方法 | 路径 | 允许角色 | 说明 |
|---|---|---|---|
| POST | `/admin/scenes` | editor/admin | 新建草稿：`{target, phrase, meaning, scene, first, firstZh, second, secondZh, tip}` → `{id, status:"draft", revision:1, published_version:0}` |
| GET | `/admin/scenes` | staff | 列表（含状态/版本/修订号） |
| GET | `/admin/scenes/{id}` | staff | 详情（含各版本内容） |
| PUT | `/admin/scenes/{id}` | editor/admin | 编辑草稿；`offline` 场景返回 409「已下架场景请先重新上架，再修改」 |
| POST | `/admin/scenes/{id}/submit` | editor/admin | 提交审核 → `submitted` |
| POST | `/admin/scenes/{id}/approve` | reviewer/admin | 审核通过 → `approved`；编辑自审 → 403 `code 40311`「需要审核发布权限」 |
| POST | `/admin/scenes/{id}/reject` | reviewer/admin | 驳回，`reason` 必填 |
| POST | `/admin/scenes/{id}/publish` | admin/被授权者 | 发布当前内容为新版本 vN（`published_version` 递增，写入 `editorial_releases`） |
| POST | `/admin/scenes/{id}/rollback` | admin/被授权者 | `reason` 必填；`version` 指定目标旧版本；生成新版本内容等同目标版本 |
| POST | `/admin/scenes/{id}/unpublish` | admin/被授权者 | **P10 新增**；`reason` 必填（缺失 422 `code 42211`）；状态 → `offline`，学习端立即隐藏，版本历史保留 |
| POST | `/admin/scenes/{id}/relist` | admin/被授权者 | **P10 新增**；`offline` → `published`，版本号不变，学习端恢复展示 |
| GET | `/admin/scenes/{id}/audit` | staff | 操作审计（`editorial_scene_audit`） |

所有动作写 `editorial_scene_audit`。非 staff 调 `/admin/*` → 403。示例流转（实测）：

```
create 200 {id:1,status:draft,revision:1,published_version:0}
submit → {status:submitted,revision:2}
approve(reviewer) → {status:approved,revision:3}
publish(v1) → {status:published,revision:4,published_version:1}
GET /scenes → total 1, items[0].version=1
```

## 5. 场景练习、签到、统计、同步

| 方法 | 路径 | 请求体 / 参数 | 说明 |
|---|---|---|---|
| POST | `/api/v1/scene-practice` | `{id: uuid, scene_key, target, phrase, first_independent: bool, second_independent: bool, completed_at: <ms>}` | 需登录。`id` 为客户端生成的唯一 ID，同 id 重试幂等（不重复插入）；写 `scene_practice_events`（含 `platform`），同时经 sync 变更流可被 `/sync/pull` 拉取（`entity_type==='progress'`） |
| GET | `/api/v1/checkins?tz=Asia/Shanghai` | `tz` 浏览器 IANA 时区 | 当前用户签到状态：今日是否已签、连续天数、签到记录 |
| POST | `/api/v1/checkins/today?tz=Asia/Shanghai` | — | 今日签到；同日重复调用不重复计数 |
| GET | `/api/v1/statistics/dashboard` | — | 学习概览真实统计（Android 与 Web 学习中心共用） |
| POST | `/api/v1/reviews/submit` | 评分提交（既有 Android 词汇复习接口） | 写/更新 FSRS 复习状态 |
| POST | `/api/v1/sync/push` | `{operation_id, device_id, changes:[…]}` | 幂等：`operation_id` 已存在直接返回已登记结果；变更写 `sync_changes` |
| GET | `/api/v1/sync/pull?cursor=&limit=` | `cursor` 上次游标 | 返回增量变更与下一页游标；Web 学习记录合并 `entity_type==='progress'` |
| GET | `/api/v1/sync/status` | — | 服务端同步游标/状态（Web 学习记录页顶部展示，Android 同步中心使用） |
| POST | `/api/v1/sync/bootstrap` | — | 新设备首次全量引导 |

## 6. Android 侧调用

- `WordFlowApiService.publishedScenes(limit, offset)` → `GET /api/v1/scenes`（由 `PublishedSceneRepository` 逐页拉取，`PAGE_SIZE=200`、`MAX_PAGES=50`）。
- 场景练习上传、签到、同步中心使用上述同一套 REST 接口，服务器地址可在 App 内配置（默认 `http://10.0.2.2:8019/`，模拟器实测使用 `http://127.0.0.1:8019/` + `adb reverse`）。

## 7. 既有 AI 路由（本轮未改动，仅列明）

`/api/v1/ai/story`、`/api/v1/ai/extended`、`/api/v1/ai/exam`、`/api/v1/coach/*`、`/api/v1/exams/*`、`/api/v1/scene-image/*` 等；DeepSeek 配置沿用 Windows 加密存储，不进代码与日志。本轮未发起付费调用。

## 8. 错误码速查（P10 实测）

| 场景 | HTTP | code / message |
|---|---|---|
| 编辑尝试审核自己提交内容（approve） | 403 | `40311` /「需要审核发布权限」 |
| unpublish 缺少 reason | 422 | `42211` |
| 编辑 offline 场景 | 409 | 「已下架场景请先重新上架，再修改」 |
| 学生访问 `/admin/scenes` | 403 | 无权限 |
| CloudBase 网关超时 | 500 | 「服务暂时不可用，请重试。」 |