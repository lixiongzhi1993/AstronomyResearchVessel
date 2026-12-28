# v1.0.3 辅助构建的 DEX 校验故障

## 首次失败

2026-12-27，独立 Arv103Lessons（emulator-5640，PICO 6.2.1，眼手模式）。每次安装后均从设备读取 base.apk 的 SHA-256。在正常开场页进入座舱。两次均由 Android 系统记录主进程 APP CRASH(EXCEPTION)，尚未进入回放窗口。

| 构建 | SHA-256 | 首次进程 | 结果 |
| --- | --- | ---: | --- |
| 原始 Perf | ed5203b66aad29b8772a2849c276aeeaa2a12bd72d821c274851ec7f57827ae3 | 5017 | 失败，09:23:30 |
| 原始 Probe | e591ecd325bcc5e6647abd85f8e6442cfd9f77630d3d60755e65c92d01340453 | 6450 | 失败，09:26:49 |

[原始调用栈](../../../artifacts/release-103-1227/qa/d8/baseline-errors.txt) · [第一次退出](../../../artifacts/release-103-1227/lessons/perf/first-exit.txt) · [第二次退出](../../../artifacts/release-103-1227/lessons/perf/initialProbe-exit.txt) · [两个原始辅助包差异](../../../artifacts/release-103-1227/qa/verification.json)

两次均为 MoonModel.resolve 的 Java VerifyError，首帧初始化太阳系时从 SolarSystem.build 第 87 行进入。Perf 与 Probe 的 classes3.dex 不同，校验拒绝位置相同。原始辅助包大小相同，二者在包内的差异仅为 classes3.dex 与两项 ART 基线描述。探针代码只加在 UniverseStage.kt。正式签名包走 R8 路径，未见这项错误。正式包浏览器子进程崩溃为[另一个问题](findings.md)。

## 单变量核查

1. AGP 8.13.2 附带 D8 8.13.19。默认辅助构建的 [MoonModel 反汇编](../../../artifacts/release-103-1227/qa/d8/original.txt)中，0x30c 将一个 Double 写入 v10 和 v11。0x30d 将另一个 Double 写入 v9 和 v10。0x30f 又尝试将 v10 当作前一个 Double 的起始寄存器，此时它已是第二个 Double 的高位。与运行时错误中的 copy-cat2 及 High Half 一致。
2. 单独切换本地 Android Build Tools 37.0.0 的 D8 9.2.4-dev，保留原始 Kotlin class 的哈希。编译成功，但[生成指令](../../../artifacts/release-103-1227/qa/d8/testMoon.txt)在 0x2f5 至 0x2f8 仍保留同类覆盖。该比较版不用于测试。
3. 保留原 D8 8.13.19 和语言转换，仅在隔离输出中对同一个 MoonModel.class 使用保留调试信息的 D8 编译方式，再由 Gradle 正常合并、包装和签名。无改写 Kotlin、关闭运行时校验或更改 APK 调试标志的操作。该方法只为继续诊断，本项目默认辅助包的启动问题仍需另行修复。

## 复验方法

从项目根目录运行。使用空的本地证据目录，分别运行两个构建。只对辅助包使用[隔离构建脚本](auxiliary.gradle)。留存默认输出与单类编译输出，在安装前核验签名、清单、DEX 入口、资源、证书、对齐和 APK 哈希。复用同一套测试用例时，以逐项记录中的实际哈希为准。

```powershell
$run = Join-Path (Get-Location) 'artifacts/release-103-recheck'
$testInit = 'docs/testing/release-103-1227/auxiliary.gradle'
& $gradle --offline --no-build-cache --no-parallel '-Pkotlin.incremental=false' --max-workers=3 --console=plain "-Darv.qa.dir=$run" '-Darv.qa.kind=perf' -I $testInit :app:assemblePerf
python tools/perf/qa_frame_probe.py "$run/probe-mirror"
& $gradle --offline --no-build-cache --no-parallel '-Pkotlin.incremental=false' --max-workers=3 --console=plain "-Darv.qa.dir=$run" '-Darv.qa.kind=probe' -I $testInit :app:assemblePerf
```

原始启动故障在此单列。它们发生在 316 项预定用例之外，不用后续结果冲销。签名原包不使用该脚本。

## 后续默认编译复验

在独立隔离目录中，原始 Kotlin class 和隔离目录 class 的 SHA-256 同为 71da41b248c75555ffe4eb83a304fce67e9008b138a05553668d378dc4bd940b。临时单类方式的 [Perf](../../../artifacts/release-103-1227/lessons/perf/recovery-hash.txt) 可正常进入座舱，实际哈希为 7ff6800817c563b216f5944852dfd3194f180b2fbf7f0e581b6100ae2f91a755。完成原候选的 27 项专项。默认 Probe 的失败另存，原候选未继续制作单类替代 Probe。

用户追加跃迁修复后，拆分 MoonModel 中轨道求解与表面组装，保持推断顺序和随机抽样。分别以[原 class](../../../artifacts/release-103-1227/coord/release-103-1227-moons.txt)和[新 class](../../../artifacts/release-103-1227/coord/warp-check-103-moons.txt)计算太阳系及 2,048 个种子，1,976 条卫星记录的内容摘要一致。[默认 Perf 编译](../../../artifacts/release-103-1227/coord/visual01.log)的[安装哈希](../../../artifacts/release-103-1227/lessons/perf/visual01-hash.txt)为 61202cb8d140eee76fd127b10ec19357cbefc2ca4b250a8ea42ded0ddad31422。未使用单类替代，[进舱并成功读回](../../../artifacts/release-103-1227/lessons/perf/visual01Start.out)。为后续新候选保留默认工具链。
