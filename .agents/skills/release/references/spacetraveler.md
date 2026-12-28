# Astronomy Research Vessel-天文科考船 发布实操

以下路径相对仓库根。先核对实际源码、最新 docs/testing、docs/requirements 与 docs/bugs。历史数字仅用于复现。若基线脚本尚未纳入发布提交，保留版本或摘要并从工具工作区使用，不能假设干净副本必有这些文件。

## 全功能测试第一项「手眼交互评估」

准备好原包和独立模拟器，按[项目规则](../../../../.cursor/rules/hand-eye-first-priority.mdc)先做代码分析、首装权限与输入验证，记录结论后再跑 A 组等后续用例。辅助回放和真机结果分列。当前日志中 `HAND: 已排队` 和 `EYE-RAY: 已排队` 表示进入队列。按权限名逐一核对 `PERMISSION: request`、系统弹窗、`PERMISSION: result`、授权回读和有效采样。

**模拟器先核对输入模式。** 在启动应用前、授权后和同进程恢复权限后分别执行 `adb -s <serial> shell getprop sys.pxr.trackingservice.gesturemode`。本机 PICO 模拟器 6.2.1.0 上，`1` 对应眼手模式，`0` 时曾观测到右手柄模式。若为手柄模式，在模拟器右下角选择 `Eye Gesture Mode`，确认宿主日志最近一次切换为 `EYE_HAND_TRACKING`，再从正常入口复测。其他版本或属性为空时直接核对界面与宿主日志，不写入系统属性。保留切换前的失败记录，见 [R03、R05 对照复测](../../../../docs/handover/2026-12-20-v1.0.0-warp/hand-recheck.md)。

手眼权限都已授予时，若手柄已启动而手部为 `PENDING / DEVICE_NOT_SUPPORTED`，仍应先复核输入模式。手部返回 `SUPPORTED` 仅能证明服务就绪。真实手帧增长、捏合命中与误触需要另外验证。

## 注意事项表

| 日期 | 注意事项 | 判据 / 规避 |
| --- | --- | --- |
| 2026-12-18 | 真机首次安装后手势全部失效（握拳 / 捏合 / 剑指无反应）：`HAND_TRACKING` 是运行时权限，给 `HandPoseSource` 传 `applicationContext` 会导致 `findActivity()` 返回 null，权限弹窗永远不会出现（BUG-0411） | 安装前先查设备权限状态：`adb -s <serial> shell dumpsys package com.spacetraveler \| grep HAND_TRACKING`；未授权时首次使用手部应出现 `PERMISSION: request com.picovr.permission.HAND_TRACKING`，授权后出现 `HAND: 手部追踪可用（26 关节）support=SUPPORTED` 且 `CABIN-GESTURE` 的 `手帧`/`有手` 持续增长。已授权可跳过申请。等待弹窗响应时允许短暂出现 `手部追踪=false 权限=未授予`，此时待验。用户拒绝记权限受限。找不到 Activity、未授权且进舱后未发起申请、点允许后仍未授权或授权后持续无有效手帧均判失败。数据通过后另验握拳、捏合、释放、剑指与手枪指向，逐项对照动作和交互结果。临时验证可用 `adb -s <serial> shell pm grant com.spacetraveler com.picovr.permission.HAND_TRACKING` 后重启 App（仅用于定位，不能替代修复后首次安装验证） |
| 2026-12-18 | 眼追与手部权限分开验收。HUD 退回头朝向时，捏合可被识别但未命中注视目标 | 两项权限均未授予时开始，检查同次进舱能否依次完成授权。分别回读 HAND_TRACKING 和 EYE_TRACKING。确认 EYE-RAY 有可用样本、HUD-EYE 标明眼追来源，排除头向和手柄回退。固定头部注视同一按钮并重复捏合松开，核对目标和实际动作。平台 GAZE_PINCH 与应用直接捏合分开统计。若重启才恢复，只记恢复，首次启动流程仍待排查。 |

## 构建与故障定位

- 读 app/build.gradle.kts、app/proguard-rules.pro、DiagnosticsGate.kt 和各变体清单。当前 Release 为 ARM64、R8 开启，Debug 另含 x86_64。0.8.1 的约 800 MB 与约 600 MB 曾来自不同变体，比较同 ABI、同签名阶段的 ZIP 条目再归因。
- 先检查资源，再构建。默认执行下方 Release 构建。若选用 Debug 交付，将构建任务改为 `:app:assembleDebug`，按项目实际输出定位对应的新 APK。多人并行时用独立构建目录，避免全局 clean。仅在资源缺失或变动时重新打 Spatial bundle，核对对应 .scenes.json。不依赖本机残留的旧 bundle。

