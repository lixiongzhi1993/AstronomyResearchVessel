# SolidWorks 模型 → 游戏内 GLB：导出流程说明

- 适用对象：速度推杆、飞行摇杆这类**机械结构件**（CAD 建模）
- 落盘位置：`app/src/main/assets/cockpit/` 等模块目录
- 相关预算：[ADR-0014](../architecture/ADR-0014-3d-asset-format-and-skeleton.md) §2.4（≤8 000 面 / 1 材质 / ≤1024 贴图）
- 当前状态：**流程已写明，尚未执行**（本机未装 SolidWorks，也没有拿到可用的 CAD 源文件）

---

## 1. 结论速览

**能转，但不是"另存为"。** CAD 与游戏引擎对"模型"的定义不同，中间必须有一道**网格化 + 减面 + 上色**的工序：

| 项 | CAD（SolidWorks） | 引擎（glTF/GLB） | 必须做的转换 |
| --- | --- | --- | --- |
| 几何表示 | B-Rep 精确曲面（圆柱 = 一条数学曲面） | 三角面片 | 细分（tessellation） |
| 面数 | 一个机械件 5 万–30 万面 | 舱内部件 ≤8 000 面 | 减面（decimation） |
| 贴图 | 无 UV，只有"面颜色" | 必须有 UV + PBR 贴图 | UV 展开 + 贴图 |
| 单位 | 毫米（或英寸） | 米 | ×0.001 |
| 上方向 | Z 向上 | Y 向上 | 绕 X 轴 −90° |
| 轴心 | 常在第一特征的角上，可能在数米外 | 底部中心 / 关节轴心 | 平移 |
| 动件 | 装配体零件层级 | 节点 + `TransformComponent` | 保留层级，**不用骨骼** |

**两个必须记住的数字**：细分容差决定面数（0.05 mm 是甜点），减面目标决定能不能进舱（8 000）。

---

## 2. 两条路线，先试第一条

### 路线 A：SolidWorks 2026 原生导出 glTF/GLB（省事，先试）

Dassault 官方文档：SolidWorks 2026 支持导入/导出 `.gltf` 与 `.glb`（扩展现实文件）。
如果你的版本是 2026 或更高：

1. `文件 → 另存为 → 类型选 glTF (*.glb)`
2. 导出选项里**关闭**"压缩/简化网格"之类的一键优化（它给的参数不可控），先按默认细分导出
3. 拿到 GLB 后直接跳到 §5 校验 —— 大概率**面数超标**，这时回 §4 减面

> **不确定版本就先按路线 B 走**：导出 STEP 永远不会出错，而且 STEP 是可逆的中间格式，
> 参数能重来。GLB 导出来就定死了。

### 路线 B：STEP → FreeCAD（细分）→ 减面 → GLB（推荐，参数可控）

#### B-1. 从 SolidWorks 导出 STEP

`文件 → 另存为 → STEP AP214 (*.step;*.stp)`

| 导出选项 | 选什么 | 为什么 |
| --- | --- | --- |
| AP203 / AP214 / AP242 | **AP214**（或 AP242） | AP214 带**颜色**；AP203 常常丢面颜色，导进来一片灰 |
| 导出装配体结构 | **勾选**（零件层级） | 摇杆的"杆体 / 底座"就是将来的两个节点 |
| 导出单位 | 毫米 | 后续统一换算，不要中途混单位 |

#### B-2. 在 FreeCAD 里细分

1. `文件 → 导入` 选 STEP
2. 切到 **Mesh 工作台** → 选中模型 → `Meshes → Create mesh from shape...`
3. 细分参数（这两个值决定面数，务必手填不要用默认）：

| 参数 | 建议值 | 效果 |
| --- | --- | --- |
| Surface deviation（线性偏差） | **0.05 mm** | 手机/头显屏幕上看不出棱 |
| Angular deviation（角偏差） | **0.30 rad**（≈17°） | 圆孔、倒角不会变成多边形 |
| 更精细（近距离特写） | 0.01 mm / 0.20 rad | 面数会翻数倍，只在必要时用 |
| 更省（远景件） | 0.10 mm / 0.50 rad | 曲面能看出棱 |

4. `文件 → 导出` 选 **STL**（二进制），每个零件一个文件

> 也可以在 FreeCAD 里直接 `文件 → 导出 → glTF`。但 FreeCAD 的 glTF 导出在部分 1.1 开发版里
> 有"导出空文件"的问题，**STL 更稳**，材质留给下一步。

#### B-3. 减面到预算内

FreeCAD 导出后大概率是 8 万–15 万面。用哪件都行：

- **Blender**（能顺手做 UV）：`修改器 → Decimate → Ratio`，调到目标面数
- **命令行**（本机已有 `trimesh` 与 `fast_simplification`，不用装新东西）：

