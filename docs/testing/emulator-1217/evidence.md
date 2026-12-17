# 运行证据摘录 · 2026-12-17

仅保留本项目日志与相关调用，时间为模拟器 UTC+8。完整原始文件在工作区 .tmp-qa1217，未随文档分发。

## 系统 ANR 事件

```text
09:14:24.135 : [0,5272,com.spacetraveler:tab23,684244550,Process ProcessRecord{dfd132f 5272:com.spacetraveler:tab23/u0a97 PRSmt{ff13ac5 p:0 rp:5272 t:null sa:0 usps:2 sps:19 kt:0 fs:0 inSfile:false freezeBlockFlags:0 pendingInstallProviderCount:0 fm:INVALID}} failed to complete startup]
09:53:03.454 : [0,13226,com.spacetraveler,686341702,Input dispatching timed out (bc8ecf3 Sys2996:com.spacetraveler/com.spacetraveler.platform.LaunchActivity is not responding. Waited 5000ms for FocusEvent(hasFocus=true), seq=225.).]

AndroidUI 线程栈（摘录）
"AndroidUI" sysTid=13226
kotlinx.coroutines.BlockingCoroutine.joinBlocking+400
kotlinx.coroutines.BuildersKt__BuildersKt.runBlocking+621
com.pico.spatial.core.ecs.resource.ShaderGraphMaterial.setParameter
com.spacetraveler.surface.adapter.PlanetSurfaceShaderSurface.applyParameters
com.spacetraveler.surface.adapter.PlanetSurfaceShaderSurface.updateDisc
com.spacetraveler.porthole.PortholeSpace.updatePlanetSphereProxies+6540
com.spacetraveler.porthole.PortholeSpace.updateCruiseSkyBodies
com.spacetraveler.tablet.PortholeEditorHost.advanceSystemCruise+31244
com.spacetraveler.tablet.PortholeEditorHost.advanceFlight+12515
com.spacetraveler.content.UniverseStageKt$UniverseStage$17.invokeSuspend$lambda$0

tab23 线程采集

"etraveler:tab23" sysTid=5272
libdebuggerd_client: poll timeout expired
```

## 冷启动与航行日志

