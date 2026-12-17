# BUG-0399 · 冷启动进舱焦点超时，主线程连续创建和绑定纹理

| 项 | 值 |
|---|---|
| 日期与状态 | 2026-12-17 · P0 保留发布阻塞，已修正主线程创建路径，待真机验收 |
| 复现 | PICO 模拟器主进程 ANR 1 次，另有多次秒级卡顿。真机未验证 |
| 影响 | 进入地球轨道时界面不响应。系统输入事件超过 5 秒 |
| 证据 | [系统事件、线程栈及原版跟踪](../testing/emulator-1217/evidence.md)、[性能分析](../testing/emulator-1217/report.md) |

## 复现与定位（修前）

1. 使用只读 PICO AVD、debug，保留默认地球开局。在[复测 S11](../testing/emulator-1217/retest.txt) 经进程重启、OPEN_STAGE 直接进舱，观察首个窗面和地球资源建立。此时尚未开始跨团飞行。
2. 09:53:03.454，PID 13226 的 LaunchActivity 等待 FocusEvent 5000 ms。主线程 77 帧耗时 2872 ms，78 帧耗时 5380 ms，后者包含 skyProxy 3929 ms、skyLayers 953 ms、updateHud 425 ms。79 帧间隔 7183 ms。系统抓栈存在延迟，AndroidUI 在 ShaderGraphMaterial.setParameter 内 runBlocking 等待。恢复后航线可以继续。
3. [圆面更新](../../app/src/main/java/com/spacetraveler/porthole/PortholeSpace.kt#L4554) 在帧回调里[绑定地表纹理](../../app/src/main/java/com/spacetraveler/surface/adapter/PlanetSurfaceShaderSurface.kt#L1010)。[地球反照率](../../app/src/main/java/com/spacetraveler/surface/adapter/EarthAlbedoTexture.kt#L40) 在修前版本的 pollTexture 延迟了位图准备，但拿到位图后仍同步创建资源。未插桩 U00 的两次 skyProxy 内 CreateTextureFromBitmap 分别占 1038、1949 ms。不能将 ANR 全部归给单次 setParameter。
4. 同一启动链更早还有[星空注册](../../app/src/main/java/com/spacetraveler/content/UniverseStage.kt#L1379)，S11 在 09:52:44.516 已完成。U00/U02 此步分别 5350/5650 ms，本次原版复测未新增系统 ANR。与历史 [BUG-0213](BUG-0213-preset-switch-occasionally-blocks-main-thread.md) 的热切换分开处理。当前无证据指向着色器编译器 OOM。

## 2026-12-17 修正与复测

- 两种入口都由 [UniverseStage](../../app/src/main/java/com/spacetraveler/content/UniverseStage.kt#L287) 在后台准备银河图，取消时回收。正常开场把首次挂载与飞行更新分到不同回调。[地球双图](../../app/src/main/java/com/spacetraveler/surface/adapter/DeferredSurfaceTexture.kt) 串行解码、翻行和注册，空间线程每帧至多接收一个新句柄。独占天空网格在后台逐层创建，挂载和材质绑定仍在空间线程。
- [启动回归记录](../testing/streaming-1217/report.md) 分四个版本，共 44 次进程冷启。前两版各测直达和开场各 10 次，地形调整版与透镜调整版各测每入口 1 次。44 次均见一次 4096×2048 后台注册、两张地球贴图、四组绑定与状态成功，系统事件未见 ANR 或崩溃。开场走测试入口触发真实进入回调，未验证手柄操作。
- 第二版日志中直达和开场的最长采样帧体仍达 2500 / 2726 ms。地形调整版两次为 1519 / 2000 ms。最终版两次为 1102 / 2769 ms。采样无法排除更长停顿，也无法证明系统焦点阻塞彻底消失。等待后台任务仍影响可交互时间，SDK 绑定、HUD、挂载与调度仍需拆解。
- 按[实施方案](../plans/2026-12-17-frame-streaming.md) 继续追踪。真机两种入口各 10 次，检查焦点、连续主线程占用、首次显示与可交互、地球朝向、黑窗和手柄输入。主线程仍有秒级阻塞时保持打开。独立跟踪 [BUG-0400](BUG-0400-browser-process-start-anr.md)。
