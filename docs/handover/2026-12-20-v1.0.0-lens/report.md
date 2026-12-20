# 手眼交互评估

**验收结论为阻断。** v1.0.0（12）重打包、签名和安装成功。三台独立新档首装中，两次出现系统 ANR，分别发生在眼动授权返回和开场初始化。授权与输入链有运行证据，首次进入的响应性和真机手眼协作尚未验收。文中的「原包」均指签名且经 R8 处理的交付 APK。

## 首装与恢复

- QA100Lens（5588）新档，未预授权，普通 MAIN / LAUNCHER 启动，PID 5436。按系统弹窗顺序允许空间、拒绝麦克风、允许手部、允许眼动。手部返回后记录 26 关节 SUPPORTED，眼动授权后有有效眼射线，HUD 报告指向来源为眼追。开场画面较暗，连拍首帧可见星空及「开始探索」。脚本跳过教程进入驾驶舱。
- 00:40:57.932 请求眼动，00:41:06.947 焦点返回，00:41:12.143 系统报告 LaunchActivity 等待 FocusEvent(hasFocus=true) 达 5,000 ms，00:41:23.326 才收到授权结果。主线程应用日志在 00:41:04.695 至 00:41:22.726 间有空档。事件记录能定位阻塞时段，无法单凭时间顺序认定权限队列或 SDK 是根因。首次测试时还存在另一台模拟器和构建任务。
- QA100Solo（同一端口，独立用户层）单开复测。包安装前无本应用，首次脚本在进程就绪前退出，第二次从同一进程 PID 3477 启动页继续。首次进舱前四项权限均未授予，按同一顺序响应，眼动焦点返回至授权结果相隔约 4 ms。手部追踪可用并出现有效眼动。系统 lastanr 明确报告自开机无 ANR。
- QA100Live（5592，新档）首启 PID 4825 在开场初始化丢失焦点时第二次触发 ANR，系统弹窗「等待」操作后仍遮挡后续授权。此时另一台模拟器尚在运行。保留现场证据后，在同一数据盘重新启动应用复查。详见后文两份主线程栈。
- 另一次启动 PID 7177 明确拒绝手眼两项，仍可在驾驶舱操作。仅在此独立恢复用例中用 pm grant 恢复两项，原 PID 收到手部可用和有效眼动读数。这项测试不覆盖用户在真实设备系统设置中重新授权的完整路径。
- 麦克风首次被拒。后续重启后 00:54:16 的系统回读曾变为已授权，脚本没有发出麦克风授权命令。首次撤销后立即读回拒绝，随后整机重启、尚未再次启动本应用时系统已显示允许。再次撤销并延迟复核为拒绝。需复查授权状态变化，期间采样不作为完全空闲基线。

## 代码与动作审查

代码路径相对 `app/src/main/java/com/spacetraveler/`。未改业务逻辑。

| 环节 | 审查结果及限制 |
| --- | --- |
| 权限请求 | `platform/LaunchActivity.kt` 提供前台 Activity 弱引用供手动操作转交。PermissionQueue 合并重复请求，空回调最多重试两次。手和眼通过 `avatar/adapter/HandPoseSource.kt`、`gaze/adapter/EyeTrackingSource.kt` 找到 Activity 并入队后置请求标记，避免无宿主时消耗请求机会。 |
| 场景生命周期 | `tablet/PortholeEditorHost.kt`、SurfaceWorldRig、SurfaceStage 保持 Activity 上下文和输入源，手部暂不可用时保留恢复路径。教程经 TutorialCabin 取舱内手帧。MediaImmersivePage 使用页面上下文。对地表、教程和沉浸页面，此处仅为代码审查。 |
| 命中与去重 | 舱内物体和面板优先消费。未认领捏合按下沿进入 DIRECT_PINCH，平台 GAZE_PINCH 单独处理。检查了 Stage 和内容空间转换。筛选手、眼、交互、空间与权限相关单测 291 项全部通过。 |
| 辅助包模拟 | 首次固定角度未命中，随后按 HUD 实际落点对准平板，合成两组按下、保持、松手。DIRECT_PINCH 两次切换，保持及松手无重复，移出目标后无误点，调试 HUD 点击再开关一次。可见性读回序列为 01110000001100（1 表示可见）。 |
| 三维抓取 | 初次用内容空间槽位直接模拟手掌未抓中。按调试手与实际握点间距调整测试输入后，合成握拳抓取地球唱片，10 步拖入轨道并松手，读回 orbits=1、地球 slot=0。另行发出播放命令后两次读回同一播放 ID，再停止。仅验证状态，未验证实际音质。 |

