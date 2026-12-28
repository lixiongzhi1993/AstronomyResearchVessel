# BUG-0432 · 跨系统时航向和距离从星表原点重新算起

## 复现

从 PGC 1014 主星系的 s2 锁定 s0。[修复前记录](../../artifacts/release-103-1227/lessons/perf/warpPgcCorrect.out)仍显示 5.2 百万光年，两处恒星系距离相近，初始目标偏角只有 0.31°。船在同星系内实际只相距约 32 千光年。错误里程还会把盘内观察点带到边界外，在到站时跳回目标位置。

## 原因与设计

星表给的是以太阳系为原点的绝对几何。经过首站以后，目标位置减去船位才是后续航段。早先的锁定、候选和转向直接取了星表方向。盘外位移也曾直接把天球轴加到星图坐标。参见[航段基准](../design/throttle-tiers-and-warp.md)和[抵达方位](../design/approach-pacing-and-sky-follow.md)。

## 修复与验证

1. `ChartLegs` 用星图双精度位置之差求方向和长度。保留原始目标表和名称。按位置复用候选，实时天体不转换，重合的层级过渡保留兜底。太阳系返航从已知位置指向原点。深空位移转回星图轴。
2. `FlightSession` 取天球姿态参与瞄准与自动对准。下潜后准星用当前航段，显示名保留最初锁定。落点同时保留固定系统基和实际进场视线，沿后者计算当前观察点。对应[出发](../../artifacts/release-103-1227/lessons/perf/legs2B.out)与[返回](../../artifacts/release-103-1227/lessons/perf/legs0B.out)，两段都完成，反向 180.00°。星表名和本地天体名均保留同一个 J 坐标段。
3. `ArrivalBodyPreload` 只复用相同系统基、相同进场方向的预载。过期结果不可覆盖新任务。靠近、停船及读档用同一个局部基。[重进读数](../../artifacts/release-103-1227/lessons/perf/afterLoadB.out)保留船位 (0.00206, −0.00834, 0.00459) AU。
4. 固定基和实时视线分离后，在斜向进场处比较 `face star` 与 `face body 0`。前者曾相对目标偏离 [118.09°](../../artifacts/release-103-1227/lessons/perf/basisIssueB.out)。修正到实时视线后[两种命令均回报 0.00°](../../artifacts/release-103-1227/lessons/perf/frames04Pose.out)，逃逸反向为 180.00°。可见天体问答与抵达音源采用窗外实际旋转，音源用眼位加方向乘 2 m。方位听感留待头显。

回归覆盖 ChartLegsTest、ArrivalBodyPreloadTest、WarpTransitTest、BodyMusicTest。角度比较取一圈的最短差。[首次测试](../../artifacts/release-103-1227/coord/frames01-leg.xml)直接比较 −108.40285° 和 251.59717°，修正测试的回绕处理后通过。
