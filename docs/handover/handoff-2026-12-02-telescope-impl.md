# 交接 2026-12-02（天文望远镜：S1–S6 全链路落地）

- 本轮性质：**自主实施 + 模拟器实测 + 索引结账**。有 Kotlin 代码、有单测、有模拟器运行、有文档。
- 上一轮的交接（只有文档与资产，零代码）是同日的 [`handoff-2026-12-02-telescope.md`](handoff-2026-12-02-telescope.md) ——
  **两轮互不重叠，不要把本轮的未完成工作追加进那一份**。
- 唯一规格来源：
  - 施工图：[`docs/plans/2026-11-30-telescope-development-plan.md`](../plans/2026-11-30-telescope-development-plan.md)
    （§2 资产 / §2.6 拼装 / §5.1–§5.8 光学与放大 / **§5.8 锁定** / §5.9 握屏 / §6 数据流 / §8 接线树 / §9 测试）
  - 握屏交互：[`docs/changes/2026-12-02-telescope-screen-grip-interaction.md`](../changes/2026-12-02-telescope-screen-grip-interaction.md)
  - 本轮设计变更：[`docs/changes/2026-12-02-telescope-lock-and-crosshair.md`](../changes/2026-12-02-telescope-lock-and-crosshair.md)
  - 资产事实：[`app/src/main/assets/telescope/SOURCE.md`](../../app/src/main/assets/telescope/SOURCE.md)

---

## 1. 变更内容（本轮真正改过的东西）

### 1.1 新增（全部是新文件，不碰既有模块内部）

| # | 路径 | 是什么 |
| --- | --- | --- |
| 1 | `telescope/TelescopeAim.kt` | 指向状态机：方位 / 俯仰 / 视场档、死区、软限位、`ENGAGE_RADIUS_M = 0.35` |
| 2 | `telescope/TelescopeApertureGeometry.kt` | 球冠窗口几何（`a = atan(r/d)`、`R = d/cos a`、`s = R − d`），给定该看多远 |
| 3 | `telescope/TelescopeInstallPlacement.kt` | 整机落位（离窗距离、朝向、避开舷窗出口） |
| 4 | `telescope/TelescopeMountScale.kt` | `s = (眼高 − 0.10)/1.600` 整机缩放，一个 `s` 原子驱动四个量 |
| 5 | `telescope/TelescopeObservation.kt` | 观测读数（倍率、极限星等截顶、衍射极限、`(id, recipeVersion)`） |
| 6 | `telescope/TelescopePointing.kt` | `θ`（画面）/ `φ`（模型）/ `Δ`（累积）三级指向与缓动对齐 |
| 7 | `telescope/TelescopeReach.kt` | 目镜 / 控制屏是否在手可及范围内 |
| 8 | `telescope/TelescopeScreenGrab.kt` | 握屏反解 `(qA, qW)` + 限位（连杆锥 20° / 腕 30°）+ 退化分支 |
| 9 | `telescope/TelescopeSkySampler.kt` | 合成视野求值：`sample(θ, F, …) → TelescopeFrame`（投影 / 角径放大 / 艾里斑 / 填点） |
| 10 | `telescope/TelescopeSystemMarkers.kt` | 本系天体在像面上的标记（id ↔ 位置） |
| 11 | `telescope/TelescopeLock.kt` | **S6** 十字准星锁定：星体优先 → 结构单级锥，准星锥 `F/2` 夹 0.02°–8° |
| 12 | `telescope/adapter/TelescopeAssemblyRig.kt` | 装配根：`ψ`→`YawJoint`、`φ`→`PitchJoint`、θ 回算天球方向、调试注入 |
| 13 | `telescope/adapter/TelescopeImageRig.kt` | 像面盘（0.10 m 盘 / 0.20 m 眼距），按帧重建网格 + 读数 |
| 14 | `telescope/adapter/TelescopeInstallationRig.kt` | 六份 GLB 的加载与实例化 |
| 15 | `telescope/adapter/TelescopeMountRig.kt` | 四个关节写变换 + 俯仰限位 |
| 16 | `telescope/adapter/TelescopeScreenRig.kt` | 握屏接线：手位姿 → 反解 → 两个球关节 |
| 17 | `app/src/test/.../telescope/`（11 份） | 上表 1–11 的纯函数单测，共 4782 例全量中的一部分 |

