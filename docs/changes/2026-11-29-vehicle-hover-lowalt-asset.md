# 修改报告：新增「地面低空飞行器」整机资产（纯文本生成，未接线）

- 日期：2026-11-29
- 触发：用户反馈（三视图程序化放样「效果依然很差」）→ 用户指令「尝试用提示词直接让 tripo 生成地面低空飞行器，不使用图片限制」→ 用户确认「这个可以」
- 影响面：需求 · 资产（`app/src/main/assets/vehicle/`）· 工具（`tools/tripo3d/`）

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 资产新增 | 只有 `starship` / `character` / `cockpit` / `tablet` / `starmap` 五类整机或部件资产，**没有任何地面载具** | 新增 `vehicle/hover_lowalt/v2`（7,120 面 / 1 材质 / 1024² / 238 KB），工程副本 `app/src/main/assets/vehicle/hover_lowalt_v1.glb` | 用户 2026-11-29 要求 |
| 2 | 生成路径 | 载具按三视图**程序化放样**（`tools/asset/build_hover_car.py`，`body_v1..v4`） | 载具改走 **`text_to_model` 纯文本**，**不再受参考图约束** | 用户 2026-11-29：「不使用图片限制」 |
| 3 | 形体外形的口径 | 载具形状由参考三视图决定（长/宽 1.95、长/高 4.36） | 形状由提示词与用户确认决定；**本资产长/宽 = 1.00**（翼展与机长相等），与三视图不是同一族 | 用户看服务端预览后确认「这个可以」 |
| 4 | 归位约定 | 无统一工具；每版手工算旋转 / 缩放 | 新增 `tools/tripo3d/align_vehicle.py`：判机头 → 旋转到 **−Z** → 等比缩放到目标机长 → 底面贴 `y=0` → 贴图降到 1024 并重编码 | 需要可复现，手调每改一次就丢依据 |
| 5 | 预置 | `vehicle` 预置只有参考图条目 `hover_car` | 新增三个纯文本条目 `hover_lowalt` / `hover_lowalt2` / `hover_lowalt3`（各带 `negative_prompt`） | 试产对照表 |
| 6 | 平台事实 | 未知 | **`negative_prompt` ≤ 255 字符**，超长直接 `400 code=1004` | 2026-11-29 实测：243 通过、260 被拒 |

## 2. 每条变更的展开

### 2.1 载具生成改走纯文本

- **原来的设计**：载具有俯视 + 侧视两张正交图，属于第 1 档「自建 / 程序化」
  （[`asset-sourcing.mdc`](../../.cursor/rules/asset-sourcing.mdc)），由 `build_hover_car.py`
  放样出 `body_v4.glb`（7,360 面，俯视 IoU 0.989 / 侧视 0.952）。
- **新的设计**：用户判定程序化版本的观感不足，改为第 3 档 Tripo 纯文本生成；
  形体以**用户确认的预览图**为准，不再以参考图 IoU 作为验收判据。
- **为什么改**：用户原话「效果依然很差，尝试用提示词直接让 tripo 生成地面低空飞行器，
  不使用图片限制」。用户是设计权威，且该资产是装饰性整机（Spatial SDK 的例外条款允许 Tripo 生成整机）。
- **影响**：`vehicle` 预置新增三个条目；`body_v1..v4` 保留在 `tools/asset/out/` 供比对，
  **不作为交付资产**；[`requirements/index.md`](../requirements/index.md) 新增一行「资产已生成、未接线」。
- **没覆盖的**：程序化路线没有删除，`build_hover_car.py` 仍可重出 `body_v4`；两条路线并存，
  但**资产只登记一条**（`vehicle/hover_lowalt/v2`）。

### 2.2 形体比例的取舍：接受长宽比 1.0

- **原来的设计**：载具按参考图为 4.6 m × 2.35 m × 1.06 m（长/宽 1.95）。
- **新的设计**：本资产 4.6 m（机长）× 4.6 m（翼展）× 2.564 m（含天线）。
  它是一架**翼展与机长相等的飞翼**，不是细长载具。
- **为什么改**：纯文本路径给不出长/宽 1.95 的形体（三个候选 1.00 / 1.39 / 1.44），
  而用户确认的正是 1.00 那一版。
- **影响**：4.6 m 见方在地面场景里偏宽（普通车道 3.5 m）。**不改几何**，
  需要小尺寸时按 manifest 的 `spatial.scale` 再乘 0.52（⇒ 2.4 m 见方），
  这一点写进 [`assets/vehicle/SOURCE.md`](../../app/src/main/assets/vehicle/SOURCE.md)。
