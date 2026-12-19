# WordFlow AI

- 在本目录运行 Gradle Wrapper。Android 主模块为 app，沿用 Java/XML。FastAPI 后端在 wordflow-backend，使用该目录的 .venv。没有 Git 元数据时，以实际文件及改动前后的差异为准。
- DEV_STATE.md 含多次历史交接。先看最近日期的章节，再按功能回查。核对当前源码、构建产物和设备状态后再继续。
- Android 逻辑变更优先运行相关 JVM 测试（.\gradlew.bat :app:testDebugUnitTest），交付 APK 时运行 :app:assembleDebug。界面与手势按用户参考图或录屏逐项在设备上核对。分别说明构建、安装、启动和交互结果。
- 需要隔离词库测试时可用 -PwordflowLexQA=true 构建 .lexqa 包，核对安装包名，保护正式账号和学习记录。涉及 Room 迁移时验证旧数据升级。
- 后端从 wordflow-backend 运行 .\.venv\Scripts\python.exe -m pytest tests 下的相关用例，使用隔离测试数据。跨端改动检查请求与响应。区分模拟服务和真实模型结果，避免输出 .env 或用户数据。
