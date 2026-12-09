# BUG-0319：点「添加音乐」整个 app 闪退（场景一起没了）

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-12-08 |
| 最后更新 | 2026-12-08 |
| 状态 | 已修复 · 待模拟器人眼（真机未验） |
| 复现次数 | 2（用户 2026-12-08 连报两次：「编辑天体唱片会导致 app 闪退」→「点击添加音乐，依然 app 闪退」）。第三次报告「生成唱片闪退」经取证判定为**非本 bug**（取证操作杀进程，见 §8 第 3 行），不计次数 |
| 影响模块 | `musicbox`（表面上是它）· 根因在 **Stage 里拉外部 Activity** 这条平台行为 |
| 回归锁 | 无纯函数可锁（平台生命周期行为）；判据见 §6 的日志断言 |
| 相关文档 | 修改报告 [`docs/changes/2026-12-08-musicbox-in-app-audio-picker.md`](../changes/2026-12-08-musicbox-in-app-audio-picker.md) · 设计 [`docs/design/celestial-music-box.md`](../design/celestial-music-box.md) |

## 1. 现象（关键词优先，写用户原话）

> **用户原话**：「编辑天体唱片会导致 app 闪退」；确认按钮后「点击"添加音乐"，立刻闪退」；
> 闪退形态选的是「整个应用消失、场景一起没了，回到系统桌面」；改完第一版后「点击添加音乐，依然 app 闪退」。

| 关键词 | 说明 |
| --- | --- |
| `MUSICBOX: 发起文件选择器` | 旧实现打开系统选文件界面时打的那行日志 |
| `来自=com.pico.spatial.ui.platform.stub.SpatialStubActivity` | 调用方是 Stage 的平台桩 Activity |
| `ACTION_OPEN_DOCUMENT` / `documentsui/.picker.PickActivity` | 被拉起的是系统「文件」界面 |
| `onStop com.pico.spatial.ui.platform.stub.SpatialStubActivity` | 桩 Activity 被停止 |
| `destroySurface … activityStopped` | 平台随之销毁 Stage 的窗口面 |
| `reason reuseOrNewTask returnToHome` | 平台把用户送回桌面 |
| 「场景一起没了」 | 玩家看到的是"app 崩了"，其实是 Stage 被拆掉 |

**可观察的行为**：

- 在平板「音乐盒」页选中一颗天体，点「＋ 添加音乐」。
- 紧接着整个空间场景消失（桌面 / 系统界面出现），音乐盒页与草稿界面都不见了；
  进程其实**还活着**（`pidof com.spacetraveler` 有值，`dumpsys activity exit-info` 没有新的退出记录），
  Stage 被重建后场景要从头装配一遍（约 10–30 s）。

**不成立的行为**（用来排除误解）：

- **不是**一次 JVM 崩溃：没有 `FATAL EXCEPTION`，没有新的 `ApplicationExitInfo`（reason 仍是 18:16:44 的 `PACKAGE UPDATED`）。
- **不是** DocumentsUI 自己崩：`PickActivity` 正常启动（`startActivity, ComponentInfo{com.android.documentsui/...}`）。
- **不是**音频库 / 权限的问题：点下去**立刻**出事，那一步还没开始读任何音频。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器（PICO OS 6 / 6.2.1，`is_emulator=true`） |
| 前置 | Stage 已打开；平板可见；「音乐盒」页已打开并选中一颗天体（未生成唱片） |
| 步骤 | 1. 点「＋ 添加音乐」；或 2. 模拟器上敲 `music pick`（当时那条后门就是"重走产品入口"） |
| 触发概率 | 必现 |

日志时间线（2026-12-08 18:17:20，pid 18429）：

```
18:17:20.992  MUSICBOX: 发起文件选择器 来自=com.pico.spatial.ui.platform.stub.SpatialStubActivity
18:17:21.014  ActivityTaskManager: startActivity … com.android.documentsui/.picker.PickActivity
18:17:21.018  ContainerManager: onTopFullscreenTaskChanged … old is SpatialStubActivity
18:17:21.019  ContainerManager: onAppMoveToFront, id=1, pkg=com.picoxr.launcher …
              reason reuseOrNewTask returnToHome
18:17:22.896  PXR-HWUI: [SpatialWindow] destroy … SpatialStubActivity#940
18:17:22.926  WindowManager: destroySurface … SpatialStubActivity (activityStopped)
```

