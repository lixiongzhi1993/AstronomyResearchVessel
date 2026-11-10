# SOURCE — 飞船模型资产

本目录只放**现役**资产。候选版本一律留在 `tools/tripo3d/out/`，不放进这里，
避免下游把未采用的模型当现役接入。

| 文件 | 资产 id | 用途 | 状态 |
| --- | --- | --- | --- |
| `hull_v1.glb` | `starship/hull/v1` | 飞船外壳整机（12 m）。**不再用于舱内锚点模型**（2026-11-06 起改用 `shipfly.glb`） | **现役**（2026-11-06 回退，用户判定优于 v2） |
| `shipfly.glb` | 无（SubCraft 导出，非 Tripo 产线） | **舱内锚点模型**（9.5 cm），见下节 | **现役**（2026-11-06 接入） |

候选（**不在本目录**，只供比对，见 `tools/tripo3d/out/starship/`）：

| 文件 | 资产 id | 为什么不采用 |
| --- | --- | --- |
| `out/starship/hull/v2.glb` | `starship/hull/v2` | 四视图重建 + 重贴图；用户 2026-11-06 判定整体观感不如 v1（见 [BUG-0044](../../../../../docs/bugs/BUG-0044-starship-rebuild-worse-than-v1.md)） |
| `out/starship/hull/v3.glb` | `starship/hull/v3` | PBR 路线：金纹被拍平、背光死黑、体积 4.7 MB |
| `out/starship/anchor/v1.glb` | `starship/anchor/v1` | 派生自被否决的 v2；起落架收起构型，工具保留可重跑 |
| `out/starship/hull/v1_mr.glb` / `v1_mr_wide.glb` | —（对照实验，未登记 manifest） | 补 metallic-roughness 贴图的对照：自动抠金纹只覆盖 0.28% / 1.12% 的贴图像素，同机位高光占比 2.12% → 2.20%，**肉眼几乎无差**。结论见下文 |

## 现役资产：`shipfly.glb`（舱内锚点模型）

| 项 | 值 |
| --- | --- |
| 来源文件 | [`docs/resources/shipfly.glb`](../../../../../docs/resources/shipfly.glb)（负责人 2026-11-06 提供） |
| 原始来源 | SubCraft 导出（负责人自建，非 Tripo 产线；无第三方许可义务） |
| 本目录文件 | `shipfly.glb` · 396,756 B |
| 规模 | 5,870 三角面 · 1 材质 · **3 张贴图** · 0 骨骼 / 0 动画 · 1 节点 |
| 包围盒 | `1.0000 × 0.3092 × 0.8134 m`（X × Y × Z），原点在几何中心 |
| 长度轴 | 本地 **+X**，机头在 **+X 端**（`x ∈ [0.45, 0.50]` 截面收到 `0.05 × 0.09 m`） |
| 贴图 | **512 × 512 × 3**（导出时是 2048²，接入前降采样，见下） |
| 许可 | 项目自建资产，随仓库分发；无署名义务 |

### 贴图为什么降到 512

原件三张贴图都是 **2048²**（`docs/resources/shipfly.glb` = 589 KB）。一体机上 2048² 三张
按 RGBA 未压缩算约 100 MB 显存量级，而锚点模型在画面里只占约 400 px 宽 ——
分辨率对观感没有任何贡献。

用 Lanczos 降到 **512²**（保留 alpha、PNG 无损重打包），面数与几何一字未改：

| 项 | 原件 | 本目录 | 变化 |
| --- | --- | --- | --- |
| 贴图 | 2048² × 3 | 512² × 3 | 面积 /16 |
| 文件 | 589,252 B | 396,756 B | −33% |
| 三角面 | 5,870 | 5,870 | 不变 |
| 包围盒 | `1.0 × 0.3092 × 0.8134` | 同 | 不变 |

同时给 `.glb` 加了 `noCompress`（`app/build.gradle.kts` → `androidResources`）：
平台用 `MappedByteBuffer` 零拷贝加载资产，被 zip 压过就只能整块解压进 Java 堆。

### 方向与缩放

