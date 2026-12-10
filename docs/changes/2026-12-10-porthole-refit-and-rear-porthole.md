# 修改报告：舷窗自动重铺（放不进当前房间就重铺）+ 默认前左右三扇（不要后舷窗）

- 日期：2026-12-10
- 触发：用户反馈「舷窗未贴合墙壁，需要注意，建议增加前后舷窗」
- 影响面：需求 · 设计 · 代码（`window/model` / `window/session` / `window/render` / `window/demo` / `tablet` 组合根）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计（存档口径） | 舷窗记录只有 `id / state / shapes / outline / style / host / anchor` | 新增 `autoInstalled: Boolean`，标出「系统默认装的窗」；v1 存档读回时一律当 `false` | 需要区分"代码装的窗"与"玩家画的窗"，前者允许按新房间重铺，后者不许改几何 |
| 2 | 设计（存档格式） | `PortholeRegistryCodec.VERSION = 1` | `VERSION = 2`，多写一行 `auto=1`；`MIN_READABLE_VERSION = 1` 仍可读，v1 快照里"只有 1 扇、且放不进任何当前墙"的窗按自动窗处理 | 不改格式就必须改用户几何；加一列比改几何便宜 |
| 3 | 需求（贴合） | 自动整墙窗一旦放不进新扫描的墙（房间变小），就永久 `host = null`，渲染回退按前墙框画 ⇒ 窗框探出墙外 29 cm 两侧悬空 | 恢复时先判 `staleAutoWindows`：自动窗（或 v1 单窗遗留）**放不进任何当前墙面**就丢弃并按新墙重铺一扇整墙窗 | [BUG-0279](../bugs/BUG-0279-porthole-stuck-detached-after-rescan.md) 第 4 次复现（真机 `PB3110MGLB140225B`：旧窗 1.72 m 宽 vs 现墙 1.14 m） |
| 4 | 需求（前左右三扇） | 默认布置只有前墙整墙窗（+ 调试开关下的五向观察窗） | 默认布置 = **前墙整墙窗 + 左墙侧舷窗 + 右墙侧舷窗**（圆形，缺哪侧补哪侧、已有窗不重复装）；**后墙不装** | 用户 2026-12-10 原话「建议增加前后舷窗」→ 当日改口「增加前方，左右方位的舷窗，不要后舷窗」 |
| 5 | 结构（组合根） | 组合根自己调 `installMarkedWallViewport` / `installFlightViewport` / `installObservationPortholes` | 整段默认布置搬进新文件 `window/demo/DefaultPortholeLayout.kt`，组合根只留一行 `installDefaultPortholes(registry, surfaces)` | `HostBudgetRules`：默认布置是领域决策（不需要帧节拍 / Stage 句柄）；搬出后 import 672 → 670 |

## 2. 每条变更的展开

### 2.1 自动窗 vs 玩家窗：`PortholeRecord.autoInstalled`

- **原来的设计**：注册表里所有窗一视同仁。`attachFloatingToFrontWall` / `attachFloatingToStoredWall` 只在
  `footprintFits`（墙半宽 + 0.20 m 松弛）内吸附，超出就保持 `host = null`（脱开）。
  这个规则本身是给**玩家手绘的异形窗**留的退路 —— 玩家画的形状不许代码改。
- **新的设计**：默认布置产生的窗带 `autoInstalled = true`（`MarkedWallViewport` / `FlightViewportLayout` /
  `SideWallViewport` 三条创建路径都打标）。恢复时只有带标（或 v1 遗留单窗）的脱开窗才可能被丢弃重铺；
  `autoInstalled = false` 的窗行为完全不变 —— 玩家画的窗仍可脱开、仍不被改写。
- **为什么改**：真机日志里那扇 1.72 × 1.65 m 的窗是**上一间大房间**里自动装的，房间变小后它既不合规
  （放不进 1.14 m 宽的墙）又不会自我修正，而渲染兜底把脱开窗画到前墙框上 ⇒ 窗框悬空。