## 3. 根因

**一句话**：从 Stage 的平台桩 Activity（`SpatialStubActivity`）里 `startActivityForResult` 拉起任何外部
Activity，都会让桩 Activity 走到 `onPause → onStop`，平台随之销毁它的空间窗口面并把用户送回桌面 ——
整个 Stage 内容被拆掉重装，玩家看到的就是"app 闪退"。

- 根因 A（路径：`musicbox/adapter/MusicBoxTrackPicker.kt:open`，已删除）：
  `activity.startActivityForResult(Intent(ACTION_OPEN_DOCUMENT), REQUEST_CODE)`，
  其中 `activity` 由 `MediaPermission.findActivity(context)` 解得，而 Stage 里唯一的 Activity 就是
  `com.pico.spatial.ui.platform.stub.SpatialStubActivity`（日志里的 `来自=…SpatialStubActivity` 即证据）。
  这条调用**单独**就足以造成现象；`onActivityResult` 结果回来与否无关。
- 根因 B（为什么"看起来像进程死了"）：空间应用只有"容器 / Stage"这一种形态，Stage 的窗口面归平台所有，
  桩 Activity 一停就被销毁（`destroySurface … activityStopped`），场景实体随组合一起释放；
  于是恢复时是"重新装配一遍"，而不是"回到原来的画面"。

**为什么以前没发现**：这条路径只在**真的点下去**时才会走；JVM 单测与 `music addtrack <路径>`
（调试通道）都绕过了它。之前的日志里只有"发起了选择器"，没有人对着 `onStop / destroySurface`
那几行看 —— 判据缺一条「点完之后 Stage 还在不在」。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | **删掉系统选文件那条路**：`MusicBoxTrackPicker` 整个对象删除，`LaunchActivity.onActivityResult` 一并删除 | `platform/LaunchActivity.kt` |
| 2 | 「添加音乐」改成**应用内列表**：授权 → 扫 `MediaStore.Audio` → 面板内逐行列出 → 点一首直接进草稿 | `musicbox/ui/MusicBoxAppScreen.kt`（`LocalTrackPicker`） |
| 3 | 本机音频读取与权限：`LocalAudioLibrary`（查询） + `MusicAudioAccess`（`READ_MEDIA_AUDIO` / 12 及以下 `READ_EXTERNAL_STORAGE`） | `musicbox/adapter/LocalAudioLibrary.kt`、`musicbox/adapter/MusicAudioAccess.kt` |
| 4 | 清单加 `READ_MEDIA_AUDIO`；`LaunchActivity` 把权限结果按请求码转发给两个接收方 | `AndroidManifest.xml`、`platform/LaunchActivity.kt` |
| 5 | 面板契约加 `localTracks() / audioPermissionGranted() / requestAudioPermission() / refreshLocalTracks()`，实现转发给 `MusicBoxSystem`（唯一缓存处） | `musicbox/ui/MusicBoxPanel.kt`、`musicbox/adapter/MusicBoxPanelAdapter.kt`、`musicbox/adapter/MusicBoxSystem.kt` |
| 6 | 调试后门改语义：`music pick` = 扫本机音乐并打印前几首；`music pickadd <天体名>` = 用**产品路径**（`content://` + `candidateOf`）把第一首加进草稿 | `tablet/PortholeEditorHost.kt`、`debug/command/DebugCommandParser.kt` |

**不变式**（修复后必须一直成立的那句话，写成可断言的形式）：

> 音乐盒的任何一次操作（挑歌 / 加歌 / 删除 / 生成唱片）都**不得**让 `SpatialStubActivity` 走到
> `onStop`：即日志里不出现 `onStop com.pico.spatial.ui.platform.stub.SpatialStubActivity`，
> 也不出现 `destroySurface … SpatialStubActivity`。需要系统界面时，一律改成本项目自己画。

### 4.1 追加加固：生成唱片这条路（2026-12-08 晚）

第三次报告「添加音乐后，生成唱片导致 app 闪退」取证后判定为**非本 bug**（见 §8 第 3 行：
是取证时 `pm revoke READ_MEDIA_AUDIO` 把进程杀了）。但顺着这次排查把生成路径的健壮性补齐了：

