# 修改报告：窗外天体 impostor 改为「角变化门控」重建

- 日期：2026-11-10
- 触发：用户反馈「行星系内巡航速度较快时画面卡顿」；BUG-0065 §14 实测定位到 `ST/skyImpostorSwap` 每帧 7–25 ms
- 影响面：设计（`docs/design/universe-visuals.md` §6.11 的「每帧重算」措辞）· 代码（`universe` 包）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计表述 | 行星 impostor 的「位置必须每帧重算」⇒ 实现为每帧 `replaceWithMeshModel` | 方向仍每帧算，**几何只在方位 / 半角 / 颜色 / 相位太阳方向变化超阈值时重传**（方位 0.05°、半角 1%、颜色 0.02、太阳方向 0.05°） | BUG-0065 §14 实测：每帧重传吃帧体一半 |
| 2 | 实现 | `replaceBodyImpostorsWithoutDetachingStar` 无条件建模型 + 替换 | 先过 `SkyBodyImpostorGate`；跳过时仍补挂实体、写可见性 | 同上 |
| 3 | 埋点 | `ST/cruiseSkyUpdate` 一个笼统段 | 拆成 `skyCenter` / `skyProxy` / `skyImpostorModel` / `skyImpostorSwap`；星尘拆 `starDustField` / `starDustSwap` | §12 的教训：先量再改 |

## 2. 每条变更的展开

### 2.1 行星 impostor 不再每帧重传

- **原来的设计**（`docs/design/universe-visuals.md` §6.11「代价与约定」，旧原文）：
  > 光球、日冕、日珥、行星 impostor 的**位置**都必须每帧重算（原来是每帧只更新动画）；

  这条规则本来是为了修 BUG-0001（转向时天体方位不跟着转），当时的实现方式是
  "把方位烘进 impostor 网格顶点，然后每帧整份替换"。

- **新的设计**：
  - **方向仍然每帧算**（`SystemSkyFromCruise.bodiesOf` 每帧产出，`updateCruiseSkyBodies` 每帧消费）；
  - 几何重传由 `SkyBodyImpostorGate` 决定：方位角（同一颗天体的方向点积）、半角相对值、
    顶点色分量、相位太阳方向、天体条数与顺序、天球半径 —— 任一超过阈值才 `replaceWithMeshModel`；
  - 阈值：方位 0.05°（1080p / FOV 45° ≈ 2 px）、半角 1%、颜色 0.02、太阳方向 0.05°。

- **为什么改**：
  - 实测（模拟器，Sol 13 条弧，超巡 0.92 杆位）`ST/skyImpostorSwap` **每帧** 7–25 ms，
    占那一帧逻辑耗时的一半左右；
  - 超巡时视差角只有 **0.002°/帧**（0.0035 AU 位移 ÷ 97 AU），要 25 帧才累积到 0.05°；
  - 门控后同场景帧体均 27.2 → **18.3 ms**、帧率 21.3 → **22.5 fps**、CPU 单核 74.8% → **59.3%**。

- **影响**：
  - `universe/SkyBodyImpostorGate.kt`（新）、`universe/PortholeSpace.kt`（接线与失败路径 reset）；
  - `universe/BodyImpostorMesh.kt` 的 `PHASE_MIN_HALF_ANGLE_DEG` 由 `private` 改 `internal`
    （门控与网格构建必须用**同一个**门限，否则会为一个不被消费的字段放行）；
  - `docs/design/universe-visuals.md` §6.11 措辞已改；
  - 行为上限：天体方位最多滞后 0.05°（约 2 px）再更新。**不是**"天体停在旧方位"。

- **没覆盖的**：
  - **转向**不触发重建（天体方向是天球坐标，转向由 `skyRig.apply` 旋转天球根完成）——
    这是设计，不是漏判；
  - 贴着行星时 `cruiseOrbitRings` 仍 41–48 ms（近弧细分导致顶点暴涨），属于轨道线问题，不在本轮；
  - 星尘仍每帧一扇窗（3–18 ms），降频会让条纹相位停顿，本轮不动。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/design/universe-visuals.md` | §6.11「代价与约定」改为"方向每帧算、几何按阈值重传"，并指向本报告 |
| `docs/bugs/BUG-0065-...md` | 追加 §14（细分埋点读数、门控判据、失败路径 reset、复测表、边界） |
| `docs/bugs/README.md` | 症状表加 `ST/skyImpostorSwap` / `ST/skyImpostorModel` / `ST/starDustSwap`；索引行状态与验证列更新 |
| `docs/index/files.md` | 新增 2 个文件行（门控与测试），探针为人工词 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `SkyBodyImpostorGateTest` | 11 条（该跳过 / 该重建 / 阈值边界 / reset / 失败重试语义）全绿 | 模拟器已验证（JVM 单测） |
| `:app:testDebugUnitTest` 全量 | **1511 用例 / 0 失败** | 模拟器已验证（JVM 单测） |
| 模拟器超巡 0.92 杆位（Sol，12 s 窗） | 帧体均 18.3 ms、最大 71.7、22.5 fps；`skyImpostorSwap` 退出慢帧明细 | 模拟器已验证 |
| `planet 4` 大位移 | 那一帧 `skyImpostorSwap` 8 ms / 4 ms 正常出现（门控正确放行），无崩溃 | 模拟器已验证 |
| 真机 | 未做 | 未验证 |

## 5. 未决问题

1. **贴行星时轨道线近弧细分**：`subdivideNearArc` 把近段细分到远超 128 段，
   2 条弧也能到 41–48 ms。要不要给"近弧细分段数"设上限（代价：贴脸时线的折角变明显）？
2. **星尘重传频率**：`ST/starDustSwap` 3–18 ms 每帧一扇窗。降频（40 Hz → 20 Hz）会让
   高速条纹相位停顿，需要人眼判断是否可接受 —— 只能在真机 / 有人看的场景决定。
3. 真机 `replaceWithMeshModel` 单价与模拟器是否同量级未知（KB 只有模拟器数据），
   门控阈值在真机上是否仍是"2 px 级"需要重测。
