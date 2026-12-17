# 修复回归日志摘录

以下为模拟器 logcat 节选。时间戳为 epoch 秒。

## direct

```text
1797330172.634 22707 22707 I SpaceTraveler: FRAME: 间隔=783 ms 帧体=1184 ms（本帧逻辑偏重） 明细：818ms@ST/portholeBuild、221ms@ST/updateHud、120ms@ST/systemCruise、116ms@ST/cruiseOrbitRings、3ms@ST/furnitureGrab、2ms@ST/cruiseSkyUpdate、2ms@ST/skyProxy、1ms@ST/updateNavSphere、1ms@ST/grabArbitration、1ms@ST/cruiseProximity、1ms@ST/cruiseOrbitModel、1ms@ST/renderTiers
1797330174.375 22707 22707 I SpaceTraveler: FRAME: 间隔=600 ms 帧体=1024 ms（本帧逻辑偏重） 明细：569ms@ST/portholeBuild、401ms@ST/updateHud、31ms@ST/windowCull、6ms@ST/systemCruise、3ms@ST/cruiseSkyUpdate、3ms@ST/skyProxy、1ms@ST/furnitureGrab、1ms@ST/portholeFaceSide、1ms@ST/renderTiers、1ms@ST/updateNavSphere、1ms@ST/advanceSession、1ms@ST/cruiseProximity
1797330200.938 22707 22707 I SpaceTraveler: GALAXY-DEPARTURE: 模型就绪 星系=galaxy:Milky Way 方位=(-0.00, -0.00, 1.00) 世界=true
1797330276.747 22707 22707 I SpaceTraveler: WARP-APPROACH: 段表=含换天（贴脸→拉线→白闪→换天） 目标=chart:group/1014/g0
1797330276.748 22707 22707 I SpaceTraveler: WARP-APPROACH: 段=光点（剩余 6.26 s / 模型=false 类型=星系 世界=false 可见=false / 未摆位 距离 9.2 m / 放大 0.02× 填充 0.00 / 透镜=0.81818175 / 曝光 1.00）
1797330277.470 22707 22707 I SpaceTraveler: WARP-APPROACH: 段=光点（剩余 9.83 s / 模型=true 类型=星系 世界=true 可见=true / 中心=(0.01, 1.53, -9.61) 距离 9.2 m / 放大 0.02× 填充 0.00 / 透镜=0.81818175 / 曝光 1.00）
1797330291.351 22707 22707 I SpaceTraveler: WARP-APPROACH: 段=立体放大（剩余 5.88 s / 模型=true 类型=星系 世界=true 可见=true / 中心=(0.01, 1.53, -9.61) 距离 9.2 m / 放大 0.14× 填充 0.00 / 透镜=0.81818175 / 曝光 1.00）
1797330294.306 22707 22707 I SpaceTraveler: WARP-APPROACH: 段=曝光回落（剩余 2.93 s / 模型=true 类型=星系 世界=true 可见=true / 中心=(0.01, 1.53, -9.61) 距离 9.2 m / 放大 1.00× 填充 0.00 / 透镜=0.81818175 / 曝光 2.45）
1797330294.885 22707 22707 I SpaceTraveler: WARP-APPROACH: 段=原地放大（剩余 2.34 s / 模型=true 类型=星系 世界=true 可见=true / 中心=(0.01, 1.53, -9.61) 距离 9.2 m / 放大 1.00× 填充 0.00 / 透镜=0.81818175 / 曝光 1.00）
1797330296.650 22707 22707 I SpaceTraveler: WARP-APPROACH: 段=拉线闪白（剩余 0.58 s / 模型=true 类型=星系 世界=true 可见=true / 中心=(0.01, 1.53, -9.61) 距离 9.2 m / 放大 9.73× 填充 1.00 / 透镜=0.81818175 / 曝光 1.00）
1797330297.180 22707 22707 I SpaceTraveler: WARP-APPROACH: 段=换天（剩余 0.04 s / 模型=true 类型=星系 世界=true 可见=false / 中心=(0.01, 1.53, -9.61) 距离 9.2 m / 放大 9.73× 填充 1.00 / 透镜=0.81818175 / 曝光 1.00）
1797330297.967 22707 22707 I SpaceTraveler: WARP-APPROACH: 模型已收起并释放（下一次逼近重新烘）
1797330299.617 22707 22707 I SpaceTraveler: FRAME: 间隔=133 ms 帧体=1477 ms（本帧逻辑偏重） 明细：1451ms@ST/preloadBodies、13ms@ST/warpShear、11ms@ST/redshiftCurtainUpload、2ms@ST/cockpit、1ms@ST/updateHud、1ms@ST/redshiftCurtainBuild、0ms@ST/updateNavSphere、0ms@ST/renderTiers、0ms@ST/advanceSession、0ms@ST/skyOrientation、0ms@ST/furnitureGrab、0ms@ST/followEye
1797330302.370 22707 22707 I SpaceTraveler: GALAXY-DEPARTURE: 模型就绪 星系=chart:group/1014/g0 方位=(-0.00, -0.00, 1.00) 世界=true
1797330405.830 22707 22707 I SpaceTraveler: PORTHOLE-SPACE: 中心天体摆位 24.42°(结构物理) 本体=24.42° 射流=false 距=900.00m 结构半径=372.05m 本体半径=372.05m 眼净空=527.95m 眼到窗=2.85m 结构在窗外
1797330405.889 22707 22707 I SpaceTraveler: PORTHOLE-SPACE: 中心天体摆位 25.18°(结构物理) 本体=25.18° 射流=false 距=900.00m 结构半径=382.94m 本体半径=382.94m 眼净空=517.06m 眼到窗=2.85m 结构在窗外
1797330405.931 22707 22707 I SpaceTraveler: PORTHOLE-SPACE: 中心天体摆位 25.91°(结构物理) 本体=25.91° 射流=false 距=900.00m 结构半径=393.21m 本体半径=393.21m 眼净空=506.79m 眼到窗=2.85m 结构在窗外
1797330405.972 22707 22707 I SpaceTraveler: PORTHOLE-SPACE: 中心天体摆位 26.37°(结构物理) 本体=26.37° 射流=false 距=900.00m 结构半径=399.69m 本体半径=399.69m 眼净空=500.31m 眼到窗=2.85m 结构在窗外
1797330406.012 22707 22707 I SpaceTraveler: PORTHOLE-SPACE: 中心天体摆位 27.01°(结构物理) 本体=27.01° 射流=false 距=900.00m 结构半径=408.80m 本体半径=408.80m 眼净空=491.20m 眼到窗=2.85m 结构在窗外
1797330406.057 22707 22707 I SpaceTraveler: PORTHOLE-SPACE: 中心天体摆位 27.42°(结构物理) 本体=27.42° 射流=false 距=900.00m 结构半径=414.43m 本体半径=414.43m 眼净空=485.57m 眼到窗=2.85m 结构在窗外
1797330406.095 22707 22707 I SpaceTraveler: PORTHOLE-SPACE: 中心天体摆位 27.80°(结构物理) 本体=27.80° 射流=false 距=900.00m 结构半径=419.71m 本体半径=419.71m 眼净空=480.29m 眼到窗=2.85m 结构在窗外
1797330406.141 22707 22707 I SpaceTraveler: PORTHOLE-SPACE: 中心天体摆位 28.32°(结构物理) 本体=28.32° 射流=false 距=900.00m 结构半径=426.90m 本体半径=426.90m 眼净空=473.10m 眼到窗=2.85m 结构在窗外
1797330406.177 22707 22707 I SpaceTraveler: PORTHOLE-SPACE: 中心天体摆位 28.63°(结构物理) 本体=28.63° 射流=false 距=900.00m 结构半径=431.20m 本体半径=431.20m 眼净空=468.80m 眼到窗=2.85m 结构在窗外
1797330406.212 22707 22707 I SpaceTraveler: PORTHOLE-SPACE: 中心天体摆位 29.04°(结构物理) 本体=29.04° 射流=false 距=900.00m 结构半径=436.86m 本体半径=436.86m 眼净空=463.14m 眼到窗=2.85m 结构在窗外
1797330406.284 22707 22707 I SpaceTraveler: PORTHOLE-SPACE: 中心天体摆位 29.48°(结构物理) 本体=29.48° 射流=false 距=900.00m 结构半径=442.88m 本体半径=442.88m 眼净空=457.12m 眼到窗=2.85m 结构在窗外
1797330406.386 22707 22707 I SpaceTraveler: PORTHOLE-SPACE: 中心天体摆位 29.89°(结构物理) 本体=29.89° 射流=false 距=900.00m 结构半径=448.52m 本体半径=448.52m 眼净空=451.48m 眼到窗=2.85m 结构在窗外
1797330406.495 22707 22707 I SpaceTraveler: ARRIVAL-APPROACH: 扑面结束 日距=0.0000AU 天体=3 轨道线=2 主星半角=30.00°
1797330406.624 22707 22707 I SpaceTraveler: PORTHOLE-SPACE: 中心天体摆位 30.27°(结构物理) 本体=30.27° 射流=false 距=900.00m 结构半径=453.60m 本体半径=453.60m 眼净空=446.40m 眼到窗=2.85m 结构在窗外
1797330406.795 22707 22707 I SpaceTraveler: PORTHOLE-SPACE: 中心天体摆位 30.63°(结构物理) 本体=30.63° 射流=false 距=900.00m 结构半径=458.58m 本体半径=458.58m 眼净空=441.42m 眼到窗=2.85m 结构在窗外
1797330407.014 22707 22707 I SpaceTraveler: PORTHOLE-SPACE: 中心天体摆位 31.07°(结构物理) 本体=31.07° 射流=false 距=900.00m 结构半径=464.47m 本体半径=464.47m 眼净空=435.53m 眼到窗=2.85m 结构在窗外
1797330412.182 22707 22707 I SpaceTraveler: DEBUG-CMD: 执行「tablet stop」→ 平板「全停」已按下：杆位=0.50 档位=SUPERCRUISE 速度=17830.7km/s
```

