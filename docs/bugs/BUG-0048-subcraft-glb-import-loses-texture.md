# BUG-0048：导入 glb 后只有白模，原贴图没了

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-06 |
| 最后更新 | 2026-11-06 |
| 状态 | 已修复 · 待真机（修复是操作步骤，不是代码改动） |
| 复现次数 | 1 |
| 影响模块 | 资源管线（starship 涂装）· 外部工具 SubCraft |
| 回归锁 | 无 JVM 锁（外部 GUI 工具）；判据 = `extract_texture.py` 导出的贴图哈希 + 人眼 |
| 相关文档 | [`subcraft-workflow.md`](../resources/starship/subcraft-workflow.md) · [`docs/changes/2026-11-06-starship-livery-grey-white-palette.md`](../changes/2026-11-06-starship-livery-grey-white-palette.md) §2.5 |

## 1. 现象（关键词优先，写用户原话）

> **用户原话**：「导入glb之后纹理texture丢失，只有白模」

| 关键词 | 说明 |
| --- | --- |
| `只有白模` / `白模` | 用户口语；3D 视图里整机纯白，没有任何灰白底 + 金纹 |
| `纹理丢失` / `texture 丢失` | 同义报告说法 |
| `baseColorTexture` | glTF 里确实存在的字段（不是模型本身没贴图） |
| `Import texture set as a fill layer` | SubCraft 里真正的入口 |
| `only paint layers can be painted` | 伴随出现的状态栏提示（见 §3 根因 B） |

**可观察的行为**：

- 在 SubCraft 里 `New project from a model…` 打开 `tools/tripo3d/out/starship/hull/lxz01.glb`
  或 `app/src/main/assets/starship/hull_v1.glb`，视口里模型是**纯白**，Layers 面板**没有任何图层**。
- 同一个 `.glb` 在 Blender / 本项目的模型查看器里是有贴图的。
- 新建一个 fill layer 后仍然刷不上，状态栏提示
  `Can't paint here: only paint layers can be painted (select a paint layer)`
  （`C:\Users\MSI1\AppData\Local\SubCraft\logs\subcraft.log`，2026-11-06 10:13:03 / 10:15:47 各一条）。

**不成立的行为**（用来排除误解）：

- 不是 GLB 里没有贴图：`hull_v1.glb` 的 `materials[0].pbrMetallicRoughness.baseColorTexture` 存在、
  `images[0]` 是 `image/jpeg`（2048²）；`lxz01.glb` 同样有（4096²）。
- 不是文件损坏 / 路径含非 ASCII：换 `hull_v1.glb`（纯 ASCII 路径）一样白。
- 不是显存 / 分辨率问题：示例工程 SampleCrate 自带材质显示正常。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 真机 Windows 10.0.26200 · SubCraft v0.2.1（`E:\SubCraft\SubCraft.exe`） |
| 前置 | 目标 `.glb` 内嵌 `images[]` + `materials[].baseColorTexture` |
| 步骤 | 1. `New project from a model…` 选 `.glb`<br>2. Template 任选、Create project<br>3. 看 3D 视图与 Layers 面板 |
| 触发概率 | 必现（100%） |

## 3. 根因

**一句话**：SubCraft 的 glTF 导入器**只取几何 + UV + 材质名，把 `images` 直接丢掉**，
所以内嵌贴图永远不会变成图层；而"在填充层上画"会被拒（只有画图层可画），
于是用户看到的就是"白模 + 怎么都画不上"。

- **根因 A（路径：`crates/mesh/src/import.rs` → `load_gltf`）**：

  ```rust
  let (doc, buffers, _images) = gltf::import(path).map_err(|e| ImportError::Gltf(e.to_string()))?;
  ```

  `_images` 带下划线 = 编译器确认**未使用**。函数体只读 `positions` / `normals` /
  `read_tex_coords(0)` 和 `prim.material().name()`（仅当名字用来建材质槽），
  **没有任何一处把图像挂到 fill layer**。这条单独成立即可造成现象。

  对照：`crates/ui/src/new_project.rs` 的 New Project 只决定 template / resolution /
  texture sets / UDIM / 法线格式，**没有"导入贴图"选项**；源码注释写明只有 `.spp`
  （Substance Painter 工程）会带贴图进来。

- **根因 B（路径：`crates/ui/src/panels/brush.rs` 的 `material` 段 + `crates/app` 的绘制校验）**：
  用户按"先铺底"的直觉新建 fill layer（`Ctrl+Shift+F`）后直接在模型上刷，
  被拒并提示 `only paint layers can be painted`。fill layer 只能由其 `Color` 行的图片
  或程序化源提供内容，**笔刷只写画图层**。这是第二个误解点，与 A 独立。

**为什么以前没发现**：ArmorPaint（Haxe 版）确实会导入 `.glb` 的贴图，Blender 也会，
所以"导入就有贴图"被当成所有工具的默认行为；文档也只写了"导入模型"，没写"贴图要自己铺"。

## 4. 修复

