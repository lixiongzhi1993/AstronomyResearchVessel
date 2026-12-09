# 修改报告：抓握跟随手腕旋转（平板 / 驾驶三件套底座 / 锚点模型）与锚点模型自锁定

- 日期：2026-12-08
- 触发：用户反馈（2026-12-08）
- 影响面：需求 · 设计 · 代码（`interaction` / `tablet` / `cockpit/adapter` / `navsphere` / `platform` / `debug/command`）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 需求补充 | 抓握只有"抓住 + 跟手平移" | 抓住后整件**跟手腕旋转**；平板 / 驾驶三件套底座 / 锚点模型三处都要 | 用户 2026-12-08：「平板电脑在握持移动时，仅能平移无法跟随我的抓握手势旋转姿态，需要补上此功能，包括飞行控制3件套、锚点模型」 |
| 2 | 设计新增 | 无旋转步进口径 | 旋转**量化到 1° 步进**（绕增量轴圆整转角，轴不变） | 用户 2026-12-08：「旋转角度步进暂定1度」 |
| 3 | 设计核实 | 假设平台有"单手握拳旋转实体"的接口 | 平台**没有**：`detectSpatialRotateGesture` / `detectSpatialTransformGesture` 都是**双手捏合**、且挂在 `SpatialView` 的 Compose `pointerInput` 上；本项目改用腕关节姿态 | 用户 2026-12-08：「如果有平台官方接口则以平台接口为标准」；SDK 6.2.8 与 KB 06 §2 原文 |
| 4 | 需求补充 | 锚点模型的抓握语义未登记 | 锚点模型**可见时 = 自锁定握持**（握拳 3 s）；**不可见 = 不可操作**（不命中、不充能、已抓住立刻放下） | 用户 2026-12-08：「锚点模型在可见状态下应该也属于自锁定握持，不可见则不可操作」 |
| 5 | 设计新增 | 平板朝向不存盘（只存位置 + 正面朝向） | 平板完整姿态随 `CabinLayoutStore` 存盘 / 还原，下次启动保留玩家放下时的倾斜与滚转 | 第 1 条的直接后果：能转就必须能记住 |
| 6 | 调试能力 | 模拟器没有可动的手部关节（KB C37），"抓住 → 跟手 → 跟手腕转"整条链路无法取证 | 新增 `cabin hand <x> <y> <z> [偏航] [俯仰] [滚转] [fist\|open]` / `cabin hand off` | KB C37；本轮验收需要 |

## 2. 每条变更的展开

### 2.1 抓握旋转跟随：为什么自建、为什么是腕姿态

- **原来的设计**：`TabletGrab` 与 `CockpitFixtureGrab` 只输出平移后的位置；抓住期间物体姿态保持玩家放下前的样子。
- **新的设计**：
  - 抓住那一刻记下 `起点物体姿态` 与 `起点手腕姿态`；
  - 每帧 $\Delta Q = Q_{hand,t} \cdot Q_{hand,0}^{-1}$（局部 → 世界），量化到 1° 后得到 $Q_{obj,t} = \Delta Q_{quantized} \cdot Q_{obj,0}$；
  - 手腕旋转数据缺失（`null` / 零四元数）时**保持上一帧姿态**，只平移 —— 不允许把物体拧回起点。
- **为什么不用平台接口**：SDK 里带旋转的只有 `detectSpatialRotateGesture()` / `detectSpatialTransformGesture()`，两者都要求**双手捏合**，回调挂在 `SpatialView` 的 `pointerInput` 上；本项目是"单手握拳抓住 3D 实体再拧手腕"，既不是双手捏合，也不是 Compose 视图手势。证据见 `docs/knowledge-base/pico-spatial-runtime/06-interaction-and-gestures.md` §2（官方文档原文，非实测）。
- **为什么量化"累计增量"**：绝对刻度不会因为逐帧四舍五入而慢慢漂走；手停在 37.4° 就一直是 37°。
- **影响**：`TabletGrab.Step.rotation`、`CockpitFixtureGrab.moveWhole`、`NavAnchorHandGrab`（新）、`CabinLayoutStore.DevicePose.rotation`。

### 2.2 锚点模型：自锁定 + 不可见不可操作

- **原来的设计**：锚点模型只有手柄射线拖动（`NavAnchorDrag`），手部追踪路径没有接；可见性由导航球显示开关决定，但没有"隐藏后拒绝抓握"的闸。
- **新的设计**：
  - 清单登记 `GrabCatalog.navAnchor`（`nav.anchor`，`SELF_LOCKING`）；
  - 掌心到模型中心 ≤ 12 cm 且握拳满 3 s 才抓住（`GrabHold` 同一状态机）；
  - 抓住期间写回飞行会话的锚点位姿（位置 + 1° 步进姿态）；
  - `anchorVisible == false` 时：先 `release()` 再忽略一切命中 —— 已抓住会当帧报 `justReleased`，充能中的进度清零。
