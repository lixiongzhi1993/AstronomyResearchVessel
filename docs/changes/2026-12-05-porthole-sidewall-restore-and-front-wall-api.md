# 修改报告：侧墙舷窗恢复期自愈 + 前墙兜底收窄 + 选墙 / 锚点夹取可测化

- 日期：2026-12-05
- 触发：用户「上一轮会话有未完成的工作，则本轮会话负责完成收尾，注意需要做模拟器端的测试验证才能验收」
- 影响面：设计（恢复口径）· 代码（`window/render`、`room`、`telescope`、`tablet`）· 缺陷记录（[BUG-0279](../bugs/BUG-0279-porthole-stuck-detached-after-rescan.md)）

上一轮留了四项未完成：空间锚点（需产品决策）、侧墙窗自愈（缺口径）、舷窗像素 A/B（需真机）、
`bestWall` 兜底未实测。本报告只覆盖其中**能本轮收尾的三项**（侧墙自愈、兜底可测化、前墙选择可测化）；
空间锚点与像素 A/B 的边界见 §5。

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计（恢复口径） | 恢复时只把"轮廓落在前墙矩形内"的 `host == null` 窗吸回前墙；侧墙窗重扫失配后**没有任何回挂路径** | 新增 `attachFloatingToStoredWall`：用存档里 `host` 的**半宽 / 半高**在本次扫描中找**唯一**尺寸一致的墙，轮廓仍落在那面墙矩形内就吸回，`anchor` / `outline` 不动；多面墙尺寸相同则不吸（进 `ambiguousIds`） | 上一轮交接 §3「侧墙窗的自愈只对 `SurfaceKind.FRONT` 成立」 |
| 2 | 设计（恢复口径，**本轮实测发现的缺陷**） | 前墙兜底对所有 `host == null` 的窗生效 —— 一扇原本挂左墙、失配且轮廓超出左墙的窗，会因"轮廓恰好落在前墙矩形内"被**吸到前墙**（窗从侧墙跳到前墙） | 前墙兜底只接受"坐标属于前墙"的窗：存档里本来没有 `host` 行的悬浮窗，或存档那面墙的**宽度**与本次前墙一致（容差 5 cm）；侧墙窗一律不参与 | 2026-12-05 16:22 模拟器实测：`按存档墙 0 + 前墙兜底 1`、`墙=前墙` |
| 3 | 代码结构（可测化） | `sync()` 里内联 `scan.noseWall() ?: scan.bestWall(...)`；锚点夹取内联在 SDK 适配层 | 抽成纯函数 `RoomScan.chooseFrontWall(...)` 与 `TelescopeInstallPlacement.clampWallAnchorX(...)`，各配 JVM 用例 | 上一轮交接 §3「`bestWall` 兜底未实测」 |
| 4 | 缺陷记录 | 仅"前墙窗失配"这一族 | 追加"侧墙窗失配"与"前墙兜底过度"两条子根因、本轮实测证据与组合锁 | 本轮模拟器证据 |

**没有改**：存档格式（仍是 v1，`host=planeId;halfWidth;halfHeight` 不变）、望远镜资产与渲染管线、
`SurfaceKind` 的方位判据、默认窗与望远镜安装面（仍是 `SurfaceKind.FRONT`）。

## 2. 每条变更的展开

### 2.1 侧墙窗按存档尺寸找回（变更 1）

- **原来的设计**（上一轮 [`2026-12-05-porthole-restore-reattach-and-front-wall.md`](2026-12-05-porthole-restore-reattach-and-front-wall.md) §2.1）：
  恢复流程 = `reconcileHosts` → `attachFloatingToFrontWall(reconciled, frontSurface)`。
  后者只服务前墙，理由是"离墙窗渲染时本来就画在默认面（前墙）上"。
- **新的设计**：
  1. `reconcileHosts` 之后先跑 `attachFloatingToStoredWall(beforeReconcile, reconciled, surfaces)`：
     只处理"原来有 `host`、本次 `planeId` 对不上"的窗；候选墙 = 本次扫描承载面中半宽 / 半高都与
     存档 `host` 相差 ≤ `DEFAULT_WALL_SLACK_M`（5 cm）的那一面；再要求轮廓（无轮廓时用重心）
     整体落在那面墙矩形内（含 5 cm 容差）。**恰好一面命中才吸附**，多面命中记 `ambiguousIds`、
     保持悬浮。
  2. 再跑收窄后的 `attachFloatingToFrontWall`（见 2.2）处理真正悬浮的窗。
