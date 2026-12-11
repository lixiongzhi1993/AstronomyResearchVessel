# BUG-0354：hud-3 速度在跃迁档打成一串 19 位裸数字（`6600000000000000000 km/s`），不换单位、没有档位前缀

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-12-10 |
| 最后更新 | 2026-12-10（首次记录，模拟器实测） |
| 状态 | **观察中 · 设计已覆盖、实现未接** |
| 复现次数 | 1（2026-12-10 模拟器：星系团 / 星系群跃迁途中读 `hud status`） |
| 影响模块 | `hud`（hud-3 组装）· `navigation`（`FlightTelemetry.speedReadout`）· `flight`（已有 `SpeedReading` 未被使用） |
| 回归锁 | 无 JVM 锁；判据 = `hud status` 的 hud-3 速度文本里**不得出现 4 位以上连续数字**，且必须带档位名 |
| 相关文档 | 设计 [`throttle-tiers-and-warp.md`](../design/throttle-tiers-and-warp.md) §3.4「显示」；已有实现 `flight/SpeedReading.kt`（`unit` 按档位 + `hudLine()`）；同一现象的调试口读数见 `status` 的 `速度=` |

## 1. 现象（关键词优先）

| 关键词 | 说明 |
| --- | --- |
| `速度=6600000000000000000 km/s` | hud-3 上真正写出来的那一行 |
| `速度=6613996748165611500.0km/s` | 调试口 `status` 的同一数值（不换单位、全精度） |
| `hud-3 · 载具状态 \| 载具=飞船 速度=… 距目标=23 百万 ly` | `hud status` 的一行式读数（面板实体上就是这个字符串） |

**可观察的行为**：

- `JUMP_GROUP` 跃迁途中 `hud status`：
  `[hud-3:展开 … 载具=飞船 速度=6600000000000000000 km/s 距目标=23 百万 ly 驾驶=手动驾驶中...]`
  ⇒ 19 位整数，单位恒为 `km/s`，没有档位名（`JUMP_GROUP`），也没有换算成 `kly/s`。
- 同一时刻 `status` 打 `速度=6613996748165611500.0km/s`，与 hud-3 是同一个量（6.61×10¹⁸ km/s ≈ 699 kly/s），
  说明不是"面板写错"，而是**速度文本的格式化只有 `km/s` 一条路**。

**更大范围**（2026-12-10 另一次跃迁爬档采样，见性能报告 §2.5）：19 位不是到 `JUMP_GROUP` 才出现，
一进跃迁档就已经是裸数字：

| 档位 | `status` 的 `速度=` | 位数 |
| --- | --- | --- |
| `SUPERCRUISE` | `537221.1` / `26246888.0` | 6–8 |
| `JUMP_STELLAR` | `3471360917504.0` → `763157002066067460.0` | **13 → 18** |
| `JUMP_SECTOR` 起 | `6613996748165611500.0` | **19** |

⇒ 缺陷从 `JUMP_STELLAR` 就开始，`hud-3` 在任何跃迁档都不可读。
（注：速度停在 699 kly/s 而档位继续爬是**设计允许**的越界档行为，见 `throttle-tiers-and-warp.md` §4.5.1，
与本 bug 无关。）

**不成立的行为**（排除误解）：

- **不是**数值算错：`6.61×10¹⁸ km/s ÷ 9.4607×10¹² km/ly = 699 kly/s`，落在 `JUMP_CLUSTER` 顶速
  （设计 §2 档位表 67.2–699 kly/s），量级自洽。
- **不是**没有正确实现：`flight/SpeedReading.kt` 已经有"按档位选单位 + 两位有效数字 + `hudLine()`
  带档位前缀"的完整实现，只是只被平板飞行页（`FlightAppScreen`）用了，**hud-3 没接**。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器 `emulator-5554`（debug 包） |
| 前置 | 进任一跃迁档（`tier` / 航线自动升档均可） |
| 步骤 | 1. 升到 `JUMP_GROUP` 或更高；2. `hud status`；3. 读 hud-3 那一行的 `速度=` |
| 触发概率 | 必现 |

