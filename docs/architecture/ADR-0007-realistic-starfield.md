# ADR-0007：真实星空的渲染路线

- 日期：**2026-10-31**
- 状态：**待定**（路线需负责人从 §4 的三条中选一条）
- 触发：全透视截图对比 ESO 真实银河照片，差距过大
- 影响范围：`universe` 模块的星空渲染（`StarMapTexture` / `StarPointMesh` / `UniverseStage` / `Porthole`）
- 相关：[`../astronomy/star-catalog.md`](../astronomy/star-catalog.md)、KB `05-observed-limits.md` C10

---

## 1. 现状：画面上到底缺什么

当前实现是「**烘焙等距柱面贴图 + 少量点面片**」：

| 组件 | 做法 | 位置 |
| --- | --- | --- |
| 银河带 | 程序化：银道坐标下的高斯带 + 幂律闪烁 | `StarMapTexture.kt` |
| 星点（贴图内） | 把 HYG 星表投影到 2048×1024 画布上逐星绘制 | `StarMapTexture.kt` |
| 星点（几何） | 8903 颗星 → `createStarPointMesh`，每颗一个 quad，alpha 由星等映射 | `StarPointMesh.kt` |
| 材质 | `UnlitMaterial` + `BlendingMode.TRANSPARENT` + 关闭 tone mapping | `Porthole.kt` / `UniverseStage.kt` |

把截图和真实照片逐项对比，差距可以归到 **5 个具体原因**（不是"画得不够细"）：

| # | 现象 | 原因 | 是否可改 |
| --- | --- | --- | --- |
| R1 | 亮星是硬边圆斑，暗星几乎看不见 | 点面片尺寸 + alpha 用**幂函数**映射；真实恒星在屏幕上**始终是亚像素点**，观感由 PSF（点扩散函数）与眼睛/光学的眩光决定 | ✅ |
| R2 | 星密集区反而变暗、互相"吃"掉 | `TRANSPARENT`（alpha over）会把前面的星当作遮挡；恒星是**光源**，必须**加法混合** | ✅ `BlendingMode.ADD` 已在 `core-6.1.9-api.jar` 中确认 |
| R3 | 银河只有"一片糊的雾"，没有尘埃带、没有银心凸起 | 程序化高斯带**做不出**观测影像里的暗尘埃带分形结构 | ✅ 需换真实影像 |
| R4 | 颜色偏灰、亮度层次平 | 星等 → 亮度的映射不是 `10^(-0.4·m)` 的对数关系；B−V → RGB 近似过粗 | ✅ |
| R5 | 亮星周围没有光晕 | 没有 PSF / glare 后处理 | ⚠️ 需要 shader |

**关键结论：R1/R2/R4 是参数与混合模式问题（几十行代码），R3 是素材问题，R5 是管线问题。**

---

## 2. 调研：别人怎么做出"真实"星空

| 项目 | 做法（可借鉴的点） | 许可 | 档位 |
| --- | --- | --- | --- |
| **Celestia** / `CelestiaStarRenderer`（Askaniy 分支） | 恒星当**点**画；用 Spencer 1995 视锥细胞感知模型构造**有界解析 PSF**，把辐照度积成屏幕亮度；星等 → 辐照度 `10^(-0.4m)`；支持 sRGB/线性两种输出 | **GPL-2.0**（2026-11-02 核实；本表此前误记为 MIT） | ❌ **代码不可移植**。Spencer 1995 是公开论文，**按论文自己写** |
| **CosmoScout VR** `csp-stars` | GPU 端把每颗星铺到 **2×2 像素**并按比例分配能量（软件光栅化亚像素点）；随后做**感知型 glare** 后处理；接 Gaia DR3 / Tycho-2 | MIT | 公开源码 |
| **Gaia Sky** / **Asterarium** | billboard quad + 按**立体角**缩放 + **加法混合**；B−V → 线性 RGB | **LGPL-3.0** | ⚠️ 弱传染，按"不抄"处理，只参考公开做法 |
| **Stellata**（alexmensch） | 体积银河 raymarch、逐星三维消光、按视星等实时重算亮度 | **AGPL-3.0** | ❌ 代码不可移植；`SCIENCE.md` 的文献清单可用（[调研稿](../design/sky-generation-research.md) §2） |
| **ESO Milky Way Panorama**（Serge Brunier） | 真实 360° 银河全景照片，含真实尘埃带与银心 | **CC BY 4.0（必须署名）** | 素材 |

三条共性（这才是"真实感"的来源，与分辨率无关）：

1. **恒星是亚像素点，不是小球**——大小由 PSF 决定，亮度才是能量；
2. **加法混合**——星星之间是叠加，不是遮挡；
3. **银河带优先用真实观测影像**——尘埃带是分形结构，解析式复现不了。
   但**离开太阳附近就没有影像可选**，只能由密度场积分 + 消光算出来，
   细节用分形噪声补（[调研稿](../design/sky-generation-research.md) §4）。两种来源必须分清，不许混称"真实"。

