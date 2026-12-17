# 全功能回归用例 · 2026-12-17

本版按 [功能清单](../emulator-1215/features.md) 覆盖 A–N、P，执行脚本见 [60 组指令](cases.txt) 与 [逐帧实验](profile.txt)。历史指令只作输入，判定按本页与[需求裁定](../../requirements/notes-2026-12-17.md)。仅对独立测试模拟器执行，涉及测试存档、免费商品与重启。先跑原版 debug，再用同源码独立插桩构建做性能实验。启动页单独正常启动，进舱场景用 OPEN_STAGE。

| 组 | 通过条件与边界 |
|---|---|
| A、B | 非演示 READY、有墙，新档前窗，重扫监听不增长。演示不写盘，真实窗移动、换墙、删除、撤销后核对列表。 |
| C、D | 平板切页、语言字号、画质可回读。驾驶三件套须已放出才测抓移，核对驾驶页与定位页，刹停查实际速度。 |
| E、F | HUD 显隐、输入源与锚点有回执。倍率 1–3000 单调且封顶，镜筒、目镜、锁定看目标回读。输入注入不替代真机。 |
| G | 选 cmb 再展开，缩放、平移、搜索可回读。重复确认同一末站后仍为一站。另验具体天体坐标变化。旧沙盘未挂载单列。 |
| H、R、W | 草稿增删序号从 1 开始，运行中拒绝改当前站。每次确认 SEEKING 后分别摇杆、平板轴、抓杆、全停、推杆接管。推杆查飞控实际杆位。跨团需锁定、真实推进、到达、跳过数与清空证据，单纯退出不算抵达。跳站不重试，正常结束即清空。 |
| I | 注视与分级、近行星、卫星、星系进出、天球回退、越界、黑洞读状态与日志。演示和实飞分记。 |
| J、K | 接近可取消。等 DOCKED、锁存、5 m 再操作。停靠时不能跃迁，egress 明确拒绝，起飞最终脱离锁存。不执行关闭的地表世界测试。 |
| L、M | 免费商城限购与消耗，召唤、唤醒词和饥饿读数。地球预置唱片用实际 ID，读播放进度。媒体窗口与接管页分开，未播视频不能算播放通过。 |
| N、P | 重启保留语言与航线。当前测试配置不考核旧船位与布置恢复。核对资源、切片与模块开关。BUG-0398 留到下一版做失败注入。 |

每行用竖线分隔编号、目的、命令。数字为等待秒数。restart 重启进舱，dock 每 2 秒查询最多 38 次，初版 finish 每 5 秒查询最多 38 次，S 复测起延至 125 次。超时、仅已排队、缺前置条件均需另查日志或补测。HTTP 200 不自动算通过。

帧率沿用 50 FPS 门槛。用主舞台相邻 withFrameNanos 间隔，超过 20 ms 记低帧，另报超过 50 / 100 ms。平均 FPS 取总帧数除以总秒数，1% Low 取最慢向上取整 1% 间隔均值的倒数，P95/P99 按最近秩。低于 100 帧不报 1% Low。切换与稳态分列，启动、截图和未标记区间不并入稳态。间隔与前一回调耗时对齐，切片可能嵌套，不能相加。模拟器结果不能换算头显呈现帧率。


## 复跑与修订

[结果](report.md) · [关键断言](checks.csv)。原始 [首轮](cases.txt)、[性能](profile.txt)、[补测](retest.txt)、[开关对照](control.txt)、[原版复验](unmodified.txt) 按实际输入留档。下一轮沿用 S/U 补测作为下列项目的通过依据。

- 普通启动核对版权、星空与进入按钮。独立模拟器内安装 debug，再用 OPEN_STAGE 启动到 READY 后执行首轮。需要真实空白测试状态，避免复用玩家偏好、收藏与购买记录。每批写入独立新目录。
- H2 的序号 0 只能验证非法输入，当前站用 S02 的 1。D2、R5 需要 S01 先放出 cockpit_gear。S04 用 star_map 放出星图，等待展开结束再测滑块。G8 的 4 秒不足时用 S06 核对完成状态，不能把正在搜索算通过。
- L1 的中文名称用于验证非法收藏键，S08 用 planet:2。U03 先显示平板，再取花并等加载。S09 用天体键选唱片是错误输入，V12 用 music bodies 返回的唱片 ID。手动上轨后再验进度。若新档 ID 不同，按回读结果替换参数。
- J13 仅验证爬升，完整起飞以 S10 最后 IDLE 与 100 m 判定。S11 要求先拿到实际档位，再锁定目标并回读草稿。T29 名称为预期，T28 结束时尚在跃迁，因此 T29 按航行判。W2、T28 的原始提前停止记录保留。
- 60 个性能窗口为 T00–30、S00–14、V00–13。统计仅取进程内连续序号、帧时间差一致且两端在同一标记区间的样本。首尾未刷出的批次、重启空档和跨界间隔未计。逐帧包只在帧体 ≥12 ms 时记录 ≥2.5 ms 的切片。dominantSlices 仅在慢间隔且前帧帧体超预算时统计，剔除部分父层，最大项超过帧体四分之一才归入该项，否则记 mixed。该列仅供定位。
- 执行命令前确认只读测试模拟器已启动。先构建正常包及两份 Spatial bundle。工具使用 ADB 转发至 18766。运行后用 adb -s emulator-5554 forward --remove tcp:18766 清理本次转发。不要在日用真机上运行这些脚本。

```powershell
$adb = 'E:/AndroidDev/sdk/platform-tools/adb.exe'
$q = 'docs/testing/emulator-1217'
$w = '.tmp-qa-replay'
.\gradlew.bat :app:testDebugUnitTest --rerun :app:assembleDebug
# 原版已安装并进入舱内
python tools/perf/qa_replay.py $q/cases.txt $w/clean --serial emulator-5554 --adb $adb
python tools/perf/qa_frame_probe.py $w/probe
.\gradlew.bat -I $w/probe/instrument.gradle :app:assembleDebug -x :editor-asset:spatial_pack_task -x :ladder-asset:spatial_pack_task --offline
& $adb -s emulator-5554 install -r $w/probe/build/outputs/apk/debug/app-debug.apk
foreach ($name in 'profile','retest','control') {
    python tools/perf/qa_replay.py "$q/$name.txt" "$w/$name" --serial emulator-5554 --adb $adb
}
& $adb -s emulator-5554 install -r app/build/outputs/apk/debug/app-debug.apk
python tools/perf/qa_replay.py $q/unmodified.txt $w/unmodified --serial emulator-5554 --adb $adb
python tools/perf/qa_frame_stats.py $w/stats $w/profile $w/retest $w/control
python -X utf8 tools/perf/qa_postconditions.py $w/clean $w/retest $w/unmodified > $w/checks.csv
```

诊断另存 adb logcat -b events 中的 am_anr、dumpsys activity lastanr 与 lastanr-traces。系统级 atrace 与独立 JVM 性能粗筛另行执行，不与稳态对照并跑。原始工作区目录为 .tmp-qa1217。
