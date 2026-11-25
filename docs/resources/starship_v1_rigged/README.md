# `starship_v1` 整机模型使用说明（含起落架骨骼动画）

> 交付日期：2026-11-23　·　资产 id：`starship/starship_v1_rig/v1`　·　旧名：`lxz01`
> 本文件同时是 `starship_v1_rigged.zip` 里的 `README.md`。

## 1. 这是什么

一艘已按项目实际尺寸建成、**已绑骨**的整机飞船模型：船体 + 前后起落架 + 左右起落架盖板，
带 8 根骨骼与 3 段起落架收放动画。几何与材质是项目自有资产（三体素源：Tripo 生成后经 SubCraft
改造），绑定由项目负责人在 Blender 5.4 里手工完成。

**一个 `.glb` 文件里同时包含**：

| 部件 | 内容 |
| --- | --- |
| 网格 | 9,296 顶点 / 7,515 三角面 / 1 个 primitive |
| 蒙皮 | 1 个 skin，9 个 joint（8 根骨 + 导出器自动补的 `neutral_bone`） |
| 动画 | 3 段：`LandingGear_Cycle` 4.0 s、`LandingGear_Deploy` 2.0 s、`LandingGear_Retract` 2.0 s |
| 材质 | 1 个 PBR 材质 + 3 张 2048×2048 PNG（底色 / 法线 / 遮蔽-粗糙-金属），内嵌在 GLB 内 |

因为「骨骼 + 动画 + 材质」能一起进 GLB，**不需要**额外附带单独的骨骼文件或动画文件。

## 2. 包内容

| 路径 | 说明 |
| --- | --- |
| `starship_v1_rigged.glb` | **主交付物**，直接导入引擎 |
| `starship_v1_rigged.blend` | 绑定源文件（Blender 5.4），3 张贴图已打包；改绑定 / 改动画从这里改 |
| `starship_v1_rigged_poses.png` | 取证图：左 = 起落架放下，右 = 完全收起（从 GLB 本身渲出） |
| `tools/export_starship_v1_glb.py` | 从 `.blend` 重导 GLB，导出前后各有断言 |
| `tools/render_starship_v1_poses.py` | 从 GLB 渲两姿态取证图 |
| `tools/check_gear_group_envelope.py` | 起落架顶点组的回归锁（改分组必须跑） |
| `tools/gear_group_envelope.json` | 上面那份锁定数据（5 个顶点组的顶点数与审定包围盒） |
| `tools/validate_glb.py` | GLB 静态检查（导出脚本依赖它） |
| `SHA256SUMS.txt` | 各文件校验和 |

包由仓库里的 `tools/tripo3d/package_starship_v1.py` 生成：条目时间戳固定，**同样的输入重复打包
sha256 不变**。整包自己的 sha256 记在仓库侧（`tools/tripo3d/manifest.json` 的
`starship/starship_v1_rig/v1.package_sha256`），不写进包内 —— 否则改一次 README 就自我打脸。
包内各文件的校验以 `SHA256SUMS.txt` 为准：解压后在该目录执行 `sha256sum -c SHA256SUMS.txt`
（Windows 可用 `Get-FileHash` 逐个对照）。

包内脚本**不依赖仓库路径**：`render_starship_v1_poses.py` 会在脚本同级的上一级目录找 GLB，
`export_starship_v1_glb.py` 会把 GLB 写在 `.blend` 旁边，所以解压后直接跑即可（需要 Blender 5.4）：

## 3. 规格（实测，非估算）

| 项 | 值 |
| --- | --- |
| 尺寸 | **14.1865 m（X，翼展）× 6.058 m（Y，高）× 17.4413 m（Z，机身长）** |
| 缩放 | `scale = 1`。**导入时不要再缩放**，模型已按项目实际尺寸建成 |
| 朝向 | 机头 **glTF −Z**、Y 向上。**不需要**再绕 Y 旋转（与旧的 `hull_v1` / `shipland` 不同：那些要 `+90°`） |
| 原点 | X / Z 严格居中（包围盒 X ±7.0933、Z ±8.7207）；**Y 上贴近机腹**：腹部在 `Y = −0.2228`，机顶在 `+5.8352` |
| 落地补偿 | 要「腹部贴地」放置时，`Y += 0.2228` |
| 轴对准 | 骨骼对象的残余旋转已清零，两翼等高、机头机尾等高 |

