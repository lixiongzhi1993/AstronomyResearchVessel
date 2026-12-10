# 审查：`PortholeEditorHost.kt` 截断事故的恢复有效性

- 日期：2026-12-10
- 触发：自查事故 —— 一次 PowerShell 索引运算（`$lines[0..4487-1]`）把文件前 4487 行写成了
  拼接结果，`PortholeEditorHost.kt` 从 **28 129 行**掉到 **23 862 行**（丢了 1..4487）。
- 范围：`app/src/main/java/com/spacetraveler/tablet/PortholeEditorHost.kt` 的**全部成员**，
  以及它引用的同包句柄（`CockpitShakeHost` / `CockpitStickAxes` / `SurfaceWarmupHost` /
  `ContentSpaceInput`）与领域函数（`window/render` / `window/demo`）。
- 结论：**恢复有效**。编译 0 错误、全量单测 **6 706 例 0 失败**、模拟器重装后关键功能点逐条可用。
  逐方法字节码比对还查出**一处真的坐标换算丢失**（出舱弹窗的眼追射线，§6.2），已修并加了静态闸；
  另查出 1 处遗留死代码（已清理）、1 处帮助表缺项（已补）、1 条未能定性的抖动观测量（记录在 §5）。

## 1. 恢复方法（可复现）

| # | 步骤 | 判据 |
| --- | --- | --- |
| 1 | 备份截断前（09:34）的编译产物 `PortholeEditorHost*.class` | `javap -p` 能打全表 |
| 2 | 以 `git show HEAD:…` 的 **1..4453 行**为头、以截断后仍完整的尾部（原 4488 行起）为尾拼接 | 拼接后 28 000+ 行，尾部内容与事故前一致（尾部从未被改写） |
| 3 | 用编译产物签名表（461 字段 / 589 方法）与拼接结果做**差集** | 只差 5 个字段 + 5 个函数 |
| 4 | 逐个确认：4 个是「声明丢了、用法还在」，5 个函数与 1 个字段其实**还在文件里**（在尾部或 HEAD 头段） | 见 §2 表 |

> 关键点：事故丢掉的是**已提交的部分**，未提交的尾部反而完整。所以恢复不是"重写文件"，
> 而是"用 HEAD 的头 + 未丢的尾"再补齐少量声明 —— 这也是为什么 §2 的差集这么小。

## 2. 差集与补齐

| 名称 | 结论 | 处理 |
| --- | --- | --- |
| `stageFrame: StageToContentFrame?` | 真丢（BUG-0328 §11 换算锚点） | 补字段 + `bindContent` 内的重建逻辑（后者本来就在） |
| `cockpitStickMode` | 真丢（平板轮盘的模式镜像） | 补 `var … by mutableStateOf(TURN)` + `private set`，默认 `TURN` |
| `cockpitShakeHost` | 真丢 | 补 `private val cockpitShakeHost = CockpitShakeHost()` |
| `staleAutoDroppedIds` | 真丢（BUG-0279 根因 D 的重铺信号） | 补 `private val … = mutableListOf<Long>()` |
| `surfaceWarmup` | 本轮新功能 | 补 `private val surfaceWarmup = SurfaceWarmupHost()` |
| import ×8 | 真丢 | `StageToContentFrame` / `CockpitStickMapping` / `CockpitStickChannels` / `CockpitStickMode` / `FlightAxisSource` / `ShaderCompileLadder` / `installDefaultPortholes` / `staleAutoWindows` |
| `bindContent` / `contentControllerPoses` / `staleAutoWindows` / `installDefaultPortholes` / `demoApproachEndSeconds` / `toImmersiveHand` / `toStarMapHand` / `stickAxes` / `debugApproachSpeed` | **没丢** | 确认用法与定义都在，无需重建（`toImmersiveHand` / `toStarMapHand` 是 `ControllerHandPose` 的扩展函数，分别在第 19660 / 19702 行，不在 4 空格缩进层级，所以按成员名扫会漏） |
| `maybeWarmPlanetSurface(FlightSession, Vec3)` | 字节码有、源码无 —— **不是丢失** | 它是预热触发的**上一版内联形态**（`private fun` 写在组合根里，`javap` 能看到 `maybeWarmPlanetSurface$candidateOf` / `$lambda$65` 这些编译器生成的辅助名）。`HostBudgetTest` 判定它给组合根加了 +3 import / +1 字段 / +1 函数，因此在恢复过程中被**有意识地**收成同包 `SurfaceWarmupHost.tick(...)`（0 import / 0 可变字段 / 0 函数），调用点在 `PortholeEditorHost` 第 15036 行、与导航球目标标记**同源同帧**。旧函数体已不可得（class 文件只有签名），新实现按用户 2026-12-10 口径重写：行星系内 + `angularDistanceDegrees ≤ 5.2°` + 双目标（绿圈 / 黄圈）按朝向与距离排序 |

