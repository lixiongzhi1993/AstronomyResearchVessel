# 修改报告：地表 Stage 接入太阳平行光（数据同源、可 A/B）

- 日期：2026-11-24
- 触发：自查（`egress.md` §2.3 留下的欠账：出舱后抬头看见机腹，PBR 材质在**没有方向光**的地表
  Stage 里只剩 `5–17/255`）＋ 负责人"继续处理后续开发工作"
- 影响面：设计（`egress.md` §2.3 / §8、`surface-world.md` §2 / §8 / §9）· 代码
  （`surface` / `egress` / `tablet` / `debug` / `content`）· 知识库（`pico-emulator/06-api-surface.md`）

---

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 新增机制 | 地表 Stage **没有场景光**；飞船 PBR 只剩自发光/常量项 | 每帧写一盏 `DirectionalLightComponent`，方向 = 交接的恒星方向在该落点的 ENU 投影 | `egress.md` §2.3 欠账；KB C45（物理单位 lx） |
| 2 | 数据契约 | `SurfaceHandover` 只带 `sunDirectionBody` / `skyToStage`（够画天空盘，不够算光照） | 追加 `starTemperatureK` / `starLuminositySolar` / `starDistanceAu` | 同一颗太阳必须同时决定"盘在哪"和"光多强"（I2 的延伸） |
| 3 | 新增纯函数 | 无 | `surface/SurfaceSunLight.kt`：色温 → 线性 RGB、1 AU 2000 lx → 实际距离、仰角晨昏截止 | 见 §2.2；可 JVM 单测，不依赖 SDK |
| 4 | 调试通道 | `surface world` 只有 `fog` / `terrain` / `sky` / `ship` 四层 | 新增 `sun`（别名 `sunlight` / `light` / `太阳` / `阳光` / `平行光`），状态行追加 `光=on/off` | 需要 A/B 取证 |
| 5 | Bug 修复 | `starDistanceAu` 取 `geometry.distanceAu`（相机→行星心，`4.26e-5 AU`） | 取 `live.distanceToStarAu()`（船→中心恒星，`1.00004 AU`） | 前者会把强度算小 5 亿倍 |
| 6 | Bug 修复 | `sun phase` 用放置时的天顶（默认 `(0,0,−1)`，旧赤道落点） | 优先用 T3 实际地形锚点方向 `terrainSunZenithBody` | 直读存档进地表时 `sun phase 45` 变成 `−48.9°`（夜间） |
| 7 | 结论修正 | "机腹暗 = 地表没有方向光" | 机腹暗 = 机腹朝下 + 缺**环境光**；方向光只解决受光面 | A/B 实测：受光面 +12.6，机腹 10.5 不变 |

---

## 2. 每条变更的展开

### 2.1 方向光进地表 Stage

- **原来的设计**：`surface-world.md` §3 的世界根只列了地形 / 天空 / 飞船 / 光柱，
  没有任何光源；`egress.md` §2.3 把机腹暗记为"地表还没有方向光的欠账"。
- **新的设计**：

```
交接（舱内，已经在算的同一个太阳）
  sunDirectionBody : 天体固连系里的"指向恒星"单位向量
  starTemperatureK / starLuminositySolar / starDistanceAu
        │
        ▼
SurfaceSunLightModel.enuDirectionOf(...)   ← 投影到落点 ENU（东/北/天）
SurfaceSunLightModel.stageDirectionOf(...) ← ENU → Stage（look.enuToStage，不随船转动）
SurfaceSunLightModel.of(...)               ← 色温→RGB、1 AU=2000 lx、仰角晨昏截止
        │
        ▼
SystemLightRig.apply(...)  → DirectionalLightComponent（复用舱内那套节流写入）
```

- 光的朝向由**地形锚点**决定，不是由玩家/船头决定：转身不会让太阳跟着转。
- 仰角 `sin(el) < −0.10`（约 `−5.7°`）以下强度归零，`−0.10 → +0.05` 之间平滑衰减，
  避免"太阳已经落山、船还亮着"。
- 强度基准 `2000 lx @ 1 AU`（KB C45：0–1 量级在这个引擎里等于不可见），按 `1/d²` 缩放，
  色温走近似黑体 → 线性 RGB 并归一化到最大通道 1，再由 `intensity` 承担亮度。
- 每帧只在方向或强度变化超过阈值时写组件（`SystemLightRig` 原有节流），不逐帧重建实体。

### 2.2 为什么单独提一个纯函数模块

`SurfaceSunLight.kt` 只有数学：ENU 投影、`FlightQuat.rotate`、色温、距离衰减、晨昏曲线。
没有任何 `com.pico.spatial.*` import。这样：

- JVM 单测能锁住"1 AU / 5800 K ⇒ 约 2000 lx、色≈(1, 0.94, 0.91)"这类口径（13 条用例）；
- 将来换渲染路径（IBL、着色器内日光）时，改的是消费者，不是这份数学。

### 2.3 调试层 `surface world sun`

`surface world sun off` → 只关平行光，天空盘、地形、飞船其它部分不动。用途是 A/B 取证：

