# 修改报告：`universe ↔ surface` 环再收口 + 角径公式收敛到唯一来源

- 日期：2026-12-05
- 触发：全项目架构审查 [`docs/review/code-review-2026-12-05.md`](../review/code-review-2026-12-05.md) 的
  **R9**（ADR-0025 回潮）与 **R12**（角径公式 5 份并行实现），连带 **R13**（无自动化架构检查）
- 影响面：设计（ADR-0025 的依赖方向）· 代码（`math` / `celestial` / `universe` / `surface` / `planet` 相关消费点）

---

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计修正 | ADR-0025 声明"已实施"，但 `universe → surface` 1 文件、`surface → universe` 6 文件又长回来了 | 两个方向的直边都是 **0**；共享量迁到 `math` / `celestial.photometry` / `celestial.appearance` | 审查 R9（§3.2 / §3.4） |
| 2 | 代码结构 | `fnv1a64` 定义在 `universe/PlanetarySystem.kt`，`surface` 为了拿它必须 import `universe` | 迁到 `math/Fnv1aHash.kt`（`math` 是 fan-out 0 的叶子层） | 审查 R9 |
| 3 | 代码结构 | `smoothstep` 有 9 份私有/重复实现，`surface` 与 `universe` 各持一份 | 收敛到 `math/Smoothstep.kt` 的 `Double` / `Float` 两个重载 | 审查 R9 / R12 |
| 4 | 代码结构 | `SUN_TEMPERATURE_K` 在 `universe/StellarModel`、`SUN_RADIUS_IN_AU` 在 `universe/PlanetModel` | 唯一常量源 `celestial.photometry.StellarConstants`；`universe` 侧保留同名 `const val` 别名（值引用，不复制字面量） | 审查 R9 |
| 5 | 代码结构 | `SunAngularSize` 在 `universe`，`surface` 用同一份角径必须反向 import | 迁到 `celestial.photometry.SunAngularSize`；`surface` / `universe` 都向下依赖 | 审查 R9 / R12 |
| 6 | 代码结构 | `CloudField` / `CloudDeck`（云的透过率与云层几何，纯标量数学）在 `surface`，`universe/BodyImpostorTexture` 反向 import | 迁到 `celestial.appearance`（与"天体外观"同层），两个包都向下依赖 | 审查 R9 |
| 7 | 设计修正 | 角径有 5 份并行实现，`math/AngularSize` 自称"唯一算法"却没被其余 4 处调用 | `math/AngularSize` 为**唯一公式源**；`SunAngularSize.halfAngleDegreesOfRatio` 与 `CelestialDepthCompression.halfAngleRadOf` 都改为薄委托 | 审查 R12（§5.5） |
| 8 | 工程护栏 | 无自动化分层检查，ADR-0008 / ADR-0025 靠人工 grep | 新增 `LayeringContractTest`：6 条方向断言（含 1 条反向断言） | 审查 R13（部分） |

---

## 2. 每条变更的展开

### 2.1 R9：`universe ↔ surface` 为什么又长回来了，这次怎么切

- **原来的设计**：[`ADR-0025`](../architecture/ADR-0025-planet-data-owner.md) §2.2 写明
  `surface → planet`、`universe → planet`，两个包谁都**不得** import 对方。
- **回潮的形态**（2026-12-05 审查实测）：
  - `universe/BodyImpostorTexture.kt` → `surface.CloudField` / `surface.CloudDeck`（1 文件）；
  - `surface` → `universe` 6 文件，全部是"跨域共享量"：`fnv1a64`、`smoothstep`、
    `SunAngularSize`、`PlanetModel.SUN_RADIUS_IN_AU`。
- **根本原因不是有人故意违反**：ADR 只写了"两个包不许互引"，没写"**它们共用的量该放哪**"。
  于是每次有人要在 `surface` 里算云的透过率 / 太阳角径，唯一的现成实现就在 `universe` 里，
  顺手 import 一下最省事 —— 这类回潮会一直发生。
- **新的设计（依赖方向，只允许向下）**：

  ```text
  tablet / content / porthole / surface / universe / ...   ← 组合根与领域
                          ↓
  celestial（appearance / photometry / noise / ...）        ← 天体外观与测光
                          ↓
  planet                                                    ← 行星描述数据
                          ↓
  math（fan-out 0：不 import 任何 com.spacetraveler.*）      ← 纯数学算法
  ```

  具体归属：

  | 被搬走的量 | 新位置 | 为什么放这里 |
  | --- | --- | --- |
  | `fnv1a64` | `math/Fnv1aHash.kt` | 纯 64 位整数函数，与天体无关；任何包都可能要用种子哈希 |
  | `smoothstep` | `math/Smoothstep.kt` | 纯插值；`Double` / `Float` 两版口径统一（退化区间行为一致） |
  | `SunAngularSize` | `celestial/photometry/SunAngularSize.kt` | 角径是"测光"量，与 `celestial` 同层；`surface` 与 `universe` 都向下依赖 |
  | `CloudField` / `CloudDeck` | `celestial/appearance/` | 云的透过率 / 云层几何是"天体外观"配方，不是地表世界本身 |
  | `SUN_TEMPERATURE_K` / `SUN_RADIUS_IN_AU` | `celestial/photometry/StellarConstants.kt` | 太阳参考常量；`universe` 的 `StellarModel` / `PlanetModel` 只留**别名**指向它，绝不复制字面量 |

