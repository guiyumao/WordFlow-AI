## P12 测试与验收证据（本轮实际运行）
- 后端：wordflow-backend/tests/test_p12.py（6 个用例，全部通过；覆盖 P12-01/02/03/04 的后端契约、锁定隐藏、损坏文件、权限、版本/回滚/撤销许可、离线清单）。
- Web 构建：web 目录 `npm run build`（vue-tsc + vite build）成功。
- 浏览器真实后端验收：web/tests/p12-real-backend.mjs，Chrome headless → Vite preview 127.0.0.1:4173 → FastAPI 127.0.0.1:8019 → 云端 QA 账号 + 本地隔离 P12 文件库 p12_data。
- 四阶段截图：web/tests/p12-capture-stages.mjs。
- 媒体审计：wordflow-backend/tools/p12_media_audit.py（只读扫描；输出 media-inventory.json / source-license-table.csv / mismatch-missing.json / audit-summary.json）。
