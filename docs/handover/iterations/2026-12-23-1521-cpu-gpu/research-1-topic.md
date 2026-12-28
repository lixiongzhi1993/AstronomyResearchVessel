# 独立模拟器数据盘复测

- 日期 2026-12-23，对应 T5、B1。
- 独立包升级后原 AVD 中 Android 系统服务循环重启，ADB 离线。模拟器错误日志报告 qcow2_free_clusters failed。停机只读 check 报 34,817 项镜像一致性错误，启动前无检查数据，无法判定起因。

## 1. 问题定义

保留原镜像、原有包及数据，验证是否能独立恢复模拟器，同时完成帧压力复测。禁止对原盘执行修复和清除数据。

## 2. 检索记录

| 来源 | URL | 版本 / 日期 | 许可 | 可借鉴的具体机制 | 是否采纳 |
| --- | --- | --- | --- | --- | --- |
| 本地环境记录 | [便携版](../../../emulator/README.md) | 6.2.1 | 项目文档 | 独立 AVD 根路径、冷启动 | 是 |
| Android | [命令行启动](https://developer.android.com/studio/run/emulator-commandline) | 本轮查阅 | 官方文档 | 数据目录和快照隔离 | 是 |
| QEMU | [离线镜像工具](https://www.qemu.org/docs/master/tools/qemu-img.html) | 本轮查阅 | 官方文档 | check、convert、compare，停机再操作 | 是 |
| OpenStack | [磁盘格式转换](https://docs.openstack.org/image-guide/convert-images.html) | 本轮查阅 | 教程 | 显式源格式和目标格式 | 是 |
| ReactiveCircus | [Android Emulator Runner](https://github.com/ReactiveCircus/android-emulator-runner) | 本轮查阅 | Apache-2.0 | 在独立 AVD 生命周期里启动、测试、退出 | 仅参考，不引入代码 |

检索词为 Android emulator data directory、qemu-img check convert compare、isolated Android emulator runner。

## 3. 候选方案

1. 优先用独立路径导出当前逻辑盘。占用约 8 GiB，要求 compare 逐块一致、check 无错、可启动。镜像结构恢复不能证明 Android 内部文件无损。
2. 新建独立 AVD，仅使用 SDK 系统镜像和配置。需要重新安装授权的测试包，无法验证原盘数据。验收为临时环境可启动、调试通道正常、停船收敛。

## 4. 第一性原理裁决

任务是验证帧时间，不要求修复用户存档。P1 保护原始数据，P2 完成隔离冷启动。不得复制用户私有内容进入仓库或报告。

## 5. 结论与验收判据

优先 1，若系统服务不稳定则 2。独立路径 .tmp-shots/sky-avd-recovered 在首次启动前通过 check 和 compare，输出 Images are identical。复测结论见变更记录。

## 6. 未采纳与风险

不对原盘原地修复，不清除 userdata。导出的是当前逻辑盘，未转移历史快照。设备端运行状态和应用数据必须分别验证。

## 7. 隔离结果

首次转换的临时 AVD 在启动前通过比较。冷启动后，模拟器重建了用户盘文件，未列出原应用。该环境只用于测试新装的独立调试包，与用户的原 AVD 分开。再次离线导出到独立目录 .tmp-shots/sky-avd-copy，保留相对 backing file 及配套镜像。该副本只用于离线保存，未启动。检查输出为 No errors were found on the image，比较输出为 Images are identical。两项检查均不验证应用内存档完整性。

在独立的临时目录启动上述保存件的另一个副本，确认底盘相对路径正确后，仍出现连续三次 surfaceflinger 重启和 ADB 离线。已停机，释放测试复制件的四个临时镜像文件。未更改保存件。原盘历史快照 default_boot 的 userdata、cache 和 encryptionkey 时间均为 2026-12-08 19:22:40。将三者分别导出至另一独立 AVD，未对原盘回滚。每个导出镜像的结构检查都通过。冷启动后 sys.boot_completed=1，包管理器可识别 com.spacetraveler。未启动原应用或读取存档。退出后用户盘检查仍通过。此副本位于 .tmp-shots/sky-avd-dec08，含本地启动说明 README.md。不要据此判断较新存档可用。所有模拟器均已关闭。

模拟器的退出日志包含自身状态日志上传成功的回调，没有独立验证服务端接收内容。没有把模拟器数据盘或私有文件放进版本库。
