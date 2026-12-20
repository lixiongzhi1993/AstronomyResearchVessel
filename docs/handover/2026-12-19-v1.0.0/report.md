# 手眼交互评估

本轮针对 v1.0.0 的本地签名 Release 做性能验证。模拟器证据和辅助诊断变体分列。真机撤权冷启动、实际捏合命中、跟踪准确度、眼动延迟和持续热负荷均待测。

## 审查与修复

- 权限声明覆盖 HAND_TRACKING 和 EYE_TRACKING。驾驶舱、教学练习、地表和沉浸媒体的输入源保留 Activity 上下文。两种源均在找到 Activity 且权限进入队列后置位请求标志。LaunchActivity 串行处理请求，空结果至多重试两次，显式拒绝不会自动重复弹框。
- 发现一个竞态。手柄启动失败，同时手部授权尚未完成时，原驾驶舱会把不可用状态锁住，地表页会丢弃源，数据源内每秒一次的授权检查因而没有机会运行。HandPose.kt 增加 startForSampling，保留同一实例直到场景退出。PortholeEditorHost 和 SurfaceWorldRig 两处接入。MediaImmersivePage 原本就保留实例。HandSampleGuardTest 用模拟源覆盖了首次启动返回 false 和抛错两种情况，随后授权可读、停用后不再返回样本。该测试没有模拟真实 SDK 硬件。
- 手部每帧采样一次，无效和冻结骨架经 HandSampleGuard 筛除。StageToContentFrame 将手关节、眼动起点和方向带入房间空间，SpatialInputHub 将平台落点经房间根逆变换映射至同一空间。标定期间 UniverseStage 暂停落点分发，宿主取消抓握和待注入点击。手势经去抖后仅在按下沿生成直接捏合，优先交给被抓物体或面板。眼追不可用时会退回头向。产品开关区分 GAZE_PINCH、DIRECT_PINCH、POKE 与手柄。
- 组合根实测 674 条导入、346 个可变字段、529 个函数和 43 个包。首轮结构测试报导入多 1、字段少 1，已把实测值和原因同步至 HostBudgetRules。测试代码更新未改变任何已打包源码。

## 正式包首装

QA100Release，emulator-5588，PICO Emulator 6.2.1，Android 16 API 36，x86_64 宿主模拟 ARM64，angle_indirect，未覆盖 GPU 预热。首次模拟器启动期间发生系统服务 ANR，应用未启动。保留了 boot1-events.txt 和 boot1-exit.txt。重新启动隔离模拟器后重新安装同一签名 APK，核验 base.apk 哈希一致。以下为下一次实际冷启。

| 项目 | 观察 | 判定 | 证据 |
| --- | --- | --- | --- |
| 普通入口，未预授权 | MAIN/LAUNCHER，COLD 4513 ms，首屏关闭教程，进入驾驶舱。该计时为 Activity 启动耗时，后台另有构建任务 | 通过 | launch-0-start.txt、opening-ui.json、unchecked-ui.json、first-cabin.png |
| 权限队列 | PID 4263 依次请求空间、录音、手势、眼动。允许空间、手和眼，拒绝录音。HAND 和 EYE 均有请求、系统确认、granted 回调和系统回读 | 通过 | release-package.txt、hand-ui.json、eye-ui.json、eye-after-permissions.txt |
| 眼追 | 同一进程内 159/162 眼样本有效，HUD-EYE 选择眼追，未退回头向 | 通过 | first-cabin.log |
| 手部和平台动作 | 同一进程 HAND 报 SUPPORTED 26 关节。统计只在手势活动变化时记录，未取得有效真手帧计数。语义节点点击无法证明平台眼手捏合 | 阻塞 | hand-after.log、first-cabin.log |
| 空间建立 | WorldAnchor stable=3，ROOM-SCAN READY，26 墙面 | 通过 | first-cabin.log |
| 舷窗编辑 | 新建 4 边形，页面显示编辑中，提交后平板由 1 扇变为 2 扇 | 通过 | overview-ui.json、commit-ui.json、windowAfter-ui.json |
| 驾驶、帮助、天体唱片、商城 | 驾驶台全停后 0 km/s，帮助列出抓握与剑指说明，唱片页显示地球唱片，商城载入 3 个免费条目，均可返回 | 通过 | flightBack、helpBack、recordBack、shopBack 的 UI 记录 |
| 普通入口读取视频 | 点击“允许读取视频”后没有权限对话框。日志记录 SpatialStubActivity 被 LaunchActivity.queuePermission 的宿主检查拒绝 | 失败 | media-blocked.log、localDialog-ui.json |
| 模拟器单独授权后播放 | 仅隔离实例用 pm grant 授予 READ_MEDIA_VIDEO，刷新列表，内置样片 1280×720，12 秒，onPrepared 和 onStarted，彩条画面可见，可返回 | 通过 | manual-video-perm.txt、playing.log、sample.png |
| 火星航线 | 锁定、保存、开始，SEEKING 后约 91 秒到站。尝试停止时按钮随到站消失，未将该操作算作停止成功。最终已完成 1 站、跳过 0 | 通过 | marsFlying-ui.json、check-recheck.log、finalSettings-ui.json |
| 重启与拒绝授权 | 终止应用进程、撤销手和眼权限，正常入口冷启 2227 ms。PID 11061，两次弹窗均拒绝，眼追无数据，驾驶舱保留 2 扇舷窗 | 通过 | denied0-start.txt、denied.log、denied-cabin-ui.json、reload.png |
| 同进程恢复 | 仅模拟器用 pm grant 恢复手和眼，PID 11061 不变，手部 SUPPORTED 和 HUD 眼追恢复 | 通过 | denied-permissions.txt、restored-permissions.txt、restored.log |
| 手动校准 | 设置中点击重新校准空间，epoch 11，3 次稳定，522 ms，0 m、0°，applied=false，页面位置正常 | 通过 | manualResult.log、manualResult-ui.json |

