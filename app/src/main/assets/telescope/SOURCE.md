# 资料来源：`telescope`（天文望远镜：支架 + 镜筒 + 控制显示屏，三份一套）

- 生成日期：2026-11-30（v2，取代同日作废的 Tripo 版 v1）
- 来源档位：**第 1 档「自建 / 程序化」**（`tools/asset/build_telescope.py`，0 额度、0 许可）
- 索引：路径 / 尺寸 / 朝向速查见 [`../ASSETS.md`](../ASSETS.md)
- 构建脚本：[`tools/asset/build_telescope.py`](../../../../../tools/asset/build_telescope.py)
- 变更报告：[`docs/changes/2026-11-30-telescope-procedural-v2.md`](../../../../../docs/changes/2026-11-30-telescope-procedural-v2.md)
- 未接线：工程里还没有任何 Kotlin 加载这三份，引擎内观感 `未验证`

## 为什么从 Tripo 换成程序化

用户 2026-11-30 提了三条硬要求，且都是「构造式几何一行常量就能做对、提示词控不住」的类型：

| 要求（用户原话） | Tripo v1 的实际表现 | 程序化怎么做 |
| --- | --- | --- |
| 「支架灰黑色」 | 色相由提示词决定，实测生成物偏灰白 / 偏蓝，分色控不住 | 材质按面指定，色值写死（`CHARCOAL = (0.105, 0.112, 0.122)`） |
| 「镜筒前粗后细、成白色」 | 做出来了，但筒身与遮光罩的直径差不可控 | 遮光罩 0.190 > 筒身 0.164 > 尾部 0.140，三段递降 |
| 「目镜垂直镜筒朝上」 | 提示词写 `eyepiece points up` 得到的是「筒尾一根斜筒」，方向随机 | 镜筒局部 +Y 的一根圆柱，与筒轴严格 90° |
| 「支架上固定的显示屏，不跟镜筒动」 | 无法新增一块可单独换贴图的面板 | 独立第三份 GLB，挂在支架上，自带屏幕材质 |
| 「支架不完整」（上一轮反馈） | 三脚架细、叉架退化成鞍座、缺轴承 | 三脚架 + 撑杆 + 立柱 + 法兰 + U 形叉臂 + 轴承座，逐件建模 |

另外当时 **Tripo 额度只剩 65**（单次 `text_to_model` 110），这条路本来就续不上。
按 [`asset-sourcing.mdc`](../../../../../.cursor/rules/asset-sourcing.mdc) 的优先级，
「自建 / 程序化」本来就排在「Tripo 生成」之前。

## 造型依据（真实专业折射镜）

「目镜朝上」不是造型偏好，是**折射镜的标准构造**：光束在镜筒尾部经 45° 天顶镜（star diagonal）
折 90°，观测者低头看目镜，从而在镜筒指向天顶时不至于扭脖子。

- BBC Sky at Night《A guide to star diagonals》：
  <https://www.skyatnightmagazine.com/advice/what-is-diagonal-telescope-used-for>
- Celestron 1.25" Star Diagonal 产品页（90° 折转、避免颈部劳损）：
  <https://www.celestron.com/products/star-diagonal-125in>
- Wikipedia《Star diagonal》：90° 折转、像上下正立左右反：
  <https://en.wikipedia.org/wiki/Star_diagonal>

因此本模型尾部是「调焦座 → 抽筒 → 天顶镜盒 → **竖直目镜**」，这是本资产与"玩具望远镜"的分界。

## 找过的公开模型（第 2 档，最终没用）