- **为什么只比尺寸、且要求唯一**：`planeId` 失配后，记录里唯一还能指向"原那面墙"的证据就是
  存档的半宽 / 半高；对称房间里两面尺寸相同的墙无法区分，这时**不猜**比猜错安全
  （猜错等于把玩家的窗挪到另一面墙，比暂时只剩玻璃更难解释）。
- **为什么高度不参与前墙判定、却参与侧墙判定**：侧墙各有独立尺寸，宽 + 高一起比才能锁定一面；
  前墙兜底需要认的是"这扇窗的坐标是不是前墙坐标"，而同一间屋所有墙的层高相同、前墙高度
  实测还会在 3.21 / 3.40 m 之间变（差 19 cm），只有**宽度**有区分力。

### 2.2 前墙兜底只处理前墙坐标（变更 2，本轮实测发现）

- **原来的设计**：`attachFloatingToFrontWall(records, frontSurface)` 对**所有** `host == null`
  的窗只看"轮廓是否落在前墙矩形内"。
- **新发现**：2026-12-05 16:22 模拟器实测（整墙窗挂左墙、注入不存在的平面 id 后冷启）：
  `PORTHOLE-RESTORE: 已恢复 1 扇（悬浮 0，重新吸附 1 = 按存档墙 0 + 前墙兜底 1）`、
  `#1 … 墙=前墙(平面=16566481)`。这扇窗的 `anchor` / `outline` 是**左墙平面坐标**，
  吸到前墙等于把窗换了面墙 —— 违反 `reconcileHosts` 注释里"绝不把窗硬吸到另一面墙上"。
- **新的设计**：兜底入参改成 `(beforeReconcile, reconciled, frontSurface)`，吸附条件加一条
  "坐标属于前墙"：`beforeReconcile[i].host == null`（真悬浮窗，渲染时本来就用默认面前墙）
  或 `|存档半宽 − 本次前墙半宽| ≤ slack`（就是前墙，只是 id 变了）。
- **代价**：一扇前墙窗若重扫后**宽度**变化超过 5 cm，不再被兜底吸回（保持悬浮）。
  实测前墙宽度 6.55 m 在多次冷启 / 重扫里稳定，这条代价可接受；日志会写 `悬浮 N` 并说明原因。

### 2.3 选墙与锚点夹取抽成纯函数（变更 3）

- `RoomScan.chooseFrontWall(windowWidth, windowHeight, sillHeight, viewer, forward)`：
  `noseWall() ?: bestWall(...)` 的唯一出口。`PortholeEditorHost.sync()` 改为调用它，
  行为不变（上一轮删掉分支后的语义原样保留），但兜底分支现在有 JVM 用例
  （1.76 m 高的墙：`canHost` 通过、`noseWall` 拒绝 ⇒ 兜底必须真的选到它）。
- `TelescopeInstallPlacement.clampWallAnchorX(eyePlaneX, wallHalfWidthM, marginM)`：
  把"墙太窄时锚点退到墙心"这条退化写成纯函数 + 3 组用例（够宽保留投影 / 太窄退墙心 / 恰好够宽）。
  SDK 适配层 `TelescopeInstallationRig` 改为调用它，**数值行为不变**（本轮模拟器读数一致）。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`design/porthole-editor.md`](../design/porthole-editor.md) §2「持久化」 | 「悬浮自愈」行改为两条：前墙兜底（只处理前墙坐标）+ 侧墙按存档尺寸找回（唯一命中才吸） |