```powershell
python -c "import trimesh,sys; m=trimesh.load('in.stl',force='mesh'); m=m.simplify_quadric_decimation(face_count=6000); trimesh.Scene([m]).export('out.glb')"
```

减面原则：

| 零件 | 面数策略 |
| --- | --- |
| 握把 / 底座 / 面板（大面积件） | 优先砍，砍掉一半看不出差别 |
| 按钮 / 拨轮 / 螺钉（小件） | 每件留 ≥60 面，否则压成三棱柱，看起来像缺件 |
| 内部结构（电路板、内部支架） | **直接删掉**，看不见还占预算 |

#### B-4. UV 与贴图

- CAD 没有 UV，必须展开：Blender `编辑模式 → U → Smart UV Project`（角度阈值 66°）
- 一张 **1024²** 图集够用：机械件靠**色块 + 拉丝**读材质，不需要照片级贴图
- 金属件要金属感 → 补一张 metallic-roughness 图（G 通道 = roughness、B 通道 = metallic）
- 贴图尺寸超 1024 必须降采样（Lanczos），否则超预算

---

## 3. 动件：用节点，不用骨骼

摇杆杆体要能相对底座倾，速度推杆要能前后推。**这是刚性关节，按 ADR-0014 §2.3 禁止用骨骼**：

| 做法 | 说明 |
| --- | --- |
| 拆成两个 GLB（推荐） | `joystick_base.glb`（固定）+ `joystick_stick.glb`（可动），运行时两行代码组合 |
| 拆成同一 GLB 的两个节点 | 也行，但要保证节点**缩放为 1.0**（非 1.0 会破坏实例化与合批，`validate_glb.py` 会拦） |
| 运行时控制 | `TransformComponent` 改局部旋转（tween / 输入驱动），可 JVM 单测 |

**可动件的轴心必须落在关节中心**，不是几何中心：

- 摇杆：杆身与万向节球心的交点
- 推杆：导轨上滑块的旋转中心

轴心错了的表现是"杆在转，但绕着桌面外的某一点划大圆"。

---

## 4. 单位、轴向、轴心（三条一次做对）

| 项 | 目标值 | 怎么改 |
| --- | --- | --- |
| 单位 | **米** | 毫米数全部 ×0.001 |
| 上方向 | **+Y** | Z-up → Y-up：绕 X 轴 **−90°** |
| 前方 | **−Z**（Stage 约定） | 若模型正面朝 +Y，再绕 Y 轴转 |
| 轴心 | 静态件：**底面中心**（`y` 最低点 = 0）；动件：**关节中心** | 平移 |
| 节点缩放 | 全部 **1.0** | 在导出前 `Ctrl+A → Scale` 应用 |

核对方法（不用睁眼看，用数字）：

```powershell
# 打印包围盒与节点缩放，判断单位/轴向是否对
python -c "import trimesh; s=trimesh.load('stick.glb',force='scene'); print('m',s.bounds); print([ (n, s.graph.nodes[n].get('scale')) for n in s.graph.nodes][:6])"
```

尺寸自查：飞行摇杆握把现实约 **0.20 × 0.29 × 0.20 m**；若打印出 `200 × 290 × 200`，就是没换单位。

---

## 5. 校验（进 assets 之前必须过）

```powershell
python tools/tripo3d/validate_glb.py <模型.glb>
```

判据（对应 ADR-0014 §2.4）：

| 项 | 上限 | 超了怎么办 |
| --- | --- | --- |
| 三角面 | 部件 8 000 / 道具 3 000 | 回 §B-3 减面 |
| 材质数 | 1 | 合并材质，靠图集区分 |
| 贴图边长 | 1024 | 降采样 |
| 骨骼 | 0 | 删骨骼（机械件不该有） |
| 节点缩放 | 1.0 | 应用变换后重导 |

---

## 6. 落盘与接入

| 步骤 | 做什么 |
| --- | --- |
| 1 | 放进 `app/src/main/assets/cockpit/`（不要放 `tools/` 下） |
| 2 | 在目录的 `SOURCE.md` 记一行：来源、许可、改动、面数 |
| 3 | 确认 `.glb` 在 `app/build.gradle.kts` 的 `noCompress` 名单里（走 mmap 零拷贝） |
| 4 | 代码里 `Entity.load("asset://cockpit/joystick_base.glb")`，**必须在 `Dispatchers.IO`** |
| 5 | 若替换现役件，同步更新 `app/src/main/assets/ASSETS.md` 与 [`docs/plans/2026-11-30-pending-model-deployment.md`](../plans/2026-11-30-pending-model-deployment.md) 的路径 / 尺度 / 轴心表 |

---

## 7. 坑清单（都是 CAD 转游戏资产的高频失败形态）

