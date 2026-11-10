# BUG-0054：眼位不可信时仍照常判档（兜底眼位会把舷窗判成 C 档）

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-07 |
| 最后更新 | 2026-11-07 |
| 状态 | 已修复 · 待模拟器读数 |
| 复现次数 | 1（架构审查发现，尚未被用户报告） |
| 影响模块 | `tablet`（`PortholeEditorHost`）· `window/render`（`PortholeScene`）· `window/activity`（判档闸门） |
| 回归锁 | `WindowActivityEyeTrustTest`（4 例） |
| 相关文档 | `docs/architecture/ADR-0017-tiered-activity-rendering.md` §6.4 · §9 #7 |

## 1. 现象（关键词优先）

| 关键词 | 说明 |
| --- | --- |
| 眼位不可信 / 兜底眼位 / HMD 零值 | 平台没给真实头姿 |
| 窗外星空整片消失 | 几扇窗同时变玻璃 |
| `render tier` 全 DORMANT | 判档照常跑，用的是兜底值 |
| 分级停用 / E1 | 本缺陷在 ADR §9 的编号 |

**可观察的行为**：

- 头姿源起不来（`provider.start()` 失败、追踪未就绪、读取异常）时 `HmdPoseSource.current()`
  恒为 `null`；零值占位的第一两次读取则由 `usableHeadPose` 修正成「Stage 原点 + 1.6 m 眼高」；
- 这两种情况下 `currentEyePositionM()` **静默**返回上一次可信值（启动时是
  `playerEyePositionM()`），`currentViewerPose()` 给出 `forward = Vec3.FORWARD`（−Z）；
- 判档照常执行：夹角超过 69° 的窗被判 `DORMANT`，**真的关掉 Portal、窗面换玻璃**，
  而玩家真实朝向可能正对着那扇窗；
- logcat 里只有 `活跃度 id=… DORMANT`，**没有任何"降级"字样**，读数也显示"全部 A 档"或
  "全部 C 档"，无法区分"真的判过"与"根本没判"。

**不成立的行为**：

- 不是注视方向平滑器算错（不可信时方向压根没用真实数据）；
- 不是 C 档阈值 / 迟滞的问题（阈值与迟滞按设计工作，缺陷在于"输入本身不该用"）；
- 不是 Portal 关不掉的平台问题（关是关成功了，只是不该关）。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器 / 真机 |
| 前置 | 注视分区开着（默认关；`render gaze on` 或平板设置） |
| 步骤 | 1. 让 `HmdPoseSource.current()` 返回 `null`（provider 启动失败 / 追踪未就绪）2. 发 `render tier` 看档位 3. 看窗面 |
| 触发概率 | 条件性必现；正常启动的头 1–2 帧（零值占位）也走同一路径 |

## 3. 根因

**一句话**：判档的输入（眼位 / 前向）没有"是否可信"这个维度，兜底值被当成真实值用。

- 根因 A（`PortholeEditorHost.currentEyePositionM`）：无头姿 / 零值占位时**静默返回旧值**，
  调用方无法区分"真眼位"与"兜底眼位"；启动时旧值 = `playerEyePositionM()`
  （Stage 原点 + 1.6 m 眼高，**不是** `Vec3.ZERO`）。
- 根因 B（`PortholeScene.cullInactiveWindows`）：签名只有 `eyeM` 与 `gazeForward`，
  没有可信度参数，于是"用兜底值判档"和"用真实值判档"走同一条路径。
- 根因 C（`currentViewerPose`）：无头姿时给 `Vec3.FORWARD`，这是**给 HUD 画出来**的兜底，
  却被同一个调用点拿去判档。

三条各自都足以造成现象；A+C 是"平台不给数据"路径，B 是"为什么没人拦住"。

**为什么以前没发现**：正常路径每帧覆盖眼位，缺陷只在"平台不给数据"时可见；
而那时画面本来就不正常，容易被归因成别的缺陷。审查时把它记为 E1（`未验证` 的隐患），
而不是已有现象 —— 所以复现次数按 1 记。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 新增纯函数 `shouldEvaluateActivityTiers(eyeTrusted)`；`false` ⇒ 不判档 | `window/activity/WindowActivityCulling.kt` |
| 2 | `cullInactiveWindows` 增加**无默认值**的 `eyeTrusted`：必须显式传，杜绝"忘了传就静默判档" | `window/render/PortholeScene.kt` |
| 3 | 不可信 ⇒ `forceAllWindowsActive()`：全部窗按 A 档、**首次进入时**清一次迟滞历史与夹角、打降级日志（每帧清会每帧重建 6 个 `GazeConeMembership`） | 同上 |
| 4 | `WindowActivitySummary.eyeTrusted`：读数能区分"真的全 A"与"分级停用" | 同上 |
| 5 | 组合根一次采样 `activityPoseSample()`（眼位 + 前向 + 可信**绑定在一起**）；不可信时**不喂**平滑器并 `reset()` | `tablet/PortholeEditorHost.kt` |
| 6 | 读数加 `眼位=可信 / 不可信（分级停用，全部 A 档）`；没判过的窗显示 `未判`，不再默认成 A | `window/render/PortholeScene.kt` |
| 7 | `render tier force a\|b\|c` **绕过**这条闸门：强制档是人为指定、与眼位无关，模拟器取证依赖它 | 同上 |

**不变式**：

