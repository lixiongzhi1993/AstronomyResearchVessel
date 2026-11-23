# 修改报告：跨带体固系统一 + 极区判据合并

- 日期：2026-11-22
- 触发：自查（`docs/review/module-gap-audit-2026-11-22.md` §3.1 / 缺口 #10 与「极区退化三套阈值」）
- 影响面：需求（无） · 设计（体固系判定从"按天体"改为"按档位"；极区参考轴退化判据统一） · 代码（`math` / `navigation` / `surface` / `porthole`）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计修正 | T0 圆面 / T1 球面代理"要不要把方向换算到天体固定系"按 `useEarthSkin` 判定：只有真实地球皮肤换算，其余天体用天球系 | 判定只按档位：T0/T1 **必须**换算（`SurfaceBandBodyFrame.bodyFrameFor`），T2/T3/T4 恒等；签名里没有天体身份 / 皮肤参数 | 审查 §3.1；JVM 实测程序化天体四档方向点积 **−1.0** |
| 2 | 设计修正 | 气巨 / 冰巨的 T1 条带纬度直接读天球 `y`（`buildBandedShell` 没有换系入口） | `buildBandedShell` / `bandedShellColorAt` 增加 `skinFrame`，方向与光源一起换算 | 同上（与 T2 条带同源） |
| 3 | 设计修正 | 极区"换参考轴"有三套阈值：`SurfaceGeo` 0.9995（1.8°）/ `PhaseBasis` 0.97（14.1°）/ `SkyToBodyFrame` 叉积长度平方 `< 0.5`（45°）；`CloudField` 另抄了一份 0.97 | 唯一真值 `PoleGuard.PARALLEL_DOT = 0.9995`（`cos 1.81°`）+ `isParallel` / `firstUsableAxis`；四处全部调用它。`SurfaceGeo.POLE_GUARD_DOT` / `SurfaceFrame.POLE_GUARD_DOT` 降级为别名 | 审查 §3.1；JVM 实测 76.5° 两处东向夹角 **126.2°** |
| 4 | 可观察性 | 球面代理建网格日志只有 `真实皮肤=false`，看不出"这一档用哪个系" | 日志加 `体固系=已换算(到站船头键)` | 缺口 #10 的接线证据要求 |
| 5 | 测试 | 无跨带一致性用例 | `SurfaceBandBodyFrameConsistencyTest` 3 例（四档同向 / 判定只看档 / 极区东向一套答案）；`PhaseBasisTest` 的近极点样例改到 1° | 计划 P1-A6 ① |

## 2. 每条变更的展开

### 2.1 体固系判定从「按天体」改为「按档位」

- **原来的设计**（审查 §3.1 原文）：

  > 体固系分叉：T0 体固 / T1 非地球天球 / T2 非地球天球 / T3 体固；判定挂在 `useEarthSkin` 上

  代码：`porthole/PortholeSpace.kt:3573`（`skinFrame = if (useEarthSkin) skyToBodyFrameOf() else null`）
  与 `:4125`（`val bodyFrame = if (useEarthSkin) skyToBodyFrameOf() else null`）。

- **新的设计**：新增 `surface/SurfaceBandBodyFrame.kt`：

  ```kotlin
  fun bodyFrameFor(band: SurfaceBand, skyToBodyFrame: SkyToBodyFrame): SkyToBodyFrame? =
      when (band) {
          SurfaceBand.T0_IMPOSTOR, SurfaceBand.T1_SPHERE_PROXY -> skyToBodyFrame
          SurfaceBand.T2_SHELL_BAND, SurfaceBand.T3_TERRAIN, SurfaceBand.T4_TOUCHDOWN -> null
      }
  ```

  `null` 的含义是"该档几何已经建在天体固定系里，**不要**再换算一次"。
  判定与"是不是地球""有没有真实皮肤"彻底无关；生产代码用 `?: error(...)` 兜住判定被改坏的情况。

- **为什么改**：同一颗行星跨带必须画同一片地表（第一性原理 §三「同一片地表」）。
  到站船头 `(0,0,-1)` 时天球系与天体固定系差 `(x,y,z) → (−x,y,−z)`（经度 180°），
  改前的程序化天体在 T0/T1 与 T2/T3 上正好对跖（JVM 实测点积 −1.0）。

- **影响**：
  - 视觉：程序化行星在 T0（1.2°–12°）/ T1（12°–60°）上的地貌位置**会变**——变成与 T2/T3 同位置的
    那一片。这是修正，不是回归；跨带交界不再换脸。
  - 气巨 / 冰巨：T1 条带的方向与 T2 一致（此前在非默认到站船头下会歪）。
  - 地球：不受影响（它本来就走映射）。
  - 缓存键：球面代理的 `frameKey` 现在恒非空（相当于对所有天体都带体固系键），缓存条目按到站船头区分。

- **没覆盖的**：
  - T0 的**impostor**（θ < 1.2°，`BodyImpostorTexture` 的 GENERIC 槽）本来就没有地貌（径向渐变），
    不参与"同一片地表"，本次不动。
  - 天体自转轴模型仍不存在（`SkyToBodyFrame` 的 `up` 是黄道法线、`+Z` 是到站船头）；
    换真自转轴时换基，不改本判定。

### 2.2 极区参考轴判据合并到 `PoleGuard`

