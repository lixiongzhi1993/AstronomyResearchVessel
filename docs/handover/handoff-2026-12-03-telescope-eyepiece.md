# 交接：望远镜自适应目镜（跟随门槛口径 + 近裁剪面间隙）

- 日期：2026-12-03（本轮 = 同日第四轮，前三轮分别是"盘面贴孔口""点准星两级检索""像面随视线跟随 + 星点去糊"）
- 触发：用户真机复测反馈「如图所示，自适应目镜显示屏未实现，其他功能已经成功实现」
- 结论：根因不是公式，而是**门槛口径**与**近裁剪面**两处平台级假设；代码已改，JVM 全量绿，**真机未验**

## 1. 变更内容

### 1.1 跟随门槛改成按「头显中点」定（`telescope/TelescopeEyepiecePlane.kt`）

| 量 | 旧 | 新 | 依据 |
| --- | --- | --- | --- |
| `ENGAGE_LATERAL_M` | `0.018`（= 目镜孔半径） | `0.050` | 平台眼位是 `hmdPose.position`（两眼中点），单眼贴 36 mm 孔口时中点恒偏 `IPD/2 = 31–35 mm` ⇒ 旧门槛把唯一该跟随的姿势判成"头在孔外"，跟随分支一次没进 |
| `ENGAGE_LOWEST_EYE_Y_M` | 无 | `−0.158` | 门槛放宽到 50 mm 后，"站在目镜轴线下方的头"也落在侧向门槛内，必须补一条轴向拒绝 |

判定仍保持"先侧向、再轴向，两者都是拒绝条件"，值域与公式未变。

### 1.2 跟随间隙抬到近裁剪面之外（同文件 `EYE_GAP_M`）

`0.005 → 0.030 m`。像面是**几何面**（不是后期叠加 UI）：比平台近裁剪面还近会被整块切掉，
玩家看到的是"什么都没有"，与"根本没跟随"在头显里完全同形。本平台近裁剪面不可设、读不到
（深度精度反演给 `0.043–0.086` 与 `0.11–0.14 m` 两套不自洽值，KB `06-api-surface.md` §4.0.7）。
30 mm 在 106 mm 孔深里仍留 76 mm 跟随行程，盘张角 `2·atan(18/30) ≈ 61°`。

### 1.3 新增现场标定后门 `telescope gap <毫米>` 或 `off`

- `debug/command/DebugCommand.kt`：`TelescopeEyeGap(gapMm: Double?)`
- `debug/command/DebugCommandParser.kt`：只认 `off` 或一个数（夹 `1…100 mm`）
- `tablet/PortholeEditorHost.kt`：分发到 rig
- `telescope/adapter/TelescopeAssemblyRig.kt`：`forcedEyeGapM` + `debugForceEyeGap()` + `eyeGapM()`
- `telescope/adapter/TelescopeImageRig.kt`：`setEyeLocal(eyeLocal, gapM)` 带间隙参数，只写 `TransformComponent.Y`

真机近裁剪面只能逐档试，5/30/60/90 各看一眼就能定档，**不需要重新出包**。

### 1.4 测试

`app/src/test/java/com/spacetraveler/telescope/TelescopeEyepiecePlaneTest.kt`（8 → 12 分支）：
新增「单眼贴目镜时两眼中点横向偏 `IPD/2 = 31 / 35 mm` 仍然跟随」「站在目镜轴线下方不跟随」，
间隙类断言全部改为引用 `EYE_GAP_M`（不再硬编码 5 mm）。
`DebugCommandParserTest`：`telescope gap` 的合法 / 非法 / 夹取。

### 1.5 文档

| 文件 | 内容 |
| --- | --- |
| `docs/changes/2026-12-03-telescope-eyepiece-ipd-gate-and-near-plane-gap.md` | 新建修改报告（5 条变更 + 展开 + 验证 + 未决） |
| `docs/bugs/BUG-0245-eyepiece-image-not-visible.md` | 第 4 次复现：新增 §3.5（门槛口径）/ §3.6（近裁剪面）、修复表 8–11、不变式 5、复测清单加标定步骤 |
| `docs/bugs/README.md` | 症状表与索引表该行（次数 3→4、关键词、锁） |
| `docs/changes/README.md` | 本报告一行索引 |
| `docs/requirements/notes-2026-12-03.md` | 第四轮条目 + 未决 |
| `docs/requirements/index.md` | 望远镜那一行补「构图收口与自适应目镜（2026-12-03，四轮）」 |
| `docs/plans/2026-11-30-telescope-development-plan.md` | §5.10.1 的目镜画面行改成"位置是眼位的函数"，并写清 30 mm 的来处 |
| `docs/knowledge-base/pico-emulator/06-api-surface.md` | 新增 **§6.1.1**：`hmdPose.position` 是头显位姿、不是渲染眼（结构 `jar 反查已验证`，中点位置为推断 + 行为吻合），并列三条影响（门槛按中点 / 单测必须加 `IPD/2` 例 / 无逐眼 API） |
| `docs/knowledge-base/CHANGELOG.md` | 上面那条的一行记录 |
| `docs/index/files.md` / `modules.md` / `symbols.*` | 探针与符号重建，`--check` 通过 |