**实机仍待测**。可用关节数是能力声明。此次未获得真实关节运动、真人注视加捏合、握拳、剑指与枪形、真实松手、近距离遮挡或双手竞争的端到端证据。需真机覆盖首装拒绝与恢复、丢追踪、摘戴及连续 Home、平板和 HUD 切换、抓杆及舷窗编辑卡顿期误触。详见 [手眼证据索引](hand-eye.md)。

## 正式包、构建与设备

[签名 APK](../../../artifacts/release/v1.0.0-lens/AstronomyResearchVessel-v1.0.0-arm64-v8a.apk) · [R8 映射](../../../artifacts/release/v1.0.0-lens/AstronomyResearchVessel-v1.0.0-mapping.txt) · [产物摘要](hashes.csv) · [本地证据清单](../../../artifacts/release/v1.0.0-lens/evidence/index.csv)

| 属性 | 核验值 |
| --- | --- |
| 应用 | com.spacetraveler，versionName 1.0.0，versionCode 12，min/target SDK 35，PICO Spatial SDK 6.2.8 |
| Release | arm64-v8a，R8，无 debuggable 及辅助包诊断入口。644,449,955 字节，约 614.6 MiB |
| APK SHA-256 | `eec405a0eed0e0626c82e8ac638d909ed5d076ad76260182aaac518f585893c2` |
| V3 签名证书 SHA-256 | `fde22218080bdca7bc5b3acb80ea6b8569ed0189c97316f924e1b3969bcaa4c4` |
| 源码 | HEAD `fdee50293c9d31cddbb3e596cf3b7ebc9d386e35` 加开工时工作树，构建记录的 2,057 个源码及配置文件事后哈希一致。没有改动生产代码或重新标记版本 |
| 运行环境 | PICO Emulator 6.2.1.0，Android 16 / API 36，x86_64 环境支持 arm64-v8a，ANGLE 间接渲染。正式包实例 5,120 MiB。测试机与用户原有环境隔离 |
| 安装 | 每次以设备 base.apk 和本地 APK 的 SHA-256 比对。旧版保留在 v1.0.0-spatial。QA100Prior（5592）先用旧包选择英语，覆盖安装当前包并重启后检查驾驶舱设置。验证了同版本覆盖安装和语言保留，未证明所有历史空间数据迁移 |
| 分发 | 仅在本地构建和测试，未向外部上传、送审或上架 |

使用 Android Studio JBR、Android SDK Build Tools 36.0.0。构建命令使用本地仓库镜像、独立输出路径及单测重跑脚本。签名在构建之后完成，密钥与签名脚本不随报告分发。

```powershell
.\gradlew.bat -I .tmp/room/mirror.gradle -I .tmp/release-lens100/output.gradle --console=plain :app:testDebugUnitTest :app:assembleRelease :app:assemblePerf --continue
.\gradlew.bat -I .tmp/room/mirror.gradle -I .tmp/release-lens100/output.gradle -I .tmp/release-lens100/rerun.gradle --console=plain :app:testDebugUnitTest
python tools/asset/verify_bundle.py
python tools/emulator/verify_material_paths.py artifacts/release/v1.0.0-lens/AstronomyResearchVessel-v1.0.0-arm64-v8a.apk
```

- 构建成功，用时 2 分 51 秒。强制重跑 [JVM 测试](jvm.csv) 用时 1 分 28 秒。801 个测试套件，7,292 项中 7,291 通过，失败和错误各 0。SurfaceViewPreviewTest 的单帧光栅化性能项跳过。此统计来自 Debug JVM 测试。
- V3 校验、16 KiB 对齐、1,821 项 ZIP CRC、资源包、22 份索引材质中的 8 个产品路径检查通过。和上一份同版 APK 大小相同，内容哈希不同。DEX、配置文件及签名等共 7 项变化，资源无增删。新包未压缩资源约 429.7 MB、未压缩原生库约 163.5 MB、压缩资源约 29.3 MB。证据包括 sign.log、alignment.log、assets.log、manifest.txt、original-install.log、upgraded-install.log。

## 空间恢复的两条实测路径

