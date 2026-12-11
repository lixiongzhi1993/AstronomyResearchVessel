# 修改报告：移除第三人称虚拟形象 + 地表天空默认切回 CPU

- 日期：2026-12-10
- 触发：开发人员两句原话
  - 「去掉玩家第三人称的角色模型，当前模型效果不佳且遮挡视线，可以直接去除掉」
  - （前一轮）在天空替代方案调研的选项里选「现在就切（先稳态达标）」
- 影响面：设计（形象可见性、观察方式）· 需求（`AIM` 段看什么）· 代码（`avatar`、`content`、`debug`）

本报告含两件互不相关的改动，都在 2026-12-10 这一轮落地。第二件的背景是
[`docs/design/sky-visual-alternatives-research.md`](../design/sky-visual-alternatives-research.md)。

---

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计删除 | 全息移动（`AIM`）段切 `THIRD_PERSON`：整机可见（含头、蒙皮手臂、刚性链关闭） | `AIM` 段**整机不画**；形象只在玩家与形象重合时出现（`IDLE` / `SETTLE`） | 开发人员 2026-12-10 |
| 2 | 设计删除 | `AvatarViewpoint` 两档枚举 + `setViewpoint` | 枚举与切换入口**删除**；`AvatarParts.hiddenParts()` 恒定只藏蒙皮手臂 | 同上（不留死代码） |
| 3 | 设计修正 | 蒙皮手臂在第三人称可见、第一人称隐藏 | 蒙皮手臂**恒隐藏**（刚性链是唯一手臂） | 同上 |
| 4 | 设计修正 | 头部显隐"与观察方式无关"（已经是距离判据），但代码里 `fallbackHidden` 依赖观察方式 | 拿不到头姿时**恒按藏头**处理 | 形象只在一档出现，露一颗坏头比不画更糟 |
| 5 | 默认值 | `DebugSwitches.cloudGpu = true`（地面天空走全屏体积步进合成） | `false`（CPU 顶点色天空 + CPU 云穹顶） | 真机逐层实测：合成天空单层 22–55 ms，关掉后 11.1 ms |

---

## 2. 展开

### 2.1 第三人称整机移除

**原来的设计**（`docs/design/avatar-and-locomotion.md` §3.4，2026-12-05 版）：

> | 节点 | 第一人称（`IDLE`） | 第三人称（`AIM` / 外部视角） |
> | `BodyCore` | 可见 | 可见 |
> | `BodyArms` | 隐藏（刚性链接管） | 可见 |
> | `BodyHead` | 按距离 | 一般看得见（眼在几米外） |

以及 `SurfaceWorldRig.applyAvatarPose` 的实现：`AIM` → `setViewpoint(THIRD_PERSON)`。

**为什么改**：开发人员判定「模型效果不佳且遮挡视线」。几何上也成立 —— 全息移动时形象从
玩家脚下出发、朝落点走，起点正好在正中视线方向，走出的前 2–3 m 一直是画面中心的一块
近距几何；而这一段的**功能信息**（落点在哪、能不能落）由落点弧与地形高亮承担，
不需要角色模型。

**新的设计**：

- 形象**只有一档**：玩家与形象重合时（`IDLE` / `SETTLE`）可见，刚性链跟手，
  头按 `AvatarHeadVisibility` 的距离判据藏。
- `AIM` 段 `AvatarRigEntity.setVisible(false)` 整机不画。**位移语义不变**：人偶照旧沿地表
  走向落点，松杆时世界平移 —— 改的只是"画不画"，不是"走不走"。
- `SETTLE` 沿用"不可见"，到 `IDLE` 才重新可见（与原来的"不切档"同一条理由：少一次整子树遍历）。

**影响**：

| 文件 | 改动 |
| --- | --- |
| `avatar/AvatarParts.kt` | 删 `AvatarViewpoint`；`hiddenParts()` 去参数、恒 `setOf(ARMS)` |
| `avatar/adapter/AvatarRigEntity.kt` | 删 `viewpoint` / `setViewpoint`；`applyHands` 只在"整机不可见"时短路；`fallbackHidden = true` |
| `content/SurfaceWorldRig.kt` | `rig.setVisible(debugAvatarVisible && step.phase != AIM)`；删观察方式切换 |
| `content/SurfaceStage.kt` | `avatar body` 回执文案 |
| `debug/command/*` | 探针注释（第三人称视觉取证退场，数值判据不变） |
| `app/src/test/.../AvatarPartsTest.kt` | 删第三人称用例，改成"形象出现时只藏蒙皮手臂" |