## 3. 逻辑审查（补进去的每一处）

| 项 | 审的是什么 | 结论 |
| --- | --- | --- |
| `stageFrame` | 谁写 / 谁读 / 什么时候失效 | `bindContent` 写；容器换了先存旧值、新帧沿用旧的**开关状态**（否则 A/B 中途 Stage 一重建就把换算偷偷开回去）；`null` 时所有调用点原样返回，不把 null 当原点 |
| `cockpitStickMode` | 是否成了第二个写者 | 不是：唯一写者是 `deckStep.visual.mode`（座舱帧内编排），这里只镜像；写同值不触发重组 |
| `cockpitShakeHost` | 与 `cockpitShake` 的职责边界 | 判定（边沿 / pending）在 host，波形在 `CockpitShake`；`update` 每帧一次、`applyEvents` 每帧一次 |
| `staleAutoDroppedIds` | 产生与消费的**顺序** | `restorePortholesIfNeeded` 先算 stale 并写入 → `installDefaultPortholes(refit = 非空)` 消费 → 清空。中间没有别的入口，恢复只尝试一次（`portholeRestoreAttempted`） |
| 残留死代码 | 差集以外的交叉核对 | `previousForwardSpeedKmPerSecond` / `pendingArrivalShake` / `lastShakenTransition` 三个 `var` 与 `isStartStopCrossing` 的 import **在本文件内一次都没被引用**（它们已整段搬进 `CockpitShakeHost`）→ 删除，可变字段数回到预算表的 370 |
| 帮助表 | `DebugCommandParser` 的 `help` 与解析器是否一致 | `spaceframe` 能被解析但**没进 help 表** → 补一行 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `:app:compileDebugKotlin` | 0 错误（事故后首次） | — |
| `:app:testDebugUnitTest` | **6 702 例 / 0 失败 / 1 跳过**（727 个测试类），其中 `HostBudgetTest` 的结构棘轮按规则更新（见下） | JVM |
| `staleAutoWindows` / `installDefaultPortholes` / 侧舷窗 | 9 条用例全绿（`PortholeRestoreAttachmentTest` 4 + `SideWallViewportTest` 5） | JVM |
| 预热三件套 | 33 条用例全绿（触发 / 接近律 / 着色带限） | JVM |
| 模拟器冷启 + 重装 + 进 Stage | 无崩溃、无 ANR；`DEBUG-CMD: 指令通道已监听 0.0.0.0:8766`；`FRAME:` 连续 | 模拟器已验证 |
| `spaceframe status / off / on` | `锚点=有 生效过=是`；关 / 开回执与状态一致 | 模拟器已验证 |
| `cockpit status` + `cockpit mode roll/strafe/turn` | 三模式来回切，`摇杆模式` 读数跟随，平板同时打开（`tablet flight`）无异常 | 模拟器已验证 |
| 舷窗恢复 | 第一次启动 `PORTHOLE-RESTORE` 3 扇（#1 前墙、#6/#7 悬浮）；重装后同一存档 **3 扇全部回到前墙**（`舷窗挖孔=3`） | 模拟器已验证 |
| **预热链路（新功能，本轮首次在模拟器走通）** | 冷启后 `材质预热开始 → 完成 用时=492ms 线程=ST-T1-MaterialWarm`；`target lock 地球` + `face body 3`（夹角 0.00°）→ `ST-SurfaceWarm: SURFACE-WARM: 准星对准 -> 请求预热 顺序=地球@0.00°`；转开水星（22.82°）再转回，计数**仍为 1**（日志闩生效） | 模拟器已验证 |
| 抖动链路 | 干净周期（`cockpit lever 0.9 → 0.5`）**恰好 2 条** `SHAKE: 触发 引擎启停`，间隔 5.2 s，与 BUG-0341 的判据一致 | 模拟器已验证 |
| 画面 | 连拍 4 帧均值 94.9 / 方差 56.6，有结构（非黑非白） | 模拟器已验证 |

结构棘轮（`HostBudgetTest`）的新数字与理由：

| 文件 | 实测 | 判定 |
| --- | --- | --- |
| `tablet/PortholeEditorHost.kt` | 676 import / **370 可变字段** / 532 函数 / 41 包 | 可变字段**回到**预算值（补 1 个、删 3 个死字段）；import +6，逐条写在 `HostBudgetRules` 的理由里 |
| `porthole/PortholeSpace.kt` | 214 / 139 / 245 / 14 | 工作树里 BUG-0342（圆面图集不阻塞主线程）的增量，已补写理由 |

