# 18 主题覆盖

八主题（深蓝科技/清新浅色/森林绿意/樱花粉暖/极简灰白/护眼墨绿/暖色纸质/梦幻紫渐变）由 `ThemeManager` 统一注入。

新增页面均继承 `AppCompatActivity` 并在 `onResume` 走 `ThemeManager.applyChrome`：
登录、注册、同步中心。已确认布局使用主题属性（背景 `theme_background`、文字 `?attr/colorOnSurface`）。
未登录时使用默认主题（符合需求）。

状态：PARTIAL —— 未逐主题截图验证，仅代码路径确认。
