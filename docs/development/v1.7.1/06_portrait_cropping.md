# 06 竖图裁切方向修正

## 缺陷

`MotionSceneView.java`（1.7.0）在 `onDraw` 里：

```java
float anchor = bitmap.getWidth() < bitmap.getHeight() ? -tall * 0.26f : 0f;
```

`tall = bitmapH*scale - viewH`，平移项为 `(viewH - bitmapH*scale)/2 + anchor = -tall/2 - 0.26*tall`，即把图**继续上移**，窗口落在图片下半部——注释写的是 “anchored towards their upper third”，行为正好相反：竖版人像会切掉头部。

## 修正

抽出纯函数 `ui/vocabulary/SceneGeometry`：

```
scale = max(viewW/bw, viewH/bh) * zoom
slackX = max(0, bw*scale - viewW)
slackY = max(0, bh*scale - viewH)
dx = -slackX/2 + (panX + sway) * slackX/2
dy = -slackY * focus,  focus = 竖图 0.26 / 横图 0.5
dy, dx 夹紧到 [-slack, 0]，永不留白边
```

`focus=0.26` 表示窗口从图片 26% 处开始，留住上部主体（人脸、瓶口）。`MotionSceneView` 改为调用 `SceneGeometry.place(...)`。

## 测试（JVM，不需真机）

`SceneGeometryTest`：

- 竖图 900×1600 / 视图 800×450：可见顶部偏移 ≤ slack 的 30%（即偏上）。
- 横图 1600×1000：水平垂直均居中。
- zoom=1.15 且 pan 拉到边界：`dx ∈ [-slackX, 0]`、`dy ∈ [-slackY, 0]`，无空白边。
- 退化输入（0 尺寸）不崩。

结果：4 条用例通过（合计 5 条含 focus 判定）。

## 状态

- 逻辑：PASS（`\gradlew :app:testDebugUnitTest` 中 `SceneGeometryTest` 0 失败）。
- 真机渲染：BLOCKED（无 adb / 无真机 / 模拟器磁盘不足），未用编译成功冒充。