| 项 | 值 | 落点 |
| --- | --- | --- |
| 机头 → 船头 | 绕 **Y 轴 +90°**（`+X` → `−Z`） | `ShipAnchorModelSpec.MODEL_YAW_RADIANS` |
| 目标全长 | **9.5 cm**（2026-11-06 从 19 cm 减半；包围盒体积 1/8） | `ShipAnchorModelSpec.TARGET_LENGTH_M` |
| 等比缩放 | `0.095 / 1.0 = 0.095` | `ShipAnchorModelSpec.uniformScale()` |

接入与实测量法见 [变更报告](../../../../../docs/changes/2026-11-06-anchor-model-shipfly-glb.md)。

## 现役资产（外壳）：`hull_v1.glb`

| 项 | 值 |
| --- | --- |
| 资产 id | `starship/hull/v1`（见 `tools/tripo3d/manifest.json`） |
| 生成方式 | Tripo3D v3 `image-to-model`，几何模型 `P2-20260801` |
| 参考图 | [`docs/resources/starship/01.png`](../../../../../docs/resources/starship/01.png)（用户提供的绿幕渲染） |
| 任务 id | `8b09593d-9b67-406f-8218-e543bc134d0d` |
| 种子 | `model_seed=320644193` · `texture_seed=320644200` |
| 生成日期 | 2026-11-05 |
| 大小 / 规模 | 1.539 MB · 7,775 三角面 · 1 材质 · 1 贴图 2048² |
| sha256 | `c2d9d0eb36305d266a81de3cd666e74e33b314b5f9f67d4df42d2a60570b1401`（两份副本与 manifest 一致） |
| 许可 | Tripo3D 生成产物，按 Tripo 服务条款用于本项目；参考图由项目负责人提供，仓库内无外部来源声明 |

## 导入参数（工具算出，不要手算）

| 用途 | 目标尺寸（本地 X = 长度） | `scale` | `pivot_bottom_offset_m` |
| --- | --- | --- | --- |
| 飞船外壳（整机） | 12.0 m | 12.006 | 2.0842 |
| 舱内锚点模型（`shipfly.glb`，另一份资产） | 0.095 m | 0.095 | — |

模型原始包围盒：`1.000 × 0.347 × 0.813 m`（X × Y × Z），原点在几何中心。

## 方向约定

- 本模型**长度轴是本地 +X**，机头朝 **+X**（截面积在 +X 端收窄到 0.12 m）。
- 船体坐标要求船头 = −Z。导入后绕 **Y 轴 +90°**（右手系、Y 向上）即可把机头转到 −Z。
- 不要设 `export_orientation` 重新生成：Tripo 文档明确警告后续有后处理任务时会静默产出错误朝向。

## 已知偏差（现役资产仍存在）

- **贴图 2048×2048**，超过项目预算 1024。未做 `convert`（另扣额度），接入时按 ASTC 压缩并实测内存。
- 左右对称性：俯视轮廓镜像重合 **0.98 IoU**；逐顶点镜像匹配 0.89（0.4% 容差）/ 0.94（0.8% 容差）——
  轮廓对称，表面细节有少量非对称。
- 静态件：无骨骼、无动画、单材质、单贴图。
- **三个观感问题未修复**（金纹边缘发糊、机腹偏暗少金纹、发动机口像 3D 扫描）：
  记录在 [BUG-0043](../../../../../docs/bugs/BUG-0043-starship-smudged-gold-and-dark-belly.md)，
  2026-11-06 决定交负责人手动处理。

## 相关记录

- 回退决策与量化对照：[`docs/changes/2026-11-06-starship-revert-to-v1.md`](../../../../../docs/changes/2026-11-06-starship-revert-to-v1.md)
- 被否决的重建路线：[`docs/changes/2026-11-05-starship-livery-and-anchor.md`](../../../../../docs/changes/2026-11-05-starship-livery-and-anchor.md)
- 取证图与四视图输入：[`docs/resources/starship/SOURCE.md`](../../../../../docs/resources/starship/SOURCE.md)

## 手动处理贴图的工具

> **最快的一条路**：`E:\blender-5.4.0-release\BlenderGLB.exe`（或 `python tools\blender-glb\app.py`）
> 打开模型 → 在 3D 上直接画 → 下拉框选「仅贴图（几何不动）」→ 导出。
> 它自动把画好的像素存成 PNG 并装回原始 GLB，几何一个字节不动。
> 下面是等价的手工/命令行做法。

