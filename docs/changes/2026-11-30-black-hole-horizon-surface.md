# 修改报告：黑洞事件视界的地面画面 =「透镜天穹 + 纯黑地面」

- 日期：2026-11-30
- 触发：审计确认"全类型可降落"里**只剩黑洞的地面画面没定**（`P2-B7` 明确写"黑洞不在范围内"、`centerProfileOf` 对黑洞返回 `null`）；用户指示继续把天体登陆相关任务做完
- 影响面：需求 · 设计 · 代码（`blackhole` / `planet` / `tablet/surface` / `porthole`）
- 用户拍板：`bh_surface = lensed_sky_black_ground`（2026-11-30 弹窗选择）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 需求补齐 | 黑洞"暂不开放降落"，理由"阴影球面没有可画的'地面'" | **可降落，接触面 = 事件视界 `R_s`**；地面画面口径明确 | 用户 2026-11-30 拍板 |
| 2 | 设计口径 | 黑洞只有 `ACCRETION_SHADOW`（发光区 `3 R_s`，远场外观） | 新增 `HORIZON` 视觉档（`R_s`，可停靠面）；两个面差 3 倍半径，判据分开 | 同一拍板 |
| 3 | 画面机制 | 无 | `blackhole/HorizonSky`（纯函数：逃逸锥半角 / 相对亮度 / 颜色）+ `blackhole/HorizonSurfacePainter`（T2 窗面） | 方案 `lensed_sky_black_ground` |
| 4 | 中段进不去 | 中心天体永远进不了 T2 曲壳带（`outward.lengthSquared() < 0.5` 把 5.9e-8 AU 当成"在原点"） | 退化判据改用**米**；中心天体 5 m 停靠能进带 | [BUG-0232](../bugs/BUG-0232-center-body-t2-band-rejected-by-au-guard.md) |
| 5 | 远场抢画 | T2 接管后中心天体的 impostor / 星体层照旧在画，`3 R_s` 圆面在 5 m 处视直径 176° 把窗糊满 | 接管判据 `t2PaneIsShowing` 覆盖中心天体；接管时收起远场层 | [BUG-0233](../bugs/BUG-0233-center-body-far-field-not-suppressed-under-t2.md) |

## 2. 每条变更的展开

### 2.1 站在视界上应该看到什么（新的设计）

**为什么"一片黑"是正确答案，不是缺陷**：

- 史瓦西时空的径向逃逸锥：`sinθ_esc = (3√3/2)(R_s/r)·√(1 − R_s/r)`
  （临界碰撞参数 `b_c = 3√3/2 · R_s`，Misner–Thorne–Wheeler《Gravitation》§25.6）。
- `3 M☉` 黑洞 `R_s = 8.86 km`，停靠 5 m 时 `R_s/r = 0.99944` ⇒ `θ_esc = 3.54°`。
- 窗的竖直半张角 `±12.9°`：视平线朝前时，天顶在正上方 **90°** 处 ⇒ 窗里看到的全是"地平线以下 + 锥外"。
  地面（视界）不反光、锥外不发光 ⇒ **整窗纯黑**。
- 抬头看天顶才能看见那个 3.54° 的亮锥与光子环（锥内是压缩后的外部星场，锥缘暗金环）。

**眼高 → 锥半角表**（`R_s = 8.86 km`，`HorizonSkyTest` 与离线预览逐点核对）：

| 离地 | 1 m | 5 m | 50 m | 100 m | 500 m | 1 km | 4.43 km（`1.5 R_s`） |
| --- | --- | --- | --- | --- | --- | --- | --- |
| 锥半角 | 1.58° | 3.54° | 11.2° | 15.8° | 34.6° | 48.0° | 90.0° |

- 天空眼高**钳在 `0.5 R_s`**：再往上锥角掉头变小（该解不再描述整片天空），不钳会出现"往上飞、天空反而收窄"。
- 地面**恒纯黑**：不画纹理、不画起伏。视界没有"地貌"，画任何东西都是伪造观感（原则 2 的红线）。

### 2.2 两个"面"必须分开

| 面 | 半径 | 用途 | 谁在用 |
| --- | --- | --- | --- |
| `ACCRETION_SHADOW` | `3 R_s`（发光区） | 远场外观：圆面 / 光晕 / 引力透镜贴图 | `showSkyBodies` / `updateCruiseSkyBodies` |
| `HORIZON` | `1 R_s`（事件视界） | 可停靠面、T2 窗面、碰撞 / 逼停 / 刷回 | `PlanetLanding.centerProfileOf`、`SurfaceProximity` |

把两个面混用会出现两种错误形态：拿 `3 R_s` 当停靠面 ⇒ 船悬在视界外 2 `R_s`、窗外一片虚空；
拿 `1 R_s` 当远场圆面 ⇒ 远场圆面缩小 3 倍、外观与以前不一致。所以 `HORIZON` 是**新增枚举**，
`ACCRETION_SHADOW` 保留原义。

### 2.3 进带与让位（两个缺陷的修复，详见缺陷记录）

- **进带**：`SurfaceBandAssembly.geometryOf` 的退化判据原本是 `outward.lengthSquared() < 0.5`（AU²），
  停靠 5 m 时 `|outward|² ≈ 3.5e-15`，被判成"船在天体中心" ⇒ 返回 `null` ⇒ 中心天体永远进不了 T2。
  改为按**米**判定（`|outward|` 小于 1 m 才算退化）。行星不受影响，因为它的 `outward` 基准是行星中心。
