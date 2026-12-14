# 修改报告：CDLOD 顶点位移与法线的输出空间（改为场景根坐标系）

- 日期：2026-12-14
- 触发：开发人员反馈「地球 200 km、斜视（俯仰 −25°/−10°）时天空位置出现一片一片浮空蓝色方形贴片」
  （2026-12-13 截图）；自查发现顶点位移与实例所在的坐标系不一致
- 影响面：设计 · 代码（`editor-asset` 着色器、`surface.cdlod.adapter` 注释、`surface.cdlod` 回归测试）

---

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计澄清（几何） | 顶点位移 `offset = localBody − position`，按「体固系小量」直接交给 `modelPositionOffset` | `offset = q_stage←body · (relative · displayScale − position)`，**先减未缩放的共享平面位置，再整体转到场景根坐标系** | 引擎 `mx_geometrymodifier_vertexshader.glsl` 的加法语义 + 模拟器 A/B |
| 2 | 设计澄清（法线） | `normalOut = n`（体固系的坡面法线），片元直接与 `sunDir` 点积 | `normalOut = q_stage←body · n`；片元先用 `stageToSky`（共轭）转回天体固定系，再与 `sunDir / localBody / 格号` 运算 | 同上：面片随 `cdlodRoot.rotation` 旋转，法线若不同步旋转，明暗面会转歪 |
| 3 | 回归锁 | `CdlodVertexShaderParityTest` 的旧断言写成 `position + delta`（未旋转），**等于把缺陷当期望锁住** | 新增 `斜视时共享边两侧位移和坡面法线都跟随天体旋转`：同一物理点在两个相邻面各自算一遍，旧路径必须错开 >1,000 m，新路径 <0.05 m | BUG-0386 复现 #3；`bug-knowledge-base.mdc` §三 |

## 2. 每条变更的展开

### 2.1 顶点位移必须在场景根坐标系里相加

**原来的设计**（[`seamless-landing-v3-continuous-cdlod.md` §3.3](../design/seamless-landing-v3-continuous-cdlod.md)
步骤 5–6，以及 §3.2「`customFloatData` 编码节点标量、顶点着色器据此投影」）：

> 5. 位移：`pos = dir * (R + h)`
> 6. 输出 world position（相机相对，floating origin）

实施时把它实现成「节点内的相对小量」：`offset = localBody − position`，其中
`localBody` 在**天体固定系**里展开（`(morphDir − centerDir)·R + mix(dir·h, evenDir·eh, k)`），
`position` 是共享平面网格的 object 空间坐标。这个量被交给材质的 `modelPositionOffset` 端口。

**问题**：`cdlodRoot.rotation = skyToStage`（体固系 → Stage）会把**实例**旋转，
而平台把 `modelPositionOffset` 加到 world 位置上时只做平台根变换：

```glsl
// mx_geometrymodifier_vertexshader.glsl（引擎生成的 .mtl 内联）
#ifdef HAS_MODIFIER_POSITION
    if (SPATIAL_PIPELINE) {
        material.worldPosition.xyz += mulMat3x3Float3(inverse(getWorldToRootMatrix()), modelPositionOffset);
    } else {
        material.worldPosition.xyz += modelPositionOffset;
    }
#endif
```

`inverse(getWorldToRootMatrix())` 只处理**平台**根（Stage/场景根），**不代做 `cdlodRoot` 的天体姿态旋转**。
于是：块中心按 `skyToStage` 摆对了，块内每个顶点的位移却还在体固系里 → 两者方向不一致，块被撕开成
互不相连的矩形片；面朝下（俯角 −80°）时两者恰好同向，误差不可见，**斜视才暴露**。
这就是用户看到的「浮空的蓝色方形贴片」。

**新的设计**（§3.3 已同步补注，完整实施态见 §11.3）：

```
skyToStage = vec4(−stageToSkyX, −stageToSkyY, −stageToSkyZ, stageToSkyW)   // 单位四元数共轭
offset     = cdRotateByQuat(relative * displayScale − position, skyToStage)
```

三条不可拆的要点：

1. **先减 `position`**：共享平面本身会被父级旋转，位移里必须扣掉未缩放的网格位置，
   否则每个顶点会多叠加一次「原网格坐标」。
2. **再整体旋转**：块内位移与块中心用同一个 `skyToStage`，二者重新落在同一坐标系。
3. **保留 `relative` 的小量展开**：`relative` 由方向差算（`(morphDir − anchor)·R + 位移 − anchor·frameData.y`），
   不写 `finalPos − centerPos`（两个 6.4e6 量级大数相减，Float32 灾难性抵消，~0.5 m 误差）。

**不变式**（可断言）：

> 任一物理点（同一经纬度、同一 `dist`）无论在哪个面、哪个节点、`cdlodRoot` 取何姿态，
> 最终渲染位置在场景根坐标系里唯一；跨面共享边两侧的顶点差 <0.05 m。

