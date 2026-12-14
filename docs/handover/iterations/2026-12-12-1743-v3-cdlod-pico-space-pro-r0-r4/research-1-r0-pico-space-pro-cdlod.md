# 调研 R1：R0 复审：PICO Space Pro 官方能力 + 星际公民/CDLOD 最新技术对标

- 日期：2026-12-12 17:47:09
- 对应任务：T1
- 卡点现象：v3 方案是「方案稿，未拍板」。需结合 PICO Space Pro 官方资料 + 星际公民目标 + 最新 CDLOD 技术，复审并优化方案后再实施。

## 1. 问题定义

- 要决定什么：v3 单树 CDLOD 方案在 PICO Space Pro 上是否可行、哪些实现形态最省编译/帧时间、D1–D5 怎么裁决、方案哪些细节要补强。
- 边界：R0 复审（方案层），不改产品代码；R1 起才动代码。
- 怎样算解决：产出复审结论 + 更新 v3 方案文档 + 明确 R1 的可执行起点。

## 2. 检索记录

| 来源 | URL | 版本 / 日期 | 许可 | 可借鉴的具体机制 | 是否采纳 |
| --- | --- | --- | --- | --- | --- |
| 官方 API `MeshInstancesResource` | 本地 `docs/pico-cli-corpus/.../api-reference/com.pico.spatial.core.ecs.resource.md` | 6.1 | 官方 | `create(name, customDataCount=0..16, list)`；`Instance(id, transform, customFloatData)`；transform 引擎自动应用 | ✅ |
| 官方 `instancecustomdata` 节点 | 本地语料 + KB 06 §4.0.21 | 6.1 | 官方 | 顶点阶段严格逐实例读；`modelPositionOffset` 顶点真实位移（模拟器已验证） | ✅ |
| SpaceEngine 地形引擎 | `spaceengine.org/news/blog171120/` | 2017-11 | 公开 | **33×33 顶点几何网格**；6 面四叉树；误差度量 = 到节点边缘距离/节点大小（unwarped 坐标） | ✅ |
| Taos Engine CDLOD | `taosengine.com/docs/taos_engine/terrain/chapters/01-heightmap-terrain.html` | 2026 | 开源 | morph 公式 `t=clamp((d-lod_start)/(lod_max-lod_start))`、`world=mix(fine,even,t)`；**常量约束 `scale=5, morph_zone=0.15`**；CPU/GPU 位对位（整数哈希 + 24 位掩码）；逐片元法线 | ✅ |
| CDLOD 论文 | `aggrobird.com/files/cdlod_latest.pdf` + `fstrugar/CDLOD` | 2010 | 公开 | morph 8 三角→2 三角退化；共享网格 + 高度图位移 | ✅ |
| Star Citizen（Digital Foundry） | `digitalfoundry.net/.../digitalfoundry-2020-star-citizen-tech-focus-alpha-3-point-8` | 2020-02 | 公开 | 64 位坐标 + object container streaming + 离线高度图 + GPU 自适应 tessellation | ✅（思路） |

检索词：Star Citizen cube sphere quadtree LOD morphing 2026；CDLOD planet rendering mobile GPU vertex morph 2026。

## 3. 候选方案

**候选 A（采纳）：一棵树 + morph + 频带分解**（即 v3 原文）
- 代价：推翻 v2 多层交接（T0 圆面/T1 代理球/T2 壳/T3 瓦片），新增顶点着色器 + CPU 选节点。
- 风险：V3/V4（顶点噪声/片元 dFdx 冷编）真机未验证，是剩余生死闸门。
- 验收：R1 模拟器「1 AU → 5 m 全程无换人、无台阶、无 pop」。
- 推荐：✅（唯一结构上连续的路，且直接根治产品着色器 152.6 s 冷编）。

**候选 B（否决）：保留 v2 多层交接 + 逐层优化**
- 代价：小改，但「换人边界」无限特例逼近，BUG-0361/0378/0350 反复复发。
- 风险：已证明结构上失败（v3 §2）。
- 验收：无。
- 推荐：❌（违反第一性原理 C3）。

## 4. 第一性原理裁决

- 需求要求：用户本轮明确「以星际公民无缝登陆体验为目标」「允许推倒重构」→ 要求结构连续。
- 架构允许：官方 API 已确认 instancecustomdata + modelPositionOffset 顶点位移通道（V1/V2 模拟器已验证）；MeshInstancesResource 支持 0..16 customData。
- P1 模拟 > P2 画面：一棵树保证「同一几何体」= C1/C2/C3 同时成立；v2 只保 C2。
- 最小改动可验证：R1 先做 JVM 纯函数（节点选择、morph 数学、立方球投影）单测 + 模拟器渲染验证。

## 5. 结论与验收判据

- 选 A。D1–D5 裁决：
  - D1 高度来源 = **A（混合：低频烘焙 + 中频顶点 + 高频片元）**。依据：产品着色器 152.6 s 冷编由「同一子树内联多份」决定（perf §10），必须把法线搬 dFdx、高度搬顶点、只留 3 段高频在片元；全烘焙撞 118 µs/px 产能（perf §3）。
  - D2 网格密度 = **33×33**（SpaceEngine 同款）。
  - D3 最细分辨率 = **1.5 m 顶点间距 L18**（贴地质感由片元高频补）。
  - D4 碰撞兜底 = 看 V5 读数，>30 cm 则碰撞只留前 12 段。
  - D5 v2 去留 = 标注「被 v3 取代」保留。
- 验收：R1 单测（节点集合确定性、morph 连续性、立方球投影可逆）+ 模拟器无换人。
- 失败分支：V3/V4 真机冷编超预算 → 退 D1-B（全烘焙）或 D1-C。

## 6. 未采纳与风险

- 未采纳 B（保留 v2）。
- 未采纳 Star Citizen 的 GPU tessellation（移动端 Adreno 无 tessellation，用共享网格 + morph 替代）。
- 未采纳 Taos 的 GPU compute culling（ES 3.1 compute 在本机不可用，用 CPU 选节点）。
- 遗留风险：V3/V4 真机冷编（Adreno 840）未验证，是 R0 剩余生死闸门；R4 需真机授权。
