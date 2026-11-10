# 修改报告：轨道弧改用「亮度 + 线宽」双通道区分锁定目标

- 日期：2026-11-04
- 触发：自查（打磨交接清单 §3 第 7 条「轨道弧与锁定高亮的区分」时，模拟器上验证不到）
- 影响面：设计（`design/navigation-hud.md` §4.1）· 代码（`universe`、`tablet`）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计（观感） | 锁定目标只是**更亮**：`#FFD84A` × 0.45 → × 0.85 | 亮度 **+ 线宽**两个通道：普通弧全宽 0.12°（2K 舷窗约 2.4 px），锁定弧全宽 **0.18°**（约 3.6 px，1.5×）+ × 0.85 亮 | 单靠亮度时弧压在银河带上读不出（2 px 细线里亮度差异被背景吃掉）；线宽是几何差异，缩到 2–4 px 仍可辨 |
| 2 | 实现（几何） | 线宽是全局常量 `ORBIT_ARC_HALF_WIDTH_DEG`，一层网格一个宽度 | `OrbitArcPath` 逐条带 `halfWidthDegrees`，`orbitArcStyleOf(locked)` 一处给出样式（颜色 + 半角宽） | 同一次 draw call 里要画两种宽度 |
| 3 | 缺陷修复 | 锁定时网格不重建 ⇒ 锁定样式**从不生效**（单行星系统 / 锁定的就是最近那颗） | 判据并入锁定状态，账本收成 `OrbitArcRefreshGate` | [BUG-0031](../bugs/BUG-0031-orbit-arc-locked-style-not-refreshed.md) |
| 4 | 可观测性 | 只有"网格已装上"一条日志，且固定写 `无锁定` | 替换路径补 `轨道弧样式翻转 → 首条=锁定(亮 0.18°)` | 样式换在替换路径上，不补日志只能人眼判 |

## 2. 每条变更的展开

### 2.1 锁定弧加粗（设计变更）

- **原来的设计**（`design/navigation-hud.md` §4.1 原文）：
  「细**实线**黄色，`#FFD84A` × 0.45（锁定目标 × 0.85）；全宽 **0.12°**（2K 舷窗上约 2.4 px）。」
- **新的设计**：

  | 通道 | 普通弧 | 锁定弧 | 常量 |
  | --- | --- | --- | --- |
  | 顶点色（线性） | `#FFD84A` × 0.45 | × 0.85 | `ORBIT_RING_TINT` / `ORBIT_LOCKED_TINT` |
  | 线宽（全宽） | 0.12°（半角 0.06°） | 0.18°（半角 0.09°） | `ORBIT_ARC_HALF_WIDTH_DEG` / `ORBIT_LOCKED_HALF_WIDTH_DEG` |

  线宽是**逐条**的（`OrbitArcPath.halfWidthDegrees`），四条弧仍在同一次 draw call 里。
  端点渐隐（两端各 18%）与弧长（84°）不变。
- **为什么改**：加法混合下弧要压在银河带 / 星点上；0.12° 的线在 2K 舷窗上只有 2.4 px，
  亮度差 0.45→0.85 在这点宽度里读不出"哪条是锁定目标"。线宽差是几何差异，
  缩到 3–4 px 仍然一眼可辨，且不引入第二种色相（`design/navigation-hud.md` 只允许一个导航主色）。
- **不做换色相 / 不做流动虚线**：换色会与 HUD 强调黄打架；流动动画在低帧率一体机上会抖。
- **影响**：`PortholeSpace.showOrbitRings`、`OrbitArcMesh.createOrbitArcMeshModel`、
  `OrbitArcMeshTest.锁定目标的弧既更亮又更粗`。
- **没覆盖的**：真实偏心率（仍是圆近似，与 ED 同口径，`design/navigation-hud.md` §9 第 4 条挂账）；
  真机观感阈值（0.18° 够不够粗）未验。

### 2.2 重建判据并入锁定状态（缺陷修复）

见 [BUG-0031](../bugs/BUG-0031-orbit-arc-locked-style-not-refreshed.md)。要点：

- 锁定**只换样式**，弧的角距 / 方位角一个都不动，所以只比角度的判据永远返回"没变"；
- 更糟的是两位账本（`lastCruiseOrbitLockedIndex` / `lastCruiseOrbitTargets`）
  中前者在比较**之前**被一段空壳 `if` 写掉，且用 `Int.MIN_VALUE` 当"没有"、
  判据却写 `!= null`（恒真）；
- 修法不是再补一个 `if`，而是把"上一次画了什么"与"这次要不要重建"收进
  `OrbitArcRefreshGate`：判定与记账同处一个方法，调用方没有提前写的机会。

### 2.3 样式翻转日志

`轨道弧已装上` 只在网格**首次创建**时打，而锁定样式走的是 `replaceWithMeshModel` 替换路径。
补 `PORTHOLE-SPACE: 轨道弧样式翻转 → 首条=锁定(亮 0.18°) 弧数=N`（含解锁方向），
让"样式真的换了"有一条可 grep 的证据。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`design/navigation-hud.md`](../design/navigation-hud.md) §4.1 | 样式一行改成双通道（亮度 + 线宽），补"为什么加粗"与刷新判据（含锁定位） |
| [`bugs/BUG-0031-orbit-arc-locked-style-not-refreshed.md`](../bugs/BUG-0031-orbit-arc-locked-style-not-refreshed.md) | 新建缺陷记录（现象 / 三条根因 / 修复 / 复测清单 / 教训） |
| [`bugs/README.md`](../bugs/README.md) | 症状表与索引表各加一行 |
| [`changes/README.md`](README.md) | 本文件加一行 |
| [`index/files.md`](../index/files.md) · `index/symbols.*` | 新文件 `universe/OrbitArcRefresh.kt` 与新增符号 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 模拟器日志（单行星系统，注视锁定） | `轨道弧已装上 … 无锁定` → 锁定后 `轨道弧样式翻转 → 首条=锁定(亮 0.18°) 弧数=1` | `模拟器已验证` |
| JVM 单测 | `OrbitArcMeshTest.锁定目标的弧既更亮又更粗`（含落到网格上的厚度 1.5×）；`OrbitArcTargetsTest` 三例（判据 / 账本 / 直接记账）全绿 | `模拟器已验证`（同一套代码） |
| 截图 | 锁定态整幅 `.tmp-shots/review/orbit-locked.png`（均值 39.2、方差 62.0，可用）；肉眼能否读出加粗未作为判据 | `未验证`（观感类） |

## 5. 未决问题

- **解锁的模拟器端到端**：目前没有 `unlock` 类调试指令（平板导航页有"解除锁定"按钮，但要点击空间窗口）。
  要不要为验证补一条调试指令，由负责人定。
- **真实偏心率**：轨道弧仍是"以主星为中心的小圆"，不反映行星偏心率（ED 也如此）。
  改成椭圆会把弧与行星显示位置解耦（显示位置由 `SystemSkyLayout` 的距离摊出），
  属于设计级改动，先挂账。
- **真机观感**：0.18° / ×0.85 是否在真机舱内光线下够读，待真机人眼。
