# 修改报告：气巨 / 冰巨的「下降过程」场景口径与「站在光谱海面上」出舱

- 日期：2026-11-30
- 触发：用户指示「检查当前项目需求和设计是否有对气态行星的登陆场景描述」；审计（`docs/plans/2026-11-22-gap-closure-plan.md` 的 `P2-B10` / 缺口 #36）确认只有"停在 5 m 看到什么"，没有"一路降下来看到什么"
- 影响面：需求 · 设计 · 代码（`atmosphere` / `surface` / `tablet`）
- 用户拍板：`descent_scene = a_cloud_entry_plus_depth`、`egress_policy = stand_on_sea`（2026-11-30 弹窗选择）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 需求补齐 | 「气巨贴地画面」只定义了流体层顶那一档；下降过程无口径 | 新增**高度 → 画面**四段表（云顶之上 / 云层里 / 云层之下 / 停靠），每段给可断言判据 | 用户 2026-11-30 指示 + 审计 `P2-B10` |
| 2 | 设计改法 | 任何高度都进 T2 曲壳带；天空是恒定不透明云墙 ⇒ 高度不改变画面 | **云顶（1 bar 层，木星 85 km / 冰巨 70 km）之上不进 T2**，交给 `PROXY` 条带球；云顶以下才进 T2 | 方案 A（进云白化 + 深度压暗） |
| 3 | 画面机制 | 无 | 三个眼高纯函数：`GasGiantDescent.whiteout`（云层内白化 0→1）、`depthGain`（越深越暗，层顶 0.75）、`blueGain`（越深越暖） | 同一方案；纯函数可 JVM 断言 |
| 4 | 出舱口径 | 气巨 / 冰巨**永远出不去**（T3 永不接管 ⇒ `BLOCKED_TERRAIN`） | **允许出舱，站在光谱海面上**：T2 接管 + 已停靠 + 眼高 ≤ 50 m 时发 `SurfaceHandover`；地表 Stage 用平坦伪高度场 + 光谱海色板 | 方案 B（`stand_on_sea`） |
| 5 | 出舱闸的判据 | `lastSurfaceHandover` 只由 T3 地形路径写 | 气巨 / 冰巨由 `publishGasGiantSeaHandover` 独立写；**非停靠或高于 50 m 一律撤回**（残留会让 45 km 也能出舱） | 原则 1（不许假状态） |

## 2. 每条变更的展开

### 2.1 高度 → 画面四段表（新增需求）

- **原来的设计**：`docs/design/landing-and-terrain.md` §10.3 只写"停在 5 m 时"的光谱海 + 云墙 + 贴身云团；
  审计实测木星 **45 km 与 3 km 两帧窗区平均差 2.5/255**，"下降"没有观感进度。
- **新的设计**（全部由 `atmosphere/GasGiantDescent` 回答，纯函数）：

| 段 | 眼高（相对流体层顶） | 窗外应看到 | 判据 |
| --- | --- | --- | --- |
| 云顶之上 | > 85 km（木星）/ > 70 km（冰巨） | `PROXY` 条带球（从外面看这颗星），**不进 T2** | 日志 `SURFACE-EXIT: 撤贴地所有权（气巨云顶之上 …）` 必须出现 |
| 云层里 | 22–85 km（冰巨 18–70 km） | 整扇窗朝"云白"白化，越高越白；`whiteout` 从云底 0 线性升到云顶 1 | 相邻两档窗区 `mean\|d\|` > 3/255 |
| 云层之下 | 0–22 km | 光谱海 + 云墙（现行口径），**越深越暗越暖** | 同上 |
| 停靠 | ≤ 5 m 且 `DOCKED` | 同"云层之下"；额外给出舱交接单 | `landing status` 读到 `阶段=DOCKED 判定=READY` |

- **为什么这样切**：云顶 = 1 bar 层是唯一有实测锚点的高程（Galileo 探针 1→10 bar 约 80–90 km）；
  云底 = 云顶下 1.7 个标高（木星 ≈ 22.3 km，正好落在"木星云层 95 / 58 / 22 km"的最低一层）。
  白化在云顶恰好 = 1，于是 `PROXY ⇄ T2` 的平台边界硬切两侧**都是白**，不需要第二条绘制路径。
