# 修改报告：悬浮舷窗恢复期自愈 + 前墙固定为几何选墙

- 日期：2026-12-05
- 触发：用户反馈（「大舷窗未透视窗外星空，是此舷窗没有贴墙，还是别的原因？」
  +「望远镜的窗口似乎没有贴墙，导致无法查看窗外星空，按照设计，望远镜必须贴墙放置」）
- 影响面：设计（[`design/porthole-editor.md`](../design/porthole-editor.md) §5.4 恢复口径、
  [`design/flight-controls.md`](../design/flight-controls.md) 风挡承载墙）· 代码（`window` / `tablet`）·
  测试（`window.render`）

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计（恢复口径） | 恢复时只做 `reconcileHosts`：平面 id 对不上 ⇒ `host = null` 转悬浮，**没有回挂路径**；悬浮还会被存档落盘（不写 `host=` 行）⇒ 此后每次启动都只剩玻璃 | `reconcileHosts` 之后再跑纯函数 `attachFloatingToFrontWall`：`host == null` 且**轮廓整体落在本次扫描前墙矩形内**（含 `DEFAULT_WALL_SLACK_M = 5 cm`）的窗吸附回前墙，`anchor` / `outline` 原样保留；轮廓出墙的仍悬浮 | 用户原话 + 根因 A（[BUG-0279](../bugs/BUG-0279-porthole-stuck-detached-after-rescan.md)） |
| 2 | 设计（选墙口径） | `PortholeEditorHost.sync()`：注册表为空用 `noseWall()`（面积最大、朝向前方），注册表非空退回 `bestWall()`（离玩家最近） | **一律** `noseWall() ?: bestWall(...)`，前墙只由几何决定，与注册表状态无关 | 用户原话（望远镜必须贴墙）+ 根因 B（同上） |
| 3 | 不变式 | — | `SurfaceKind.FRONT` 在同一次房间扫描内不随注册表内容变化；被自愈的窗其 `anchor` / `outline` 逐点不变（只补 `host`） | 本次新增 |

## 2. 每条变更的展开

### 2.1 悬浮窗恢复期自愈

- **原来的设计**：[`porthole-editor.md`](../design/porthole-editor.md) §5.4「宿主重建」原文 ——
  「`reconcileHosts`：平面 id 不在当前扫描 / 重心离墙边超过 `RESTORE_WALL_SLACK_M = 0.05 m`
  ⇒ `host = null`（转背面玻璃），**绝不挪到另一面墙**」。
  这条本身是对的（不硬吸到别的墙），但少了一个前提：**平面 id 会因为房间重扫而变**。
  模拟器实测同一面墙的 `origin` 从 `0.75,2.03,-3.31` 变到 `2.00,1.93,-4.20`，
  `planeId` 随之 `15881377 → 15434401 → 15762102`（三次；`PlaneFrame.planeIdOf` 把法线与偏移量化到 1 cm）。
  于是"一次错配"通过 `encode()`（悬浮窗不写 `host=` 行）变成**永久状态**。
- **新的设计**：恢复流程 = `reconcileHosts` → `attachFloatingToFrontWall(reconciled, frontSurface)`。
  判据为纯几何：轮廓各点与 `anchor` 的平面坐标都落在 `halfWidth + 5 cm` / `halfHeight + 5 cm` 内；
  轮廓为空时退化成看 `anchor`。命中只补 `host = frontSurface.hostPlane`。理由：
  离墙窗渲染时本来就画在前墙上（`frameOfPorthole` 的默认面），所以"轮廓在前墙内"的悬浮窗
  在画面上就是这面墙上的窗，吸回去不改变它看起来的位置。
- **为什么改**：用户看到的是"窗里只有一层玻璃"。修前 `PORTHOLE-RENDER -> DETACHED_GLASS`，
  修后 `UNIVERSE`。不改的话这条状态会一直跟着存档走。
- **影响**：`window/render/PortholePlaneFrames.kt`（新增纯函数 + 常量）、
  `tablet/PortholeEditorHost.kt`（`restorePortholesIfNeeded` 多一道）、
  新测试 `window/render/PortholeRestoreAttachmentTest.kt`（8 例）。
- **没覆盖的**：真正的空间锚点仍未做 —— 存档仍是 `planeId` + 墙面平面坐标，
  跨设备 / 换房间仍可能转悬浮（只是现在会自愈回前墙，而不是永久玻璃）。