| 候选 | 许可 | 面数 / 贴图 | 为什么不用 |
| --- | --- | --- | --- |
| [3DAssets.dev 折射镜筒](https://3dassets.dev/assets/planetarium-and-optical-observatory-refracting-telesco-43387a5a)（CC0，4.2k 面）+ [赤道仪](https://3dassets.dev/assets/planetarium-and-optical-observatory-equatorial-mount-7582a95a)（CC0，3.1k 面） | CC0，可商用免署名 | 1.84 m 筒 + 0.99 m 支架 | 描述里写明「尾端接口留给独立调焦座」，即**没有目镜 / 天顶镜**；配色是"午夜蓝 + 象牙白"，与「灰黑支架 + 纯白镜筒」不符，重上色等于重做；两件的接口尺寸对不上本项目 1.6 m 整机 |
| [Grab3D 望远镜](https://grab3d.com/models/props/telescope/)（CC0） | CC0 | 11,051 面 / 4×2K 贴图 | 结构最接近（白筒 + 天顶镜 + 目镜 + 叉架，且**镜筒原点已在叉架水平轴上**），但：面数超 8,000 预算、4 张 2K 贴图超一体机预算、木三脚架 + 银色叉架 + 橙色旋钮的配色与需求相反、**没有控制屏** |
| [1DesignTool Observatory Telescope](https://1designtool.com/3d/models/observatory-telescope) | 站点自有许可（可商用） | 116,690 面 / 4.4 MB | 面数是预算的 14 倍，且许可只允许"使用"不允许"再分发文件"，赛事的公开仓库里放不进去 |
| [Sketchfab Comet seeker](https://sketchfab.com/3d-models/comet-seeker-51fbdc98be7c4c968c43bcc6a7526f7f) | 未确认 | 276k 面 | 博物馆藏品扫描，面数与风格都不适合；许可不明，按「不可商用」处理 |

结论：**没有一份能同时满足「60xxx 面以内 + 1 张 1024 贴图 + 灰黑白配色 + 竖直目镜 + 支架固定控制屏」。**
按 `asset-sourcing` 的判据，这属于「风格冲突 + 超出预算」，回到第 1 档自建。

## 交付件

| 项 | 支架 | 镜筒 | 控制屏 |
| --- | --- | --- | --- |
| 资产 | `telescope_mount_v2.glb` | `telescope_tube_v2.glb` | `telescope_screen_v2.glb` |
| 文件大小 | 266,036 B | 300,740 B | 206,536 B |
| sha256 前 16 位 | `2d113403ca3fc8d9` | `9c9ed3b00e3b9b7c` | `5b13789e723f05dc` |
| 三角面 / 材质 / 贴图 | 1,232 / 1 / 1×1024² | 1,776 / 1 / 1×1024² | 178 / 1 / 1×1024² 底色 + 1×1024² 自发光 |
| 包围盒（X × Y × Z） | 0.846 × 1.520 × 0.744 m | 0.274 × 0.246 × 1.391 m | 0.235 × 0.140 × 0.048 m |
| 原点 | **底面中心**（`y = 0`，对称面 `x = 0`） | **关节轴心**（本地原点就是转轴） | **云台枢轴**（背面法兰中心） |
| 朝向 | 镜筒前端 −Z | 同上（目镜朝 +Y） | 屏幕面朝 −Z |

三份共用同一套世界朝向：镜筒前端 **−Z**、+Y 向上，整机高 **1.600 m**（到目镜眼杯顶）。
合计 3,186 面、3 张 1024² 底色 + 1 张自发光，比 Tripo 版的 8,442 面少 62%。

## 关节、俯仰与屏幕（接线时照这个写）

| 项 | 值 | 说明 |
| --- | --- | --- |
| 关节（支架本地米） | `(0, 1.455, 0)` | 叉臂轴承座轴线交点 |
| 旋转轴 | **本地 X** | 与镜筒轴线垂直的水平轴 |
| 正角方向 | 抬头 | 绕 +X 转 θ，前端（−Z）抬起 |
| 静止位姿 | 0° = 镜筒水平 | 拆件与建模都按这个位姿 |
| 实测可用俯仰 | **−40° … +70°** | 射线奇偶判据逐 10°；+80° 起 34 点（尾部扫进立柱），−50° 起 8 点（前端扫到叉架基座） |
| 屏幕枢轴（支架本地米） | `(0.318, 1.150, 0.055)` | 屏幕是支架的子节点，**镜筒俯仰不影响它** |
| 屏幕旋转 | 绕 Y +162°，再绕本地 X +24° | 面法线 ≈ `(−0.28, 0.41, 0.87)`，正对观测者眼位 |

```kotlin
// 支架挂在容器下（容器原点 = 地面上的摆放点）
tubeEntity.setLocalPosition(Vector3(0f, 0f, 0f))   // 关节已烘进镜筒原点，不需要偏移
tubeEntity.setLocalRotation(Quat.fromAxisAngle(Vector3(1f, 0f, 0f), pitchRad))

screenEntity.setLocalPosition(Vector3(0.318f, 1.150f, 0.055f))
// 再叠一次「绕 Y 162°、绕本地 X 24°」的姿态，让屏幕面向站位
```

**俯仰范围是怎么量出来的**：`python tools/asset/build_telescope.py --check-pitch`，
与 `tools/tripo3d/split_telescope.py` 共用同一套射线奇偶判据。区间两端都是**真实机械干涉**
（尾部撞立柱 / 前端撞叉架基座），不是保守取值；接线时应在这个范围内夹紧。
这份判据只算几何，**引擎里是否还有别的碰撞（比如舱壁）未验证**。

## 屏幕（后续做「预览 + 精细调节」的落点）

- 屏幕面是一块 **0.186 × 0.112 m** 的单面四边形，贴图格 `TILE_SCREEN`（图集 `TILE_SCREEN` 格（0 起第 5 格）），
  自发光贴图同格。待机画面是「深蓝底 + 细网格 + 中心十字」，运行时可用实时画面整张替换。
- 屏幕与机身同属一份 GLB（1 材质），换贴图 = 换这张 1024² 图集里的第 5 格；
  若后续要做"屏上 UI 可点"，建议把屏幕面单独拆成第 4 份，避免整张图集每帧重传。
- 机身右侧有一个 16 mm 旋钮、底部两颗按键，是"精细调节"的物理隐喻，
  目前**只是几何**，没有任何交互接线。

## 重建

```powershell
# 三份 + 拼装预览 + 两张预览图（约 3 s）
python tools/asset/build_telescope.py --render

# 顺带量俯仰安全区间（约 9 s）
python tools/asset/build_telescope.py --check-pitch

# 拷贝到工程
Copy-Item tools/asset/out/telescope/telescope_{mount,tube,screen}_v2.glb app/src/main/assets/telescope/ -Force
```

脚本自带验收：三角面、包围盒、镜像误差、文件大小；贴图预算用
`tools/tripo3d/validate_glb.py` 的 `check()` 口径复核（1 材质 / 1024² / < 8,000 面，全部 PASS）。

## 已知不足

| 项 | 说明 |
| --- | --- |
| 未接线 | 工程里没有任何 Kotlin 加载；观感只到"离线软光栅 + 模型查看器"这一档，PBR 与光照 `未验证` |
| 只有俯仰 | 绕 Y 的方位旋转应由外层容器承担；本资产**不含**方位轴 |
| 俯仰不吃满 | −40°…+70°；真实叉式支架同样会被立柱挡，但如果要"指向天顶"，需要把关节抬高或改成赤道仪形态 |
| 镜筒前伸 0.70 m | 关节在筒身中部，前端悬出三脚架 0.26 m；整机重心偏前，观感上像"随时要低头" |
| 贴图是三份拷贝 | 支架 / 镜筒各带一张 1024²（两张图内容相同）。显存吃紧时镜筒那份可降到 512²（筒身是平涂） |
| 目镜偏短 | 高出筒轴 0.147 m（筒半径 0.082），比真机的 2" 天顶镜 + 目镜短一些；抬高就要么加总高、要么压低关节，两种都要重排整机 |

## 预览

- `tools/asset/out/telescope/telescope_preview_iso.png` —— 1100 px 斜视（本文件的主图）
- `tools/asset/out/telescope/telescope_assembly_preview.glb` —— 三份拼装件（**只用于查看 / 导图**，不进 `assets/`）
- `tools/asset/out/telescope/telescope_preview_sheet.png` —— 900 px 四联（侧 / 后 / 俯 / 等轴）
- `tools/asset/out/telescope/telescope_preview_head.png` —— 关节与目镜特写
