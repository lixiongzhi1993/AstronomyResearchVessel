# SOURCE — 飞船飞行控制台资产

本目录只放**现役**资产。生成中间产物、参考图与重涂脚本留在 `tools/cockpit/out/`、
`tools/tripo3d/out/ship/*/`，不放进这里。

| 文件 | 用途 | 状态 |
| --- | --- | --- |
| `console.glb` | 中央仪表台（左右圆形托盘 + 中间显示屏） | **现役**（2026-11-27 产出，**仍是 Tripo 单网格版**） |
| `flight_throttle_v3.glb` | 速度推杆（程序化 v3，含 `ThrottleSlide` 平移关节 + 红/黄行程刻度） | **现役**（2026-12-03 接入，取代 `throttle.glb`） |
| `flight_stick_v3.glb` | 飞行摇杆（程序化 v3，含 `StickPivot` 球关节） | **现役**（2026-12-03 接入，取代 `joystick.glb`） |
| `ship_shell.json` | 仪表台**右托盘**的半透明黄色实体壳小飞船（5 484 面，机身 4 515 + 三组起落架 969） | **现役**（2026-12-03 接入，取代线框） |
| `ship_wireframe.json` | 仪表台**右托盘**的黄色线框小飞船（682 条边，机身与三组起落架分开） | **降级用**（2026-12-03 起壳资产不可用时的退路，产品默认不加载） |
| `throttle.glb` | 加速推杆（Tripo 单网格版，无关节） | **旧版，本轮不加载**（保留以便回退） |
| `joystick.glb` | 飞行控制摇杆（Tripo 单网格版，无关节） | **旧版，本轮不加载**（保留以便回退） |

## 三件套的分工

- 左右托盘各放一个**虚拟全息模型**：飞船姿态 / 目标天体；
- 中间黑色屏幕上方 3–5 mm 处放**虚拟控制显示屏**（Compose 面板或贴图面）；
- 推杆与摇杆是实体操作件，放在仪表台**前面两侧**（玩家手边），不塞进托盘。

## 来源与许可

| 文件 | 来源 | 许可 | 改动 |
| --- | --- | --- | --- |
| `console.glb` | Tripo3D image-to-model，任务 `493cd58a-874c-4e44-bb23-510cc9e8ccf7`，模型 `P2-20260801`，参考图为用户提供的实物图 | 按 Tripo3D 服务条款使用 | 贴图 2048²→1024²，几何未改 |
| `throttle.glb` | Tripo3D image-to-model，任务 `46ff815e-ddee-4bbe-9aea-255212ede517`，模型 `P2-20260801`，参考图为 Thrustmaster SOL-R 6 太空模拟油门台单件商品照（`tools/tripo3d/refs/solr6/throttle-ref.png`） | 生成物按 Tripo3D 服务条款使用；参考照仅作造型输入，**未随包分发**；导出模型不含任何品牌标识 | 贴图 2048²→1024²（Lanczos + 明度归一 + 降饱和），几何未改 |
| `joystick.glb` | Tripo3D image-to-model，任务 `baf87150-043e-4646-9387-8c51250d975a`，模型 `P2-20260801`，参考图为 Thrustmaster HOTAS Warthog 摇杆商品照（`tools/tripo3d/refs/warthog/stick-ref.png`） | 同上 | 同上 |
| `ship_shell.json` / `ship_wireframe.json` | **项目内自建**：由 `app/src/main/assets/starship/starship_v1_rigged.glb` 程序化抽取，脚本 `tools/asset/build_ship_shell.py` / `build_ship_wireframe.py`；源资产是项目自有几何（见 [`starship_v1_rigged/README.md`](../../../../../docs/resources/starship_v1_rigged/README.md) §9） | 无第三方许可义务（源几何为项目自有；贴图不在本次抽取范围内） | 壳：筛掉朝内面、1 mm 顶点量化去重；线框：1.5 m 顶点聚类抽横肋边 |