## 5. 未定性的一条观测

**现象**：09:57:45.3–47.9（事故后第一次进 Stage、正在 `cockpit lever 0.62 → 0.5` 减速）
两秒多里出现 **70 条** `SHAKE: 触发 引擎启停`（每 30–300 ms 一条）；
随后 `status` 报 `速度=0.7 km/s` 并继续下降。

**为什么没定性**：

1. 同一 App 进程内、同样的操作，在**受控复现**里只有 2 条（正解），且在干净周期
   `0.9 → 0.5` 时也是 2 条；
2. 那一刻的每帧前进速度**没有被记录**（`SHAKE` 日志不带速度读数），
   而 `isStartStopCrossing` 只有在 1.0 km/s 阈值两侧**逐帧穿越**时才会连发 ——
   与 BUG-0341 记录的原始形态相同，但也可能是"两个宿主同帧各推一次"这类接线问题。

**下一步（不改代码，先取数）**：让 `SHAKE` 那条日志带上 `上一帧/本帧` 的前进速度，
再复现一次「刚切完 Stage 就减速」，就能一眼分辨是阈值抖动还是重复推进。
未取到数之前不把它记成 BUG-0341 的复现（次数与教训会因此失真）。

## 5.1 全盘副本搜索（确认无更完整来源）

事故后扫过 `E:\`：只有两份更老的副本，都**不能**用来补这一版。

| 副本 | 行数 | 时间 | 判定 |
| --- | --- | --- | --- |
| `E:\backup\SpaceTraveler-2026-12-06_2052\…\PortholeEditorHost.kt` | 25 945 | 12-06 18:08 | 比事故前提交（28 129 行）**少 2 184 行**，缺 12-07→12-09 全部改动 |
| `E:\pico\SpaceTraveler\labs\celestial-lab\…`（= 备份里同名那份） | 22 566 | 11-30 22:21 | 实验分支，早已分叉 |
| `$env:APPDATA` 内 >300 KB 的 `.kt/.bak/.orig` | — | — | 只有 1 个无关日志 |

**交叉核对**：把 12-06 备份里的成员名与事故前提交 4ebfff1 做差集，得到 7 个名字。
逐个核对后 `bindContent` 三处都在；其余 6 个（`cabinFistHeld` / `cabinFistLogged` /
`cabinGestureTracker` / `cockpitNextRetryNanos` / `hudPointerSource` / `setHudPointerSource`）
是 12-06→12-09 之间的**真实重构**——前 4 个在 `HostBudgetRules` 的「少掉两个 var」理由里
有据可查，`hudPointerSource` 现居 `hud/HudDeckInput.kt`。**备份无可补内容。**

当前工作树 28 376 行 > 事故前 28 129 行，差额是本轮预热链路的 import + 字段 + 调用。

## 6. 专项审查：手势交互的坐标换算是否丢失（2026-12-10）

BUG-0328 §11/§12 的换算（Stage → `SpatialView` 内容空间，真机 `|T|=25.6 cm`）是本项目
最容易"静默消失"的一段逻辑：它**没有编译期错误**、**单测也测不到**（换算器依赖 SDK 类型）、
模拟器里 `|Δ|=0` 更是看不出差别。所以恢复之后单独审了一次，并且不靠人眼。

### 6.1 审查方法：逐方法字节码比对

| 步 | 做法 |
| --- | --- |
| 1 | 取事故前（09:34）那次编译的 `PortholeEditorHost*.class`（`$env:TEMP\peh_class_backup`，21 个文件） |
| 2 | 与本轮恢复后的 class 各跑一次 `javap -p -c` |
| 3 | [`tools/debug/compare_bytecode.ps1`](../../tools/debug/compare_bytecode.ps1) 逐方法比方法体：剥掉行号表（会随别处改动整体平移）、折叠常量池下标 `#N` 与编译器生成的 `$lambda$NNN` 序号、折叠 javap 的对齐空白 |
| 4 | 不同的方法再用 [`tools/debug/diff_method_body.ps1`](../../tools/debug/diff_method_body.ps1) 打出指令级差异 |

判据：**只要某个方法的方法体从"有换算"变成"没换算"，这里一定红**——因为它比的是
`invokestatic toContentPointer` 这一条指令在不在，而不是"读代码觉得对"。

### 6.2 结果：丢了 1 处，已修

