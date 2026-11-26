# BUG-0195：`FLOOR_RESET` 闸门日志原样打出 `%.2fm` 占位符，取证读不出来

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-25 |
| 最后更新 | 2026-11-25（模拟器复测通过：`min=5.00m start=5.00m end=5.00m floor=5.0m 模式=LANDING`） |
| 状态 | **已修复 · 模拟器已验证** |
| 复现次数 | 1（2026-11-25 复测 BUG-0194 时，日志判据读不出来） |
| 影响模块 | `tablet`（组合根的闸门日志）；只影响可观测性，不影响飞控 |
| 回归锁 | 无（日志文案内联在组合根，未抽纯函数）；复测判据见 §6 |
| 相关文档 | [BUG-0194](BUG-0194-takeoff-pinned-at-floor.md) §5（本条让它的证据不可读） |

## 1. 现象（关键词优先，写用户原话）

> **触发**：复测 BUG-0194 的起飞段时，`flow-check.ps1` 的「闸门拒绝」一栏打出
> `GATE name=FLOOR_RESET pass=false 天体=地球 min=%.2fm start=%.2fm end=%.2fm floor=%.1fm 模式=%s（起飞段未刷回）`

| 关键词 | 说明 |
| --- | --- |
| `min=%.2fm` / `模式=%s` | 日志里出现未替换的 Java 格式占位符 |
| `FLOOR_RESET` / `pass=false` / `（起飞段未刷回）` | 出问题的闸门名与尾注 |
| `%.2f` | 便于 grep 检索所有同类缺陷 |

**可观察的行为**：

- 起飞段每次触发 `GATE name=FLOOR_RESET pass=false`，`天体=` 后面的数值全是 `%.2fm` 原样字符串。
- 因此无法从日志判断"当时离地多少米、起点终点差多少、地板多少米"——而这正是 BUG-0194
  「停在板上抬头起飞不应刷回」那条不变式的唯一证据。

**不成立的行为**（排除误解）：

- 不是闸门判错：`pass=false` 与阶段、时机都正确，起飞确实没被刷回（离地 5 → 100 m 单调上升）。
- 不是 logcat 编码问题：同一行中文与 `天体=地球` 都正常，只有占位符没被替换。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器 `emulator-5554`（与设备无关，纯 format 调用问题） |
| 前置 | `FlightTrace.ENABLE_FLIGHT_TRACE=true`；停在飞行地板上方起飞（触发 `FLOOR_RESET` 闸门） |
| 步骤 | 1. `land 200000 2` 落到 200 m<br>2. `route start LAND\|地球\|0.0\|25.0` 走完降落<br>3. `landing takeoff`，起飞剖面把船抬向 100 m<br>4. `flow-check.ps1` 看「闸门拒绝」栏 |
| 触发概率 | 必现（只要该闸门被判定一次） |

## 3. 根因

**一句话**：Kotlin 里 `+` 的优先级高于成员调用 `.format(...)`，所以 `.format` 只作用在**第二段字符串字面量上**，
第一段（含全部 `%` 占位符）原样输出。

- 根因（路径：`app/src/main/java/com/spacetraveler/tablet/PortholeEditorHost.kt` 的 `FLOOR_RESET` 闸门分支）：

```kotlin
FlightTrace.gate("FLOOR_RESET", false) {
    "天体=$label min=%.2fm start=%.2fm end=%.2fm floor=%.1fm 模式=%s" +
        "（起飞段未刷回）"
            .format(
                Locale.US,
                sample.altitudeM,
                /* … */
            )
}
```

  实际等价于 `"<模板>" + ("（起飞段未刷回）".format(...))` —— 尾注被 format（它没有占位符，所以看起来没变），
  模板本身完全没进 `format`。

**为什么以前没发现**：这个闸门是 BUG-0194 修复时新加的，只在 JVM 单测里验证过判据函数
（`SurfaceContact.needsFloorReset`），没有任何测试或断言去看**日志文案**；第一次在模拟器上被判定，
才把这段文案打出来。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 把「模板 + 尾注」整体用括号括起来再 `.format(...)`，让两段拼接成一个模板 | `app/src/main/java/com/spacetraveler/tablet/PortholeEditorHost.kt` |

**不变式**：

> 任何 `GATE` / `FLOW` / `STATE` 行输出到 logcat 后，都不允许再出现 `%` 格式占位符；
> 出现即说明 `.format(...)` 的作用域被运算符优先级切断了。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 代码审读 | `("…%s…" + "…").format(...)` 与原写法等价性已确认；编译通过 | `未验证` |
| 模拟器（修复前） | 4 条 `FLOOR_RESET` 行全部是 `%.2fm` 原样 | `模拟器已验证`（现象） |
| 模拟器（修复后，2026-11-25 18:29，火星 5 m 起飞） | 两条闸门行完整替换：`GATE name=FLOOR_RESET pass=false 天体=火星 min=5.00m start=5.00m end=5.00m floor=5.0m 模式=LANDING（起飞段未刷回）`；同时 `TAKEOFF → FLIGHT_RESUME` 20.2 s 到 100.000 m | `模拟器已验证` |

**未验证的部分**（不许省略，没有就写"无"）：

- 真机：文案格式化与设备无关，按"无"处理。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest
```

人工 / 日志判据（模拟器）：

```powershell
# 起飞段之后
powershell -File tools\debug\flow-check.ps1 -Expect surface | Select-String -Pattern 'FLOOR_RESET'
```

- 输出里 `min=` / `start=` / `end=` 后面必须是**数字**，整行不许出现 `%`。
- `floor=` 必须是**当时模式的地板**（停靠/降落模式实测 `5.0m`，飞行模式 `100.0m`），`模式=` 必须是模式名（如 `LANDING`）而不是 `%s`。

## 7. 踩坑教训（本 bug 最值钱的部分）

1. **Kotlin 里 `+` 比 `.format` 先算**：多行模板拼接时，`.format(...)` 必须用括号包住整块模板，
   或者把尾注写进同一个字符串字面量（推荐后者，少一层括号）。
2. **日志文案没有任何测试保护**：判据函数有 18 个用例，文案却没人看。以后新增闸门日志，
   第一次跑到就要在 logcat 里确认数值是真的（`flow-check.ps1` 的闸门栏是最省事的检查点）。
3. **取证工具会把缺陷放大**：这条 bug 让 BUG-0194 的复测"看起来没有证据"，
   差点被误判成"修复没生效"。

**如果只能留一句**：日志模板的 `.format` 必须包住整个拼接，不能让 `+` 把它切断。

## 8. 复现历史（旧 bug 复现时追加；首次修复也记一行）

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-25 | 模拟器 | 起飞段触发 `FLOOR_RESET` 闸门 | —（首次） | — |

## 9. 未决 / 边界

- 组合根里其它 `.format(...)` 调用未做全量审计；若发现同类，按本记录追加「复现历史」而不是新开记录。

