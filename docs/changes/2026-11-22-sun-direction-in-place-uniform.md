# 修改报告：太阳方向从「重建触发条件」拆成「外部光照场」

- 日期：2026-11-22
- 触发：用户 2026-11-22 反馈「`sun phase` 改完贴地覆盖退回飞行姿态」，并要求按第一性原理选定修法
- 影响面：需求（无变化）· 设计（T3 地形带的装配契约）· 代码（`surface` / `surface/adapter` / `tablet`）
- 关联缺陷：[BUG-0169](../bugs/BUG-0169-sun-phase-drops-grounded-sky.md)（已修复）

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 装配契约 | `TerrainSurfaceRig.attach(body, field, sun)` 同时承担「换天体」与「换太阳」；太阳一变就 `pool.close()` + 重建 36 块 | `attach` 只管**天体身份**（半径 / 高度场 / 种子，决定顶点布局）；新增 `applySunDirection(sun)` 只管**外部光照场**（只重写 uniform） | 物理上光照不是天体的固有属性；BUG-0169 |
| 2 | 着色器参数写入 | 太阳端口只在**上传时**写一次（`writeShaderParamsIfEnabled`） | 上传时照旧写；另外池子可对**全部已占用槽位**只重写 `PARAMETER_SUN_DIR`（`TerrainMeshPool.setSunDirection`） | 与 `setHorizonUv`「只写变的那几个量」同一条规矩 |
| 3 | 组合根判断 | `terrainSurfaceRigBodyLabel != bodyLabel \|\| terrainSurfaceRigSunDirection != sunDirectionBody` → `attach` + `terrainTakeoverLatch.reset()` | 拆成两个分支：换天体才 `attach` + reset；只换太阳走 `applySunDirection`，**不 reset 所有权、不撤穹顶、不 hide 天空** | BUG-0169 根因 B |
| 4 | 降级路径表达 | 隐含在注释里（"顶点色路径太阳烘进颜色"） | 显式属性 `TerrainSurfaceRig.bakesLightIntoVertexColor`；只有它为 `true` 时才因换太阳重烘 | 组合根不许在别处再猜路径 |
| 5 | 判据 | 每帧 `DoubleVec3` 精确不等比较（浮点末位抖一下就会重建） | 纯函数 `SunDirectionChange.isSame`（点积阈值 `0.9999999` ≈ 0.026°） | 精确相等不是"没变"的判据 |

## 2. 每条变更的展开

### 2.1 为什么选「太阳走 uniform」而不是「重建时保留所有权」

第一性原理：**地形块的身份**由自身属性决定——半径、高度场、种子、顶点色里的反照率；
**太阳方向**是外部场，和"这一帧谁在照它"有关，与几何无关。把两者放进同一个重建条件，
等于让一个外部输入拥有销毁内部资源的权力，代价（丢接管、翻圈、5 s 空窗）离改动点很远。

另一条候选（方案 A：仍然重建，但保持 `terrainTakeoverLatch` 与上一帧贴地轴）被否掉，理由：

- 它本质上是给错误的耦合打补丁，还要让 `SkyRingAxis` 记住上一帧的轴（用状态掩盖时序错）；
- 重建期间 36 块里大部分不在画，画面会出现"地面缺块"的过渡态；
- 将来做自转 / 公转时间轴时，太阳是**持续**变化的，方案 A 会把重建变成常驻开销。

而这个改动的关键事实是：**片元路径的顶点色里根本没有光照**（`VertexColorRole.PURE_ALBEDO`，
2026-11-17 切片 F1 起如此），`sunDirectionBody` 一直是一个端口。所以"太阳走 uniform"不是新架构，
只是把"只在首次上传写一次"补成"可以随时重写"。

### 2.2 现在两条路径各做什么

| 路径 | 何时使用 | 换太阳时 |
| --- | --- | --- |
| 片元路径（`ShaderGraphMaterial`，产品默认） | `TERRAIN_CHUNK_SHADER_PATH != null` | 就地重写 36 个槽位的 `PARAMETER_SUN_DIR`，零重建、零所有权变化 |
| 顶点色降级路径（`UnlitMaterial`） | bundle 加载失败 / 全端口写失败 | `lambert × 雾` 烘在顶点色里 ⇒ 只能重烘，走 `attach` + reset（接受一次整层重建） |

降级路径的存在不改变产品行为：本轮模拟器实测走的是片元路径（`T3-DIAG 上传` 不增、`在画` 保持 36）。

### 2.3 与地平线自阴影图的关系

换太阳会改变地形自阴影的**物理输入**，所以地平线图仍会重烘一次
（日志 `T3-RIG: 地平线图已绑 … 取样基重写=36 槽`）。这次重烘只重写 4 个 UV 端口、不换网格，
实测期间 `在画` 不掉、`天球旋转` 不变。**重烘耗时本轮未量**（已写进 BUG-0169 §5 的未验证项）。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/bugs/BUG-0169-sun-phase-drops-grounded-sky.md` | 状态改「已修复」；§4 写实施细节与不变式；§5 换成修复后的实测；§9 从"二选一"改成"后续与边界" |
| `docs/bugs/README.md` | 索引表补 BUG-0169 一行（原来只有症状表） |
| `docs/design/t3-terrain-implementation-plan.md` | §6.6.1 验收「太阳方向变化后 `replaceWithMeshModel` 调用次数为 0」标注已达到（2026-11-22） |
| `docs/design/terrain-horizon-shadow.md` | B6「太阳转向不重建」从未测改为已测（换相位 2 次、`上传=` 不增） |
| `docs/index/` | 新增 `SunDirectionChange.kt` / `SunDirectionChangeTest.kt`；新增 `applySunDirection` / `setSunDirection` / `bakesLightIntoVertexColor` / `isSame` 符号 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 模拟器：`land 5 2 23 10` → `landing start`（5 m 悬停，`贴地覆盖`）→ `sun phase 30` | 连续 5 次 `ring status` 全部 `天球旋转=贴地覆盖`、`与地法线=+1.000`；无 `T3-GATE 退`、无 `地形接管` 重入，`在画` 31→36 | `模拟器已验证` |
| 同上 + `sun phase -30` | `太阳·地法线` −0.85 → +0.50 → −0.50；`天空` 线性色随相位双向变化；`上传=46` 两次换相位后不增 | `模拟器已验证` |
| 截图 `shot.py --burst 8 --hide-panels` | 8 帧同值（均值 93.57、方差 52.57），画面仍在 | `模拟器已验证`（不证观感） |
| JVM `:app:testDebugUnitTest` | 全量通过（`SurfaceViewPreviewTest` 的"单帧光栅化成本"一次 12.2/12 超限，重跑通过，属既有抖动） | JVM |
| 真机 | — | `未验证` |

## 5. 未决问题

- 地平线自阴影图在换太阳后的重烘耗时未量（自转时间轴落地前要量）。
- 顶点色降级路径仍是"重建一次"；若要彻底消除得删掉该路径或让 `UnlitMaterial` 吃 uniform（平台不支持）。
- 地形**逐像素**亮度是否随新太阳变化未单独 A/B（方向值、端口与上传路径一致，已由 §4 的两项读数间接证明）。
