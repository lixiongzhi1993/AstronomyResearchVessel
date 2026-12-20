# 2026-12-19 空间校准验证

后续完成[跨进程重启与窗框像素对照](restart-validation.md)，以复测报告的 APK 哈希和测试总数为准。

项目 SpaceTraveler。当天 Windows 工作树包含先前的正方形舷窗等未提交修改，原样保留。测试范围、几何约定与真机验收步骤见 [ADR-0035](../../../architecture/ADR-0035-room-calibration.md)。

## 构建和 JVM

- 执行 `.\gradlew.bat -I .tmp/room/mirror.gradle --console=plain :app:assembleDebug :app:testDebugUnitTest --continue`。本机访问 Maven Central 主域名失败，临时 init 脚本仅把该仓库指向 repo1.maven.org/maven2，未改项目依赖版本或厂商 SDK。常规环境无需 `-I`。
- 最终执行 BUILD SUCCESSFUL，799 个测试类，7,279 项，7,278 通过，0 失败，0 异常。SurfaceViewPreviewTest 的一项独占机器地形性能粗筛默认跳过。首轮命中的组合根预算检查已通过清理冗余依赖、收紧导入上限解决。
- RoomCalibrationTest 的 8 项覆盖纯平移、30°/90°/180°/−90°/±181°/360°、平移 (1.2, −0.17, −0.82) m 加俯仰 4°、偏航 67°、滚转 −3°，非单位 SDK 偏置、系统自行抵消、100 次复核，玩家移动 2 m 且转 90°、射线和重建挖孔、地面、失效数值、q/−q、来源切换、旧版本和超时、零位姿有效标记、3 对 1 与 2 对 2 投票、飞控刚调整就收起。纯刚体误差界为 0.1 mm / 0.05°。StoreDeployAnchorTest 和 DebugCommandParserTest 还覆盖两侧落位及指令分流。
- Debug APK 位于 `app/build/outputs/apk/debug/app-debug.apk`，887,195,747 字节。Windows 构建产物和模拟器安装的 base.apk 均为 SHA-256 `27ddeb562b820a76f2f8dd69096858835e8e8936bb6b9ab3eb03c548533ac164`。

## PICO 模拟器

开发机未连接物理头显。使用只读临时 AVD emulator-5588，PICO Emulator 6.2.1.0，Android 16，swan_x86_64。测试用应用数据独立于用户真机。以下记录区分旧轮次调试与最终 APK。

| 场景 | 观察 |
| --- | --- |
| 首次进入和覆盖安装冷启 | 最初创建物理 WorldAnchor，后续安装保留应用数据并加载原 UUID。最终包冷启三次确认，未重复创建。布局与物理参考四份文件与最初放置完成后一致，蜂鸟模型就绪后恢复栖位 |
| 舷窗与遮挡 | 最终包 READY，25 面可用墙，1 扇真窗，48/48 深度遮挡分块，1 处开口，重建 9 块、挖除 4030 个三角形。此次启动挖孔总耗时约 2.53 s，含异步等待，不代表帧耗时 |
| 强制异步重叠 | 调试轮次中先发 room retry，125 ms 后发 recenter。epoch 7 拒绝了 epoch 6 的锚点和扫描，随后 READY 和 48/48 遮挡。最终包也有明确 discard scan 和 discard anchor read 日志 |
| 手动 | 打开平板设置。调试轮次连续两次 room calibrate 只生成一次请求。最终包手动路径 656 ms，稳定三次，applied=false，未重摆飞船。经调试命令触发同一流程，未实测指尖点按 |
| 自动回归 | 最终包执行 `python tools/emulator/room_calibration_smoke.py --serial emulator-5588 --repeat 10` 通过。一次手动和十次召回，五种固定物的诊断读数、星图位置存档、舷窗与平板布局、固定位姿和原参考四份文件摘要均稳定。平板和窗用应用内读数，星图同时检查球壳显示。飞船模型眼前 0.50 m |
| 快速商城取出 | 先主动收起两件，隐藏并立即显示平板，连发取出。唱片机中心与栖杆基部均高 1.57 m，栖位高 1.635 m。沿平板横轴偏移分别 −0.60 m 与 +0.46 m。主动取放后两件存档 Y 与此前相差小于 0.001 mm，其余参考和舷窗文件未变 |
| 休眠恢复 | 调试轮次曾暂停约 37 s，恢复前台后 860 ms 确认，四份档案摘要不变。最终包经历暂停、恢复、再暂停、再恢复。系统两次恢复回调相隔约 10 s，最后一次恢复后 691 ms 三次确认完成，召回控制组件，房间再次 READY |

## 验证边界

模拟器轮询偶见单次 reference unavailable，随后的有效查询恢复。观察到 3/3 分块匹配，最终提交源为 WorldAnchor。模拟器该次原点变化量为零。调试指令不会真正改动系统坐标系。无真机光学追踪、长按 Home、摘戴、权限拒绝后恢复、真实跨房间、空间锚点永久丢失、实际射线及播放连续性实测。没有把模拟器误差或合成精度作为设备精度。
