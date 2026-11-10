# 修改报告：星尘场改到宇宙（Stage）坐标 · 窗只负责看

- 日期：2026-11-05
- 触发：用户反馈（复现 #3 + 架构原话）/ 负责人拍板 P1
- 影响面：需求 · 设计 · 代码（`navigation` · `universe` · `tablet`）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 需求拍板 | P0/P1/P2 待决定 | **采用 P1**：场放 Stage，窗只裁剪 + 烘网格 | 用户原话 + 负责人同意建议默认答 |
| 2 | 设计 | 每扇窗一份粒子状态，几何烘在窗局部，实体 = `R_w · residual` | **一份**粒子状态（Stage，相对锚点）；每窗裁剪后烘 Stage 轴向网格；实体 = `residual`（单位窗旋） | notes 第三轮 P1 |
| 3 | 裁剪判据 | 窗局部盒 `±HALF_W × ±HALF_H × [−FAR,−NEAR]` | **窗心外固定球**（球心 = 窗心 + 窗外方向 × 深度中心） | 拍板：先球后视锥 |
| 4 | 不变式 | 星尘与星空同轴同号（窗局部链推出） | 同轴同号直接在 Stage：残转轴 = `−Δ·ω̂` | BUG-0039 §7B.3 |

## 2. 每条变更的展开

### 2.1 P1 拍板结论

- **原来的设计**：见 `docs/requirements/notes-2026-11-05.md` 第三轮三选一；状态「待决定」。
- **新的设计**：
  1. 接受**每窗仍一份网格**（Portal 世界独立；否决 P2）。
  2. 可见体积先用**窗心附近固定球**；侧窗露边再换视锥。
  3. 房间不正交、锚点 `Δ` 转动后，同一扇窗星尘**必须**仍正确（写进 L 锁）。
- **为什么改**：非前窗转向/翻滚反向（BUG-0039 #3）；任意窗方位与锚点转动使「每窗局部场」的基底/下标/手性风险不可收敛。
- **影响**：`StarDustField` / `StarDustRig` / `PortholeSpace.placeStarDust` / 方向感锁 / `star-dust-tuning.md` §1 / §4。
- **没覆盖的**：视锥裁剪；真机人眼验收方向感；六窗建世界 ANR（KB C38，独立任务）。

### 2.2 坐标与公式

- **原来**：`v_rel = −(v_local + ω_local × (p_window − c))`，`p` 在窗局部。
- **现在**：`v_rel = −(v_stage + ω_stage × p_anchor)`，`v_stage = Δ·v_body`，`ω_stage = Δ·ω_body`，`p_anchor` 相对锚点、Stage 轴向。
- **烘网格**：光条坐标 = `p_stage − windowCenter`（父空间本就「窗心原点 + Stage 轴向」）。
- **摆实体**：`rotation = residualRotation`（Stage），`position = residualTravel`（Stage）；**不再**乘 `window.rotation`。

### 2.3 固定球裁剪

- 球心（Stage）：`window.center + window.outwardAxis × CULL_CENTER_OUTWARD_M`
- 半径：`CULL_RADIUS_M`
- 每窗网格最多 `MAX_STREAKS_PER_WINDOW`（160）条；世界粒子数可更大，按距球心近者优先。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/requirements/notes-2026-11-05.md` | 第三轮标「已拍板 P1」+ 三答 |
| `docs/design/star-dust-tuning.md` | §1 / §4 改为 Stage 场 |
| `docs/bugs/BUG-0039-…md` | 复现 #3 修复路径指向本报告 |
| `docs/glossary.md` | 星尘体空间口径 |
| `docs/changes/README.md` | 本行索引 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| JVM：全量 `:app:testDebugUnitTest`（含 L1–L3 / Field / Rig） | 0 失败 | JVM 已验证 |
| 模拟器残转轴点积 / 人眼六向 | 未跑 | 未验证 |
| 真机六向转向翻滚 | 未跑 | 未验证 |

## 5. 未决问题

- 固定球是否在侧窗露出体积外沿 → 露了再换视锥（已预留）。
- Portal 视图手性若仍导致整窗镜像，P1 也无法单独修好（候选 A）；需人眼对比星点层。