1. **重启应用进程通过。** 正式包从 1 扇舷窗新建四边形舷窗并提交。再次启动进程后，日志重建 id 1 和 3，界面读回 2 扇。设置页「重新校准空间」得到 3 个稳定 WorldAnchor 样本，位置与角度偏差均为 0，耗时 558 ms，未移动根节点。首轮读取新进程 UI 过早，采用后续 checkReload-ui.json 和 measured.log 交叉确认。旧布局版本提示由 CabinLayoutStore 的缺省版本 0 触发，无法据此推定所有物件布局都已迁移。
2. **重启整个模拟器失败。** 保留 QA100Lens 的数据盘，重启后原包哈希一致，PID 3373，启动 2,480 ms。手部服务和眼动有效，性能监测保持关闭。系统 PxrSenseServer 能读出 1 条持久锚点记录，注册到 MR Engine 却返回 ret=-1，随后的 anchor 为空。启动复核 5,013 ms 超时，设置页手动重试 5,006 ms 仍超时，页面提示「暂时无法定位，点此重试」。此次没有 ANR。证据见 resume/provider.txt、resume/review.log、resume/outcome-ui.json、resume/monitor-ui.json。
3. **数据保护。** RoomCalibrationSession 对已有 UUID 只尝试重定位，启动后没有足够的可靠 Mesh 对照。PortholeEditorHost 收到 none://reference-unavailable 会暂缓恢复和新建默认舷窗，并阻止写出。当前日志未见舷窗另存，未清档或替换锚点。原包不能直接比对私有布局文件，本轮没有证明原数据可再次恢复。应优先定位模拟器的持久锚点注册失败，并用真机交叉验证，不能从这个错误推断真机必然复现。
4. **当前体验实例。** QA100Live（5592，原升级测试结束后复用端口）是独立新档，原故障实例 QA100Lens 的数据盘保留。首启出现开场 ANR，系统「等待」按钮操作后页面未正常切换。保留原数据重启应用进入 PID 6677，经系统逐项授权后正常进入[驾驶舱](current-cabin.png)，可见 1 扇默认舷窗与驾驶组件。手眼、空间获准，麦克风拒绝。该次恢复不抵消首启失败，也没有恢复 QA100Lens 的两扇舷窗。

[首次进舱](first-cabin.png) · [添加舷窗](windowAfter.png) · [应用重启后](after-restart.png) · [整机重启后](boot-protected.png) · [覆盖升级](afterUpgrade.png) · [平面视频](sample.png) · [航行](fly.png)

## 全功能回归记录

用例按有独立验收条件的场景归组。[逐项用例](cases.csv) 记录包、哈希、前置、预期、实际、结论和相对于 evidence 的证据路径。跨包数据不相加为通过率。三种包分别列出。

| 范围 | 总数 | 通过 | 失败 | 阻塞 | 未测 | 不适用 |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| 正式包 R01–R26 | 26 | 15 | 4 | 4 | 3 | 0 |
| Perf P01–P14 | 14 | 14 | 0 | 0 | 0 | 0 |
| Perf 加探针 Q01–Q06 | 6 | 4 | 0 | 2 | 0 | 0 |

- 正式包走启动页、PICO 系统权限窗口和产品 UI，自动操作使用 pico-cli 语义节点。平板页签、驾驶全停、本机视频授权和 12 秒 1280×720 样片从 onPrepared、onStarted 到 ENDED 后返回、火星 1/1 航点跳过 0 都有回读。UI 节点点击不能替代真人眼手协作。
- QA100Bench（5594，8,192 MiB）使用相同工作树的 Perf 和临时加帧探针的 Perf，调试签名、未混淆，预授权并使用 OPEN_STAGE。两包 SHA-256 分别为 `4a5fa6a02745ed7a81a0baa3787d1f0a6ca15dec12d1b77ad37141eb30805c38` 和 `36e66f5d965d5d441e1b0ed72e5b86acab7219379f54eae11d4b426d887e912b`。仅用于回放和定位。
- tools/perf/qa_replay.py 使用 docs/testing/emulator-1217 下的用例。126 个窗口包括 clean 60、profile 31、retest 15、control 14、unmodified 6。另跑 5 个补充窗口。首次 retest 在 S12 附近受到另一台实例退出时 ADB 中断影响，S12–S14 记录不全，完整补跑 15 个窗口，最终统计用 retest2 替代旧 retest。
- [首次审计](coverage.csv) 119 个记录完整，[复跑后](coverage2.csv) 123 个完整，3 个需复核。E1 点击排队，另以对准 HUD 的开关测试验证。M1 的 take 超过 1,800 ms，随后回读已有钢琴并切到琵琶。H2 错用从 0 开始的序号，以 S02 的 1 号航点重试验证运行中不可删除，S02 和 S03 复核接管。**记录完整只表示取到了回执。**
- [业务结果检查](checks2.csv) 46 条中自动匹配 45 条，S06 搜索先返回「正在搜索」，没匹配断言中的「聚焦」，随后[目标回读](search-evidence.txt)为已锁定 PGC 1014 及 SELECTED。保留原断言结果。W2 和 S12 完成跨系航线，S10 从 5 m 停靠到 100 m 起飞。H3 在银河内无法锁定自身，Z01 出界后锁定。I6 只证明进入黑洞测试星系。没有验证透镜光弧、暗部、余光切换和星空闪烁。
- [探针帧时](probe-stats.csv) 中 S05 星图常驻 28.11、S10 停靠起飞 24.99、S12 跨团航线 27.68 次/秒。部分批次与升级测试并行，存在探针开销。T26–28 未锁定，S09、V12 未上轨，剔除相关场景的性能解释。M8 只覆盖首页和无接管目标时的限制。真机双眼、真实手势、联网媒体、完整教程和外部存储等缺口详见用例表。

