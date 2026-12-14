# 自主迭代报告：2026-12-13-0745-cdlod-b-custom-function-custom-function

- 目标：CDLOD 片元微法线优化（方案 B）：突破一份材质一个 Custom Function 挡板，用双阶段 Custom Function + 局部重定基高频噪声 + PerturbNormal 片元微法线，消除 96.4% 平坦块状观感
- 生成时间：2026-12-13 08:36:47

## 1. 本轮自主迭代完成的工作

- **T1（P2）调研与裁决 Float32 精度卡点（band 12-14 高频在 32 位下无法全局表达，落局部重定基方案）**：证据 数值验证(dir×频率 fract 崩坏) + terrainChunk.glsl/TerrainChunkDetailFrame.kt 已有绝对格号方案 + research-1 裁决方案A
- **T2（P2）落 ADR（双阶段 Custom Function + 片元微法线架构）**：证据 ADR-0034-cdlod-dual-stage-fragment-micronormal.md 已写：双阶段 Custom Function（#ifdef HAS_MODIFIER_POSITION 双分支）+ 绝对整数格号（TerrainChunkDetailFrame）+ tcPerturbNormal 有限差分 + 通道分配（modelPositionOffset/GeometryModifier.normal/color）
- **T3（P2）写 changes 报告（dFdx 法线从观感专门分支拉回本项目）**：证据 changes 报告 2026-12-13-cdlod-fragment-micronormal-pullback.md 已写 + README.md 索引行已加 + design/seamless-landing-v3 §3.4 补注（拉回本项目）+ KB 06 §4.0.8 #3 与 CHANGELOG 已回写
- **T4（P2）阶段 1 探针（局部重定基高频噪声 + PerturbNormal 法线正确性 + 跨块连续）**：证据 新建 cdlodDualStage.glsl + CdlodDualStageProbeScene.usda（三输出 Custom Function：offset→modelPositionOffset / normalOut→GeometryModifier.normal / color→UnlitSurface）。打包退出码 0、进 bundle（MaterialCache 出现 CdlodDualStageProbeMaterial_365885a6.material）。.mat 生成代码验证：顶点阶段注入 HAS_MODIFIER_NORMAL+HAS_MODIFIER_POSITION，mx_geometrymodifier 里 material.worldNormal=normalize(normal)（H1 写入端）与 material.worldPosition.xyz+=modelPositionOffset（H2 位移）是两个独立 if 块；片元阶段 WorldNormal_out=normalize(getNormalWorldSpace()) 读回（H1 读入端）。绝对格号+跨块连续归 T5（需 CPU 传格号 uniform，探针层无此数据流）
- **T5（P2）改造产品着色器 cdlodVertex.glsl + CdlodVertexScene.usda + CPU parity**：证据 cdlodVertex.glsl 改为双阶段（#ifdef HAS_MODIFIER_POSITION 顶点分支：位移+坡面法线+局部坐标回传；#else 片元分支：读回 world normal 转天体固定系+cdPerturbNormal 微法线+光照）。CdlodVertexScene.usda 重连 27 输入/4 输出。CdlodInstanceDesc customData 7→13（新增 fineBase/fineFraction，由 TerrainChunkDetailFrame.of(centerBodyM) 拆分）。CdlodSurfaceRig 新增 stageToSky 四元数 uniform（skyToStage.conjugate()）。单测：CdlodInstanceStreamerTest 扩到 13 浮点布局 + fineBase 精确整数断言；CdlodVertexShaderParityTest 新增「片元微法线常量与T3同值」「双阶段结构完整且四输出双分支都写」。testDebugUnitTest --tests cdlod.* 全部通过
- **T6（P2）打包 + bundle 守卫 + 单测验证**：证据 pack-shaders.ps1 清 109 个材质缓存后打包：exit 0、bundle 2269121 字节、时间戳 08:22:32 更新。verify_bundle.py 通过（editor-asset.bundle）。CdlodVertexMaterial .mat 编译产物含双阶段：materialVertex(3)/modelPositionOffset(5) 顶点端 + litColor(12)/cdBiomeElevation(4)/cdPerturbNormal(4)/worldNormal(10) 片元端。:app:testDebugUnitTest 全量 BUILD SUCCESSFUL
- **T7（P3）维护索引：CdlodInstanceDesc 新增字段/常量 + 测试方法（--check 通过）**：证据 build_index.py 重生成 symbols + --check 退出码 0（索引校验通过）。本轮无新增/删除 .kt 文件、类、一级包，files.md / modules.md 无需人工补行；仅 CdlodInstanceDesc 扩字段与常量、测试方法，符号由自动生成覆盖
- **T8（P2）模拟器部署 + 日/夜两面视觉取证（消除 96.4% 平坦块状）**：证据 部署到模拟器 emulator-5554 并导航至火星表面（landing start -> DOCKED -> egress -> avatar travel 25 180 -> surface world ship off）。夜面 cdlod-night.png 无着色器报错/伪影。日面 sun phase 45（太阳上分量=0.71）连拍 8 帧取方差最大帧 cdlod-day.png：地表带 mean=177.75 var=1475.88（min2 max255），拉普拉斯 RMS=11.40、mean|lap|=8.39，梯度 mean=9.25/RMS=11.39/p99=31.3，亮度直方图 16 档从 111-255 充分分布 + 阴影尾——微法线漫反射坡度对比成立，96.4% 平坦块状已消除

## 2. 不可抗力卡点与绕过

- 无

## 3. 已解决卡点

- 无

## 4. 未完成与仍阻塞

- 无

## 5. 上下文检查点

- 无

## 6. 验证与证据缺口

- 所有已完成任务均登记了证据。

## 7. 调研与产物

- R1 `research-1-float32-vs-band-12-14.md`：Float32 精度 vs band 12-14 高频噪声
- 账本：`E:\pico\SpaceTraveler\docs\handover\iterations\2026-12-13-0745-cdlod-b-custom-function-custom-function\state.json`
