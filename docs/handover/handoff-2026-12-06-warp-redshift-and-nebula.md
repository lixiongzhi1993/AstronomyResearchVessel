# 交接：跃迁红移重做 + 天空背景球星云 / 立体星图体积雾（2026-12-06）

> 会话范围：2026-12-06 03:2x → 07:2x（含 07:1x 的收尾：需求落档 + 设计同步 + 下一轮验收计划，见 §5）。
> 需求：[负责人 2026-12-06 需求 3a / 3b](../changes/2026-12-06-warp-redshift-and-nebula-sky.md)；
> 修改报告：[`changes/2026-12-06-warp-redshift-and-nebula-sky.md`](../changes/2026-12-06-warp-redshift-and-nebula-sky.md)；
> 运行账本：[`handover/iterations/2026-12-06-0506-iteration/`](iterations/2026-12-06-0506-iteration/)；
> 索引：`docs/index/modules.md` 新增「跃迁红移重做 + 星云天图」一行。
> 本文件只写过程与现状，不复制规格。

## 1. 变更内容

| # | 改动 | 路径 |
| --- | --- | --- |
| 1 | 新增 `RelativisticDoppler`：速度档 → `β`（快度等分）→ 多普勒因子 `D` → 经 CIE 1931 积分的 sRGB；`shiftRgb`（含亮度）/ `chromaticRgb`（只保色相）/ `exteriorLightGain` | `app/src/main/java/com/spacetraveler/warp/RelativisticDoppler.kt`（新） |
| 2 | `WarpRedshiftCurtain`：改为**逐顶点** `directionChromatic` 取色；生效判据降到最低跃迁档 | `app/src/main/java/com/spacetraveler/warp/WarpRedshiftCurtain.kt` |
| 3 | 新增 `WarpExteriorLight`：深空层亮度 = 剖面倍数 × `1 + 0.5β²`（上限 1.5） | `app/src/main/java/com/spacetraveler/warp/WarpExteriorLight.kt`（新） |
| 4 | 组合根：`applySkyProfileNow` 的 `setDeepSkyBrightness` 改由 `WarpExteriorLight` 算；红移遮罩接线 | `app/src/main/java/com/spacetraveler/tablet/PortholeEditorHost.kt` |
| 5 | 新增 `SkyNebula`（域扭曲分形 + 发射线色度）、`SkyNebulaOverlay`（加法叠星云、网格缓存、盘面偏置）、`SkyStarSpeckle`（程序化天图烘星点） | `app/src/main/java/com/spacetraveler/universe/`（新） |
| 6 | `GalaxySkyTexture` / `HomeGalaxyPanorama` 接入星云与星点（统一到 `SkyNebulaOverlay`） | `app/src/main/java/com/spacetraveler/universe/` |
| 7 | 新增 `StarMapFogSprite.argbNebula` + `StarMapStarGlareSprite`，接进沉浸星图贴图 | `app/src/main/java/com/spacetraveler/starmap/` |
| 8 | 新增回归锁：`RelativisticDopplerTest` / `WarpExteriorLightTest` / `SkyNebulaTest` / `SkyNebulaOverlayTest` / `SkyStarSpeckleTest` / `StarMapSpriteTest` | `app/src/test/java/com/spacetraveler/` |

**没有改**：`FlightSave` 存档格式、任何地形 / 云 / 水体 / 着色器（按 2026-12-05 口径归专门分支）。
`DEBUG_PROCEDURAL_SKY_DEMO` 取证时临时置 `true`，收尾已置回 `false`。

## 2. 开发总结

| 判据 | 结论 | 档位 |
| --- | --- | --- |
| 全量单测 | **592 套 / 5 550 例 / 0 失败 / 0 错误 / 1 跳过**（`--rerun-tasks`，2026-12-06 05:5x） | `模拟器已验证`（JVM） |
| 索引 | `build_index.py --check` 退出码 **0**（新增 12 个文件行 + 1 条跨包链路） | `模拟器已验证` |
| 程序化天图含星云 | `DEBUG_PROCEDURAL_SKY_DEMO=true` + `sky procedural` 导出 PNG：`red_excess>25` 占 0.45%、`sat>20` 占 4.8%，是彩色发射区而非纯灰带 | `模拟器已验证`（像素统计） |
| 模拟器冒烟 | 冷启 / `status` / `sky procedural` / `scene objects` / `porthole side` 均正常，无 `FATAL` | `模拟器已验证`（冒烟） |
| 舷窗红移画面 | **未验证**：调试 `tier` 只改档位、不推进 `WarpTransit.phase`；`shear tier` 也只在 `inTransit` 时点亮，所以疾驰档画面没拍成 | `未验证` |
| 星云观感 / 星芒观感 | 属专门分支的观感目标，本项目不判 | `未验证` |

