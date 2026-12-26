# 非阻塞渲染策略审查

**结论为局部生效。** 同一场景的动态天图、行星球面采样和沉浸式星图的日常菜单更新保留了异步交接。帧内仍有直接创建或替换网格、换绑材质等同步工作。无法保证应用逻辑超时后头显继续以目标频率刷新旧画面。

本次按[最初修改记录](../../changes/2026-12-07-frame-data-decoupling.md)及[帧数据契约 §2、§8](../../design/frame-data-contract.md)审查当前工作区，复用 [Debug v1.0.2 的模拟器记录](report.md)，另做 JVM 测试。未改运行代码，未重新启动模拟器或连接物理头显。星图仅检查沉浸式入口。

## 原策略保护什么

[舱内帧循环](../../../app/src/main/java/com/spacetraveler/content/UniverseStage.kt#L515)依次调用开场更新、飞行推进和眼位跟随。[飞行推进](../../../app/src/main/java/com/spacetraveler/tablet/PortholeEditorHost.kt#L18987)内又有巡航、天空跟随、朝向、导航球和 HUD 更新。应用在新数据未就绪时保留可用的旧图或网格，让本次场景更新继续。视点、飞船姿态等可以变化。应用层没有独立重放上一幅双眼图像的循环。

| 路径 | 已生效的机制 | 局限 |
| --- | --- | --- |
| 动态天图 | [SkyFollow](../../../app/src/main/java/com/spacetraveler/universe/SkyFollow.kt#L87) 在旧图可用时继续给出方位，拒绝对当前位置更差的迟到结果。[宿主](../../../app/src/main/java/com/spacetraveler/tablet/PortholeEditorHost.kt#L23369) 未取到候选即返回，后台注册后再次核验。[多窗换绑](../../../app/src/main/java/com/spacetraveler/porthole/PortholeSpace.kt#L3445) 异常时尝试恢复原图。 | 同星系更新使用单层换绑。首次进入和跨星系必须另验底图，不能将旧场景一直保留视为成功。 |
| 行星图集与球面代理 | [图集请求](../../../app/src/main/java/com/spacetraveler/surface/adapter/BodySkinAtlasAdapter.kt#L122) 缺图时排队并返回，生成与上传在工作线程执行。[采样队列](../../../app/src/main/java/com/spacetraveler/porthole/PlanetProxyPreparation.kt#L67) 先查完成状态再取值。[调用方](../../../app/src/main/java/com/spacetraveler/porthole/PortholeSpace.kt#L4571) 可沿用相同身份和细分的上次结果。 | 命中皮肤图后仍有帧内建模和上传。无法为所有分级转换提供无缝交接。 |
| 地球双图 | [领取逻辑](../../../app/src/main/java/com/spacetraveler/surface/adapter/DeferredSurfaceTexture.kt#L25) 由 [PendingResource](../../../app/src/main/java/com/spacetraveler/platform/PendingResource.kt#L35) 检查完成状态，未完成直接返回，两图共享领取限制。 | 首次无图时依赖占位。不可将领取次数限制当作每帧耗时上限。 |
| 沉浸式星图 | [菜单](../../../app/src/main/java/com/spacetraveler/starmap/immersive/adapter/ImmersiveStarMapRig.kt#L1376)和 [HUD](../../../app/src/main/java/com/spacetraveler/starmap/immersive/adapter/ImmersiveStarMapRig.kt#L1481) 注册期间保留已有贴图，按签名和代际判定新结果。未更新的控件[限制输入](../../../app/src/main/java/com/spacetraveler/starmap/immersive/adapter/ImmersiveStarMapHost.kt#L852)。 | 光栅化在调用线程。初次[集中装配](../../../app/src/main/java/com/spacetraveler/starmap/immersive/adapter/ImmersiveStarMapHost.kt#L685)可能连续建件。调试导出 HUD 另有同步注册，不计入正常翻页。 |

## 有数据支持的性能缺口

用 [原始日志片段](nonblocking-log.txt)与[逐段统计](nonblocking.csv)对齐工作线程的耗时和同进程舱内回调。开始时间由结束日志减去记录的耗时估算。按会话和累计帧数去重，使用模拟器本次开机 epoch 与 uptime 差值的中位数。每段首尾各留 100 ms，仅计算完整落入内段、同会话且时序连续的回调间隔。表中次数不代表呈现帧数。CSV 仅保留有完整区间的阶段，短任务不据此计算帧率。

| 航次及后台工作 | 后台耗时 | 内段完整间隔数 | 最长间隔 | 超 100 ms | 内段最大帧体 |
| --- | ---: | ---: | ---: | ---: | ---: |
| Q 外星系天图注册 | 3,213 ms | 95 | 166.67 ms | 2 | 38.15 ms |
| I 外星系天图注册 | 3,000 ms | 91 | 116.67 ms | 2 | 58.57 ms |
| Q 行星 c 立方图准备 | 16,254.93 ms | 382 | 166.67 ms | 14 | 108.71 ms |
| P 谷神星立方图准备 | 10,699.30 ms | 152 | 483.33 ms | 19 | 402.27 ms |

两次天图注册的工作线程均为 `galaxy-sky-register`，在完成日志后约 26、38 ms 出现主线程同键换绑成功记录。注册期间应用继续更新。两次早期查询均为“窗外键=-”，无法据此证明两次都存在旧的同星系天图，也无法直接推断实际呈现的像素。两段都有回调间隔明显大于帧体的情况，仍需结合渲染线程、系统调度及 GPU 时间线定位。

**P1 · 帧内同步提交。** 谷神星 P 启航后 12.225 秒记录到 483.33 ms 间隔。[采样器](../../../app/src/main/java/com/spacetraveler/debug/perf/PerformanceFrames.kt#L12) 将间隔与前一回调的帧体配对。对应 402.27 ms 帧体中，巡航 218 ms，包含[天体网格替换](../../../app/src/main/java/com/spacetraveler/porthole/PortholeSpace.kt#L6595) 130 ms、[轨道线更新](../../../app/src/main/java/com/spacetraveler/tablet/PortholeEditorHost.kt#L21909) 85 ms。另有[导航球](../../../app/src/main/java/com/spacetraveler/tablet/PortholeEditorHost.kt#L19219) 101 ms、驾驶舱 HUD 53 ms。父子计时不可相加。这里有直接的帧内耗时证据，不能把整段归因于后台烘焙。优先检验同一帧是否可以合并过期更新、错开非关键提交，同时保持眼位和交互响应。

## 代码审查发现的交接风险

1. **P1 · 沉浸式星图绑定失败仍会提交新状态。** [绑定函数](../../../app/src/main/java/com/spacetraveler/platform/TextureBinding.kt#L52) 可返回 false。[菜单](../../../app/src/main/java/com/spacetraveler/starmap/immersive/adapter/ImmersiveStarMapRig.kt#L1440)和 [HUD](../../../app/src/main/java/com/spacetraveler/starmap/immersive/adapter/ImmersiveStarMapRig.kt#L1591) 没检查返回值，材质为空也会推进签名并退役旧图。可能出现新图未绑上、旧图随后关闭，或把旧画面的控件按新状态处理。可参考[同模块已有的成功后提交写法](../../../app/src/main/java/com/spacetraveler/starmap/immersive/adapter/ImmersiveMapTexture.kt#L42)。测试应注入无效句柄和绑定失败，确认签名、旧图、重试和输入状态一致。
2. **P1 · 行星圆面先释放再创建。** [版本变化时](../../../app/src/main/java/com/spacetraveler/porthole/PortholeSpace.kt#L5109)先关闭原圆面，然后建立新对象，创建失败回退球面代理。应优先验证同一目标的替换失败能否保住上一版完整圆面，切目标则排除旧天体。未在本轮证明发生黑帧或可见闪变。
3. **P2 · 切星系时复用范围要单独验证。** [程序化档](../../../app/src/main/java/com/spacetraveler/tablet/PortholeEditorHost.kt#L23254)在等待时沿用当前底图。[回退规则](../../../app/src/main/java/com/spacetraveler/universe/ProceduralSkyFallback.kt#L56)仅在失败时选择黑底。已绑定的底图和迟到的新结果受不同逻辑管理。应覆盖直切、经过疾驰黑底、首次进舱和快速折返，核对遮罩退去时的实际底图所有者。
4. **P2 · 资源提交仍有独立通道。** [串行提交](../../../app/src/main/java/com/spacetraveler/platform/ResourceSubmissions.kt#L23)覆盖开场底图、地球双图、外观文件和行星图集。[动态天图注册](../../../app/src/main/java/com/spacetraveler/tablet/PortholeEditorHost.kt#L23450)及[星图面板注册](../../../app/src/main/java/com/spacetraveler/starmap/immersive/adapter/ImmersiveStarMapRig.kt#L1465)各用后台线程。未排除平台侧争用，不能由不同线程直接推定有阻塞。对照时需同时检查提交等待和画面接管延迟。

## 验证范围

当前源码直接使用 Kotlin 2.0.21 和 JUnit 4.13.2 跑过 50 项现有测试，覆盖 FrameDataGate 8、SkyFollow 17、ProceduralSkyFallback 4、SkyBackdropTransition 13、PendingResource 5、ResourceSubmissions 1、LoadingPace 2。另用两个隔离测试将实际的 PendingResource 和 PlanetProxyPreparation 生产线程阻塞，分别轮询 120 次后再释放。未就绪期间调用可返回，同目标可取回兼容的历史键，异目标取不到，释放后可领取新结果。52 项均通过。轮询次数只验证调用语义。尚未注入 SDK 材质绑定失败，未做逐眼显示验证或整套应用回归。