## confirm

```text
1797329884.307 20333 20333 I SpaceTraveler: DEBUG-CMD: 执行「status」→ 失败：飞行会话还没建好（场景未就绪）
1797329891.833 20333 20333 I SpaceTraveler: FRAME: 间隔=983 ms 帧体=1452 ms（本帧逻辑偏重） 明细：1300ms@ST/portholeBuild、110ms@ST/systemCruise、105ms@ST/cruiseOrbitRings、5ms@ST/updateHud、4ms@ST/furnitureGrab、3ms@ST/warpShear、3ms@ST/cruiseSkyUpdate、2ms@ST/skyProxy、1ms@ST/cruiseOrbitModel、1ms@ST/cruiseProximity、1ms@ST/updateNavSphere、1ms@ST/renderTiers
1797329902.550 20333 20333 I SpaceTraveler: DEBUG-CMD: 执行「status」→ 档位=SUBLIGHT 速度=0.0km/s 纵向=+0.0km/s 杆位=0.50 船头=(0.00, -0.71, -0.71) 世界速度=(0.0, 0.0, 0.0)km/s 干扰=否 锥=否 船位=(0.00000, 70.00000, -70.00000)AU 到主星=98.99495AU 天体=15 弧=13 离地=太阳:离面 98.990 AU 超巡=300…33799146km/s
1797329909.262 20333 20333 I SpaceTraveler: DEBUG-CMD: 执行「chart find 1014」→ 正在搜索「1014」（chart status 查看进度）
1797329915.858 20333 20333 I SpaceTraveler: DEBUG-CMD: 执行「chart find 1014」→ 匹配 5 条：行星系 10(行星系)、行星系 4(行星系)、行星系 4(行星系)、行星系 10(行星系)、行星系 14(行星系)
1797329916.015 20333 20333 I SpaceTraveler: DEBUG-CMD: 执行「chart open 0」→ 聚焦 行星系「行星系 10」@ (0.00, 0.00, 0.00)
1797329919.008 20333 20333 I SpaceTraveler: DEBUG-CMD: 执行「route status」→ ROUTE · 运行=true 阶段=SEEKING 航点=1/1 天体=火星 动作=LAND 跳过=0 绕行=1段（飞门中） 接近阶段=IDLE 停靠=false
1797329920.364 20333 20333 I SpaceTraveler: DEBUG-CMD: 执行「route status」→ ROUTE · 运行=false
1797329920.710 20333 20333 I SpaceTraveler: DEBUG-CMD: 执行「tablet stop」→ 平板「全停」已按下：杆位=0.50 档位=SUPERCRUISE 速度=26246888.0km/s
1797329923.256 20333 20333 I SpaceTraveler: DEBUG-CMD: 执行「route status」→ ROUTE · 运行=true 阶段=SEEKING 航点=1/1 天体=火星 动作=LAND 跳过=0 绕行=1段（飞门中） 接近阶段=IDLE 停靠=false
1797329924.617 20333 20333 I SpaceTraveler: DEBUG-CMD: 执行「route status」→ ROUTE · 运行=false
1797329925.016 20333 20333 I SpaceTraveler: DEBUG-CMD: 执行「tablet stop」→ 平板「全停」已按下：杆位=0.50 档位=SUPERCRUISE 速度=26246888.0km/s
1797329927.529 20333 20333 I SpaceTraveler: DEBUG-CMD: 执行「route status」→ ROUTE · 运行=true 阶段=SEEKING 航点=1/1 天体=火星 动作=LAND 跳过=0 绕行=1段（飞门中） 接近阶段=IDLE 停靠=false
1797329929.105 20333 20333 I SpaceTraveler: DEBUG-CMD: 执行「route status」→ ROUTE · 运行=false
1797329929.508 20333 20333 I SpaceTraveler: DEBUG-CMD: 执行「tablet stop」→ 平板「全停」已按下：杆位=0.50 档位=SUPERCRUISE 速度=26246888.0km/s
1797329932.115 20333 20333 I SpaceTraveler: DEBUG-CMD: 执行「route status」→ ROUTE · 运行=true 阶段=SEEKING 航点=1/1 天体=火星 动作=LAND 跳过=0 绕行=1段（飞门中） 接近阶段=IDLE 停靠=false
1797329932.275 20333 20333 I SpaceTraveler: DEBUG-CMD: 执行「tablet stop」→ 平板「全停」已按下：杆位=0.50 档位=SUPERCRUISE 速度=22210396.0km/s
1797329933.438 20333 20333 I SpaceTraveler: DEBUG-CMD: 执行「route status」→ ROUTE · 运行=false
1797329933.625 20333 20333 I SpaceTraveler: DEBUG-CMD: 执行「status」→ 档位=SUPERCRUISE 速度=26246888.0km/s 纵向=+26246888.0km/s 杆位=0.95 船头=(0.18, -0.66, -0.73) 世界速度=(4645155.0, -17363304.0, -19126874.0)km/s 干扰=否 锥=否 船位=(-0.27687, 68.78427, -68.47759)AU 到主星=97.05943AU 天体=15 弧=13 离地=太阳:离面 97.055 AU 超巡=300…33799146km/s
1797329938.304 20333 20333 I SpaceTraveler: DEBUG-CMD: 执行「media status」→ media status：browser state：模式=首页 进度=100% 标签=1 视频=0 导航=显示 可接管=0 首条=- 位置=- 在播=false ｜ 播放页：未打开
1797329938.477 20333 20333 I SpaceTraveler: DEBUG-CMD: 执行「media tap 0.67」→ media tap：仅沉浸播放页可用（当前为窗口态，先进入沉浸播放）
1797329938.658 20333 20333 I SpaceTraveler: DEBUG-CMD: 执行「media pinch」→ media pinch：仅沉浸播放页可用（当前为窗口态，先进入沉浸播放）
1797329938.978 20333 20333 I SpaceTraveler: DEBUG-CMD: 执行「media status」→ media status：browser state：模式=首页 进度=100% 标签=1 视频=0 导航=收起(影院) 可接管=0 首条=- 位置=- 在播=false ｜ 播放页：未打开
1797329951.520 20333 20333 I SpaceTraveler: GALAXY-DEPARTURE: 模型就绪 星系=galaxy:Milky Way 方位=(-0.00, -0.00, 1.00) 世界=true
1797329959.848 20333 20333 I SpaceTraveler: DEBUG-CMD: 执行「status」→ 档位=JUMP_GROUP 速度=1164785922265317380.0km/s 纵向=+1164785922265317380.0km/s 杆位=1.00 船头=(0.77, -0.63, -0.05) 世界速度=(900746657350549500.0, -736166328066375680.0, -58659482212761600.0)km/s 干扰=否 锥=否 船位=(-69268669643.48744, -56612214149.55443, 4510995511.60855)AU 到主星=89573659440.70479AU 天体=15 弧=0 离地=无 超巡=300…59988471km/s
1797329961.196 20333 20333 I SpaceTraveler: DEBUG-CMD: 执行「status」→ 档位=JUMP_GROUP 速度=1139572883689832450.0km/s 纵向=+1139572883689832450.0km/s 杆位=1.00 船头=(0.77, -0.63, -0.05) 世界速度=(881249017655197700.0, -720231243483971580.0, -57389730966274048.0)km/s 干扰=否 锥=否 船位=(-77407741820.98895, -63264152176.04691, 5041037719.67866)AU 到主星=100098568949.16194AU 天体=15 弧=0 离地=无 超巡=300…59988471km/s
1797329961.372 20333 20333 I SpaceTraveler: DEBUG-CMD: 执行「tablet stop」→ 平板「全停」已按下：杆位=0.03 档位=JUMP_GROUP 速度=1136805687800627200.0km/s
1797329962.026 20333 20333 I SpaceTraveler: GALAXY-DEPARTURE: 模型就绪 星系=galaxy:Milky Way 方位=(-0.00, -0.00, 1.00) 世界=true
1797329963.542 20333 20333 I SpaceTraveler: DEBUG-CMD: 执行「status」→ 档位=SUBLIGHT 速度=0.0km/s 纵向=+0.0km/s 杆位=0.50 船头=(0.77, -0.63, -0.05) 世界速度=(0.0, 0.0, 0.0)km/s 干扰=否 锥=否 船位=无（未进入系内超巡） 天体=0 弧=0 离地=无 超巡=300…59988471km/s
1797329965.718 20333 20333 I SpaceTraveler: DEBUG-CMD: 执行「status」→ 档位=SUBLIGHT 速度=0.0km/s 纵向=+0.0km/s 杆位=0.50 船头=(0.77, -0.63, -0.05) 世界速度=(0.0, 0.0, 0.0)km/s 干扰=否 锥=否 船位=无（未进入系内超巡） 天体=0 弧=0 离地=无 超巡=300…59988471km/s
1797329967.069 20333 20333 I SpaceTraveler: WARP-APPROACH: 段表=含换天（贴脸→拉线→白闪→换天） 目标=galaxy:MilkyWay
1797329967.070 20333 20333 I SpaceTraveler: WARP-APPROACH: 段=光点（剩余 10.00 s / 模型=false 类型=星系 世界=false 可见=false / 未摆位 距离 9.2 m / 放大 0.01× 填充 0.00 / 透镜=1.9411764 / 曝光 1.00）
1797329968.063 20333 20333 I SpaceTraveler: WARP-APPROACH: 段=光点（剩余 9.92 s / 模型=true 类型=星系 世界=true 可见=true / 中心=(-0.76, 2.90, -9.32) 距离 9.2 m / 放大 0.01× 填充 0.00 / 透镜=1.9411764 / 曝光 1.00）
1797329999.089 20333 20333 I SpaceTraveler: WARP-APPROACH: 段=立体放大（剩余 6.00 s / 模型=true 类型=星系 世界=true 可见=true / 中心=(-0.76, 2.90, -9.32) 距离 9.2 m / 放大 0.14× 填充 0.00 / 透镜=1.9411764 / 曝光 1.00）
1797330023.096 20333 20333 I SpaceTraveler: WARP-APPROACH: 段=曝光回落（剩余 3.00 s / 模型=true 类型=星系 世界=true 可见=true / 中心=(-0.76, 2.90, -9.32) 距离 9.2 m / 放大 1.00× 填充 0.00 / 透镜=1.9411764 / 曝光 2.49）
1797330027.870 20333 20333 I SpaceTraveler: WARP-APPROACH: 段=原地放大（剩余 2.40 s / 模型=true 类型=星系 世界=true 可见=true / 中心=(-0.76, 2.90, -9.32) 距离 9.2 m / 放大 1.00× 填充 0.00 / 透镜=1.9411764 / 曝光 1.00）
1797330042.281 20333 20333 I SpaceTraveler: WARP-APPROACH: 段=拉线闪白（剩余 0.60 s / 模型=true 类型=星系 世界=true 可见=true / 中心=(-0.76, 2.90, -9.32) 距离 9.2 m / 放大 9.73× 填充 1.00 / 透镜=1.9411764 / 曝光 1.00）
1797330046.048 20333 20333 I SpaceTraveler: WARP-APPROACH: 模型已收起并释放（下一次逼近重新烘）
```

