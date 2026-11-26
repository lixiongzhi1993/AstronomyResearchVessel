# 修改报告：全流程日志探针系统（跃迁 → 抵达 → 降落 → 起飞）

- 日期：2026-11-25
- 触发：负责人反馈「全流程实际上跑不通，存在很多 bug」，要求完善 log 系统、按模块增加探针，覆盖"场景渲染 / 模型生成 / 状态变更"
- 影响面：需求（取证能力）· 设计（新增 `docs/design/log-probe-system.md`）· 代码（`trace/`、`tablet/PortholeEditorHost.kt`、`debug/command/`、`tools/debug/`）

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 新增功能面 | `ST-TRACE` 只有按模块散开的 P01–P19 探针（跃迁相位、导航采样、航线事件…），没有"整条流程走到哪一段"的统一口径 | 新增 `FlowStage`（15 个稳定阶段令牌 + 顺序号）与 `FlowWatchdog`（10 段停留上限，超限写 `step=STALL`） | 负责人 2026-11-25 要求 |
| 2 | 通道 | 6 条（`WARP/SKY/GALAXY/TIER/NAV/ROUTE/LAND`） | 追加 `FLOW` / `STATE` / `GATE` / `RENDER` / `MODEL` 五条 | 同上：需要把"状态变更 / 过闸 / 画面 / 模型"分开 |
| 3 | 通道开关 | 只有总开关 `log on\|off` | 追加通道掩码 `log only flow,gate,render` / `log all` | 全开时 `NAV` 的 1 Hz 采样会淹掉流程行 |
| 4 | 探针覆盖 | 跃迁 / 抵达 / 降落 / 起飞各自有零散日志，但没有统一 step 令牌 | 全流程 15 段接 `FLOW`；T2/T3 接管、地板刷回、贴地四层装饰接 `GATE` / `RENDER`；地形分块流送接 `MODEL` | 同上 |
| 5 | 判据工具 | 无（人工翻 logcat、按时间戳对齐） | 新增 `tools/debug/flow-check.ps1`：输出阶段顺序 / 缺段 / 顺序回退 / 卡滞 / 闸门拒绝，并给退出码 | 让"修一轮 → 跑一趟 → 看有没有进展"可判定 |
| 6 | 回归锁 | 无 | 新增 `trace/FlowWatchdogTest.kt`（10 例）：漏报 / 多报 / 换段计时 / 令牌稳定 / 默认表齐全 | `bug-knowledge-base.mdc` §三：新逻辑要有能失败的锁 |

## 2. 展开

### 2.1 为什么用"阶段令牌"而不是句子

原来的日志靠中文正文判断进度（`跃迁退出窗口已打开`、`T3-GATE 退：地形未就绪`）。
一句文案改一次，脚本与人的旧判据就同时失效，而且没有人会立刻发现 —— 脚本不会报错，只会
**永远返回"没跑通"**。

新口径：`stage=` / `step=` 用英文大写稳定令牌，`detail` 用 `key=value`；
中文只留在同一行的尾部给人读。`FlowLineFormat` 是唯一拼装处，单测与脚本共用这一份格式。

### 2.2 为什么看门狗"只观察、不干预"

日志系统一旦参与判定（例如超时就取消降落），"开着日志"和"关着日志"就是两次不同的飞行，
取证结论立刻失真。所以 `FlowWatchdog` 只产出 `Stall` 数据类，由组合根写成一行日志；
不调用任何飞控方法、不取消任何流程。

### 2.3 为什么四段不设上限

`WARP_LOCK`（等玩家锁目标）、`WARP_TRANSIT`（低档跃迁合法可飞一小时）、`DOCKED`（等玩家起飞）、
`FLIGHT_RESUME`（终态）都是**合法的外部等待**。给它们设上限只会制造假警报，
并把真正该看的卡滞行埋掉。

### 2.4 画面探针为什么只记"边沿"

贴地带每帧都在决定天穹 / 云穹 / 云团 / 太阳盘画不画；逐帧写会把阶段行淹掉。
`noteRenderVisibility` 只在**可见性变化**时写一行，四个组件各自一个字段 ——
"窗外一片黑"与"云没画"是两条不同的根因，不能合并成一个签名。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`docs/design/log-probe-system.md`](../design/log-probe-system.md) | 新增：五通道、15 段令牌表、看门狗口径、探针清点、取证步骤、设计约束、验证状态 |
| [`docs/design/flight-trace.md`](../design/flight-trace.md) | §3.1 通道表补 5 条并改掉"没有按通道分别开关"；§3.2 补 4 个计数键；§4 加指向新文档的说明 |
| [`docs/index/modules.md`](../index/modules.md) | `trace` 模块行补 `FlowStage` / `FlowWatchdog`；功能链路新增「全流程日志探针」一行 |
| [`docs/index/files.md`](../index/files.md) | 新增 3 个文件行（`FlowStage.kt` / `FlowWatchdog.kt` / `FlowWatchdogTest.kt`） |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `gradlew :app:compileDebugKotlin` | 通过 | 已实测（JVM） |
| `gradlew :app:testDebugUnitTest` | 通过（全量） | 已实测（JVM） |
| `FlowWatchdogTest`（10 例） | 0 失败 | 已实测（JVM） |
| `flow-check.ps1` 样例（齐全 / 缺段+STALL） | 退出码 0 / 1 符合预期 | 已实测（JVM） |
| 模拟器实跑一趟 `FLOW` 链 | 未做 | 未验证 |
| 真机 | 未做 | 未验证 |

## 5. 没覆盖的 / 未决

- `RENDER` 只接了贴地带四层装饰与 T2/T3 接管；星空层、行星代理球、黑洞透镜的可见性边沿还没接。
- `MODEL` 只接了 T3 地形流送；星系天图烘焙、云穹顶 / 云团烘焙仍走旧产品日志。
- 看门狗上限是经验值，需要模拟器跑一趟后回填真实用时。
- 本轮**不含**任何 bug 修复：流程跑不通的根因要靠这套探针下一轮定位。