- **影响**：`window/model/PortholeModel.kt`、`window/session/PortholeRegistryCodec.kt`、
  `window/render/PortholePlaneFrames.kt`、`window/demo/*`、`tablet/PortholeEditorHost.kt`。
- **没覆盖的**：不做"按比例缩放旧窗"，也不做"部分可见的自动窗保留"；判据只有"放不放得进任何当前墙面"。

### 2.2 存档 v2（`auto=` 行）

- **原来的设计**：`PortholeRegistryCodec.VERSION = 1`，每扇窗一行头，无扩展字段位。
- **新的设计**：`VERSION = 2`；自动窗在头行追加 `auto=1`（玩家窗不写）。读档按版本解析：
  v2 读 `auto=1`；v1 视为 `autoInstalled = false`，但允许"唯一一扇窗 + 放不进任何当前墙"按遗留自动窗处理。
  读档返回 `PortholeSnapshot(records, nextId, version)`，组合根用 `version` 决定要不要启用遗留兜底。
- **为什么改**：不能靠"形状恰好等于默认配方"来猜来源（玩家可以画得一模一样）；
  也不能把旧格式一律当自动窗（会删掉玩家的窗）。版本号是唯一可靠来源。
- **影响**：`PortholeRegistryCodecTest` 补 v2 往返、`auto=` 保留、v1 兼容三组用例。
- **没覆盖的**：不迁移 `porthole_state.xml` 之外的任何偏好键；v1 快照里的多窗房间不做遗留兜底（判据无法成立就不猜）。

### 2.3 `staleAutoWindows`：放不进当前房间的自动窗

- **原来的设计**：`attachFloatingToFrontWall` 失败 → 窗留在脱开态，渲染层 `frameOfPorthole` 把它挂到前墙框上照画。
- **新的设计**：恢复阶段先算 `staleAutoWindows(records, surfaces, legacyUnmarked)`：
  `state == REAL && host == null && (autoInstalled || 遗留单窗) && 没有任何当前墙面能容纳它的轮廓`。
  命中即从注册表删除，并记 `staleAutoDroppedIds`；随后若"没有任何窗挂在当前前墙上"，按新的墙重铺默认布置。
- **为什么改**：这三条判据合起来才等于"这扇窗物理上不属于这个房间"，缺一条都会误删（状态未定的窗 / 有主的窗 / 其实放得下的窗）。
- **影响**：`window/render/PortholePlaneFrames.kt`（纯函数）、`tablet/PortholeEditorHost.kt`（恢复阶段）。
- **没覆盖的**：不做"墙变大后自动扩张旧窗"；墙变大时旧窗仍贴着原锚点，是否扩张留给玩家自己调。

### 2.3.1 判据只能看**墙**：地板 / 天花板不是"窗外"（2026-12-10 晚补）

- **原来的设计**：上面那条"没有任何当前墙面能容纳它的轮廓"实际实现成遍历**全部承载面**（含 `FLOOR` / `CEILING`）。
- **新的设计**：新增 `SurfaceKind.isWall`（`FRONT` / `BACK` / `LEFT` / `RIGHT`），`staleAutoWindows` 与
  `attachFloatingToStoredWall` 只在墙里找候选；`HostSurface.isWall` 供调用侧转用。
- **为什么改**：真机 04:43 那次只扫到 `墙=1` + `FLOOR 0.79×1.41 m` + `CEILING 2.31×2.33 m`，
  两扇自动窗都放不进那面墙、但都放得进天花板 ⇒ 判据认为"还有面放得下"、不重铺；
  而前墙兜底只看前墙 ⇒ 两扇永久悬浮、窗外只剩玻璃（用户原话「舷窗未贴墙，无法看到外部画面，影响调试」）。
  一块天花板的尺寸比任何窗都大，"放得下"这件事在水平面上永远成立，等于把判据写废。