> 判档只在本帧眼位与前向都来自平台真实数据时执行；否则一扇窗都不降档，
> 且 `WindowActivitySummary.eyeTrusted == false`、读数与日志必须写明"分级停用"。

**刻意不做的**：

- 不把这条闸门加到 `followEye` / `updateFaceSide`：兜底眼位用于**摆位**是无害的，
  加过去会让启动帧窗里没有星空；
- 不在不可信时"维持上一帧档位"：兜底眼位攒下的迟滞历史会让恢复后的第一帧判错。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 单测 `WindowActivityEyeTrustTest` | 4 例全绿（可信 / 不可信 / 默认可信 / 不可信时 `gazeCount` = 窗数） | `模拟器已验证`（JVM） |
| 单测 `EyeTrustGateTest` | 9 例全绿（防抖三态 / 下降沿立即 / 毛刺重数 / 时钟回拨 / 非有限时钟 / 复位 / 可注入时长） | `模拟器已验证`（JVM） |
| 既有判档回归 `WindowActivityCullingTest` | 全绿 | `模拟器已验证`（JVM） |
| 全量单测 `.\gradlew.bat :app:testDebugUnitTest` | 1425 例全绿（新增 `EyeTrustGateTest` 9 例 + `render trust` 解析 1 例） | `模拟器已验证`（JVM） |
| 模拟器注入（`render trust drop`，2026-11-07） | 完整跑到 `DISTRUSTED → RECOVERING(0.00/0.40 s) → TRUSTED`：停用帧全部 6 窗 `GAZE`、夹角读数 `—`（未判），中间**整整一帧仍是全 A 档**，恢复后才落 `DORMANT` / `PERIPHERAL` | `模拟器已验证` |
| 模拟器画面取证（`nav aim window` + 连拍 6 帧） | 恢复后舷窗内星空正常（均值 48–86，方差 60+，非全黑/全白） | `模拟器已验证` |

**未验证的部分**：

- 真机上 provider 启动失败时，读数是否真的打出 `眼位=不可信（分级停用，全部 A 档）`；
- 零值占位那一两帧（启动瞬间）是否也不再落下 C 档呈现；
- **真机上"单帧毛刺不引起可见闪动"的观感**：模拟器的帧间隔约 1 s，防抖被压缩成"至少一帧"，
  只能证明状态机顺序对，时长精度靠 JVM 用例锁；
- 平台抖动频率：`HmdPoseSource.current()` 返回 null 是否为单帧毛刺仍未实测（E3 的前提假设）。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.window.activity.*"
```

人工 / 读数判据：

1. 正常启动：`render tier` 读数含 `眼位=可信`，档位随注视方向变化；
2. 平台不给头姿（追踪未就绪）：读数含 `眼位=不可信（分级停用，全部 A 档）`，
   logcat 有 `活跃度 id=… GAZE（眼位不可信，分级停用）`，且**没有任何窗变成玻璃**；
3. 注入一次 `render trust drop`（2026-11-07 新增）：
   logcat 依次出现 `分级状态 DISTRUSTED` → `分级状态 RECOVERING（已累计 0.00/0.40 s 可信）`
   → `分级状态 TRUSTED`，且 `RECOVERING` 那一段**没有任何窗进入 DORMANT**；
   若 `DISTRUSTED` 与 `TRUSTED` 之间**没有** `RECOVERING`，说明防抖被绕过（回归）。

## 7. 踩坑教训

1. **"兜底值"对摆位无害，对降档有害**。同一个眼位在两条用途上的风险等级完全不同，
   不能用同一个"可选 + 默认值"接口同时服务两者。
2. **可选参数 + 默认值 = 静默错值**。判档这类"会关掉东西"的入口，可信度必须是必填参数。
3. **读数要能区分"结论"与"没判"**。默认 `?: GAZE` 会把"根本没判"伪装成"全部 A 档"，
   这是本次修复里唯一一处纯观测缺陷（E2 的复核结论也是同一条）。
4. **降级路径也要守"稳态零分配"**。第一版在 `forceAllWindowsActive()` 里每帧 `clear()`
   判档器，等于每帧丢掉并重建 6 个 `GazeConeMembership` —— 降级本身是为了少花成本，
   不能顺带制造新的 GC 压力（2026-11-07 审查 #2 改掉）。
5. **闸门本身也要防抖，而且两个方向必须相反**（E3）。闸门"当帧可信就当帧恢复判档"会把
   一次单帧毛刺放大成"停用 → 立刻重判"，而重判可能落一批 C 档、强制重烘 6 份星尘 ——
   比多画一帧贵一个量级。下降沿立即、上升沿数满 0.4 s 才是对的；
   **写反了不会崩，只会偶发闪一下**，所以必须用 JVM 用例把两个方向都钉住。

**如果只能留一句**：凡是"会关掉东西"的判定，输入不可信时必须整条停用，并把停用写进读数。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-07 | 代码审查 | 平台不给头姿 / 零值占位 | —（首次） | — |

## 9. 未决 / 边界

- ADR-0017 §9 #7 原文把兜底眼位写成 `Vec3.ZERO`（"Stage 原点 = 玩家脚下"），
  实际初值是 `playerEyePositionM()` = 原点 + 1.6 m 眼高；已在 ADR 里校正。
- 兜底眼位仍用于 `followEye` / `updateFaceSide`（摆位），这是有意保留的。
- `currentViewerPose()` 仍给 HUD 兜底方向；它不再参与判档。