### 1.2 修改

| # | 路径 | 改了什么 | 为什么 |
| --- | --- | --- | --- |
| 1 | `flight/FlightSession.kt` | 新增 `acquireStructuralTarget(heading, coneHalfAngle)`（只读转发 `targeting.acquireWithin`） | 望远镜只读目标表，目标表唯一由驾驶会话持有（解耦：单一写者） |
| 2 | `warp/WarpTargeting.kt` | 新增 `acquireWithin`（单级锥、**不兜底**） | `acquire` 带 60° 兜底，实测 3° 档锁到 **59.05°** 外的天鹅座 X-1 |
| 3 | `tablet/PortholeEditorHost.kt` | `advanceTelescopeView`：握屏 → 瞄准 → 指向 → 求值 → 上屏；目镜前 `consumeTriggerClick()` → `lockTelescopeTarget()`；四个调试指令处理 | 组合根唯一的装配处 |
| 4 | `debug/command/DebugCommand.kt` / `DebugCommandParser.kt` | `telescope move <x> <y> <z>` / `reset` / `lock` / `aim body <下标>` + `help` 补 9 行 | 模拟器无握持事件（KB C37），没有注入就验不到"屏幕跟手" |
| 5 | `docs/index/files.md` / `modules.md` / `symbols.*` | 16 个新文件行 + `telescope` 模块行 + 第 2 节链路 | 索引纪律；`--check` 已通过 |
| 6 | `docs/plans/…telescope-development-plan.md` | §7 S6 标"已落地"；§7 S4 标"只落合成求值" | 施工图必须反映现状 |
| 7 | `docs/changes/2026-12-02-telescope-lock-and-crosshair.md` | 新增修改报告（含 §2.6 像面载体口径） | 设计变更留痕 |
| 8 | `docs/changes/README.md` / `docs/requirements/index.md` / `docs/plans/README.md` | 三处状态行同步到"S1–S6 已接线" | 索引必须反映现状 |

### 1.3 追加（2026-12-02 下午）：舷窗半径翻倍

用户反馈「舷窗看起来太小」，要求半径扩大 1 倍左右。设计变更报告：
[`docs/changes/2026-12-02-telescope-porthole-diameter-doubled.md`](../changes/2026-12-02-telescope-porthole-diameter-doubled.md)。

| # | 路径 | 改了什么 |
| --- | --- | --- |
| 1 | `telescope/TelescopeInstallPlacement.kt` | `POINTING_HALF_ANGLE_DEGREES` 25 → **46**；解球冠时显式传专用上限 |
| 2 | `telescope/TelescopeApertureGeometry.kt` | 新增 `TELESCOPE_RIM_RADIUS_LIMIT_M = 1.10`（编辑器图元上限 `MAX_RIM_RADIUS_M = 0.60` 不动） |
| 3 | `window/shape/SphericalCapPorthole.kt` | 新增 `SphericalCapTessellation` + `sphericalCapTessellation()`：弦长 0.055 m / 角步长 2.62° 反解分段 |
| 4 | `telescope/adapter/TelescopeInstallationRig.kt` | 墙面留边改按**实际 `r`**；球冠与窗框共用自适应分段；安装日志补墙面尺寸 / 锚点 / 分段 |
| 5 | 单测 3 份 | 几何表（`r≈0.838` / `sag≈0.397` / `θ_max≈54.2°`）、分段判据（旧 48/12、新 96/20）、大窗法线、全档眼高遍历 |

**读数（模拟器，眼高 1.457 / `s=0.8472`）**：
`θ=46.00° a=50.69° r=0.761m（限1.10）R=0.984m sag=0.361m θ_max=56.82° 结论=受理`；
`墙=6.54x3.40 m 锚点x=-0.247 m 分段=径向20/周向87 玻璃面=3393`；
`telescope aim 46 0` 可达、`aim 70 0` 夹到 `+56.82°`；帧间隔 50 ms 未恶化。
截图：`.tmp-shots/telescope/big_window2.png`（大窗 + 窗外星空）、`aim46.png`。

**明确留账**：物镜贴球面不可达（`R > r` 且 `d` 已到镜筒 + 3 cm 净空下限），间隙 0.15 → 0.43 m；
真实房间墙高没有判据（只判半径）。

