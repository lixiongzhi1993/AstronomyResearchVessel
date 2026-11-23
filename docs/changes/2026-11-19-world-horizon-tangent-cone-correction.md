# 修改报告：世界视界圈的角径改成切线锥（`atan` → `asin`），两条辅助圈统一到世界方向

> **已被同日更晚的 [2026-11-19-world-horizon-ring-drawn-as-shell-silhouette.md](2026-11-19-world-horizon-ring-drawn-as-shell-silhouette.md)
> 第二次推翻**：负责人给出手绘图，"环绕天体"指的是**轮廓** ⇒ 角半径回到 `asin(R_h/d)`。
> 但**不是回到本报告的原样**：本报告让 `d < R_h` 钳到 90° 并在壳内照画，新口径改成
> **`d ≤ R_h` 不画**（眼在壳内看不见壳的边）。本报告中"切线锥"这个名字也不再使用，
> 统一称「视界球的**轮廓**」。原文保留作历史。
> 第一次推翻的记录见 [2026-11-19-world-horizon-ring-great-circle-through-center.md](2026-11-19-world-horizon-ring-great-circle-through-center.md)。

> **已被同日较晚的 [2026-11-19-world-horizon-ring-great-circle-through-center.md](2026-11-19-world-horizon-ring-great-circle-through-center.md)
> 推翻**：负责人当晚明确"圆面过天体球心、在玩家下方"，所以角半径回到 `atan(R_h/d)`，
> 本报告 §2.1 与 §1 第 1、2 条作废（§1 第 3、4 条 —— 两条圈统一到 Stage 世界方向 —— 仍然有效）。
> 原文保留，作为"锁住误读"的案例。

- 日期：2026-11-19
- 触发：用户 2026-11-19 截图反馈（头顶一圈黄色点圈 + 虚线逃逸圈落在地面）
- 影响面：需求口径（世界视界的"角半径"是什么）· 设计（`docs/design/landing-and-terrain.md` §7.4.1）·
  代码（`horizon` / `universe` / `tablet`）

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计修正（口径） | 角半径 = `atan(R_h/d)`，即"过球心、垂直于视轴的截面圆" | 角半径 = `asin(R_h/d)`，即"切线锥"（看得见世界到哪里为止），`d < R_h` 钳 90° | 几何；[BUG-0144](../bugs/BUG-0144-world-horizon-ring-uses-atan-instead-of-asin.md) |
| 2 | 设计修正（数值） | 称 `atan` 与 `asin` "只差 0.2°–5°" | 贴地实测 45.49° vs 90°，差 **44.5°** | `ring status` 读数 + 代码复算 |
| 3 | 实现修正（坐标系） | 两条辅助圈进 `rig.rotatingEntities`，轴=天球方向 | 圈**不进**旋转集合，轴=**Stage 世界方向**，换算收在一个纯函数 `SkyRingAxis.worldAxis` | [BUG-0145](../bugs/BUG-0145-ring-axes-frame-mismatch.md) |
| 4 | 实现修正（贴地域） | 贴地时圈仍吃飞行姿态旋转 `R`，而星空层已换成 `R_ground` | 贴地域直接用当地 ±ENU 天顶（与 `R_ground` / 地形同一基） | 同上 |

## 2. 展开

### 2.1 角半径：`atan` → `asin`

- **原来的设计**（`docs/design/landing-and-terrain.md` §7.4.1 原文）：

  > 边界线画成"过球心、垂直于眼→球心连线的截面与视界球面的交线"：
  > `角半径 θ = atan(R_h / d)`
  > 为什么是 `atan` 而不是 `asin`：…用切平面会大 0.2°–5°…
  > 贴地时 `R_h ≈ d` ⇒ θ ≈ 45°…负责人 2026-11-19 确认**保留这套截面几何**。

- **新的设计**：`θ = asin(R_h/d)`，`d < R_h` 时钳 90°。

- **为什么改**：

  1. 贴地时眼在视界球面**以内**（`R_h = R + 105.6 km > d = R`），截面圆给 45.5°，
     切线锥给 90°。差的不是"稍大一点"，是**两条不同的线**：前者画在天空与地面之间，
     后者才是眼睛里那条地平线。
  2. `R_h/d > 1` 时 `atan` 仍然给出有限角，物理上却已经没有"看得见这条圈"的说法 ——
     这本身就是公式不适用的信号。
  3. 用户看到的"头顶一圈 45° 黄色点圈"正是 45° 截面圆（叠加轴向翻转）的直接产物。

