# WordFlow P5：AI 口语陪练验收

基线为 P4 学习布局；已核对 Gemini 交接补丁的 SHA-256 并恢复原 Android 源文件的行尾风格。Android 的原「口语评估」入口保留，新入口位于「AI 学习 → AI 口语陪练」。Web 页面原样保留，未新增 Web 录音。

- 确认转写 → 先看表达分、具体问题和改写 → 点「继续对话」→ 显示英文接话并播放。分数仅评价确认后的文字，不表示发音、重音或语速。
- 未继续的反馈在关闭页面后仍可恢复；只有当前设备的同一登录会话留有未揭示标记时才恢复门槛。原始录音不在本功能中存储。录音与重播互斥，切到后台停止捕获。
- 同一服务进程拒绝重叠的同会话评分，重复请求重放已保存的反馈；稳定的数据库消息编号防止多进程插入重复消息。多进程部署的并发模型计费不应解读为已验收，真实模型联调先用单个测试进程。

## 配置（真实模型另验）

仅在你控制的测试后端设置环境变量，不放入 APK、GitHub 或聊天。若使用 DeepSeek，其[当前官方快速入门](https://api-docs.deepseek.com/)列出 `LLM_BASE_URL=https://api.deepseek.com`、`LLM_MODEL=deepseek-flash` 的模型名与接口地址；新密钥填入 `LLM_API_KEY`，模型请求超时用 `LLM_TIMEOUT_SEC`。仓库的通用 OpenAI 兼容配置保持不变。不要沿用曾暴露的旧密钥。

## 验证

- 在隔离 SQLite / 无真实密钥的后端运行 `python -m pytest tests/test_speaking_coach.py tests/test_ai_modules.py -q`。测试模型替身覆盖评分校验、三轮历史、错误响应、跳过、账号隔离与重复提交。
- 使用 API 37 和仓库要求的 Java/Gradle 工具链，运行 `./gradlew -PwordflowLexQA=true :app:testDebugUnitTest :app:assembleDebug`；确认 QA 包名 `com.myapp.myapplication.lexqa`。
- 真机与真实模型联调必须另做：麦克风权限、首次转写、反馈未继续时关闭重开、确认后才朗读、录音/重播互斥、连续三轮；单测或编译不等于真实模型/设备验证。
