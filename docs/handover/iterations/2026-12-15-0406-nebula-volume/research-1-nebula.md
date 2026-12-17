# 异星系天空如何保留雾的层次

## 1. 问题定义

提升程序生成的异星系星云数量和密度，保持银河系观测参照及暗空，在后台生成而不增加每眼每帧工作。

## 2. 检索记录

2026-12-15。检索词为 Milky Way VISTA dust、Eagle Nebula optical、volume rendering emission absorption、transmittance。

- [ESO 银河系中心观测](https://www.eso.org/public/images/eso1242a/) 可见恒星与尘埃丝。其近红外合成不能直接当作可见光颜色标定。[ESO 鹰状星云](https://www.eso.org/public/images/eso0926a/) 显示被照亮的柱状气体与不同深度的恒星。仅参照形态，未引入图像或观测数据。
- [PBRT 第四版 §11.2](https://pbr-book.org/4ed/Volume_Scattering/Transmittance) 给出分段透射率的乘法关系。[GPU Gems 第 39 章](https://developer.nvidia.com/gpugems/gpugems/part-vi-beyond-triangles/chapter-39-volume-rendering-techniques) 介绍沿射线合成颜色和不透明度。文献版权归原作者，仅用数学原理自行实现，未复制第三方代码或资源。

## 3. 候选方案

全局提亮容易冲淡暗空。视线逐帧积分可以生成运动视差，但对远处背景收益有限。缓存体积积分结果便于在切换星系时一次提交并保留星点。

## 4. 第一性原理裁决

项目当前母星系按 HYG、银河带与 ESO 参考对齐，雾纹理仍由程序生成。保留这条路径。异星系从单一球面切片扩展为原有远景和近处多段体积分层，沿单位球方向采样，远处颜色乘以前段透射率。保留几何星点；避免实时逐眼行进和全屏提亮。验证按同种子对照、接缝、极区、不同采样步数及可见云团数分别做。模型的距离与色彩为画面设计参数。


## 5. 结论与验收判据

选择预积分方式。六组同种子数据中，亮区数量和覆盖均须增加，覆盖应低于 1/16，极区透射率为 1。对比 6、12、24 步与 48 步参考，选取 12 步。银河系资源哈希与方向检查均通过。详见[验证记录](../../../changes/2026-12-15-nebula-volume.md)。
