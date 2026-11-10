# 修改报告：HUD 增加"指向光标"，收起态图标接受手柄射线

- 日期：2026-11-04
- 触发：用户反馈（真机）
- 影响面：设计（HUD 指向反馈 · 收起态交互）· 代码（`hud` · `tablet/PortholeEditorHost` · `debug/command`）
- 缺陷记录：[`../bugs/BUG-0021-hud-collapsed-icon-no-ray-and-no-cursor.md`](../bugs/BUG-0021-hud-collapsed-icon-no-ray-and-no-cursor.md)

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计新增 | 手柄指向**没有任何视觉反馈**（只写日志） | 手柄落点画 **0.7° 光点**：命中贴命中点，落空停在视线 1.15 m | 用户原话"指向光点似乎无法出现" |
| 2 | 交互修正 | 收起态图标**只认注视**；点图标靠一个 `pointingAtIcon: Boolean` | 注视与手柄射线**同一条判定**（`hudCollapsedIconHit`），点击由 `HudDeckHit.Icon` 决定 | 用户原话"无法正常打开虚拟面板系统" |
| 3 | 类型扩展 | `HudDeckHit` 只有 `Hub` / `Panel` | 增加 `Icon`（收起态图标成为第一等命中目标） | 上一条的落地方式 |
| 4 | 调试能力 | 只能改注视（`hud pointer gaze`）；手柄位姿是模拟器给的静态占位 | 新增 `hud ray <方位> <仰角>` / `hud ray off`，从眼睛注入任意方向的手柄射线 | 模拟器静态位姿（KB C37）指不到图标，无法验收 |
| 5 | 可观测性 | `hud status` 只有 `命中=` | 增加 `光标=显示(0.95 m 命中)` / `(1.15 m 落空)`，`命中` 增加 `收起图标` 一档 | 截图拿不到空间层（KB C20），只能靠读数 |
| 6 | 容错 | 收起态只有"点中图标"才展开 | **扣扳机**在收起态任意位置都展开（日志区分"点中图标"与"随手扣扳机"） | 宁可宽松也不要把玩家锁在打不开的状态 |

## 2. 每条变更的展开

### 2.1 指向光标（新视觉元素）

- **原来的设计**：[`../design/navigation-hud.md`](../design/navigation-hud.md) §5.4 只写了
  "指向优先级：手柄优先于注视"，没有任何"手柄指向如何可视"的条目。实现上确实什么都没有：
  组合根只挂 `hudPanels` / `hudHub` / `hudIcon` 三类实体。
- **新的设计**：
  - 角直径 **0.7°**（`CURSOR_ANGULAR_DIAMETER_DEGREES`）⇒ 物理尺寸 `2·d·tan(0.35°)`，
    0.95 m 处约 1.16 cm，随距离线性变化，观感上是"固定角大小的准星"；
  - 命中时中心 == 命中点（图标 / 球 / 面板的归一化落点换算回世界点）；
  - 落空时停在视线方向上 **1.15 m**（`CURSOR_MISS_DISTANCE_M` = 面板距离），
    让玩家始终看得见"射线是活的"；
  - 只给手柄画：注视光标会随头抖成"乱飞准星"，且头朝向本身就是反馈；
  - 材质沿用 HUD 既有约定（Unlit + `BlendingMode.ADD` + 黑色底 alpha 255），
    避免 PICO SDK 对透明贴图报 `INVALID_CONTENT`。
- **为什么改**：用户报"指向光点无法出现"。没有光标时，"指到哪"只能靠面板高亮猜，
  收起态更是完全无反馈 —— 玩家会以为手柄没被跟踪。
- **影响**：`hud/HudPointerCursor.kt`（新）、`HudDeckSpec`（两个常量 + 一个换算）、
  `HudDeckRasterizer.renderPointerDot()`、`HudDeckInput.hudPanelPointM`、
  组合根 `hudCursor` 实体生命周期与 `applyHudCursor()`。
- **没覆盖的**：光标的**对比度**（0.7° 加色点压在 3° 图标中心上是否够醒目）只能真机看；
  没做"指向时的高亮/缩放动效"，本轮只做"看得见"。

### 2.2 收起态图标接受手柄射线

- **原来的设计**：§5.4「注视图标 0.4 s / 点图标 → 重新展开」。
  实现上 `advanceHudPointer()` 在收起态直接 `return advanceCollapsedHudPointer(gaze)`，
  函数体里只有 `hudCollapsedIconGazeHit(hubPose, viewer)`；`hudControllerRay.currentRay()`
  一次都没取。点击判定则是 `hudDeckClickAction(expanded, hit, pointingAtIcon)` 的布尔参数。
