# 跃迁修复的固定机位对照

2026-12-27，独立 PICO 6.2.1，模拟器 5640。辅助包演示。与签名包性能分数分开。见[缺陷记录](../../bugs/BUG-0431-warp-trail-axis.md)。

| 阶段 | 截图与回读 | 结果 |
| --- | --- | --- |
| 修复前 7ff68008 | [长短线](../../../artifacts/release-103-1227/lessons/perf/warpPgcPre-2.png) · [航向](../../../artifacts/release-103-1227/coord/warpPgcPre-trace.json) | 固定船头后星点仍整体移动 |
| 纠正光轴 61202cb8 | [方向修复](../../../artifacts/release-103-1227/lessons/perf/warpPgcAxis-2.png) · [星点配对](../../../artifacts/release-103-1227/coord/warpPgcAxis-stability.json) | 34 对亮点全部保持在 1 像素内。朝前的短线多为点状 |
| 改善近轴可读性 b51b4471 | [长短线](../../../artifacts/release-103-1227/lessons/perf/warpPgcCorrect-2.png) · [航向](../../../artifacts/release-103-1227/coord/warpPgcCorrect-trace.json) | 38 对亮点全部保持在 1 像素内，短线沿径向拉伸 |

每次从月球附近进入星系群 PGC 1014 的 g0/s2，再锁 g0/s0。起点由诊断包摆位，第一段抵达后由自动驾驶完成第二段。两次对照的第二段均约 124 秒，无遮挡单窗，直飞目标角 0.00°、航向 86.4°、俯仰 −39.0°、天球转角 93.2°，跳过 0 站。速度档位和路线的老算法在这三次对照中相同。另行修复航程计算后该路线的档位及时长会变。

| 采样 | 修前可测短线 | 修前方向误差中位数 | 修后可测短线 | 修后方向误差中位数 |
| --- | ---: | ---: | ---: | ---: |
| 1 | 36 | 20.86° | 32 | 4.19° |
| 2 | 42 | 19.10° | 28 | 4.13° |
| 3 | 44 | 19.42° | 29 | 3.79° |
| 4 | 38 | 27.56° | 29 | 5.10° |

取每组 5 帧连拍经统一截图工具选出的主帧。用[测量脚本](../../../artifacts/release-103-1227/coord/axes.py)对固定窗区的长线做直线检测和剔除离群后的交点拟合，排除准星及读数字区。对白色独立亮斑计算亮度加权主轴，比较与汇聚点连线的锐角。近中心、尺寸不足、过圆或与其它形状相连的亮斑不作方向样本。看[原测量](../../../artifacts/release-103-1227/coord/warpPgcPre-measure.json)及[修后测量](../../../artifacts/release-103-1227/coord/warpPgcCorrect-measure.json)。结果受有限像素与混叠影响，不是飞船转向角。太阳系出发也有实飞，但原图可分辨的短线太少，不把它并入角度统计。

[位移分析](../../../artifacts/release-103-1227/coord/stability.py)按 18 像素以内相互最近的亮点配对。首末两帧中，[前版](../../../artifacts/release-103-1227/coord/warpPgcPre-stability.json)42 对的位移中位数 6.584 像素，0 对在 1 像素内。[修后](../../../artifacts/release-103-1227/coord/warpPgcCorrect-stability.json)38 对的位移中位数 0，全部在 1 像素内。亮点集合随盘面基修复而变化，比较的是各版本自身的直飞稳定性。视差随玩家眼位、锚点与导航球半径改变。未把截图中长线交点与锚点准星的屏幕坐标强制重叠。

## 主机重启

11:19 主机重启前，10:51:35 已采完原画面和到站信息。重启后[磁盘检查](../../../artifacts/release-103-1227/lessons/perf/pre-restart-disk.txt)无错误，重新打开同一专用实例并核对[已安装 APK](../../../artifacts/release-103-1227/lessons/perf/after-reboot-hash.txt)。在[航线终点恢复](../../../artifacts/release-103-1227/lessons/perf/restoredAfterBoot.out)舷窗、蜂鸟教学及船位。重启后的监测在独立目录，原始监测不跨重启合并。