- **没覆盖的**：如果后续坚持「载具必须是 4.6 × 2.35」，那要么回到程序化放样，
  要么在 Tripo 产物上做**非均匀缩放**（会把圆风扇压成椭圆，本报告不建议）。

### 2.3 归位工具与朝向判据

- **原来的设计**：载具没有统一归位约定；飞船是「本地长度轴 +X、导入绕 Y +90°」
  （见 [`assets/starship/SOURCE.md`](../../app/src/main/assets/starship/SOURCE.md)）。
- **新的设计**：载具**直接交付成机头 −Z、+Y 向上、底面 y=0**，导入侧不再加旋转。
- **为什么改**：两种朝向约定并存容易接错；新资产按 Stage 坐标交付，接线时零变换。
- **判机头的依据**（可量，不靠眼睛）：沿机身筛选切片统计另一水平轴的跨度 ——
  跨度单调递减的那根轴是机长，收尖端是尾部；再核对上表面暗色玻璃质心落在哪一侧，
  两者一致才旋转。实测：沿 x 跨度 0.99 → 0.11（收尖在 +x）、玻璃质心在 −x ⇒ 机头 −x。
- **踩到的坑**：旋转角写成 `atan2(−v.x, −v.z)` 会把机头转到 **+Z**（前后颠倒）。
  正解 `θ = atan2(v.x, −v.z)`；已在代码注释里锁住这条。
- **影响**：`tools/tripo3d/align_vehicle.py`；manifest 记录 `task_type=derived`、
  `credits=0`、`derived_from=vehicle/hover_lowalt/v1`。
- **没覆盖的**：工具只处理「单一网格 + 一张底色贴图」的整机；多材质、带骨骼不适用。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`app/src/main/assets/vehicle/SOURCE.md`](../../app/src/main/assets/vehicle/SOURCE.md) | 新增：来源档位、三个候选取舍、朝向与尺度、已知不足 |
| [`docs/requirements/index.md`](../requirements/index.md) | 新增一行「地面低空飞行器整机（资产已生成，未接线）」 |
| [`docs/changes/README.md`](README.md) | 新增本报告索引行 |
| [`docs/glossary.md`](../glossary.md) §12.1 | 新增「低空飞行器 / `vehicle/hover_lowalt`」一行 |
| [`.cursor/skills/model-generation/SKILL.md`](../../.cursor/skills/model-generation/SKILL.md) | 路径 B 补 2026-11-29 实测三条（成本 / 面数 / 对称）+ `negative_prompt` ≤255 字符 |
| [`tools/tripo3d/presets/vehicle.json`](../../tools/tripo3d/presets/vehicle.json) | 新增 `hover_lowalt` / `hover_lowalt2` / `hover_lowalt3` |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `tripo.py validate --max-triangles 8000 --max-texture 1024` | 7,120 面 / 1 材质 / 1024² / PASS（源文件与工程副本同判） | 工具已验证（本机） |
| sha256 比对 | 工程副本与 manifest 登记值一致（`fb22291c…`） | 工具已验证（本机） |
| 朝向判据 | 宽度剖面单调递减（0.99→0.11，递减比例 1.0）+ 玻璃质心在机头侧，两判据一致 | 工具已验证（本机） |
| 比例 | 长/宽 1.00 · 长/高 1.79；与三视图**不是同一族**，不做 IoU 比对 | — |
| 对称 | 镜像顶点吻合 0.8% · 俯视镜像 IoU 0.58（**不达标**，用户接受） | 工具已验证（本机） |
| 模拟器 / 真机观感 | 未接线，未加载 | `未验证` |

## 5. 未决问题

1. **是否要对称版**：`tools/tripo3d/symmetrize_mesh.py` 可零额度切半镜像（实测顶点镜像 100%、
   俯视镜像 IoU 0.99、面数 5,334），但会改形体族。要不要走，等负责人定。
2. **最终尺度**：4.6 m 见方还是 2.4 m 见方（按 `spatial.scale` 缩），取决于它在场景里放哪。
3. **顶部 1.3 m 细天线**：属质量门里「细长杆件」一类，是否剪掉未定。
4. **贴图观感**：只有底色图、`metallicFactor≈0`，进模拟器 / 真机后的 PBR 表现 `未验证`。
