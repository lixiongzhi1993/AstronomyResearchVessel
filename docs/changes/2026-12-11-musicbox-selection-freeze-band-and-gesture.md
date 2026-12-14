# 修改报告：选中唱片冻结自转公转 · 曲名带改球面带 · 天体参与深度测试 · 手势模块独立

- 日期：2026-12-11
- 触发：开发人员真机实测反馈（四条）
- 影响面：需求（4 条）· 设计（`celestial-music-box.md` §8.5 / §9.5 / §10）· 代码（`musicbox`、`gesture`、`tablet/CabinFistKeys`）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 需求 | 放大唱片持续自转、沿轨道公转，玩家对着它设置音乐时目标跑掉 | **被掐捏 / 点选选中的焦点唱片暂停自转与公转**；`PLAYING` 例外（播放中要看到进度） | 用户 2026-12-11 反馈第 1 条 |
| 2 | 设计修正 | 十条曲名带是**水平平面环**（法线 `+Y`），按极角摆高度与半径 | 每条带是一圈**球面带**（球面上一段纬度区间），位置乘 `SURFACE_LIFT = 1.004` | 用户反馈第 2 条 + 设计 §9.5 原文「球面网格」 |
| 3 | 实现缺陷修正 | 天体材质 `setDepthWrite(true)` + `setDepthTest(false)` | `setDepthTest(true)`，保留 `depthWrite(true)` | 用户反馈第 3 条（见 [BUG-0368](../bugs/BUG-0368-musicbox-band-and-bell-occluded-by-body.md)） |
| 4 | 需求 | 捏合判定是"单阈值 + 每帧瞬时值"，真机手指抖动时逐帧掉；手势判定散落在 `CabinFistKeys` / `MusicBoxSystem` 两处 | 新增独立模块 `com.spacetraveler.gesture`：`HandPinchSignal` / `PinchHold` / `GestureKind` / `GestureRouting` / `HandGestureLatch`，双阈值滞回 + 200/300 ms 丢帧容忍 | 用户反馈第 4 条（查阅 Unity XRI / Ultraleap / OpenXR / Meta Interaction SDK 的通用做法） |

## 2. 每条变更的展开

### 2.1 选中唱片冻结自转与公转

- **原来的设计**（§8.5 运动表）：只写了「铃铛被拿起 / HUD 带显示 → 自转暂停」与「`ARMED` / `SWITCHING` → 自转暂停」，
  公转在任何时候都推进。
- **新的设计**：新增一条**焦点冻结**口径 —— 「被选中（放大 20 cm）的唱片在**非播放**状态下，
  自转与公转同时暂停；`PLAYING` 时不冻结」。判据只有一个纯函数：

  ```kotlin
  SelectionFreeze.isFrozen(recordId, focusedRecordId, state) =
      recordId == focusedRecordId && state != BellState.PLAYING
  ```

  公转（`runtime.phaseRad` 累加）与自转（`PlaybackSpin.nextSpinRad(frozenBySelection = ...)`）
  调**同一个**判据，不允许两处各写一份。
- **为什么改**：用户原话「被掐捏选中的天体唱片暂停自转和公转，方便设置音乐」。
  设计原来没覆盖"玩家正对着这张唱片操作"这个场景，只覆盖了"铃铛被拿起"。
- **影响**：`MusicBoxSystem.advance` 的公转累加与 `nextSpinRad`；`PlaybackSpinTest` 增加冻结用例。
- **没覆盖的**：缩略唱片（未被选中的轨道球）仍按 §8.5 公转，这是设计意图（它们不是操作对象）。

### 2.2 曲名带：平面环 → 球面带

- **原来的设计/实现**：带用 `unitRingMesh(segments, halfWidth)` 生成水平平面圆环，摆到
  `y = R·cos(polar)`、缩放径向 `R·sin(polar)`。在赤道近似相切，在高纬与球面**斜交**：
  极角 25.8°（纬 64°）时环面几乎竖起来，半径 `R·sin(polar)` 使内半宽直接切进球体。