> 第一代推杆 / 摇杆是 Grab3D 的 CC0 模型改色（汽车手刹 + 复古桌面摇杆）。2026-11-27
> 用户判定「观感不像飞行模拟外设」，整组替换为 Tripo 图生模型，旧文件与脚本已不再产出。
>
> 推杆换过三次参考图，前两次都作废（**别再走这两条路**）：
>
> | 参考图 | 结果 | 判据 |
> | --- | --- | --- |
> | SOL-R 4 双件套装照拆成单件 | 实心方砖，没有杆 | 三视图填充率 67–73%，无独立杆身 |
> | Warthog 双油门台正视图 | 底座按钮过多、形体糊成一坨 | 用户 2026-11-27 判定「底座按钮太多」 |
> | Warthog 套装照（摇杆+油门同框） | 生成**两个互不相连的体块** | 俯视图出现两块分离几何 |
>
> 结论：**单件 + 白底 + 低填充率（20% 上下）** 的商品照最稳；同框多件的图会被 Tripo 当成两个物体。
>
> 参考图来源页：`avatars.mds.yandex.net`（SOL-R 6 油门台）、`ir.ozone.ru`（Warthog 摇杆）。
> 都是白底商品照，已用 `tools/cockpit/fit_reference.py` 裁边 + 居中 + 10–11% 留白到 1024²。

## 资产事实

面数与贴图来自 `python tools/tripo3d/tripo.py validate …`；
包围盒是 **GLB 原始单位**（Tripo 把最长轴归一到 1.000），进场景要读 `manifest.spatial.scale`。

| 文件 | 体积 | 规模 | 包围盒（X × Y × Z，原始单位） | 原点 |
| --- | --- | --- | --- | --- |
| `console.glb` | 2,618,320 B | 6,832 面 · 1 材质 · 贴图 2048² + MR 1024² | 0.552 × 0.320 × 1.000 | **几何中心**（Y ±0.160） |
| `throttle.glb` | 2,397,288 B | 7,681 面 · 1 材质 · 贴图 2048² + MR 1024² | 1.000 × 0.611 × 0.818 | **几何中心**（Y ±0.306） |
| `joystick.glb` | 2,413,888 B | 7,380 面 · 1 材质 · 贴图 2048² + MR 1024² | 0.705 × 1.000 × 0.675 | **几何中心**（Y ±0.500） |

sha256：

```
console.glb   48b55429e1272789ee7f10742ddd6045e7c1575e13b8c846c1a7906a5f914ecd
throttle.glb  fcb5fd28d7fd439d7685cd1a0b2eab46713c96d60d3d0132c84c59d6caa95f15
joystick.glb  40cc2389d7bfb409851ddf82d737de8ca163ce92581ea3cdc1366cb7f91aece2
```

## v3 程序化操作件（2026-12-03 接入）

推杆与摇杆换成 `tools/asset/build_flight_controls.py` 生成的 v3：**真实米 + 底面中心 + 导入缩放 1.0**，
带 glTF 节点关节（`skins = 0`）。**不要**把下面「缩放、落位与朝向」里 Tripo 版的导入缩放
（×0.3274 / ×0.2901）套到 v3 上 —— 那会得到 0.29 m 高的推杆。

| 文件 | 体积 | 面数 | 包络（米，X × Y × Z） | 关节 |
| --- | --- | --- | --- | --- |
| `flight_throttle_v3.glb` | 66,576 B | 844 | 0.327 × 0.200 × 0.268 | `ThrottleBase`（静止）+ `ThrottleSlide`（平移，网格建在行程中点）+ `ThrottleCarriage` |
| `flight_stick_v3.glb` | 77,156 B | 940 | 0.204 × 0.290 × 0.196 | `StickBase`（静止）+ `StickPivot`（球关节，原点 `(0, 0.086, 0)`，静止旋转 = 单位阵）+ `StickLever` |
| `ship_shell.json` | 177,786 B | 5 484 面 | 原始整机 `scale_reference_m = 17.4413` | 机身 4 515 面 + 前 / 左 / 右起落架 325 / 324 / 320 面（各自以髋部为原点）；**只留径向朝外的面**（源网格 7 515 面里 2 100 个朝内的舱内装潢 / 发动机内壁已筛掉） |
| `ship_wireframe.json` | 15,766 B | 682 条边 | 原始整机 `scale_reference_m = 17.4413` | 机身 353 边 + 前 / 左 / 右起落架 60 / 136 / 133 边（各自以髋部为原点） |

sha256：

