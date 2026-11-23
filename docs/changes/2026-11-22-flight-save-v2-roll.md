# 修改报告：飞行存档升到 v2（补上船体上方向 / 滚转）

- 日期：2026-11-22
- 触发：模拟器全流程自查发现（[BUG-0173](../bugs/BUG-0173-flight-save-drops-roll.md)）；用户同日拍板「v2 增加 up 向量，重启逐位还原姿态」
- 影响面：设计（持久化格式）· 代码（`flight` / `tablet` / 测试）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 数据格式 | `FlightSave` v1：地址 + 全局位置 + 系内船位 + `heading` + `frameForward` + 锁定 | v2：**新增 `upDirection`（船体 +Y，Stage 天球）**，编码为 `ux/uy/uz` | 重启前后翻滚差 56.56°（BUG-0173） |
| 2 | 兼容策略 | 版本不符一律整体拒绝 | 仍拒绝未知版本；**v1 存档可读**，`upDirection` 置零向量，恢复侧退回旧口径 | 不能让升级丢掉玩家上一次的位置 |
| 3 | 恢复路径 | `FlightQuat.facing(heading)`（默认世界竖直） | `FlightQuat.facing(heading, upDirection)`；v1 零向量时退回 `Vec3.UP` | 同上 |
| 4 | 日志 | 存档摘要只有船头 | 摘要增打 `上=(x, y, z)`，写盘 / 恢复日志都能直接核对 | 判据要能指到一行日志 |

## 2. 每条变更的展开

### 2.1 存档从 v1 升到 v2

- **原来的设计**：[`FlightSave.kt`](../../app/src/main/java/com/spacetraveler/flight/FlightSave.kt) 的字段表写的是
  「`heading` 船头方向：不存会让画面朝向变了」，恢复路径
  [`applyRestoredFlightScene`](../../app/src/main/java/com/spacetraveler/tablet/PortholeEditorHost.kt) 注释明确写着
  「只用方向，滚转不可恢复（存档不存滚转）」。计划文档 A7-③ 也记为 `FlightSave v1`。
- **新的设计**：
  - 新增字段 `upDirection: Vec3`（船体 +Y 在 Stage 天球里的方向，单位向量）。
  - `FlightSaveCodec.VERSION = 2`，文本增 `ux/uy/uz`；`LEGACY_VERSION_WITHOUT_UP = 1` 是唯一允许读取的旧版本。
  - 解码：v1 → `upDirection = Vec3.ZERO`（显式"没记录"标记）；v2 → 三个键缺一即判损坏。
  - 恢复：`upDirection.lengthSquared() > MINIMUM_DIRECTION_LENGTH_SQUARED` 时用它作
    `FlightQuat.facing` 的第二参数，否则用 `Vec3.UP`（旧行为）。
  - 为什么用"上方向"而不是欧拉滚转角：`facing(forward, up)` 只依赖两个正交方向，
    没有"参考地平线"这种会随天体 / 姿态变化的中间量；滚转角在船头接近 ±Y 时还不唯一。
- **为什么改**：BUG-0173 实测同一份存档重启后
  `翻滚 -146.35° → -89.79°`（差 56.56°），`target angle` 船体系方位 / 俯仰同步变化；
  位置、船头、锁定都逐位一致 ⇒ 缺的正是第 3 个姿态自由度。
- **影响**：
  - 持久化格式（v1 文件仍可读，读后下一次写盘自动升成 v2）。
  - `FlightSave` 的构造点（编解码 / 组合根写盘 / 测试）必须传新字段。
  - 文档：缺陷记录、计划 A7 行、本报告。
- **没覆盖的**：不改 `FlightSaveStore`（存的是不透明文本）；不改"待补锁"分支；
  不校验 `heading` 与 `upDirection` 的正交性（`facing` 会投影，坏档退化为最近可表达姿态）。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`docs/bugs/BUG-0173-flight-save-drops-roll.md`](../bugs/BUG-0173-flight-save-drops-roll.md) | 新建：现象 / 根因 / 修复 / 验证 / 复测清单 / 教训 |
| [`docs/bugs/README.md`](../bugs/README.md) | 症状表 + 索引表各加一行（BUG-0173，次数 1，已修复） |
| [`docs/plans/2026-11-22-gap-closure-plan.md`](../plans/2026-11-22-gap-closure-plan.md) | A7 状态的存档口径补一句「2026-11-22 晚升 v2，见本报告」 |
| [`docs/changes/README.md`](README.md) | 加本报告索引行 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `FlightSaveCodecTest` | 12 例全绿：v2 逐字段往返、v1 兼容（up=零向量）、v1 缺 `ux/uy/uz` 不影响其它字段、用船头+上方向重建姿态点积 > 0.99999 | `JVM 已验证` |
| 全量单测 | 2987 例 / 0 失败 / 1 skipped | `JVM 已验证` |
| 模拟器 v2 往返 | `land 150 2 23 220` → `FLIGHT-SAVE: 已写盘 … 上=(-0.592, 0.391, -0.705)`；XML `v=2 … ux/uy/uz`；`force-stop` + 冷启 → `SAVE: 已恢复 … 上=(…)`；`surface where` 翻滚 **−146.35°**（与重启前相同）、`target angle 月球` 船体系 `−127.99° / 3.77°`（相同） | `模拟器已验证` |
| 模拟器 v1 兼容 | 手工写回 v1 XML（删 `ux/uy/uz`）→ `SAVE: 找到存档 … 上=(0.000, 0.000, 0.000)`、`已恢复`，`离地 150 m / 船头一致`，翻滚 −89.79°（旧口径） | `模拟器已验证` |
| 真机 | 未做（无设备） | `未验证` |

## 5. 未决问题

- **真机**一轮未做；`FlightSave` 的读写都是纯 Kotlin，预期无差异，但按纪律记 `未验证`。
- **"待补锁"分支**（存档锁定在星表未就绪时）两次重启都没触发，仍是未实测路径。
- **落地姿态本身仍然任意**：`land` 的默认姿态是 BUG-0154 / BUG-0160 / BUG-0161 记过的任意值。
  本报告只保证"重启前后逐位一致"，不解决"落地时该不该摆平"。
- 存档非正交输入（`heading` 与 `upDirection` 不垂直）不做拒绝，留给出现坏档时再定。