| 现象 | 根因 | 处理 |
| --- | --- | --- |
| 模型一片灰白 | STEP 用了 AP203，丢了面颜色；或 MTL 没绑贴图 | 用 AP214；贴图显式绑定 |
| 表面有黑色噪点 / 局部全黑 | 法线朝内（CAD 布尔运算后常见） | 在 Blender 里 `Shift+N` 重算法线，或 `Mesh → Normals → Recalculate Outside` |
| 曲面一棱一棱的 | 角偏差太大（默认 0.5 rad 以上） | 降到 0.20–0.30 rad 重导 |
| 面数怎么减都超 | 细分时用了 0.01 mm，原始就 30 万面 | 先粗细分（0.1 mm）再减面，比"精细细分 + 狠减面"干净 |
| 边角有细长三角（sliver） | B-Rep 转网格的通病 | 减面时保留 sharp edges；必要时在 Blender 里 `Limited Dissolve` 后重三角化 |
| 模型巨大 / 极小 | 单位没换（mm↔m） | §4 核对包围盒 |
| 模型躺着 | 轴向没转（Z-up 直接进引擎） | 绕 X 轴 −90° |
| 转动时绕到别处 | 轴心在几何中心而不是关节中心 | 平移网格，把关节放到原点 |
| 导出的 GLB 打不开 / 空 | 部分 FreeCAD 1.1 开发版 glTF 导出有缺陷 | 走 STL 中间格式 |
| 双面材质导致背面剔除异常 | CAD 常导出无向平面 | 封闭实体统一单面 + `CullingMode = BACK` |

---

## 8. 本机环境现状（2026-11-30）

| 项 | 状态 |
| --- | --- |
| SolidWorks | **未安装**，也没有可用的 `.sldprt` / `.step` 源文件 |
| Blender | **已装** `E:\blender-5.4.0-release`（可用它减面 / 展 UV / 导 GLB） |
| FreeCAD | 未装。winget 与官方安装包都走 **GitHub**，本机直连被重置；PyPI 通道正常 |
| C 盘可用 | **约 8 GB** —— 任何 CAD 软件都应装到 **E 盘** |
| Python 侧 | `trimesh` 5.1.1 / `numpy` 2.5.1 / `fast_simplification` 0.2.0 / `scipy` / `Pillow` 已就绪，**减面不需要新装东西** |

> 需要装 FreeCAD 时的注意事项：安装包 495 MB、安装后约 2–3 GB，**装到 E 盘**；
> GitHub 直连不通时，用带代理的下载器或换镜像，不要反复重试（会白等十几分钟）。

---

## 9. 许可与"临时资产"

- 本次决策允许**临时使用不可商用**的 CAD 模型做占位（用户 2026-11-30 明确），
  记录见 [`docs/changes/2026-11-30-temporary-asset-policy.md`](../changes/2026-11-30-temporary-asset-policy.md)。
- 临时资产的**硬边界**：
  1. 必须在同目录 `SOURCE.md` 里写明"临时 / 不可商用 / 待替换"，并注明来源与许可原文；
  2. **不得进入公开发布的构建**，也不得随演示视频对外分发；
  3. 商用发售前必须替换为自有或 CC0/CC-BY 资产，替换时更新 `ASSETS.md`。
- 仍然**禁止**的：从商业游戏里提取的资产（`REASource/` 一切内容）、无许可声明且无法追溯来源的文件。

---

## 10. 一次完整流程的最小清单

```
[ ] SolidWorks：导出 STEP AP214（含装配层级、毫米）
[ ] FreeCAD：细分 0.05 mm / 0.30 rad → 每件一个 STL
[ ] 删掉内部件（电路板、内支架）
[ ] 减面到 ≤8 000（小件保底 60 面）
[ ] Blender：Smart UV 展开 + 1024² 图集 + （可选）metallic-roughness
[ ] 应用变换：×0.001、绕 X −90°、节点缩放 1.0
[ ] 轴心：静态件底面中心 / 动件关节中心
[ ] 导出 GLB
[ ] validate_glb.py 通过（面数 / 材质 / 贴图 / 骨骼 / 节点缩放）
[ ] 拷进 app/src/main/assets/<模块>/ + 写 SOURCE.md
[ ] 更新 ASSETS.md 与部署清单
```

---

## 相关

- 资产格式与骨骼政策：[ADR-0014](../architecture/ADR-0014-3d-asset-format-and-skeleton.md)
- 资产获取优先级：[`asset-sourcing.mdc`](../../.cursor/rules/asset-sourcing.mdc)
- 现役资产清单与尺度：[`app/src/main/assets/ASSETS.md`](../../app/src/main/assets/ASSETS.md)
- 待部署模型清单：[`docs/plans/2026-11-30-pending-model-deployment.md`](../plans/2026-11-30-pending-model-deployment.md)
