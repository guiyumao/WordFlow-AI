# 06 认证设计

- 注册：用户名 + 密码（≥8 位），可选 email；并发同名注册由 `flush` 捕获 IntegrityError → 409（实测 40901/409）。
- 登录：返回 access(30min) + refresh(30 天)；refresh 服务端仅存 sha256，轮换后旧值立即失效（重放 → 撤销整 session，实测 401）。
- Header：`Authorization: Bearer <access>`；设备标识 `X-Device-Id`。
- Android 存储：Keystore AES-256-GCM 加密后存 SharedPreferences `wordflow_session`；不写日志、不进导出备份。
- 401 处理：OkHttp Authenticator 单飞刷新，失败清会话回登录页。
- 接口：`/api/v1/auth/register|login|refresh|logout|me|profile|change-password|devices|legacy-data|claim-legacy`，`DELETE /api/v1/auth/account`。
- 管理端：`/api/v1/admin/*` 需 admin 角色；仅返回诊断与账号状态，不暴露私人对话全文。
