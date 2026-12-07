# 修改报告：两件乐器改回「透明水晶」并补上真折射

- 日期：2026-12-06
- 触发：用户反馈（第三次改口）
- 影响面：需求 · 设计 · 代码（`tools/asset/`、`tools/model-viewer/`）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 需求修正 | 材质**不要透明**，要"像贝壳内壁 / 珍珠那样闪亮反光" | 材质**要透明**，并在透明基础上加"光线折射" | 用户 2026-12-06 原话：「还是改回透明状吧，透明材质增加光线折射滤镜试试」 |
| 2 | 设计 | `alphaMode = BLEND` + alpha 0.62 + `KHR_materials_iridescence`（半透明水晶，无折射） | `OPAQUE` + `KHR_materials_transmission` / `_volume` / `_ior` / `_clearcoat` / `_iridescence` | 同上；规范要求 transmission 材质为 OPAQUE |
| 3 | 设计 | 材质改为不透明贝母：`roughness 0.08`、12 格暖色晕彩带（蜜桃粉 → 薄荷青 → 蓝紫） | 材质改回水晶：`roughness 0.05`、12 格淡冷青带 + 体积吸收染色 | 同上 |
| 4 | 设计 | 软光栅预览 = 不透明 + 菲涅耳环境反射 | 软光栅预览 = alpha 混合 + **屏幕空间折射** + 格子房间背板 | 不透明预览看不出透明，透明预览看不出折射；必须有虚拟背景才能判 |
| 5 | 新增能力 | 模型查看器只有纯色背景 | 新增「折射检验室」（内翻格子房间），并对透射材质**自动打开** | 屏幕空间折射只能弯折"画面上已有的东西"，纯色背景下与普通半透明无法区分（实测） |
| 6 | 新增能力 | 查看器截图靠 `browser_take_screenshot` | `__modelViewer.snapshot()` 直接从 canvas 取像素；`preserveDrawingBuffer: true` | 后台标签的 rAF 被节流，浏览器截图拿到旧帧（实测：像素已是红色、截图仍是旧画面） |
| 7 | 命名 | `build_nacre_instruments.py` / `nacre_*_v1.glb` | `build_crystal_instruments.py` / `crystal_*_v2.glb` | 材质口径从"贝母"回到"水晶"，`v2` 表示带真折射 |

## 2. 每条变更的展开

### 2.1 材质：从"不透明贝母"回到"透明水晶 + 折射"

- **原来的设计**（`2026-12-06-nacre-instruments-material.md`）：`OPAQUE`、`roughness 0.08`、
  `metallic 0`、`doubleSided`，12 格暖色晕彩带按顶点法线取格，叠
  `KHR_materials_iridescence`（factor 1.0）。
- **新的设计**：

| 扩展 | 值 | 作用 |
| --- | --- | --- |
| `KHR_materials_transmission` | `transmissionFactor = 0.68` | 光泽透射：背景被弯折着透过来 |
| `KHR_materials_volume` | `thicknessFactor 0.15`、`attenuationColor (0.36, 0.72, 1.00)`（线性）、`attenuationDistance 0.18` | 按厚度染色，做出晶体体积 |
| `KHR_materials_ior` | `1.55` | 折射率 |
| `KHR_materials_clearcoat` | `clearcoatFactor 1.0`、`clearcoatRoughnessFactor 0.03` | 表面锐利镜面反射 |
| `KHR_materials_iridescence` | `factor 0.35`（从 1.0 降下来） | 折射边缘的彩边 |

  材质保持 `OPAQUE`、`baseColorFactor = [1,1,1,1]`、`roughness 0.05`、`metallic 0`、`doubleSided`。

- **为什么改**：用户原话就是"改回透明 + 光线折射"。技术路径不是"把 alpha 调低"，
  而是 Khronos 的物理透射三件套（transmission / volume / ior），它们才真正弯折光线。

- **实测踩出来的三条**（写下来免得下次重踩）：

  1. **`alphaMode = BLEND` 与 `transmission` 不能叠**。第一版把 alpha 0.62 当"兜底透明"，
     结果两者把透明度乘了两遍：模型在格子背景上**直接消失**，只剩一圈淡边。
     透射是"光泽透射比例"，alpha 是"像素覆盖率"，同时开等于透明两次。
     glTF 规范同样要求 transmission 材质为 OPAQUE。
     **降级代价（明说）**：不认扩展的加载器会看到不透明的白瓷件，而不是半透明。
  2. **没有 clearcoat 的水晶读不出形体**。薄壳模型只有一层表面，透射 100% 时没有任何明暗线索；
     加一层低粗糙度清漆后，每块切面各自反射出一条亮带，形体立刻成立。
     这一条是"能不能看见"的开关，不是装饰。
  3. **`thicknessFactor` 给薄了，`attenuation` 完全不起作用**。实测 0.05 m 时模型与背景同色；
     0.15 m 才有可辨认的体积染深。这是"薄壳模型的等效光程"，不是真实壁厚（琴盖实际 35 mm）。

- **影响**：
  - `tools/asset/build_crystal_instruments.py`（原 `build_nacre_instruments.py`）：调色板、
    图集、材质、扩展、软光栅预览全部重写；
  - `crystal_piano_v2.glb` 1 744 面 / 784.6 KB、`crystal_pipa_v2.glb` 872 面 / 718.5 KB；
  - 否定 `2026-12-06-nacre-instruments-material.md` 的材质结论（形体、面数、尺寸不变）。