## docked

```text
1797330065.095 21543 21543 I SpaceTraveler: FRAME: 间隔=2700 ms 帧体=1286 ms（在等引擎 / 渲染） 明细：339ms@ST/portholeBuild、258ms@ST/systemCruise、188ms@ST/cruiseSkyUpdate、128ms@ST/starDustBake、120ms@ST/updateHud、120ms@ST/starDustSwap、82ms@ST/furnitureGrab、40ms@ST/cruiseOrbitRings、31ms@ST/galaxyBoundary、27ms@ST/starMap、22ms@ST/telescope、19ms@ST/renderTiers
1797330066.591 21543 21543 I SpaceTraveler: FRAME: 间隔=1350 ms 帧体=1456 ms（本帧逻辑偏重） 明细：1342ms@ST/portholeBuild、67ms@ST/systemCruise、59ms@ST/cruiseOrbitRings、28ms@ST/updateHud、5ms@ST/cruiseSkyUpdate、4ms@ST/skyProxy、1ms@ST/furnitureGrab、1ms@ST/cruiseOrbitModel、1ms@ST/cruiseProximity、1ms@ST/updateNavSphere、1ms@ST/renderTiers、1ms@ST/windowCull
1797330067.755 21543 21543 I SpaceTraveler: FRAME: 间隔=1517 ms 帧体=1104 ms（本帧逻辑偏重） 明细：787ms@ST/updateHud、176ms@ST/systemCruise、170ms@ST/cruiseOrbitRings、20ms@ST/starDustBake、15ms@ST/starDustSwap、11ms@ST/starDustUpload、4ms@ST/starDustField、4ms@ST/starDustModel、4ms@ST/portholeBuild、3ms@ST/cruiseSkyUpdate、3ms@ST/skyProxy、3ms@ST/warpShear
1797330084.874 21543 21543 I SpaceTraveler: FRAME: 间隔=33 ms 帧体=1916 ms（本帧逻辑偏重） 明细：1874ms@ST/systemCruise、1873ms@ST/cruiseSkyUpdate、1872ms@ST/skyProxy、32ms@ST/updateNavSphere、2ms@ST/cockpit、1ms@ST/updateHud、1ms@ST/cruiseProximity、0ms@ST/renderTiers、0ms@ST/cruiseSkyBodies、0ms@ST/furnitureGrab、0ms@ST/companion、0ms@ST/advanceSession
1797330085.050 21543 21543 I SpaceTraveler: DEBUG-CMD: 执行「landing status」→ LANDING · 模式=LANDING 阶段=DESCENT 地板=5.000m 锁存=false 下降中=true 悬停=— 判定=READY 离地=100.000m 天体=地球 杆位=0.500
1797330088.463 21543 21543 I SpaceTraveler: DEBUG-CMD: 执行「landing status」→ LANDING · 模式=LANDING 阶段=DESCENT 地板=5.000m 锁存=false 下降中=true 悬停=— 判定=READY 离地=52.809m 天体=地球 杆位=0.500
1797330090.475 21543 21543 I SpaceTraveler: DEBUG-CMD: 执行「landing status」→ LANDING · 模式=LANDING 阶段=DESCENT 地板=5.000m 锁存=false 下降中=true 悬停=— 判定=READY 离地=37.586m 天体=地球 杆位=0.500
1797330092.511 21543 21543 I SpaceTraveler: DEBUG-CMD: 执行「landing status」→ LANDING · 模式=LANDING 阶段=DESCENT 地板=5.000m 锁存=false 下降中=true 悬停=— 判定=READY 离地=26.843m 天体=地球 杆位=0.500
1797330094.542 21543 21543 I SpaceTraveler: DEBUG-CMD: 执行「landing status」→ LANDING · 模式=LANDING 阶段=DESCENT 地板=5.000m 锁存=false 下降中=true 悬停=— 判定=READY 离地=19.496m 天体=地球 杆位=0.500
1797330096.586 21543 21543 I SpaceTraveler: DEBUG-CMD: 执行「landing status」→ LANDING · 模式=LANDING 阶段=DESCENT 地板=5.000m 锁存=false 下降中=true 悬停=— 判定=READY 离地=14.367m 天体=地球 杆位=0.500
1797330098.616 21543 21543 I SpaceTraveler: DEBUG-CMD: 执行「landing status」→ LANDING · 模式=LANDING 阶段=DESCENT 地板=5.000m 锁存=false 下降中=true 悬停=— 判定=READY 离地=11.364m 天体=地球 杆位=0.500
1797330100.676 21543 21543 I SpaceTraveler: DEBUG-CMD: 执行「landing status」→ LANDING · 模式=LANDING 阶段=DESCENT 地板=5.000m 锁存=false 下降中=true 悬停=— 判定=READY 离地=9.122m 天体=地球 杆位=0.500
1797330102.729 21543 21543 I SpaceTraveler: DEBUG-CMD: 执行「landing status」→ LANDING · 模式=LANDING 阶段=DESCENT 地板=5.000m 锁存=false 下降中=true 悬停=— 判定=READY 离地=7.056m 天体=地球 杆位=0.500
1797330104.792 21543 21543 I SpaceTraveler: DEBUG-CMD: 执行「landing status」→ LANDING · 模式=LANDING 阶段=DOCKED 地板=5.000m 锁存=true 下降中=false 悬停=— 判定=READY 离地=5.039m 天体=地球 杆位=0.500
1797330106.403 21543 21543 I SpaceTraveler: DEBUG-CMD: 执行「landing status」→ LANDING · 模式=LANDING 阶段=DOCKED 地板=5.000m 锁存=true 下降中=false 悬停=— 判定=READY 离地=5.000m 天体=地球 杆位=0.500
1797330107.168 21543 21543 I SpaceTraveler: DEBUG-CMD: 执行「landing status」→ LANDING · 模式=LANDING 阶段=DOCKED 地板=5.000m 锁存=true 下降中=false 悬停=— 判定=READY 离地=5.000m 天体=地球 杆位=0.990
1797330107.662 21543 21543 I SpaceTraveler: DEBUG-CMD: 执行「egress 出舱」→ egress：光滑球面降落模式下已关闭出舱
1797330127.171 22140 22140 I SpaceTraveler: FRAME: 间隔=2733 ms 帧体=1149 ms（在等引擎 / 渲染） 明细：1017ms@ST/portholeBuild、79ms@ST/updateHud、7ms@ST/systemCruise、6ms@ST/portholeSave、4ms@ST/furnitureGrab、3ms@ST/cruiseSkyUpdate、2ms@ST/warpShear、2ms@ST/skyProxy、2ms@ST/sound、1ms@ST/cruiseProximity、1ms@ST/updateNavSphere、1ms@ST/renderTiers
1797330133.074 22140 22140 I SpaceTraveler: FRAME: 间隔=550 ms 帧体=2326 ms（本帧逻辑偏重） 明细：1209ms@ST/skyLayers、1085ms@ST/systemCruise、1082ms@ST/cruiseSkyUpdate、1082ms@ST/skyProxy、4ms@ST/updateHud、3ms@ST/warpShear、1ms@ST/cruiseProximity、1ms@ST/renderTiers、1ms@ST/furnitureGrab、1ms@ST/updateNavSphere、0ms@ST/advanceSession、0ms@ST/cruiseSkyBodies
1797330135.019 22140 22140 I SpaceTraveler: FRAME: 间隔=2333 ms 帧体=1940 ms（本帧逻辑偏重） 明细：1920ms@ST/systemCruise、1917ms@ST/cruiseSkyUpdate、1916ms@ST/skyProxy、11ms@ST/updateHud、1ms@ST/cruiseProximity、1ms@ST/renderTiers、0ms@ST/updateNavSphere、0ms@ST/warpShear、0ms@ST/cruiseSkyBodies、0ms@ST/furnitureGrab、0ms@ST/advanceSession、0ms@ST/portholeFaceSide
1797330139.100 22140 22140 I SpaceTraveler: DEBUG-CMD: 执行「landing status」→ LANDING · 模式=LANDING 阶段=DOCKED 地板=5.000m 锁存=true 下降中=false 悬停=— 判定=READY 离地=5.000m 天体=地球 杆位=0.500
1797330141.165 22140 22140 I SpaceTraveler: DEBUG-CMD: 执行「landing takeoff」→ LANDING: 已起飞 阶段=TAKEOFF → 100.000m（约 20 s）
1797330146.317 22140 22140 I SpaceTraveler: DEBUG-CMD: 执行「landing status」→ LANDING · 模式=LANDING 阶段=TAKEOFF 地板=5.000m 锁存=false 下降中=false 悬停=— 判定=READY 离地=64.806m 天体=地球 杆位=0.500
1797330153.869 22140 22140 I SpaceTraveler: DEBUG-CMD: 执行「landing status」→ LANDING · 模式=LANDING 阶段=TAKEOFF 地板=5.000m 锁存=false 下降中=false 悬停=— 判定=READY 离地=92.354m 天体=地球 杆位=0.500
```

