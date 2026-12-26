# ADR-0009：空间渲染资源池（SPR 池）的占用与释放

- 日期：**2026-11-01**
- 状态：**已采纳**（方案见 §4）
- 触发：反复装包 / `force-stop` 几轮后，应用在 `TextureResource.create` 抛
  `ResourceLoadingException{NO_MEMORY}` 崩溃；同时提出「能不能在应用启动时清理这个池子」
- 影响范围：`porthole/PortholeSpace`、`content/UniverseStage`、`tablet/PortholeEditorHost`、
  `tools/emulator/`、`docs/handover/environment-setup.md`
- 相关结论：KB `C30`（模拟器实测）、`asset-sourcing.mdc`（资源预算）、`modular-decoupling.mdc`（单一所有者）

---

## 1. 事实：这个池子是什么、归谁

`TextureResource` / `MeshResource` 占的不是应用堆，而是系统服务
**`com.pico.spatial.runtime`**（模拟器 pid 1282，system 用户）里的一个独立内存池。
日志里报账的是 `SPR-ServerResourceMemoryManager`，应用侧只能看到一个池子满时的异常。

**两套完全独立的账本**：

| 账本 | 看哪里 | 池子满时的表现 |
| --- | --- | --- |
| Android 应用堆 / 系统内存 | `dumpsys meminfo`、`/proc/meminfo` | 正常（实测 `MemAvailable` 还在 600 MB 以上） |
| 空间渲染资源池 | `adb logcat \| Select-String "ServerResourceMemoryManager"` | `Request: 32.95MB, Available: 18.11MB, Usage: 1130.97MB, OutOfMemory: true` |

所以「内存还有很多却崩在 `TextureResource.create`」不是错判，是查错了账本。

## 2. 关键实测（2026-11-01，同一台模拟器、同一次开机）

| 时刻 | 读数 | 当时发生了什么 |
| --- | --- | --- |
| T+0（连续几轮「装包 → 进 Stage → force-stop」） | `Usage 1130.97 MB / Available 18.11 MB` | 4K 银河带贴图（名义 33 MB，含 mipmap 约 43 MB）注册失败，应用降级为程序化星空；更早几轮直接崩在 `create` |
| T+约 10 min（**没冷启动**，只停手不再反复重启） | 申请 128 MB 的贴图仍然成功（余量 > 213 MB） | 说明池子**会回收**，只是滞后 |

由此推翻了两条早先的印象：

- ❌「应用进程死了池子也不还」——不准确。**会还，但慢**（十秒到十几分钟量级），
  而"每 10–20 秒装一次包"的节奏足以跑在回收前面，于是表现为累积。
- ❌「应用启动时自己清一下」——物理上做不到：池子在**另一个进程**里。

关于「应用能不能清池子」，三条路都试过：

| 尝试 | 结果 |
| --- | --- |
| 找 SDK 的「清空 / 重置资源池」API | 没有。`TextureResource` / `MeshResource` 只有各自的 `close()`，没有池级入口 |
| `adb shell am force-stop com.pico.spatial.runtime` | **空操作**：服务仍在，pid 不变 |
| `adb shell kill 1282` / `adb root` | `Operation not permitted` / `adbd cannot run as root in production builds` |

**结论：只有整套模拟器冷启动能清池**——而且必须是**无快照**冷启。
应用侧唯一能影响池子的事是「自己建的资源用完就 `close()`」。

### 2.1 补充实测：带快照的"冷启动"清不掉（2026-11-01）

| 启动方式 | 首次注册 4K 银河带贴图（约 42.67 MB 含 mipmap） |
| --- | --- |
| `adb emu kill` + 原命令行重启（**带快照恢复**） | ❌ 失败：`Available: 18.72MB` |
| 同上但加 `-no-snapshot-load -no-snapshot-save` | ✅ 成功 |

原因：快照里包含系统服务 `com.pico.spatial.runtime` 的进程映像，池子的占用一起被还原。
所以「冷启动恢复」必须同时做两件事：不从旧快照恢复，也**不要在退出时把满池写回快照**
（默认的 save-on-exit 会把问题固化到下一次启动）。[`restart-clean.ps1`](../../tools/emulator/restart-clean.ps1)
默认就是这么做的（`-UseSnapshot` 才是快速起机）。

## 3. 我们代码里真实存在的三处泄漏

这三处不是"平台 bug"，是本项目的资源生命周期没写全（发布前 `close()` 一次都没被调过）。
三处都在 2026-11-01 修掉，并用模拟器日志确认了改后的行为。

