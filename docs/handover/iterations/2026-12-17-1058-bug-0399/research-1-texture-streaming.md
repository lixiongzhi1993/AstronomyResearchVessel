# 调研 R1 · 流式装载与旧帧复用
对应任务 T1，检索日 2026-12-17。

## 1. 问题定义
[BUG-0399](../../../bugs/BUG-0399-cold-entry-texture-anr.md) 的两段长停顿涉及单次不可拆的 SDK 调用，跃迁还有同帧提交。目标是把 CPU 和纹理准备解耦，保留画质、模拟和真实到达门。

## 2. 检索记录
检索词为 PICO TextureResource create bitmap、ANR diagnose、Filament gltfio asyncUpdateLoad、Unity asyncUploadTimeSlice、Unreal texture streaming incremental、asynchronous timewarp。

| 来源 | URL | 版本 / 日期 | 许可 | 可借鉴的具体机制 | 是否采纳 |
|---|---|---|---|---|---|
| PICO | [create](https://developer.picoxr.com/spatial-api/6.2.8/spatialpack/core/com.pico.spatial.core.ecs.resource/-texture-resource/-companion/create.html) | 6.2.8 | 官方文档，仅参考 | 高分辨率创建建议协程，期间位图不可变 | 是，后台串行创建 |
| PICO | [新建网格](https://developer.picoxr.com/spatial-api/6.2.8/spatialpack/core/com.pico.spatial.core.ecs.resource/-mesh-resource/-companion/create-with-mesh-model.html)、[更新网格](https://developer.picoxr.com/spatial-api/6.2.8/spatialpack/core/com.pico.spatial.core.ecs.resource/-mesh-resource/replace-with-mesh-model.html) | 6.2.8 | 官方文档，仅参考 | 两者都有阻塞 I/O 警告 | 先处理非共享的新建，保留已挂载资源的单写者 |
| SIGGRAPH | [移动端分层加载](https://advances.realtimerendering.com/s2024/content/Cao-NanoMesh/AdavanceRealtimeRendering_NanoMesh0810.pdf)、[GPU 纹理流送](https://www.yiningkarlli.com/projects/gpuptex.html) | 2024/2025 | 论文及讲义，仅参考 | 先建立最低可见层，再按需要补充细节和页 | 借鉴调度，未移植 GPU 实现 |
| Android | [ANR](https://developer.android.com/topic/performance/anrs/diagnose-and-fix-anrs) | 检索日 | 文档 CC BY 4.0 | 分开看主线程执行、锁与调度压力 | 是 |
| Filament | [接口](https://github.com/google/filament/blob/main/libs/gltfio/include/gltfio/ResourceLoader.h)、[实现](https://github.com/google/filament/blob/main/libs/gltfio/src/ResourceLoader.cpp) | main，检索日 | Apache-2.0 | asyncBeginLoad / asyncUpdateLoad，后台准备与渲染线程交接，取消及回收 | 参考机制，自写实现和单测 |
| Unity | [时间片](https://docs.unity3d.com/cn/6000.0/ScriptReference/QualitySettings-asyncUploadTimeSlice.html) | 6000.0 | 官方文档，仅参考 | 上传时间预算、可复用缓冲 | 只借鉴调度，PICO 没有同款时间片开关 |
| Unreal | [Streaming Metrics](https://dev.epicgames.com/documentation/unreal-engine/texture-streaming-metrics-in-unreal-engine?lang=en-US) | 5.9 | 官方文档，仅参考 | 不可见期增量处理，限制在途内存 | 是 |
| Meta | [ATW](https://developers.meta.com/horizon/blog/asynchronous-timewarp-on-oculus-rift/) | 2016 | 技术文章，仅参考 | 在显示前按最新头姿重投影 | 不自行接管合成器 |
| Android | [Frame Pacing](https://developer.android.com/games/sdk/frame-pacing) | 检索日 | 文档 CC BY 4.0 | 控制排队延迟，跟显示节奏 | 参考诊断，未接管 EGL/Vulkan |

## 3. 候选方案
A（推荐）在准备阶段创建完整纹理，限制在途资源，空间线程轮询，保持现有 ECS 材质。不依赖全屏帧缓存，代价为暂存位图和更长的预取提前量。验证线程、同种子、生命周期和画面。
B 主线程每帧只执行一次创建。简单且峰值低，仍有单次超过 5 秒的实测反例，无法满足输入时限。
C 重写渲染管线并引入自管交换链或合成帧。需要 SDK 开放双眼缓冲、深度和姿态同步，验证标准含双眼视差、遮挡、延迟与眩晕，当前应用不具备该边界。

## 4. 第一性原理裁决
按真实模拟、画面、输入约束，保留连续位姿和物理积分。飞行用既有装载估计及门控吸收生成时长。静态贴图共享，物体特有资源按种子隔离，不冻结头姿，不伪造就绪。

## 5. 结论与验收判据
采用 A，先查两入口注册线程、重复与失效、取消回收、ANR 与真实材质绑定，再做同目标飞行与低帧复测。[方案与验收](../../../plans/2026-12-17-frame-streaming.md)。

## 6. 未采纳与风险
不得把所有 ECS 操作复制到工作线程。后台注册仍可能占用共享 SDK 锁或外部纹理池。保留失败分支、超时与独立诊断。历史 BUG-0343 限制大规模并行着色器预热。模拟器不能代替真机。
