# BUG-0419 · 移动并转向时驾驶组件突然出现在眼前

2026-12-20 已修复误触发路径。JVM 回归与独立模拟器的校准、召回测试通过，真实头显上的移动和长按 Home 待验。

## 现象和原因

玩家放好飞控台、油门和摇杆，边走边转向时，三件设备有时会突然移至视线前方。

原先相邻头姿在 150 ms 以内移动超过 20 cm 或转动约 20° 就发出带召回标记的校准请求。一次较慢的帧间隔也可能覆盖这段运动。即使随后确认房间完全没变，这个标记仍会让飞控按当前头姿重新摆放，并重新显示先前收起的设备。校准超时和恢复时还可能重复消费召回请求。

## 修复

- [RoomCalibration](../../app/src/main/java/com/spacetraveler/room/RoomCalibration.kt) 将头姿跳变限制为提前进行空闲定位复核。正常行走、转头和组合运动不取消抓取，也不重启正在进行的三次确认。
- [RoomCalibrationSession](../../app/src/main/java/com/spacetraveler/tablet/RoomCalibrationSession.kt) 用物理锚点或房间结构计算固定房间相对 Stage 的变化，同时校验房间根和这份独立参考。首次成功定位建立基线。普通漂移可以修正房间，重戴、恢复前台和恢复追踪不会单独召回驾驶组件。
- 自动识别采用[回正判据](../architecture/ADR-0035-room-calibration.md#3-自动和手动校准)。连续三个稳定样本相对上次提交的房间参考都超过 20 cm 或 20° 时，校准成功后召回一次。调试命令 `recenter` 显式模拟回正。过期结果、超时及暂停不补发上轮召回。

## 验证

| 范围 | 结果 |
| --- | --- |
| [RoomCalibrationTest](../../app/src/test/java/com/spacetraveler/room/RoomCalibrationTest.kt) 与 [StableRoomTest](../../app/src/test/java/com/spacetraveler/room/StableRoomTest.kt) | 27 项通过。包含连续 100 组移动与转向、采样过程中转身、单次异常、普通漂移、内容坐标补偿、已确认的平移与旋转重置、超时后重试。 |
| Perf 模拟器 | 飞船标定模型放到 (0.54, 1.35, −1.03) m，手动校准后位置不变。执行一次调试回正后移到 (0.00, 1.65, −0.756) m，等待三秒未再召回。前台恢复和初次定位均未召回。 |
| Debug 模拟器 | [回归脚本](../../tools/emulator/room_calibration_smoke.py) 执行一次手动校准和十次主动回正。日志有 11 次稳定确认、10 次召回。舷窗、平板、星图、唱片机、栖杆的读数及四份存档摘要均稳定。 |
| 全量检查 | Perf、Debug 构建通过。7,308 项单测通过，1 项按配置跳过。 |

本机证据在 `.tmp/approach1220/` 的 `motion-perf-cal.log`、`motion-debug-cal.txt`、`motion-smoke.log`。本轮 Perf 包 SHA-256 为 `effbf5cb54d603a84857c8c7704f9e759df8ceb7cb365a05aeb2810b3dcc1fc7`。同目录早期的星系复测记录对应当时的测试包。

## 真机复测

在地面选固定参照，分别在三件套展开、收起、抓握期间边走边转，检查设备没有瞬移或意外展开。随后从新位置长按 Home，确认只按保存的相对位姿恢复一次，检查窗墙对齐。再做小幅回正和短暂摘戴，核对 `[ROOM-CAL]` 的 `stable=3`、`recall` 与实际召回次数。

当前依据参考坐标的变化推断系统回正。若系统回正产生的变化未超过阈值，可能只校正房间而不召回。若追踪系统把一次较大的重新定位持续报告成参考坐标突变，也可能触发召回。
