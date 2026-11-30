# 交接：天体研发分支 `lab/celestial-lab`（2026-11-30）

> 本文服务**新开在 `labs/celestial-lab` 的会话**。主分支的会话读
> [`handoff-2026-11-30-blackhole-gasgiant.md`](handoff-2026-11-30-blackhole-gasgiant.md)。

## 1. 一句话

主分支已经把非类地天体的**近域与降落**用代码开关关掉（`planet/LandingPermission`）；
它们的研发整段搬到 `lab/celestial-lab` 分支（工作树 `labs/celestial-lab`），
规范在 [`docs/labs/celestial-lab-branch-spec.md`](../labs/celestial-lab-branch-spec.md)。

## 2. 工作树与分支

| 项 | 值 |
| --- | --- |
| 主工作树 | `E:\pico\SpaceTraveler`（分支 `feature/tiered-rendering`） |
| lab 工作树 | `E:\pico\SpaceTraveler\labs\celestial-lab`（分支 `lab/celestial-lab`） |
| 基点 | 主分支 2026-11-30 的提交（含 B10 / B11 / 雾距 / 登陆许可） |
| 共享 | 同一个 `.git` 对象库；lab 里 `git merge feature/tiered-rendering` 即可同步 |
| 不入库 | `/labs/` 已写进主分支 `.gitignore` |

## 3. 主分支这一轮做了什么（lab 的起点）

| 改动 | 文件 | 后果 |
| --- | --- | --- |
| 新增登陆许可开关 | `planet/LandingPermission.kt` | 只有 `TERRESTRIAL` 开放 |
| 近域闸 | `tablet/PortholeEditorHost.kt` `advanceSurfaceShellBand` 最前面 | 非开放天体**不接管 T2/T3**，画面停在球外档 |
| 降落闸 | 同上 `requestLandingInternal`；`autopilot/ShipOperations.kt` | 返回 `Rejected(BODY_NOT_PERMITTED)` |
| 类别映射 | `universe/PlanetLanding.kt`、`tablet/SurfaceBandGeometry.kt` | 行星 / 卫星 / 中心天体各一条唯一映射 |
| 口径锁 | `app/src/test/.../planet/LandingPermissionTest.kt` | 主分支必须只有类地行星（4 例） |

验证：`:app:compileDebugKotlin` 通过；全量 `:app:testDebugUnitTest` 0 失败。
**模拟器上没有跑过**"飞近气巨 / 恒星确认不接管"的现场 —— lab 第一件事建议先补这条基线。

## 4. lab 第一轮建议顺序

1. **翻开关并改口径锁**：`enabled = LandingBodyClass.entries.toSet()`，
   同步把 `LandingPermissionTest` 的期望改成全集（规范 §3.1）。否则测试红。
2. **补主分支基线**：在模拟器上确认"关着"的现场 —— 飞近气巨 / 恒星，日志应出现
   `SURFACE-GATE: 不接管近域`，`landing start` 应回 `BODY_NOT_PERMITTED`。
3. **按类别逐项恢复**（每次只做一类，做完就集成一类）：
   气巨 → 冰巨 → 恒星 / 中星 / 白矮星 → 黑洞。
4. 每类必须有：纯函数测试 + 模拟器窗区读数（不是整幅差分）+ 一份 `docs/changes/` 报告。

## 5. 已验证 / 未验证

| 项 | 状态 |
| --- | --- |
| 登陆许可 JVM 行为 | `模拟器已验证`（单测） |
| 主分支模拟器上"非开放天体不接管" | `未验证`（本轮没跑） |
| 气巨下降四段 / 海面出舱 / 雾距 | `模拟器已验证`（见主分支交接） |
| 黑洞视界窗面 | `模拟器已验证`（CPU 光栅）；真机 `未验证` |
| `PlanetSurfaceLite` 在模拟器 `NO_ENTRY` | **未解**，所有 GPU 档取证都被它挡着，尚未建档 |

## 6. 取证纪律（照抄，别重新踩）

- `land` 只挪船、不重建 Stage ⇒ 长跑后截图冻结（KB C93）。每个机位前 `egress` → `board`，
  判据是 burst 内均值逐帧变化。
- 窗面须先 `porthole side` 读到 `显示=星空 Portal=开`；`DETACHED_GLASS` 时截到的是静态房间。
- `am start` 必须带 `--ez com.spacetraveler.extra.OPEN_STAGE true`。
- 出舱取证先 `avatar travel` 离开 ≥ 15 m，再 `surface world ship off`。
- 判据用窗区读数，整幅差分只作辅证。
- 没有负责人明确要求，不读 / 不解析录像。

## 7. 不要做

- ❌ 在 lab 里改类地行星的已验收代码（要改先回主分支）
- ❌ 改 SDK / Gradle / 资产清单（集成时会变硬冲突）
- ❌ 一次放开四类天体再一起合并
- ❌ 把 `labs/` 拷回主分支工作树（已被忽略）
- ❌ 两个工作树同时跑 Gradle

## 8. 可复制的交接提示词

```text
# 交接（天体研发分支）

工作目录：E:\pico\SpaceTraveler\labs\celestial-lab
分支：lab/celestial-lab（git worktree，与主工作树共享同一仓库）

先读，不要动手改代码：
1. docs/labs/celestial-lab-branch-spec.md        ← 分支开发规范（必须全文读）
2. docs/changes/2026-11-30-celestial-landing-permission-and-lab-branch.md
3. docs/design/landing-and-terrain.md §3.1 / §7.5 / §10.3
4. docs/handover/handoff-2026-11-30-celestial-lab.md

现状：
- 主分支只开放类地行星登陆；非类地天体的近域（T2/T3）与降落被
  planet/LandingPermission 闸住（不接管、返回 BODY_NOT_PERMITTED、不发出舱交接单）。
- 本分支的起点代码与主分支完全一致，测试验证走同一套模拟器路径。

第一轮任务（等我确认后再开始）：
1. 把 LandingPermission.enabled 改成全集，并同步 LandingPermissionTest 的口径断言。
2. 在模拟器上补"主分支关着"的基线现场（SURFACE-GATE / BODY_NOT_PERMITTED）。
3. 按类别逐个恢复：气巨 → 冰巨 → 恒星 → 黑洞；每类做完就回主分支集成。

不要做：改类地行星已验收代码、改 SDK/资产清单、一次放开四类、把 labs/ 拷回主分支、
两个工作树同时构建。取证纪律见 handoff 文档第 6 节。
```