- **影响**：
  - `atmosphere/GasGiantDescent.kt`（新增，纯函数 + 三区间枚举）
  - `atmosphere/GasGiantSeaSkin.kt`（`seaColorInto` / `skyColorInto` 末尾统一乘深度系数、朝云白白化）
  - `surface/GasGiantSurfacePainter.kt`（构造时算一次眼高，喂给 skin）
  - `tablet/PortholeEditorHost.kt`（`advanceSurfaceShellBand`：云顶之上 `dropSurfaceOwnership`）
- **GPU 侧（2026-11-30 复核后更正）**：两份着色器 `planetSurface.glsl` / `planetSurfaceLite.glsl`
  **已经有同一套下降剖面** —— `psGasDescent` 返回 `(亮度, 蓝通道, 白化)`、`psGasApplyDescent` 把它作用到
  `psGasSea` / `psGasSky` 两个出口；眼高不是端口，而是在片元里用 `eyeAltitudeM = eyeDistanceM − radiusM`
  推出来的。三个系数与白化色与 `GasGiantDescent` 逐项相同，由 `GasGiantSeaSkinParityTest` 锁住
  （36 个常量，2026-11-30 复核：测试通过）。本节初稿写的"GPU 没有端口、真机仍只有云墙"**是错的**，已更正。
- **没覆盖的**：① GPU 档**没有取证** —— 模拟器装包对 `PlanetSurfaceLite` 报 `NO_ENTRY`、
  `SURFACE-GPU: 材质不可用，窗面退回 CPU 光栅`，因此 §4 的 3/20/45/85 km 读数全部来自 CPU 路径，
  真机 GPU `未验证`（`gpu-dual-path.mdc` 的两版要求仍然成立）；② GLSL 常数按**气巨**烘焙
  （85 km / 36.9 km），冰巨（70 km / 30.4 km）在 18–70 km 带 GPU 会晚 ≈15 km 才白化，与 CPU 口径不一致；
  ③ 雷暴 / 闪电 / 云内散射剖面没做。

### 2.2 出舱：站在光谱海面上

- **原来的设计**：`docs/design/egress.md` §5 写"气巨流体层顶可站"，但实现多一道"T3 已接管"闸，
  而气巨层级上限是 `SHELL` ⇒ **实际恒 `BLOCKED_TERRAIN`**，文档自己也标了"待拍板"。
- **新的设计**：
  - 舱内每帧由 `publishGasGiantSeaHandover` 判：`T2 已接管` **且** `surfaceApproach.isDocked` **且**
    眼高 ≤ `GAS_SEA_EGRESS_MAX_ALTITUDE_M = 50 m` ⇒ 写 `SurfaceHandover`（半径 = 流体层顶 10 bar 半径，
    高度场 = `TerrainHeightField.flat`，锚点 = 本帧外法线）。
  - 任一条不成立 ⇒ **置 `null`**（不保留上一帧），否则爬回 45 km 后仍可出舱。
  - 地表 Stage：`GasGiantSeaFloor.isSeaFloor` 命中时用光谱海色板（与 T2 同一份
    `GasGiantSeaSkin.palette`）与云墙漫反射色当白天天空；`TerrainSurfaceRig` 走平坦分块，不做岩质位移。
- **为什么用平坦伪高度场**：光谱海本来就是平的（流体层顶），起伏由 `GasGiantSeaSkin` 的**着色**涟漪负责，
  不是几何 —— 玩家踩上去不会穿模，也不需要第二套网格生成器。
- **影响**：`tablet/PortholeEditorHost.kt`（交接单发布）、`surface/GasGiantSeaFloor.kt`、
  `tablet/surface/SurfaceBandAssembly.kt`、`docs/design/egress.md` §5。
- **没覆盖的**：出舱后的"海面行走"没有额外交互（没有水花、没有下沉），
  与岩质地表的行走完全同一条路径；真机未验证。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`docs/design/landing-and-terrain.md`](../design/landing-and-terrain.md) §10.3 | 补「下降过程四段表」+ 三个纯函数 + 实测读数；删掉"已知不足 ③ 下降过程没有场景口径" |
| [`docs/design/egress.md`](../design/egress.md) §5 | 气巨 / 冰巨出舱从"实际出不去（待拍板）"改成"允许，站光谱海面，≤ 50 m 且停靠" |
| [`docs/plans/2026-11-22-gap-closure-plan.md`](../plans/2026-11-22-gap-closure-plan.md) | `P2-B10` 由「未做 / 待拍板」改为「已做」+ 实测数字 + 剩余项（GPU 档未取证 / 冰巨常数） |
| [`docs/changes/README.md`](README.md) | 追加本报告一行 |

