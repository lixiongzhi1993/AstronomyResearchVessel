# BUG-0274：中间屏迁到平台面板后只有玻璃的**一半大小**（屏只占梯形显示区中间一小块）

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-12-04 |
| 最后更新 | 2026-12-04 |
| 状态 | 已修复 · 模拟器已验证 |
| 复现次数 | 1 |
| 影响模块 | `cockpit`（`ConsolePanelSpec` / `CockpitConsoleScreenRig`） |
| 回归锁 | `ConsoleScreenLayoutTest.panel spec doubles the pixel density without changing world size`（`CARRIER_SCALE = 1.0`、`PANEL_MM_PER_DP = 0.4`、`widthM()` = 玻璃上底 × 0.98） |
| 相关文档 | [KB C96](../knowledge-base/pico-emulator/05-observed-limits.md) · [设计](../design/cockpit-console-screen.md) §0.1 · [修改报告](../changes/2026-12-04-console-screen-platform-panel.md) §3 |

## 1. 现象（关键词优先）

| 关键词 | 说明 |
| --- | --- |
| `屏太小` / `屏幕太小了` / `只占中间一小块` | 用户视角（2026-12-04 用户截图） |
| `屏只有玻璃一半` / 0.213 m / 屏幕宽度 146 px | 取证读数 |
| `carrier scale` / `CARRIER_SCALE` / `PANEL_MM_PER_DP` | 根因侧关键词 |

**可观察的行为**：

- 中间屏的暗色矩形宽度约 **0.213 m**，而玻璃上底是 **0.427 m** ⇒ 屏只占显示区宽度的一半；
- 屏在玻璃里**居中**，上下左右都留出明显黑边，看起来像"一块小平板塞进大玻璃"。
- `cockpit screen status` 会打出 `尺寸=21.3x15.9cm`（正常应是 `42.7x31.8cm`）。

**不成立的行为**：

- 不是"面板没画出来"／"被遮挡"：屏区主色是面板声明的 `#0B1119`、切页能变像素（BUG-0273 §1 同批判据）；
- 不是"Compose 内容被缩成一半"：文字按物理毫米排版，缩小后**整块**等比缩小，字与框的比例没变；
- 不是"仪表台模型缩放没乘"：`CENTER_LOCAL_M` / 宽高都乘了 `CONSOLE_SCALE = 1.0944`，中心位置是对的。

## 2. 复现条件

| 项 | 环境 |
| --- | --- |
| 环境 | 模拟器（Emulator 6.2.1 / SDK 6.2.8），舱内 Stage，中间屏已迁到 `AttachmentPanel` |
| 前置 | `CARRIER_SCALE = 0.5`（旧值）、面板声明 1067 × 796 dp |
| 步骤 | 相机俯视仪表台 → `cockpit screen visible on/off` 各截一张 → 求差量屏的面板矩形 |
| 必现 | 必现 |

## 3. 根因

**承载实体的 `scale = 0.5` 建立在一条错的平台事实上。**

旧依据是 `LocalPhysicalLengthConverter.dpToLength(1067.dp) = 0.854 m`（即 0.8 mm/dp），
于是为了"用 2 倍 dp 换来 2.5 px/mm、同时保持世界尺寸不变"，把承载实体缩到 0.5。

实测（方法见 [KB C96](../knowledge-base/pico-emulator/05-observed-limits.md)）表明
**面板四边形自己就是 `1 dp = 0.4 mm`**：`dpToLength` 报的是它的两倍。
所以 0.5 一共缩小了**两次**（0.4 mm/dp 的原生尺寸 × 0.5），屏只剩 0.213 m。

同一类错误在项目里出现过：BUG-0060（`Entity.load` 按约 2 倍渲染，靠 `scale = 0.5` 补偿）。
区别是那次补偿**对着画面量过**，这次是**对着 API 读数**算的 —— 读数与画面不一致时就错。

## 4. 修复