现役资产的贴图已导出到 [`docs/resources/starship/hull_v1_albedo.jpg`](../../../../../docs/resources/starship/hull_v1_albedo.jpg)
（2048×2048，JPEG，就是 GLB 里内嵌的那一张）。改完用下面的命令装回去：

```powershell
# 取出来（已取过可跳过）
python tools/tripo3d/extract_texture.py app/src/main/assets/starship/hull_v1.glb out.jpg

# 装回去：输出必须写新文件，不要覆盖原资产
python tools/tripo3d/replace_texture.py app/src/main/assets/starship/hull_v1.glb `
  docs/resources/starship/hull_v1_albedo.jpg tools/tripo3d/out/starship/hull/v1_retouch.glb

# 先看，再决定要不要替换现役
python tools/tripo3d/tripo.py view --path tools/tripo3d/out/starship/hull/v1_retouch.glb
```

- 只换图片，**顶点 / UV / 材质因子一律不动**（往返测试：`validate` 前后 7,775 面、包围盒、
  贴图尺寸完全一致，查看器显示无错位）
- 长宽比必须保持 1:1，否则 UV 拉伸；尺寸可以改（顺带把 2048 压到 1024 也走这条）
- 材质是 `metallicFactor=0.0`、`roughnessFactor=0.9`：金色发平不只是贴图问题，
  **这张 albedo 之外没有金属度/粗糙度贴图**

### 在 Blender 里直接在模型上画（推荐，改涂装最快）

⚠️ **GLB 不能用 `File > Open` 打开**（`Ctrl+O` 只认 `.blend`，文件列表里根本不会出现 .glb）。
把路径当参数传给 exe 也不行 —— Blender 会把参数当 `.blend` 解析，报
「在文件 xxx.glb 中文件格式不支持」。必须走 **`File > Import > glTF 2.0 (.glb/.gltf)`**，
或者直接双击启动器：

```powershell
# 主入口（放在 Blender 安装目录里，能用 %~dp0 找到同级的 blender.exe）
E:\blender-5.4.0-release\打开GLB并编辑.bat
# 也可以把任意 .glb 拖到它上面；拖 .blend 则按普通工程打开

