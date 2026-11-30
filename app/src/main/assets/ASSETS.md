# 当前选定的三个 3D 资产（地表飞行器 / 传送门门框 / 天文望远镜）

本文件只解决一件事：**要知道文件在哪、加载哪个、朝向和尺度是多少时看这里**。
每个资产的完整来历（提示词、额度、取舍、已知缺陷）在同目录 `SOURCE.md`，本文件不复述。

> 不在这三件之内的资产（飞行摇杆 / 中央仪表台 / 加速推杆）见
> [`docs/plans/2026-11-30-pending-model-deployment.md`](../../../../docs/plans/2026-11-30-pending-model-deployment.md)：
> 那是**待部署模型列表**（八件已生成、全部未接线），含每件的导入缩放、落位补偿与关节约定。

| | 地表低空飞行器 | 矩形传送门门框 | 天文望远镜（**三份一套**） |
| --- | --- | --- | --- |
| **工程内路径（加载这些）** | `app/src/main/assets/vehicle/hover_lowalt_v1.glb` | `app/src/main/assets/portal/portal_frame_slim_v1.glb` | 支架 `telescope/telescope_mount_v2.glb`<br>镜筒 `telescope/telescope_tube_v2.glb`<br>屏幕 `telescope/telescope_screen_v2.glb` |
| 文件大小 | 243,508 B（238 KB） | 944,172 B（922 KB） | 266,036 B + 300,740 B + 206,536 B |
| sha256 前 16 位 | `fb22291cc9a18312` | `077c4823feec363a` | `2d113403ca3fc8d9` / `9c9ed3b00e3b9b7c` / `5b13789e723f05dc` |
| **源资产** | Tripo：`tools/tripo3d/out/vehicle/hover_lowalt/v2.glb` | Tripo：`tools/tripo3d/out/portal/portal_frame_slim/v1_sym_fitted.glb` | **程序化**：`tools/asset/out/telescope/telescope_{mount,tube,screen}_v2.glb`（`tools/asset/build_telescope.py`） |
| 三角面 / 材质 | 7,120 / 1 | 7,968 / 1 | 1,232 + 1,776 + 178 / 各 1 |
| 贴图 | 1×1024²（底色 JPEG） | 2×1024²（底色 JPEG + 自发光） | 各 1×1024²（底色；屏幕那份多一张自发光） |
| 包围盒（X 宽 × Y 高 × Z 长/厚） | **4.600 × 2.564 × 4.600 m** | **1.700 × 2.200 × 0.300 m** | 支架 **0.846 × 1.520 × 0.744 m**<br>镜筒 **0.274 × 0.246 × 1.391 m**<br>屏幕 **0.235 × 0.140 × 0.048 m**（整机高 1.600 m） |
| 朝向 | 机头 **−Z**、+Y 向上、底面 `y=0`、水平居中 | 正面 **−Z**、+Y 向上、底面 `y=0`、X/Z 居中 | 镜筒前端 **−Z**、+Y 向上；支架底面 `y=0`；屏幕面朝 **−Z** |
| 额外旋转 | **不需要**（导入直接用） | **不需要**（导入直接用） | 支架 / 镜筒**不需要**；屏幕要转到面向观测者（见下） |
| 详细说明 | [`vehicle/SOURCE.md`](vehicle/SOURCE.md) | [`portal/SOURCE.md`](portal/SOURCE.md) | [`telescope/SOURCE.md`](telescope/SOURCE.md) |

## 载入前必须知道的三件事

1. **尺寸按真实米写死，别再缩放去"凑"**：飞行器最长水平轴 **4.6 m**（长宽比 1:1，翼展也是 4.6 m，
   比当初三视图参考的 2.35 m 宽一倍）。要塞进普通车库 / 门洞，把 `manifest` 里
   `spatial.scale` 乘 0.52（⇒ 2.4 m 见方），**几何不用重做**。
2. **传送门门洞净宽 1.190 m**（侧梁 0.255 m），但门槛有 **0.124 m** —— 走进去要抬脚。
   飞行器缩到 2.4 m 见方后**仍然穿不过这个门洞**，要同时用就再缩或换标准版。
