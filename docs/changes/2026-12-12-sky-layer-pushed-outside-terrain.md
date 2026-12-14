# 修改报告：贴地时"天"整体推到地形之外 + 渲染分级改用画出来的角径

- 日期：2026-12-12
- 触发：真机截图自查（用户报告「贴近天体地面处有行星轨道在地面上空，甚至看到一颗球形小天体」）
- 影响面：设计 · 代码（`porthole` / `universe` / `surface`）· 缺陷记录 BUG-0373

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计口径扩写 | 「背景壳半径 ≥ 1.5 × 场景内最远不透明物体」只落在**四层穹顶**（大气 / 云 / 云团 / 太阳盘） | 按**三层清单**执行：①顶点烘在半径上的十层 ②按位姿摆的层（代理 / 圆面 / 星环 / 中心天体）③不推远的星尘 | 真机截图中暖黄轨道线 100% 落在地形区域（BUG-0373） |
| 2 | 设计口径修正 | `sighted = (δ − θ_phys) ≤ Ω_half + margin` | `sighted = (δ − θ_disp) ≤ Ω_half + margin`；并规定地形接管的天体不进候选表 | 贴地时地球 θ_phys=83.96°、θ_disp=60.0° ⇒ 旧式恒判"已入视"，每 30 s 抢 `SALIENT` 再退回 |

## 2. 每条变更的展开

### 2.1 「天」从"四层穹顶"扩到"三层清单"

- **原来的设计**：`docs/design/sky-backdrop-and-approach.md` §2.5 只写了那条不变式，
  实现（`BUG-0217`）把它落到 `PortholeSpace.setSkyLayerRadiusM` 的五个实体上：
  `dome / cloudDome / cloudPuffs / airDome / sunDisk`。
- **新的设计**：同一节新增 §2.5.1，把"天"拆成三层并规定每层怎么推远：

| 层 | 成员 | 怎么推远 | 角度 |
| --- | --- | --- | --- |
| ① 顶点烘在半径上 | 银河带球 / 星点 / 晕圈 / 轻量星点 / 程序化星点 / 深空 / 虚空星系 / 天体圆面 / 逃逸圈 / 世界视界线 / 轨道线组 / 闪光壳 | 实体等比缩放（`porthole/SkyLayerScale.kt`），迟建层在挂上那一刻补缩放 | 不变 |
| ② 按位姿摆 | 球面代理 / 天球圆面 / 星环 / 中心天体的球 | 缩放施加在**摆位输入**（`arrivalRenderDistanceM`、`maxRenderDistanceM`），距离与半径同乘 | 不变（`R = d·sinθ`） |
| ③ 不推远 | 星尘（`StarDustMesh`，挂世界根） | 保持近场视差 | — |

- **为什么改**：贴地时地形画到 69–667 km，而天球各层停在 980 m（调试）/ 9.8 m（产品），
  深度测试判"天比地近" ⇒ 整片画在地形前面。`BUG-0217` 的判据只覆盖了"脚下那圈硬边圆弧"，
  细线与小圆面不在它的验收里。
- **影响**：`porthole/SkyLayerScale.kt`（新增）、`PortholeSpace.setSkyLayerRadiusM` 与六处迟建挂载点、
  `PortholeSpace` 三处 `CelestialDepthCompression.placementOf` 调用点。
- **没覆盖的**：星尘层是否也该进清单（需要专门截图取证，见 BUG-0373 §9）。

### 2.2 渲染分级：已入视用画出来的角径；地形接管的天体不参与角色

- **原来的设计**：§5.2 伪代码 `c.sighted = (c.δ - c.θ_phys) <= Ω_half + margin`。
- **新的设计**：改成 `θ_disp`，并新增一条"地形已接管的天体（T3）不进候选表"。
- **为什么改**：θ_disp 是**画出来**的半角（被夹在 60°），θ_phys 是几何半角（贴地时 83.96°）。
  用 θ_phys 时地球永远"已入视"，每 30 s 抢一次 `SALIENT`（上限 `PROXY`）再退回，
  `TIER-SWITCH … 原因=角色上限视野显著目标` 反复刷屏 —— 玩家看到的是"画面每半分钟跳一下"。
  另外，地形接管的天体再怎么切档都不改变它的画法，让它参与角色纯属制造翻档。
- **影响**：`universe/RenderTargetClassifier.kt`（`sighted` 与 `drawnHalfAngleDegrees`）、
  `tablet/PortholeEditorHost.kt:advanceRenderTiers`（候选过滤）、`RenderTargetClassifyTest` 新增用例。
- **没覆盖的**：`prefetchWindow` 的预判（`tEnter`）仍按物理角径算 —— 预判是"多久之后进视野"，
  用物理值才是对的，本次不动。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/design/sky-backdrop-and-approach.md` | §2.5 下新增 §2.5.1「天是一份清单，不是四层穹顶」 |
| `docs/design/render-target-tiers-and-leg-pacing.md` | §5.2 伪代码 `sighted` 改 `θ_disp`；判据表新增两行（为什么用 θ_disp / 地形接管的星体不进候选） |
| `docs/bugs/BUG-0373-…md` | 新建缺陷记录 |
| `docs/bugs/README.md` | 症状表 + 索引表各加一行 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `:app:testDebugUnitTest`（含新增 `RenderTargetClassifyTest` 用例） | 全绿 | `模拟器已验证` |
| 模拟器同机位日志 `地表天空层半径 -> 124542.2m 缩放=127.084×` | 缩放写进世界、口径 = 1.5 × 雾饱和 | `模拟器已验证` |
| 模拟器同机位截图（`orbit-line-stats.py`） | 地形区域内暖黄最大连通域 12 px，无长条 | `模拟器已验证` |
| 连续 3 min `TIER-SWITCH` | 0 次 | `模拟器已验证` |
| 真机复看轨道线 / 小球 | 未做，等开发人员授权 | `未验证` |

## 5. 未决问题

- 模拟器同机位**没有复现**原现象，所以模拟器只能证明"缩放作用到了各层 + 没引入新错位"，
  不能证明用户看到的那一帧被修好。真机复核是唯一判据。
- ②层（按位姿摆）的缩放在本机位没有实拍（13 颗天体半角都 < 1.2° 全走 impostor）；
  需要一次"白天正对太阳 / 近距离一颗大角径行星"的机位取证。
- 150 km 上限与深度可靠线同档（`changes/2026-11-17-depth-buffer-measured.md` §2.4），
  贴地 35 km 的覆盖只有 83 km（渲染空间），距上限还有余量；但**若将来抬高
  `GROUND_DRAW_CEILING_M`**，这条上限与深度预算必须一起重验。