- **为什么不让 `surface` 自己再写一份**：那正是 R12 的形态（5 份角径公式各有微妙差异，
  改一处其余四处不跟）。共享量必须只有一个定义点。
- **影响**：`universe` 与 `surface` 的 `import` 直边归零；`celestial → universe` 也归零，
  `celestial` 与 `atmosphere` **退出** 21 包强连通分量（见 §4）。
- **没覆盖的**：`surface` 仍有 12 条出边（`porthole` / `egress` / `tablet` / `portal` …），
  分量本身仍是 19 包；那些属于 R1 / R2 / R5 / R6（组合根与 God-object 拆分），不在本报告范围。

### 2.2 R12：角径公式收敛到 `math.AngularSize`

- **原来的设计**：`math/AngularSize.kt` 注释自称"天体角径的唯一算法"，但实际上：
  1. `universe/SunAngularSize.halfAngleDegreesOfRatio` 用 `atan`；
  2. `universe/SunAngularSize.halfAngleDegrees` 用 `atan`；
  3. `universe/CelestialDepthCompression.halfAngleRadOf` 用 `atan`（BUG-0282 的同一类问题）；
  4. `math/AngularSize.degreesOf` 用 `asin`；
  5. `surface` 侧的近似几何各写一份。

  `atan(r/d)` 的上限是 **45°**，而贴地时太阳角径接近 **90°** —— 第 1–3 份在天体表面是错的。
- **新的设计**：`asin(ratio.coerceAtMost(1.0))` 为唯一公式，`math/AngularSize` 提供三个入口：

  | 入口 | 输入 | 输出 | 用途 |
  | --- | --- | --- | --- |
  | `radiansOf(distance, radius)` | 米 / 米（`Double`） | 弧度 | 天体渲染与深度压缩共用 |
  | `radiansOfRatio(radiusOverDistance)` | 无量纲比 | 弧度 | 已知比例时少一次除法 |
  | `degreesOfRatio(radiusOverDistance)` | 无量纲比 | 度 | 面版 / HUD 读数、`SunAngularSize` |

  `SunAngularSize.halfAngleDegreesOfRatio` 与 `CelestialDepthCompression.halfAngleRadOf`
  改成**一行委托**，不再持有自己的三角公式；`surface` 侧同样只调 `AngularSize`。
- **为什么是 `asin` 而不是 `atan`**：`sin θ = r/d` 是球体切线角的严格定义，θ 可到 90°；
  `atan θ = r/d` 只在 r ≪ d 时近似成立，贴地直接失真（BUG-0282 已单独立项）。
- **精度**：`asin(0.00465047)` = `0.00465049…` rad，与 `HALF_ANGLE_AT_ONE_AU_DEG`
  （0.26644°）的差在 `1e-4°` 以内；`Double` 计算保证 30 AU 处不丢有效位。
- **影响**：所有角径调用点行为**不变或更准**（只有原 `atan` 的 3 处在大角径下变大，
  这正是修复目标）；`SunAngularSize` 的包名变了（`universe` → `celestial.photometry`）。
- **没覆盖的**：`surface` 里"大气折射 / 地平线压扁"这类**有意偏离几何角径**的修正不在收敛范围，
  它们不是同一公式的副本，而是另一个物理效应。

### 2.3 R13（部分）：`LayeringContractTest`

- **为什么现在就要**：光靠 ADR 文本拦不住回潮（两个月内回潮一次）。护栏必须是**会失败的测试**，
  而不是文档里的一句话。
- **怎么做**：只读源码文本（`src/main/java/com/spacetraveler/<pkg>`），不碰 Android SDK，
  因此是普通 JVM 单测，`testDebugUnitTest` 每次编译都会跑。
- **断言**（6 条）：

  | 测试 | 断言 |
  | --- | --- |
  | `universe 不得 import surface` | `universe/**` 无 `import com.spacetraveler.surface.` |
  | `surface 不得 import universe` | `surface/**` 无 `import com.spacetraveler.universe.` |
  | `celestial 不得 import universe 或 surface` | `celestial/**` 两条都无 |
  | `planet 不得 import celestial universe surface` | `planet/**` 三条都无 |
  | `math 是叶子层不得 import 任何项目包` | `math/**` 无 `import com.spacetraveler.` |
  | `universe 仍可以向下依赖 celestial`（反向断言） | `universe/**` **至少有一条** `celestial` import |