```
flight_throttle_v3.glb  7236c5780de06f0b010a65fbd84c57f4aaab0e24534af4a9f274bcf2508e33a4
flight_stick_v3.glb     205f0ff3cd1be95d77749ff91ea9bbdc36ee6ccf19fe524cd9dc4b43bbfb7d93
ship_wireframe.json     a2c37c0abc6bed1e48d954e6a96daa76fcf3f378f82f0a4b993a73ef995d67c4
ship_shell.json         70d830dd6ed7085f2868e6379c8b2b3132ab3c46b7240055f225c537aa1d9bc2
```

> `ship_shell.json` 与 `ship_wireframe.json` **同源**（`starship/starship_v1_rigged.glb`）、
> 同 `scale_reference_m`、同髋部口径，所以两种形态互换不会让托盘上的船跳位。
> 生成脚本：`tools/asset/build_ship_shell.py`（壳）与 `tools/asset/build_ship_wireframe.py`（线框）。
> 显示口径（不透明度、深度测试、假光照）见
> [`docs/changes/2026-12-03-cockpit-tray-ship-shell.md`](../../../../../docs/changes/2026-12-03-cockpit-tray-ship-shell.md)。

**推杆的行程刻度在这两件模型上**（底座槽前后各一条，用户 2026-12-03 要求）：

| 刻度 | 位置（模型局部 Z） | 语义 |
| --- | --- | --- |
| **红线** | 槽前端 `z ≈ −0.120 m` | **越界档**（无限加速），杆位 `≥ 0.96` |
| **黄线** | 槽后端 `z ≈ +0.120 m` | **降档档位**，杆位 `≤ 0.03` |

动作口径（写哪个节点、往哪写、合成顺序、限位的权威位置）见
[`docs/design/flight-controls-model-motion.md`](../../../../../docs/design/flight-controls-model-motion.md)；
几何自检读数（行程净空、横梁、镜像）见 [`tools/asset/out/flight_controls/SOURCE.md`](../../../../../tools/asset/out/flight_controls/SOURCE.md)。

## 贴图与材质（2026-11-27 优化）

用户反馈：摇杆 / 推杆「贴图非常模糊、看起来陈旧」，仪表台「没有光泽」。
量化后确认是三件事叠在一起，不是审美问题：

| 症状 | 实测（优化前 → 优化后） | 原因 |
| --- | --- | --- |
| 没光泽 | `metallicFactor 0.0` / `roughnessFactor 0.9` → 因子 1.0 + MR 贴图（粗糙度 0.22–0.62） | Tripo 只给常量因子，等于整件是哑光塑料；PBR 下没有高光就等于没有金属感 |
| 看起来陈旧 | 饱和度均值 0.9 %–3.4 % → 8.4 %–13.8 % | 上一轮重涂把饱和度压到 0.45 倍，加上参考照本身偏灰 |
| 模糊 | 拉普拉斯方差 0.0054–0.0138 → 0.0312–0.0550（×4.0–6.2） | 单图生成 + 2048→1024 缩放，没有任何高频补偿 |

做法（`tools/cockpit/enhance_cockpit_asset.py`，无需重新生成、不消耗额度）：

1. **只对色度做中值去噪**，亮度不动，避免下一步要锐化的边缘先被抹掉；
2. **CLAHE 提局部对比**（8×8 分块，混合系数 0.6），让面板分隔线重新分得开；
3. **亮度通道 unsharp mask**（半径 1.2–1.3、强度 1.3，忽略 < 2/255 的噪声）；
4. **饱和度回到目标值**（仪表台 0.13、外设 0.09，按均值不是逐像素拉伸）；
5. **由亮度生成 metallic-roughness 贴图**：亮 → 金属感强、粗糙度低；暗 → 非金属、粗糙。
   `metallicFactor` / `roughnessFactor` 必须同时设为 1.0，因为 glTF 的最终值是
   `factor × 贴图通道`，留着 0 / 0.9 会把整张贴图乘没。

**金属度为什么保守（0.45 / 0.38 上限）**：金属度越高漫反射越少，没有环境贴图（IBL）时
金属面会接近全黑。本项目还没验证 Spatial SDK 运行时是否提供 IBL，所以把「光泽」主要落在
**低粗糙度带来的高光**上（粗糙度 0.22–0.62，原为 0.9），金属度只做中等偏保守。
若真机确认有 IBL，可把 `--profile console` 的 `metal_bright` 提到 0.70 重新生成。