- **为什么抓握判据是球**：模型全长 9.5 cm、翼展 7.7 cm；手球 5.5 cm + 半长 + 余量 → 12 cm。用手部追踪噪声下的网格求交会随机跳"抓得住 / 抓不住"。
- **影响**：`navsphere/NavAnchorHandGrab`（新）、`interaction/GrabCatalog`、`PortholeEditorHost.updateNavSphere`。

### 2.3 调试手：只替换输入，不替换结论

- **新的设计**：`tablet/CabinHandProbe` 合成一只指定掌心位置、腕姿态（偏航 / 俯仰 / 滚转）与手势（握拳 / 张开）的右手；关节几何由 `HandGestureSynthesis` 生成，只有腕关节的旋转被覆盖。
- **为什么只覆盖腕关节**：分类器吃的是关节位置；抓握旋转读的是 `WRIST` 的 `rotation`。
- **纪律**：合成手走 `sampleCabinHand()` 同一条出口，去抖 / 分类 / 抓握状态机全部是产品代码（与 `avatar gesture` 同一条纪律）。
- **影响**：`tablet/CabinHandProbe`（新）、`debug/command` 两条指令、`PortholeEditorHost.sampleCabinHand`。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/changes/README.md` | 新增本报告一行 |
| `docs/knowledge-base/pico-spatial-runtime/06-interaction-and-gestures.md` §2 | 已有"旋转 / 变换必须双手捏合"的官方原文，本轮只引用，无改动 |
| `docs/design/nav-sphere.md` §7 | 新增「手抓握路径」小节：自锁定 3 s / 12 cm 球判据 / 1° 腕增量跟随 / 不可见不可操作 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `GrabRotationTest` 10 例 | 增量方向 / 1° 量化 / 双重覆盖 / 零四元数退化 / 偏航量化 全部通过 | JVM 已验证 |
| `NavAnchorHandGrabTest` 11 例 | 3 s 门槛、中途移开重新计时、跟手偏移、1° 跟转、松手锁定、隐藏即放下、重新显示重新计时 | JVM 已验证 |
| `TabletGrabTest` 20 例（新增 5 例） | 跟手腕转 1°、起点姿态叠加、无完整姿态不跟转、丢帧不拧回、松手清起点 | JVM 已验证 |
| `CockpitGrabHoldTest`（清单覆盖） | `nav.anchor` 归入 `SELF_LOCKING`，清单两向断言通过 | JVM 已验证 |
| 全量 `:app:testDebugUnitTest` | 6136 例 0 失败 / 1 跳过 | JVM 已验证 |
| 模拟器 `nav anchor`：握拳贴住 3 s | `抓握=抓住`（GrabHold 自锁定走产品路径） | 模拟器已验证 |
| 模拟器 `nav anchor`：手腕偏航 30° | `模型Δ 方位 -30.0°`（1° 量化后精确 30°，符号与坐标系一致） | 模拟器已验证 |
| 模拟器 `nav anchor hide`（抓握中） | 当帧报隐藏后 `抓握=松开`；继续握拳 4 s 仍是 `松开` | 模拟器已验证 |
| 模拟器 `tablet`：手贴板面握拳 | `TABLET-GRAB: 抓住平板` | 模拟器已验证 |
| 模拟器 `tablet`：手腕偏航 31.4° | `朝向 方位 45.0° → 14.0°`（= 31°，1° 量化在设备路径生效） | 模拟器已验证 |
| 模拟器 `tablet`：松手 | 日志 `姿态=已记录`，prefs 写入 `tablet.quat.*` | 模拟器已验证 |
| 模拟器重启后回读 | 平板仍是 `方位 14.0°`（完整姿态还原，不只正面朝向） | 模拟器已验证 |
| 驾驶三件套绝对旋转与壳随转（产品手路径） | 用 `cabin hand` 掌心贴住底座握拳 ≥3 s 起抓，`cockpit turn 90` 后 `cockpit status` 的 `抓握姿态` 保持转后角度（`-90° → 0°`），抓握区命中方向由 `X+` 切到 `Z+`，转回 `-90°` 又切回；同轮修 BUG-0316 | 模拟器已验证 |
| 驾驶三件套**腕姿态增量**跟转 | 数学与平板 / 锚点共用 `GrabRotation`（JVM 锁）；设备路径未单独验（`cabin hand` 能在抓持中改偏航，但尚未做"抓持后连续改偏航读角度"的一轮） | 未验证 |

## 5. 未决问题

1. **真机握拳旋转手感**：1° 步进是暂定值；真机上 0.5 m 外约 8.7 mm/格，是否够顺手需要真机验收。
2. **锚点模型"可见才可抓"的验收项**：已写进 `docs/design/nav-sphere.md` §7「手抓握路径」，模拟器上已按"隐藏即放下 + 继续握拳仍拒绝"验过。
3. **平板存盘迁移**：旧存档没有 `quat.*` 键时回落到"位置 + 正面朝向"，玩家已有的摆放不会丢；迁移只做向后兼容，不做写回。
4. **驾驶三件套腕姿态增量跟转**：绝对旋转与壳随转已在模拟器按产品手路径验过（`抓握姿态` 读数），但"抓着不动、只转手腕"这一形态还缺一轮设备取证；数学由 `GrabRotation` 的 10 例 JVM 锁覆盖。
