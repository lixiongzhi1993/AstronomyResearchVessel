# BUG-0041：机头已正对大舷窗、前进中星尘仍几乎不可见

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-05 |
| 最后更新 | 2026-11-05 |
| 状态 | **已修复 · 待模拟器人眼** |
| 复现次数 | 1 |
| 影响模块 | `navigation`（`StarDustField` 走廊远端）· `universe`（窗半空间裁剪） |
| 回归锁 | `StarDustRealRoomForwardVisibilityTest` |
| 相关文档 | [BUG-0040](BUG-0040-star-dust-vanishes-on-forward-flight.md) · [star-dust-tuning.md](../design/star-dust-tuning.md) |

## 1. 现象（关键词优先，写用户原话）

> **用户原话**：「当前锚点模型已经正对大舷窗，星尘轨迹几乎不可见，与你前面描述当前项目没问题的结论不符合。我已经截图，检查星尘渲染问题」

| 关键词 | 说明 |
| --- | --- |
| 正对大窗无星尘, 机头对准仍看不见, 光条=0, 走廊 FAR, 窗外半空间 | 检索 / 日志 |
| `nav face window` · `机头·窗外=1.000` · 前进 150 km/s | 复现读数 |

**可观察的行为**：

- `nav face window` 后机头·窗外 = 1.000，亚光速满杆，大舷窗内几乎看不到拖尾（截图：静态星空为主）。
- JVM 用同一房间几何（锚点→玻璃 ≈ 3.81 m）积分 3 s：**光条数 = 0**（修前）。

**不成立的行为**：

- 不是 BUG-0040 的「只出世界球才重生」：走廊已存在，但远端不够远。
- 不是材质把亮度写成 0：静止规则未触发（有速度）。
- 不是「斜向大窗裁剪交集小」：本例机头已正对。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器（真实房间扫描：前墙在锚点外 ~3.8 m） |
| 前置 | 整墙风挡已装；`nav face window`；`tier sublight` + `lever 1` |
| 步骤 | 1. 正对大窗 2. 满速前进 3. 看大舷窗 |
| 触发概率 | 必现（窗距 ≳ 走廊 `FAR=3.8` 时） |

## 3. 根因

**一句话**：平移走廊相对**锚点**只伸到 3.8 m，而真实前墙玻璃常在 ~3.8 m 外；窗裁剪还要求粒子在玻璃外侧 `≥ NEAR(0.8 m)` → 有效粒子带为空。

- 根因 A（`StarDustField.isInsideDustVolume`）：走廊 `along ∈ [NEAR, FAR]`，`FAR` 写死 3.8 m。
- 根因 B（`buildWindowStreaks`）：`fromWindow · outward ≥ NEAR` 丢掉玻璃内侧一切粒子。
- 合取：锚点→玻璃 `d≈3.81` 时，要 `along ≥ d+NEAR≈4.61` 才过半空间，但 `FAR=3.8 < 4.61` ⇒ **0 条**。
- 单测 `StarDustForwardVisibilityTest` 用窗心 `z=-2.4`、锚点 0，掩盖了真实房间尺度。

**为什么以前没发现**：近窗几何单测全绿；BUG-0040 只锁「走廊存在」，不锁「走廊盖过玻璃」。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | `corridorFarForWindows`：远端 ≥ `d + 裁剪球心外偏 + 裁剪球半径` | `StarDustField.kt` |
| 2 | `StarDustRig.advance` 把算得的远端传入场；世界球半径随远端抬高 | `StarDustRig.kt` / `StarDustField.advance` |
| 3 | 实测房间尺度锁：正对前进光条 ≥ 40 | `StarDustRealRoomForwardVisibilityTest` |

**不变式**：

> 对任意吸附窗，当船头对齐该窗外法线且亚光速满速时，该窗 `bakeForWindow` 光条数 ≥ 40
> （走廊远端 ≥ 锚点到窗心沿船头距离 + 裁剪球心外偏 + 裁剪球半径）。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `StarDustRealRoomForwardVisibilityTest` + 既有 `StarDust*` | 通过 | `JVM 已验证` |
| 模拟器装包（2026-11-05 17:57） | `PORTHOLE-SPACE: 星尘层已装上 光条数=` 六扇窗 **160 / 160 / 40 / 40 / 40 / 40** —— 小窗不再只有个位数条数 | `模拟器已验证`（仅条数，非观感） |
| 模拟器人眼 / 飞起来看 | 待看 | `未验证` |

**未验证的部分**：

- 真机更大房间（窗距 > 6 m）是否仍够；视锥纵深 3.0 m 在超大舷窗前是否偏浅。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.navigation.StarDustRealRoomForwardVisibilityTest"
```

人工：`nav face window` → `lever 1` → 大舷窗应有连续迎面拖尾；日志 `光条数` 对窗#0（或最大窗）≥ 40。

## 7. 踩坑教训

1. **近窗单测 ≠ 真房间**：锁必须带「锚点在舱内、窗在墙上」的米级几何。
2. **走廊相对锚点、裁剪相对玻璃**：两个原点不一致时，写死 `FAR` 必然在某类房间失效。
3. **如果只能留一句**：走廊远端要盖住「窗外裁剪球」，不是盖住「旧局部盒的 3.8 m」。

## 7.1 结构性修复（2026-11-05，视锥裁剪后）

本缺陷的**成因已随结构消失**：走廊 / `FAR` / 裁剪球全部删除，粒子改为只在**各窗孔径视锥**
（玻璃外 `0.8–3.0 m`、眼→窗面四棱锥）里生存。深度从此**相对玻璃**度量，
不再有"锚点到玻璃的距离"与"走廊远端"两个原点需要对齐 —— 也就是第 2 条教训
试图规避的那个不变量，现在由数据结构保证。

- 锁改写：[`StarDustRealRoomForwardVisibilityTest`](../../app/src/test/java/com/spacetraveler/navigation/StarDustRealRoomForwardVisibilityTest.kt)
  三条：整墙窗 ≥ 预算−1 · 4.58 m 外的 0.5 m 舷窗拿到下限 40 · 每条头端都在视锥内。
- 判据升级：从「条数 ≥ 40」变成「条数 == 该窗预算」，因为视锥裁剪之后
  **烘出的条数就是玩家看到的条数**。
- 改因与推导见 [`docs/changes/2026-11-05-star-dust-aperture-frustum.md`](../../changes/2026-11-05-star-dust-aperture-frustum.md)。

> 注意：这是**结构性修复**，不是本缺陷第 2 次复现。复现次数仍记 1。

## 8. 复现历史

| # | 日期 | 环境 | 触发 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-05 | 模拟器 + JVM | 正对大窗满速前进 | BUG-0040 只锁近窗几何 | 新根因：FAR vs 窗距 |