| 位置 | 泄漏量 | 触发 | 修法 |
| --- | --- | --- | --- |
| **`SpatialView` 的 content lambda 重复建资源** | 每次重跑一张 4K 贴图 ≈ 33 MB（含 mipmap 43 MB） | 这个 lambda **每次重组都会重跑**（实测启动阶段跑 2 次，日志里两条 `MILKYWAY: 贴图已注册`） | 把首帧资源（贴图 + 两张星表）提到 `remember(editor) { prepareStageAssets(...) }`，每个 editor 只建一次。改后实测**启动阶段只注册 1 次** |
| 星空画质热切换（4K ⇄ 8K） | 每次切一张：4K ≈ 33 MB、8K ≈ 134 MB | 平板设置里反复改画质 | `PortholeSpace.replaceSkyTexture` 把旧贴图**交出去**，`UniverseStage` 在舷窗与穹顶**都换完**之后 `close()`，并打 `MILKYWAY: 已释放旧贴图` |
| 舞台拆卸 | 星点 / 晕圈 / 深空 / 星尘四份共用网格（各几 MB） | 退出 Stage 再进（组合重建 → 新的 `PortholeEditorHost` → 重建成套资源） | `PortholeSpace.dispose()` + `PortholeEditorHost.dispose()` + `UniverseStage` 的 `DisposableEffect` 兜底 |

为什么这些以前不显眼：应用堆 GC 完全管不到它们，而池子总量够大（1 GB 量级），
几 MB 的网格泄漏要进出几十次才看得出来；33 MB 的贴图则是切十来次就会顶到边缘。
**content lambda 那处最隐蔽**：它不是"用户操作才泄漏"，而是每次重组都漏，启动阶段就漏了两份。

## 4. 决策

1. **不追"应用启动时清池"**：不可实现（§2）。不要为此加任何"初始化阶段清理平台资源"的代码，
   那是无效动作，还会让人误以为问题已解决。
2. **所有权写进契约**：谁 `create` 谁 `close`；共享资源由共享方持有、由
   `dispose()` 统一释放；贴图这种"一图多消费者"的，由**最后一个消费者切换完成**之后关
   （`PortholeSpace.replaceSkyTexture` 只交出旧图，不擅自关）。
3. **释放路径必须容错**：`close()` 在平台已回收时会抛，一律 `runCatching` 包住并记日志，
   不能因为一次释放失败把后面的清理一起打断。
4. **降级而不是崩溃**：贴图注册失败就退回程序化星空并打全参数（已有），
   池子满时不要让整个 Stage 起不来。
5. **运维兜底**：[`tools/emulator/restart-clean.ps1`](../../tools/emulator/restart-clean.ps1)
   一键**无快照**冷启动（带快照的"冷启动"清不掉池子，见 §2.1）；
   装包节奏上**崩溃后先等 30 s**，不要连着重启应用去"再试一次"。

### 4.1 验证过的（模拟器）

| 项 | 证据 |
| --- | --- |
| content lambda 不再重复建贴图 | 改前启动阶段 `MILKYWAY: 贴图已注册` ×2，改后 ×1 |
| 无快照冷启能清池 | 带快照重启首次注册失败（`Available 18.72MB`），无快照重启首次成功 |
| 冷启动脚本可用 | 实测跑通：kill → 等 qemu 退出 → 起机 → `adb devices` 就绪 |

## 5. 怎么判断下次又是这条

```powershell
# 1) 池子有没有顶到边缘
adb logcat -d | Select-String "ServerResourceMemoryManager" | Select-Object -Last 5

# 2) 崩溃堆栈是不是落在资源创建上
adb logcat -d | Select-String "NO_MEMORY|ResourceLoadingException"
```

- 有 `OutOfMemory: true` 且 `Available` 小于请求量 → **先冷启动模拟器**，不要先改业务代码；
- 冷启动后仍复现 → 才怀疑是新加的代码在一次性申请大资源（例如又加了一层大贴图）。

## 6. 未验证 / 遗留

| 项 | 状态 |
| --- | --- |
| `close()` 之后池子账目是否**立刻**减 | **未验证**。探针（`universe/adapter/ResourcePoolProbe.kt`，`DEBUG_RESOURCE_POOL_PROBE` 默认关）只能"填满→关→再填"地间接判断；本次实验里池子余量太大（申请 1152 MB 名义值仍成功），没能压到能判读的区间。**这不是不做释放的理由**：不关一定占着，关掉最多是"没立刻回收" |
| 单次 `close()` 到真正归还的延迟 | **未验证**（怀疑是服务端异步回收，量级待测） |
| 真机上的池子容量与行为 | **未验证**。真机（Space Pro / OS 6）内存结构与模拟器不同，不能直接套用这里的数字 |
| 舞台拆卸的释放是否会在真机触发"关掉仍在渲染的资源"崩溃 | **未验证**（模拟器上无法稳定复现"退出 Stage"路径）。已用 `runCatching` 包住，失败只打日志 |
| 4K ⇄ 8K 换档的关闭路径 | **未在模拟器验证**（8K 按约定只在真机测）。代码路径已用日志点标记，真机首次换档时看 `MILKYWAY: 已释放旧贴图` |

## 7. 后台资源的所有权