> 这一段描述的是 2026-11-27 第二轮由亮度反推 MR 图的策略，**已被第三轮的「材质图重写」取代**：
> 现役资产用 Tripo 原生 MR 图做底，再按基础色把金属度 / 粗糙度拆成两个独立轴，
> 金属度均值 0.38–0.43。见下文「材质图重写」小节。IBL 的疑问仍然成立。

MR 贴图写 512²（不是 1024²）：粗糙度在面板内部变化很慢，1024² PNG 约 600 KB 换不到可见细节。

> **已作废**：第二轮之后改用 Tripo 原生 **1024²** MR 图（`--keep-mr`），第三轮再在它上面重写；
> 现役三件的 MR 均为 1024²。上面这段只描述当年「由亮度反推」的那张图。

### 分辨率回到 2048²（2026-11-27 第二轮，用户选择）

第一轮把贴图压在 1024²，是笔误级别的浪费：Tripo 原始输出本来就是 2048²
（`tools/tripo3d/out/ship/*/v1.glb` 仍在），降到 1024 又没做任何补偿，「模糊」必然。
现役三件改从 **2048² 原图**重做（几何逐 accessor 与旧版一致，只换贴图），MR 贴图同步升到 1024²。

| 依据 | 内容 |
| --- | --- |
| 预算口径 | `docs/knowledge-base/pico-spatial-runtime/03-performance-budget.md` §1.3：2048² ≈ 16 MB「适合前景主体」；§1.4 中等复杂度纹理总量 ≤ 100 MB。三件和 2048² + MR 1024² 约 **48 MB**（未压缩），在「中等」区间内 |
| 纹素密度估算 | 仪表台正面在 0.6 m 臂距约占 700–800 px 宽；1024 图集里对应区域约 380–500 texel ⇒ **0.5–0.7 texel/px**（偏软）。2048 ⇒ 1.0–1.4 texel/px。这是估算，未在真机量 |
| 代价 | 单件体积 0.77–0.88 MB → 1.77–2.08 MB |

**风险（未验证）**：KB C87 实测「`TextureResource.create(bitmap)` 1024² 上传 1.04–1.20 s 且在主线程」。
2048² 若走同一条路径，首帧可能 ~4 s/张。但那是**我们 CPU 建纹理**的路径，GLB 内嵌贴图由运行时加载，
是否同样阻塞未测 —— 接进场景时第一件事就是量这一跳。

### Tripo 重贴图（2026-11-27，三件全部采用）

Tripo 的 `models/texture` 支持 `v3.5-20260815` + `extreme` + `delight`（贴图前去掉输入图里的光照）
+ `alignment=geometry`（按形体对齐）。三件都按同一组参数跑了：

```
python tools/tripo3d/tripo.py retexture --glb app/src/main/assets/cockpit/<asset>.glb \
    --prompt "<见下文提示词教训>" --variant <N> \
    --texture-model v3.5-20260815 --texture-quality extreme --delight \
    --texture-alignment geometry --max-texture 2048 --max-triangles 8000
```

| 资产 | 采用版本 | credits | 输出 |
| --- | --- | --- | --- |
| 仪表台 | `v5`（任务 `ed376817-f0d5-47a5-876a-abe57a33fa66`） | 30 | albedo 8192² + MR 1024²，6832 面 |
| 加速推杆 | `v6` 缩小增强（`v5` 提示词失败已丢弃） | 30 + 30 | 同上，7681 面 |
| 飞行摇杆 | 同上 | 30 + 30 | 同上，7380 面 |

**几何**：三角面数与包围盒一致，但**顶点数变化、UV 被后端重烘焙** ⇒ 与旧件不是逐字节同网格。
**处理**：`enhance_cockpit_asset.py --resize 2048 --keep-mr [--sharpen 1.7 --sharpen-radius 1.5]` ——
8192² 缩到 2048² 后只增强 albedo；`--keep-mr` 保留 Tripo 原生 MR 贴图
（PBR 语义比亮度反推准，且不会在 BIN 里留一张没人引用的 0.5 MB 死图）。

### 重贴图结果（2026-11-27 第二轮，用户确认仪表台材质后）

仪表台用 Tripo `models/texture` 重贴图后用户确认「材质可以」，于是三件**全部改用它**，
并用 `--keep-mr` 保留 Tripo 自带的 metallic-roughness 贴图（不再用亮度反推的那张）：