```text
clean
09:16:52.268 pid=4979 SKY-QUALITY: 贴图注册偏慢 42906ms 档=stars/home_galaxy_equirect_4096.jpg 线程=DefaultDispatcher-worker-5
09:17:25.150 pid=4979 FRAME: 间隔=5383 ms 帧体=3577 ms（本帧逻辑偏重） 明细：6ms@ST/advanceSession、4ms@ST/systemCruise、4ms@ST/warpShear、2ms@ST/cruiseSkyUpdate、2ms@ST/furnitureGrab、1ms@ST/skyProxy、1ms@ST/updateHud、1ms@ST/renderTiers、1ms@ST/cruiseProximity、0ms@ST/updateNavSphere、0ms@ST/cruiseSkyBodies、0ms@ST/starMap
09:17:25.482 pid=4979 NECTAR: 已生成 @ (0.46, -30.00, 0.16) 花瓣节点=true 花蕊节点=true
09:17:25.486 pid=4979 NECTAR: 已生成 @ (0.46, -30.00, 0.16) 花瓣节点=true 花蕊节点=true
09:18:12.703 pid=6383 SKY-QUALITY: 贴图注册偏慢 9379ms 档=stars/home_galaxy_equirect_4096.jpg 线程=main
09:18:26.300 pid=6383 FRAME: 间隔=1533 ms 帧体=3295 ms（本帧逻辑偏重） 明细：2052ms@ST/systemCruise、1844ms@ST/cruiseSkyUpdate、1843ms@ST/skyProxy、1179ms@ST/portholeBuild、203ms@ST/cruiseOrbitRings、28ms@ST/updateHud、9ms@ST/advanceSession、3ms@ST/cruiseOrbitModel、3ms@ST/cruiseLight、2ms@ST/updateNavSphere、2ms@ST/renderTiers、1ms@ST/furnitureGrab
09:18:31.834 pid=6383 FRAME: 间隔=3683 ms 帧体=5146 ms（本帧逻辑偏重） 明细：3386ms@ST/systemCruise、3358ms@ST/cruiseSkyUpdate、3357ms@ST/skyProxy、1151ms@ST/skyLayers、579ms@ST/updateHud、25ms@ST/cruiseOrbitRings、5ms@ST/advanceSession、3ms@ST/grabVolume、2ms@ST/cruiseProximity、1ms@ST/cruiseOrbitModel、1ms@ST/renderTiers、1ms@ST/furnitureGrab
09:19:42.614 pid=6383 FRAME: 间隔=233 ms 帧体=8003 ms（本帧逻辑偏重） 明细：7981ms@ST/skyLayers、4ms@ST/advanceSession、3ms@ST/updateHud、2ms@ST/warpShear、1ms@ST/renderTiers、1ms@ST/updateNavSphere、1ms@ST/furnitureGrab、1ms@ST/starMap、0ms@ST/skyBackdrop、0ms@ST/systemCruise、0ms@ST/grabArbitration、0ms@ST/skyFollow
09:19:42.700 pid=6383 DEBUG-CMD: 执行「galaxy boundary cross」→ GALAXY-BOUNDARY: 已按盘外规则清层级（星系=galaxy:Milky Way → 团外深空），下一帧应看到离别开始
09:20:01.344 pid=7128 SKY-QUALITY: 贴图注册偏慢 9808ms 档=stars/home_galaxy_equirect_4096.jpg 线程=main
09:20:19.123 pid=7128 FRAME: 间隔=2833 ms 帧体=3496 ms（本帧逻辑偏重） 明细：1685ms@ST/skyLayers、1163ms@ST/updateHud、598ms@ST/systemCruise、588ms@ST/cruiseOrbitRings、11ms@ST/advanceSession、5ms@ST/cruiseSkyUpdate、4ms@ST/skyProxy、4ms@ST/updateNavSphere、4ms@ST/warpShear、2ms@ST/cruiseOrbitModel、2ms@ST/furnitureGrab、1ms@ST/cruiseProximity
09:20:23.791 pid=7128 FRAME: 间隔=3767 ms 帧体=4587 ms（本帧逻辑偏重） 明细：4018ms@ST/systemCruise、4007ms@ST/cruiseSkyUpdate、4006ms@ST/skyProxy、392ms@ST/skyLayers、100ms@ST/updateNavSphere、18ms@ST/updateHud、15ms@ST/advanceSession、4ms@ST/warpShear、3ms@ST/cruiseProximity、3ms@ST/grabVolume、1ms@ST/cruiseSkyBodies、1ms@ST/starMap
09:22:34.197 pid=7128 WARP-WAYPOINT: 到达 星系群 PGC 1014（GALAXY_CLUSTER） → 下一级 (虚拟)未知星系-II-J054506-391157-KKJ10（GALAXY） · 档位降到 星区跃迁 · 速度 54153221225052.5 km/s · 原因 「星系团」是航点：降档到「星系内跃迁」，转向「(虚拟)未知星系-II-J054506-391157-KKJ10」
09:22:57.395 pid=7128 WARP-WAYPOINT: 到达 (虚拟)未知星系-II-J054506-391157-KKJ10（GALAXY） → 下一级 (虚拟)未知行星系-III-J054521-385740-30M1X（PLANETARY_SYSTEM） · 档位降到 恒星际跃迁 · 速度 5203401759919.4 km/s · 原因 「星系」是航点：降档到「恒星际跃迁」，转向「(虚拟)未知行星系-III-J054521-385740-30M1X」
09:23:01.153 pid=7128 ARRIVAL-PRELOAD: 落点天体就绪（后台） chart:group/1014/g0/s4 黑洞 · 2 颗行星 天体=3 抵达距=0.0000AU 真天体=隐藏
09:23:01.231 pid=7128 FRAME: 间隔=283 ms 帧体=3480 ms（本帧逻辑偏重） 明细：2215ms@ST/preloadBodies、1178ms@ST/skyLayers、30ms@ST/warpShear、27ms@ST/starAnimation、19ms@ST/redshiftCurtainUpload、7ms@ST/redshiftCurtainBuild、5ms@ST/advanceSession、4ms@ST/updateHud、1ms@ST/furnitureGrab、1ms@ST/updateNavSphere、1ms@ST/skyBackdrop、1ms@ST/skyOrientation
profile
09:24:47.379 pid=8196 SKY-QUALITY: 贴图注册偏慢 10828ms 档=stars/home_galaxy_equirect_4096.jpg 线程=main
09:25:03.303 pid=8196 FRAME: 间隔=2567 ms 帧体=4328 ms（本帧逻辑偏重） 明细：2371ms@ST/systemCruise、2069ms@ST/cruiseSkyUpdate、2068ms@ST/skyProxy、1817ms@ST/portholeBuild、296ms@ST/cruiseOrbitRings、82ms@ST/updateHud、4ms@ST/furnitureGrab、3ms@ST/cruiseOrbitModel、3ms@ST/advanceSession、3ms@ST/warpShear、2ms@ST/cruiseProximity、2ms@ST/updateNavSphere
09:25:09.138 pid=8196 FRAME: 间隔=4483 ms 帧体=5668 ms（本帧逻辑偏重） 明细：3490ms@ST/systemCruise、3368ms@ST/cruiseSkyUpdate、3367ms@ST/skyProxy、1213ms@ST/skyLayers、922ms@ST/updateHud、118ms@ST/cruiseOrbitRings、3ms@ST/warpShear、2ms@ST/furnitureGrab、2ms@ST/cruiseProximity、1ms@ST/renderTiers、1ms@ST/updateNavSphere、1ms@ST/cruiseOrbitModel
09:29:14.695 pid=9286 SKY-QUALITY: 贴图注册偏慢 8739ms 档=stars/home_galaxy_equirect_4096.jpg 线程=main
09:29:29.578 pid=9286 FRAME: 间隔=2200 ms 帧体=3649 ms（本帧逻辑偏重） 明细：2089ms@ST/systemCruise、1940ms@ST/cruiseSkyUpdate、1940ms@ST/skyProxy、1488ms@ST/portholeBuild、143ms@ST/cruiseOrbitRings、25ms@ST/updateHud、10ms@ST/advanceSession、3ms@ST/furnitureGrab、2ms@ST/updateNavSphere、2ms@ST/cruiseOrbitModel、2ms@ST/cruiseProximity、1ms@ST/portholeFaceSide
09:29:35.347 pid=9286 FRAME: 间隔=3817 ms 帧体=5606 ms（本帧逻辑偏重） 明细：3271ms@ST/systemCruise、3067ms@ST/cruiseSkyUpdate、3067ms@ST/skyProxy、1359ms@ST/skyLayers、929ms@ST/updateHud、200ms@ST/cruiseOrbitRings、9ms@ST/advanceSession、5ms@ST/grabVolume、3ms@ST/furnitureGrab、2ms@ST/warpShear、2ms@ST/updateNavSphere、1ms@ST/cruiseProximity
09:31:59.857 pid=9286 WARP-WAYPOINT: 到达 星系群 PGC 64054（GALAXY_CLUSTER） → 下一级 (虚拟)未知星系-II-J095603-314054-CXXKT（GALAXY） · 档位降到 星系内跃迁 · 速度 563670321556364.1 km/s · 原因 「星系团」是航点：降档到「星系际跃迁」，转向「(虚拟)未知星系-II-J095603-314054-CXXKT」
09:33:13.935 pid=9286 WARP-WAYPOINT: 到达 (虚拟)未知星系-II-J095603-314054-CXXKT（GALAXY） → 下一级 (虚拟)未知行星系-III-J095557-314259-H4HP3（PLANETARY_SYSTEM） · 档位降到 恒星际跃迁 · 速度 5203401759919.4 km/s · 原因 「星系」是航点：降档到「恒星际跃迁」，转向「(虚拟)未知行星系-III-J095557-314259-H4HP3」
09:33:16.547 pid=9286 ARRIVAL-PRELOAD: 落点天体就绪（后台） chart:group/64054/g0/s5 中子星 · 1 颗行星 天体=2 抵达距=0.0000AU 真天体=隐藏
retest
09:49:28.829 pid=12281 SKY-QUALITY: 贴图注册偏慢 11627ms 档=stars/home_galaxy_equirect_4096.jpg 线程=main
09:49:46.147 pid=12281 FRAME: 间隔=2767 ms 帧体=3754 ms（本帧逻辑偏重） 明细：1355ms@ST/systemCruise、950ms@ST/portholeBuild、932ms@ST/cruiseSkyUpdate、891ms@ST/skyProxy、581ms@ST/updateHud、241ms@ST/cruiseProximity、154ms@ST/cruiseOrbitRings、96ms@ST/grabVolume、46ms@ST/starMap、30ms@ST/skyImpostorSwap、29ms@ST/furnitureGrab、29ms@ST/telescope
09:49:50.928 pid=12281 FRAME: 间隔=3883 ms 帧体=4651 ms（本帧逻辑偏重） 明细：2807ms@ST/systemCruise、2555ms@ST/cruiseSkyUpdate、2554ms@ST/skyProxy、1679ms@ST/portholeBuild、245ms@ST/cruiseOrbitRings、91ms@ST/updateHud、8ms@ST/furnitureGrab、4ms@ST/updateNavSphere、3ms@ST/warpShear、3ms@ST/cruiseOrbitModel、2ms@ST/cruiseProximity、2ms@ST/renderTiers
09:49:56.658 pid=12281 FRAME: 间隔=4867 ms 帧体=5505 ms（本帧逻辑偏重） 明细：3947ms@ST/systemCruise、3825ms@ST/cruiseSkyUpdate、3824ms@ST/skyProxy、1447ms@ST/skyLayers、118ms@ST/cruiseOrbitRings、58ms@ST/updateHud、4ms@ST/warpShear、2ms@ST/grabVolume、2ms@ST/updateNavSphere、2ms@ST/cruiseOrbitModel、2ms@ST/cruiseProximity、1ms@ST/furnitureGrab
09:51:27.442 pid=12281 FRAME: 间隔=267 ms 帧体=4253 ms（本帧逻辑偏重） 明细：9ms@ST/systemCruise、5ms@ST/cruiseSkyUpdate、4ms@ST/skyProxy、3ms@ST/updateHud、2ms@ST/warpShear、1ms@ST/cruiseSkyBodies、1ms@ST/cruiseProximity、1ms@ST/furnitureGrab、0ms@ST/advanceSession、0ms@ST/updateNavSphere、0ms@ST/cruiseLight、0ms@ST/grabArbitration
09:51:28.103 pid=12281 NECTAR: 已生成 @ (0.46, -30.00, 0.16) 花瓣节点=true 花蕊节点=true
09:52:44.516 pid=13226 SKY-QUALITY: 贴图注册偏慢 10922ms 档=stars/home_galaxy_equirect_4096.jpg 线程=main
09:53:03.815 pid=13226 FRAME: 间隔=3000 ms 帧体=5380 ms（本帧逻辑偏重） 明细：3968ms@ST/systemCruise、3930ms@ST/cruiseSkyUpdate、3929ms@ST/skyProxy、953ms@ST/skyLayers、425ms@ST/updateHud、32ms@ST/cruiseOrbitRings、9ms@ST/grabVolume、2ms@ST/warpShear、2ms@ST/cruiseProximity、1ms@ST/cruiseSkyBodies、1ms@ST/cruiseOrbitModel、1ms@ST/renderTiers
09:53:32.995 pid=830 some avg10=0.00 avg60=0.00 avg300=0.00 total=156470
09:53:32.995 pid=830 some avg10=85.20 avg60=76.50 avg300=60.11 total=1508313469
09:53:32.995 pid=830 some avg10=0.03 avg60=0.11 avg300=0.12 total=24454694
09:55:29.790 pid=13226 WARP-WAYPOINT: 到达 星系群 PGC 1014（GALAXY_CLUSTER） → 下一级 (虚拟)未知星系-II-J054506-391157-KKJ10（GALAXY） · 档位降到 星区跃迁 · 速度 54153221225052.5 km/s · 原因 「星系团」是航点：降档到「星系内跃迁」，转向「(虚拟)未知星系-II-J054506-391157-KKJ10」
09:55:52.880 pid=13226 WARP-WAYPOINT: 到达 (虚拟)未知星系-II-J054506-391157-KKJ10（GALAXY） → 下一级 (虚拟)未知行星系-III-J054521-385740-30M1X（PLANETARY_SYSTEM） · 档位降到 恒星际跃迁 · 速度 5203401759919.4 km/s · 原因 「星系」是航点：降档到「恒星际跃迁」，转向「(虚拟)未知行星系-III-J054521-385740-30M1X」
09:55:58.069 pid=13226 ARRIVAL-PRELOAD: 落点天体就绪（后台） chart:group/1014/g0/s4 黑洞 · 2 颗行星 天体=3 抵达距=0.0000AU 真天体=隐藏
09:55:58.242 pid=13226 FRAME: 间隔=433 ms 帧体=4740 ms（本帧逻辑偏重） 明细：3140ms@ST/preloadBodies、1410ms@ST/skyLayers、57ms@ST/starAnimation、44ms@ST/updateHud、40ms@ST/warpShear、17ms@ST/redshiftCurtainUpload、17ms@ST/redshiftCurtainBuild、5ms@ST/portholeSave、3ms@ST/skyBackdrop、3ms@ST/skyOrientation、2ms@ST/updateNavSphere、1ms@ST/advanceSession
unmodified
10:37:05.003 pid=19901 SKY-QUALITY: 贴图注册偏慢 5350ms 档=stars/home_galaxy_equirect_4096.jpg 线程=main
10:37:21.005 pid=19901 FRAME: 间隔=1800 ms 帧体=3689 ms（本帧逻辑偏重） 明细：2033ms@ST/systemCruise、1957ms@ST/cruiseSkyUpdate、1957ms@ST/skyProxy、1068ms@ST/updateHud、565ms@ST/skyLayers、74ms@ST/cruiseOrbitRings、3ms@ST/warpShear、2ms@ST/grabVolume、1ms@ST/cruiseOrbitModel、1ms@ST/renderTiers、1ms@ST/cruiseProximity、1ms@ST/advanceSession
10:38:13.404 pid=20487 SKY-QUALITY: 贴图注册偏慢 5650ms 档=stars/home_galaxy_equirect_4096.jpg 线程=main
10:38:28.620 pid=20487 FRAME: 间隔=1400 ms 帧体=3272 ms（本帧逻辑偏重） 明细：2047ms@ST/systemCruise、2027ms@ST/cruiseSkyUpdate、2026ms@ST/skyProxy、697ms@ST/skyLayers、515ms@ST/updateHud、17ms@ST/cruiseOrbitRings、1ms@ST/grabVolume、1ms@ST/cruiseProximity、1ms@ST/updateNavSphere、1ms@ST/cruiseOrbitModel、1ms@ST/renderTiers、1ms@ST/furnitureGrab
10:38:48.848 pid=20487 NECTAR: 已生成 @ (0.78, 1.57, -0.13) 花瓣节点=true 花蕊节点=true
```