2026-12-17 采纳并实现。项目负责人要求优先处理进舱 ANR，允许用准备时间和内存换取更少的集中计算。修前单次大图注册已经可能占用主线程超过 5 秒。即使每帧只启动一次，也无法中断一次已经开始的同步调用。依据见 [BUG-0399](../bugs/BUG-0399-cold-entry-texture-anr.md)。

1. **未交接的单件归准备任务持有。** [PendingResource](../../app/src/main/java/com/spacetraveler/platform/PendingResource.kt) 对同一键合并请求。换键或清理时作废旧任务，尚未开始的工作跳过，已经进入平台调用的工作允许结束。空间线程只领取已完成的结果，成功领取后接管释放责任。未领取的成品由丢弃回调回收。一个槽只有一个当前目标，旧任务退出前仍可能暂占内存。
2. **分批创建的动画只整组移交。** [StagedResourceBatch](../../app/src/main/java/com/spacetraveler/platform/StagedResourceBatch.kt) 按序准备，每次轮询最多接收一件。完成前已接收的对象仍归批次所有。创建失败、接收失败或取消时，同时清理已接收部分和迟到结果。完整移交后由展示方释放。这样无需在同一回调集中创建所有帧，也不会把残缺序列交给动画。

后台只创建独占资源。实体挂载和在用网格的修改保留原有线程边界，参见 [ADR-0029](ADR-0029-starmap-mesh-build-offload.md)。各路径的回退行为见[帧数据契约 §8](../design/frame-data-contract.md#8-进舱与飞行资源交接)。

**代价与验证**　暂时并存的像素、候选资源和当前画面会增加内存占用。[模拟器采样](../testing/streaming-1217/report.md#4-内存与失败处理)只覆盖主进程，无法据此确定 SPR 池余量。[后续方案](../plans/2026-12-17-frame-streaming.md)中的全局字节限额仍未落地。2026-12-23 已对部分备用资源实现压力回收，见下节。取消、迟到与失败回收由 [PendingResourceTest](../../app/src/test/java/com/spacetraveler/platform/PendingResourceTest.kt) 和 [StagedResourceBatchTest](../../app/src/test/java/com/spacetraveler/platform/StagedResourceBatchTest.kt) 覆盖。

## 8. 备用渲染资源的所有权与回收

2026-12-23 采纳并实现。开发人员允许常用资源多占内存，目标是减少重复计算、解码与上传，并保留原有高清画质。此前报告中的 643.25 MiB 是一次正式包监测窗口的主进程 PSS 峰值，同进程含启动的峰值为 832.65 MiB。两者均不能用来推算头显的图形资源余量。

1. **区分持有者。** [PortholeSpace](../../app/src/main/java/com/spacetraveler/porthole/PortholeSpace.kt) 管理占位图，进程共享首张补全图，[EarthDiscRefresher](../../app/src/main/java/com/spacetraveler/universe/adapter/EarthDiscRefresher.kt) 持有当前动态圆面图和换下的历史图。默认半球迟到时不得覆盖已生效的动态视角。换绑成功才把上一张动态贴图移入历史队列，命中时从队列取出。淘汰和拆场走 [TextureBinding.retire](../../app/src/main/java/com/spacetraveler/platform/TextureBinding.kt)，避免关闭仍有异步绑定在途的贴图。
2. **限制备用数量。** 只保留最近视角和一个尚未领取的全球图，具体上限见[帧数据契约 §9](../design/frame-data-contract.md#9-航行中的资源复用)。[AppearanceAssets](../../app/src/main/java/com/spacetraveler/surface/adapter/AppearanceAssets.kt) 在首次实际请求时撤销备用标记，即便此时上传尚未完成。已经领取的图仍随世界释放。这样换目标或清理备用图时不会错误释放正在使用的材质资源。沿用 [ADR-0026](ADR-0026-external-planet-disc-via-surface-shader.md) 的单线程解码和有序关闭。
3. **压力回收优先于继续填充。** [SpatialApplication](../../app/src/main/java/com/spacetraveler/platform/SpatialApplication.kt) 收到 `TRIM_MEMORY_RUNNING_LOW` 或更高等级通知时调用 [RenderReserve](../../app/src/main/java/com/spacetraveler/platform/RenderReserve.kt)。主线程通过弱引用通知场景，清空历史图、释放未领取的备用图和闲置蜂鸟模型，对正在上传的资源在完成时复查。随后 60 秒暂停新增备用资源，按需加载继续工作。冷却结束不强制补齐缓存。

**代价与验证。** 提前装配也会占用渲染时间。第一版在绑定场景时并发预热，两轮启动轮询超时，期间记录到一次平板子进程启动 ANR。调整为[舱室就绪后串行预热](../design/hummingbird-companion.md#已购蜂鸟与休息横杆的预热)后，探针包和普通 Perf 包均进入舱室。独立模拟器注入内存通知后，旧视角重新烘焙，蜂鸟与横杆可再次召唤，主进程未重启。仍需在真机验证持续帧率与显存余量。