## 正式包性能

模拟器单开，平板设置内打开性能监测，使用后已关闭。导出 performance.jsonl，按时间标记聚合每批原始帧间隔，区间边界有约一批的误差。FPS 指应用回调频率。Low 以最慢 1% 或 0.1% 的样本平均间隔取倒数，样本不足留空。每约 5 秒用 dumpsys meminfo 采样一次。各窗口有重叠。前段舷窗编辑、平板切页与宿主辅助包构建或单测有重叠，只作过程记录。火星航线期间多媒体窗口仍在，测量包括场景与窗口的共同开销。冷启后驾驶舱为构建结束后单独采样。

| 区间 | 帧数 | 秒 | 平均 FPS | 1% / 0.1% Low | P95 / P99 ms | 最坏 ms | >50 / >100 ms 次数 | 峰值 PSS MiB |
| --- | ---: | ---: | ---: | --- | --- | ---: | --- | ---: |
| 冷启后驾驶舱稳态 | 3471 | 66.75 | 52.00 | 17.50 / 15.00 | 33.33 / 50 | 66.67 | 15 / 0 | 573.14 |
| 导航和视频列表静置 | 3325 | 65.13 | 51.05 | 17.74 / 14.12 | 33.33 / 50 | 83.33 | 12 / 0 | 674.08 |
| 舷窗编辑 | 1862 | 62.87 | 29.62 | 7.50 / 3.00 | 50 / 100 | 366.67 | 89 / 11 | 611.25 |
| 平板切页 | 3956 | 125.82 | 31.44 | 8.63 / 6.49 | 50 / 100 | 166.67 | 174 / 24 | 554.47 |
| 本地视频 | 650 | 16.18 | 40.16 | 10.50 / — | 50 / 66.67 | 150 | 24 / 2 | 586.72 |
| 火星航点全程 | 1910 | 92.03 | 20.75 | 5.41 / 3.87 | 100 / 150 | 266.67 | 443 / 69 | 641.07 |

正式包两段共 26488 帧，序列缺口为零，采样峰值 PSS 678.32 MiB。最坏间隔 1700 ms 位于第二次启动首批，启动和权限交互单列，不能由此归因 GPU。火星航行的长帧明显集中，尚无同机同场景历史对照可判定版本回退。两个实际运行进程在本次日志内均未见应用崩溃或 ANR。模拟器无法覆盖双眼显示、实际手部追踪、设备发热和真机持续帧率。

## 单测

全量 799 个测试类，7282 项，7281 通过，0 失败，1 个独占机器性能用例默认跳过。选取输入、手势、视线、权限队列、空间坐标等 34 类 291 项全部通过。索引校验通过。证据为 jvm.csv、unit.log、index-final-check.log，首轮结构记录失败保留在 testbuild.log。

## 构建与复现

- 工作区以 fdee50293c9d31cddbb3e596cf3b7ebc9d386e35 为基线，含本地改动。版本 1.0.0，versionCode 12，包名 com.spacetraveler。正式版 ARM64，R8 开启，非 debuggable，诊断入口关闭。使用项目既有密钥，签名方案 v3，16 KB ZIP 对齐通过。1821 个 ZIP 条目，和 0.8.9 对照无缺失资产，8 条产品材质路径均命中。单独保存 mapping。
- 本地交付目录 artifacts/release/v1.0.0-spatial。APK 644449955 字节，SHA-256 为 3E06CF05BBE8C1951809662FB119FC89227BDFF7E72FA3A3589E9C0652472AF3。原始数据保存在 .tmp/release-v1.0.0，复核使用 hashes.csv、release-install.log、assets.log、cert.txt、badging.txt、materials.log、manifest.txt。
- 工作区使用临时 Gradle 初始化脚本隔离输出，仓库镜像和临时插桩均未写入正式源码。可在仓库根运行下列命令复现。签名步骤由本机发布密钥单独完成。

~~~powershell
python -X utf8 tools/asset/verify_bundle.py
.\gradlew.bat -I .tmp/room/mirror.gradle -I .tmp/release-v1.0.0/output.gradle :app:assembleRelease :app:assemblePerf :app:testDebugUnitTest --console=plain
python -X utf8 tools/emulator/verify_material_paths.py artifacts/release/v1.0.0-spatial/AstronomyResearchVessel-v1.0.0-arm64-v8a.apk
~~~

