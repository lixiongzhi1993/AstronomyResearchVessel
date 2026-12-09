# 修改报告：座舱三件套的抓握区域由「一个球」改为「模型外扩 1 cm 的近似壳」

- 日期：2026-12-08
- 触发：用户 2026-12-08 06:04 真机第三轮（"以模型网格为中心、外扩 1 cm 的简单近似构型"）+
  2026-12-08 补充需求（自锁定抓握要跟手腕转，1° 步进）
- 影响面：设计（`grab-interaction.md` §2.1 / §5.7 / §7）· 代码（`interaction`、`cockpit`、
  `cockpit/adapter`、`tablet/PortholeEditorHost` 的调试通道）· 缺陷（`docs/bugs/BUG-0315`）

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计落地 | 每个座舱部位一个球（`GrabFixture.radiusM`，半径按手感取） | 杆 = 胶囊、底座与仪表台 = 有向长方体（`CockpitGrabEnvelope`），外扩 1 cm 加在物体侧 | `grab-interaction.md` §2.1（用户原话） |
| 2 | 行为修正 | 仪表台可及 0.315 m ⇒ 1.09 m 宽只有正中 0.63 m 能抓 | 整块台面 + 两端都能抓 | 同上 |
| 3 | 行为修正 | 杆周围 8.5 cm 空气算贴住；推杆底座前角差 5 cm 抓不到 | 贴到杆/角才算，空气不抓 | 同上 |
| 4 | 行为修正 | 壳只平移不旋转 | 世界壳 = 按根当前姿态旋转 → 平移；转过 90° 后抓握区跟着转 | 用户 2026-12-08 补充（跟手腕转） |
| 5 | 调试通道 | `cockpit grab` 之后整件被模拟器的静态手位姿拽走，`cockpit turn` 同帧被覆盖 | 调试抓住期间位姿只由 `cockpit move` / `cockpit turn` 写 | BUG-0315 §根因 1（模拟器实测） |
| 6 | 调试通道 | `cabin hand off` 切回真实手时，正抓着的整件被占位手拽到它的掌心并写进存档 | 换手源 = 松手（`releaseForHandSourceChange`） | BUG-0315 §根因 2（模拟器实测） |

## 2. 每条变更的展开

### 2.1 形状：球 → 胶囊 / 有向长方体

- **原来的设计**：`CockpitAssemblyRig.GrabFixture.radiusM` 给每个部位一个球半径
  （`console = 0.26`、`throttle = 0.10`、`joystick = 0.09`、杆 = 0.06），命中判据是
  "手球（0.055 m）与部位球相交"。
- **新的设计**：`cockpit/CockpitGrabEnvelope` 按资产实测登记**局部凸体**：

  | 部位 | 构型 | 尺寸（米，根局部） |
  | --- | --- | --- |
  | `joystick.lever` | 胶囊 | 轴 `y 0.125→0.260`，半径 `0.030` |
  | `joystick` | OBB | 半尺寸 `0.102 × 0.060 × 0.098`，中心 `y = 0.060` |
  | `throttle.lever` | 胶囊 | 轴 `y 0.115→0.170`，半径 `0.030` |
  | `throttle` | OBB | 半尺寸 `0.1635 × 0.055 × 0.134`，中心 `y = 0.055` |
  | `console` | OBB | 局部半尺寸 `0.3021 × 0.175 × 0.5472`，中心 `y = CONSOLE_LIFT_M` |

  判据在 `interaction/GrabShell`（`Sphere` / `Box` / `Capsule` / `Compound`），
  外扩量 `GRAB_SHELL_SLACK_M = 0.010` 只加在物体侧。
- **为什么改**：用户 2026-12-08 06:04 原话「以平板/模型模型的网格体为中心，以垂直距离 1cm 的范围……
  简单近似构型即可」；旧球的错是两个方向同时存在（宽件抓不到两端、细杆抓到空气），
  见 `grab-interaction.md` §2.1 与 §5.7 的对照表。
- **影响**：`GrabFixture` 去掉 `radiusM`，改为 `shellsM()` / `gapToHandM()` / `aimRadiusM()`；
  `CockpitFixtureGrab.hitFixture` 换成壳判据；调试射线用外接半径（仪表台 0.65 m）。
  遮挡不受影响：`CockpitOcclusionRig` 仍用自己的包围盒（原则 2 的行为不在这次里动）。
- **没覆盖的**：平板 / 望远镜 / 舷窗 / 星图桌 / 传送门仍是各 rig 自己的近似，未换成这套壳。

### 2.2 壳必须跟着部件转

- **原来的设计**：`CockpitGrabEnvelope.shellsOf(partId, originM)` 只做平移，
  注释里写着"三件套的根只平移、从不旋转"。
