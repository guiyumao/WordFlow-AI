# 02 数据库架构

```
Android(Java+XML) ── Retrofit/HTTP ── FastAPI(8002) ── SQLAlchemy ── PostgreSQL 17.7(127.0.0.1:5432)
      │                                                                   
      └── Room（离线权威：本地学习、待同步队列）        服务端权威：身份、跨设备同步、公共资源
```

- Android 不直连 PostgreSQL；APK 内不含数据库口令与 AI Key。
- 公共数据单份存储：users 之外的词库/真题仍由 Android 资源侧提供（后端 schema 不含 words 表，与既有架构一致）。
- 私人数据以 `user_id` 归属，服务端从 JWT 上下文取用户，不信任客户端传参。
- 环境：DEV(wordflow_dev) / TEST(wordflow_test) / PROD(wordflow_prod)，账号、JWT、日志分离。