- **新的设计**：
  - `HudDeckHit` 增加 `Icon`；`hudCollapsedIconHit(iconPose, pointer, toleranceDegrees)`
    接受任意 `HudPointer`；`hudCollapsedIconGazeHit` 只是"把注视包成 `HudPointer`"的薄壳；
  - 组合根 `collapsedIconHit()` 在 `AUTO` 模式下取 **∪**（手柄或注视任一命中都算），
    `GAZE` / `CONTROLLER` 调试开关仍能单独强制；
  - `hudDeckClickAction` 去掉布尔参数，统一看 `hit`。
- **为什么改**：用户拿真机时抬起手柄指向图标，看不到光点、也打不开面板；
  而注视链路是可用的 —— 说明差异出在"收起态没查手柄"，不是几何。
- **影响**：`HudDeckInput`（类型 + 两个函数签名）、`HudGaze`、组合根 `advanceCollapsedHudPointer`。
  `hudDeckClickAction` 的调用点全部改成传 `hit`。
- **没覆盖的**：真机扣扳机的端到端（模拟器不产生扳机事件）。

### 2.3 `hud ray` 调试注入

- **原来的设计**：模拟器手柄位姿是平台给的**静态占位**（方位约 +38° / 仰角约 −12°，KB C37），
  想验"手柄指向"只能改代码或上真机。
- **新的设计**：`hud ray <方位> <仰角>` 从**眼睛**出发构造一条射线，`hud ray off` 关掉；
  受 `hud pointer`（`GAZE` 时注入也不生效）与 `hud status` 的 `指向=手柄（注入）` 共同约束。
- **为什么改**：这是本轮唯一能在模拟器上复现并验收"手柄能不能开面板"的手段。
  注入射线原点是眼睛（不模拟手在胸前的视差），只验命中链路。
- **影响**：`DebugCommand.SetHudRay`、`DebugCommandParser`、组合根 `setHudRay()`。
- **没覆盖的**：真机手感（手抬多高才指得到）。

### 2.4 `hud status` 增加光标读数

- **原来的设计**：`光标=显示/隐藏/未挂`。
- **新的设计**：`光标=显示(0.95 m 命中)` / `(1.13 m 落空)` —— 距离 + 命中标志。
- **为什么改**：贴图标（0.95 m）与落空（1.15 m 兜底）在"显示/隐藏"下无法区分，
  验收时只能靠人眼；有距离就能一条 `hud status` 定案。
- **影响**：组合根 `hudCursorDistanceM` / `hudCursorOnTarget`。
- **没覆盖的**：无（纯读数）。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`../design/navigation-hud.md`](../design/navigation-hud.md) §5.4 | 补"指没指着只有一份判定"、"光标只给手柄画"两条约束；交互表增加光标行、把手柄射线写进图标展开、增加 `hud ray` 行 |
| 同上 §5.5 | 参数表增加"指向光标"行；`hud status` 判读补 `光标=…` |
| [`../bugs/README.md`](../bugs/README.md) | 症状表 + 索引表各加 BUG-0021 一行 |
| [`../bugs/BUG-0021-hud-collapsed-icon-no-ray-and-no-cursor.md`](../bugs/BUG-0021-hud-collapsed-icon-no-ray-and-no-cursor.md) | 新建缺陷记录（两条根因、不变式、模拟器验证数据） |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| JVM `:app:testDebugUnitTest` | 新增 4 个 `HudDeckInputTest` + 1 个 `DebugCommandParserTest`，全绿 | `模拟器已验证`（JVM） |
| 模拟器默认手柄位姿 | `光标=显示(1.13 m 落空) 命中=无`（光点存在、没指图标） | `模拟器已验证` |
| 模拟器 `hud ray 0 -20` | `光标=显示(0.95 m 命中) 命中=收起图标`（光点贴在图标上） | `模拟器已验证` |
| 模拟器停 0.4 s | 日志 `HUD 面板展开（指向图标）`，`面板=展开` | `模拟器已验证` |
| 模拟器指向面板（`hud ray -36 14`） | `光标=显示(1.15 m 命中) 命中=左上·导航 落点=0.50,0.50` | `模拟器已验证` |
| 真机 | 未测 | `未验证` |

## 5. 未决问题

1. **真机扳机**：`手柄点击图标` / `手柄点击（收起态任意位置）` 两条分支只有代码路径，无端到端证据。
   真机验证前不要把"点图标能开面板"当成已验证。
2. **光标对比度**：0.7° 的点压在 3° 图标中心，是否够醒目需真机人眼确认。
   若不够，只调 `CURSOR_ANGULAR_DIAMETER_DEGREES` 与 `renderPointerDot()` 的外环亮度，
   **不改**命中判定（那是另一条不变式）。
3. **手在胸前的视差**：真机射线原点在手腕而非眼睛，"指图标"的实际手感待真机评估；
   若普遍偏低/偏高，选项是加"射线原点校正"，而不是把图标容差放大。