| # | 改了什么 | 为什么 |
| --- | --- | --- |
| 1 | `buildRecord` 补**开始日志**（唱片 id / 天体 / 曲目数 / 总字节）与**分段日志**（光栅 / 读源 / 写盘 / 校验） | 之前只有"完成/失败"两行：用户点了却没生成时，日志里**没有任何证据**，无法判断"没点到"还是"卡住了" |
| 2 | 生成协程整体 `runCatching`，未预期异常落成 `BuildResult.Failed(Reason.UNEXPECTED)` | 这份协程挂在 `Dispatchers.Main`，异常逃出去就是**进程级闪退**；类型化失败只该显示一句回执 |
| 3 | 挂库 / 上轨 / 草稿落盘 / 删除 / 解包音轨 / 绑音轨各自 `runCatching` + `Log.e` | 一次磁盘或音频资源故障不该把整个空间场景带走 |
| 4 | 生成闸 `buildsInFlight`：同一颗天体一次只允许一张在生成，`finally` 放闸 | 一张 40 MB 音轨的唱片实测要 **63 s**，这段时间 `hasRecord` 仍是 false，重复点击会并发写两张、后者覆盖前者 |
| 5 | 生成耗时进日志（`生成耗时 … ms`） | 把"为什么点了没反应"变成可读的数字，而不是靠感觉 |

实测（模拟器，40.4 MB 音轨，`tier=4`）：

```
MUSICBOX: 开始生成唱片 9617bd9d… 灰原 曲目=1 共=40.4 MB
MUSICBOX: 唱片已生成 … 42698327 字节 1 首 mode=PING_PONG_ALL tier=4
MUSICBOX: 生成分段 … 光栅=62149ms 读源=32ms 写盘=418ms 校验=254ms
MUSICBOX: 生成耗时 62874 ms（40.7 MB）
```

即"生成慢"**不是**写盘（0.4 s），而是 `BodyBake.bakeAlbedo` + `bakeIcon` 的逐纹素烘焙
（1024×512 + 512×512，冷路径一次 62 s）。这条归性能账，记在
[`docs/perf/2026-12-08-record-build-cost.md`](../../perf/2026-12-08-record-build-cost.md)，本记录只管健壮性。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 日志（旧实现） | 点下去后 `onStop` + `destroySurface` + `returnToHome` 三行齐现；进程仍活着（排除 JVM 崩溃） | `模拟器已验证` |
| 日志（新实现） | `pm grant` 后 `music pick` → `music：本机音乐 2 首 -> TestToneA(0:03) \| TestToneB(0:03)`；`music pickadd 巨渊测试` → `music：已加入「TestToneA」（1/10，共 129 KB）`；全程无 `onStop … SpatialStubActivity` / 无 `destroySurface` | `模拟器已验证` |
| 进程 | 两次操作后 `pidof com.spacetraveler` 不变（22925），`exit-info` 无新记录 | `模拟器已验证` |
| 权限弹窗形态 | 无 `READ_MEDIA_AUDIO` 时点「＋ 添加音乐」→ `PicoStageGrantPermissionsActivity`，是 SpatialUI 的**全局对话框**（`isStage=false`，走 `PromptSDK` / `GlobalDialogManager`），**没有** `onStop … SpatialStubActivity`；Stage 未停 | `模拟器已验证` |
| 生成唱片（新加固版） | 40.4 MB 音轨 → `生成耗时 62874 ms`，PID 不变、无 `onStop` / `destroySurface`；连点第二次被生成闸挡住（`music：已经在生成中`） | `模拟器已验证` |
| 单测 | `.\gradlew.bat :app:testDebugUnitTest` 全绿（含 `DebugCommandParserTest`） | `模拟器已验证`（JVM） |

**未验证的部分**（不许省略，没有就写"无"）：