## 辅助包手眼专项

QA100Perf 使用 emulator-5590。仅辅助包预先授予手、眼和空间权限，禁用麦克风权限。perf 变体是 debug 证书、诊断开启、未做 R8 的独立 APK。首次启动 PID 3797 被模拟器 com.bytedance.pico.matrix 请求强停，见 aux-first-exit.txt。系统重新启动应用后在 PID 5775 上验证。首次脚本调用未运行成功，补测单列 input-retry.log、extra.jsonl、direct-pinch.log。合成输入与系统权限、传感器可用性分开判定。

| 输入 | 观察 | 判定 |
| --- | --- | --- |
| 固定模拟眼向，HUD 方位 −28°、仰角 11°，注入 open → pinch → open 两次 | 命中 hud-4 的平板按钮，首次显示，第二次收起。保持捏合期间无额外动作，第二次后累计注入 2、HUD 认领 2 | 通过 |
| 转离目标，方位 0° 再捏合 | HUD 无命中，平板保持收起。识别 3 次捏合、仍然只注入 2 次点击 | 通过 |
| 回到原目标，调试 hud click 两次 | 两次分别显示和收起，申报的 GAZE_PINCH 为调试指令，未覆盖真实平台派发 | 通过 |
| 合成握拳、张掌、手枪指向、确认 | 控制手 RIGHT，张掌后释放，手枪指向与确认各计 1 次。只证明分类和状态更新 | 通过 |
| 自然手势、剑指竖滑和真实射线触发 | 剑指有 JVM 轨迹和互斥测试，模拟器手势指令不含剑指。没有真实骨架和平台捏合动作证据 | 阻塞 |

## 回放覆盖和未通过项

| 范围 | 核验结果 | 限制 |
| --- | --- | --- |
| 签名 Release 模拟器专项 | 上表 13 项中 11 项通过、1 项失败、1 项阻塞 | 视频入口权限失败，真实手部动作阻塞。未在此包复测黑洞现场或覆盖全部诊断脚本 |
| perf 手眼专项 | 上表 5 项中 4 项通过、1 项阻塞 | 注入仅覆盖合成动作和软件消费路径 |
| perf 回放覆盖 | [126 个用例窗口](coverage.csv)，119 个有完整命令记录，7 个需复核 | 119 仅指记录齐全。未复核的功能不能计为成功 |
| perf 状态断言 | [46 条断言](checks.csv)，40 条匹配、6 条待核实 | 诊断脚本返回码 1，详见下文 |
| perf 黑洞静止视角 | 失败，恢复所有更新后仍持续闪烁 | [现场分析](sky-flicker.md)和[同视角对照](sky-compare.html) |
| 真机 | 未测 | 没有连接真实头显。需复核空间锚点相对真实墙面、手眼跟踪、双眼画面、热降频和黑洞长帧 |

- clean 60 个窗口中 56 个有完整记录。E1 点击在回执阶段只完成排队，另有手眼专项结果。H2 删除序号 0 被拒绝，命令要求从 1 开始。I3 星系逼近结束指令超时后排队。W0 早期请求在场景未就绪时返回，随后正常取到飞行状态。未把排队当作执行成功。
- profile 31 个、retest 15 个、control 14 个窗口有完整命令记录。unmodified 无插桩复核完成 U00–U02 记录。为保留用户正在观察的模拟器视角，暂停了会开平板、取物和切换场景的 U03–U05，这三项未测。
- 6 条待核断言包括 S02 两条及 S03 一条，测试已抵达 PGC 1014，当前星系没有火星，航线未进入 SEEKING，未验证运行中锁定和接管。S06 一条期望“聚焦”，实际为“已锁定 星系群 PGC 1014”，随后回读 SELECTED。另两条依赖未运行的 U03。缺口均保留在 checks.csv。
- W2、T28、S12 均有单站完成且未跳过的记录。[插桩性能统计](probe-stats.csv)按前帧工作与下一次回调间隔配对。profile、retest、control 分别读到 23040、17198、2158 条，后两组各有一条未配对。T28 全程 206.4 秒、平均 46.35 次/秒、P95 33.33 ms、最坏 400 ms。S12 全程 211.7 秒、平均 44.72 次/秒、P95 50 ms、最坏 533.33 ms。S08、S09 的最坏间隔分别为 1633.33 和 1600 ms，取物阶段有独立长帧风险。黑洞视角 V05 的 55 个间隔有 27 个超过 100 ms，平均每秒只收到 3.78 次回调。
- 原始命令和日志保存在 .tmp/release-v1.0.0 各批次目录。复核用 tools/perf/qa_frame_stats.py、tools/perf/qa_postconditions.py 和 .agents/skills/release/scripts/audit_replay.py。插桩统计退出码 0，后两项退出码均为 1。上述测试均为本地测试。

**结论**　签名安装包可用于性能测试。原包视频授权问题、辅助包黑洞闪烁、未完整覆盖的交互和真机验证仍未关闭，本轮发布验收未通过。此次星空分析未重新打包或对外上传。