## 2. 开发总结

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `.\gradlew.bat :app:testDebugUnitTest` | **4904 例 0 失败**（含 `TelescopeEyepiecePlaneTest` 12 分支、`DebugCommandParserTest`） | 模拟器已验证（JVM） |
| `:app:assembleDebug` | `app-debug.apk` 98,620,977 B（2026-12-03 02:46） | 构建通过 |
| `telescope gap` 后门（本轮早段） | `telescope gap 50` / `off` 回执正确、`status` 的 `跟随间隙` 跟着变 | 模拟器已验证 |
| `telescope status` 的 `侧向=…mm / 跟随=是\|否` 读数 | 格式有单测覆盖（`读数包含静止位置与间隙` 断言 `静止` / `跟随间隙`）；**真机上没读到**：改完 `EYE_GAP_M` 重新装包后应用没进飞行会话，调试 HTTP 通道报"基础连接已经关闭" | 未验证 |
| **改完 `EYE_GAP_M = 30 mm` 之后的实机 / 模拟器跟随扫描** | **没跑**：`app-debug.apk` 重装后应用没有进入飞行会话，调试 HTTP 通道报"基础连接已经关闭"，`telescope status` 拿不到 | **未验证** |
| 截图取证 | 三张（`d60/d80/d02`）与 `e1/e2` **逐像素差 0**，方差 65.74 完全相同 ⇒ 空间层没在画，**不能当证据**；原因未定位 | 不可用 |
| 真机孔内观感 | 需用户戴头显复测 | **未验证** |
| 真机近裁剪面数值 | 需按 `telescope gap 30/60/90` 二分 | **未验证** |

## 3. 未完成工作

1. **真机复测（唯一剩余产品项）**：装 `app/build/outputs/apk/debug/app-debug.apk`，**单眼**贴目镜看孔内是否有星空画面；
   若仍是空筒，依次 `telescope gap 60` / `90`（不需要重新出包），把"开始可见的那一档"回报 ⇒ 改成 `EYE_GAP_M` 常量。
   前置：头显连着调试网络、包是 debug 变体（HTTP 8766 只在可调试包里开）。
2. **真机 `telescope status` 回读**：把 `目镜 … 像面y=…（… 跟随间隙…mm）眼位y=… 侧向=…mm 跟随=…` 这一整段贴回来。
   判读只有两种：`跟随=否` ⇒ 门槛又不对；`跟随=是` 仍空筒 ⇒ 间隙还在近裁剪面里侧。
3. **侧向门槛 50 mm 的副作用**：从侧面 5 cm 擦过且眼高正好落在筒内时，圆盘会短暂出现在眼前。
   真机确认是否看得出来，再决定要不要再加一条"眼杯前方 0.1 m"的距离门槛（当前**故意不加**，避免又多一条没实测的阈值）。
4. 模拟器截图通道本轮不可用（同帧去重、差 0 px），若要视觉回归要先查为什么空间层不出图
   （`tools/emulator/focus-window.ps1` 叫到前台无效，`shot.py` 仍拿同一帧）。

## 4. 注意事项

1. **眼位是"两眼中点"，不是渲染眼。** 平台事实已回写
   `docs/knowledge-base/pico-emulator/06-api-surface.md` §6.1.1，这里只留判据：
   凡是拿眼位做空间判定的阈值（孔半径、对视距离、遮挡），都要按"中点离孔轴有 `IPD/2`"重算一遍。
   单测只用 `(0, y, 0)` 合成眼位时，**结构上不可能覆盖真机姿势** ——
   必须显式加一例 `x = 0.031 / 0.035`。这是本轮 4 次复现里最贵的一条。
2. **"贴脸 N mm" 在几何面上不是设计参数，是平台参数。** 近裁剪面读不到时，任何小于它的距离都等于"没画"。
   先用可调后门（`telescope gap`）在目标设备上二分，再定常量；不要凭公式推。
3. **像面跟随只写 `TransformComponent.Y`**，不能在跟随路径上重建网格：
   `telescope status` 里 `上次重建` 一变就说明有人把重建接进来了（判据见 `BUG-0245` §6）。
4. `telescope eye` / `telescope gap` 都是**调试后门**，产品路径不得复用；`gap` 的合法区间是 `1…100 mm`。
5. 改 `EYE_GAP_M` 之后，`BUG-0245` §6 里那组眼距扫描的期望值要按 `眼位 − 间隙` 重算（判据是"每档都等于眼位减间隙，且不浅于筒底"），
   不要照抄旧的 `−4.0 / −7.0 / −57.0`。
6. 索引：本轮动过 `telescope/` 常量与注释、debug 指令、测试文件 ⇒ `python tools/index/build_index.py --check` 必须退出码 0
   （已跑，通过）。

## 5. 不要做

- ❌ 把 `ENGAGE_LATERAL_M` 调回 `0.018`（会让跟随在真机上又一次完全失效）
- ❌ 把 `EYE_GAP_M` 改小去"更像贴着脸"（先二分真机近裁剪面，再定值）
- ❌ 用模拟器截图证明"孔里有画面"：本轮三张同帧差 0，空间层没画，判据要换成 `telescope status` 读数 + 真机人眼
- ❌ 把 `telescope gap` 的调试值写进产品路径（`TelescopeAssemblyRig.eyeGapM()` 是唯一出口）
- ❌ 在没跑 `--check` 的情况下收尾（索引已建账）