## 4. 验证

模拟器（PICO Emulator，产品包）：

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `land <h> 5` 四档（3 / 20 / 45 / 85 km）+ `shot.py --hide-panels`，窗区（左侧 5/8 幅）均色 | 3 km `(130,83,141)` 亮度 119 → 20 km `(129,83,148)` 119.6 → 45 km `(166,142,182)` 163.3 → 85 km `(203,203,216)` 208.3 | 模拟器已验证 |
| 相邻两档窗区逐像素平均差 | **3.01 / 43.72 / 44.97**（3→20 / 20→45 / 45→85），全部 > 3/255 | 模拟器已验证 |
| 3 km vs 45 km 窗区差 | **43.93**（审计基线是 2.5） | 模拟器已验证 |
| 云顶之上 `land 95000 5` | 日志 `SURFACE-EXIT: 撤贴地所有权（气巨云顶之上 天体=木星 眼高=95.0km 云顶=85.0km）`；整幅均值 53.37（回到"从外面看星球"） | 模拟器已验证 |
| 停靠 + 出舱 + 回舱（木星、海王星各一轮，多轮往返） | `landing status` = `DOCKED 判定=READY 离地=5.000m`；`egress` → 地表 Stage 出现光谱海面；`board` 干净返回；0 次 `closed TextureResource` 崩溃 | 模拟器已验证 |
| 舷窗侧位读数（探针） | `显示=星空 Portal=开 侧=房间` | 模拟器已验证 |

**记一条取证前提**（本轮踩到，已写进复测清单）：`porthole list` 读到 `墙=悬浮` 时窗面**只画玻璃**，
窗外画面恒为静态房间 ⇒ 换高度截图逐字节相同（本轮 45 km / 20 km / 3 km 四张图 MD5 一致）。
取证前必须先 `porthole list` 确认窗面贴在墙上（否则 `porthole attach <id> front` 再拍），
否则会把"没在画"误判成"画了但没变化"。

**未验证**：真机 GPU 档（着色器里同式，但装包 bundle 报 `NO_ENTRY`，实测读数全来自 CPU 路径）、
人眼观感、"云底以下 3→20 km 只有 3.01/255"是否够读（判据刚过线）、真机帧成本。

## 5. 未决问题

1. **GPU 档取证与冰巨常数**：下降剖面在 `.glsl` 里**已有**（`psGasDescent`，眼高由
   `eyeDistanceM − radiusM` 推出，常量由 `GasGiantSeaSkinParityTest` 锁住），缺的是两件事：
   ① 模拟器 / 真机在 GPU 档上跑一遍四档取证（当前装包 `PlanetSurfaceLite` 报 `NO_ENTRY`、
   窗面退回 CPU 光栅）；② 冰巨按 85 km / 36.9 km 的气巨常数烘焙，18–70 km 带会晚 ≈15 km 才白化 ——
   要修需给两份 GLSL 增加"云顶高程 / 标高"两个端口并重打 `spatialbundle`。
2. **3→20 km 段的可读性**：机制上只有 `depthGain`（0.77 → 0.85）在变，3.01/255 刚好过判据。
   若负责人要更强的"接近感"，需要新增一条云底以下的高度雾 —— 那属于新画面机制，不在本轮口径内。
3. **出舱后没有海面交互**：没有下沉、没有水花、没有涟漪随脚步 —— 与"站得住"这一条无关，属产品体验后续项。

## 6. 复测清单

```powershell
# 1) 先确认窗面贴在墙上（否则窗外恒为静态房间，截图逐字节相同）
send-command "porthole list"      # 墙=悬浮 时先 porthole attach 1 front
send-command "porthole side"      # 期望 显示=星空 Portal=开

# 2) 四档下降取证（同一个窗面、同一姿态）
foreach ($h in 3000,20000,45000,85000) {
  send-command "land $h 5"
  python tools/emulator/shot.py ".tmp-shots/p-$h.png" --burst 2 --hide-panels
}

# 3) 云顶之上：必须读到 SURFACE-EXIT
send-command "land 95000 5"
adb logcat -d | Select-String "气巨云顶之上"

# 4) 停靠 + 出舱 + 回舱
send-command "land 5 5"; send-command "landing start"
send-command "landing status"     # 期望 阶段=DOCKED 判定=READY 离地=5.000m
send-command "egress"; send-command "board"
```