复验入口：
- 单测：`.\gradlew.bat :app:testDebugUnitTest --rerun-tasks`
- 索引：`python tools/index/build_index.py --check`
- 天图导出：`DebugSwitches.DEBUG_PROCEDURAL_SKY_DEMO = true` → 装包 → `sky procedural` → `adb pull /sdcard/Android/data/com.spacetraveler/files/galaxy-sky/`
- 舷窗：`am start -n com.spacetraveler/.platform.LaunchActivity --ez com.spacetraveler.extra.OPEN_STAGE true` + `adb forward tcp:8766 tcp:8766`

## 3. 未完成工作

1. **真实跃迁下的舷窗红移取证**：需要 `WarpTransit.phase == TRANSIT`。调试 `tier` / `shear tier` 都**不改** `phase`，
   所以疾驰档画面在本轮没拍成。选项：① 走完整跃迁流程（几十秒，可用 `warp lock` + 平板拉杆）；
   ② 新增一个"把 phase 推到 TRANSIT"的调试后门 —— 但这会让 `inTransit` 变成可伪造状态，
   与第一性原理 §四「不绕过过程」冲突，本轮**没有**加。
2. **星系内 0.30 kpc 重烘的星云像素 A/B**：目前只有纯函数层保证"同种子逐像素不变"，缺一次同星系两次重烘的实测比对。
3. **真机**：整条红移 / 星云 / 星图雾链路全部未验；`shiftRgb`（物理变暗）等真机 GPU 通道接上后才启用。
4. **观感**：星云形态、星芒、雾片密度是否"立体"，归专门分支，本项目不排期。

## 4. 注意事项

- **`β` 不是 `v/c`**。飞船是超光速的，`β` 只是"红移有多强"的无量纲标尺；端点由负责人钉死（0.12 / 0.9999），
  中间按**快度**等分（`log D ∝ η`）。按 `β` 等分会让最后两档之间 `D` 从 35 跳到 141（色相跳一截）。
- **加法层画不出"变暗"**。窗外前景全是 `ADD`，所以上屏必须用 `chromaticRgb`（只保色相）；
  `shiftRgb` 只给将来有半透明 / 着色器通道的路径，别直接塞进现在的水幕顶点色（会越算越黑，等于没画）。
- **星云签名里没有观察点**。这是**有意的**：星云是远景，平移不改角位置；天图重烘变的是银河带。
  不要让谁"为了方便"把相机位置传进 `SkyNebulaOverlay` —— 那会让星云随飞行抖动。
- **星云换星系只换一次、且被白闪盖住**。不要给星云单独做淡入淡出，否则会"云先消失、带子后消失"。
- **`sky procedural` 与 `tier` 是两件事**。`tier jump_*` 会把船挪到星系际（`SkyProfile.VOID` = 纯黑底），
  这时窗外黑是**对的**，不是星云没画。要看星云要么在星系内存档、要么 `sky procedural` 走程序化档。
- **固定相机 + 舷窗只占屏幕一角**：模拟器里舷窗取证要 `panel hide` / `hud hide` / `nav anchor hide`
  先清场，否则中心那团灰球是 `锚点模型(GLB)`（0.8 m 处），不是天体。
- **组合根有结构棘轮**（`HostBudgetTest`）。本轮没有新增函数到 `PortholeEditorHost.kt` 之外的结构指标
  （`WarpExteriorLight` 只是替换入参），但如果后续加函数，记得同步 `HostBudgetRules.kt`。

---

## 5. 2026-12-06 07:1x 收尾（只做文档与状态，未改代码、未改行为）

### 5.1 本轮做了什么

| # | 动作 | 路径 |
| --- | --- | --- |
| 1 | 需求落档：3a / 3b 的原话、执行方式约束、下一轮指令 | [`requirements/notes-2026-12-06.md`](../requirements/notes-2026-12-06.md)（新建） |
| 2 | 需求索引新增 3 行（相对论红移 / 视觉范围 / 星云同步口径），沉浸星图行补 2026-12-06 段 | [`requirements/index.md`](../requirements/index.md) |
| 3 | 设计同步（修改报告 §3 已登记）：红移取色与 `β` 表、星云同步口径、星图雾片与星芒 | `design/warp-vision-filter.md` §3.1/§4/§5、`design/sky-backdrop-and-approach.md` §1.5.1、`design/immersive-star-map.md` §7 |
| 4 | 运行账本收口：两个 run 的任务全 `done`，`final-report.md` 已生成 | `handover/iterations/2026-12-06-0327-iteration/`、`2026-12-06-0506-iteration/` |
| 5 | 冷启冒烟：`force-stop` → `am start` → 35 s 后 `status` | 结果见 5.2 |

**没有改任何 `.kt`**：本轮没有代码变更，功能状态与上一节完全一致。

### 5.2 开发总结（本轮新增的实测）