| [`bug BUG-0279`](../bugs/BUG-0279-porthole-stuck-detached-after-rescan.md) | 追加根因 C（前墙兜底过度）、修复 4–6、本轮模拟器证据、组合锁、复现历史第 2 行 |
| [`requirements/index.md`](../requirements/index.md) | 该行描述与验证状态补侧墙自愈、注入实验、`bestWall` 兜底 JVM 覆盖 |
| [`requirements/notes-2026-12-05.md`](../requirements/notes-2026-12-05.md) | 新增「第八轮会话」 |
| [`changes/README.md`](README.md) | 本报告索引行 |
| `docs/index/files.md` | 新增 `room/FrontWallChoice.kt`、测试文件行；补 `PortholePlaneFrames.kt` 探针 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 全量单测 | `.\gradlew.bat :app:testDebugUnitTest` **569 套 / 5 401 例 / 0 失败 / 1 skipped**（本轮新增 15 例） | `模拟器已验证`（JVM） |
| 侧墙正路径（模拟器） | 虚拟小窗挂左墙（平面 `18558621`），注入不存在的 `planeId=99900001` 后冷启：`已恢复 1 扇（悬浮 0，重新吸附 1 = 按存档墙 1 + 前墙兜底 0）`、`#2 按存档墙面尺寸找回 → 左墙(平面=18558621)`、`porthole list 墙=左墙`；修复根因 C 之后用 `99900005` 复验同样通过 | `模拟器已验证` |
| 侧墙负路径（模拟器） | REAL 整墙窗挂左墙（轮廓 ±3.16 m > 左墙半宽 2.27 m），注入 `99900003` 后冷启：`悬浮 1`、`墙=悬浮`、`porthole side 显示=玻璃 Portal=未挂` | `模拟器已验证` |
| 修复前对照（模拟器） | 同一布置（未修复的包）：`按存档墙 0 + 前墙兜底 1`、`墙=前墙` ⇒ 缺陷可复现 | `模拟器已验证` |
| 前墙按尺寸找回（模拟器） | 前墙窗注入 `99900004` 后冷启：`按存档墙 1 → 前墙(平面=16566481)`，位置 `重心=(-0.307,-0.033)` 与存档一致 | `模拟器已验证` |
| 正常冷启（模拟器） | `已恢复 1 扇（悬浮 0，重新吸附 0 = 按存档墙 0 + 前墙兜底 0）`、`porthole side 显示=星空 Portal=开` | `模拟器已验证` |
| 前墙稳定（模拟器） | 恢复后 `room retry`：`ROOM-SURFACE: FRONT#16566481 … 6.55x3.40 m` 不变 | `模拟器已验证` |
| 望远镜（模拟器） | `TELESCOPE-INSTALL: 墙=6.55x3.40 m 锚点x=-1.051 m`、`r=0.809m（限1.10）`、`Portal 已挂上` ⇒ 夹取重构后仍保留玩家正前方投影（未退到墙心） | `模拟器已验证` |
| HUD | `hud status`：`实体=4/4` | `模拟器已验证` |
| 舷窗像素 A/B | **未取到**（空间层截图冻结，KB C93） | `未验证` |
| 真机 | 未验 | `未验证` |
| `bestWall` 兜底（设备端） | **模拟器不可构造**：需要一间"所有墙都低于 1.8 m、但仍有能承载 1.2×0.8 m 窗的墙（1.75–1.8 m）"的房间，模拟器与演示房间都有大墙 | `未验证`（JVM 已覆盖） |

注入实验的做法（可复现）：用 `porthole attach <id> <side>` + `porthole save` 摆好窗，
`force-stop` 后用 `adb shell run-as com.spacetraveler sed -i s/host=<真实id>/host=<不存在id>/ ...`
改存档里的平面 id（尺寸与坐标不动），再 `am start … --ez …OPEN_STAGE true` 冷启。
这只构造"同一面墙换了 id"的前置条件，不修改任何几何或产品代码。

## 5. 未覆盖的（明确留给下一次）

- **空间锚点**：存档仍是 `planeId` + 墙面平面坐标。是否改成"房间坐标 + 相对墙面"或平台 anchor UUID
  需要产品决策（两种方案影响换房间 / 换设备的语义与迁移），本轮不动存档 v1。
- **舷窗 / 望远镜的像素级星空 A/B**：模拟器空间层截图会冻结（KB C93），只能真机补。
- **`bestWall` 兜底的真实房间形态**：模拟器没有矮墙房间，只有 JVM 用例；真机若出现
  "所有墙都矮"的房间，必须看 `TELESCOPE-INSTALL: 墙=… 锚点x=…` 是否被夹到墙心。
- **侧墙窗尺寸变化超过 5 cm**：会保持悬浮（设计中接受），若真机重扫漂移更大，需要重新评估容差。

## 6. 未决问题

- 侧墙找回目前只认"存档尺寸唯一命中"。若真机上同一面墙被切成多块、尺寸都变化，命中率会下降；
  要不要把"多个候选里取尺寸差最小"作为第二判据，等真机数据再定（现在坚持不猜）。
