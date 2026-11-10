# 修改报告：GLB 工具加「仅贴图」导出模式（只换贴图、几何不动）

- 日期：2026-11-06
- 触发：用户提出（见 §2.1 原话）
- 影响面：工具（`tools/blender-glb`、`tools/tripo3d`）· 资产流水线（`assets/starship/*.glb`）· 无 Kotlin 代码改动

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 工具功能 | 「导出 GLB…」只有一种行为：Blender 完整导出（重排顶点、重算法线） | 按钮右侧加下拉框，两种模式：`模型+贴图（完整导出）` / `仅贴图（几何不动）` | 用户 2026-11-06 原话 |
| 2 | 工具功能 | 只改贴图要手工跑 `python tools/tripo3d/replace_texture.py <glb> <png> <out>` | 窗口里选「仅贴图」→ 自动从 Blender 取画好的贴图 → 自动装回原始 GLB → 输出完整 `.glb` | 用户原话「导出时需要将贴图替换工作完成」 |
| 3 | 实现位置 | `replace_texture.py` 自己解析 GLB | 抽出 `tools/tripo3d/glb_texture.py`（槽位识别 + 替换 + 几何校验），命令行与 GUI 共用 | 避免两处各修一半 |
| 4 | 桥接协议 | `ping` / `import_glb` / `save_blend` / `export_glb` / `paint_mode` | 新增 `export_images`（把材质贴图存成 PNG）；`ping` 追加 `source_glb`（本会话导入过的模型） | 本报告 §2.2 |
| 5 | 行为修正 | 绘制画布取材质里**第一个** `TEX_IMAGE` 节点 | 按 Principled 槽位判角色，优先 `base_color`，并遍历全部材质槽 | [BUG-0046](../bugs/BUG-0046-paint-canvas-picks-wrong-texture.md) |
| 6 | 打包 | PyInstaller 只带 `blender_bridge.py` | 追加 `glb_io.py` / `glb_texture.py`，并 `--exclude-module numpy,PIL`（exe 仍 10.9 MB） | 见 §2.5 |

## 2. 每条变更的展开

### 2.1 两种导出模式的分工

- **用户原话**：「我注意到导出 glb 会提示如果只改贴图，建议使用某个 .py 脚本。需要将此脚本功能集成进这个 exe 程序，
  导出 GLB 按钮右边增加一个下拉框，用于选择导出模式，glb模型+贴图导出/glb贴图导出，注意'glb贴图导出'也会
  直接输出完整 glb 文件，其中包括原来的模型和被替换的贴图。」
- **原来的设计**：`_on_export` 每次都弹「会重写几何」警告，然后调 `export_glb`。想只改贴图必须退出窗口、
  记清原始 GLB 路径、手敲 Python 命令。
- **新的设计**：

| 下拉项 | 内部代号 | 行为 | 几何 |
| --- | --- | --- | --- |
| 模型+贴图（完整导出） | `model` | `bpy.ops.export_scene.gltf(export_format="GLB", export_apply=True)` | 被重排 / 重算，形体可能变化 |
| 仅贴图（几何不动） | `texture` | 读原始 GLB → 从 Blender 取贴图 PNG → 替换 `images[i]` 的 bufferView 字节 → 写新 GLB | **逐字节保留**（写出后逐 accessor 校验） |

- 默认值 `model`（沿用旧行为，不让人一上来就踩新路）；选择记进配置 `export_mode`，下次启动照旧。
- 「仅贴图」在界面上**不再弹「会重写几何」的警告**（那个警告本来就不适用于它），
  改为在日志里写清底稿、目标槽位、替换前后尺寸。

### 2.2 「仅贴图」到底输出什么、贴图怎么装回去

用户原话：「我不太理解贴图导出会导出什么文件，并且贴图如何应用到原来的 glb 模型文件上替换原贴图」。

- **输出**：一个**完整的 `.glb`**（默认文件名 `<原文件名>_tex.glb`），不是松散的 png。
  里面是原封不动的网格 + 换掉的那张图，游戏 / 引擎直接加载即可。
- **贴图从哪来**：Blender 里画的时候，笔触只落在 `bpy.data.images` 的内存像素上，
  **磁盘上没有这个文件**。所以由桥接的新命令 `export_images` 让 Blender 自己把
  材质用到的每张贴图 `Image.save(filepath=…, format="PNG")` 存成 PNG，GUI 再读这些 PNG 的字节。
  - 实测：底色图 2048² 存成 PNG 后与原始 JPEG 解码结果**逐像素相同**（`max channel diff = (0,0,0)`），
    即这条路径只换容器不损失画质。用 `save_render` 会过一遍色彩管理（AgX 视图变换），颜色会整体偏，已避开。
- **装到哪一张**：按**材质槽位角色**匹配，不按文件名（Tripo 的图名是随机 UUID，
  Blender 还会给无名图生成 `Image_1`）：
  读 GLB 的 `materials[].pbrMetallicRoughness.baseColorTexture` → `textures[i].source` → `images[j]`，
  得到「第 j 张是底色」；再在 Blender 侧按 Principled BSDF 的 `Base Color` 连线反查同名角色的贴图。