**没覆盖的**（明确写下）：

- **`avatar probe hold` 的"视觉取证"通道随之退场**：原来靠第三方视角看"头 / 脊椎转没转"，
  现在形象只在第一人称出现，这条只能用数值判据（写入后跨帧读回值）。
  V1 的结论（写骨骼不出画）已于 2026-11-24 定案，不受影响。
- 形象走远时不再有任何"角色"可见，只有脚下暖光；若将来要"看到自己走"，需要重新引入
  一个**合格的**形象资产与载体，而不是恢复这版模型。

### 2.2 地表天空默认切回 CPU

**原来的取值**（`debug/DebugSwitches.kt`，2026-11-28 版注释）：

> 默认 GPU（`true`）：同机位 A/B 里 CPU 版是"一堵平的浅蓝天 + 没有层次的云"……

**为什么改**：真机逐层归因（`docs/perf/2026-12-10-real-device-frame-probe-plan.md` §7.8）：

| 配置 | 帧间隔 p50/p95 | GPU busy |
| --- | --- | --- |
| 其他六层全关 + GPU 合成天空 | 33.3–66.7 / 122–144 ms | 81.8–99.2% |
| 其他六层全关 + CPU 天空 | **11.1 / 11.1 ms** | 71.7% |
| 关云（`cloud off`）、合成天空仍在 | 55.6 / 55.6 ms | 99.2% |

`cloud off` 只置覆盖度 ⇒ 帧时不变 ⇒ 贵的是**全屏载体**，不是云量。
90 Hz 预算是 11.1 ms，合成天空一个人就超 2–5 倍。

**新的取值**：`cloudGpu = false`。代价与替代方案见 §5。

---

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/design/avatar-and-locomotion.md` | §2.3 补"形象本体不再渲染"；§2.5 暖光说明；§2.6 手势表；§3.4 部件表去掉第三人称列并注明 `AIM` 段整机不画 |
| `docs/glossary.md` | 「虚拟形象」补"只有第一人称"；旧名表新增「第三人称观察形象 → 已移除」 |
| `docs/design/sky-visual-alternatives-research.md` | 新增（调研与候选方案，§2.2 的依据） |
| `docs/design/sky-scattering-and-ambient-research.md` | §3.4 与 §7-D 补"前提已被实测推翻"的更正 |
| `docs/design/README.md` | 加第六份调研的索引行 |

---

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `.\gradlew.bat :app:compileDebugKotlin` | 通过 | — |
| `.\gradlew.bat :app:testDebugUnitTest` | 全量通过（49 tasks，`BUILD SUCCESSFUL`） | — |
| `avatar body on/off` 与 `avatar status` 文案 | 已改，未落机 | `未验证` |
| 全息移动段"看不到形象" | 代码判据：`setVisible(false)`；未截图 | `未验证` |
| 天空切 CPU 后的帧时 | 预期回到 11.1 ms 量级；本轮未重新装配到设备 | `未验证` |

---

## 5. 未决问题

1. **CPU 天空的观感**：默认切回后天空是各向同性渐变、体积云消失。这是"先稳态达标"的
   主动取舍，不是终态；恢复好看的路径见 `sky-visual-alternatives-research.md` §6（解析散射天空
   + 预烘视差贴图云壳）。
2. **CPU 云的 11 s 后台烘焙**会重新出现（GPU 路径原本省掉了它）。它不阻塞帧，但要在
   `SURFACE-WORLD` 日志里确认没有变成主线程等待。
3. **`AIM` 段"形象在哪"的可读性**：现在只有脚下暖光。若玩家觉得不知道人偶走到哪了，
   可选的补法是给落点弧加一个"人偶当前点"标记（纯几何，不需要模型）。
4. **第三人称的未来**：如果以后有了合格的资产，重新引入应作为**新设计**（观察方式、
   相机、遮挡处理都要重新定），不要直接复活这版。