- **影响**：`window/render/RoomSurfaceFrames.kt`（`SurfaceKind.isWall` / `HostSurface.isWall`）、
  `window/render/PortholePlaneFrames.kt`；回归锁 `PortholeRestoreAttachmentTest` 新增两例
  （放得进天花板仍要重铺 / 天花板不进侧墙找回候选）。
- **没覆盖的**：不改变"地板 / 天花板本身可以放舷窗"这一调试能力（`porthole attach 1 ceiling` 仍可用），
  只是不让它们参与**自动重铺的**"放得下"判定。

### 2.4 默认后舷窗

- **原来的设计**：默认布置 = 前墙整墙观察窗；另有调试开关 `DEBUG_OBSERVATION_PORTHOLES` 的五向观察窗（默认关）。
- **新的设计**：默认布置追加一扇后舷窗（`SurfaceKind.BACK`），规格与前墙同一条规则：
  先按墙皮撒点取凸包（`installMarkedWallViewport`），退化时回退切角矩形（`installFlightViewport`）。
  触发条件：本次扫描有后墙、且后墙上还没有任何窗（`host.planeId` 相同）。
- **为什么不定义船头**：舷窗只是观察口。船头方向仍只由锚点模型姿态 `Δ` 与天空姿态 `A` 决定（`docs/design/flight-controls.md`），
  后舷窗不参与任何航向计算，星尘流向也不随窗口增加而改变。
- **影响**：新增 `window/demo/SideWallViewport.kt`、`window/demo/DefaultPortholeLayout.kt`（原后墙方案 `RearWallViewport.kt` 当日改口后删除）；`window/session/PortholeStore.kt` 增加一次性「侧舷窗已补齐」标志；
  `RoomSurfaceFrames.HostSurface` 增补 `patches` 供后墙复用同一套撒点。
- **没覆盖的**：不做"后墙不存在时的假后墙"（单面墙房间不加后舷窗）；不做左右侧舷窗的默认布置。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/design/grab-interaction.md` | 未改（本轮不涉及抓握判定） |
| `docs/bugs/BUG-0279-porthole-stuck-detached-after-rescan.md` | 追加第 4 次复现（根因 D：窗宽 > 墙宽）与"上次为何没拦住" |
| `docs/bugs/README.md` | BUG-0279 行次数 / 状态 / 锁同步 |
| `docs/index/files.md` | 新增 `SideWallViewport.kt` / `DefaultPortholeLayout.kt` / `SideWallViewportTest.kt` 三行（后墙方案两行已移除） |
| `docs/changes/README.md` | 本报告索引行 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `PortholeRestoreAttachmentTest` | 自动窗放不下 → 被丢弃；玩家窗放不下 → 保留；v1 唯一窗 → 按自动窗处理；编辑中的窗不动 | JVM 已验证 |
| `SideWallViewportTest` | 左 / 右墙能装、前 / 后 / 顶 / 底拒绝、太窄的墙不硬塞、大墙半径被 0.45 m 截断、窗+边框不出墙 | JVM 已验证 |
| `PortholeRegistryCodecTest` | v2 往返保留 `auto=`；v1 读回 `autoInstalled = false` | JVM 已验证 |
| `HostBudgetTest` | 组合根 import 672 → 670、函数 / 字段 / 包不变 | JVM 已验证 |
| 全量 `:app:testDebugUnitTest` | 722 套 / 6 652 例，失败 0、错误 0、跳过 1 | JVM 已验证 |
| 索引 `build_index.py --check` | 退出码 0 | JVM 已验证 |
| 真机 `PB3110MGLB140225B` | 待装包复核：前窗是否贴合 1.14 m 墙、后舷窗是否出现、侧向是否还有悬空框 | 未验证 |

## 5. 未决问题

- 真机后墙不在本次扫描里时（只扫到一面墙的房间），后舷窗不出现 —— 这是设计而非缺陷，但需要真机确认用户所在房间能扫出后墙。
- 旧窗被丢弃后 `nextId` 不回退（id 只增），删除记录后 id 出现空号；这是既有口径，本轮不引入回收。
