# 22 Android 崩溃修复记录（SyncCenterActivity）

## 现象
点击「我的 → 账号与数据同步」立即崩溃，前台回落其他 App。

## 堆栈
IllegalStateException: Cannot access database on the main thread
  UserSettingDao_Impl.getConnectionSettings
  RetrofitClient.resolveBaseUrl(RetrofitClient.java:40)
  AccountSession.currentServer
  SyncCenterActivity.refresh(:57) → onCreate(:41)

## 根因
UI 线程为了显示「当前服务器」直接读 Room；Room 默认禁止主线程查询。LoginActivity 的 tvServerInfo 同样会触发。

## 修复（Java，未改架构）
1. RetrofitClient 增加 `cachedBaseUrl` / `cachedClientToken` 内存缓存；`resolveBaseUrl` 主线程只读缓存，非主线程才查库并回填。
2. 新增 `warm(UserSettingDao)`，在 `WordFlowApp.onCreate` 与 `rebuildForAccount` 的 IO 线程预加载。
3. 新增 `updateConnectionCache(url, token)`，`SettingsRepository.saveConnection` 保存后同步缓存。
4. `createService` 改用缓存 token，避免主线程二次查库。

## 验证
assembleDebug BUILD SUCCESSFUL；重装 emulator-5556 后进入同步中心，页面正常显示：
「数据同步与服务器 / 当前账号：未登录（访客模式）/ 当前服务器：http://10.0.2.2:8002/ / 当前设备：android-…」，logcat crash buffer 无新记录。

---

# 第二轮：切号与同步链路上的 5 个真实缺陷（2026-12-12，emulator-5554）

## D1 服务器地址存在 Room 里，切号后丢失
- 现象：V1.3 每个账号独立 Room 库，`server_url` 存在 Room → 登录新账号后库里没有这一行，地址回落默认 `10.0.2.2:8002`，同步必然失败。
- 修复：新增 `core/session/ConnectionPrefs.java`（SharedPreferences `wordflow_connection` 存 `server_url` / `client_token`）；`RetrofitClient.warm()` 先读 prefs、再被 Room 行覆盖；`updateConnectionCache()` 同时落 prefs；`ProfileFragment` 默认值改用 `RetrofitClient.cachedBaseUrl()`。
- 验证：退出 A、注册 B 之后，设备上 `shared_prefs/wordflow_connection.xml` 仍为 `http://192.168.43.57:8002/`，同步中心 tvServer 显示同一地址。

## D2 `/sync/status` 恒 401
- 现象：已登录用户进同步中心，`GET /api/v1/sync/status` 返回 401；`TokenRefreshAuthenticator` 因为请求没有 Authorization 头也直接 return null，不会触发刷新。
- 根因：`SyncCenterActivity.syncStatus()` 用了 `RetrofitClient.createAuthService(...)`——该 bare client 故意没有鉴权拦截器，只给 login/register/refresh 用。
- 修复：改走 `RetrofitClient.createService(app.getDatabase().userSettingDao(), AuthApi.class).syncStatus()`。
- 验证：设备侧 `GET /api/v1/sync/status 200`，UI 正常显示 `{progress=…, review_logs=…}` 与服务端游标。

## D3 restore_db.ps1 空值崩溃
- 现象：`You cannot call a method on a null-valued expression`，恢复流程中断。
- 根因：目标库不存在时 `psql -tAc` 输出为空 → `$null`，后面 `.Trim()` 崩。
- 修复：`((…psql…) | Out-String).Trim()`。
- 验证：`wordflow_restore_check` 隔离恢复全流程通过（见 `evidence/backup_restore.json`）。

## D4 手动同步后计数不刷新
- 现象：点「立即同步」并成功推送后，页面仍显示推送前的 `progress=3`，与服务端 4 条不一致，容易被误读为同步失败。
- 修复：`enqueueManualSync()` 提交后调 `scheduleStatusRefresh(0)`，2.5 秒一轮、最多 3 次 `syncStatus()`（WorkManager 是异步的，不做无限轮询）。
- 验证：页面停留不动，推送后 7 秒内自动变成 `progress=5 / review_logs=5 / 游标 29`，服务端日志可见 3 次 `GET /sync/status 200`。

## D5 临时诊断日志
- 已删除 `RetrofitClient` 拦截器里的 `Log.d("RetrofitClient", "request … authLen=…")`。
- 保留 `AccountStore.decrypt` 的 `Log.w("AccountStore", "token decrypt failed: " + 类名)`：只打印异常类型，不含令牌内容，用于解释「KeyStore 轮换导致静默掉登录」。

## 环境副作用（不是代码缺陷，但会误导验收）
- 模拟器上 `com.aurora.player` 会随机抢前台；`pm disable-user` 后仍能被系统拉起一次，且 `com.myapp.myapplication` 会被 Shell 反复置为 suspended（弹出「WordFlow AI isn't available right now」）。长流程操作前必须 `am force-stop com.aurora.player` + `cmd package unsuspend --user 0 com.myapp.myapplication`，否则点击会落到别的应用上。
- 该模拟器 `10.0.2.2:8002` 从 wlan0 出发恒 15s 超时（`ping`/`nc` 通、TCP 不通），必须使用局域网 IP `192.168.43.57:8002`。