- **让位**：行星代理早有"T2 接管就别再画"的判据，中心天体没有；且 `showSurfaceView` 在
  没有窗 rig 时 `all {}` 空真通过。两处都已修（`t2PaneIsShowing` + 空集护栏）。
- **硬切位置**：带入口 = 天体角半径 ≥ 60°（`3 M☉` 时离地 ≈ 1.37 km ≈ 0.155 `R_s`）。
  接管那一刻逃逸锥半角 ≈ 55.5°，窗里已是大半天空 ⇒ 是"从外面看黑洞"到"站在黑洞上"的
  **平台边界硬切**，不是画面缺陷。

### 2.4 影响

- 新增：`blackhole/HorizonSky.kt`、`blackhole/HorizonSurfacePainter.kt`
- 修改：`planet/LandingVisualProfile.kt`（`HORIZON` + `LandingVisualProfiles.horizon`）、
  `universe/PlanetLanding.kt`（`centerProfileOf` 对黑洞不再返回 `null`）、
  `tablet/surface/SurfaceBandAssembly.kt`（米制退化判据 + `HorizonSurfacePainter` 分支）、
  `porthole/PortholeSpace.kt`（中心天体让位 + 空集护栏）
- 测试：`HorizonSkyTest`、`HorizonSurfacePreviewTest`（离线光栅出 5 张 PNG + 断言）、
  `SurfaceBandCenterBodyTest`（`BUG-0232` 锁）

### 2.5 没覆盖的

- **真机**：全部读数来自模拟器 CPU 光栅（`SURFACE-GPU: 材质不可用，窗面退回 CPU 光栅`），
  真机 GPU 档未取证。按 `gpu-dual-path.mdc`，黑洞视界画面目前是"模拟器版"（CPU 光栅 + 网格/贴图）。
- **出舱**：视界上不出舱（没有"站得住"的语义）。`egress` 在黑洞仍应被拒，本轮未专门验证拒绝文案。
- **视界以内的东西**：不画。船不允许进视界（`SurfaceProximity` 刷回）。
- **引力透镜的高阶像**：锥内只做"压缩星场 + 光子环"的解析近似，不做逐像素测地线烘焙；
  远场那张 512² 透镜贴图不能直接反投影成天穹（那是另一套烘焙，成本不成比例）。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`docs/design/landing-and-terrain.md`](../design/landing-and-terrain.md) | 新增 §7.5「事件视界地面画面」（口径表 + 眼高表 + 为什么一片黑是对的 + 硬切理由）；§7.2 能力边界、§7.4.4 天体覆盖、§10.1 视觉档表、§10.2 着色器行、拍板记录 #13 / #22 全部改为"已接入" |
| [`docs/requirements/index.md`](../requirements/index.md) | "多天体降落观光"与"所有天体都可降落"两行：黑洞从"未做的只剩……"改为"已完成（`模拟器已验证`）" |
| [`docs/plans/2026-11-22-gap-closure-plan.md`](../plans/2026-11-22-gap-closure-plan.md) | 新增 `P2-B11` 行（黑洞视界地面画面），状态"已做 + 模拟器实测" |
| [`docs/bugs/README.md`](../bugs/README.md) | 新增 `BUG-0232` / `BUG-0233` 两条（症状表 + 索引表） |
| [`docs/changes/README.md`](README.md) | 追加本报告一行 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 离线光栅（`HorizonSurfacePreviewTest`，128×59 窗面网格，产物 `artifacts/t2/`） | 5 m 水平朝前：最亮通道 ≤ 8（整窗黑）；5 m 正对天顶：锥覆盖 3.54°、中心亮度 > 四角 + 20；500 m：锥扩大到 34.6°；2 km：65.5° | JVM 已验证 |
| 模拟器 logcat | `SURFACE-BAND: 进入曲壳带 天体=BH-Test A 类型=黑洞 半角=81.43°` → `PORTHOLE-SPACE: 中心天体远场层已收起（T2 窗面接管）` → `SURFACE-VIEW: 曲壳带窗面 128x59 覆盖=57.0% 纹素地距=12.6m 窗跨=1610.8m` | 模拟器已验证 |
| 模拟器像素 A/B（窗区均值） | 修复前 **143**（暖白盘）→ 修复后 **34**（黑地面）；整帧 99.77 → 64.33 | 模拟器已验证 |
| `landing status` | `阶段=DOCKED 判定=READY 离地=5.000m`（黑洞、`landing start` 全流程） | 模拟器已验证 |
| 真机 | 未跑 | 未验证 |

## 5. 未决问题

1. **真机 GPU 档**：窗面仍走 CPU 光栅；若真机要 GPU，需要给 `planetSurface*.glsl` 增加"视界档"分支
   （纯黑 + 逃逸锥 + 光子环都可由 `eyeDistanceM / radiusM` 现算），并重打 `spatialbundle`。
   本轮不做——CPU 路径已在模拟器跑通，按 `gpu-dual-path.mdc` 先保证模拟器版可调。
2. **出舱拒绝文案**：黑洞上点 `egress` 现在应落到"无地表交接单"分支，未逐字确认提示语。
3. **光子环宽度随眼高变化**：`RING_SIGMA = 0.12`（相对 `θ_esc`）在 5 m 时环宽约 0.85°、
   人眼是否够亮未验（模拟器截图冻结，KB C93）。