- **新的设计**：几何由 `SphericalBandGeometryFactory.create(polarCenter, widthRad, segments)` 生成：
  - 两条边界纬线 `[polarCenter − width/2, polarCenter + width/2]`，沿经度 `segments` 等分；
  - 顶点位置 = 球面单位方向 × `SURFACE_LIFT`（1.004，0.10 m 球上 0.4 mm）；
  - 法线 = 单位球面方向；索引绕序与 `UnitSphereGeometry` 完全一致（`(a, a+1, b)` / `(a+1, b+1, b)`）。
  - 带宽以**角宽**给出：`PlaybackBell.bandWidthRadians() = 0.02 / R`。
- **为什么改**：用户原话「音乐名称所在的环带面应该与天体球面相切……嵌入天体内部无法看到」。
  设计 §9.5 本来就写「每条带是一圈**球面网格**」，是实现的偏离（见 BUG-0368）。
- **影响**：`MusicBoxAssets.unitSphereBandMesh`、`MusicBoxTurntableRig` 建件段与 `setBandsCenter`
  （球心不再叠加高度）、`PlaybackBell.bandWidthRadians`；新增 `SphericalBandGeometryTest`。
- **没覆盖的**：极区文字被球面拉伸（同一纬度按经度重复）属于可读性设计，不在本轮。

### 2.3 天体材质参与深度测试

- **原来的设计/实现**：`createBodyMaterial` 用 `OPAQUE + depthWrite(true) + depthTest(false)`。
  注释里从未说明为什么关深度测试。
- **新的设计**：`depthTest(true)`。球体是不透明的，正常写深度；
  于是"铃铛在球面前 5 mm → 看得见"、"球体背面的曲名带 → 被正确挡住"都成立。
- **为什么改**：用户原话「有些角度下铃铛会与天体唱片的渲染画面之间出现"干扰"，
  导致只能看到天体唱片，看不到铃铛」。深度测试关闭时既不比较也不写深度，覆盖关系退化成交付顺序（BUG-0368）。
- **影响**：所有用 `createBodyMaterial` 的地方（缩略唱片、放大唱片、全息脱离后的世界实体）。
  **不影响**全息预览（那用的是 `createHologramMaterial`，加法半透明、按设计不测深度）。
- **没覆盖的**：曲名带材质仍是 `depthTest(true) + depthWrite(false)`，这一假设现在才真正成立。

### 2.4 手势独立模块 + 双阈值滞回

- **原来的设计/实现**：捏合 = 分类器单阈值（比值 ≤ 0.45）的**每帧瞬时值**；
  握拳 = `HandGestureTracker` + 0.25 s 保持。判定散落在 `CabinFistKeys` 与 `MusicBoxSystem.feedHand`。
- **新的设计**：独立包 `com.spacetraveler.gesture`（零 SDK 依赖，纯 JVM 可测）：

  | 文件 | 职责 |
  | --- | --- |
  | `HandPinchSignal` / `HandPinchSignalReader` | 把平台 `pinchValue` 与几何（指尖距 / 掌宽）收进一个不可变快照 |
  | `PinchHold` | **双阈值滞回**：进入 `strength ≥ 0.80` 或 `ratio ≤ 0.45 且 指尖距 ≤ 20 mm`；释放 `strength < 0.60` 或 `ratio ≥ 0.62 或 指尖距 ≥ 30 mm`。跟踪丢失时保留 **200 ms**（未持有）/ **300 ms**（已持有） |
  | `GestureKind` | 一只手同一时刻只有一种手势；`resolve` 的优先级：掐捏 > 握拳 |
  | `GestureRouting` | 物体接受状态机 + 广相位 + 单遍最近：`accepts` 能力过滤 → 平方距离剔除 → 最近者 |
  | `HandGestureLatch` | 单手锁存：手势不变期间目标不变；目标失效就放掉而**不改抓第二件**；掐捏结束后 0.25 s 内握拳被抑制 |

