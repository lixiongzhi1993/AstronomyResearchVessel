# 修改报告：帧阶段顺序从“注释”变成“可断言的数据”（R5 第一步）

- 日期：2026-12-05
- 触发：全项目架构审查 [`docs/review/code-review-2026-12-05.md`](../review/code-review-2026-12-05.md) 的 **R5**
- 影响面：设计（新增帧阶段契约）· 代码（新增 `frame` 包；`tablet` 不增一行）
- 档位：JVM 已验证 / 模拟器已验证（无运行时改动）

---

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 新增模块 | 帧阶段先后关系只写在 `advanceFlight` 行间的中文注释里（“必须排在…之前”），顺序错了编译与单测都不会红 | 新增 `frame` 包：`FrameStage` 把 35 个阶段与它们**违反后的后果**落成枚举，声明顺序即唯一合法顺序 | 审查 R5 |
| 2 | 工程护栏 | 无任何手段发现“谁挪了阶段位置” | `FrameStageOrderTest` 读 `PortholeEditorHost` 源码文本，把 `perfTrace("ST/…")` 的出现顺序与声明逐项比对；不一致即构建失败 | 审查 R5 / R13 |
| 3 | 新增纯函数 | —— | `FrameStageOrder.firstViolation / missingFrom`：条件缺省、重复执行都不算违规，只抓“后面的排到了前面” | 审查 R5 |
| 4 | **未做** | 把 35 个调用搬进 `List<FrameStage>` 逐项迭代 | **本轮不搬**：帧内阶段之间有大量互相依赖的局部量（`session` / `state` / `gazeForward` / `activityPose` / `warpShearActive` …），先锁顺序、后搬调用 | 审查 §6 第 5 步的“只搬调用”前提 |

---

## 2. 展开

### 2.1 为什么先锁顺序、不先搬调用

审查给的 R5 是“帧阶段列表化（只搬调用，不改逻辑）”。实读 `advanceFlight` 后发现“只搬调用”不成立：

- 35 个阶段不是平铺的独立语句，**中间夹着本帧状态的计算**（判档结果、平滑注视方向、
  外部姿态所有权、`state`、`cruiseSystem`、抖动量……），后面的阶段通过**局部变量**读它们；
- 不少阶段被 `if (deltaSeconds > 0f)`、`if (buildPortholes == 0 && …)`、`flight ?: return`
  条件包着，且条件本身依赖前面阶段的产物；
- 因此“搬成列表”实际等于**先抽一个帧上下文对象**（几十个字段），那是 R1 的一部分，
  现在做会把 24 000 行的文件改成“24 000 行 + 一个新上下文类”，收益为负。

所以本轮只做**有独立价值的那一半**：把顺序本身变成数据 + 断言。等将来真抽 `FramePipeline` 时，
这张表就是它的执行顺序定义。

### 2.2 契约怎么表达

| 概念 | 落点 | 说明 |
| --- | --- | --- |
| 阶段集合与顺序 | `frame/FrameStage`（枚举声明顺序） | 不另维护列表，避免两处漂移 |
| 与源码的绑定 | `FrameStage.tracingId` = `perfTrace("ST/<id>")` 的 `<id>` | 35 个阶段**全都**已有 perfTrace 切片，零新增打点 |
| 违反后的后果 | `FrameStage.why` | 例如 `STAR_DUST_SWAP` 写的是“先取残余会在烘完那一帧多叠一次，整层跳 0.9 m / 5.7°” |
| 顺序判定 | `FrameStageOrder.firstViolation` | 只看排名单调不减；**允许缺省**（条件阶段）与**允许重复** |
| 锁定手段 | `FrameStageOrderTest` | 读源码文本，逐项比对；出现未登记阶段也红 |

### 2.3 断言覆盖到哪一层

| 覆盖 | 不覆盖 |
| --- | --- |
| `advanceFlight` 里 `perfTrace("ST/…")` 的**源码顺序**（35/35） | 运行时真实执行顺序（没有打点，故不验） |
| 新阶段漏登记、旧阶段改名、删阶段 | 阶段**内部**的顺序（如 `handleWarpExit` 里调用的子步骤） |
| 条件阶段缺省不误报（纯函数用例） | `SurfaceStage` 的另一条帧循环（它的阶段更少，尚未纳入） |

### 2.4 影响

- **零运行时改动**：`frame` 包只被测试读取，产品路径一行没动，因此画面与性能不受影响。
- 未来任何人调整 `advanceFlight` 的阶段顺序，`testDebugUnitTest` 立刻失败并给出
  “哪两个阶段换了位置 + 违反了哪条后果注释”。

---

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`docs/review/code-review-2026-12-05.md`](../review/code-review-2026-12-05.md) | R5 标记为**部分完成**（顺序契约已锁，调用未搬），并在 §3.1 追加说明 |
| `docs/index/modules.md` | 新增 `frame` 一级包一行 |
| `docs/index/files.md` | 新增 `FrameStage.kt` / `FrameStageOrder.kt` / `FrameStageOrderTest.kt` 三行 |

---

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `FrameStageOrderTest` | 8 例全绿（含“与源码逐项一致”“未知阶段报错”“倒序检出”“缺省不误报”） | JVM |
| `.\gradlew.bat :app:testDebugUnitTest` | **573 套件 / 5 431 例 / 0 失败** | JVM |
| `.\gradlew.bat :app:assembleDebug` | 101 826 243 字节 | 编译期 |
| 模拟器冷启 + `status` | `档位=SUBLIGHT … 天体=15`，无 `AndroidRuntime` 异常 | 模拟器已验证 |
| 模拟器 `land 300 2` → `status` | `离地=地球:离面 300 m`，调试指令仍在“下一帧执行”，帧循环正常 | 模拟器已验证 |
| 真机 | 未跑 | 未验证 |

---

## 5. 未决问题

1. **调用未搬**（本轮有意）：要搬必须先抽帧上下文，属于 R1；届时 `FrameStage`
   正好作为 `FramePipeline` 的执行顺序定义。
2. **`SurfaceStage` 的帧循环未纳入契约**：它的阶段数与 `advanceFlight` 不同（地形流送、
   云穹顶、人偶等），需要单独一张表；且它与本 Stage 在两个 `DebugCommandServer` 上抢端口（R10），
   顺序问题会在两次交接处暴露得最明显 —— 建议与 R10 一起做。
3. **运行时顺序不验**：没有打点，所以“源码顺序对、运行时被提前 return 绕过”这类形态
   仍只能靠 `flow watchdog` 的 `STALL` 日志发现。