- `ConsolePanelSpec.PANEL_MM_PER_DP = 0.4f`（实测值，带标定方法与反例注释）；
- `CARRIER_SCALE = 1f`（不再补偿），`WIDTH_DP` / `HEIGHT_DP` 按 0.4 mm/dp 从玻璃米数反解
 ⇒ 1067 × 796 dp ⇒ 世界 **0.427 × 0.318 m** = 玻璃上底 × 高 × 0.98；
- `CockpitConsoleScreenRig` 默认 `setScaleVector(1,1,1)`；`cockpit screen scale <倍数>` 调试通道保留用于复标。

**不变式**：`ConsolePanelSpec.widthM() == ConsoleScreenLayout.panelWidthM()`
且 `pixelsPerMillimeter() == 2.5`（世界尺寸由玻璃决定，密度由超采样决定，两者互不牵制）。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `cockpit screen status` 读数 | `面板=1067x796px 2.5px/mm 尺寸=42.7x31.8cm 倍数=×1.000` | `模拟器已验证` |
| 空间截图 A/B（`cockpit screen visible on/off`，相机俯视 40°） | 屏区底色 `#0B1119` 像素 **0 → 156 064**；面板投影宽度 146 px → **284 px**（同一视距，与 0.427/0.213 ≈ 2 一致） | `模拟器已验证` |
| 梯形底色 | 临时改下缘比 `0.05` + 纯红：下缘收成 40 px（上缘 464 px）⇒ 面板尊重 alpha、四角真透明 | `模拟器已验证` |
| JVM | `:app:testDebugUnitTest` 全绿（含 `ConsoleScreenLayoutTest` 新锁） | 宿主 JVM |
| 真机 | 未做 | `未验证` |

## 6. 复测清单

1. `.\gradlew.bat :app:testDebugUnitTest`；
2. `cockpit screen status` 必须报 `尺寸=42.7x31.8cm`、`倍数=×1.000`、`2.5px/mm`；
3. 俯视仪表台截图：屏的暗色区宽度 ≈ 玻璃上底的 0.95–1.0 倍（不允许再出现"半宽"）；
4. 屏下缘两角应能看到玻璃／边框（梯形），而不是直角黑块。
5. **重标 px/m 时只量"没被挡的那条边"**（见 §7 第 4 条）：面板平移到贴住仪表台开口边缘后，
   外侧会被玻璃框裁掉，质心位移会假性变小一半。

## 7. 踩坑教训

- **"平台认为多大" ≠ "画出来多大"**：`dpToLength` 这类 API 只能当参考，凡是要落世界尺寸的，一律对着画面标定
  （本项目标定套路：`shift` 一个已知米数 → 数像素 → 反解 px/m）。
- 世界尺寸与像素密度必须由**两个独立的常量**决定：密度靠声明 dp 数，尺寸靠实测 mm/dp。
  混用一条系数，改一个就把另一个推歪。
- 面板缩小时"中心位置对、大小错"很容易被误判成"模型缩放没乘"，因为症状都在同一个屏上；
  判据要用**绝对尺寸**（米），不要用"看起来居中"。
- **质心（centroid）不是安全的标定量**：2026-12-04 23:35 复标时，`shift 0.10` 与 `0.20` 两帧的
  质心只差 **35 px**（读成 ≈351 px/m），而两帧的**左边缘** 1005 → 1073 差 **68 px**（= 680 px/m，
  与 §0.1 的 685 一致）。原因是第二帧面板已经顶到仪表台开口右缘（右边缘被钳在 x≈1150）、
  可见宽度从 146 px 掉到 79 px ⇒ 质心被拉向被裁掉的反方向。**判据**：测量前先看两帧的 bbox
  宽度是否相等；不相等就改用没被裁的那条边（或缩小位移步长）。

**如果只能留一句**：面板世界尺寸以画面标定的 mm/dp 为准，`dpToLength` 的读数是它的两倍。
