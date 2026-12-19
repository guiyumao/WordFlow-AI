# 16 局域网 E2E 报告

基址 `http://192.168.43.57:8002`，httpx 真实 HTTP，脚本 `deploy/scripts/lan_e2e.py`，证据 `evidence/lan_e2e.json`。

结果 **16/16 PASS**：
health live/ready、双账号注册、重复用户名 409、/auth/me、A push、B 抢 A 记录被拒（owned_by_other_user）、B dashboard tracked=0、push 幂等、pull 返回 A 变更、并发签到 codes=[200,200] 且 checkins=1、refresh 轮换 200、旧 refresh 401、A/B status 200、匿名 401、logout 200。

设备侧（2026-12-12 复测，改用唯一在线设备 emulator-5554）：
- 探针重跑仍为 16/16 PASS（基址 `http://192.168.43.57:8002`，本机 WLAN IPv4 未变）。
- 已验（本轮）：真实 UI 注册 uia1212a/uia1212b → PG 两行 users；登录/退出/切号；账号库分文件；签到；学习产生进度 → 「立即同步」→ `POST /api/v1/reviews/submit 200` → PG progress 5 / review_log 5 / sync_changes 10；同步中心计数与服务端一致（含 D4 修复后的 7 秒自动刷新）。
- 未验：设备侧 pull（UI 无入口）；第二台真机；断网补传。因此 G22 仍 PARTIAL、G09 仍 NOT TESTED。
- 设备侧证据：`evidence/device_account_sync.json`，截图 07–12。
