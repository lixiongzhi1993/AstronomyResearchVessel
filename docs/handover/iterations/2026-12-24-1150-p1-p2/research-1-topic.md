# 备用网格生命周期与调度

## 1. 问题定义

模拟器 V 在第一次交接后报 closed MeshResource。工作线程准备成功和应用持有 Kotlin 引用均不足以保证卸下后的 SDK 句柄存活。检索词为 PICO Resource toGlobal、ModelComponent lifecycle、Vulkan frames in flight、Perfetto CPU scheduling。

## 2. 检索记录

2026-12-24 复核。项目依赖使用 BOM 6.2.8，仓库有 PICO 官方文档 6.3 的 resource-management_overview。交叉核对 [PICO Resource.toGlobal 6.1.9](https://developer.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs.resource/-resource/to-global.html) 和 [Mesh](https://developer.picoxr.com/document/spatial-sdk/mesh/)，以工程编译和实测确定可用性。仅查阅公开 API，未引入商业 SDK 源码。
[Khronos 教程](https://docs.vulkan.org/tutorial/latest/03_Drawing_a_triangle/03_Drawing/03_Frames_in_flight.html)解释同时在途资源的隔离要求。[Vulkan-Samples 的 swapchain_images.cpp](https://github.com/KhronosGroup/Vulkan-Samples/blob/main/samples/performance/swapchain_images/swapchain_images.cpp) 为 main 分支、Apache-2.0，示范通过可运行场景调整图像数量评估资源开销。仅参考隔离与对照思路，不复制实现或修改平台交换链。[Perfetto 调度事件](https://perfetto.dev/docs/data-sources/cpu-scheduling)用于区分实际执行、可运行和等待。

## 3. 候选方案

1. 每次创建新网格，模型解绑后让平台回收。避免复用旧句柄，但连续飞行频繁触发平台创建和内存分配。验收需同时看长帧和峰值内存。
2. 按场景显式持有有限的在用与备用网格，卸下前持久化，清理和迟到结果各自释放。需覆盖重置、旧任务跳过和无效句柄。验收要求多次交换无 closed 异常，退场无崩溃，帧体和交接延迟同时记录。

## 4. 第一性原理裁决

当最后一个实体解除绑定时，后台复用仍需要这一资源存活。额外保留一个句柄能避免每帧创建，前提是每次交接都记录所有者，且取消、失败、退出均有明确的释放方。直接同步等待会使资源创建时间进入帧体。保留有效前景并在后台写入另一份网格符合本项目的非阻塞渲染需求。

## 5. 结论与验收判据

采用方案 2。飞行、遮挡和眼位由当前帧决定，后台只准备几何。以 V 的错误日志和后续同航线复测为对照。若材质或 SDK 句柄失效，保留兼容的已显示状态，禁止让整条帧更新等待 SDK。

验收以多次交换后不再报关闭句柄、作废任务只释放一次、连续航行及收起星图不崩溃为准。V 之后的第二版、第三版和重建包均通过相关检查，见[错误记录](../../../testing/nonblocking-1224/issues.csv)与[完整对照](../../../testing/nonblocking-1224/report.md)。不能据此判定所有底层等待已经消失。
