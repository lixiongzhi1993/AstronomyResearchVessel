# 修改报告：地表 Stage 从 `Full` 改为 `Mixed`（R4 背面视线的结构前提）

- 日期：2026-12-02
- 触发：自查发现（S6 / `B1`·`B2` 背面取证的代码事实）+ 旧设计文档与实际实现不一致
- 影响面：设计（`docs/design/egress.md` §4 的 Stage 形态）· 代码（`content/EgressStageTransition.kt`、`tablet/PortholeEditorHost.kt`）

---

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计变更 | 地表 Stage 形态 **`StageStyle.Full`**（`design/egress.md` §4 原话"地表 **`StageStyle.Full`**（纯虚拟，房间不可见）"） | **`StageStyle.Mixed`**，且写明这是**产品值**、不是调试值 | KB C82 / 06-API §7.2.1；需求 R4 |
| 2 | 代码 | `EgressStageTransition.requestSurface` 里 `style` 由调试开关 `DEBUG_SURFACE_STAGE_MIXED` 决定 | 常量 `SURFACE_STAGE_STYLE = StageStyle.Mixed`，开关删除 | 同上；`DebugSwitches.kt` 已无该开关 |

---

## 2. 展开

### 2.1 为什么 `Full` 在结构上做不到 R4

R4（`plans/2026-11-30-paired-portal-verification.md`）要求：站在地表回望**舱外门正面 `B2`**，
门里应当是**真实舱内房间**（视线通道 V3）。实现方式是
`PortalBackgroundMode.PASSTHROUGH`（真透出，KB 06 §7.2.1 的 F1/F2 已实测）。

而 KB **C82** 的实测是：`StageStyle.Full` 下"房间完全消失、背景纯黑"——
**透传层被平台关掉了**。两者直接冲突：只要地表 Stage 是 `Full`，
`B2` 面无论 `enable` 怎么设，画出来都不可能是真实房间。

这不是观感取舍，是**需求 R4 的一个必要条件**：要么地表 Stage 保持 `Mixed`，要么 R4 的 V3 通道作废。

### 2.2 为什么选 `Mixed`（而不是砍掉 R4）

| 方案 | 结果 | 判定 |
| --- | --- | --- |
| 保持 `Full` | `B2` 面永远看不到房间；「成对门」退化成"单向的洞" | ❌ 违反 R4，且让 `B1`/`B2` 的设计失去对称性 |
| 改 `Mixed` + 天穹/地形盖满视野 | 透传可用；**代价**是真实房间会在"虚拟内容没盖住"的地方露出来 | ✅ 采纳 |

`Mixed` 的代价是明确的：平台会把玩家自己的房间合成进画面，所以**天穹 + 地形必须盖满整个视野**。
盖不住的地方就是"星球表面里透出房间墙"。这一条属于原则 2 的欠账，不是可以忽略的实现细节。

### 2.3 已知覆盖程度

| 方向 | 结论 | 档位 |
| --- | --- | --- |
| 平视（世界层全开） | G2 取证时"透传区域被完全盖住"；本轮地表 Stage 截图亮度分布与地形/天空一致（`mixed-surface-01.png`，均值 83.2 / 方差 55.3） | `模拟器已验证`（像素判据） |
| 抬头（天穹顶点方向） | **未验证**：模拟器头姿无俯仰入口 | `未验证` |
| 低头（脚下方） | **未验证**：同上；地形块应盖住，但"块与块之间的裙边"未单独取证 | `未验证` |
| 真机 | 未跑 | `未验证` |

> 遗留判断：若真机在抬头 / 低头时露房间，可选补法是抬高天穹顶点与地形裙边重叠量，
> **不是**退回 `Full`（退回等于砍掉 R4）。届时另开报告。

### 2.4 顺带消除的一处矛盾

旧文档同时写着"地表 `Full`"和"`B2` 面用 `PASSTHROUGH` 看真实房间"，两句互斥却并存了三天。
本次把设计文档改成 `Mixed` 后，两处口径一致。

---

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/design/egress.md` §4 | 地表 Stage 形态由 `Full` 改为 `Mixed`，并写清"为什么不能是 `Full`"与代价 |
| `docs/plans/2026-12-01-paired-portal-completion-plan.md` §10 | `DEBUG_SURFACE_STAGE_MIXED` 一行的处置从"保持 `false`"改为"开关删除，产品恒 `Mixed`" |
| `docs/index/*` | 脚本重生成（`EgressStageTransition` 新增常量） |

---

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 模拟器日志 | `STAGE-OPEN[出舱 → 地表]: 平台接受（style=Mixed, id=SurfaceStage, 第 1 次）`（2026-12-02 02:42:04） | `模拟器已验证` |
| 模拟器日志 | `PAIRED-PORTAL: ExteriorPortal 窗面挂 Portal OK mode=PASSTHROUGH enable=true` —— 同一进程里 `Mixed` 与 `PASSTHROUGH` 共存 | `模拟器已验证` |
| 模拟器截图 | `.tmp-shots/mixed-surface-01.png`：整帧非全黑（`黑带=144 行` = 截图工具上下空行），地形与天空有层次 | `模拟器已验证`（像素判据） |
| JVM | `:app:testDebugUnitTest` 4 656 例 / 0 失败 / 1 skipped | JVM 已验证 |

---

## 5. 未决问题

1. **抬头 / 低头是否露房间**：需要真机或带俯仰的头姿输入才能取证。当前按"已知 P2 欠账"记。
2. **`Mixed` 下的房间地板**：出舱后玩家脚下仍是真实地板高度吗？（`surface-world.md` §4 的"地形锚在玩家脚下"
   保证几何对得上，但真实地板的**视觉**在 `Mixed` 下会被地形遮住 —— 未单独验。）
3. **真机性能**：`Mixed` 比 `Full` 多一层真实房间合成的开销，模拟器数字不能当真机预算（KB C91）。