## 3. 根因

设计已覆盖、实现偏离（A 类）：

- 设计 `throttle-tiers-and-warp.md` §3.4：
  「HUD 自动换单位（`km/s` → `c` → `ly/s` → `kly/s` → `Mly/s`），两位有效数字；
  档位名前缀始终显示，例如 `JUMP_STELLAR · 12 ly/s · 剩余 8.4 s`」。
- 实现路径：`tablet/PortholeEditorHost`（hud-3 组装）传
  `speedText = telemetry.speedReadout`（`navigation/FlightTelemetry`）：
  ```kotlin
  val speedReadout: String
      get() = "${formatTwoSignificantDigits(displaySpeedKmPerSecond)} km/s"
  ```
  ⇒ 单位写死 `km/s`，没有档位前缀。
- 现成的正确实现 `flight/SpeedReading.of(tier, kmPerSecond).hudLine()` 只被
  `tablet/flight/FlightAppScreen` 使用；`hud/HudSnapshot` 也在用 `speedReadout`。
- 次生问题：`formatTwoSignificantDigits` 在指数 ≥ 4 时走"取整到十/百/千…"的分支，
  输出是**完整整数串**（19 位），设计要的"字宽可预测"完全失效。

**为什么以前没发现**：低速段 `km/s` 本来就该用，`formatTwoSignificantDigits` 在
`10³` 以下看起来完全正常；只有进跃迁档才暴露，而 `hud-3` 在跃迁时通常被收起
（本次是 `hud status` 强制读出来的）。

## 4. 修复（**待拍板，未动手**）

两条路，都只动"显示"，不动模拟：

| # | 做法 | 代价 |
| --- | --- | --- |
| A | hud-3 改用 `SpeedReading.of(tier, displaySpeedKmPerSecond).hudLine()` | 与设计 §3.4 逐字一致；平板与 HUD 从此同一份格式化；需补 JVM 锁（`JUMP_GROUP` 下文本必须含 `kly/s`） |
| B | 只给 `speedReadout` 加单位阶梯、档位前缀留在 hud-3 组装里 | 改动小，但"单位阶梯"会有两份（`SpeedReading` 与本方法），迟早漂移 |

建议 A（按 `modular-decoupling`：格式化只留一处）。

**不变式**（修好后必须一直成立）：

> hud-3 的速度文本 = `SpeedReading.hudLine()`，且 `≤ 2` 位有效数字、单位由档位决定、
> 档位名始终在行首。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 模拟器读数 | 现象成立（19 位 + `km/s` + 无档位） | `模拟器已验证` |
| 修复 | 未实施 | `未验证` |

**未验证的部分**：真机上字宽是否真的把面板撑开（模拟器只有读数，看不到像素）。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.*SpeedReading*"
```

日志判据：进 `JUMP_GROUP` 后 `hud status` 的 hud-3 行必须形如
`速度=JUMP_GROUP · 67 kly/s`（数字位数 ≤ 4，单位 ∈ {`km/s`,`c`,`ly/s`,`kly/s`,`Mly/s`}）。

## 7. 踩坑教训

1. **"格式化"必须只有一个出口。** 平板页接了 `SpeedReading`，HUD 没接，于是同一份速度两种写法；
   判据写在设计里也没用，因为没人对着 `hud status` 读一遍。
2. **两位有效数字的实现在大数量级下会退化成整数串**，只测 42.0 km/s 是测不出来的。

**如果只能留一句**：改速度显示先查 `SpeedReading`，不要再写第二份单位阶梯。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-12-10 | 模拟器 `emulator-5554` | `JUMP_GROUP` 途中 `hud status` | —（首次） | — |

## 9. 未决 / 边界

- `status` 调试口是否也换成 `SpeedReading`（调试口更希望看全精度，可不改，但要另立判据）。
- `HudSnapshot`（另一处 HUD 组装）同样用了 `speedReadout`，修 A 时要一起看是否共用。
