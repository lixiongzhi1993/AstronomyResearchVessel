# BUG-0270：沉浸星图 HUD 的指向光标是白环

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-12-04 |
| 最后更新 | 2026-12-04 |
| 状态 | 已修复 |
| 复现次数 | 1 |
| 影响模块 | `starmap.immersive`（HUD 光标）/ `pointer`（贴图生产） |
| 回归锁 | `PointerCursorStyleTest`（样式常量）+ §6 的像素判据 |
| 相关文档 | [`changes/2026-12-04-pointer-cursor-round2.md`](../changes/2026-12-04-pointer-cursor-round2.md) §2.3 |

## 1. 现象（关键词优先，写用户原话）

> **用户原话**：「如图 1/2/3 所示的红方框内，不同屏幕上有不同的交互光点」（图 2 星图 HUD 红框是**白色**环，
> 图 1 / 图 3 是琥珀色）

| 关键词 | 说明 |
| --- | --- |
| `白环` / `白色光点` / `white ring` | 用户描述 |
| `createCursorSprite` / `PointerCursorBitmap.render(Color.WHITE)` | 代码路径 |
| `setBaseColor(Color4.WHITE)` / `BlendingMode.ADD` | 材质 |

**可观察的行为**：

- 星图 HUD 上的指向光标三个通道相等（偏灰白），与其它屏的琥珀色一眼能看出不是一套。

**不成立的行为**：

- 不是"加法混合把颜色洗白了"：同一张截图里琥珀环的 R−B 仍有 130 以上（见 §5）。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器 |
| 前置 | `hud item star_map` 放出星图；`chart hud on`；`chart ray <方位> <仰角>` 指到 HUD |
| 步骤 | 1. 指到 HUD；2. 截图；3. 读光标峰值 RGB |
| 触发概率 | 必现 |

## 3. 根因

**一句话**：光标贴图把 `Color.WHITE` 烘了进去，而 `UnlitMaterial(ADD)` 一旦绑了
`baseColorTexture` 就**用纹理 RGB 直接输出**，材质的琥珀基色不参与。

- 根因 A（`starmap/immersive/adapter/ImmersiveChartTextures.kt:createCursorSprite`）：
  `PointerCursorBitmap.render(Color.WHITE)` 生成白色亮度蒙版，"染色"指望材质基色。
- 根因 B（`ImmersiveStarMapRig.buildHudCursor`）：`setBaseColor(Color4(1f, 0.847f, 0.29f, 1f))`
  在挂贴图后完全无效——写琥珀只会在"没有贴图"的降级路径上生效。

同一条引擎行为在 2026-12-04 上午的 HUD 贴图上已经踩过一次（`chart hud dump` 的 alpha 分析），
当时没有把它写成"挂贴图后基色不参与输出"的通用结论，所以这里又中了一次。

**为什么以前没发现**：星图 HUD 的光标没有像素级验收（只有 `chart probe` 的
"可见 / 尺寸"读数），颜色从来没有被判过。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 贴图直接烘琥珀：`PointerCursorBitmap.render()`（默认色 = `PointerCursorStyle.COLOR_ARGB`） | `ImmersiveChartTextures.kt:createCursorSprite` |
| 2 | 材质基色写白并在注释里写明"挂贴图后不参与输出，写琥珀会得到琥珀×琥珀的暗橙" | `ImmersiveStarMapRig.kt:buildHudCursor` |
| 3 | 设计文档删掉"纯色蒙版 × 材质基色"这条允许偏离 | `docs/design/pointer-cursor.md` §3 |

**不变式**：

> 指向光标的颜色**只**来自贴图；任何材质基色都不得成为颜色的第二个来源。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 模拟器 · 像素 | 射线进 / 出 HUD 的 A/B 求差隔离出 **63×48 px** 光标；帧上峰值 `(255, 252, 121)`，同区背景 `(78, 84, 87)`；**R−B = 134**（白色应三通道相等）；形状 = 外环 + 实心心点 | 模拟器已验证 |
| 模拟器 · 探针 | `chart probe` → `光标 pos=(0.000,-0.189,1.099) 尺寸=(0.004,0.004) 可见=true（贴图=true）`；0.353 m 视距下 4.3 mm = 0.70° | 模拟器已验证（读数） |
| 真机 | 极亮星面上加法混合饱和成近白（`(255,255,149)`）是否可接受 | 未验证 |

**未验证的部分**：

- 真机 HUD 上"琥珀环压在明亮行星视面上"的观感（加法混合会饱和）。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.pointer.*"
```

人工 / 日志判据：

1. `hud item star_map` → `chart hud on` → `chart ray 0 0`；
2. `adb pull` 一帧，取 HUD 中心区的琥珀像素：`R−B ≥ 70` 且 `G−B ≥ 35` 的像素数 > 0；
3. `chart ray 0 60`（移出）后同一区琥珀像素数应为 0。

## 7. 踩坑教训

1. **"贴图 + 基色相乘"不成立**：本项目用的 `UnlitMaterial` 挂 `baseColorTexture` 后
   基色不参与输出。颜色必须烘进贴图。
2. 验收要判**颜色**，不能只判"可见 / 尺寸"——白环和琥珀环在读数里完全一样。

**如果只能留一句**：贴了图就不要指望基色染色，颜色写进纹素。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-12-04 | 模拟器 | `chart ray` 指到星图 HUD | —（首次） | — |

## 9. 未决 / 边界

- 是否给星图 HUD 也加近黑衬边（望远镜屏有），见设计文档 §6 未决第 4 条。