- **怎么换**：只改 `images[j].mimeType` 与它那个 `bufferView` 的字节，然后整体重排 BIN 的
  `byteOffset`（因为图片大小变了）。顶点 / UV / 索引 / 材质因子的**内容**一个字节都不动。

### 2.3 几何不变式与校验

- 不变式：**写出后，原文件每个 accessor 的数据字节与新文件对应 accessor 完全一致。**
- `glb_texture.verify_geometry_unchanged()` 每次写盘后跑一遍（1.5 MB 文件 ≈ 10 ms），
  任一 accessor 不一致就抛错，日志写「几何：已逐字节校验 N 个 accessor」。
- 为什么值得每次多读一遍：这个模式唯一的卖点就是几何不变，而顶点漂移几毫米肉眼看不出来。

### 2.4 已知代价：文件会变大

底色图从 Tripo 的 JPEG（1.22 MB）换成 PNG（2.98 MB，实测 `hull_v1.glb` 1.54 MB → 3.26 MB）。
这是**故意的**：JPEG 重编码会把画好的细节重新压糊，与用户此前反馈的「金纹糊成脏痕」直接冲突。
日志里会写「1224 KB → 2983 KB」，让体积变化可见。要压预算时再单独做一次量化为调色板 / WebP，不在本模式里做。

### 2.5 打包与依赖

- `app.py` 通过 `sys.path` 找 `tools/tripo3d/glb_texture.py`；冻结后它与 `glb_io.py` 一起落在
  `sys._MEIPASS`，由 `pack.ps1` 的 `--add-data` 显式带入。
- `glb_texture.py` 只用标准库（尺寸解析自己读 PNG/JPEG 头），**不引入 PIL**。
- `glb_io.py` 的 `import numpy` 改成在 `accessor_view()` 内惰性导入，
  于是打包可以 `--exclude-module numpy`，exe 仍是 10.9 MB（不排除要多 ~20 MB）。
  冻结环境里若误调 accessor 级 API 会得到一句明确的 `ImportError`。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`tools/blender-glb/README.md`](../../tools/blender-glb/README.md) | 新增「两种导出模式」与「仅贴图导出 30 秒说明」、自检命令加 `--texsmoke` |
| [`tools/blender-glb/使用说明.txt`](../../tools/blender-glb/使用说明.txt) | 给最终用户写清两个下拉项各做什么、输出什么文件 |
| [`tools/tripo3d/README.md`](../../tools/tripo3d/README.md) | `replace_texture.py` 改为薄壳，新增 `glb_texture.py` 说明 |
| [`.cursor/skills/model-generation/SKILL.md`](../../.cursor/skills/model-generation/SKILL.md) | 贴图迭代路径从「手跑脚本」改为「窗口里选仅贴图」，补 Blender `Image.save` 与角色判定的实测结论 |
| [`app/src/main/assets/starship/SOURCE.md`](../../app/src/main/assets/starship/SOURCE.md) | 指明手工改涂装走哪个入口 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `python tools/blender-glb/app.py --texsmoke --glb hull_v1.glb --png <png> --out …` | 替换成功，几何 4 个 accessor 全一致，嵌入字节与输入 PNG 完全相同 | `真机已验证`（本机 Windows） |
| `--texsmoke` 不带宽 `--png`（真启动 Blender 取贴图，`v1_mr.glb` 两张图） | 取到底色 PNG（4 927 922 字节），只替换第 0 张，MR 图未被碰 | `真机已验证` |
| 打过补丁的 GLB 回导 Blender | `objects=1 / vertices=9756`（与源文件相同），贴图正常 | `真机已验证` |
| 冻结 exe：`--texsmoke`（两种）/ `--selftest`（含 `export_images`）/ `--guismoke` / `--opensmoke` | 五条全部退出码 0 | `真机已验证` |
| Blender 内 `image_paint.canvas` | `canvas_roles=['base_color']`（`v1_mr.glb`，两张图） | `真机已验证` |
| `python tools/blender-glb/gui_selftest.py`（窗口级：下拉项 / 布局 / 分派 / 配置持久化 / 工作线程取贴图） | 五步全过，取到 4 927 922 字节 `image/png`，画布是底色图 | `真机已验证` |
| PICO 模拟器 / 真机加载新 GLB | 本轮未做 | `未验证` |

## 5. 未决问题

1. **多贴图时的替换范围**：现在只替换底色图。若用户改了 MR / 法线图，本模式不会带出去
   （`read_slots` 能列出它们，接口也支持一次替换多张，但界面没给选择）。
   需要时再做成「按槽位勾选」。
2. **PNG 体积**：见 §2.4。要不要加「JPEG 质量档」还没定 —— 与画质优先的取舍冲突，留给用户决定。
3. **真机加载验证**：只在 Blender 里回导过，还没在 PICO 设备上看过这版贴图的观感与帧率。
4. **`export_images` 的覆盖边界**：用了自定义 NodeGroup 且贴图连在组内部的材质，角色追溯不到，
   会表现为「Blender 里没有可导出的贴图」（见 [BUG-0046](../bugs/BUG-0046-paint-canvas-picks-wrong-texture.md) §9）。