## search

```text
1797328424.955 13420 13420 I SpaceTraveler: FRAME: 间隔=800 ms 帧体=1680 ms（本帧逻辑偏重） 明细：1507ms@ST/portholeBuild、131ms@ST/systemCruise、126ms@ST/cruiseOrbitRings、19ms@ST/updateHud、4ms@ST/furnitureGrab、2ms@ST/cruiseSkyUpdate、2ms@ST/skyProxy、1ms@ST/updateNavSphere、1ms@ST/cruiseOrbitModel、1ms@ST/renderTiers、1ms@ST/cruiseProximity、0ms@ST/starMap
1797328426.354 13420 13420 I SpaceTraveler: FRAME: 间隔=1750 ms 帧体=1326 ms（本帧逻辑偏重） 明细：903ms@ST/updateHud、197ms@ST/systemCruise、192ms@ST/cruiseOrbitRings、20ms@ST/starDustBake、16ms@ST/starDustSwap、13ms@ST/starDustUpload、4ms@ST/starDustField、3ms@ST/cruiseSkyUpdate、3ms@ST/skyProxy、3ms@ST/portholeBuild、2ms@ST/starDustModel、2ms@ST/warpShear
1797328442.604 13420 13420 I SpaceTraveler: DEBUG-CMD: 执行「chart find 1014」→ 正在搜索「1014」（chart status 查看进度）
1797328448.505 13420 13420 I SpaceTraveler: DEBUG-CMD: 执行「chart find 1014」→ 匹配 5 条：行星系 10(行星系)、行星系 4(行星系)、行星系 4(行星系)、行星系 10(行星系)、行星系 14(行星系)
1797328449.874 13420 13420 I SpaceTraveler: DEBUG-CMD: 执行「chart find 1014」→ 匹配 5 条：行星系 10(行星系)、行星系 4(行星系)、行星系 4(行星系)、行星系 10(行星系)、行星系 14(行星系)
1797328453.226 13420 13420 I SpaceTraveler: DEBUG-CMD: 执行「chart open 0」→ 聚焦 行星系「行星系 10」@ (0.00, 0.00, 0.00)
1797328456.608 13420 13420 I SpaceTraveler: DEBUG-CMD: 执行「chart find 10」→ 正在搜索「10」（chart status 查看进度）
1797328456.783 13420 13420 I SpaceTraveler: DEBUG-CMD: 执行「chart find 101」→ 正在搜索「101」（chart status 查看进度）
1797328456.956 13420 13420 I SpaceTraveler: DEBUG-CMD: 执行「chart find 1014」→ 正在搜索「1014」（chart status 查看进度）
1797328457.327 13420 13420 I SpaceTraveler: DEBUG-CMD: 执行「chart find 1014」→ 匹配 5 条：行星系 10(行星系)、行星系 4(行星系)、行星系 4(行星系)、行星系 10(行星系)、行星系 14(行星系)
1797328457.505 13420 13420 I SpaceTraveler: DEBUG-CMD: 执行「chart open 0」→ 聚焦 行星系「行星系 10」@ (-0.06, 0.02, 0.43)
1797328459.966 13420 13420 I SpaceTraveler: DEBUG-CMD: 执行「chart find xxyyzzaa」→ 正在搜索「xxyyzzaa」（chart status 查看进度）
1797328460.166 13420 13420 I SpaceTraveler: DEBUG-CMD: 执行「chart open 0」→ 没有搜索结果（先 chart find <文本> 或先在搜索页点「搜索」）
```