### 2.2 前墙固定为几何选墙

- **原来的设计**：`sync()` 里"注册表为空 ⇒ `noseWall()`，非空 ⇒ `bestWall()`"的两条分支
  （2026-11-23 之前的临时口径，本意是"已有布置时挑离玩家最近的墙，别把窗搬远"）。
- **新的设计**：见 [`flight-controls.md`](../design/flight-controls.md)「铺在哪面墙」——
  一律 `noseWall()`（面积最大 + 朝向玩家 + 前方 75° 内），失败才退 `bestWall`。
- **为什么改**：已有布置是按**宿主平面 id** 对齐的，`wall` 只决定"FRONT 是哪一面"，
  所以固定用大墙不会把玩家的窗搬走；而 `bestWall` 会在恢复出舷窗后的重扫里把 FRONT
  换成 0.66 m 外的一段（现场是床头板类家具面），望远镜按 `surfaces.first(FRONT)` 安装 ⇒
  `装配根=(0.025,0.000,0.044)`，看起来装在房间中央。
- **影响**：`tablet/PortholeEditorHost.kt` 的 `sync()`。
- **没覆盖的**：房间只有小墙时（`noseWall()` 返回 null）仍走 `bestWall` —— 此时望远镜只能装在小墙上，
  受 `WALL_MARGIN_M` 与球冠半径约束，可能夹到墙心。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`design/porthole-editor.md`](../design/porthole-editor.md) §5.4 | 新增「悬浮自愈（2026-12-05）」一行；「宿主重建」行保留（仍是第一道判定） |
| [`design/flight-controls.md`](../design/flight-controls.md)「铺在哪面墙」 | 新增 2026-12-05 修正：不再按注册表状态分叉 |
| [`requirements/notes-2026-12-05.md`](../requirements/notes-2026-12-05.md) | 第六轮 / 第七轮会话条目 |
| [`bugs/BUG-0279`](../bugs/BUG-0279-porthole-stuck-detached-after-rescan.md) | 缺陷记录（现象 / 两条根因 / 修复 / 复现历史 / 复测清单） |
| [`requirements/index.md`](../requirements/index.md) | 新增一行「悬浮舷窗恢复期自愈 + 前墙固定」 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `PortholeRestoreAttachmentTest` 8 例 | 整墙窗重吸附 / 出墙不吸附 / 只重心在内也不吸附 / 5 cm 贴边 / 已吸附原样返回 / 残档按重心 / 多扇互不影响 / 吸附后落面走宿主平面 | `模拟器已验证`（JVM） |
| 模拟器冷启（两次，平面 id 都不同） | `PORTHOLE-RESTORE: 已恢复 1 扇（悬浮 0，重新吸附回前墙 1）`、`PORTHOLE-RENDER -> UNIVERSE`、`porthole side 显示=星空 Portal=开` | `模拟器已验证` |
| 望远镜贴墙 | `TELESCOPE-INSTALL: 墙=6.55x3.21 m 锚点x=-1.610 m`、`装配=(-0.078,0.000,-3.745) 窗心=(-0.091,1.226,-4.365)`、`Portal 已挂上`、`安装完成 关节=就位 Portal=true 窗框=true` | `模拟器已验证` |
| 前墙不随注册表切换 | 恢复出舷窗后 `room retry`（注册表非空）两次冷启都停在同一面 `6.55 × 3.21 m` 墙 | `模拟器已验证` |
| 舷窗像素 A/B | 未取得（模拟器空间层取证限制，KB C20 / C93） | `未验证` |

## 5. 未决问题

- **空间锚点**：仍是 `planeId` + 平面坐标。真机换房间 / 换设备时靠几何自愈兜底，但会丢"在哪面墙"的语义。
- **自愈的边界**：只对 `SurfaceKind.FRONT` 生效。玩家把窗挂在侧墙、重扫后 id 变了，仍按离墙玻璃处理
  （侧墙没有"轮廓落在这面墙内"的默认落面口径，不能照搬）。
- **`bestWall` 的兜底**：`noseWall()` 返回 null 时望远镜会装到最近的墙上，可能被 `WALL_MARGIN_M` 夹到墙心，
  尚未实测。