### 骨骼与权重

8 根骨：`root` · `land.front` · `land01.L` · `land02.L` · `land01.L.002` · `land01.R` · `land02.R` · `land01.R.002`

| 骨 | 作用 | 顶点数（硬权重 1.0） |
| --- | --- | --- |
| `root` | 全局根，不动 | 0 |
| `land.front` | 前起落架（整组） | 867 |
| `land01.L` | 左起落架根部 | 846 |
| `land02.L` | 左起落架子节点（只跟随 `land01.L`，无关键帧） | 0 |
| `land01.L.002` | 左起落架盖板 | 48 |
| `land01.R` | 右起落架根部 | 841 |
| `land02.R` | 右起落架子节点（只跟随 `land01.R`） | 0 |
| `land01.R.002` | 右起落架盖板 | 48 |

其余 6,646 顶点归船体（不随起落架动）。权重是**硬权重**：每个顶点只受一根骨影响，不存在拉伸过渡。

### 三段动画

| 名字 | 时长 | 起点 → 终点 | 说明 |
| --- | --- | --- | --- |
| `LandingGear_Retract` | 2.0 s | 放下 → 收起 | 先收腿，再收盖板 |
| `LandingGear_Deploy` | 2.0 s | 收起 → 放下 | 先开盖板，再放腿 |
| `LandingGear_Cycle` | 4.0 s | 放下 → 放下 | 前 2 s 收起 + 后 2 s 展开，可循环 |

- 时间轴已**平移到 0 秒起**（Blender 帧 1 → glTF `t = 0.0`），播放器不需要加偏移。
- 动画是**纯旋转**：所有 `translation` / `scale` 通道都是常量，没有线性位移。
- 收起角度：前腿绕 **−X 90°**；左右主腿与盖板分别绕 **∓Y 135°**（向机体内部转）。
- **不要依赖 `animations` 数组下标**：Blender 按动作名排序，顺序可能变。用名字匹配。

## 4. 在 PICO Spatial SDK 里播放

```kotlin
val ship = Entity.loadSuspend("asset://starship/starship_v1_rigged.glb")
root.addChild(ship)
// 腹部贴地：Y += 0.2228
ship.components[TransformComponent::class.java]?.setPosition(Vector3(0f, 0.2228f, 0f))

// 骨架入口用 findSkeletonRootEntity()（findSkinnedMeshEntity 是旧路径）
val skeletonRoot = ship.findSkeletonRootEntity().first()
val clips = skeletonRoot.getAnimationResources()
val retract = clips.first { it.getName() == "LandingGear_Retract" }
skeletonRoot.playAnimation(retract)
```

三个容易踩的坑：

1. **不要用 `use { }` 包动画资源**。播放期间资源必须保持打开；用 `use` 会在块结束时释放，
   表现为「播一下就停」。切换动画用 `stopAllAnimations()`，只在 ViewModel 销毁时 `close()`。
2. **收起 / 展开是一次性的**。播完停在末帧即可；要驻留姿态可用 `AnimationResource.repeat(1)`。
   **2026-11-24 实测修正**：平台 `playAnimation` 播完会**从头再来**（起落架无限循环，[BUG-0188](../../bugs/BUG-0188-landing-gear-deploy-loops-forever.md)），
   本项目改为在帧循环里累计时间后 `setTime(duration − 0.02 s)` + `pause()` 钉在末帧
   （`SurfaceShipRig.update`）；`repeat(1)` 未被采用（会新建资源，所有权不清）。
3. `land02.*` 没有自己的关键帧，姿态完全跟随 `land01.*`；不要给它们单独加动画。

> 上述 API 只核对了 SDK 签名，本项目**尚未在模拟器 / 真机上验证播放效果**。
> **2026-11-24 更新**：已在模拟器验证"加载 + 播放 + 播完冻结"（见 BUG-0188 §5）；真机仍未验。
> 另：资产本身仍按 1:1 米制，**不要把缩放烤进 GLB**；地表世界的放大是摆放层开关
> （`ShipLandingGear.DISPLAY_SCALE = 1.25`，见 [修改报告](../../changes/2026-11-24-ship-display-scale-and-deploy-freeze.md)）。

## 5. 重新导出 / 重新出图