- **影响**：
  - `horizon/WorldHorizon.kt:ringHalfAngleDegrees`（`atan` → `asin`，补 `!isFinite` 兜底）；
  - `WorldHorizonTest` 两条测试改成 `asin` 判据（贴地 ≥ 89°、`d = 2R_h → 30°`、单调）；
  - `universe/PortholeSpace.showWorldHorizonRing` 的注释与重建阈值说明（45° → 89–90°）；
  - `docs/design/landing-and-terrain.md` §7.4.1。

- **没覆盖的**：真机上 89° 的圈在不同窗宽高比下的落点未验证；地形山脊抬高几何地平线这件事仍未做
  （圈是**几何地平线**，不跟山脊）。

### 2.2 两条辅助圈的坐标系：一个换算入口

- **原来的设计**：`showEscapeRing` / `showWorldHorizonRing` 收**天球方向**，实体由
  `attachEscapeRingIfReady` 挂进 `rig.rotatingEntities`，每帧由 `applyRotationToStarLayer` 套一个
  旋转。贴地域这个旋转是 `R_ground`（ENU/本体基），飞行域是 `R = Δ·A⁻¹`（飞行姿态）。
- **新的设计**：圈收**Stage 世界方向**，实体只挂 `skyAnchor`、**永不**进 `rotatingEntities`。
  "天球方向 → 世界方向"的换算只有一处：

  ```kotlin
  SkyRingAxis.worldAxis(skyAxis, skyRotation, groundUpStage, groundSkyActive, awayFromBody)
  ```

  | 域 | 结果 |
  | --- | --- |
  | 飞行（`groundSkyActive = false`） | `skyRotation · skyAxis`（与星空层同一条规矩，见 BUG-0034） |
  | 贴地（`groundSkyActive = true`） | `+当地天顶`（逃逸圈）/ `−当地天顶`（视界线） |

- **为什么改**：贴地域的星空层用的是 `R_ground`（ENU 基），而圈还在用飞行姿态 `R`（主星基）——
  两者没有任何关系，于是贴地时圈与星空、与地形各错一个姿态角。改成"贴地域直接取 ENU 天顶"之后，
  圈、星空、地形三者共用同一个基。
- **影响**：`PortholeSpace`（新增 `SkyRingAxis` 对象 / `isGroundSkyActive()`；`skyRingAxes()` 只报
  世界轴）、`PortholeEditorHost`（新增 `ringWorldAxis`，两条圈的调用点各一行）、
  `SkyRingAxisTest`（5 条纯函数锁）。
- **没覆盖的**：T3 贴地域的实测（本轮模拟器进不去 T3，`land 5` 仍被 100 m 地板夹住）；
  真机未验证。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/design/landing-and-terrain.md` §7.4.1 | 角半径公式、贴地数值、轴向/画法口径 |
| `docs/bugs/BUG-0144-…md` | 状态改「已修复」，补修法与验证 |
| `docs/bugs/BUG-0145-…md` | 根因改写成"两套基"（不是"多转一层"），补结构性修法 |
| `docs/bugs/README.md` | 症状表 / 索引表两行 |
| `docs/index/` | 新文件 / 新对象 / 新函数的探针 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `WorldHorizonTest` + `SkyRingAxisTest` | 7 条新/改判据全绿 | JVM 纯函数锁 |
| `ring status`（`land 100`） | 视界线 `半角=90.00°`（修前 45.49°）；姿态 0/0/0 时逃逸圈 `轴=(0,1,0)`、视界线 `轴=(0,-1,0)` | `模拟器已验证` |
| 截图（`land 100`，姿态 0/0/0） | 黄色点圈变成眼睛高度的一条水平带（地平线），不再是 45° 一圈 | `模拟器已验证` |
| `face escape` | 圈心与准星重合（`face escape` 后轴 `(0,0,-1)`，视角中心同向） | `模拟器已验证` |
| T3 贴地域（`天球旋转=贴地覆盖`） | `land 5` 仍被 100 m 地板夹住，未进 T3 | `未验证` |

## 5. 未决问题

- **这一条推翻了同日早先"保留截面几何"的决定**（§2.1 引用原文）。如果负责人仍要"圈在地平线以下 45°"，
  只需把 `ringHalfAngleDegrees` 换回 `atan` 并回滚两条测试 —— 但那时它会与"地平线"这个词冲突。
- T3 贴地域的读数仍缺一次实测（需要能进 T3 的摆位）。
- 地形山脊是否应该把几何地平线抬高（现在不跟）。
