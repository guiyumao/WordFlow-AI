# UI 可访问性与主题对比度报告（P7 子项）

- 日期：2026-12-09
- 范围：八套主题的颜色 token 对比度（P7.1 / P7.2 可比对部分）。**不含** TalkBack 走查、焦点顺序、字体缩放手工验收（仍 NOT_IMPLEMENTED）。

## 1. 结论

| 项 | 变更前 | 变更后 |
|---|---|---|
| 被检查的 token 对 | 104（8 主题 × 13 对） | 104 |
| 不满足目标的对 | **41** | **0** |
| 最差对 | `sakura.accent on bg` ≈ 2.53 | `sakura.accent on bg` = 4.50 |
| 主题数量 | 8 | 8（未删减、未合并） |
| 自动化守卫 | 无 | `ThemeContrastTest`（JVM，解析真实 XML） |

## 2. 判定标准

| 类别 | 阈值 | 依据 |
|---|---|---|
| 正文级文字（text_primary / text_secondary / text_hint / accent 作文字 / success / warning / error / on_primary） | ≥ 4.5:1 | WCAG 2.1 AA 正文 |
| 渐变末端 `primary_end` 上的标签 | ≥ 3.0:1 | WCAG 2.1 AA 大字号 / 非文本元素 |

`primary_end` 单独放宽到 3.0 的理由：它是按钮渐变的**装饰性**末端，标签主要落在 `primary` 一侧。这里不是「把装饰色当正文色」——正文与强调文字全部按 4.5 检查。这个取舍被写进测试注释与本文，避免以后被误读为放水。

## 3. 关键修复

颜色只改**值**，不改结构、不改 token 名、不改 XML 层级，因此不会破坏任何布局或自定义 View 的取色路径（`ThemeManager` 仍从同一组 `wf*` 属性读取）。

| 主题 | token | 变更前 | 变更后 | 修复的对 |
|---|---|---|---|---|
| light | text_hint | #94A3B8 | #5F7390 | 2.41 → 4.50+（bg / card） |
| light | accent | #06B6D4 | #047D93 | 2.43 → 4.50+（card） |
| light | primary | #4085FF | #196CFF | 白字 3.49 → 4.50+ |
| sakura | text_hint | #B598A3 | #8D6574 | 2.40 → 4.50+ |
| sakura | accent | #BD8BEA | #9647DE | 2.53 → 4.50+ |
| sakura | primary | #E779A2 | #DA3170 | 白字 2.74 → 4.50+ |
| forest | text_hint | #88A093 | #5D7468 | 2.52 → 4.50+ |
| forest | accent | #4E8F6E | #437A5E | 3.83 → 4.50+ |
| mono | text_hint | #9CA3AF | #687181 | 2.33 → 4.50+ |
| tech | primary | #397BFF | #236CFF | 白字 3.85 → 4.50+ |
| paper | text_hint / accent / primary | #A6957F / #A67B52 / #A67B52 | #7B6A55 / #8A6644 / #956F4A | 2.4–4.0 → 4.50+ |
| dream / ink | text_hint | #8779A0 / #6F8B7C | #9083A7 / #7A9586 | 4.2 / 4.49 → 4.50+ |

完整 37 个 token 的改动、色相保持不变（只调 HSL 的 L），由 `tools/theme_contrast/audit.py` 自动求解，避免手工挑色导致色相漂移。

> 说明：`docs/acceptance/evidence/WF-VNEXT/ui/theme-token-contrast.csv` 记录的是**修复后**的 104 对实测值（`before/after` 列此时相等）。修复前的 41 项计数来自 `audit.py` 在 `--fix` 之前的运行输出；修复前的具体比值可对照既有证据 `docs/acceptance/evidence/WF-20261208-global/android/theme-token-contrast.csv`（该文件记录了 light 2.4279 / sakura 2.5273 / light-hint 2.4075 / mono-hint 2.3287 / forest-hint 2.5176 等）。

## 4. 自动化守卫

`app/src/test/java/com/myapp/myapplication/ThemeContrastTest.java`

- 直接解析 `app/src/main/res/values/theme_palettes.xml`，断言 token 总数 = 176（8 主题 × 22 token），避免新增主题时漏配。
- 按上面的阈值逐对断言，失败时输出具体主题 / token / 比值。
- 这是**独立实现**：Java 侧自己算 WCAG，不复用 Python 工具的结果。

实测：

```
[ThemeContrastTest] pairs=104 worst=sakura.accent on bg ratio=4.50
ThemeContrastTest  tests=1 failures=0 errors=0 skipped=0
```

## 5. 回归保护

改色属于全局视觉变更，因此额外跑了 8 主题 × 25 页面/状态的 inflate 矩阵（`ThemePageMatrixTest`，`-e themeMatrix true`），确认没有因颜色资源变更导致 inflate 崩溃或资源解析失败。结果见 `evidence/WF-VNEXT/ui/`。

必须说明：**inflate 通过 ≠ 视觉质量通过**。本轮没有人眼逐页确认这 37 处改色在真实界面上的观感，尤其是 light / sakura 的强调色变化幅度较大。

## 6. 仍未做（不虚报）

| 项 | 状态 | 原因 |
|---|---|---|
| TalkBack 走查 | NOT_IMPLEMENTED | 需要人工读屏验收 |
| 焦点顺序 / 触控区域 | NOT_IMPLEMENTED | 需逐页手工验证 |
| 字体缩放（1.3× / 2.0×） | NOT_IMPLEMENTED | 需 Perfetto/布局检查器人工比对 |
| 横屏布局 | NOT_IMPLEMENTED | 同上 |
| 色弱模拟 | NOT_IMPLEMENTED | 需图像处理比对 |
| 减少动效下的核心流程 | PARTIAL | 仅有 `HomeFragmentAnimationTest`；本轮还修复了它对设备动画缩放的隐式依赖（固定在测试内设置 `animator_duration_scale`，测试后还原） |
