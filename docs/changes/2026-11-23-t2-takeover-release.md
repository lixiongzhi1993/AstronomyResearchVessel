# 修改报告：T2 接管可回收（接管后失去内容要退回球面代理）

- 日期：2026-11-23
- 触发：推进 [缺口收敛计划](../plans/2026-11-22-gap-closure-plan.md) `P2-B8`（换带过渡复核）时，
  复查 [BUG-0157](../bugs/BUG-0157-surface-handover-black-frame.md) §9 的未决项"接管不回收"
- 影响面：设计（T1 → T2 交接门的状态机多一条退回路径）· 代码（`surface`、`porthole`）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计补充 | 接管（`surfaceViewBodyLabel = 天体`）一旦写下就**粘住**到离开 T2 带；带内某扇窗后来丢了内容，球面代理不会回来 | 接管后每帧复查：连续 `RELEASE_CONFIRM_FRAMES = 3` 帧有该画的窗没有内容 ⇒ 判定 `RELEASE_TO_PROXY`，收回接管、代理重新画 | BUG-0157 §9「若要修，判据应是『接管后连续 N 帧不就绪 ⇒ 退回代理』」 |
| 2 | 判据不变式 | §4.1 只保证"宣布接管那一帧每扇窗都在画" | 扩到带内全程：**接管存在的每一帧**都必须每扇窗都在画，否则必须在 3 帧内退回代理 | 同上；与根因 D 同构（D 是"没齐就接管"，本条是"接管后又不齐"） |
| 3 | 日志 | 只有 `接管 / 等待` 两种读数 | 新增 `T2-接管门: 退回代理（就绪 x/y：接管后有窗失去内容）`，只在退回那一帧打一次 | 事后对账需要能区分"没接管过"与"接管后被收回" |

## 2. 每条变更的展开

### 2.1 接管可回收

- **原来的设计**：`PortholeSpace.showSurfaceView` 每帧推进 `T2TakeoverGate`，判定为 `TAKE_OVER`
  就写 `surfaceViewBodyLabel = bodyLabel`；除此之外**没有别的写入点**能把它写回 `null`
  （只有换天体、`hideSurfaceView`、世界重建三处重置）。
  于是"带内窗口被拖动重建 / GPU 窗面塌掉降级回 CPU 且贴图还没画出来 / 资源池回收"发生时，
  那一扇窗背后什么都没有，而代理因为 label 匹配被跳过 —— **黑窗**。
- **新的设计**（状态机，全部在一个类里）：
  - `T2TakeoverVerdict` 增加 `RELEASE_TO_PROXY`；`T2TakeoverDecision.released` 是唯一出口。
  - `T2TakeoverGate` 记住 `takeOverActive`（接管过没有）与 `notReadyFramesSinceTakeOver`（接管后连续多少帧缺内容）。
  - 已接管且本帧全就绪 ⇒ 保持 `TAKE_OVER`，缺内容计数归零。
  - 已接管但本帧缺内容 ⇒ 缺内容计数 +1：未到 3 帧报 `WAIT_WINDOWS_NOT_READY`（代理仍被跳过，空窗最多持续 3 帧）；
    到 3 帧报 `RELEASE_TO_PROXY`，同时清 `takeOverActive` 与 `confirmedFrames`。
  - 退回之后要**重新**走"内容齐 + 连续 2 帧"才能再接管（不许沿用旧确认帧数）。
- **为什么是 3 帧**：1 帧会在"窗口拖动 / 降级"这类正常抖动上反复横跳（比黑一帧更刺眼）；
  3 帧在模拟器 20–30 fps 下约 100–150 ms，接近人眼对"闪一下"的容忍下限。
- **影响**：
  - `surface/T2TakeoverGate.kt`（新增枚举值、`released`、`takeOverActive`、`notReadyFramesSinceTakeOver`、`RELEASE_CONFIRM_FRAMES`）；
  - `porthole/PortholeSpace.kt`（`showSurfaceView` 的判定分支多一条 `else if (released) surfaceViewBodyLabel = null`）。
  - 既有行为不变：进带顺序、`REQUIRED_CONFIRM_FRAMES = 2`、夜面归因、`reset()` 的三个调用点。
- **没覆盖的**：
  - 真机上"GPU 窗面塌掉"这条触发路径没有实测（模拟器这一轮没造出该条件），标 `未验证`。
  - "空窗最多持续 3 帧"是**允许**的（代理还没回来）；要不要在退回首帧就给代理一个瞬时满强度，
    取决于人眼判据 —— 目前仍走 0.45 s 淡入斜坡，未改。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/bugs/BUG-0157-surface-handover-black-frame.md` | §4 表新增第 5 行（已修）；新增 §4.2（不变式 + 三处落地 + 日志判据）；§5 新增四行验证（14 例单测、模拟器门顺序、连拍不可用的原因）；§8 复现历史第 2 行；§9 "接管不回收"改成已修 |
| `docs/bugs/README.md` | BUG-0157 行的关键词、状态、验证列同步（部分修复 → 根因 D + 可回收；14 例；2026-11-23 读数） |
| `docs/plans/2026-11-22-gap-closure-plan.md` | `P2-B8` 标 ✅ 并写清两条证据与"像素级仍未验证" |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `:app:testDebugUnitTest --tests com.spacetraveler.surface.T2TakeoverGateTest` | 14 例通过（新增：接管后连丢 3 帧退回 / 只丢 1–2 帧不退回 / reset 清掉已接管状态） | JVM 已验证 |
| 模拟器日志：地球 1200 km → 900 km（2026-11-23 14:29:23–28） | `曲壳带窗面已隐藏` → `等待（内容已齐 1/1，确认 1/2 帧）` → `接管（就绪 1/1，确认 2 帧）`；全程**没有** `退回代理` | 模拟器已验证（日志） |
| 连拍复核（13 帧） | 11 帧文件哈希完全相同 ⇒ 该模拟器的空间层截图是冻结的（KB C20 / C62）。**不能**用来判断"有没有黑帧"，本轮不作结论 | 未验证（通道受限） |

## 5. 未决问题

1. **像素级质量门**仍然没有（GPU 窗面无回读通道）：现在只能保证"内容在画"，不能保证"画出来不是近黑"。
   与 BUG-0157 §9 最后一条同一个缺口。
2. `RELEASE_CONFIRM_FRAMES = 3` 与 `REQUIRED_CONFIRM_FRAMES = 2` 都是"帧"量纲，
   在真机高刷（72/90 Hz）下语义会自动变短，是否要改成时间量纲，等真机实测再定。
3. 真机上触发"接管后失去内容"的手法还没有（要么让某扇窗的 GPU 窗面中途塌掉，要么带内新增一扇窗），
   留给真机验证轮。
