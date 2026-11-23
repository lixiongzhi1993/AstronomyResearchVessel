# 修改报告：行星系超巡区间按所在行星系尺度定标

- 日期：2026-11-18
- 触发：用户建议（负责人原话见 §2.1）
- 影响面：需求 · 设计 · 代码（`flight` / `universe` / `navigation` / `tablet`）

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 需求 | 行星系超巡上限是常数 `200.1c` | 抵达行星系后按**该系直径**算出上限，直径横穿最长 10 分钟；虚空仍用 `200.1c` | 用户 2026-11-18 建议 |
| 2 | 设计 | "系内超巡有多快"只看档位表 | 档位表给**默认**区间，超巡这一档的区间由**场景**（当前所在系）决定 | 同上 |
| 3 | 设计 | 升档门槛 = 本档上限 × 97%（常量表） | 同一门槛，但"本档上限"取**当前生效区间** | 同上（不跟着改就升不出跃迁档，见 §2.4） |
| 4 | 代码 | — | 新增 `flight/SystemCruiseBand.kt`、`PlanetarySystem.outermostSemiMajorAxisAu` | — |
| 5 | 界面 | 档位阶梯 / 推力杆按常量表算"本档上限""行程 %" | 超巡那一行与行程百分比按当前生效区间算 | 否则界面说 200c、实飞 3c |

## 2. 每条变更的展开

### 2.1 需求

负责人 2026-11-18 原话：

> 行星系巡航的速度范围，根据当前所在行星系尺度动态调整（即抵达行星系时计算出巡航速度范围，
> 星系内直径飞行最长时间为 10 分钟计算），在虚空中巡航速度则使用当前默认范围。

### 2.2 原来的设计

`ThrottleTier.SUPERCRUISE.speedBandKmPerSecond()` 直接返回
`[0.001c, 200.1c]`（`ThrottleTier.SUPERCRUISE_MAX_KM_PER_SECOND`），全项目共用。
`docs/design/throttle-tiers-and-warp.md` §3.2 规则 3 明确写了"行星系超巡不套用规则 1、2"。

代价是**同一个数字在不同大小的系里含义完全不同**：

| 行星系 | 直径 | 200c 横穿用时 |
| --- | --- | --- |
| 太阳系（最外 阋神星 67.78 AU） | 135.56 AU | 5.6 分钟 |
| 黑洞测试系（最外 白矮星 2.0 AU） | 4.0 AU | **10 秒** |
| 小生成系（最外 0.5 AU 量级） | 1.0 AU | **2.5 秒** |

"观光"在这里被吃掉了：玩家还没来得及看清伴星在哪，就已经飞过它。

### 2.3 新的设计

```
v_max = 直径 ÷ 600 s
直径  = 2 × 最外侧绕转天体的轨道半长轴（行星与伴生致密天体取最大者）
下限  = 0.001c（不随系变化，需求原文要求超巡不能为 0）
夹紧  = [下限 × 10, 200.1c]
```

| 输入 | v_max | 横穿用时 |
| --- | --- | --- |
| 4.0 AU（黑洞测试系） | 9.97×10⁵ km/s（3.32c） | 600 s |
| 20.0 AU | 4.99×10⁶ km/s（16.6c） | 600 s |
| 135.56 AU（太阳系） | 3.38×10⁷ km/s（112.7c） | 600 s |
| ≥ 240.6 AU | 5.999×10⁷ km/s（200.1c） | ≤ 600 s（顶到产品红线） |
| 0.01 AU（极小系） | 3000 km/s（下限 × 10） | 兜底，不让对数杆退化成常数 |

三条边界为什么这么取：

- **直径取轨道直径，不取"脱离门槛"**（那个是最外侧轨道 × 4）：玩家真正会飞到的最远一颗
  天体在轨道上，轨道以外是空的。
- **必须连伴生天体一起算**：黑洞测试系没有行星，只看 `planets` 会得到 0。
- **上限不超过 `200.1c`**：将来出现更大的系也不改"最高速"这条产品红线；
  需要更快时应该改需求本身。

### 2.4 为什么升档门槛必须跟着改（不改就会卡死）

`TierController` 的升档条件是"速度 ≥ 本档上限 × 97%"。若区间缩到 3.32c 而门槛仍按
`200.1c × 97%` 算，玩家**永远**顶不上去 —— 推到杆顶也升不出跃迁档，整个跃迁/抵达流程死锁。

所以 `TierController.advance` 新增 `bandOf: (ThrottleTier) -> SpeedBand` 参数（默认仍读
常量表，保持既有单测语义），会话传 `inputState::bandOf`。
`SystemCruiseBandTest` 用两条相反断言把这条锁住：

- 传了定标区间 → 3.32c 也能升到 `JUMP_STELLAR`；
- 不传（静态表）→ 同一个速度升不上去。

### 2.5 接线方式（为什么是每帧同步）

`PortholeEditorHost.updateSupercruiseBand(cruiseSystem)` 在每帧推进里调用一次：

- **幂等**：会话内部比较区间后才写，没变化零成本；
- **不漏路径**：抵达有七八条入口（`handleWarpExit`、`arrival`、`planet`、`bh`、
  `nav lock` 后的落点…），逐条挂钩必然漏一条；
