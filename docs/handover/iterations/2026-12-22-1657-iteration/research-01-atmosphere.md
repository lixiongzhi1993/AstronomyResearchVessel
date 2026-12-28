# 可见大气与实时纹理

## 依据
[水星资料](https://science.nasa.gov/mercury/facts/)说明稀薄外逸层不应等同于可见散射大气。[土卫六](https://science.nasa.gov/photojournal/highlighting-titans-hazes/)的霾层颜色和表面可以不同。[宇宙海岸线](https://arxiv.org/abs/1702.03386)用辐照和逃逸速度描述气体保留趋势。[后续研究](https://iopscience.iop.org/article/10.3847/1538-4357/adfe69)指出挥发物、成分和 XUV 历史会改变边界。仅借鉴趋势，无外部代码。现有项目缺少气柱实测资料。

## 候选方案
- 全部按地表主色混光，成本低，但保留了真空发光和气候过度集中。无法通过水星对照。
- 目录优先，其余用归一化逃逸速度平方与平衡温度平方比较，按凝结、岩蒸气和气巨状态分档，属于视觉近似。地形仍走既有地质参数。对照同星同位置，预期无大气时外圈消失。
- 对实时渲染直接替换地形函数会改着陆高度。仅改变反照率和受光材质，保留计算碰撞和海岸的采样。用 R5 高清包有无两组截图检验。

## 结论
采用第二种大气方案和只调整视觉的表面方案。复现实验见 artifacts/planet-integration/emulator/README.md，复测放在 iteration 目录。