不是改 SubCraft 源码（那要 Rust 工具链 + 改第三方代码），而是把**正确操作**固化成一步：

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 从 GLB 抽出内嵌 albedo，命名词以让 SubCraft 的贴图分类器认成 BaseColor | `tools/tripo3d/extract_texture.py` → `docs/resources/starship/hull_v1_albedo.jpg`（2048²）、`docs/resources/starship/lxz01_albedo.jpg`（4096²） |
| 2 | 用 Layers 工具栏的 **image 图标**（悬停 `Import texture set as a fill layer…`）一次性建成带 Base Color 的 fill layer | `crates/ui/src/panels/layers.rs:174` |
| 3 | 文档写清"填充层不能画、要再加画图层" | [`subcraft-workflow.md`](../resources/starship/subcraft-workflow.md) §2 |

依据（为什么第 1 步的文件名必须是 `*_albedo` 之类）：
`crates/assets/src/texture_maps.rs:56` 的识别表把
`"basecolor" | "basecolour" | "albedo" | "diffuse" | "diff" | "color" | "colour" | "col" | "bc"`
映射为 `BaseColor`；识别不到后缀的图会被跳过。
投影默认值不需要改：`crates/doc/src/fill.rs` 的 `impl Default for Projection` 是
`mode: Uv, scale: [1.0, 1.0], rotation_deg: 0.0, offset: [0.0, 0.0]` —— 正是我们要的。

**不变式**：

> 任何"把 `.glb` 交给 SubCraft"的流程，都必须先产出同名 `*_albedo.jpg` 并作为 fill layer 导入；
> 只要 Layers 面板里没有一条带 Base Color 图片的图层，视口就一定会是白模。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| GLB 内容检查（Python 解析 JSON chunk） | `hull_v1.glb` 2048² JPEG、`lxz01.glb` 4096² JPEG，两者 `baseColorTexture` 均存在 | `真机已验证` |
| `extract_texture.py` 导出 | `hull_v1_albedo.jpg` 与内嵌字节 **SHA-256 完全相同**（`81443248…814B40`）；`lxz01_albedo.jpg` 4096²、均值 RGB `(0.515, 0.473, 0.413)` | `真机已验证` |
| SubCraft 导入器行为 | 源码 `load_gltf` 丢弃 `_images`（本次读的是 `main` 分支原文） | `真机已验证`（读源码 + 用户日志一致） |
| 一键建 fill layer → 视口出现涂装 | 本轮**没有实跑这一步**（用户在操作该窗口，避免抢鼠标） | `未验证` |

**未验证的部分**：

- `Import texture set as a fill layer…` 在 4096² 图上的实际耗时与内存（工程是 2048，导出会降采样）。
- 该 fill layer 在 `hull_v1.glb` 的 1342 块 UV 岛上是否零错位（理论上 UV 投影 + 原始贴图应逐像素对齐）。

## 6. 复测清单（每次换模型 / 换工具版本）

```powershell
# 1) 确认模型里确实有贴图，并把它抽出来
python tools\tripo3d\extract_texture.py <模型.glb> docs\resources\starship\<名字>_albedo.jpg
```

人工判据：

- 文件名必须带 `albedo` / `basecolor` / `color` 之一（分类器才认成 Base Color）
- SubCraft 里 Layers 出现一条 fill layer，其 **Properties → Color** 显示该图片名
- 视口灰白底 + 金纹回来 = 通过；仍是白模 = 该图没被认成 Base Color（改名重试）

## 7. 踩坑教训（本 bug 最值钱的部分）

1. **"能在别的软件里看到贴图" ≠ "这个软件会导入贴图"**。判断只能靠源码或实测，
   不能靠 `.glb` 里字段存在。
2. 导入器丢 `images` 这种事，**读一行源码就定了**（`_images` 下划线变量是强信号），
   比反复重装 / 换格式快得多。
3. 填充层 ≠ 画图层。"先铺底"和"要下笔"是两个图层，缺一条就以为自己画坏了。
4. 接第三方工具时，**先验证"能导"再教用户操作**：这次是先读源码再给步骤，没有先写文档。

**如果只能留一句**：白模 = 贴图没进图层，不是模型没贴图；先 `extract_texture.py` 抽出 `*_albedo.jpg`，
再用 Layers 的 image 图标建填充层。

## 8. 复现历史（旧 bug 复现时追加；首次修复也记一行）

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-06 | 真机 Windows · SubCraft v0.2.1 | `New project from a model…` 打开任何内嵌贴图的 `.glb` | —（首次） | — |

## 9. 未决 / 边界

- 若以后改回 ArmorPaint 付费版 / 换成别的工具，**这条记录不适用**：那些工具会导入贴图，
  这条的前置（导入器丢图）就不成立。
- `lxz01_albedo.jpg` 偏暖（R>G>B，均值差 0.04/0.06），与「磨砂灰白」规范不一致；
  这是 v15 之后又一次偏米黄，若要与 `hull_v1` 对齐还需走 `regrade_albedo.py`。
