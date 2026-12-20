# v1.0.0 候选包与复验方法

[正式安装包](../../../artifacts/release/v1.0.0-warp3/AstronomyResearchVessel-v1.0.0-arm64-v8a.apk) · [R8 映射](../../../artifacts/release/v1.0.0-warp3/AstronomyResearchVessel-v1.0.0-mapping.txt) · [校验清单](hashes.csv) · [证据目录](../../../artifacts/release/v1.0.0-warp3/evidence/index.csv)

包为 com.spacetraveler，versionName 1.0.0，versionCode 12，minSdk 和 targetSdk 均为 35，arm64-v8a，R8 混淆，APK V3，未开启调试。体积 644,466,339 字节。正式包不含辅助指令服务。相同版本的旧包需要依据摘要区分。未上传、送审或覆盖线上版本。

| 对象 | SHA-256 |
| --- | --- |
| 最终 Release | `4b2aec0314d383820a03459daa72c79ca52a721bb09b1d6dd5354756db998ad6` |
| 最终 R8 mapping | `0b59af58992609efd33c4a84edd1e8cf47a319ffe6cf1689e1d49cf34dbff19e` |
| 签名证书 | `fde22218080bdca7bc5b3acb80ea6b8569ed0189c97316f924e1b3969bcaa4c4` |
| 同源码 Perf，允许测试命令 | `100a827fee6c0c5878dd3c54529aec1f3ee725412ae2c2a471217786892fe466` |
| 中间包，整机重启后丢失贴墙关系，已替换 | `72b1766f804ee89cd03f8914ec2c51506504114685ac97dfc158cd7e1f95ba32` |
| 首轮候选，三块模拟房间复位失败，已替换 | `55ca24b9ca4d4cea3b130d22ac0b2b714b1a01dc100c1b0e18616e1b6cf68e87` |

## 构建与证据

磁盘清理之后部分 Gradle transforms 元数据和命令行工具已不在原位置。保留原缓存，改用项目临时 Gradle 用户目录，恢复依赖并使用原有 Gradle 8.13 和 JBR。在工作区内临时安装 PICO CLI 1.0.0 用于系统弹窗和面板语义操作。构建命令如下。

```powershell
$env:JAVA_HOME = "E:/AndroidDev/android-studio/jbr"
$env:ANDROID_HOME = "E:/AndroidDev/sdk"
$env:GRADLE_USER_HOME = "$PWD/.tmp/warp-gradle"
$gradle = "E:/AndroidDev/gradle-home/wrapper/dists/gradle-8.13-bin/5xuhj0ry160q40clulazy9h7d/gradle-8.13/bin/gradle.bat"
& $gradle -I .tmp/room/mirror.gradle -I .tmp/release-lens100/output.gradle --console=plain :app:testDebugUnitTest :app:assembleRelease --continue
& $gradle -I .tmp/room/mirror.gradle -I .tmp/release-lens100/output.gradle --console=plain :app:assemblePerf
python tools/asset/verify_bundle.py
python tools/index/build_index.py --check
```

本机临时 init 脚本分别选择 Maven Central 镜像与隔离构建目录。使用项目原有签名身份，通过 Android Build Tools 36.0.0 的 apksigner、aapt 和 zipalign 复查最终文件。校验覆盖 16 KB 对齐、1,821 个 ZIP 条目、1,196 个主资产文件、22 个已索引材质的 8 条产品路径。较此前 lens 版增加 32,768 字节。未丢失资源，包内保留 GeckoView 原生库。APK 覆盖安装后使用 pm path 和 sha256sum 校验设备 base.apk。

[单测明细](jvm.csv) 含 802 个套件。7,299 项中 7,298 通过，0 失败，0 错误，1 项按配置跳过。跳过项是 SurfaceViewPreviewTest 的单帧光栅化性能测试。手眼和空间相关筛选共 293 项全部通过。编译与签名验证日志在证据的 build 子目录下。测试运行机为 PICO 空间模拟器 6.2.1.0，Android 16 API 36，x86_64 上翻译 ARM64，ANGLE，5,120 MiB 内存。测得的帧率和系统启动时间只反映本机模拟条件。

## 复验方法

1. 在全新数据盘用 MAIN 和 LAUNCHER 启动正式包，不预授手眼权限。逐个确认系统弹窗和 HUD 日志。在测试机撤销两项权限后重启，系统弹窗拒绝，回到驾驶舱后再恢复授权。逐进程比对眼动数据。
2. 在设置中开启性能监测，完成首页静置、37 cm 四边形离墙窗、平板切页、权限与视频、火星一站航线、进程重启与校准。导出逐帧记录和内存采样。关闭监测后重启模拟器，保留原始用户数据，禁用快照，再查同一包与两扇窗。
3. 使用隔离的 Perf 包执行 tools/perf/qa_replay.py 和 qa_postconditions.py。逐一核对预期回读。单个命令收到 HTTP 200 或已排队响应，不能据此算通过。首次跨团航线曾在星表装载前选中错误目标，后续增加等待并用 PGC 1014 和终点捕获日志确认。演示房间用于观察特效。定位验证使用 SDK 扫描。初版回归清单中 F1 至 F3 属于已停用的望远镜调试接口。保留原始记录，将三项从本版业务统计排除。更新后的断言直接检查舱内 HUD 和星图搜索选中的目标。
4. 正式包用 performance.jsonl 的引擎帧间隔计算。1% Low 为最慢 1% 帧耗均值的倒数，0.1% 同理。子区间按时间标记切分，存在交叠，不能重复求和。辅助探针和正式包数据分别保留。截图只用作画面证据。

## 设备和回读复核

| 模拟器 | 序列号 | 包 | 证据子目录 |
| --- | --- | --- | --- |
| QA100Stable | emulator-5592 | 正式首装、进程重启、整机重启、再次授权、单机帧耗 | release、hand、solo |
| QA100Final | emulator-5588 | 保留原故障存档升级正式包、跨团航线 | upgrade |
| QA100Assist | emulator-5594 | Perf 辅助验证 | aux |

三台均为本机隔离的 PICO 模拟器。正式包复验均从系统入口启动。辅助测试用内部命令，不能直接用于正式包。下面的检查仅从证据读取数据。

```powershell
$evidence = "artifacts/release/v1.0.0-warp3/evidence"
python -X utf8 tools/perf/qa_postconditions.py "$evidence/aux/clean" "$evidence/aux/retest" "$evidence/aux/unmodified" "$evidence/aux/supplement"
Import-Csv "$evidence/aux/warp-speed.csv" | Format-Table
Import-Csv "$evidence/solo/solo-stats.csv" | Format-Table label,frames,seconds,avg_fps,low_1,p99_ms,worst_ms
```

首次尝试单机补测时 ADB 重连，脚本未拿到设备哈希即退出。连接恢复后核验成功。随后一次在关闭监测之后取文件，设备已清除该日志。最后按开启监测、标记起止、导出日志、关闭监测的顺序重新执行。仅使用最后一轮已导出的数据。