- **原来的设计**：三套（外加云场抄的一份）

  | 位置 | 改前阈值 | 等价角度 | 判据写法 |
  | --- | --- | --- | --- |
  | `navigation/SurfaceGeography.kt` `enuOf` | 0.9995 | 1.81° | `|dot| < 0.9995` 才算可用 |
  | `math/PhaseBasis.kt` `phaseBasisOf` | 0.97 | 14.1° | `|dot| > 0.97` 就换轴 |
  | `math/SkyToBodyFrame.kt` `right` | 叉积长度平方 `< 0.5` | 45° | 叉积长度判据 |
  | `surface/CloudField.kt` `proxyDensity` | 0.97 | 14.1° | 手抄一份 |

- **新的设计**：`math/PoleGuard.kt`

  ```kotlin
  const val PARALLEL_DOT: Double = 0.9995   // cos 1.81°
  fun isParallel(direction, referenceAxis): Boolean   // |dot| >= PARALLEL_DOT
  fun firstUsableAxis(direction, candidates): DoubleVec3
  ```

  四处全部调用它；比较方向也统一成"达到阈值即不可用"（改前 `SurfaceGeo` 用 `<`、`PhaseBasis` 用 `>`，
  在恰好等于阈值时两头给出不同答案）。

- **为什么是 0.9995 而不是 0.97**：叉积长度 `√(1 − dot²)`；0.97 会在距极点 14° 就把整片极区切到
  备用参考轴，而经纬度读数不能跟着改（经度会在高纬不连续）。0.9995 时叉积长度仍有 0.032，
  双精度归一化完全稳定。原则 1（经纬度是定义好的坐标）> 原则 2（纹理朝向）。

- **影响**：
  - 纬度 75.9°–88.2° 的圆面 UV / 云场切向基改为真东 ⇒ 极区纹理朝向与地形锚点一致。
  - 76°–88° 的圆面观感与改前不同（设计取舍，需人眼确认没有拉花）。
  - `SkyToBodyFrame` 的"到站船头接近 +Y"兜底区从 45° 缩到 1.8°：到站船头在 1.8°–45° 之间时
    基不再切备用轴（叉积长度 0.03–0.7，数值稳定）。

- **没覆盖的**：`SkyToBodyFrame.right` 在恰好与 `+Y` 平行时仍然有一段**离散**换轴（任何换轴都必然离散）；
  该区域里"上"本身无定义，不在本次范围内。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/bugs/BUG-0171-cross-band-body-frame-fork.md` | 新建：现象 / 根因 A–C / 修复 / 红灯数字 / 复测清单 |
| `docs/bugs/README.md` | 症状表与索引表各加一行 |
| `docs/plans/2026-11-22-gap-closure-plan.md` | P1-A6 状态改为「已完成（JVM + 模拟器出画对照）」；缺口 #10 行更新 |
| `docs/changes/README.md` | 索引加一行 |
| `docs/index/` | 新增 `PoleGuard.kt` / `SurfaceBandBodyFrame.kt` / `SurfaceBandBodyFrameConsistencyTest.kt` 的探针 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| JVM（改前红灯） | 四档同向用例：程序化天体 T0 vs T2/T3 点积 **−1.0**；极区用例：76.5° 两处东向夹角 **126.2°** | `未验证`（缺陷证据） |
| JVM（改后） | 3 例新增全绿；全量 2934 例 / 0 失败 / 1 跳过（BUG-0143 既有跳过） | `未验证`（纯函数） |
| 模拟器（2026-11-22，`emulator-5554`，阋神星） | `planet 20` 圆面正常出画（非黑非白）；`planet 70` 出现 `SURFACE-BAND: 进入曲壳带` + `T2-接管门: 接管`，曲壳正常出画；无异常日志 | `模拟器已验证`（两档出画） |
| 模拟器 A/B（同日补做，阋神星 20°，同一船位 / 同一经纬度 0°/180°） | 圆面（`SKY_DISC_PLANETS_ENABLED=true`）vs 球面代理（临时改 `false` 重装）：高通花纹相关 **+0.82**，绕心转 180° 后 **≈0.00**；代理日志 `体固系=已换算(0/0/-8)` 证明降级路径真的走了新映射。工具 `tools/emulator/ab_cross_band.py` 退出码 0 | `模拟器已验证` |
| 模拟器（T2 锚点，同日） | `planet 65` → `SURFACE-BAND: 进入曲壳带 半角=65.00°` + `T2-接管门: 接管`；曲壳照常出画（同一经纬度） | `模拟器已验证`（曲壳未参与像素 A/B，见 §5） |

## 5. 未决问题

1. 极区观感（76°–88°）需要模拟器人眼确认；若出现纹理拉花，优先调**圆面 UV 的取样方式**，
   **不要**把 `PoleGuard` 改回 0.97（那会重新引入经纬度两套答案）。
2. T4 目前与 T3 共用体固系；将来若 T4 有独立渲染路径，必须重新回答"它的方向在哪个系"。
3. T1 球面代理的可见性：本轮靠**临时关掉编译期开关** `SKY_DISC_PLANETS_ENABLED` 重装拍 A/B（已改回 `true`）。
   若以后要频繁验 T1，建议加运行期调试指令（例：`surface disc off`）省掉构建回合；本轮未加。
4. 曲壳 / 地形块（T2/T3）没有参与像素级 A/B：与圆面 / 代理的视场尺度差一个量级。
   它们的"同一片"由 JVM 方向点积锁（≥ 0.9999）保证，模拟器只验证"照常接管、照常出画"。
