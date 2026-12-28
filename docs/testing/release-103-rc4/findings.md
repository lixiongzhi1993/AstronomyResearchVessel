# v1.0.3（15）需要注意的问题

[总报告](report.md) · [操作与证据](cases.csv) · [性能图表](compare.html#timing) · [辅助包复核](diagnostic.md)

## 原包的六轮监测

三轮有宿主屏保，单独保留。无屏保的 F4、F5、F6 均到达 PGC 1014。按事前口径，跨团三项均未达标。平均回调中位数 25.31 Hz，1% Low 2.98 Hz，每 210 秒超过 100 毫秒 44.29 次。三轮各有 18、54、30 次显示为约半秒或更长的间隔。按[航程记录](performance.md)核对，三轮共 102 次均出现在进入目标星系之后。其中按原始纳秒严格达到 500 毫秒的次数分别为 18、54、28。双窗静置仅 F5 维持默认正视，F4 和 F6 方向固定但偏斜，静置样本不足。按用户要求停止扩展测试。

## 跨团到站前集中出现约半秒的回调间隔

签名包从木卫一飞越后接续 PGC 1014，终点为首个星系的第 5 个行星系（g0/s4）。启航到首次停靠 273.826 秒，清空航线时为 273.905 秒。完成 1/1，跳过 0。**该段没有观测到宿主屏保，平均回调 28.53 Hz，超过 100 毫秒 174 次。** 停靠后可返航。这一段的起点和舷窗条件与固定性能对照不同，单独报告。

- 其中 166 次按毫秒保留三位小数后达到 500.000 毫秒，原始纳秒严格比较时有 88 次达到 500 毫秒，另有 78 次为 499,999,980 纳秒。最久 550 毫秒。[逐次间隔](../../../artifacts/release-103-rc4/gate/phase-intervals.csv)保留原值。
- 启航后 114.066 秒进入目标星系，116.617 秒首次出现约半秒的间隔。166 次都发生在进入星系之后，只有 15 次落在换天空贴图前后各 1 秒内。对应前一帧回调体耗时中位数 1.941 毫秒。[阶段记录](../../../artifacts/release-103-rc4/gate/phase-analysis.csv)与[事件](../../../artifacts/release-103-rc4/gate/phase-events.txt)可交叉定位。
- 同源逐帧包 T28、S12 分别出现 176 和 250 次约半秒或更长的间隔，进入目标星系后分别占 176 和 248 次。前一回调体中位数分别为 2.729 和 2.848 毫秒。回调外等待中位数分别为 515.681 和 525.636 毫秒。返航 V15 仅有一次，系内 V16 和谷神星 C05 均未出现。[诊断航段](../../../artifacts/release-103-rc4/probe/analysis/flight-phases.csv)按各窗口标记收尾，交互图按首次停靠截断。
- 如继续定位，优先在进入目标星系后的阶段同时采集渲染提交、图形队列、线程调度和资源上传。现有时间关系不足以确认某一项为根因。屏保会影响模拟器，单凭屏保也无法解释无屏保的这次飞行。没有为提高分数调整画质。

## 视线与舷窗

- 固定视角对齐后，两张直飞画面的 59 对匹配亮点跨帧中位位移为 0 像素。短亮点与长星尘仍有约 5° 至 6° 的中位方向差。该结果只覆盖星场可辨的两帧。换层闪光、移动视点后的视差以及头显双眼观感需分别检查。[姿态审查](../../review/2026-12-27-coordinate-space-audit.md)
- 玩家在模拟器中移动位置会改变窗外可视范围。保留原始眼位和视线。首轮固定场景 F1 的静置与飞行期间方向始终为 +X，F2、F3 均为 −Z。F1 与规定机位不一致，无法据此认定飞船转向。[输入覆盖](../../../artifacts/release-103-rc4/gate/input-coverage.csv)
- 太阳系和另 24 个系统的可比较相邻轨道家族均有净距。真实天空里的行星和卫星依照空间位置投影，斜看时仍可重叠。图示使用独立的比例，只影响展示与选择位置。[轨道复核](orbits.html)

## 操作与诊断限制

- 模拟长握 20.9 秒期间曾断握约 193 毫秒，长捏收起星图也曾重新进入预览。远距离的星图重置只验证了手柄。模拟手可检查注视、捏合和抓放逻辑，无法量化实际佩戴的抖动与误触。[手眼交互](hand-eye.md)
- 普通入口仍缺真实语音识别条件。提供文字问句后识别目标与课程、蜂鸟执行指令均可独立验证，真人呼叫、打断和落手仍待设备验证。
- PS6 在 5 米地板停靠后首个状态读数为 5.006 米，后续多次为 5.000 米。S10 首次曾出现 5.089 米，事件和状态读数的刷新时点不同。无持续下沉证据。[复核细节](diagnostic.md)
- 多媒体浏览器按指定范围停止深入测试。22 条保留为未测。设备实测、语音识别、固定性能对照与辅助包各自列出，逐项见[测试范围](scope.md)和[性能记录](performance.md)。

## H4 的诊断档位组合

判为 **同源 Perf 失败 1 项**。强制使用恒星际跃迁档，时间线还在空闲相位。此时按调试指令越过银河系边界，立刻全停。速度归零后档位仍为 `JUMP_STELLAR`，杆位 0.03。84.5 秒内的 45 次查询都找不到银河系，目标数为 8,010。切回亚光速，目标数恢复到 8,012，银河系可查可锁。[连续回读](../../../artifacts/release-103-rc4/perf/bTier-points.jsonl)和[事件](../../../artifacts/release-103-rc4/perf/boundary-steps.log)可核对。

- [保存逻辑](../../../app/src/main/java/com/spacetraveler/tablet/PortholeEditorHost.kt#L25798)在跃迁档或跃迁途中会跳过写盘。这条路径会提前返回，本次没有执行后面的返航目标刷新。保留旧档可防止把跃迁中间位置写成永久坐标。
- [全停逻辑](../../../app/src/main/java/com/spacetraveler/flight/FlightSession.kt#L1283)在实际退出跃迁或处于超巡时切到亚光速。这里强制档位与实际相位分离。跃迁档 0.03 对应零速度，手动降档要求[杆位严格低于 0.03](../../../app/src/main/java/com/spacetraveler/drive/ThrottleTier.kt#L407)。同样条件下持续把杆拉到底，退到超巡时立即恢复返航目标，再过约一秒退到亚光速。[拉杆记录](../../../artifacts/release-103-rc4/perf/bPull-points.jsonl)
- [正常航线对照](../../../artifacts/release-103-rc4/perf/bNormal-points.jsonl)只通过诊断指令准备银河系外起点。锁定银河系后让自动驾驶自行转向 180°、升档、充能、进入跃迁，全停时正常退出，四次复查均为零速，目标仍可查询，草稿保留。[状态切换](../../../artifacts/release-103-rc4/perf/boundary-normal-pull.log)记录了实际的 TRANSIT → IDLE。没有在正式包常规玩法中确认该故障。后续若修改，可将返航目标刷新与保存条件分开检查，同时保留旧档保护。

补充的[返航对照](../../../artifacts/release-103-rc4/perf/bVisual-points.jsonl)同样从实际航线进入恒星际跃迁。全停后四次均可检索。再次[强制档位并回拉推杆](../../../artifacts/release-103-rc4/perf/bVisPull-points.jsonl)时，状态和检索为相邻命令，过渡中的一次读数先返回 JUMP_STELLAR、紧接着查询已命中，下一次状态为 SUPERCRUISE。无法由这组异步查询指定精确恢复帧。

## I6 的伴星距离

**同源 Perf 的调试查询失败。** 锁定后的玩家窗面读数和实际方向正常。本轮将这项交叉核对记在 I6。没有用辅助包的结论替代签名包结果。

| 目标 | 窗面距离 | 调试查询距离 | 旋转生效后与窗外法线夹角 |
| --- | ---: | ---: | ---: |
| [BH-Test B 中子星](../../../artifacts/release-103-rc4/perf/companionDistance/DG5.png) | 0.50001 AU | 5,968.9 km | 0.01° |
| [BH-Test C 白矮星](../../../artifacts/release-103-rc4/perf/companionDistance/DG6.png) | 2.00000 AU | 5,968.9 km | 0.01° |

1. 在[诊断星系](../../../app/src/main/java/com/spacetraveler/universe/BlackHoleTestSystem.kt#L52)停到黑洞事件视界上方约 6,000 公里。实际回读会因停船前的短暂运动略有差异。先直接[按名称查询三个天体](../../../artifacts/release-103-rc4/perf/gravityLock/responses.jsonl)，方向不同，三个距离都为 5,963.9 公里。
2. 重新摆位，按[复核步骤](suite/companionDistance.txt)依次转向两颗伴星并锁定。核对[实际应答](../../../artifacts/release-103-rc4/perf/companionDistance/responses.jsonl)和[旋转记录](../../../artifacts/release-103-rc4/coord/face-checks.csv)。方向正确，两处调试距离均与这次的主星相同。相隔半个和两个天文单位的伴星不应和黑洞等距。
3. [玩家窗面](../../../app/src/main/java/com/spacetraveler/tablet/PortholeEditorHost.kt#L19191)单独计算船至伴星中心的距离。[调试命令](../../../app/src/main/java/com/spacetraveler/tablet/PortholeEditorHost.kt#L9197)直接使用[表面几何](../../../app/src/main/java/com/spacetraveler/tablet/surface/SurfaceBandAssembly.kt#L294)，致密伴星也会落到以系中心为原点的分支。本次确认错距的是诊断输出。未验证伴星近表面接管的所有情形。

## 舷窗曾透出墙面

[首次近地画面](../../../artifacts/release-103-rc4/perf/extra103/NEW03.png)及[同一进程的土星](../../../artifacts/release-103-rc4/perf/angles/ANGLE1.png)里，能透过主窗看到房间墙饰，黄色标记同时变淡。该进程中调整贴窗、对准与舱内观察侧未消除现象。另一次冷启后[地球](../../../artifacts/release-103-rc4/perf/windowCheck/WC1.png)和[土星](../../../artifacts/release-103-rc4/perf/windowCheck/WC3.png)均清晰。没有证据判定原因是手动改变玩家位置、飞船转向或屏保。

在相同地球坐标、相同日照下，另一次进程固定机位依次对照静止、高速位移后停船、正常跨界返航全停、强制越界后降档、精细和标准画质切换后回到地球。五幅图都能看到地球。以 2064 × 2208 原图的 [863,1520) × [932,1192) 矩形观察，按 0.2126 R + 0.7152 G + 0.0722 B 加权，低于 40 的像素占比从异常帧的 2.05% 变为五次对照的 92.78% 至 93.00%。窗外侧墙面取 [900,1430) × [525,725)，这六帧均值都是 159.23。此处是[像素对照](../../../artifacts/release-103-rc4/coord/window-contrast.csv)，无法换算为引擎透明度。现象保留为未定位，未据此宣称修复。[交互原图](compare.html#auxiliary)