| 方法 | 事故前 | 恢复后（事故当时） | 定性 |
| --- | --- | --- | --- |
| `advanceCabinEgress(Float)` | 出舱弹窗的指针走 `toContentPointer(stageFrame, hudEyeRay.currentRay())` | 直接 `hudEyeRay.currentRay()` | **真丢失**：它位于被截断的头部区间（第 4044 行），从 `HEAD` 恢复时退回了换算前的写法 |
| `updateNavSphere(…)` | 内联调用 `maybeWarmPlanetSurface(session, heading)` | `surfaceWarmup.tick(锁定/临时目标, 在行星系, 船头)` | 预期内（预热抽取，见 §2） |

修法（`PortholeEditorHost.kt` 出舱弹窗 `prompt.tick(pointer = …)`）：

```kotlin
pointer =
    controllerRayOf()                       // 已含换算
        ?: stageFrame.toContentPointer(hudEyeRay.currentRay())
        ?: HudPointer(originM = eye, direction = viewer.forward),
```

修复后重跑比对：**797 个方法里只有 `updateNavSphere` 一处不同**（即预热抽取），
其余 796 个方法的方法体与事故前**逐指令一致**。

### 6.3 顺带确认：哪些"原样用"是有意的

| 位置 | 为什么可以原样 |
| --- | --- |
| `advanceImmersiveChartInput()`（沉浸星图）、`toStarMapHand()` 路径 | 手势数学只用**相对量**：`ImmersiveGesture`/`StarMapGesture` 里全是 `now.positionM − before.positionM`、双手中点与间距 ⇒ 常量平移自动抵消 |
| `MediaImmersivePage` 的捏合判定 | 同上，`HandGestureClassifier` 只看关节**形状**（相对几何），不看绝对位置 |
| `contentControllerPoses()` | 拿完**紧接着**逐位姿 `toContent` |

这三条已写进静态闸的登记表（下文），不是靠注释口头约定。

### 6.4 新增闸：拦"原样进判定"

原来的 `StageSpaceRules` 只拦"谁能 `import com.pico.spatial.tracking.*`"。
这次丢的那处**根本不在白名单违规里**——宿主没 import tracking，它只是把已有入口原样用了一次。
所以补了第二条规则 `rawAccessorViolations`：

- 扫 `hudEyeRay.currentRay()/currentGaze()`、`hudControllerRay.currentRay()/currentHandPoses()`；
- 同一行里没有 `toContent` 就算"原样使用"，按 `文件|访问器` 计数；
- 计数超过 `RAW_ACCESSOR_ALLOWED` 登记值 → 红；**低于**登记值 → 也红（登记过期也不许）；
- 注释 / KDoc 行不计（说明文字经常引这些 API）。

新增 4 条用例：源码通过 / 原样用眼球射线被拦 / 同行换算不误报 / 登记次数过期报警。

### 6.5 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 逐方法字节码比对（797 方法） | 修复后仅 1 处差异（预热抽取）；换算相关方法体与事故前逐指令一致 | 模拟器已验证（JVM/字节码） |
| `:app:testDebugUnitTest` | **6 706 例 / 0 失败**（含新增 4 例） | JVM |
| `StageSpaceRulesTest` | 6 例全绿（含原样使用拦截） | JVM |
| 模拟器 `spaceframe status` | `空间换算=开 锚点=有 生效过=是`；`off/on` 可切 | 模拟器已验证 |
| 真机 `|Δ|=25.6 cm` 与"手贴到模型就抓住" | 沿用 BUG-0328 §12.3 的既有结论，本轮未重测（无真机授权） | 真机已验证（2026-12-09） |
| 出舱弹窗**画面级**（眼追悬停高亮落在按钮上） | 未做：模拟器无眼追、`|Δ|=0` 也分不出换算与否 | 未验证 |

## 7. 没覆盖的

- 真机未测：本次全部结论都是模拟器档位；`SurfaceWarmupHost` 在真机被
  `DeviceShaderWarmPolicy` 挡掉，预热链路本身仍属"未验证"。
- **双目标（绿圈 + 黄圈）的实机排序**没在模拟器走：需要驾驶台「定位」页点选临时目标，
  那条 UI 路径本轮没走；排序规则由 `SurfaceWarmupTriggerTest` 的 12 条用例覆盖。
- `staleAutoDroppedIds` 的**端到端**路径没在模拟器上走通：模拟器房间只有一面
  1.14×2.23 m 的墙，构造不出"自动窗放不进任何墙"的存档（该分支由 JVM 用例覆盖）。
- 舷窗重铺后的**画面**（窗是否真的贴着墙）只看了日志与挖孔数，没有做像素级 A/B。