- **"虚空"的判据**是 `cruiseSystem == null || detachedSystemId == 本系`：
  飞出系之后 `cruiseSystem` **不清空**（还要用它算日距），只判 null 会让玩家带着
  112c 在虚空里飞。

超巡中区间变小（`bh` 这类调试直达最典型）时，会话把当前速度**夹到新区间上限**
（只夹上限、不清零），避免几秒钟的"越界飞行"直接撞上伴星。

### 2.6 影响

| 文件 | 改了什么 |
| --- | --- |
| `flight/SystemCruiseBand.kt` | 新增：定标公式、`spanAuOf` / `forSystem` / `forSpanAu` / `transitSeconds`、`DEFAULT` |
| `universe/PlanetarySystem.kt` | 新增派生属性 `outermostSemiMajorAxisAu`（行星 + 伴生天体取最大） |
| `flight/ThrottleTier.kt` | `forwardSpeedKmPerSecond` / `reverseSpeedKmPerSecond` / `longitudinalFraction` 增加可选 `band` 参数（默认常量表） |
| `flight/FlightControl.kt` | `FlightInputState` 持有超巡区间 + `setSupercruiseBand` / `supercruiseBand` / `bandOf`，`snapshot` 改读它 |
| `flight/TierController.kt` | `advance(...)` 新增 `bandOf` 参数，升档门槛读当前生效区间 |
| `flight/FlightSession.kt` | `setSupercruiseBand` / `supercruiseBand`；升档调用传 `bandOf`；超巡中夹速度上限 |
| `navigation/FlightTelemetry.kt` | 新增 `supercruiseBand` 字段（默认常量表） |
| `tablet/flight/FlightAppScreen.kt` | 档位阶梯"本档上限"与推力杆"行程 %"按生效区间算 |
| `tablet/PortholeEditorHost.kt` | `updateSupercruiseBand`（每帧同步 + 一行 `SYSTEM-CRUISE-BAND` 日志）；`status` 增加 `超巡=` 读数；遥测带区间 |

**没覆盖的**：`StarDustLengthTable` 仍按常量表的区间比算长度档（星尘长度由速度驱动，
小系里速度低就是短条，观感正确，不需要改）。`SpeedReading` 只做单位换算，与区间无关。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/design/throttle-tiers-and-warp.md` | §3.1 档位表：超巡上限改为"按所在系尺度定标"；§3.2 规则 3 补 2026-11-18 的公式、取值表与"升档门槛必须同源" |
| `docs/review/core-loop-audit-2026-11-18.md` | §5.4「系内中间速度档」从"未做"改为"已部分解决"，并写明剩余缺口 |
| `docs/index/files.md` | 新增 `SystemCruiseBand.kt` 与 `SystemCruiseBandTest.kt` 两行探针 |
| `docs/changes/README.md` | 本报告索引行 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| JVM `SystemCruiseBandTest`（14 例） | 10 分钟等式、太阳系 112.7c、黑洞系 3.32c、240 AU 顶到默认、极小系兜底、非法输入、`AU` 换算口径、杆位解释、升档门槛两向锁 —— 全绿 | JVM 已验证 |
| 全量单测 `:app:testDebugUnitTest` | 250 个测试类 / 0 失败 | JVM 已验证 |
| 模拟器：太阳系开局的 `status` | `超巡=300…33799146km/s`；日志 `系=Sol 直径=135.56AU … 直径用时=600s` | 模拟器已验证 |
| 模拟器：`bh` 直达 | `超巡=300…997319km/s`；日志 `系=BH-Test 直径=4.00AU … 600s` | 模拟器已验证 |
| 模拟器：飞出太阳系（`SYSTEM-DETACH`） | 回默认：`超巡=300…59988471km/s`（200.1c）；日志 `系=（虚空）` | 模拟器已验证 |
| 模拟器：满杆速度上限 | `face escape` + `lever 1` → `速度=33799144.0km/s`（≈ 本系上限），档位停在 `SUPERCRUISE` | 模拟器已验证 |
| 模拟器：定标后仍能升跃迁档 | 同一杆位下 `SUPERCRUISE → JUMP_INTERGALACTIC`（有目标），说明门槛跟着区间走了 | 模拟器已验证 |
| 模拟器：降落链未回归 | `planet 1 2` + `lever 1`：126 369 km → 42 220 → 20 032 → 7 953 → 1 413 km → 72.50° 退超巡 → `触地悬停 悬停=5.0m` → `已着陆` | 模拟器已验证 |
| 模拟器：平板界面 | `tablet flight` 出图（`.tmp-shots/review/scale-band-tablet.png`）；档位阶梯与行程百分比走 `telemetry.supercruiseBand` | 模拟器已验证（出图）· 逐字读数未核对 |
| 真机 | 未验证 | 未验证 |

## 5. 未决问题

1. **10 分钟这条预算是否合适**：目前只有太阳系与黑洞测试系两个实测点。
   等更多生成系跑过之后再判断要不要改成"按最外侧行星的观光时长"而不是"直径"。
2. **小系上限 3.32c 的手感**：黑洞测试系里从中心飞到 2 AU 的伴星约 5 分钟（满杆）。
   如果实际体感太慢，改的是 `DIAMETER_TRANSIT_SECONDS`（单点常量），不是公式。
3. **上限是否应该允许 > 200.1c**：目前夹死，理由是"最高速"是产品红线。
   若将来出现直径 > 240 AU 的真实系统，需要重新拍板。