### 2.2 坡面法线随实例一起旋转

片元的 `sunDir / cameraBody / localBody / 绝对格号` 都在**天体固定系**里，而
`ND_normal_vector3 space="world"` 读回的是**插值后的场景根系法线**。所以：

- 顶点分支把 `n` 旋转到场景根系再输出；
- 片元分支用 `stageToSky`（正向参数，Stage→体固）把它转回天体固定系，才做 `dot(n, sunDir)`。

只改一处不改另一处，结果不是裂缝而是**明暗面转歪**（夜面亮、晨昏线跟着相机转），
比裂缝更难归因，所以两者必须在同一次提交里。

### 2.3 旧回归锁为什么没拦住

旧用例断言的是「顶点位置 + 未旋转的 delta」——它把当时的实现当成了期望值。
**测试锁的是实现，不是设计**：设计里写的是「同一物理点同一位置」，旧用例没有在
`cdlodRoot` 有非单位姿态时做跨面比对，所以恒为绿。

新用例（`斜视时共享边两侧位移和坡面法线都跟随天体旋转`）复刻了这条判据：
取东面东缘与北面南缘的同一物理点，各自从自己的块心算一遍；先断言**旧路径必然错开 >1,000 m**
（复现缺陷），再断言**新路径 <0.05 m**。这样「把旋转去掉」会立刻失败，而不是悄悄回到旧行为。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`design/seamless-landing-v3-continuous-cdlod.md`](../design/seamless-landing-v3-continuous-cdlod.md) | §3.3 补「位移必须写成场景根坐标系的量」；新增 §11「当前可用 CDLOD 方案（2026-12-14 基线，实施态）」 |
| [`bugs/BUG-0386-cdlod-level-band-budget-square-cliffs.md`](../bugs/BUG-0386-cdlod-level-band-budget-square-cliffs.md) | 新增根因 D（位移/法线的输出空间）与复现 #3；更新回归锁与验证 |
| [`bugs/README.md`](../bugs/README.md) | 症状表与索引表该行：次数 2 → 3，补关键词与最近验证 |
| [`knowledge-base/pico-emulator/06-api-surface.md`](../knowledge-base/pico-emulator/06-api-surface.md) | 新增 §4.0.23：GeometryModifier 的位移在「场景根/world」相加，不代做父实体旋转 |
| [`requirements/notes-2026-12-14.md`](../requirements/notes-2026-12-14.md) | 追加本轮需求与改进条目 |
| [`handover/handoff-2026-12-14.md`](../handover/handoff-2026-12-14.md) | 追加本轮交接段 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| JVM | `surface.cdlod.*` 8 个套件 56 例全绿（含新增跨面旋转用例）；同轮全量 `:app:testDebugUnitTest` 6,854 例、1 跳过、0 失败 | `模拟器已验证`（纯函数） |
| 着色器进包 | `tools/asset/pack-shaders.ps1 -Scene CdlodVertex` 先清 `.CacheData/MaterialCache` 对应 material 再打包（否则改 `.glsl` 不重编）；`python tools/asset/verify_bundle.py` 通过 | `构建期核实` |
| 模拟器画面 | 地球 `land 200000 2 42 90`，头显方位 −70°，俯仰 −25° 北 / −25° 南 / −10° 东 / −80° 俯视四机位截图；「上部悬浮亮区」像素 北 56.4k→28.3k、南 62.9k→42.7k、东 47.8k→4.6k | **画面观感未判定**（见下） |
| 模拟器画面（判据可靠性） | 同一指标在俯视机位也报 65.6k（该机位不存在天空贴片）⇒ 指标混入地形明暗，**不能单独作为「贴片消失」的证据**；本轮未做人眼判定 | `未验证` |
| 真机 | 未安装、未复测 | `未验证` |

**为什么把画面写成「未判定」**：`.tmp-shots/` 里的四张对照图已采集，但本轮没有可用的
人眼判定，而自动指标既有改善又混入地形明暗（上方表格第 4 行）。按
`shared-knowledge-base.mdc`，指不到一条可靠判据就写 `未验证`，不把「应该好了」写成「已验证」。

## 5. 未决问题

- 斜视机位需要一次人眼 A/B（同机位、同太阳相位、开/关天体姿态），确认「浮空蓝色贴片」与
  「块间竖缝」都消失；这是本轮唯一的 P2 未决项。
- 真机同机位复测（需开发人员授权）。
- 近地（<1 km）morph 过渡仍只验过俯视机位；斜视近地是否 pop 未验。
- `displayScale`（40 km 显示上限）与 `frameData.y` 的根偏移量是经验档位，未做「上限档位」
  的独立扫描；不影响本报告的坐标结论。