| 判据 | 结论 | 档位 |
| --- | --- | --- |
| 冷启可恢复 | `force-stop` + 重启后进程存活（pid 有值），`status` 返回 `ok: status`；存档读数一致：`档位=SUBLIGHT 速度=0.0km/s 杆位=0.50 天体=15 弧=13 离地=地球:离面 100 m` | `模拟器已验证` |
| 崩溃缓冲 | `logcat -b crash -d` 无记录 | `模拟器已验证` |
| 索引 | `build_index.py --check` 退出码 **0** | `模拟器已验证` |

### 5.3 下一轮验收计划（用户指定：验证优化 跃迁红移 / 天空背景球 / 沉浸式星图）

> 下面的"路线"是**待实测的假设**，不是已验证结论。每条都要求先拿读数、再截图。

| # | 目标 | 入口（建议顺序） | 判据 | 现状 |
| --- | --- | --- | --- | --- |
| V1 | **红移真的进入生效态**（本轮唯一硬缺口） | ① `face escape`；② `lever 1.0` 推到超巡飞出逃逸圈；③ `status` 确认 `干扰=否`；④ `warp lock galaxy:home`（或 `target find` + `target lock`）；⑤ `lever 1.0`，等 `0.6 s 对齐 + 3.0 s 充能`；⑥ `status` / logcat 确认相位进 `TRANSIT` | logcat 出现 `WARP-SHEAR: 进入 档位=… β=…`；`β` 与档位表一致（最低档 0.1200） | `未验证`（上轮卡在 `inTransit`） |
| V2 | **红移只发生在房间外** | 同在 V1 的画面里：`hud hide` / `panel hide` 前后各截一张；再转身看舱内墙与仪表面板 | 舱内材质色相逐像素不变（A/B 差值≈0）；窗外水幕仍在 | `未验证` |
| V3 | **档位越高偏移越多、前蓝后红** | `shear tier jump_stellar` → 截图；`shear tier jump_observable` → 截图（只改外观输入，不用真跃迁） | 两张同机位截图：轴心前侧色相由暖白转蓝紫、后侧由橙转深红；实测色不带亮度塌到黑（加法层） | `未验证` |
| V4 | **窗外亮度补偿生效** | V1 画面里对比 `β=0` 与顶档的深空层亮度读数 / 截图 | 深空层倍数随 `β²` 上升到 ≤ 1.5×；星点没有整体过曝 | `未验证` |
| V5 | **天球星云**（程序化档） | 清场（`panel hide` / `hud hide` / `nav anchor hide`）→ `sky procedural` → 截图；再 `sky follow status` | 天图里能看到彩色发射区（延续上轮 `red_excess>25` 0.45% 的判据）；换星系后星云像素**同种子不变** | 像素统计已验；**画面与人眼 `未验证`** |
| V6 | **星云在星系内重烘时不变** | 同一星系内两次触发 0.3 kpc 重烘（飞一段再回来），各导一张天图 | 同 `(星系, 像素)` 的 RGB 完全相等（本轮只有纯函数层保证） | `未验证` |
| V7 | **沉浸星图体积雾 + 星芒** | 设置切沉浸式 → 离开舱内再进 → `chart status` / `chart list` / `chart expand`；`chart hud dump` 导出 HUD 贴图；`chart hud panel off` 做 A/B | 雾片内部有低频明暗结构（不是均匀色块）；亮星有 4 道十字芒 + 光晕；关雾后结构消失 | `未验证`（JVM `StarMapSpriteTest` 全绿） |

**如果 V1 的产品路径走不通**（例如锁定不到可跃迁目标、或飞出逃逸圈代价过大）：
按 `first-principles.mdc` §四「调试通道可以传送 / 写死状态，但不得被产品路径复用」重新评估
新增一个**只服务取证**的调试指令（把 `WarpTransit.phase` 推到 `TRANSIT`）。
**前置条件**：注释与文档必须写明它只用于取证、且不得被 `RouteRunner` / 产品航段调用；
上轮曾以"`inTransit` 会变成可伪造状态"为由否决，那一票是**暂缓**而不是永久禁止 —— 走不通就重新提。

### 5.4 注意事项（本轮补充）

- `requirements/notes-2026-12-06.md` 与 `requirements/index.md` 新增的三行是**需求档**（谁提的、状态、指针），
  正文仍以 `design/` 与 `changes/` 为准，不要在需求档里加实现细节。
- **验收红移必须真的进 `TRANSIT`**。`tier` / `tier hold` / `shear tier` 只改档位与外观输入，
  不会产生 `inTransit`，所以它们只能验 V3 / V4 的**取色**，不能验 V1 / V2 的**生效态**。
- 舷窗只占屏幕一角、且模拟器没有可用相机 API：截图前先 `panel hide` / `hud hide` / `nav anchor hide`，
  否则中心那团灰球是 `锚点模型(GLB)`，不是天体。
- 天图与星图取证都要**同一机位连拍两次**（改前 / 改后），单帧无法区分"没画"与"画了但太暗"。
