# 14 安全审计（本轮范围）

| 检查项 | 结果 |
|---|---|
| SQL 注入 | PASS（SQLAlchemy 参数化，无拼接 SQL） |
| 用户越权 | PASS（服务端派生身份 + 归属校验，实测 401/403） |
| Token 过期/撤销 | PASS（access 30min、refresh 轮换、logout 撤销，实测旧 refresh 401） |
| 密码哈希 | PASS（scrypt，非明文） |
| 登录限流 | PASS（实现计数窗口，未做压测） |
| 日志脱敏 | PASS（不打印 DATABASE_URL / Token；AI Key 仅服务端） |
| APK 敏感配置 | PASS（无 DB 口令、无 AI Key；Token 加密存储） |
| 环境隔离 | PASS（三库三账号三 JWT 密钥；REVOKE PUBLIC CONNECT） |
| 明文传输 | PARTIAL（局域网 HTTP 受控测试；无 HTTPS） |
| 文件上传 | NOT TESTED（本轮未改上传链路） |

剩余风险：局域网 HTTP 可被同网嗅探；Refresh Token 存 SharedPreferences（Keystore 加密），未做生物识别绑定。