需要 Blender 5.4（路径按本机安装调整）：

```powershell
# 从 .blend 重导 GLB（自带导出前 / 后断言，输出与 .blend 同目录）
blender.exe --background starship_v1_rigged.blend --python tools\export_starship_v1_glb.py

# 从 GLB 渲「放下 / 收起」两姿态取证图
blender.exe --background --factory-startup --python tools\render_starship_v1_poses.py
```
导出参数已固化在脚本里，**不要**手改。最危险的一项是「应用修改器」（`export_apply=True`）：
它会把 Armature 修改器烘焙进网格，GLB 仍能导出，但蒙皮静默失效——动画不再带动网格。

## 6. 验证记录

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| GLB 结构解析 | `skins=1`、`animations=3`、`materials=1`、`images=3`、三角面 7,515、无非 1.0 节点缩放 | 文件级已验证 |
| 3 张贴图逐像素比对（`.blend` 打包原图 vs GLB 内嵌） | 3 张全部 `max_channel_diff = 0`（2048²） | 本机已验证 |
| 回环导入 + 同相位逐顶点比对 | 9,296 顶点最大偏差 **1.4 µm**（float32 精度）；船体 0.0 m，前腿 3.0664 m，主腿 4.7551 / 4.7384 m | 本机已验证 |
| 从 GLB 渲两姿态 | 材质可辨，两姿态差异集中在起落架区域 | 本机已验证（人眼 + 像素差） |
| 导出可复现 | 同参数重跑 sha256 一致 | 本机已验证 |
| PICO 模拟器 / 真机播放 | 未做 | **未验证** |

校验和（`SHA256SUMS.txt` 同内容）：

| 文件 | 字节 | SHA256 |
| --- | --- | --- |
| `starship_v1_rigged.glb` | 5,628,048 | `3ec1fa5b92d138489a6906d8462859f31dd6cf340e913bccc249c9c2919669e8` |
| `starship_v1_rigged.blend` | 4,804,102 | `99c038739b39e88d1b4d88a09e152e3b6973877288205a3130ac145e2bee4b0e` |
| `starship_v1_rigged_poses.png` | 543,636 | `b788e6909c5487fa0e2c48a32a3387d497c28ab713b1c2e7e842b340921d6f42` |

## 7. 命名（`lxz01` → `starship_v1`）

2026-11-23 按负责人要求把模型从 `lxz01` 改名为 `starship_v1`：

| 改了 | 没改（刻意保留） |
| --- | --- |
| 文件名 `lxz01_rigged.*` → `starship_v1_rigged.*` | 骨架对象名 `body` |
| GLB 的 mesh 节点名 / 网格数据名 → `starship_v1` | 8 根骨的骨名（动画通道与顶点组按它们引用） |
| 3 张内嵌贴图名 → `starship_v1_BaseColor` / `_Normal` / `_OcclusionRoughnessMetallic` | 顶点组名 `land.*`、材质名 `tripo_material_8b09593d-…`（材质标识用于追溯 Tripo 来源） |

几何、权重、动画、贴图像素**逐项复验后与改名前的版本一致**（偏差 ≤ 1.4 µm，贴图 `max_channel_diff = 0`）；
唯一差异是文件里多出来的名字字符（GLB 从 5,628,024 B 变为 5,628,048 B）。

## 8. 已知边界

- 3 张贴图仍是 2048²（底色 2.4 MB + ORM 2.6 MB + 法线 65 KB），**一体机显存预算未测**。
  要省显存可降到 1024²，但需要重新导出并复测观感。
- PICO 运行时接受 9 个 joint 的 skin（含 `neutral_bone`）这一点**未验证**。
- 本资产是「整机放大后的版本」，与 `app/src/main/assets/starship/hull_v1.glb`（12 m、需 `+90°`）
  **不是同一套尺度与轴向**，接线时二选一，**不要混用放置参数**。

## 9. 许可与来源

- 几何与材质：项目自有资产（`.cursor/rules/asset-sourcing.mdc` 第 1 档）。
- 贴图来源：Tripo3D 生成（材质标识 `tripo_material_8b09593d-9b67-406f-8218-e543bc134d0d`），
  后续手工修改。仓库内没有引入第三方商用素材。
- 绑定与动画：项目负责人手工制作，无第三方许可约束。
