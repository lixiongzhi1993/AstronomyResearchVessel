# 交接 2026-11-30（第三轮：黑洞视界登陆收口 + 气巨下降雾距）

> 本轮接的是「检查需求与设计里气态行星的登陆场景」这条，顺着把**全类型可降落**里最后一个
> 没定画面的黑洞也收口了，然后把气巨下降段唯一还差的 3–20 km 补上。
> 同一天另有两份交接（[`handoff-2026-11-30.md`](handoff-2026-11-30.md) 传送门、
> [`handoff-2026-11-30-session2.md`](handoff-2026-11-30-session2.md) 起飞退层），与本轮无重叠。

- 接续入口（先读这三份）：
  - [`docs/changes/2026-11-30-black-hole-horizon-surface.md`](../changes/2026-11-30-black-hole-horizon-surface.md)
  - [`docs/changes/2026-11-30-gas-giant-descent-and-egress.md`](../changes/2026-11-30-gas-giant-descent-and-egress.md)
  - [`docs/changes/2026-11-30-gas-giant-altitude-haze.md`](../changes/2026-11-30-gas-giant-altitude-haze.md)

---

## 1. 变更内容

### 1.1 黑洞：事件视界的地面画面（`P2-B11`）

| 文件 | 改了什么 | 为什么 |
| --- | --- | --- |
| `blackhole/HorizonSky.kt`（新） | 纯函数：径向逃逸锥半角 `sinθ = (3√3/2)(R_s/r)√(1−R_s/r)`、锥内相对亮度、锥缘颜色 | 视界上"能看到什么"要有一个可测的答案，不能靠调色 |
| `blackhole/HorizonSurfacePainter.kt`（新） | T2 窗面：地面恒纯黑 + 天空按锥角给亮锥 / 光子环 | 视界没有地貌，画任何纹理都是伪造观感 |
| `planet/LandingVisualProfile.kt` | 新增 `HORIZON` 视觉档（半径 = `R_s`）；远场仍是 `ACCRETION_SHADOW`（`3 R_s`） | 停靠面与远场外观是两个面，差 3 倍半径，混用会让远场圆面把窗糊满 |
| `planet/*` + `tablet/surface/*` | `centerProfileOf` 对黑洞返回 `HORIZON`（此前 `null`） | 原来黑洞"永远进不了贴地带" |
| `surface/SurfaceBandAssembly.kt` | 退化判据 `outward.lengthSquared() < 0.5` 从**AU²** 改成**米²** | [BUG-0232](../bugs/BUG-0232-center-body-t2-band-rejected-by-au-guard.md)：5.9e−8 AU 被当成"在原点" |
| `porthole/PortholeSpace.kt`（+ 相关） | T2 接管时把中心天体的远场层一起收起 | [BUG-0233](../bugs/BUG-0233-center-body-far-field-not-suppressed-under-t2.md)：5 m 处 `3 R_s` 圆面视直径 176°，窗区均值 143 → 34 |

### 1.2 气巨 / 冰巨：下降四段 + 出舱（`P2-B10`，文档归位）

- `atmosphere/GasGiantDescent.kt`（新）：`zoneOf` / `whiteout`（云底 0 → 云顶 1 线性）/
  `depthGain` 0.75 / `blueGain`；云顶之上 `dropSurfaceOwnership` 退回 `PROXY`。
- `atmosphere/GasGiantSeaFloor.kt`（新）+ `publishGasGiantSeaHandover`：
  `T2 接管 + DOCKED + 眼高 ≤ 50 m` 时写交接单，地表 Stage 用平坦伪高度场 + 光谱海色板。
- 设计落点：`design/landing-and-terrain.md` §10.3.1；计划 `P2-B10 ✅`。

### 1.3 气巨：海面雾距随眼高（本轮补的 3–20 km）