```powershell
python -X utf8 tools/asset/verify_bundle.py
.\gradlew.bat :app:testDebugUnitTest :app:assembleRelease --console=plain
python -X utf8 tools/emulator/verify_material_paths.py $apk
```

逐条检查返回码。最后一条依赖 zstandard，务必对签名后的实际待测文件再跑一次。用同一源码的调用点核对 APK 内 assets/editor-asset.bundle 未压缩、AssetInfo 二进制索引的完整材质键匹配。0.8.1 曾因新增 `Scenes/` 前缀导致 NO_ENTRY。代码新增材质时也要扩充检查器。

- 本地正式包如未签名，按项目 github-submission 技能的签名段落做 zipalign、原有密钥签名和 apksigner 证书指纹验证，不执行其中的推送步骤。保存 mapping.txt。Vibe Lab 云构建按项目 vibelab-submission 技能处理，仓库不带密钥或密码。签名不匹配时改用干净测试实例。
- 首屏闪退检查崩溃进程、libxul、GeckoView 首次打开和 R8 的 `org.mozilla.gecko.**` 保留规则。用同源单变量对照定位。分别记录各包的 R8 配置，复测实际交付的 APK。另查纹理关闭时的 InterruptedException、切换/退出、冷启动 ANR 和长帧。
- 历史 BUG-0343 的保护针对行星着色器。核对 PlanetShaderMode.kt、预热路径、接管日志、Albedo 绑定、实际图像。记录 `debug.spacetraveler.gpuwarm` 原值。当前默认模拟器 Lite、真机 Proxy，临时 lite 或 Full 仅做对照。首轮按默认值启动。切换按进程生效，恢复本次设置后重新冷启。真机默认效果不能由模拟器推断。

## 第一轮　实际交付的原包

使用单独的 PICO AVD。确认没有他人任务，检查磁盘和设备空间。所有命令指定序列号，禁止无目标 adb、全局 kill-server、清空全局日志或选择列表第一台。下文 $adb 是可执行文件路径，$serial 是本次确认的模拟器，$apk 是最终文件，$run 是本次新目录。

```powershell
if ($serial -notmatch '^emulator-[0-9]+$') { throw '需要独立模拟器' }
if ((& $adb -s $serial shell getprop ro.product.device) -notmatch 'pico') { throw '需要 PICO 模拟器' }
& $adb -s $serial shell getprop ro.product.cpu.abilist
Get-FileHash -Algorithm SHA256 $apk
& $adb -s $serial install -r --no-incremental $apk
if ($LASTEXITCODE -ne 0) { throw '安装失败，不能继续测试旧包' }
& $adb -s $serial shell 'pm path com.spacetraveler'
& $adb -s $serial shell 'sha256sum $(pm path com.spacetraveler | cut -d: -f2)'
```

**比对哈希一致后再启动。** 记录设备时间，从该时间起采集 logcat、events、PID、退出原因，必要时取 lastanr。使用普通 MAIN/LAUNCHER 入口，不能用 OPEN_STAGE 跳过开场。至少验证新进程启动、缓存重启、恢复，首装和覆盖升级用隔离数据分别测。

```powershell
& $adb -s $serial shell am start -W -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n com.spacetraveler/.platform.LaunchActivity
$env:ANDROID_SERIAL = $serial
python tools/emulator/shot.py "$run/opening.png" --burst 3
```

仅在当前命令进程设置 ANDROID_SERIAL，完成后还原。按 emulator-screenshot 技能检查实际帧，暗星空可能被误判黑屏。通过模拟器支持的输入操作真实 UI，记录每个功能的可见结果。特别核验正常首屏到驾驶舱、首次媒体打开、房间扫描、画质切换、航行、着陆、保存重进。默认 Release 关闭诊断。若交付的 Debug 包已开放诊断，可在同一 APK 上回放，另验正常入口和默认行为。无法操作的项目列阻塞，继续其他检查。

## 第二轮　隔离诊断回放

参考 docs/testing/emulator-1215/features.md、docs/testing/emulator-1217/suite.md、docs/testing/flight-1217/README.md 和后续新增需求。本轮基线为 60 组主场景、31 个性能窗口、15 组补测、14 组对照和 6 组无插桩复验。窗口包括等待与复测，不按 126 个独立功能报告。

1. 交付包已支持回放时直接使用该包，否则用同一源码另建 `:app:assemblePerf` 或已验证可用的 Debug，在独立新档模拟器安装。perf 非 debuggable，使用 debug 证书且未启用 R8。隔离两种签名和所有测试购买、重启、改存档的操作。只测试免费或沙盒商品。
2. `qa_replay.py` 通过 adb forward 访问诊断端口，脚本会重启应用、改变设置。检查 `adb forward --list`，选未占用的本地端口。确认已进入舱内且 status 回读档位，再从 clean 开始。下列命令在同一会话逐批执行，检查输出和 PID，异常时先保存现场。按 suite.md 需要在批次间换包时重新确认版本与签名。不要在多人会话中共用输出路径或覆盖转发。