| 项 | 仪表台 | 加速推杆 | 飞行摇杆 |
| --- | --- | --- | --- |
| 任务版本 | `v5` | `v6` → 装的是 `v7`（强锐化 1.7） | `v6` → 装的是 `v7` |
| 参数 | `v3.5-20260815` · `extreme` · `delight` · `alignment=geometry` | 同左 | 同左 |
| credits | 30 | 30（v5 试错再 +30 → 共 60） | 30（v5 试错再 +30 → 共 60） |
| 贴图 | 2048² albedo（原生 8192²缩）+ **Tripo 原生 MR 1024²** | 同左 | 同左 |
| 几何 | 6832 面不变，UV 重烘焙 | 7681 面不变，UV 重烘焙 | 7380 面不变，UV 重烘焙 |
| 包围盒 | 0.552×0.320×1.000 | 1.000×0.611×0.818 | 0.705×**1.000×0.675**（原 0.674，+1 mm） |

**提示词决定成败（实测教训）**：第一版推杆 / 摇杆的提示词写了 `matte black anodized`，
Tripo 画成了近乎纯色涂层 —— 渲染空间里细节能量只剩 **0.0015**（现役 0.0055），
p95 亮度 0.58（现役 0.66），整件发闷。改成描述**材质分层与加工细节**
（`brushed aluminium with fine grain`、`ribbed rubber grip texture`、`machined panel seams`、
`allen machine screws`、`slight edge wear on metal edges only`）后回到 **0.0039**。
所以 `matte` / `clean` 这类词会把细节抹掉，要写"有什么"，不要写"没有什么"。

| 资产 | 旧（本地增强） | 新（v7） | 判读 |
| --- | --- | --- | --- |
| 推杆 | std 0.161 · p95 0.662 · 细节 0.0055 | std 0.177 · p95 0.795 · 细节 0.0041 | 明暗跨度更大、金属分层更清楚；极细纹理略软 |
| 摇杆 | std 0.162 · p95 0.692 · 细节 0.0061 | std 0.151 · p95 0.675 · 细节 0.0033 | 跨度接近；极细纹理略软 |
| 仪表台 | p95 0.689 | p95 0.689（用户已认可） | — |

**为什么极细纹理略软**：Tripo 的 8192² 输出被缩到 2048²（8192 在这类资产上是服务端放大，
本身不含更多信息），而旧贴图是原生 2048² 照片纹理。差距在小尺度高频，不在整体对比。
锐化强度从 1.30 提到 1.70 只补回约 7%（0.0039 → 0.0041）且无过曝（clip 0.01%），
说明这部分细节在源图里就没有，再锐化只有噪点。

备选件都留着，可随时换回：`tools/cockpit/out/v3_2048/`（旧 2048 增强版）、
`v5_retex/`（matte 提示词版，**不建议**）、`v6_retex/`、`v7_retex/`、
`v8_preregrade/`（材质图重写之前的版本）。
对比图：`tools/cockpit/out/hardware-retexture-compare.png`。

### 材质图重写（2026-11-27 第三轮，用户选择「标准档」）

**问题**：用户要求「材质进一步优化，贴图不改」。查下来的根因不在贴图颜色，而在
Tripo 给的 metallic-roughness 图**只有一个自由度**：

| 资产 | 拟合关系 | R² | 残差标准差 |
| --- | --- | --- | --- |
| 仪表台 | `metallic = -1.0600·roughness + 0.6793` | 0.99985 | 0.0017 |
| 推杆 | `metallic = -0.8769·roughness + 0.6211` | 0.99979 | 0.0016 |
| 摇杆 | `metallic = -0.8792·roughness + 0.6218` | 0.99978 | 0.0017 |

相关系数精确到 **-1.000**，残差只是 8 bit 量化噪声。也就是说「越亮 = 越金属」，
机壳金属与橡胶握把共用一条曲线，物理上不可能同时表达。**因此只调材质因子没有意义**：
`roughnessFactor` 从 1.0 压到 0.65，实测平均亮度 0.251 → 0.255、高光覆盖 0.13% → 0.18%。

**改法**（`tools/cockpit/regrade_material_map.py`）：保留全部基础色贴图字节，只重写 MR 图，
用基础色当分类器，把一维信号拆成两个独立轴：