## cases

```text
1797328774.313 15249 15249 I SpaceTraveler: FRAME: 间隔=867 ms 帧体=1339 ms（本帧逻辑偏重） 明细：1130ms@ST/portholeBuild、184ms@ST/systemCruise、180ms@ST/cruiseOrbitRings、10ms@ST/updateHud、2ms@ST/cruiseSkyUpdate、1ms@ST/skyProxy、1ms@ST/cruiseOrbitModel、1ms@ST/warpShear、1ms@ST/cruiseProximity、1ms@ST/renderTiers、1ms@ST/updateNavSphere、0ms@ST/cruiseSkyBodies
1797328823.819 15249 15249 I SpaceTraveler: DEBUG-CMD: 执行「tablet stop」→ 平板「全停」已按下：杆位=0.50 档位=SUBLIGHT 速度=0.0km/s
1797328857.401 15249 15249 I SpaceTraveler: DEBUG-CMD: 执行「chart find 1014」→ 正在搜索「1014」（chart status 查看进度）
1797328862.911 15249 15249 I SpaceTraveler: DEBUG-CMD: 执行「chart open 0」→ 聚焦 行星系「行星系 10」@ (0.10, 0.00, 0.00)
1797328874.198 15249 15249 I SpaceTraveler: FRAME: 间隔=300 ms 帧体=1009 ms（本帧逻辑偏重） 明细：985ms@ST/companion、4ms@ST/advanceSession、3ms@ST/systemCruise、3ms@ST/warpShear、2ms@ST/cruiseSkyUpdate、2ms@ST/skyProxy、1ms@ST/cockpit、1ms@ST/updateHud、0ms@ST/furnitureGrab、0ms@ST/updateNavSphere、0ms@ST/renderTiers、0ms@ST/cruiseProximity
1797328885.055 15249 15249 I SpaceTraveler: DEBUG-CMD: 执行「media tap 0.5」→ media tap：仅沉浸播放页可用（当前为窗口态，先进入沉浸播放）
1797328885.295 15249 15249 I SpaceTraveler: DEBUG-CMD: 执行「media pinch」→ media pinch：仅沉浸播放页可用（当前为窗口态，先进入沉浸播放）
1797328885.680 15249 15249 I SpaceTraveler: DEBUG-CMD: 执行「media status」→ media status：browser state：模式=首页 进度=100% 标签=1 视频=0 导航=显示 可接管=0 首条=- 位置=- 在播=false ｜ 播放页：未打开
1797328889.192 15249 15249 I SpaceTraveler: DEBUG-CMD: 执行「route status」→ ROUTE · 运行=true 阶段=SEEKING 航点=1/1 天体=火星 动作=LAND 跳过=0 绕行=1段（飞门中） 接近阶段=IDLE 停靠=false
1797328891.640 15249 15249 I SpaceTraveler: DEBUG-CMD: 执行「route status」→ ROUTE · 运行=false
1797328918.286 16209 16209 I SpaceTraveler: FRAME: 间隔=533 ms 帧体=1440 ms（本帧逻辑偏重） 明细：1351ms@ST/portholeBuild、33ms@ST/updateHud、8ms@ST/advanceSession、6ms@ST/systemCruise、4ms@ST/furnitureGrab、3ms@ST/cruiseSkyUpdate、3ms@ST/skyProxy、2ms@ST/warpShear、1ms@ST/cruiseProximity、1ms@ST/updateNavSphere、1ms@ST/renderTiers、1ms@ST/cruiseSkyBodies
1797328935.449 16209 16209 I SpaceTraveler: FRAME: 间隔=650 ms 帧体=1082 ms（本帧逻辑偏重） 明细：1060ms@ST/systemCruise、1059ms@ST/cruiseSkyUpdate、1059ms@ST/skyProxy、3ms@ST/updateHud、2ms@ST/warpShear、2ms@ST/cockpit、1ms@ST/updateNavSphere、0ms@ST/renderTiers、0ms@ST/cruiseProximity、0ms@ST/skyOrientation、0ms@ST/sound、0ms@ST/furnitureGrab
1797328937.418 16209 16209 I SpaceTraveler: FRAME: 间隔=50 ms 帧体=1918 ms（本帧逻辑偏重） 明细：1908ms@ST/systemCruise、1907ms@ST/cruiseSkyUpdate、1907ms@ST/skyProxy、3ms@ST/updateHud、2ms@ST/cockpit、0ms@ST/updateNavSphere、0ms@ST/cruiseProximity、0ms@ST/renderTiers、0ms@ST/furnitureGrab、0ms@ST/skyOrientation、0ms@ST/warpShear、0ms@ST/starMap
1797328940.737 16209 16209 I SpaceTraveler: DEBUG-CMD: 执行「landing status」→ LANDING · 模式=FLIGHT 阶段=IDLE 地板=100.000m 锁存=false 下降中=false 悬停=— 判定=NO_TERRAIN 离地=NaNm 天体=— 杆位=0.500
1797328945.606 16209 16209 I SpaceTraveler: DEBUG-CMD: 执行「landing status」→ LANDING · 模式=FLIGHT 阶段=IDLE 地板=100.000m 锁存=false 下降中=false 悬停=— 判定=TOO_HIGH 离地=837.752m 天体=地球 杆位=0.500
1797328964.815 16209 16209 I SpaceTraveler: DEBUG-CMD: 执行「landing status」→ LANDING · 模式=LANDING 阶段=DESCENT 地板=5.000m 锁存=false 下降中=true 悬停=— 判定=READY 离地=10.124m 天体=地球 杆位=0.500
1797328966.531 16209 16209 I SpaceTraveler: DEBUG-CMD: 执行「landing status」→ LANDING · 模式=LANDING 阶段=DESCENT 地板=5.000m 锁存=false 下降中=true 悬停=— 判定=READY 离地=8.473m 天体=地球 杆位=0.500
1797328990.933 16836 16836 I SpaceTraveler: FRAME: 间隔=2067 ms 帧体=1112 ms（本帧逻辑偏重） 明细：223ms@ST/updateHud、204ms@ST/systemCruise、198ms@ST/portholeBuild、130ms@ST/starDustBake、127ms@ST/starDustSwap、70ms@ST/cruiseOrbitRings、69ms@ST/cruiseSkyUpdate、39ms@ST/galaxyBoundary、35ms@ST/furnitureGrab、18ms@ST/advanceSession、16ms@ST/skyImpostorSwap、15ms@ST/updateNavSphere
1797328992.400 16836 16836 I SpaceTraveler: FRAME: 间隔=1183 ms 帧体=1399 ms（本帧逻辑偏重） 明细：1298ms@ST/portholeBuild、51ms@ST/updateHud、9ms@ST/advanceSession、8ms@ST/systemCruise、4ms@ST/cruiseSkyUpdate、3ms@ST/skyProxy、1ms@ST/warpShear、1ms@ST/cruiseProximity、1ms@ST/cruiseSkyBodies、1ms@ST/renderTiers、1ms@ST/windowCull、1ms@ST/furnitureGrab
1797328993.620 16836 16836 I SpaceTraveler: FRAME: 间隔=1467 ms 帧体=1132 ms（本帧逻辑偏重） 明细：565ms@ST/updateHud、42ms@ST/starDustBake、33ms@ST/starDustSwap、29ms@ST/starDustUpload、15ms@ST/systemCruise、9ms@ST/starDustField、9ms@ST/cruiseSkyUpdate、8ms@ST/advanceSession、8ms@ST/skyProxy、6ms@ST/portholeBuild、5ms@ST/warpShear、3ms@ST/starDustModel
1797328997.374 16836 16836 I SpaceTraveler: FRAME: 间隔=717 ms 帧体=1622 ms（本帧逻辑偏重） 明细：1090ms@ST/systemCruise、1086ms@ST/cruiseSkyUpdate、1085ms@ST/skyProxy、501ms@ST/skyLayers、8ms@ST/advanceSession、4ms@ST/updateHud、1ms@ST/cruiseProximity、1ms@ST/furnitureGrab、1ms@ST/windowCull、1ms@ST/cruiseSkyBodies、1ms@ST/updateNavSphere、1ms@ST/renderTiers
1797328999.618 16836 16836 I SpaceTraveler: FRAME: 间隔=1617 ms 帧体=2239 ms（本帧逻辑偏重） 明细：2008ms@ST/systemCruise、2006ms@ST/cruiseSkyUpdate、2005ms@ST/skyProxy、200ms@ST/skyLayers、17ms@ST/updateHud、2ms@ST/advanceSession、1ms@ST/cruiseProximity、1ms@ST/renderTiers、1ms@ST/updateNavSphere、1ms@ST/starMap、1ms@ST/warpShear、1ms@ST/portholeFaceSide
1797329001.834 16836 16836 I SpaceTraveler: DEBUG-CMD: 执行「landing status」→ LANDING · 模式=FLIGHT 阶段=IDLE 地板=100.000m 锁存=false 下降中=false 悬停=— 判定=READY 离地=100.600m 天体=地球 杆位=0.500
1797329004.152 16836 16836 I SpaceTraveler: DEBUG-CMD: 执行「egress 出舱」→ egress：光滑球面降落模式下已关闭出舱
1797329015.414 16836 16836 I SpaceTraveler: DEBUG-CMD: 执行「landing status」→ LANDING · 模式=FLIGHT 阶段=IDLE 地板=100.000m 锁存=false 下降中=false 悬停=— 判定=READY 离地=100.600m 天体=地球 杆位=0.500
1797329016.977 16836 16836 I SpaceTraveler: DEBUG-CMD: 执行「landing takeoff」→ LANDING: 现在不是地表停靠（阶段=IDLE 锁存=false），起飞只在停靠后可用
1797329020.206 16836 16836 I SpaceTraveler: DEBUG-CMD: 执行「landing status」→ LANDING · 模式=FLIGHT 阶段=IDLE 地板=100.000m 锁存=false 下降中=false 悬停=— 判定=READY 离地=100.600m 天体=地球 杆位=0.500
1797329031.492 16836 16836 I SpaceTraveler: WARP-APPROACH: 段表=含换天（贴脸→拉线→白闪→换天） 目标=galaxy:approach-demo
1797329031.494 16836 16836 I SpaceTraveler: WARP-APPROACH: 段=光点（剩余 9.99 s / 模型=false 类型=星系 世界=false 可见=false / 未摆位 距离 9.2 m / 放大 0.01× 填充 0.00 / 透镜=1.9411764 / 光斑 0.0° @ 0.00）
1797329034.790 16836 16836 I SpaceTraveler: WARP-APPROACH: 模型已收起并释放（下一次逼近重新烘）
1797329036.965 16836 16836 I SpaceTraveler: GALAXY-DEPARTURE: 模型就绪 星系=galaxy:Milky Way 方位=(-0.05, 0.21, -0.98) 世界=true
1797329045.264 16836 16836 I SpaceTraveler: FRAME: 间隔=200 ms 帧体=3797 ms（本帧逻辑偏重） 明细：3755ms@ST/skyLayers、6ms@ST/skyBackdrop、5ms@ST/advanceSession、3ms@ST/warpShear、3ms@ST/updateHud、2ms@ST/cockpit、1ms@ST/renderTiers、1ms@ST/worldContentTier、0ms@ST/updateNavSphere、0ms@ST/furnitureGrab、0ms@ST/systemCruise、0ms@ST/starMap
1797329046.634 16836 16836 I SpaceTraveler: GALAXY-DEPARTURE: 模型就绪 星系=galaxy:Milky Way 方位=(-0.00, -0.00, 1.00) 世界=true
1797329051.162 16836 16836 I SpaceTraveler: FRAME: 间隔=67 ms 帧体=2303 ms（本帧逻辑偏重） 明细：339ms@ST/skyLayers、92ms@ST/systemCruise、88ms@ST/cruiseSkyUpdate、5ms@ST/cockpit、5ms@ST/warpShear、5ms@ST/galaxyDeparture、2ms@ST/updateHud、2ms@ST/cruiseProximity、1ms@ST/starAnimation、1ms@ST/skyOrientation、1ms@ST/sound、0ms@ST/renderTiers
```
