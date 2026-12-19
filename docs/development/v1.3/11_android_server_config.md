# 11 Android 网络配置

- 统一入口 `RetrofitClient`：baseUrl 由 `SettingsRepository` 持久化，**仅在 IO 线程读 Room**，主线程读内存缓存（`cachedBaseUrl`），App 启动与切库时 `warm()` 预加载。
- 默认值 `http://10.0.2.2:8002/`（模拟器可达宿主机）；真机改设置页地址。
- BuildConfig 未分 flavor，DEV/TEST 走 debug 明文（`usesCleartextTraffic=true`），PROD 需 HTTPS（未配置）。
- 切换服务器：登录态与待同步队列按库隔离，避免把 A 服务器数据推给未知服务器。
- 本轮修复：SyncCenterActivity 打开即崩（`IllegalStateException: Cannot access database on the main thread`），根因是 UI 直接调用 `UserSettingDao.getConnectionSettings()`；改为缓存后实测可正常进入同步中心。

## 地址持久化修正（2026-12-12，D1）
- 之前 `server_url` 只存在当前账号的 Room 库里 → 切到另一个账号时新库没有这一行，地址回落默认 `10.0.2.2:8002`，同步必失败。
- 现在：`ConnectionPrefs`（SharedPreferences `wordflow_connection`）保存 `server_url` / `client_token`，跨账号、跨访客模式都保留；`RetrofitClient.warm()` 先读 prefs，再由 Room 行覆盖。
- 实测：退出 A、注册 B、再退出 B 后，设备上 `shared_prefs/wordflow_connection.xml` 始终是 `http://192.168.43.57:8002/`。

## 模拟器与 10.0.2.2 的实测结论（重要）
- 本机模拟器（emulator-5554，API 级别见 00）从 `wlan0`（10.0.2.16）发起到 `10.0.2.2:8002` 的 TCP 连接**恒 15 秒超时**：`adb shell ping 10.0.2.2` 通（1.4–2.3 ms）、`toybox nc -z -w 3 10.0.2.2 8002` 报 OPEN，但 App 内连接报 `failed to connect to /10.0.2.2 (port 8002) from /10.0.2.16 … after 15000ms`；关掉 Wi-Fi 后源地址变 10.0.2.15 仍超时。
- 结论：**这台模拟器上必须填局域网 IP**（`http://192.168.43.57:8002/`，本机 WLAN IPv4），不要用 10.0.2.2 作为验收地址。
