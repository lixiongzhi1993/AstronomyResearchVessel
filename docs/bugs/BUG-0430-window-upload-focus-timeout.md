# BUG-0430 · 首次创建舷窗网格时权限焦点回调超时

| 项 | 信息 |
| --- | --- |
| 发现 | 2026-12-26，PICO 6.3.0 模拟器，独立首装 v1.0.2（14） |
| 影响 | 首窗装配期间，麦克风权限窗退回应用时出现一次系统无响应提示 |
| 设计 | [舷窗编辑器 §9.1、§11.4](../design/porthole-editor.md) 与[帧调度 §13](../design/frame-scheduling.md) |
| 证据 | [系统记录](../../artifacts/rc102-stability-1226/hands/release/first-lastanr.txt) · [原始堆栈](../../artifacts/rc102-stability-1226/hands/release/first-anr.txt) · [按该包映射还原的主线程](../../artifacts/rc102-stability-1226/hands/release/top-unmapped.log) |

## 触发与证据

原包 SHA-256 前缀 `2df10a68`。首装选择跳过教程、允许空间数据、拒绝录音。Android 记录 PID 5204 的 `FocusEvent(hasFocus=true)` 等待超过 5 秒。手势授权步骤读取到的是系统无响应框。原始失败保留，恢复权限、随后进入场景均不抵消本次异常。

同期空间运行时的 `lastRenderTime` 停在 189847。应用单帧执行 17018 ms，窗框约 16994 ms。系统线程栈显示主线程在 `PortholeScene.pumpPendingBuilds → PortholeVisual.updateBand → PortholeSurface.uploadWindowMesh → MeshResource.createWithMeshModel` 内等待原生条件变量。后台 JPEG 创建和轨道网格准备也分别耗时 16887 ms 和 17481 ms。几个调用并发等待，不能把这几项相加，更不能仅凭同时发生认定 JPEG 引发了停渲染。

第二台空白 6.3 实例同版首装正常。后续外部强停应用后，空间运行时 PID 1485 发生看门狗自重启，多个系统程序一同退出。恢复后重试，拒绝和同进程恢复手眼均可入舱。见[运行时日志](../../artifacts/rc102-stability-1226/handsB/release/second-active.log)。此例单列。尚不能判定引擎内部停顿是由哪个驱动或渲染任务触发。

## 处理

原有分帧方案拆开了建树、窗面、材质、窗框，同一次原生创建仍可卡住主线程。首次布置阶段现在只为队首的真实舷窗准备玻璃面与实体框。工作线程使用完整几何和包围盒，主线程逐帧轮询结果并绑定实体。局部几何按三角形复核。记录变更或舞台销毁时使旧请求失效，上传只完成一半也会回收。保留媒体回舱专用网格和编辑时的原地替换。未降低分辨率和几何精度。

此处处理的是应用等待路径。它不能消除运行时停渲染，也不保证应用中其他原生操作有固定的最长耗时。若加载超时后才取得扫描结果，已离开首装阶段的普通建窗仍按原逻辑执行。异常路径允许回到原创建逻辑。

## 验证

- [InitialWindowMeshesTest](../../app/src/test/java/com/spacetraveler/window/render/InitialWindowMeshesTest.kt) 覆盖连续 1500 次轮询、更新样式、锚点变化、在途销毁、半成品失败回收与空轮廓，并检查完整几何的接收。测试模拟未完成的任务，不依赖模拟器复现一次 17 秒停顿。
- 修复后的签名包前缀 `19c72dea`。6.2.1 首装收到 `PortholeFace_1` 和 `PortholeBand_1`，窗面、窗框绑定分别耗时 55、29 ms，正常处理权限和揭幕。见[新原包日志](../../artifacts/rc102-stability-1226/candidate/release/live.log)和[事件记录](../../artifacts/rc102-stability-1226/candidate/release/events.log)。

- 同一签名包在全新 PICO 6.3 实例 5616 上拒绝麦克风后正常进入座舱，首窗面与窗框在后台创建，主线程装配耗时分别为 67、42 ms。完成 HUD 捏合和驾驶抓握后，系统 [lastanr](../../artifacts/rc102-stability-1226/handsV/release/last-anr.txt) 为空。仅说明本次冷启未再复现，未验证运行时所有阻塞点。