---

## 3. SDK 能力核对（决定哪条路线可实现）

| 能力 | 结论 | 档位 |
| --- | --- | --- |
| `BlendingMode.ADD` | ✅ 存在；`UnlitMaterial.create(BlendingMode.ADD)` 可用 | `core-6.1.9-api.jar` `javap` 确认 |
| `setApplyToneMapping(boolean)` | ✅ 存在，可关掉色调映射避免加法叠加被压暗 | 同上 |
| 顶点色 | ✅ `createStarPointMesh` 已在使用 | 已在跑 |
| 自定义着色器 | ⚠️ 只有 `ShaderGraphMaterial.loadFromAssetBundle(...)`，**不能在 Kotlin 里写 shader**，必须先离线做出 AssetBundle | 同上（方法签名确认，**能否加载成功未验证**） |
| 后处理（glare / bloom） | ❌ 未见公开 API | 未验证 |

**推论：** R5（PSF 光晕）只能靠 ① 离线 shader AssetBundle（成本高、需外部工具链），
或 ② 用**多层贴图模拟**（星点纹理本身烘焙出光晕，靠加法混合叠出效果）。后者零新依赖。

---

## 4. 三条路线

### 路线 A：参数与混合修正 + 换银河素材（最小改动）

1. 星点面片改用 `BlendingMode.ADD`，尺寸压到亚像素量级（2–3 屏像素，能量守恒靠亮度补）；
2. 星等 → 亮度改 `10^(-0.4·m)` 归一化，不再用幂函数；
3. 星点纹理烘焙成**带光晕的小圆斑**（一次生成，多处复用），靠加法混合自然叠出亮星光晕；
4. 用 ESO Brunier 全景（裁到 8K 等距柱面，或按 4K×2 分块）替换程序化银河带，暗处仍可叠程序化补充；
5. 保留 HYG 星表不动（8903 颗已够，`star_catalog.bin` 53 KB）。

- 代价：约 1 天；素材要写 `SOURCE.md` 并在应用内署名（CC BY 4.0）
- 风险：8K 贴图在 4 GB 模拟器上有 OOM 风险 → 分块或降到 4K 先验

### 路线 B：A + 真实 PSF 管线

在 A 之上，把 **Spencer 1995** 的有界解析 PSF 自己实现后烘进星点纹理（按星等分档出几张纹理），
并用 `ShaderGraphMaterial` + 离线 AssetBundle 做真正的屏空间 glare。
（**不能抄 Celestia 的代码**：它是 GPL-2.0，见 §2；按论文写是允许的。）

- 代价：3–5 天，且要引入外部 shader 制作工具链
- 前置：必须先验证 AssetBundle 路线在模拟器里能加载（未验证项）

### 路线 C：全 GPU 亚像素点（CosmoScout 做法）

需要自定义 shader 与 GPU 侧光栅化，SDK 不开放 → **不建议**。

---

## 5. 建议

**先做路线 A**，它命中 R1–R4 四个差距，且不引入新工具链；
A 做完再拍 A/B 的效果对比截图，然后判断 R5（光晕）是否值得付 AssetBundle 的代价。

---

## 6. 待决定（需负责人拍板）

| # | 事项 | 选项 |
| --- | --- | --- |
| Q1 | 银河素材 | ① ESO Brunier 全景（真实，需署名）② 继续程序化但加尘埃带噪声 ③ 先只做 A 的 1–3 步，素材后议 |
| Q2 | 贴图分辨率 | 4K 分块（稳）／ 8K 单张（更清晰，模拟器有 OOM 风险） |
| Q3 | 是否要光晕（R5） | 舷窗已采用共享径向纹理，见 §8。 |

---

## 7. 验收方式

同一次进程内、同一面墙、同一视角，各截一张"改前 / 改后"（`adb screencap` 与模拟器截图按钮
逐像素一致，见 KB C22），按 KB C20 连拍取含 3D 内容的帧，再与 ESO 照片并排比对。

---

## 8. 舷窗光晕的实现取舍（2026-12-16）

Q3 在舷窗路径采用路线 A 的径向纹理。背景亮星共享一张小图，中央恒星单独使用亮核和散射两层。
亮核必须跟随天体，散射则随头显朝向变化。分层后无需读取场景颜色，也无需为转头重烘贴图。
代价是每个共享天球比单层方案多一个透明四边形和相应的像素填充。真机开销待测。

夹角与增益由纯计算的 `universe/StarGlareOptics` 给出，`porthole/StarGlareLayer` 持有渲染实体并提交变换与颜色。
该决定只覆盖舷窗。参数见[宇宙视觉 §6.7.3](../design/universe-visuals.md)，验证见[动态光辉报告](../changes/2026-12-16-view-dependent-starlight.md)。
