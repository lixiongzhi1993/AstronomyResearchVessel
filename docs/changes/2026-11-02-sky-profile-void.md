# 修改报告：天空剖面 `SkyProfile` 与虚空档（阶段 C）

- 日期：2026-11-02
- 触发：路线图阶段 C 实施（用户「继续实施，并调试」）
- 影响面：设计 · 代码（`navigation` / `universe` / `tablet` / `debug`）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计修正 | 上一份报告与设计文档写明「`SkyProfile` 有意未建，第二个剖面还不存在」 | 建 `SkyProfile`（`PHOTO` / `VOID`），由 `skyProfileOf(WarpLocation)` 派生 | 阶段 C 落地后第二个剖面出现，符合「只为已经出现的第二个实现抽接口」 |
| 2 | 设计细化 | 虚空档只写了「纯黑底 + 成员星系 + 深空增亮」 | 补可执行细节：角距 14°–52°、方位均分 + 确定性抖动、半角 1.5°→0.7°（下限 0.45°）、顶点色亮度 0.78 | 舷窗半视场约 45°–60°；光栅化下限 |
| 3 | 设计修正 | 任何剖面都显示 HYG 星点 | `VOID` 档关闭星点层（点 + 光晕） | HYG 是太阳邻域 ≤1 kpc 星表，团际 Mpc 尺度上无意义 |
| 4 | 设计新增 | 深空层亮度固定 | `VOID` 档深空顶点色 ×1.6，乘完夹到 1.0 | 虚空里没有银河光晕做参照，背景天体需要提亮才读得出 |
| 5 | 设计明确 | 团内虚空与团外深空混称「虚空档」 | 团内（`clusterId != null`）画团成员星系；团外深空**不伪造**成员，只有黑底 + 增亮深空 | 团外几百 Mpc 没有「这个团的其他星系」，凭空补最容易被看穿 |

## 2. 每条变更的展开

### 2.1 剖面抽象（`navigation/SkyProfile.kt`）

- **原来的设计**：[`2026-11-02-sky-backdrop-cover.md`](2026-11-02-sky-backdrop-cover.md) 与
  [`design/sky-backdrop-and-approach.md`](../design/sky-backdrop-and-approach.md) §5「B 的进度」写着
  「`SkyProfile` 有意未建：第二个剖面（C / D）还不存在，先建会成为没有实现的抽象层」。
- **新的设计**：枚举两项，每项带三个视觉开关 + 一个亮度倍数：

  ```kotlin
  enum class SkyProfile(label, usesPhotoBackdrop, usesStarCatalog, deepSkyBrightnessScale)
  fun skyProfileOf(location: WarpLocation): SkyProfile   // isInsideGalaxy ? PHOTO : VOID
  ```

  `PHOTO` = 照片底 + 星点 + 深空 ×1.0；`VOID` = 黑底 + 无星点 + 深空 ×1.6。
- **为什么改**：阶段 C 是第二个真实剖面，此时抽象有实现、不会空转；把「剖面 = 三个开关」
  收进一个枚举，避免在 `PortholeEditorHost` 里散落 `if (inVoid) ...`。
- **影响**：`PortholeEditorHost` 在开局、跃迁抵达、空中退出、场景重建四处调用
  `applySkyProfileOf(session, reason)`；`PortholeSpace` 新增
  `setStarCatalogVisible` / `setDeepSkyBrightness` / `showVoidGalaxies` / `clearVoidGalaxies`。
- **没覆盖的**：程序化档（阶段 D）还没接入。接入方式是新增枚举项 + 一个新的天图构建函数，
  不改既有调用点 —— 这正是这次抽接口的目的。

### 2.2 虚空天图（`universe/VoidSkyLayout.kt`）

- **原来的设计**：只有「在团外看这个团」的 `GalacticSkyLayout.clusterBodiesOf`
  （成员挤在中心方向 4.5°–16°，核心是一团弥散光）。
- **新的设计**：新增「站在团内向外看」的天图：

  | 量 | 约定 |
  | --- | --- |
  | 与团中心方向的角距 | 14°–52° 等分 |
  | 方位角 | 按序号均分 + 0.28 扇格抖动 |
  | 半角 | 1.5°→0.7° 线性内插 + 0.12° 抖动，下限 0.45° |
  | 颜色 | `GalacticSkyLayout.tintOfGalaxy` × 0.78 |
  | 形状 | `galaxyTileOf(GalacticSkyLayout.morphologyOfGalaxy(id))`，与团外共用 32 格形态图集 |

- **为什么是这样**：14° 之外才不会与团中心方向糊在一起；52° 之内才落在整墙舷窗
  （半视场约 45°–60°）里。0.45° 下限对应窗面约 23 像素全宽 —— 再小会被光栅化漏掉，
  出现「日志说 6 个、画面只有 4 个」的缺层。
- **坐标系**：`VoidGalaxy.direction` 是**天球单位方向**，没有物理距离含义。
  项目没有团内坐标，所以方位是**显示约定**，不是观测方位；抖动种子是
  `"<团 id>/void<序号>"`，同一个团永远同一张天图。