| 判据 | 取值 | 依据 |
| --- | --- | --- |
| 中性色才是金属 | 饱和度 < 0.18 | 喷漆面板的彩色不会超过它 |
| 黑底 / 缝隙不算金属 | 明度 < 0.06，0.06–0.20 之间平滑过渡 | 橡胶、铭牌黑底、缝隙 |
| 金属粗糙度 | `0.10 + 0.45·原粗糙度`，上限 0.55 | 金属要足够光滑才有高光 |
| 介质粗糙度 | `0.30 + 0.70·原粗糙度`，下限 0.25 | 塑料 / 橡胶不许比金属还亮 |
| 金属度上限 | 0.90 | 标准档；保守档是 0.62 |

| 资产 | 金属度均值 | 相关系数 | 基础色贴图 | 体积 |
| --- | --- | --- | --- | --- |
| 仪表台 | 0.270 → 0.382 | -1.000 → -0.751 | 988,632 B 逐字节一致 | 1.86 MB → 2.62 MB |
| 推杆 | 0.176 → 0.429 | -1.000 → -0.679 | 811,241 B 逐字节一致 | 1.71 MB → 2.40 MB |
| 摇杆 | 0.204 → 0.419 | -1.000 → -0.698 | 815,665 B 逐字节一致 | 1.84 MB → 2.41 MB |

**不变式**（可复验）：`python tools/cockpit/verify_material_only_change.py
tools/cockpit/out/v8_preregrade app/src/main/assets/cockpit` 退出码 0，即
「基础色贴图字节一致、几何 accessor 字节一致、只有 MR 图变化」。

体积涨了约 0.7 MB / 件，原因是新 MR 图的金属/介质边界带来更多高频，PNG 压不下去；
1024² 未压缩仍只占 4 MB VRAM / 件，不影响纹理预算。

## 缩放、落位与朝向

`manifest.json` 里对应条目是 `ship/throttle_lever/v1` 与 `ship/flight_stick/v1`。
三件都要**先按 scale 缩放、再按 pivot 抬升**，顺序反了会浮空或陷进台面。

| 文件 | `spatial.scale` | 缩放后尺寸（米） | `pivot_bottom_offset_m` | 说明 |
| --- | --- | --- | --- | --- |
| `console.glb` | 1.0944 | 0.604 × 0.350 × 1.094 | 0.175 | 原始目标高度 0.35 m |
| `throttle.glb` | 0.3274 | 0.327 × 0.200 × 0.268 | 0.100 | 目标高度 0.20 m；底座扁平、单杆 |
| `joystick.glb` | 0.2901 | 0.204 × 0.290 × 0.196 | 0.145 | 目标高度 0.29 m；底座近似方形 |

> 2026-11-27 重贴图后三件的包围盒都重新量过：Y 半轴仍为 0.160 / 0.306 / **0.500**
> （摇杆原为 0.4999，取整差 1 mm），所以上表的 scale 与 pivot 继续有效。

- 原点都在**几何中心**，所以落桌 / 落台面要 **Y += pivot_bottom_offset_m**。
- 朝向：Tripo 单图生成的正面约定是本地 **+X**（与 `character` 组一致），**未接线验证**。
  第一次进模拟器时先绕 Y 试 0° / 90° / 180° 三档，确认握把朝玩家再写死。
- 可动件：这两个资产是**单网格**，没有独立的杆 / 握把节点，不能像第一代那样直接转节点做推拉。
  要做推拉 / 侧倾动画，需要本地切网格（按 Y 高度或区域分配权重）或另做派生骨架；
  当前**不做**，接线时先接静态摆件。

### 速度刻度不在模型上（2026-11-27 用户决定）

推杆底部的**速度刻度不做进模型**，改由**虚拟控制显示屏 / HUD** 显示。

| 为什么 | 依据 |
| --- | --- |
| 0.20 m 高的物件铺 1024² 贴图，一道刻线只占 1–2 像素 | 分辨率算术；贴上看不清 |
| 刻度是**会变的状态**（当前档位、限速区间），画死在贴图上就无法随档位变化 | 原则 1（模拟要对）要求刻度反映真实档位，不能是装饰 |
| 模型本体只承担「硬件形态」，读数归 UI | 与 `first-principles.mdc` 的「先算对 → 再看对 → 最后摸对」一致 |