**没做的**：`TelescopeCaptureRig`（真捕获像面）、S7 观测日志、任何 `docs/knowledge-base/` 改动（本轮没有新的平台事实）。

---

## 2. 开发总结（已验证 / 未验证分开写）

| 结论 | 证据 | 档位 |
| --- | --- | --- |
| 望远镜纯函数全部可 JVM 测，无 SDK 依赖 | 11 份单测；全量 `:app:testDebugUnitTest` **4782 例 / 0 失败 / 0 错误 / 1 跳过** | 已通过（JVM） |
| 准星锥 `F/2` 夹 0.02°–8°，锥内取角距最小，锥外不越级 | `TelescopeLockTest` 7 例 | 已通过（JVM） |
| 六份 v4 GLB 在引擎内加载、四个关节写变换出画 | 模拟器日志 + 截图读数（目镜里有画面、镜筒随 `telescope aim` 转） | 模拟器已验证（观感见下） |
| 握屏反解在活体网格上成立：屏心随手动、连杆锥 / 腕角按位移比例变化 | `telescope grab` + `telescope move`：屏心 `(0.29,1.10,0.22) → (0.32,1.09,0.18)`，5 cm ≈ 9.7° | 模拟器已验证 |
| 锁定链路落到同一个 `WarpTarget.id` | `telescope aim body 0` + `telescope lock` → `已锁定 太阳（STAR）角距 0.02° · 窗外星体 · id=太阳` | 模拟器已验证 |
| 结构目标（星系群）也能锁，且都在 8° 锥内 | 7 条方位扫描：3.99° / 1.95° / 3.97° / 5.62° / 5.44° | 模拟器已验证 |
| 锥外不锁（不再有 60° 兜底） | `telescope field 2` 后锁定 → "准星下没有目标"（此前锁到 59.05° 外） | 模拟器已验证 |
| 合成视野每帧重算的耗时 | 重建一次 1.4–11.5 ms（视星数） | 模拟器已验证 |
| 目镜里的**观感**（像面朝向、对比、锁定标记） | 模拟器截图无法目视判读（透传房间 + 光点小），只有读数 | 未验证 |
| 真机：握持键 / 扳机 / 手部追踪 / 帧率 | 本轮未上真机 | 未验证 |
| 真捕获像面（`SceneCaptureComponent`） | 一行未写 | 未验证 |

---

## 3. 未完成工作

| # | 事项 | 卡在哪 | 下一步 |
| --- | --- | --- | --- |
| 1 | **S7 观测日志**（`(id, recipeVersion)` 记录"看见过什么"） | 施工图 §7 标"可选"；没有产品入口（谁触发"记下这次观测"） | 等 HUD / 星图口径定了再做；记的是配方版本，不是 seed（seed 是空操作） |
| 2 | **真捕获像面 `TelescopeCaptureRig`** | 不是技术卡点，是取舍：合成求值已够用，且 P0 的捕获被默认 `0.33 s`（≈3 Hz）钉住 | 需要"舷窗外的云层 / 行星表面细节 / 真实遮挡"时才切；切换点在组合根一行（见修改报告 §2.6） |
| 3 | **锁定后的可见反馈** | 现在只有日志 + 星图同 id 高亮；目镜边缘没有"已锁定"标记 | 与 HUD 一起定，不要在像面 rig 里散落 `if` |
| 4 | **真机握持 / 扳机** | 模拟器控制器位姿恒定（KB C37），只能靠 `telescope move` 注入 | 上真机时第一项取证 |
| 5 | 俯仰 / 方位软限位的出厂值 | 参数表 §11 未决 16–18（握屏限位已定 20°/30°，指向软限位没有） | 真机上试手感 |

---

## 4. 注意事项（下一个人最容易踩的）