- **没覆盖的**：成员星系用的是程序化生成的团成员（`ProceduralUniverse.galaxiesOf`），
  不是真实星表里的团成员。

### 2.3 纯黑底（`universe/VoidSkyBackdrop.kt`）

1×1 `ARGB_8888` 黑贴图，只创建一次并复用同一个 `TextureResource`；
切档时用 `PortholeSpace.replaceSkyTexture` 换绑，切回照片档再换回原贴图。

### 2.4 星点层关闭（`universe/PortholeSpace.kt`）

`setStarCatalogVisible(false)` 同帧跳过星点层（点精灵）与光晕层；切回 `PHOTO` 时恢复。
依据：HYG 星表记录的距离都在 1 kpc 内，用在团际虚空会给出「满天都是近邻恒星」的错误画面。

### 2.5 深空增亮（`universe/DeepSkyMesh.kt`）

新增 `brightnessScale: Float = 1f`，顶点色按 `min(1, 原亮度 × scale)` 计算。
夹到 1.0 是为了只提暗的天体，已经接近饱和的不会被推成纯白。
代价：换档时重建 2068 个天体的顶点色（毫秒级，一次性）。

### 2.6 团成员星系网格（`universe/VoidGalaxyMesh.kt`）

所有成员星系做**一个** `MeshResource`（单 draw call），每个星系 4 顶点四边形，
法线朝球心；复用 `DeepSkyAtlas` 的 UV 格，不新建贴图。
包围盒 `BoundingBox(center = ZERO, halfExtent = radius)`：中心必须取原点，
否则球壳会被视锥剔除成不对称的一块。

### 2.7 组合根与调试入口

- `PortholeEditorHost.applySkyProfileOf` 是唯一决定「现在该哪一档」的地方；
  视觉写入集中在 `applySkyProfileNow`，顺序为 星点 → 深空亮度 → 底图 → 团成员星系
  （最后一步最贵，失败也不至于让窗外半黑半亮）。
- 调试入口 `DEBUG_VOID_SKY_DEMO`（交付时置回 `false`）：把最近的那个星系团当作「所在团」
  强制切到虚空档。它**只伪造窗外**，不改 `WarpLocation`、不改面板文字。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`design/sky-backdrop-and-approach.md`](../design/sky-backdrop-and-approach.md) | §5 表格 B 行去掉「`SkyProfile` 未建」，改记已建；C 行标为已实施并写明内容；§5 末尾补 C 的进度与验证档位 |
| [`changes/README.md`](README.md) | 加本报告一行索引 |
| 本文 | 新增 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 单元测试 `SkyProfileTest` / `VoidSkyLayoutTest` / `VoidGalaxyMeshTest`（28 条） | 全绿；含「同团两次天图一致」「成员两两角距 > 两半角之和」「法线朝球心」「顶点数 = 4×星系数」 | 模拟器已验证 |
| 全量单测（71 个套件 / 759 条） | 全绿 | 模拟器已验证 |
| 模拟器 `DEBUG_VOID_SKY_DEMO` 日志 | `VOID-SKY: [演示] 强制虚空档 团=Abell 3560 星系=6`（14.0°/1.58° … 52.0°/0.70°）→ `星点层关闭` → `深空亮度 ×1.60 天体=2068` → `纯黑天空底已创建` → `虚空星系层已装上 星系=6 顶点=24` → `SKY-PROFILE: 已应用虚空档 照片底=false 星点=false 星系=6` → 背景切换结束 | 模拟器已验证 |
| 同一日志的时序 | 换档在闪光壳盖满那一帧完成（`背景切换开始` 22:18:27.942 → `已执行（盖满=1.00）` 22:18:28.189 → `结束` 22:18:28.258）；未出现异常或重复触发 | 模拟器已验证 |
| 产品构建（开关置回 `false`） | 开局只打 `SKY-PROFILE: 开局为照片档（开局）`，无 `VOID-SKY` 日志 | 模拟器已验证 |
| 虚空档画面本身（黑底 + 6 个星系的实际像素） | **没有验**：模拟器截不到空间层的内容（KB C20） | 未验证 |

## 5. 未决问题

1. **成员星系的方位是显示约定**，不是真实方位（项目没有团内坐标）。若以后要做「团内导航」，
   需要先给 `WarpLocation` 加团内位置，这会推翻本报告的布局约定。
2. **虚空档的亮度标定只有相对倍数**（×1.6），还没有对 Leinert 1998 的绝对表面亮度锚点 ——
   那属于阶段 D 的工作。
3. **程序化档（D）还没接入** `SkyProfile`：目前 `skyProfileOf` 只看 `isInsideGalaxy`，
   所以「跃迁进入别的星系」也会走 `PHOTO` —— 窗外仍是一张**银河**全景。
   这是已知缺陷（`SkyProfile.kt` 文件头写着），由阶段 D 修；本次没有为了掩盖它
   去把别的星系改成黑底，因为那样同样不真实（星系内部不该是一片黑）。