## 未插桩 debug 冷启 U00 的 atrace

以主线程 TID 19901 的 begin / end 嵌套配对，调度切换与唤醒事件估算各状态累计毫秒。时间为设备单调时钟秒，父子切片不相加。采集命令为 `atrace --async_start -b 32768 -a com.spacetraveler sched view dalvik`，中途 `--async_dump -z`，结束 `--async_stop -z`。仅使用 first.atrace，另一段 second.atrace 不完整，未参与判断。

```text
b'# tracer: nop\n#\n# entries-in-buffer/entries-written: 1123648/1123648   #P:4\n#\n#                     '
Counter({b'19901': 179})
b'CreateTextureFromBitmap' 5235.284 5340 {'runnable': 75, 'cpu': 5241, 'sleep': 24}
b'Choreographer#doFrame 2324492' 5252.938 3695 {'runnable': 46, 'cpu': 2442, 'sleep': 1207}
b'Choreographer#doFrame - resync' 5252.939 3692 {'runnable': 46, 'cpu': 2439, 'sleep': 1207}
b'ST/skyProxy' 5253.512 1957 {'runnable': 43, 'cpu': 1905, 'sleep': 9}
b'CreateTextureFromBitmap' 5253.513 1949 {'runnable': 40, 'cpu': 1900, 'sleep': 9}
b'Choreographer#doFrame 2324205' 5251.136 1783 {'runnable': 4, 'cpu': 1147, 'sleep': 632}
b'Choreographer#doFrame - resync' 5251.142 1774 {'runnable': 4, 'cpu': 1139, 'sleep': 632}
b'Choreographer#doFrame 2322732' 5248.586 1481 {'runnable': 16, 'cpu': 543, 'sleep': 922}
b'Choreographer#doFrame - resync' 5248.587 1478 {'runnable': 16, 'cpu': 540, 'sleep': 922}
b'ST/updateHud' 5255.559 1068 {'runnable': 0, 'cpu': 39, 'sleep': 1028}
b'ST/skyProxy' 5251.677 1058 {'runnable': 2, 'cpu': 1002, 'sleep': 55}
b'CreateTextureFromBitmap' 5251.679 1038 {'runnable': 1, 'cpu': 996, 'sleep': 41}
b'Choreographer#doFrame 2321861' 5246.21 929 {'runnable': 3, 'cpu': 820, 'sleep': 106}
```