3. **三个资产都还没接线**：工程里没有任何 Kotlin 加载它们，观感只验到"离线渲染 + 模型查看器"这一档，
   引擎内表现记作 `未验证`。

## 天文望远镜：三份不是"三个资产"，是一套

支架、镜筒、屏幕**共用同一套世界朝向与尺度**，拆开是为了「能转」与「能换贴图」：

| 项 | 值 |
| --- | --- |
| 关节位置（支架本地米） | `(0.000, 1.455, 0.000)` |
| 旋转轴 | **本地 X**；正角 = 抬头（前端 −Z 抬起） |
| 镜筒原点 | **已经烘到关节** ⇒ 挂到支架下写 `position = 0`，不需要任何偏移 |
| 目镜朝向（镜筒本地） | **+Y，垂直镜筒朝上**（90° 天顶镜构造，观测者低头看） |
| 实测俯仰区间 | **−40° … +70°**（几何判据；+80° 起尾部扫进立柱、−50° 起前端扫到叉架基座） |
| 屏幕枢轴（支架本地米） | `(0.318, 1.150, 0.055)`，屏幕挂在这里，**跟着支架不跟着镜筒** |
| 屏幕摆位 | 默认面朝 −Z；先绕 Y **+162°**、再绕本地 X **+24°**，面法线约为 `(−0.28, +0.41, +0.87)`（指向观测者眼位 `(0.06, 1.52, 0.85)`） |

**没有任何骨骼、没有 `skins`、没有 `animations`** —— 这是刻意的：
[ADR-0014](../../../../docs/architecture/ADR-0014-3d-asset-format-and-skeleton.md) §2.3
规定机械刚性关节用 `TransformComponent` 转，不用骨骼；骨骼在运行时写关节变换不出画
（KB `06-api-surface.md` §7.5，模拟器实测）。

## 模型查看器里查看（不接线也能看）
```powershell
# 服务已在跑就跳过；脚本会打印访问地址（默认 http://127.0.0.1:8777）
python tools/model-viewer/serve.py

# 打开指定模型（浏览器地址栏直接粘，路径用仓库内相对路径或绝对路径）
#   ?path=app/src/main/assets/vehicle/hover_lowalt_v1.glb
#   ?path=app/src/main/assets/portal/portal_frame_slim_v1.glb
#   ?path=tools/asset/out/telescope/telescope_assembly_preview.glb   ← 望远镜装配件（三份拼好、屏幕已转到位）
```

望远镜的分件怎么看：`telescope_assembly_preview.glb` 是**只用于查看 / 导图**的拼装件
（三份几何 + 各自材质，不拷进 `assets/`）；要单看某一份就加载 `telescope_{mount,tube,screen}_v2.glb`。
预览图（软光栅，随脚本重出）：`telescope_preview_iso.png`（斜视主图）、`telescope_preview_sheet.png`
（侧 / 后 / 俯 / 等轴四联）、`telescope_preview_head.png`（关节与目镜特写）。

## 目录里还有什么（别加载错）

| 路径 | 是什么 | 能不能用 |
| --- | --- | --- |
| `tools/asset/out/vehicle/hover_car/body_v1..v4.glb` | 早期按三视图程序化放样的飞行器，用户判「效果依然很差」 | ❌ 已作废，仅作对照 |
| `tools/tripo3d/out/vehicle/hover_lowalt{2,3}/` | 另两个 Tripo 候选（双吊舱 / 双体舱） | ❌ 未采用 |
| `tools/tripo3d/out/portal/portal_frame/v1_sym_fitted.glb` | 标准门框（净开口只 0.638 m，边框太厚被否） | ⚠️ 备查，**不要往 `assets/` 拷** |
| `tools/asset/out/portal/portal_frame_v1.glb` | 程序化门框，侧面接缝清不掉 | ❌ 已作废 |
| `tools/tripo3d/out/ship/telescope/v1.glb` + `tools/tripo3d/out/telescope/` | 望远镜的 **Tripo 版**（整机 + 拆成两件），支架缺件、叉架不是 U 形、没有屏幕 | ❌ 已被 v2 程序化版取代，**不要往 `assets/` 拷** |