- **没覆盖的**：
  - **色散**（`KHR_materials_dispersion`）：引擎二进制 0 命中，做不了真实波长分离，
    彩边只能用 `iridescence` 近似；
  - 折射**只弯折屏幕空间**，背后是空天（太空 / 天空）时看不出来 —— 这是技术的固有限制，
    不是实现缺陷；
  - 设备端观感 `未验证`（资产仍在 `tools/asset/out/`，没接进 APK）。

### 2.2 模型查看器：新增「折射检验室」与像素级截图

- **原来的设计**：纯色背景 + `browser_take_screenshot` 取证。
- **新的设计**：
  1. 「折射检验室」按钮：一个内翻的大盒子（`BackSide` + `MeshBasicMaterial` + 程序化格子贴图），
     边长取包围球半径 × 8；**检测到 `transmission > 0` 的材质时自动打开**，并在状态栏写明原因。
  2. `__modelViewer.snapshot(width)`：先 `renderer.render()` 再**同步** `drawImage` 到 2D canvas，
     返回缩好的 dataURL。为此 `WebGLRenderer` 开 `preserveDrawingBuffer: true`。
  3. `fitView` 对透射材质用 **1.25×** 取景（不透明件仍是 1.9×）：薄壳水晶在小画幅里只剩一圈轮廓。
- **为什么改**：
  - 屏幕空间折射必须背后有内容。纯色背景下 `transmission` 与 alpha 混合在画面上**完全一样**，
    很容易误判成"材质没导进来"；
  - 后台标签的 rAF 会被节流，浏览器合成层不更新：实测用 `readPixels` 读到目标色 `(250,16,20)`，
    而 `Page.captureScreenshot` 仍返回旧画面。取证必须从 canvas 本身取。
- **影响**：`tools/model-viewer/viewer/app.js`、`index.html`；新增 `tools/model-viewer/decode_snapshot.py`
  （把 CDP 落盘的 dataURL / JSON 解码成 PNG 并缩放）。
- **没覆盖的**：导出四视图（`exportMultiviews`）用的是独立 renderer，**不含**折射检验室，
  所以四视图仍是纯色背景。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `tools/asset/build_crystal_instruments.py` 文件头 | 三次改口的轨迹表、材质机制表、平台支持证据、三条实测结论 |
| `docs/changes/2026-12-06-nacre-instruments-material.md` | 顶部标注"材质结论已被 `2026-12-06-crystal-refraction-instruments.md` 推翻" |
| `docs/changes/2026-12-06-nacre-true-iridescence.md` | 同上（干涉仍保留，但强度降到 0.35） |
| `docs/changes/README.md` | 新增本行索引 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 引擎二进制静态扫描 | `/system/lib64/libspatial.engine.so`（60 650 624 B，PICO Spatial 6.2.8）命中 `KHR_materials_transmission` / `_volume` / `_ior` / `_clearcoat` / `_iridescence` 与 `transmissionFactor` / `thicknessFactor` / `attenuationColor` / `attenuationDistance` / `clearcoatFactor` / `clearcoatRoughnessFactor`；`KHR_materials_dispersion` 与 `screenSpaceRefraction` **0 命中** | 模拟器已验证（静态事实） |
| GLB 结构检查 | `extensionsUsed` 五项齐全、**无** `extensionsRequired`、`alphaMode` 字段不存在（OPAQUE）、`baseColorFactor.a = 1.0` | 模拟器已验证 |
| three.js r160 解析 | `MeshPhysicalMaterial`：`transmission 0.68`、`ior 1.55`、`thickness 0.15`、`attenuationColor #a3dcff`、`attenuationDistance 0.18`、`clearcoat 1`、`clearcoatRoughness 0.03`、`iridescence 0.35`、`transparent false`、`opacity 1` | 模拟器已验证 |
| 画面 A/B：`transmission 0.68` vs `0` | 平均绝对差 **6.324**，**17.36%** 像素差 > 16，差异完整覆盖模型轮廓 | 模拟器已验证 |
| 画面 A/B：`ior 1.55` vs `1.0` | 平均绝对差 **0.987**，**2.91%** 像素差 > 8，差异集中在模型边缘与内部（= 折射偏移量） | 模拟器已验证 |
| 预算硬门 | 钢琴 1 744 面 / 784.6 KB、琵琶 872 面 / 718.5 KB，均 ≤ 8 000 面，1 材质 / 1×1024² 图集 | 模拟器已验证 |
| 设备端出画 | 资产未接进 APK，引擎是否真的按扩展渲染**没有验证** | 未验证 |

## 5. 未决问题

1. **设备端是否真的出折射**：二进制里"认识字段"不等于"已实现渲染"。要把资产接进
   `app/src/main/assets/` 并在模拟器里实拍一次才算。这是唯一重要的未决项。
2. **薄壳水晶的观感边界**：模型是薄壳（琴盖 35 mm），物理上就是玻璃片；
   想要"厚实冰雕"必须改形体（加厚 / 实心），不是调材质能解决的。是否要改属产品决策。
3. **`fitView` 的 1.25× 只对查看器生效**，接进工程后在世界里的取景由 Stage 决定。
4. **导出四视图不含折射检验室**：需要多视图时得另加参数（本轮没做）。