1. **望远镜的锁定不要走 `WarpTargeting.acquire`**。它有 60° 兜底，会在窄视场下锁到视场外几十度的目标 —— 这是本轮实测抓到的真实缺陷，不是假想。望远镜只走 `acquireWithin`（缺陷记录：[BUG-0243](../bugs/BUG-0243-telescope-lock-ignores-crosshair-cone.md)）。
2. **星体配对必须按 `SkyBody.bodyId` 与 `WarpTarget.id` 相等**，不许按列表下标对齐（卫星 / 行星多一级就会错位，"指着月亮锁到木星"）。
3. **`θ` 是画面方向，`φ` 是模型方向，两者差一个死区 `Δ`**（施工图 §5.5）。要拿天球方向必须经 `TelescopeAssemblyRig.skyAxisDirection()`（内部做 `skyRotation⁻¹`），不要自己拿关节角凑。
4. **写关节只写旋转，不写位置**（`TelescopeMountRig`）。位置由 GLB 层级决定；写位置会把镜筒从底座上撕下来。
5. **模拟器验不了手**：`telescope move` 是**调试注入**（直接给 `TelescopeScreenGrab.solve` 喂一个假手位姿），它验的是反解与限位，不是"手真的能握住"。产品路径的输入只有 `hudControllerRay` + 手位姿，没有第二条。
6. **`tools/tmp/` 不是 gitignore 覆盖的路径**（只覆盖 `/tools/tmp-*.py`）。一次性脚本请放 `.tmp-shots/` 或命名 `.tmp-xxx.py`，否则会污染 `git status`（本轮已把遗留的 `tools/tmp/` 清掉）。
7. 本轮**没有**改 `docs/knowledge-base/`：没有新的平台事实。若下一个人在真机上量出"捕获 3 Hz 观感可接受 / 不可接受"，那才是要回写的平台结论。

---

## 5. 复测命令（编译后跑）

```powershell
# 全量单测（基线：4789 例 / 0 失败 / 1 跳过；透镜舷窗翻倍后新增 7 例）
.\gradlew.bat :app:testDebugUnitTest --console=plain

# 索引结账（必须退出码 0）
python tools/index/build_index.py --check
```

模拟器冒烟（真机 / 换机器时按此顺序）：

```
# 1) 望远镜出现且目镜有画面
telescope status
telescope aim 25 10        # 逻辑视向 θ（方位°, 俯仰°）
telescope snap             # 跳过缓动，确认镜筒真的转过去了
telescope field 3          # 视场档：0=30° 1=10° 2=3° 3=1° 4=0.3° 5=0.1° 6=0.01°
# 2) 握屏跟手（屏心读数应随之变化）
telescope grab 0.29 1.10 0.22
telescope move 0.32 1.09 0.18
telescope reset
# 3) 锁定链路（日志出现 "TELESCOPE: 已锁定 … id=…"）
telescope aim body 0
telescope lock
```

日志判据：`TELESCOPE:` / `TELESCOPE-SCREEN:` / `TELESCOPE-IMAGE:` 三个前缀；锁定成功必须打出 `角距` 与 `id=`。

---

## 6. 交接提示词（可直接粘贴给下一个会话）

```
项目：E:\pico\SpaceTraveler（PICO Spatial，Kotlin/Compose）
任务：舱内天文望远镜的收尾与真机验证。

先读（按序）：
1. docs/handover/handoff-2026-12-02-telescope-impl.md（本轮交接，先看 §3 未完成与 §4 注意事项）
2. docs/plans/2026-11-30-telescope-development-plan.md（施工图，§5 光学 / §5.8 锁定 / §5.9 握屏）
3. docs/changes/2026-12-02-telescope-lock-and-crosshair.md（S6 与像面载体口径）
4. .cursor/rules/first-principles.mdc、modular-decoupling.mdc、bug-knowledge-base.mdc

现状：S1–S6 已落地，4789 例单测 0 失败，模拟器已验证"看 / 瞄 / 放大 / 握屏 / 锁定"全链路。
舷窗已于 2026-12-02 下午翻倍（θ=46°、r≈0.76–0.84 m、专用窗上限 1.10 m、分段自适应）。
未完成：S7 观测日志（可选）、真捕获像面 TelescopeCaptureRig（取舍未决）、锁定后的可见反馈、
真机握持与扳机验证、指向软限位出厂值。

纪律：
- 望远镜锁定只走 WarpTargeting.acquireWithin，不要用 acquire（60° 兜底会锁到视场外）。
- 关节只写旋转不写位置；θ/φ/Δ 三级指向不许混用。
- 改了 .kt 结构就记「维护索引：」，本轮最后一步跑 build_index.py --check。
- 一次性脚本放 .tmp-shots/，不要放 tools/tmp/（未被 gitignore）。
```