| 文件 | 改了什么 |
| --- | --- |
| `atmosphere/GasGiantDescent.kt` | 新增 `deckRatio(h)` / `seaFogDistanceM(h)`；常量 `SEA_FOG_BASE_DISTANCE_M = 900`、`SEA_FOG_NEAR_GAIN = 4.0` |
| `atmosphere/GasGiantSeaSkin.kt` | `seaColorInto` 的雾特征距离改用 `descent.seaFogDistanceM(eyeAltitudeM)`；`SEA_FOG_DISTANCE_M` 改别名到基值；`SEA_FOG_MAX` 注释里"0.86"与实值 0.72 的漂移一并纠正 |
| `planetSurface.glsl` / `planetSurfaceLite.glsl` | 同式镜像：`PS_GAS_SEA_FOG_NEAR_GAIN = 4.0`，`gasDeckRatio` 由 `PS_GAS_DECK_TOP_M` 与标高反算云底 |
| `GasGiantSeaSkinParityTest` | 新增 `SEA_FOG_NEAR_GAIN ↔ PS_GAS_SEA_FOG_NEAR_GAIN` 对照 |
| `GasGiantDescentTest` | 新增 1 例：取值区间（3 km 3.5–4.6 km、20 km 1.1–1.5 km）、随高程单调不增、贴地 5 m 雾 < 1% |
| `GasGiantDetailProbeTest` | 逐档打 `GG-DESCENT-PAIR` 平均差，并把"3→20 km 只差 3.01"的来龙去脉写进 KDoc |

### 1.4 文档

`design/landing-and-terrain.md`（§7.5 新、§10.3 / §10.3.1 改）、`requirements/index.md`、
`requirements/notes-2026-11-30.md`、`glossary.md`（光谱海）、`plans/2026-11-22-gap-closure-plan.md`
（`P2-B11 ✅`、`P2-B10 ✅`、缺口 #36 / #37）、`changes/README.md`（3 行）、
`bugs/README.md`（`BUG-0233` 两行）、`index/files.md`（6 个新文件 + 2 处探针补词）、
`.cursor/skills/emulator-screenshot/SKILL.md`（新增一条"改高度但截图不动 ⇒ 先重建 Stage"）。

---

## 2. 开发总结（只写真正跑过的）

| 项 | 结果 | 档位 |
| --- | --- | --- |
| `GasGiantDescentTest` | 7 例全绿（新增雾距一条） | JVM 已验证 |
| `GasGiantSeaSkinParityTest` | 双份 GLSL 与 Kotlin 常量同值 | JVM 已验证 |
| `GasGiantDetailProbeTest` | 20→3 km **11.97**（木星）/ **11.90**（冰巨）；3 km→100 m 8.51 / 7.24；80→45、45→20 保持 45.58 / 48.18 | JVM 已验证 |
| `:app:testDebugUnitTest` 全量 | BUILD SUCCESSFUL（两条命令：单测 + 索引） | JVM 已验证 |
| `build_index.py --check` | 通过 | — |
| 黑洞：模拟器 | `中心天体远场层已收起（T2 窗面接管）`、窗区均值 **143 → 34**；离线 5 张 PNG | 模拟器已验证 |
| 气巨雾距：模拟器 | 同落点 `land 20000 5` vs `land 3000 5`，整幅平均差 **17.14/255**、`>8` 像素 **51.65%** | 模拟器已验证（整幅；窗区归因以离线光栅为准） |
| 气巨下降四档 | 3 / 20 / 45 / 85 km 窗区亮度 119.4 / 119.6 / 163.3 / 208.3；`land 95000 5` 读到 `SURFACE-EXIT: 撤贴地所有权` | 模拟器已验证 |
| 气巨出舱 | 木星 / 海王星多轮 `egress` → `board` 0 崩溃；`landing status` 读 `DOCKED 判定=READY` | 模拟器已验证 |

**没验证的**：真机 GPU 档（全部）、光子环人眼宽度、气巨 3 km / 20 km 的人眼观感、
冰巨在 18–70 km 带的晚白化。

---

## 3. 未完成工作