因此：`throttle.glb` 底座上**不要**再补刻线、贴片或额外几何。接线时把档位 / 限速读数画在
虚拟屏那一层（`console.glb` 中间的黑色屏幕区域，或 HUD），数据源走档位状态机。

## 摆放约定（2026-11-27 布局图口径）

- 推杆在玩家**右前方**（+Z）、摇杆在**左前方**（−Z），两者都在仪表台前缘之外、
  各自落在自己的底座上（见 `tools/cockpit/render_layout.py` 的平移量）。
- 中心坐标：推杆 `(x=+0.38, z=+0.42)`、摇杆 `(x=+0.38, z=−0.42)`，单位米；
  这是**布局草图**，不是最终工位尺寸，接线时按玩家臂展再调。
- 托盘圆心（模型局部坐标）：左 `Z≈+0.31, X≈−0.075, r≈0.124`；
  右 `Z≈−0.30, X≈−0.078, r≈0.134`。全息锚点放在盘面之上 2–4 cm。

## 预览

| 图 | 命令 |
| --- | --- |
| 三件套布局（现役资产） | `python tools/cockpit/render_layout.py tools/cockpit/out/flight-console-layout-v2.png --assets app/src/main/assets/cockpit` |
| 优化前后对照表（含 2× 细节） | `python tools/cockpit/compare_versions.py tools/cockpit/out/flight-console-compare.png` |
| 1024 / 2048 纹素密度对照 | `tools/cockpit/out/flight-console-texel-compare.png`（同为一片 UV 区域） |
| 仪表台「原贴图 vs Tripo 重贴图」 | `tools/cockpit/out/console-retexture-compare.png` |
| 单件 3/4 | `python tools/cockpit/render_preview.py app/src/main/assets/cockpit/throttle.glb tools/cockpit/out/throttle-beauty.png --yaw 30 --pitch 18 --size 800` |
| 贴图指标 | `python tools/cockpit/tex_stats.py app/src/main/assets/cockpit/*.glb` |

`render_preview.py` 2026-11-27 起按 `metallicRoughnessTexture` 逐顶点采样并逐像素插值；
之前只读常量因子，碰到「因子 + 贴图」的材质会画错（预览说亮、真机可能不亮）。
它仍然是软件光栅化，**不是画面验收依据**。

## 校验

```
python tools/tripo3d/tripo.py validate app/src/main/assets/cockpit/console.glb \
    --max-triangles 8000 --max-texture 2048 --max-materials 1
python tools/tripo3d/tripo.py validate app/src/main/assets/cockpit/throttle.glb \
    --max-triangles 8000 --max-texture 2048 --max-materials 1
python tools/tripo3d/tripo.py validate app/src/main/assets/cockpit/joystick.glb \
    --max-triangles 8000 --max-texture 2048 --max-materials 1
```

三份都 `PASS`（2026-11-27 第二轮：贴图 2048² + MR 1024²，面数与几何未变）。

## 档位

| 项 | 档位 | 依据 |
| --- | --- | --- |
| 面数 / 贴图预算 | `模拟器已验证`（仅静态校验） | CLI 三条 PASS；未进模拟器 / 真机 |
| 托盘位置与半径 | `未验证` | 仅脚本实测（Hough 圆 + 世界坐标） |
| 三件的观感（重贴图版） | `未验证` | 软件光栅渲染 + 模型查看器；未进模拟器 |
| 贴图锐度 / 对比度 | `模拟器已验证`（仅指标） | `tex_stats.py` + 渲染空间 p95 / 拉普拉斯；**指标不是人眼结论** |
| 2048² 贴图的上传 / 首帧代价 | `未验证` | KB C87 只量过我们自己 CPU 建纹理（1024² 1.04–1.20 s 主线程）；GLB 内嵌 2048² 由运行时加载，是否同样阻塞未测 |
| 金属光泽 | `未验证` | 现役用 Tripo 原生 MR 贴图（PBR 语义，比亮度反推可信）；运行时是否有 IBL 仍未知 |
| UV 重烘焙后的贴图错位 | `未验证` | 重贴图是后端重烤 UV（顶点数有变化），软件渲染看不出缝；需在模拟器看接缝 / 拉伸 |
| 商用条款 | `未验证`（只核对页面与随包 LICENSE） | 参考照仅作输入、未随包；未做法律审查 |
