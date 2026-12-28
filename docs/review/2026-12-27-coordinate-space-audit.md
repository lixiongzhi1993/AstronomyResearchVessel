# v1.0.3 坐标、姿态与航段审查

适用源码为卫星与教程[备份](https://github.com/lixiongzhi1993/AstronomyResearchVessel/commit/106b179a147804a02758d0cde61ea3d00172b76c)之后的工作树。复核[既有空间审查](2026-12-09-coordinate-space-audit.md)中登记的追踪入口，沿渲染、飞行、问答、交互、保存与恢复追到消费端。这里的实飞来自 PICO 6.2.1、Arv103Lessons、emulator-5640 的分步诊断包。签名包另测。

## 现场判断

用户截图对应[自动航行](../../artifacts/release-103-1227/lessons/perf/travelS0B.out)。该段没有下发测试机位变换指令。用户手动移动过模拟器玩家位置，可能影响单张图里的视差。另取固定机位在航行期间只读观测，复现了**船头保持不动时背景整体转动**和**短线偏离长线的径向**。两者均有程序原因。对照见[固定机位实飞](../testing/release-103-1227/warp.md)。

## 场景检查

| 场景 | 输入与输出约定 | 结果与覆盖 |
| --- | --- | --- |
| 头部、双眼、手柄与手势 | Stage 点含平移。方向只旋转。姿态左乘参考系变换。进入内容层一次后，凝视、近触和射线共用内容坐标 | 头姿四元数先归一再派生前向。地面与沉浸媒体整组转换头姿，地面悬停和点选共享方向。StageSpaceRulesTest、TabletPlacementTest、手势及眼射线用例覆盖。模拟器不验证真实眼动精度 |
| 座舱定位、舷窗、锚点、手持平板、HUD、蜂鸟 | 舱室重定位与船体朝向分开。相对玩家的点和向量按语义区分。问答聚焦沿舱内视线，舷窗后天体沿可见天球。新手卡在界面坐标投影演示 | 审查 RoomPose、CabinLayoutSession、CabinObjectFocus、ContentSpaceInput、HUD 交点和教学射线。非零位移与姿态由单测覆盖。人工诊断旋转锚点后读回 [34.52° 方向变化、闭合残差 0.000000](../../artifacts/release-103-1227/lessons/perf/frames04Pose.out)，随后复位。该操作在独立用例中 |
| 星表、沉浸星图、航线、深空续飞 | 星表位置用双精度，先减出发点再转天球。飞船位移反向转回星图轴后累积。真实本地天体保持实时相对几何 | 修正[航向与里程](../bugs/BUG-0432-chart-leg-and-arrival.md)。ChartLegsTest 覆盖非首个成员、天体、重合中心、未知目录、太阳系返航、虚空和往返。桌面星图仍停用 |
| 转向、对准、逃逸、航点推进 | 船身、天球与天体固连三者区分。姿态在固连系时先经 HeadingFrameBridge 转到天球，再取候选、自动对准和角度。四元数正负同姿 | 斜向抵达、火星起飞、飞越木卫一后跨团。引擎启停见下。重定向到下一站时的实际转向允许改变船头 |
| 星尘、银河层、程序星、全景与黑洞 | 星尘沿物理运动轴反向流动。天球方向经各网格基的逆变换后再变形。不同网格各自持有本次作业的基。程序远星不随盘内方位公转 | [BUG-0431](../bugs/BUG-0431-warp-trail-axis.md) 覆盖星尘与拖尾同轴、深空与盘内、镜头方向和静止恢复。抖动按体验设计保留。导航球锚点距舱室原点有限，观察者偏心时，准星与无穷远轨迹交点仍有视差，见[导航球设计](../design/nav-sphere.md) |
| 接近、抵达、异步预载与存档 | 同一系统有固定的天球参考基。实际进场方向决定观察点。预载需匹配系统、参考基与进场方向 | 修正复用过期预载、斜向看主星及系统名随方向漂移。复查 [读档位置](../../artifacts/release-103-1227/lessons/perf/afterLoadB.out)。主星与编号 0 的实际方向相同，逃逸相反 |
| 实景行星、卫星、驾驶台、导航和唱片示意 | 实景依层级轨道及观察点。示意图对轨道和小天体压缩、分角，点选回到同一目标 ID | 位置与图示语义分开。主星基固定后行星命名方向一致。见[轨道模型](../design/planetary-orbit-model.md)。MoonModel 拆出表面生成以解决 D8 装载异常，太阳系与 2,048 个样本系统中 1,976 条卫星记录摘要一致，见[前](../../artifacts/release-103-1227/coord/release-103-1227-moons.txt)与[后](../../artifacts/release-103-1227/coord/warp-check-103-moons.txt) |
| 降落、地表、起飞 | 天体固连坐标中沿当地东、北、天计算航向、俯仰与翻滚。调平保持航向。地表圈线按局部法线，远天按天球 | [BUG-0433](../bugs/BUG-0433-landing-heading-and-height.md)。火星两次实测，停靠 5 米，起飞 100 米。自动下船和地面世界生成仍关闭，地面姿态仅有代码与自动化覆盖 |
| 声源、问答与沉浸媒体 | 用可见旋转求天体在房间的方向。开场和天体音源按眼点加该方向 2 米定位。媒体头姿按内容层转换 | BodyMusicTest、MediaProjectionTest 等验证几何与退回路径。模拟器不能判定头显立体声定位、双眼显示和佩戴舒适度 |

## 复验数据

1. 主星系 g0/s0 与 g0/s2 原来显示 520 万光年。[去程](../../artifacts/release-103-1227/lessons/perf/legs2B.out)和[返程](../../artifacts/release-103-1227/lessons/perf/legs0B.out)均为约 3.2 万光年。反向前夹角均为 180.00°。对准后均为 0.00°，航向和俯仰分别为 (−42.8°, −74.1°) 与 (137.2°, 74.1°)。两段均正常抵达。
2. 变更航段后工作档位也发生变化。在相同机位用背景扣除和互为最近点配对，首末帧位移中位数均为 0.176 像素。[去程](../../artifacts/release-103-1227/coord/legs2B-stability.json) 264 / 271 对、[返程](../../artifacts/release-103-1227/coord/legs0B-stability.json) 202 / 203 对在 1 像素内。低档位短线角度见[去程](../../artifacts/release-103-1227/coord/legs2B-contrast.json)和[返程](../../artifacts/release-103-1227/coord/legs0B-contrast.json)。未混入前一轮同档光学对照。
3. [火星起飞到木卫一，途中全停，重新开航，随后飞往 PGC 1014](../../artifacts/release-103-1227/lessons/perf/ioPgc05.out)。两次终态均为 FINISHED、跳过 0。老签名包[木卫一出发](../../artifacts/release-103-1227/release/io-pgc-summary.json) 179.965 秒出现 887 次引擎启动音请求并跳站。修正后该诊断包[同一计数方法](../../artifacts/release-103-1227/coord/after-restart/io-pgc-summary.json) 266.998 秒 2 次。到站后[重锁黑洞](../../artifacts/release-103-1227/lessons/perf/blackHole05Real.out)为 0.00°、中心距离 53.2 km，见[舷窗截图](../../artifacts/release-103-1227/lessons/perf/ioPgc05Pgc.png)。AU 保留五位小数会读成零。
4. 步进验证 [frames05](../../artifacts/release-103-1227/coord/frames05-tests.csv) 跑过 1,483 项关联测试。初次用例中 251.59717° 与 −108.40285° 的等价角误判已保留[首次结果](../../artifacts/release-103-1227/coord/frames01-leg.xml)。诊断实例取证后[磁盘检查](../../artifacts/release-103-1227/lessons/perf/disk-check.log)通过。

## 距离、单位和轨道归属

自木卫一飞往 PGC 1014 及恢复后，另查出[三处读数问题](../bugs/BUG-0434-distance-labels.md)。驾驶台、导航和 HUD 同步修正单位、精度与分类。中心距离包含天体半径，净高不包含。新增 GEO-R4 要求在签名原包比对航程、观测距离、轨道名称和恢复。

## 自适应轨道版的坐标复核

本节只用散列前缀 `1aac76b8` 的签名原包及其同源诊断变体。锁定头部与玩家位置，把改变视角、飞船转向、星空切层和航段切换分开。静帧来自专用截图工具，未从视频抽帧。

| 场景 | 实测结果与判读 |
| --- | --- |
| 原包地球至 PGC 1014 | [第 4 组](../../artifacts/release-103-rc4/release/earthCrossCruise4.png)与[第 5 组](../../artifacts/release-103-rc4/release/earthCrossCruise5.png)有 60、59 个短星像。用长星尘线独立拟合消失点，再比较短线轴向，偏角中位数 5.51°、5.88°。两组互为最近邻的 59 对亮点位移都不足 1 像素，中位数 0。没有发现此前整片星空转向的现象。局部仍有角差，不据此推断所有视角完全重合。详见[拟合](../../artifacts/release-103-rc4/coord/signed-optics.json)和[匹配](../../artifacts/release-103-rc4/coord/signed-shift.json)。 |
| 超巡、着陆与起飞 | 对照船体局部前向与外法线的归一化点积、物理判定值和实际显示值。[原包 841 条](../../artifacts/release-103-rc4/coord/signed-heading.json)与[辅助 499 条](../../artifacts/release-103-rc4/coord/aux-heading.json)均完整解析。物理和显示值在日志精度内一致，从三位小数向量独立回算最大差 0.001249。只统计有法线的记录。 |
| 星系内直飞与反向返航 | [同星系 s0、s2 往返](../../artifacts/release-103-rc4/coord/vectors.json)的船头向量互反。返航前目标偏角 180°，两次停靠偏角为零。固定机位的星像位移中位数分别为 0.151、0.159 像素。强星云背景使固定亮度阈值误认光斑，保留首次测量。按局部对比度独立拟合的[去程](../../artifacts/release-103-rc4/coord/legS2-contrast.json)与[回程](../../artifacts/release-103-rc4/coord/legS0-contrast.json)偏角中位数为 5.46° 至 8.13°。 |
| 停靠、重启和锚点 | 斜向停靠后原地冷启。船位、方位 137.2°、俯仰 74.1° 和星系坐标一致。锚点调到方位 31°、俯仰 −16°、翻滚 12°，相对舷窗偏差 34.5° 与锁定偏角 34.52° 吻合，复位均归零。 |
| [火星斜姿](../../artifacts/release-103-rc4/lessons/perf/marsHorizon.out) | 同一经纬度和航向、俯仰、滚转，300 千米处视界轴指向地心，100 米处逃逸圈和导航球轴朝外。两方向的三分量正好互反。低空按设计隐藏视界。开关不改变姿态。[两次降落](../../artifacts/release-103-rc4/lessons/perf/surface.out)保留航向，到 5 米后点击起飞均回到 100 米。 |
| [全停、恢复及跨团](../../artifacts/release-103-rc4/lessons/perf/newEscape.out) | 飞往木卫一时全停，保留单站草稿，重启后完成飞越。转飞星系群 PGC 1014，初始偏角 39.28°，停靠 g0/s4 偏角 0°。两条航线均完成，跳过数为零。 |

解释诊断读数时，`status` 的 AU 船位来自本行星系超巡对象，`target angle` 对系外目标回读当前航段的光年距离。两项可能在跨系途中保持不变。判断跃迁进度时要比对 `sky follow status` 的盘内位置、航点交接及实际停靠日志。对系内目标则可直接比对中心距与离地高度。[本轮用例](../testing/release-103-rc4/cases.csv)将原包 GEO-R1 至 GEO-R4 和同源 GEO01 至 GEO09 分列。

## 最后一组姿态和距离复核（2026-12-28）

沿用同一份 1.0.3（15）源输入。主窗法线、船头相对目标的夹角、观察者在房间中的眼位及屏幕像素是四种不同的量。建议配合[主窗原图与操作轨迹](../testing/release-103-rc4/compare.html#auxiliary)核对。

| 对象 | 实际读数及边界 |
| --- | --- |
| [补充飞行记录](../../artifacts/release-103-rc4/coord/remaining-heading.json) | 在综合辅助实例中解析 1,522 条，本批飞行态 1,512 条，地形态 10 条。物理与显示点积打印差的最大值为 0。由保留三位小数的向量再算，最大差 0.001319。与前述原包和教程实例分别计数。 |
| [地球、木星和土星](../../artifacts/release-103-rc4/coord/face-checks.csv) | 先对准太阳，再让舷窗法线对准各行星。三次旋转生效后的残差均为 0.01°。已对准后再次写入，30 帧内旋转保持不变。该类日志另列，未作为新的旋转样本。 |
| [地球和月球](../../artifacts/release-103-rc4/perf/pair/responses.jsonl) | 先保持地球正前方，月球左偏 2.63°、上偏 3.65°，夹角 4.50°。第二处地心距 445,000 公里，夹角 0.00°。月心距 61,058.1 公里，夹角 6.52°。两处均同窗可辨。空间视角与星图图标半径分开计算。 |
| [中子星与白矮星](../../artifacts/release-103-rc4/perf/companionDistance/responses.jsonl) | 实际法线偏差分别为 0.01°，锁定目标时船头夹角均显示 0.00°。诊断查询误用到主星的距离，窗面显示各自的 0.50001 与 2.00000 AU。按 I6 记录失败，详见[伴星距核查](../testing/release-103-rc4/findings.md)。 |
| [显示状态](../../artifacts/release-103-rc4/coord/window-contrast.csv) | 一次辅助进程中窗面几乎透明且 HUD 一同变淡。静止、模拟高速停船、自动返航全停、越界降档、画质切换五次对照未复现。亮度差只能定位到可见性变化，不能证明姿态偏转。 |

另需注意 `star` 诊断命令仅临时更新天体层，系内船位不随之改变。需要用 `surface` 等实际更新船位的入口，再根据速度和停船时的真实距离判断近远。伴星的诊断查询需用 [companionCentersLocalAuDouble](../../app/src/main/java/com/spacetraveler/tablet/PortholeEditorHost.kt#L19193) 交叉校核。未据此修改本次冻结的安装包。