- **为什么最后一条是"至少一条"而不是"禁止"**：护栏容易写成"禁止一切跨包"，那样会把合法的
  向下依赖也锁死，逼人绕路。最后一条同时还是个**探针**：它变空集就说明"共享量又搬回 `universe`"，
  与前五条一起看能立刻定位是哪个方向坏了。
- **没覆盖的**：`surface → porthole → surface` 这类"两个领域包互认"的环，以及 `platform` 被当
  utils 用的倒置（R6 / R7），都还没锁。本测试只覆盖 ADR-0008 / ADR-0025 已拍板的 5 个方向。

---

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`docs/architecture/ADR-0025-planet-data-owner.md`](../architecture/ADR-0025-planet-data-owner.md) | 追加 §7「2026-12-05 复核与再收口」：R9 回潮取证、共享量新归属表、SCC 变化、`celestial ↔ universe` 这一对已断 |
| [`docs/review/code-review-2026-12-05.md`](../review/code-review-2026-12-05.md) | R9 / R12 标记为已修复，R13 标记为部分完成（只覆盖 5 个方向），并写入实测证据 |
| [`docs/changes/README.md`](README.md) | 新增本报告的一行索引 |
| `docs/index/files.md` / `modules.md` | 维护索引：新增 `math/Fnv1aHash.kt`、`math/Smoothstep.kt`、`celestial/photometry/StellarConstants.kt`、`celestial/appearance/CloudField.kt`、`celestial/appearance/CloudDeck.kt`、`celestial/photometry/SunAngularSize.kt`、`app/src/test/.../architecture/LayeringContractTest.kt` |

---

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `rg "^import com\.spacetraveler\.surface\." app/src/main/java/com/spacetraveler/universe` | **0 条** | 静态 |
| `rg "^import com\.spacetraveler\.universe\." app/src/main/java/com/spacetraveler/surface` | **0 条** | 静态 |
| `rg "^import com\.spacetraveler\.universe\." app/src/main/java/com/spacetraveler/celestial` | **0 条** | 静态 |
| 强连通分量重算（口径同审查 §1，排除 `debug / tablet`） | 21 包 → **19 包**；`celestial`、`atmosphere` 退出；`settings ↔ starmap` 仍是独立 2 包 | 静态 |
| `LayeringContractTest` | 6 例全绿 | JVM |
| `AngularSizeTest` | 7 例全绿（含 90° 上限、NaN 退化、`SunAngularSize` / `CelestialDepthCompression` 一致性） | JVM |
| `.\gradlew.bat :app:testDebugUnitTest` | **572 套件 / 5 423 例 / 0 失败** | JVM |
| `.\gradlew.bat :app:assembleDebug` + 模拟器安装启动 | 101 826 243 字节包，冷启无崩溃 | 模拟器已验证 |
| 模拟器实机路径 | `status` → `land 100 0`（水星表面）→ `land 300 2`（地球表面）→ `sun phase 45` → `planet 80 2`（地球轨道）：天空 / 地面网格 / 光照正常，无回归 | 模拟器已验证 |
| 真机 | 未跑 | 未验证 |

> 角径这一项只有 JVM 与"没崩、没画错"的模拟器证据；**画面角径是否与实际张角一致**需要像素标定
> （KB C93 那类 A/B），本轮未做。

---

## 5. 未决问题

1. **`universe` 仍依赖 13 个包**（`autopilot` / `blackhole` / `compact` / `galaxy` / `horizon` /
   `skin` / `star` / `trace` / `warp` …）。其中 `universe → warp → universe`、`universe → star →
   surface → universe` 仍然撑着同一个 SCC —— 要切需要"跃迁目标表归谁"这类业务归属决策，
   不是纯搬家（ADR-0025 §5.1 已记同一条）。
2. **`surface` 12 条出边**（`porthole` / `egress` / `tablet` / `portal` / `lighting` / `locomotion` …）
   属于 R2 "21 包一个分量"的主干，留给 R1 / R2 / R5 / R6 那一批。
3. **`smoothstep` 还有 3 处未收敛**：`starmap/immersive`、`universe/Starfield`、`surface/TerrainSurfaceRig`
   各有一份**签名不同**的局部实现（一个带 `inverse`、一个用 `Float` 的 `step` 语义）。
   强行合并会改变行为，需要逐个核对后再迁，本轮不动。
4. **`celestial.appearance` 与 `celestial.photometry` 的边界**：云（`CloudField`）放在 `appearance`
   是按"外观配方"归类，但它其实是**大气透过率**的物理量；如果将来 `atmosphere` 包长大，
   可能再搬一次。现在搬的理由是"`universe` 必须能向下拿到云的贴图透过率"。