## 正式包性能监测

由平板设置开启性能监测，结束后确认关闭。原始数据为 after-restart.jsonl、samples.csv、release-marks.txt。[完整统计](release-stats.csv) 包含 P95/P99、低分位、长帧、CPU 和内存。两段共 23,635 条帧间隔，按序号检查无缺失，共 580.78 秒。这里的平均值是应用回调次数除以累计间隔。PSS 来自间隔采样。以下仅反映模拟器负载，无法代替合成器显示帧率、真实 GPU 时间或热降频测试。

| 正式包区间 | 秒 | 回调/秒 | P95 / P99 毫秒 | 最长间隔毫秒 | 峰值 PSS MiB |
| --- | ---: | ---: | ---: | ---: | ---: |
| 第一段，驾驶舱交互及航行 | 429.62 | 40.31 | 50 / 83 | 1,483 | 636.77 |
| 第二段，重启及恢复 | 151.17 | 41.78 | 33 / 67 | 1,800 | 648.53 |
| 首段首页静置 | 65.58 | 46.73 | 33 / 50 | 100 | 538.44 |
| 舷窗编辑 | 41.55 | 39.59 | 50 / 67 | 1,483 | 632.64 |
| 平板切页 | 79.63 | 46.88 | 33 / 67 | 150 | 627.49 |
| 本地视频操作 | 18.45 | 34.63 | 50 / 100 | 433 | 574.83 |
| 启动火星航线 | 15.62 | 22.22 | 100 / 133 | 150 | 573.75 |
| 火星航行 | 37.00 | 30.05 | 67 / 83 | 133 | 636.77 |

分场景区间来自采样批次边界，属于整段的子集。第一段低 1% / 0.1% 为 7.98 / 2.71，超过 50 / 100 ms 有 501 / 50 次。第二段为 4.87 / 1.03 和 95 / 21 次。两段共 71 次超过 100 ms。首装 ANR 在监测开启之前，未计入帧时。应用侧时钟与系统帧呈现不同，回调长期中断不会全部反映在平均值上。

## 阻断项与下一轮验证重点

1. **首次启动的主线程网格加载。** 两份系统 ANR 栈均由本包映射还原，应用主线程都在 MeshResource.createWithMeshModel → 原生 MeshResource::load → 条件变量等待。PID 5436 在 RoomMeshOccluder.kt 第 559 行上传房间网格。PID 4825 于 02:56:59 等待焦点移出 5,001 ms，栈位于 LaunchRig.kt 第 72、202 行创建 16 个开场星系瓦片之一，经 LaunchScene.kt 第 67 行进入。第二次发生在请求空间权限之前。可优先检查主线程同步上传、延后非必要网格、复用几何并限制每帧提交。单个原生调用仍可能阻塞，需保留 SDK 线程约束并验证单次耗时。两次抓栈足以定位等待点，无法区分宿主机争用、引擎排队和 GPU 同步各占多少。请查阅 [遮挡栈](room-anr.txt) 和 [开场栈](launch-anr.txt)。
2. **舷窗操作中断眼动。** [长帧时间线](review.txt) 表明变更离墙舷窗时依旧对原有吸附窗重建了 4 个遮挡块，耗时 1,491.6 ms，建网格占 1,409.1 ms，其中 WALL 1,073.1 ms、LAMP 279.1 ms。同时眼动采样间隔达到 1,416 ms，帧间隔达到 1,483 ms，帧体仅 7 ms。优先检查 PortholeEditorHost.kt 第 5392–5449 行与 RoomMeshOccluder.kt 第 123–158、258 行。可先比较有效挖孔区域，跳过无变化的提交，再拆分变更块上传。重启另见 1,800 ms 间隔，尚无证据证明同因。
3. **整机重启后的锚点恢复。** 保留旧 UUID 和布局，增加 SDK 实体注册结果诊断。验证应分别覆盖应用重启、系统重启、真实房间摘戴与连续重置。严禁用新锚点替换旧记录来制造恢复成功。

本轮只打包、测试与定位。以上问题均未通过代码修复或新候选包复验。建议先处理阻断项再做正式分发。