## 原版资源窗口与补测

```text
clean   请求=427  状态={200: 422, 400: 1, 0: 4}  仅排队=16
L2 ok: bird mic status
STT：状态=缺录音权限 在听=否 最终=0 局部=0 失败=1 服务=默认
M8 ok: media pinch
media pinch：仅沉浸播放页可用（当前为窗口态，先进入沉浸播放）
M8 ok: media theater off
browser theater：导航收起（影院） 模式=首页 进度=100% 标签=1 视频=0 导航=收起(影院)
J1 ok: landing start
LANDING: 暂时不能开始（脚下没有解析地形；下一帧再试）
H3 ok: target lock galaxy:Milky Way
失败：未找到匹配「galaxy:Milky Way」的目标（先发 `target find galaxy:Milky Way` 看看有哪些）
W2 ok: route draft
ROUTE-DRAFT · 航点=1 运行=true 阶段=SEEKING 航点=1/1 跳过=0 · 1.星系群 PGC 1014(FLYBY)
profile   请求=129  状态={0: 8, 200: 121}  仅排队=9
T26 ok: target lock 星系群 PGC 1014
失败：飞行会话还没建好（场景未就绪）
T27 ok: route status（已排队，pending=2，下一帧执行；本次未在 1800 ms 内执行）
T27 ok: route status
ROUTE · 运行=true 阶段=SEEKING 航点=1/1 天体=星系群 PGC 64054 动作=FLYBY 跳过=0 接近阶段=IDLE 停靠=false
T28 ok: route draft
ROUTE-DRAFT · 航点=1 运行=true 阶段=SEEKING 航点=1/1 跳过=0 · 1.星系群 PGC 64054(FLYBY)
retest   请求=178  状态={0: 8, 200: 170}  仅排队=11
S04 ok: starmap status
STARMAP 沙盘 · 还没建（星表=就绪 内容=未接）
S09 ok: music bodies
music：收藏库 5 颗
  · 巨渊 [3b1ee363] tier=7 无唱片 草稿=1 首
  · 灰原 [b345d0c2] tier=4 唱片=7e83a858 草稿=0 首
  · 赤砂 [9764383c] tier=5 无唱片 草稿=1 首
  · 故乡 [209595c0] tier=5 无唱片 草稿=1 首
  · 地球 [b83a26ac] tier=5 唱片=2cfc7bf8 草稿=0 首
S10 ok: surface where
SURFACE：天体=地球 纬度=+23.0000° 经度=10.0000° 离地=100.0m（离面=100.0m，接触面高=0.0m）表面带=否（半角=89.68°，用 `land <高度m>` 贴上去） 档位=SUBLIGHT 着陆=未着陆
  航向=10.00° 俯仰=-0.00° 翻滚=-0.00°
control   请求=40  状态={200: 40}  仅排队=1
V10 ok: bird bloom on
bird：场景里没有天星花蜜
V12 ok: music play 2cfc7bf8
music：这张唱片不在轨道上
unmodified   请求=34  状态={0: 3, 200: 31}  仅排队=4
U01 ok: res
RES: CPU 单核=87.7% 整机=21.9%（4 核）窗口=1.12s 线程=101 峰值单核=100.2%
RES: 内存 PSS=564.7MB（Java=83.8 Native=92.8 图形=0.0）RSS=1029.7MB 峰值RSS=1033.1MB 峰值PSS=577.4MB
RES: 帧 样本=240 间隔均=48.1ms p95=83.3 最大=400.0 帧体均=14.2ms 最大=70.8 → 20.8fps 本段最长间隔=400.0ms
RES: GPU 占用=不可用（无厂商计数节点，模拟器即此类）图形内存=0.0MB
RES: 热线程 AndroidUI=50.9% Jit thread pool=10.4% HeapTaskDaemon=6.8% process-resourc=6.4% DefaultDispatch=4.0%
RES: 兄弟进程合=4.5% com.spacetraveler:tab26(pid 20227)=4.5%
U03 ok: bird status
bird：在场=true 位置=(0.98, 1.63, -0.33) 任务=栖杆休息 饥饿=99/100.0（吃饱） 静音剩=0s 花@(0.78, 1.57, -0.13 平放=否 状态=盛开) 花蜜=118/200.0 栖杆=true 手势=无 声音=振翅静(0.00) 已载入=4/6 最近鸟鸣=birdChirpHappy STT：状态=缺录音权限 在听=否 最终=0 局部=0 失败=1 服务=默认
U03 ok: bird status
bird：在场=true 位置=(0.97, 1.65, -0.31) 任务=去花 饥饿=99/100.0（吃饱） 静音剩=0s 花@(0.78, 1.57, -0.13 平放=否 状态=盛开) 花蜜=118/200.0 栖杆=true 手势=无 声音=振翅响(0.00) 已载入=4/6 最近鸟鸣=birdChirpHungry STT：状态=缺录音权限 在听=否 最终=0 局部=0 失败=1 服务=默认
```