```
shot.py --diff sunlight-on.png sunlight-off.png
  天空顶部  0.00
  地形      0.00   ← 地形走自己的着色器，本来就不吃场景光
  船身受光面 +12.63 (左) / +15.03 (右)，单像素最大 +201
```

结论：光**确实**只作用在 PBR 船体上，且方向与太阳盘一致；地形不受影响是**期望行为**。

### 2.4 两个 bug 修复

**（a）距离取错对象**：`starDistanceAu` 一开始取 `geometry.distanceAu`，那是"相机到行星球心"
≈ `4.26e-5 AU`；`1/d²` 会把它放大成天文数字再被 clamp，颜色与强度都不对。
改成 `live.distanceToStarAu()`（船到中心恒星）。这条在 `SURFACE-WORLD: 太阳平行光` 日志里
一眼可见（`强度=1999.9` vs 之前不可能达到的值）。

**（b）`sun phase` 的天顶来源**：`landingSunZenithBody` 只在**调试摆位**（`land`）时写入，
直接读存档进地表（`docked` 恢复）时仍是默认 `(0,0,−1)`（旧赤道落点）。于是 `sun phase 45`
把太阳压到 `−48.9°`（夜间），平行光被晨昏曲线关掉，看起来像"方向光没生效"。
修法：`advanceTerrainBand` 里把 `terrainSunZenithBody = anchorDirection` 记下来，
`SurfaceSunPhase.zenithOf(t3AnchorBody, placementZenithBody)` **优先 T3 锚点**，放置值只作兜底。
日志复核：`仰角=45.0° 可见=true`。

### 2.5 结论修正（重要，别再看旧结论）

旧结论"机腹暗是因为地表没有方向光"**只对了一半**。A/B 实测：

| 区域 | 关灯 | 开灯（太阳 45°） | 解释 |
| --- | --- | --- | --- |
| 船身受光面（外侧壳板） | 区域均值 ~59 | +12.6 | 方向光生效 |
| **机腹**（朝下） | 10.5 | **10.5** | 法线朝下，方向光无贡献 |
| 地形 | — | 0 差 | 不吃场景光（预期） |

机腹需要的是**环境光 / 天空半球 + 地面反弹**（引擎侧是 `StageEnvironmentLightingComponent`，
要环境贴图）。这被登记为 D6d-8，**不**用提高太阳强度的方式掩盖。

---

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/design/egress.md` §2.3 | 欠账段改成"已补方向光 + 机腹仍暗的真实原因（缺环境光）"，附 A/B 数字 |
| `docs/design/egress.md` §8 验收 | "机腹没有方向光是黑的" → 受光面已验证 / 环境光欠账 |
| `docs/design/surface-world.md` §8 | 新增 D6d-7（✅ 方向光）、D6d-8（环境光/IBL，下一轮） |
| `docs/design/surface-world.md` §9 | 新增两条：机腹仍暗的原因；地形不吃场景光的后果（昼夜必须改地形着色器） |
| `docs/knowledge-base/pico-emulator/06-api-surface.md` | 追加"地表 Stage 场景光"实测：`DirectionalLightComponent` 生效、`StageEnvironmentLightingComponent` 是环境光唯一通道 |
| `docs/requirements/index.md` | 出舱条目里"地表方向光 未做"改为已实现 |

---

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `:app:testDebugUnitTest`（`SurfaceSunLightTest` 13 条 / `SurfaceSunPhaseTest` 新增 / `DebugCommandSurfaceWorldParseTest`） | 全部通过 | 模拟器已验证（JVM） |
| 模拟器 `surface world sun on/off` + `shot.py --diff` | 受光面 +12.6 / 最大单像素 +201；地形与天空 0.00 | 模拟器已验证 |
| 日志 `SURFACE-WORLD: 太阳平行光 方向=(−0.595, 0.707, −0.382) 强度=1999.9 色=(1.00,0.94,0.91) 可见=true 仰角=45.0°` | 与天空盘方位一致 | 模拟器已验证 |
| 真机 | 未跑 | 未验证 |

---

## 5. 没覆盖的

- **环境光 / IBL**：机腹、背光面、夜侧仍是常数暗。这是 D6d-8，需要环境贴图（程序化生成天空
  → cubemap 的通道还没打通），不是"再加一盏灯"。
- **夜间口径**：晨昏曲线只在 `−5.7°…+2.9°` 之间过渡；太阳完全落下后的"月光/星光下地表"
  还没有亮度来源，船会全黑。属于 D6d-8 的一部分。
- **阴影**：平行光没有 shadow map，飞船不在地形上投影。优先级低于环境光。
- **多光源**（双星系统）：当前只取 `system.center`。多星要改成"按照度排序取前 N 盏"，
  等双星配方落地再做。

## 6. 未决问题

1. 地形着色器自己算的日照与场景平行光**不是同一套参数**（前者在地形里，后者从交接来）。
   将来若要做"地形与船同一束光"，应把 `SurfaceSunLight` 的方向作为地形着色器的输入，
   而不是让两边各算一次 —— 记在这里，别忘。
2. 环境贴图怎么来（程序化天空离屏渲染 vs 预烘焙小球谐波）需要先实测模拟器能不能读回
   cubemap，属 `research-before-decide` 的范围。