- **新的设计**：`shellsOf(partId, originM, rotation)`：`rotatedBy(rotation)` → 平移到 `originM`。
  `GrabFixture.shellsM()` 传 `rootQuat() ?: IDENTITY`。仪表台的 −90° 由根姿态给，
  表里不预先转。
- **为什么改**：用户 2026-12-08 补充需求让自锁定抓握"跟手腕转"，根实体会转；
  壳只平移的话，玩家把仪表台转 90° 之后会出现"看得见的台面抓不到、台面外的空气抓得到"。
- **影响**：`GrabShell.rotatedBy`（球转心、盒转三轴、胶囊转两端、复合逐个转）；
  仪表台局部半尺寸换成"模型口径"（x = 宽、z = 长），外接半径长度不变。
- **没覆盖的**：`anchorM()`（抓握点 / 调试射线锚）仍按未旋转的偏移算 —— 自锁定部位的根一旦转过，
  射线锚会有偏差；调试射线在模拟器上用不到，留待真机验收时一并处理。

### 2.3 调试通道不能再被模拟器的静态手改写位姿（BUG-0315）

- **原来的设计**：`debugGrab` 只冻结状态机；`moveWhole` 每帧仍按"手位置 + 偏移、手姿态"写整件。
- **新的设计**：`debugHeld` 时 `moveWhole` 直接返回（位姿只来自 `cockpit move` / `cockpit turn`）；
  `cabin hand off` 时 `releaseForHandSourceChange()` 松手（`debugHeld` 的抓握不受影响）。
- **为什么改**：模拟器的"真实手"是一份**静态占位位姿**（不是 `null`）。实测：
  `cockpit grab console` 一次，仪表台从 `(-0.53, 1.48, -0.36)` 跳到 `(-0.03, 1.65, 0.00)`，
  紧接着的 `cockpit turn 90` 同帧被手的姿态覆盖，取证读数全部作废，并把错位姿写进存档。
- **影响**：`CockpitFixtureGrab.moveWhole` / 新增 `releaseForHandSourceChange`；
  `PortholeEditorHost` 的 `ClearCabinHandProbe` 分支多一次松手并回一句可读回执。
- **没覆盖的**：真机上"手真的移动"路径不受影响（那是产品语义）；这里只断开
  "调试手 → 真实手"这一瞬间。`CabinLayoutStore.clear()` 仍没有调试入口，
  清场用 `adb shell run-as com.spacetraveler rm -f shared_prefs/cabin_layout.xml`。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/design/grab-interaction.md` | §2.1 标注实施进度 + "壳必须跟着部件转"；新增 §5.7（三件套壳表 + 三条口径 + 取证表）；§7 2b 改为"已实施" |
| `docs/bugs/BUG-0315-*.md` + `docs/bugs/README.md` | 新缺陷记录（两条根因）与索引行 |
| `docs/changes/README.md` | 本报告的索引行 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `:app:testDebugUnitTest`（全量） | 6155 例 0 失败 / 1 跳过（新增 12 例：`GrabShellTest` 5、`CockpitGrabEnvelopeTest` 8，含旋转跟随） | `模拟器已验证`（JVM） |
| 模拟器 `cabin hand` 探针（旧球失效点） | 台面端部 `x = 0.50` → `手贴到 console` → 3 s `抓住 console` | `模拟器已验证` |
| 模拟器负例探针 | 台面外 20 cm / 台面正上方 30 cm / 杆身侧 12 cm / 杆头正上方 10 cm 均不命中 | `模拟器已验证` |
| 模拟器正例探针 | 推杆底座前角、摇杆杆身上段均命中 | `模拟器已验证` |
| 旋转跟随 A/B | 转 +90° 后原长轴侧不再命中、新长轴侧命中；转 −90° 回到基线 | `模拟器已验证` |
| 调试通道 | `cockpit grab console` 位置保持 `(0.000, 0.395, -0.980)`；`cabin hand off` 后日志 `手部数据源切换 → 松手 console`，三件套中心回到 `(0.00, 0.40, -0.89)` | `模拟器已验证` |
| 真机手感（1 cm 够不够、抓握点跟手顺不顺） | 未测 | `未验证` |

## 5. 未决问题

1. **真机手感**：1 cm 外扩在真机上是否够（手球半径 0.055 m 是"手掌半宽"，指尖比掌心更远）。
   判据：真机上从台面端部、杆身侧面各抓三次，命中率 3/3。
2. **仪表台与摇杆的壳重叠**：仪表台 OBB 的深度（0.604 m）覆盖了摇杆所在的 `z = −0.84`，
   手放在摇杆底座的 `−x` 侧会被判成"贴到仪表台"。当前靠"取最近间隙"化解，
   真机验收时如果出现"抓摇杆结果抓住仪表台"，再考虑把仪表台拆成"台面 + 两侧短臂"多壳。
3. **`anchorM()` 未跟转**（见 §2.2 没覆盖的）。