| # | 工作 | 前置 | 落在哪 |
| --- | --- | --- | --- |
| 1 | 真机跑一遍黑洞 `HORIZON` 窗面 + 气巨 `PS_GAS_SEA_FOG_NEAR_GAIN` | 真机 | `docs/changes/` 两份报告的「未验证」行 |
| 2 | 让人眼判一次气巨 3 km / 20 km 的 A/B，确认 `NEAR_GAIN = 4.0` | 图片已在 `.tmp-shots/ggb-*.png` | 若判"太远/太快消失"，只改一个常量（Kotlin + 2 份 GLSL + 测试区间） |
| 3 | 冰巨云底 18.4 km 是否要单独增益 | 同上（需先有人眼判据） | `GasGiantDescent` |
| 4 | 黑洞出舱拒绝文案（现在是 `BLOCKED_TERRAIN` 的通用文案） | 无 | `egress.md` |
| 5 | `PlanetSurfaceLite` 在模拟器报 `NO_ENTRY` 的根因（所有 GPU 档取证都被它挡着） | 无 | 未建档；查清后按 `bug-knowledge-base` 立条目 |

---

## 4. 注意事项

### 4.1 取证坑（本轮亲手踩到的）

| 坑 | 症状 | 做法 |
| --- | --- | --- |
| `land` 只挪船、**不重建 Stage** | 长跑后截图管道冻结（KB C93）：改 3 km / 20 km，连拍两帧只差 **0.086/255**，改前那对帧甚至 MD5 相同 | 每个机位前先 `egress` → `board` 重建 Stage；判据是 burst 内均值会逐帧变化（重建后 104.24 → 101.07） |
| 窗面 `DETACHED_GLASS` | `porthole side` 读到 `显示=玻璃 Portal=未挂`，换高度截图逐字节相同 | 先 `room surfaces` → `porthole attach 1 front`，等到 `显示=星空 Portal=开` 再拍 |
| 起头没加 `--ez ...OPEN_STAGE` | `am start` 起的是 2D 首页，`send-command` 连不上（`基础连接已经关闭`） | `am start -n com.spacetraveler/.platform.LaunchActivity --ez com.spacetraveler.extra.OPEN_STAGE true` |
| 俯仰注入是**增量** | 同一条 `camera move` 连发两次 = 转两倍 | 每次先 `pico-cli capture camera reset` |

### 4.2 容易改错的地方

- **雾距的两个口径不能各写一份**：`GasGiantSeaSkin` 里只允许调 `descent.seaFogDistanceM`，
  `SEA_FOG_DISTANCE_M` 是基值别名（900 m），不要再在别处硬编码。
- **两份 GLSL 必须同改**：`PlanetSurface` 与 `PlanetSurfaceLite` 的 `psGasSea` 是同一段，
  漏一份 `GasGiantSeaSkinParityTest` 会炸（它的存在就是为了这个）。
- **`SEA_FOG_MAX` 是混合**上限、`seaFogDistanceM` 是**距离**；想让"看得更远"改后者，
  想"远处更接近云墙色"改前者。两者乱改会互相抵消。
- **黑洞的两条半径不能混**：`HORIZON` 用 `R_s`（停靠面），`ACCRETION_SHADOW` 用 `3 R_s`（远场外观）。
- **黑洞天空眼高钳在 `0.5 R_s`**：不钳会出现"往上升、天空反而收窄"。

### 4.3 不要做

- ❌ 用模拟器整幅差给"窗内到底变没变"下定论 —— 整幅含大量舱内静态像素；窗区读数以离线光栅为准
- ❌ 拿 `gas-20000.png` / `gas-3000.png` 那对帧当"改前基线"（MD5 相同，是冻结帧）
- ❌ 为气巨调 `NEAR_GAIN` 时只改 Kotlin（两份 GLSL 会静默不同步）
- ❌ 给黑洞视界地面加纹理 / 起伏（原则 2 红线：不许伪造观感）
- ❌ 顺手改气巨的**天空（云墙）**：22 km 以下它已完全不透明，改了没有观测价值

---

## 5. 索引校验

本轮改了 `.kt`（`GasGiantDescent` / `GasGiantSeaSkin` / 三个测试），已按
[`maintain-index.mdc`](../../.cursor/rules/maintain-index.mdc) 记账：
`docs/index/files.md` 补 6 行探针 + 2 处补词，重跑 `python tools/index/build_index.py`
后 `--check` **退出码 0**。无新增一级包。

> 遗留告警（不是本轮引入）：`flight/TierTargetKind.kt` 每次生成都报
> `没有抽到任何声明` —— 该文件只有 `internal fun` / 顶层常量，抽取器没覆盖到；不影响 `--check`。