- **平板上的「允许读取本机音乐」按钮点击**未由 Agent 亲手点过（`input tap` 打不到空间窗口，KB C13）：
  权限弹窗这条机制与项目里 `SPATIAL_DATA`（房间扫描启动时弹）同一条路，但 READ_MEDIA_AUDIO 的弹窗本身
  没在本轮点过。真机 / 模拟器人眼点一次即可补齐。
  → **2026-12-08 晚已部分补齐**：无权限时点「添加音乐」触发的 `PicoStageGrantPermissionsActivity`
  是全局对话框、Stage 未停（见 §5）；弹窗上的「允许」按钮仍未由 Agent 亲手点（用 `pm grant` 代替）。
- 选歌列表的**排版**只做了代码审查，未做人眼确认（同上：点不进去）。
- 真机未验（本轮班次为模拟器开发）。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.debug.command.DebugCommandParserTest"
```

人工 / 日志判据（无法 JVM 化）：

- 打开 Stage → 平板 → 音乐盒 → 点「＋ 添加音乐」：应当**出现授权按钮或本机音乐列表**，画面绝不消失。
- 同时抓日志，必须**没有**这两行：
  - `onStop com.pico.spatial.ui.platform.stub.SpatialStubActivity`
  - `destroySurface … com.pico.spatial.ui.platform.stub.SpatialStubActivity`（`activityStopped`）
- 挑一首 → 曲目区第一行出现它的名字与时长；`music bodies` 里该天体 `草稿=1 首`。

## 7. 踩坑教训（本 bug 最值钱的部分）

1. **"闪退"要先分清进程死了还是场景没了**。`pidof` + `dumpsys activity exit-info` 两行就能分开；
   先入为主当 JVM 崩溃去找 `FATAL EXCEPTION`，会一直找不到。
2. **空间应用的 Activity 不是自己的**：Stage 由平台桩 Activity 承载，它的生命周期属于平台。
   "拉起一个系统界面"在 2D Android 里无害，在这里等于"把场景拆掉"。
3. **能自己画的就别借系统界面**：文件选择、播放器、对话框，凡是会在 Stage 里弹外部 Activity 的，
   一律改成本项目面板内的实现（本项目已有 `MediaStore` + 运行时权限的成熟做法：
   `browser/adapter/LocalVideoLibrary` + `MediaPermission`）。
4. 调试后门要**重走产品路径**才有价值：`music addtrack <路径>` 走的是 file 路径，天然绕过 URI 授权，
   于是这条 bug 藏了一整天。

**如果只能留一句**：Stage 里不许拉外部 Activity —— 那一下不是"打开一个界面"，是"把整个场景打没"。

## 8. 复现历史（旧 bug 复现时追加；首次修复也记一行）

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-12-08 | 模拟器 | 平板音乐盒 → 选中天体 → 点「＋ 添加音乐」 | —（首次） | — |
| 2 | 2026-12-08 | 模拟器 | 同上（第一版只加了日志与调试后门，未改实现） | 第一版是**取证**不是修复：把调用方打成 `SpatialStubActivity` 才定位到"外部 Activity 拆 Stage" | 同现象；这次拿到了 `returnToHome` + `destroySurface` 两行平台日志 |
| 3 | 2026-12-08 18:44 | 模拟器 | 用户报「添加音乐后，生成唱片导致 app 闪退」 | 不是漏拦：这次**没有**外部 Activity，也没有 `FATAL EXCEPTION`。取证时 Agent 用 `pm revoke READ_MEDIA_AUDIO` 制造"没权限"分支，系统按 `permissions revoked` **直接杀进程**（`am_kill … permissions revoked` / `wm_finish_activity … proc died without state saved`），现场看起来与闪退一致 | **判定为非本 bug**：18:33–18:43 的日志里一次 `MUSICBOX: 唱片已生成` 都没有（当时根本没有生成过），时间点正好压在 revoke 上；随后按产品路径重跑，生成唱片全程 PID 不变、无 `onStop`。用户 2026-12-08 确认「就是那会儿消失的」 |

## 9. 未决 / 边界

- 本机音乐列表上限 20 首（`LocalAudioLibrary.DEFAULT_LIMIT`）：面板一屏放不下更多，翻页 / 搜索是另一个需求。
- 只列系统媒体库里的音频（`IS_MUSIC != 0 OR DURATION > 0`）：放在 `Android/data/...` 里的私有文件不列，
  这是 Android 分区存储的边界，不是本次要解决的问题。
- 真机上的权限弹窗形态与拒绝后再授权（"不再询问"）的表现未验。
