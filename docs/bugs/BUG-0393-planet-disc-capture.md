# BUG-0393 全沉浸画面有灰色窗框，重访行星出现黑盘

2026-12-15，模拟器已修复，待真机。取证目录 `artifacts/20261214-global`。

## 复现与判据

扫描房间有五扇窗。执行 omni on，面向木星，v2-jupiter.png 中仍可见圆框和上下两条横梁。退出时应恢复原有舷窗。另一个独立复现步骤是访问土星，切到地球、火星，再回土星。旧版 clean-saturn-return.png 和 return-raw.png 中盘面全黑，星环正常。比较 checked-saturn-return.png、checked-jupiter-return.png 和 checked-earth-return.png。

## 原因与修复

- 全沉浸以前只收起房间遮挡体与仪表。PortholeScene 现在把取证状态传给已建及后建的 PortholeVisual，暂时关闭窗面 Portal、边框、编辑轮廓和控制点。退出按当前活动档位和几何恢复。
- 球面代理的深度球曾在圆面接管后继续写入深度。圆面在球心平面，前半球会遮住贴图。现在代理与深度球一起隐藏，低模分支负责恢复。回访时检验纹理、前后环与背景漏星。
- 两份材质把 CapSafe 平方下限改为 0.0001，避免低精度全零轴除零。蓝色也来自预烘焙气巨配色。没有单独隔离证明浮点下溢是初始纯色的唯一原因。PlanetSurfaceShaderParityTest 分别验证 DEM 和反照率的采样路径。