```powershell
$q = 'docs/testing/emulator-1217'
$port = 18766  # 先核对空闲，否则换端口
function Invoke-ReleaseReplay([string]$inputName, [string]$batch) {
    $forwards = & $adb -s $serial forward --list
    if ($LASTEXITCODE -ne 0 -or ($forwards -match "\s+tcp:${port}\s+")) { throw '无法确认端口空闲' }
    try {
        python -X utf8 tools/perf/qa_replay.py "$q/$inputName.txt" "$run/$batch" --serial $serial --adb $adb --port $port
        if ($LASTEXITCODE -ne 0) { throw "回放中断 $batch" }
    } finally {
        $active = & $adb -s $serial forward --list
        if ($active -match "^${serial}\s+tcp:${port}\s+tcp:8766\s*$") {
            & $adb -s $serial forward --remove "tcp:$port"
        }
    }
}
Invoke-ReleaseReplay cases clean
# 按需先按 suite.md 用 qa_frame_probe.py 建独立逐帧包并安装
Invoke-ReleaseReplay profile profile
Invoke-ReleaseReplay retest retest
Invoke-ReleaseReplay control control
# 若换过逐帧包，先还原本轮未插桩诊断包，再跑 U 组
Invoke-ReleaseReplay unmodified unmodified
python -X utf8 tools/perf/qa_postconditions.py "$run/clean" "$run/retest" "$run/unmodified" > "$run/checks.csv"
$assertExit = $LASTEXITCODE
python -X utf8 "$skillDir/scripts/audit_replay.py" $q $run > "$run/coverage.csv"
$coverageExit = $LASTEXITCODE
```

设置 `$skillDir` 为本 release 技能目录。检查两个退出码和各批次日志。断线或超时不保证回放脚本退出非零。覆盖检查读取 log.txt、responses.jsonl、截图是否存在及用例文件。退出码 1 表示有 REVIEW，检查缺失、排队、超时、崩溃与材质错误并核对归属进程。RECORDED 只说明窗口和回执已记录。历史断言有 46 条，既不穷尽功能，也可能受文案和初始状态影响。保留初测，补测另存并写明如何解决每个异常。

3. 逐帧日志含 QAIntervals 时运行 `python tools/perf/qa_frame_stats.py "$run/stats" "$run/profile" "$run/retest" "$run/control"`。没有插桩时记录实际可用的 res 或系统指标。按 docs/design/frame-scheduling.md 对齐相邻间隔与前帧切片，1% 和 0.1% Low 分别至少 100 和 1000 个间隔。把启动、截图、切换、稳态分开。追查 galaxyDeparture、HUD 网格、纹理上传及 GC，勿仅凭相邻时间归因。

## 逐项判据

先对照[当前功能列表](../../../../docs/features.md)筛选历史用例。桌面星图已停用，跳过旧桌面模式和桌面图层操作。旧入口仍可达时单列差异。

| 范围 | 最容易误判的结果 |
|---|---|
| A–C 房间、舷窗、平板 | 真实房间 READY、有墙，重扫监听不增长，演示不写盘。编辑、复制、撤销、语言字号和画质均要读回。 |
| D、E 驾驶与 HUD | 核对舱内物品清单只有平板电脑、星图和驾驶组件。放出驾驶组件后查实际杆位、速度和接管，分测超巡及亚光速全停。旧 F1–F3 望远镜已停用，复用历史清单时跳过这些指令，不计入验收。 |
| G、H、R 星图与航行 | 只验收沉浸式星图。放出立方体，确认展开完成后检验拖移、缩放、检索、重复航点、复位与收起。再测五种手动接管。运行中删除当前站用序号 1。必须有实际起航、目标、FINISHED、到站数、跳过数、草稿结果。补测连续飞越与跨系往返。 |
| I–K 渲染与起降 | 同机同视角对照地球细节、木星条带、明暗交界、星环、星系进出、黑洞与遮挡。核对 5 m 停靠锁存、受限操作、起飞 100 m 后解除。按最新需求验证已关闭能力的拒绝路径。 |
| L、M 商店、蜂鸟、唱片、媒体 | 新档验证限购和使用效果。按实际唱片 ID 上轨并确认进度。本地视频播放、暂停、退出与网页视频接管分测。 |
| N、P 恢复与性能 | 重启前后对照航线、偏好、存档，区分测试重置策略。切换诊断开关后还原，复验原包默认行为。 |

整理逐项原包证据和辅助证据。核对新功能均已补入。有新崩溃、ANR、黑屏、材质丢失、异常退出或复现失败时查 docs/bugs 与对应设计，不能用后一次成功冲掉首个失败。