# 仓库内的入口别名，只是转发到上面那个，避免两套逻辑各自漂移
tools\tripo3d\open-in-blender.cmd
```

![导入后直接进入贴图绘制](../../../../../docs/resources/starship/blender_paint_setup.jpg)

验证环境：Blender **5.4.0 Alpha**（`6f4fc760c138`，2026-11-05 构建，Python 3.13.13），
安装目录 `E:\blender-5.4.0-release`；glTF 导入器 `io_scene_gltf2` 已启用。

| 判据 | 结果 | 档位 |
| --- | --- | --- |
| 导入 `hull_v1.glb` | 7,775 三角面 · 1 网格 · 1 材质 · 贴图 2048² 已打包 | 本机已验证 |
| 材质读出 | `Metallic=0.00`、`Roughness=0.90`，与 GLB 内一致 | 本机已验证 |
| 笔刷可画 | 脚本已把 `image_paint.canvas` 指向那张贴图并切到 Texture Paint | 本机已验证 |

**操作要点**

1. 画笔：左键画、`Alt+左键` 吸色、`F` 调半径、`N` 侧栏调强度
2. 画完**直接在窗口里导出**：把「导出 GLB…」右边的下拉框选成 **「仅贴图（几何不动）」**，
   点导出 → 得到一个完整 `.glb`（默认 `<原名>_tex.glb`），原几何逐字节保留、只有贴图被换掉。
   这条路径会自动把 Blender 里的像素存成 PNG 并装回原始 GLB，不用手工 `Image > Save As`。
   等价的手工做法：`Image > Save As` 存 PNG → `python tools/tripo3d/replace_texture.py <原模型> <png> <输出>`。
3. **不要用「模型+贴图（完整导出）」或 `File > Export > glTF` 来交付贴图改动**：
   会重排顶点、重算法线、可能拆点，几何就不是原来那份
4. 贴图是「打包」在 GLB 里的：Blender 里看到的就是内嵌那张，不需要另外找文件
5. 「仅贴图」目前只换**底色（baseColor）**这一张；改了金属度 / 法线图不会被带出去

### .glb 双击关联（已注册，需一次手动确认）

```powershell
# 注册 .glb -> BlenderGLB.exe（会先备份原关联到 tools/blender-glb/out/assoc-backup/）
powershell -ExecutionPolicy Bypass -File tools\blender-glb\associate_glb.ps1
# 撤销
powershell -ExecutionPolicy Bypass -File tools\blender-glb\associate_glb.ps1 -Undo
```

注册结果（已核实，2026-11-06）：`HKCR\.glb` → `SpaceTraveler.GLBBlender`，
命令为 `"E:\blender-5.4.0-release\BlenderGLB.exe" "%1"`，并已写入 `OpenWithProgids`
与 `OpenWithList`；`Applications\BlenderGLB.exe` 带 `FriendlyAppName` 与
`SupportedTypes\.glb`，所以它会以「BlenderGLB（Blender 导入器）」出现在选择框里。

双击 `.glb` = 启动该 exe → 它拉起 Blender → 导入该文件 → 进贴图绘制模式。
该路径自检：`BlenderGLB.exe --opensmoke <模型.glb> --blender <blender.exe>`
（`--opensmoke` 的值紧跟在自己后面；写成 `--opensmoke --blender X <glb>` 会把 `--blender` 当成模型路径）。

| 事实 | 数值 / 结论 |
| --- | --- |
| 原 `.glb` 关联 | `glb_auto_file`，但 `UserChoice` 指向已卸载的 3D 查看器（`AppXmgw6pxxs62rbgfp9petmdyb4fx7rnd4k`，该 ProgID 现在注册表里已不存在） |
| 为什么脚本改不掉 | `UserChoice` 键带哈希校验且 ACL 拒绝用户删除（`Access is denied`），这是 Windows 的设计，不是脚本缺陷 |
| 脚本的处理 | 自动打开 `ms-settings:defaultapps?fileExtension=.glb`，用户在该页选一次 |

**因此双击 .glb 现在会弹出系统「选取应用」框**：选「BlenderGLB（Blender 导入器）」→
勾选「始终使用此应用」，之后双击就直接进 Blender。这一步只能手动做一次，
`SetUserFTA` 之类的破解哈希做法在 Win11 25H2 上不可靠，不采用。

### 补 metallic-roughness 贴图（工具已备，但对本资产收益很小）

```powershell
# 自动按「金色色相」抠掩码并生成 MR 图（G=roughness、B=metallic），同时接入材质
python tools/tripo3d/add_metallic_roughness.py app/src/main/assets/starship/hull_v1.glb `
  tools/tripo3d/out/starship/hull/v1_mr.glb --map-out tools/tripo3d/out/starship/hull/v1_mr.png

# 自动抠不准时，喂一张手涂的黑白掩码（白=金色，尺寸必须与贴图一致）
python tools/tripo3d/add_metallic_roughness.py <输入.glb> <输出.glb> --mask gold_mask.png
```

**实测结论（2026-11-06，同机位同光照）**：

| 版本 | 金属覆盖（贴图像素） | 高光占比（>0.80） | 观感 |
| --- | --- | --- | --- |
| 初版 | 0 | 2.12% | — |
| 保守（默认阈值） | 0.28% | 2.20% | 看不出差别 |
| 激进（放宽色相/饱和/明度） | 1.12% | 2.16% | 仍看不出差别 |

原因是 **v1 的金纹本身又细又灰**（贴图饱和度中位 0.07、金纹只占 0.25% 像素），
金属度只能存在于此，面积太小；脏、暗、糊都发生在 albedo 里，材质因子救不回来。
**想看到「真金属」必须先让金纹在 albedo 里够宽、够饱和**（手涂或重画贴图），再补 MR 图。

- 查看器已加「环境反射」开关（`tools/model-viewer`）：金属必须有环境反射才看得见，
  关掉时金属区域发黑。**判断金属贴图好坏必须开着它**，否则一定误判
- 材质因子的乘法关系：接上 MR 贴图后 `metallicFactor` / `roughnessFactor` 必须置 1.0，
  否则原值会把贴图乘没（工具已处理）