- **为什么改**：用户原话「铃铛掐捏拿起来会很容易掉回去，似乎是掐捏持有判定的问题，
  建议将手势操作作为一个单独的独立模块……设计本项目多物体，双手手势交互系统」。
  单阈值在真机（合成手帧约 24 fps）上会在 0.45 附近逐帧穿越 ⇒ 铃铛每隔几帧掉回北极。
- **影响**：`CabinFistKeys` 改用 `PinchHold`（左右手各一份状态）；
  `MusicBoxSystem` 用 `GestureKind.resolve` + `GestureRouting.route` + `HandGestureLatch.suppressGrabAfterPinch`。
- **没覆盖的**：**两只手同时各抓一件**（左手拿铃铛、右手抓乐器）仍未打通 ——
  `feedHand` 只接**一只**手（`gestureHand`）与合并后的 `grabKey` / `primaryPinch`，
  内部 `handBellRecordId` / `handHologramGrabbed` / `instrumentGrab` 都是单实例。
  锁存层（`HandGestureLatch.next`）与路由层已具备"每手一份"的能力，缺的是组合根把两只手分别喂进来的改造。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`design/celestial-music-box.md`](../design/celestial-music-box.md) §8.5 | 运动表增加"焦点冻结"一行与判据 |
| [`design/celestial-music-box.md`](../design/celestial-music-box.md) §9.5 | 带几何明确为"球面带（纬度区间）"、角宽公式、表面抬升 |
| [`design/celestial-music-box.md`](../design/celestial-music-box.md) §10 | 补充"天体不透明材质必须参与深度测试"的约束 |
| [`design/interaction-arbitration.md`](../design/interaction-arbitration.md) §4.6 / §4.7 | 指向新模块与双阈值口径 |
| [`bugs/BUG-0368`](../bugs/BUG-0368-musicbox-band-and-bell-occluded-by-body.md) | 新建：带嵌进球体 + 铃铛被球体覆盖 |
| [`bugs/README.md`](../bugs/README.md) | 症状表 + 索引表各加一行 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `:app:compileDebugKotlin` | 通过 | — |
| `SphericalBandGeometryTest`（4 例） | 顶点半径恒为 `SURFACE_LIFT`、三角形朝外、带宽角宽、UV 北→南 | `模拟器已验证`（JVM） |
| `PlaybackSpinTest`（含 `SelectionFreeze`） | 焦点冻结 / `PLAYING` 不冻结 / 非焦点不冻结 | `模拟器已验证`（JVM） |
| `PinchHoldTest` / `GestureKindTest` / `GestureRoutingTest` / `HandGestureLatchTest` | 双阈值滞回、丢帧容忍、单手一种手势、锁存不改抓 | `模拟器已验证`（JVM） |
| `MusicBoxOrbitTest` | 新增 `bandWidthRadians() == 0.2 rad` | `模拟器已验证`（JVM） |
| 真机画面 | 极区曲名、绕唱片一圈的铃铛可见性 | `未验证` |

## 5. 未决问题

1. **双手并发抓握**：见 §2.4「没覆盖的」。需要把 `feedHand` 改成左右手两个输入，
   内部三个持有状态（铃铛 / 全息球 / 中心乐器）各按手分开。属于结构性改造，单独一轮做。
2. **极区曲名可读性**：球面带在极区把同一张字横向重复，字会被曲面拉伸。需要真机人眼确认是否需要改字号或重复次数。
3. **`depthTest(true)` 的连带影响**：天体现在会被更近的舱内物体遮挡（几何上正确），
   但"是否看起来更自然"需要真机确认；若出现"天体被半透明 HUD 压暗"的观感问题，
   应调整 HUD 的深度策略而不是把天体改回不测深度。
