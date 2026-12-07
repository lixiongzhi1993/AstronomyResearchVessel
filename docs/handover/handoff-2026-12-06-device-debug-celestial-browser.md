# 交接：真机调试链路 + 天体外观算法整合 + 云层 / 浏览器方案（2026-12-06 14:1x → 15:0x）

> 会话范围：2026-12-06 14:11 → 15:02。
> 需求条条：[`requirements/notes-2026-12-06.md`](../requirements/notes-2026-12-06.md)（同日第三段）；
> 修改报告：[`changes/2026-12-06-device-debug-celestial-cloud-browser.md`](../changes/2026-12-06-device-debug-celestial-cloud-browser.md)；
> 两份方案稿：[`design/parallax-texture-cloud-plan.md`](../design/parallax-texture-cloud-plan.md)、
> [`design/in-app-vr-browser-research.md`](../design/in-app-vr-browser-research.md)；
> 真机调试流程：[`testing/real-device-debugging.md`](../testing/real-device-debugging.md) §1.4 / §9。
> 本文件只写过程与现状，不复制规格。

**下一轮的主题是「实现」，不是继续调研**：云层 M1–M4 与浏览器两个平台问号都已定好判据，直接开工。

## 1. 变更内容

| # | 改动 | 路径 |
| --- | --- | --- |
| 1 | 新增无线调试开关脚本：`-Action start\|status\|stop`，端口 **8020**，状态文件 `artifacts/device-state/wifi-debug.json` | `tools/device/wifi-debug.ps1`（新） |
| 2 | 新增技能「开始真机调试」：授权闸 → 起链路 → 校验 `ro.serialno` → 校验 8766 与空间截图三条取证通道 | `.cursor/skills/real-device-debug-start/SKILL.md`（新） |
| 3 | 新增技能「停止调试」：收日志会话 → 断 `IP:8020` → `adb usb` 还原 → 给日志路径 | `.cursor/skills/real-device-debug-stop/SKILL.md`（新） |
| 4 | 新增授权闸规则（每轮都要重新批准；「设备连着」「app 已打开」不算批准） | `.cursor/rules/real-device-debug-gate.mdc`（新） |
| 5 | 两个触发词登记进技能表 | `.cursor/rules/skill-triggers.mdc` |
| 6 | 8020 口径写进流程与平台事实（TLS 配对仍标未验证） | `docs/testing/real-device-debugging.md` §1.4 / §9、`docs/knowledge-base/pico-device/01-connection-and-logs.md` §2、`tools/device/README.md` |
| 7 | 中子星射流重写：**脊柱恒粗 0.5R，轴向 144R**；蛇形中心线 ±0.043 rad、前 55% 不转方位；亮度"中段恒定 → 亮结 → 衰减 → 羽化" | `app/src/main/java/com/spacetraveler/compact/CompactStructure.kt` |
| 8 | 脊柱网格：恒粗圆管 + 根部收口到 12% | `app/src/main/java/com/spacetraveler/star/JetMesh.kt` |
| 9 | **新增**羽网格：6 条交织细丝合并成**一份**网格（1 实体 / 1 次绘制） | `app/src/main/java/com/spacetraveler/star/JetPlumeMesh.kt`（新） |
| 10 | 实体改名 `UniverseJetSpine` / `UniverseJetPlume`；羽基色比例 `SHEATH_COLOR_SHARE = 0.18` | `app/src/main/java/com/spacetraveler/star/adapter/JetLayer.kt` |
| 11 | T2 光球吃同一档曝光增益（sRGB 域：编码 → 乘 → 解码） | `star/StarExposure.kt`、`star/PhotosphereSurfacePainter.kt`、`tablet/surface/SurfaceBandAssembly.kt` |
| 12 | 新增 `PlanetPreset.MOON`（中性灰五段、云量 0、海平面 0；月海刻意落在第 2 段） | `celestial/appearance/PlanetAppearance.kt` |
| 13 | 测试改写：射流形态锁、抵达距离改读 `framingRadii`、`PortholeSpace` import 预算 216 → 211 | `app/src/test/java/com/spacetraveler/{compact,star,universe,architecture}/…` |
| 14 | 云层方案（体积云 → 几何视差贴图云）：三层壳 + 降级链 + 烘焙预算 + M1–M4 + V1–V6 判据 | `docs/design/parallax-texture-cloud-plan.md`（新） |
| 15 | 浏览器调研（视频 / 网页两件，Wolvic MPL-2.0 与系统 WebView，Q1–Q3 平台问号） | `docs/design/in-app-vr-browser-research.md`（新） |
| 16 | 文档与索引：修改报告、`changes/README`、`design/README`、需求索引 4 行、需求清单第三段、`files.md` 探针改写 | `docs/**`、`docs/index/files.md` |
| 17 | **修 [BUG-0291](../bugs/BUG-0291-wifi-debug-stop-fails-when-offline.md)**：`wifi-debug.ps1 -Action stop` 在设备已离线时退出 1、不清状态文件。新增 `Invoke-SpaceTravelerAdbGlobal`（单次调用内降 `$ErrorActionPreference`、返回 `ExitCode`），`disconnect` / `usb` 改走它；`no such device` 判为幂等成功 | `tools/device/device-common.ps1`、`tools/device/wifi-debug.ps1` |

**没有改**：云的**渲染代码**（只出方案）、浏览器**任何代码**（只出方案）、
`app/src/main/assets/**` 的模型与贴图、存档格式、`warp` / `flight` 的行为。

## 2. 开发总结

| 判据 | 结论 | 档位 |
| --- | --- | --- |
| 全量单测 | **600 套 / 5 581 例 / 0 失败 / 0 错误 / 1 跳过**（`app/build/test-results/testDebugUnitTest`，最近写入 **2026-12-06 14:30:45**） | `模拟器已验证`（JVM） |
| 索引 | `python tools/index/build_index.py --check` 退出码 **0**（新增 1 个文件行 `JetPlumeMesh.kt` + 6 条探针按新形态改写） | `模拟器已验证`（工具） |
| 无线调试开关 | 开 → 关（`service.adb.tcp.port` 回 `0`）→ 再开，全流程通过；`-Action status` 现查 `adb devices` 与 TCP 连接，不复用状态文件当结论 | `真机已验证`（2026-12-06） |
| 无线装包 | 94.75 MB → **9.2 s**，`install -r -g` 回 `Success` | `真机已验证` |
| 无线启动进 Stage + 8766 直连 | `STAGE-OPEN[调试入口]: 平台接受（style=Mixed）`；`http://<IP>:8766/cmd?c=status` 回 200 | `真机已验证` |
| 空间截图 | `pico-cli capture screenshot --spatial` 产出 2.17 MB PNG | `真机已验证`（文件产出）/ 画面一致性 `未验证` |
| 收工 `stop`（设备离线） | 退出码 **0**；「本来就没连（adb: no such device），已跳过」+「USB 侧不在线，跳过 usb 还原」；状态文件已删；`adb forward --list` 空、无 8020 监听 | `模拟器已验证`（现场即离线）/ **真机在线时的 stop `未验证`** |
| 射流画面 | **未截图复核**：脊柱 / 羽的亮度层次、羽丝是否读成"半透明的丝" | `未验证` |
| 云层 | 只有方案；体积云 2.4 fps 是**分支**的真机读数 | 方案 `未验证`（本项目未实现） |
| 浏览器 | 只有方案；Q1/Q2/Q3 全部未测 | `未验证` |

复验入口：
- 单测：`.\gradlew.bat :app:testDebugUnitTest --rerun-tasks`
- 索引：`python tools/index/build_index.py --check`
- 无线调试：`powershell -File tools\device\wifi-debug.ps1 -Action status`（真机需先接 USB 跑 `-Action start`）

## 3. 未完成工作（下一轮直接实现）

> 排序按 `first-principles.mdc`：先 P1/P2 的**阻塞**（云层是真机跑不动的性能阻塞），
> 再决定 E 类（要不要内嵌引擎）投入。每项都带判据，做完能自证。

### A（最高优先）云层几何视差贴图：M1 → M4

- **为什么最优先**：体积云在真机 **2.4 fps**、云量置 0 仍 3.4 fps ⇒ 地表世界在真机上不可用，
  这是 P2「该在的在」的硬失败，不是观感问题。
- **前置（已满足）**：`CloudLayerSpec` 三层现值为 `LOW` 1 500 m / `MID` 3 200 m / `HIGH` 7 500 m，
  云带上界 `CLOUD_CEILING_M = 8 000 m`；分支快照的 `CloudDomeTexture.kt` 可**直接移植**（本项目自有）。
- **要做的四步**（每一步单独验收，见方案 §5）：
  1. **M1** 移植单层贴图穹顶，只做远带一张合成贴图 ⇒ 对齐 27–35 fps；
  2. **M2** 加低云壳 + 高云壳，验收"走 20 m 时两层角位移不同"；
  3. **M3** 降级链 + 远带 / 近带切换（一帧最多创建 1 张贴图、连续 3 帧 > 11.1 ms 从最高层砍）；
  4. **M4** 按真机帧率定层数上限（目标：地表 90 Hz 档不掉出 80 fps）。
- **判据**：方案 §7 的 V1–V6（帧率 / 视差 A/B / 换载体一致 / 不出现灰块 / 烘焙不卡帧 / 同落点同片云）。
- **已知约束**：`TextureResource.create(Bitmap)` 单张 **800–919 ms** 且与像素数无关 ⇒ 层数有硬上限，
  三张不是"随手加一层"。

### B 浏览器两个平台问号（小探针，决定后续投入）

- **Q1（最硬）**：视频帧能不能变成 `TextureResource`？平台只公开 `create(Bitmap)`，
  若只能走"解码 → Bitmap → 上传"，单张 800–919 ms ⇒ **30 fps 播放不可能**。
  做法：Media3 解一帧 → `Bitmap` → 创建纹理，量单帧耗时与画面；再确认 Media3 有没有抽帧口。
- **Q2**：Full Stage 里能否起 **2D Android 窗口**（`WebView` 放进去）？能 ⇒ 网页浏览走系统 WebView；
  不能 ⇒ 只能 Wolvic 路线（+150 MB 量级 + 长期维护）。
- **Q3**：真机 4K / 8K 全景硬解上限（不行就把规格写进 UI，不做超限播放）。
- **判据**：Q1 能连续出帧且单帧 < 33 ms 才算"视频可做"；否则退回低分辨率低帧率，或砍掉视频功能。
  **两个问号没测通之前不许动 S3 之后的代码**（方案 §5 已排 S0–S5）。
- **与 A 的关系**：B 的 S0/S1（`BrowserProjection` 纯函数 + 屏幕实体上屏，贴静态 360 图）
  **不依赖任何平台问号**，可以并行做，且能独立验收。

### C 射流画面复核（半小时级）

- **要做的**：模拟器上跑一次中子星系统（`nav lock` 中子星 → 贴脸），连拍取帧；
  判据是"脊柱最亮、羽读成半透明丝、45° 时根部仍可见"。
- **不改代码**，除非画面证伪 `SHEATH_COLOR_SHARE = 0.18`（那时也只改这一个常量 + 测试）。

### D 分支剩下三处（都要负责人先确认，别自己猜）

| 项 | 状态 | 需要什么 |
| --- | --- | --- |
| `PlanetLimbHalo` 重写（+563/−191） | **未整合** | 它依赖 `DiscParking`，该对象在分支快照 / `labs/` / 主项目里**都不存在** ⇒ 要那份文件，或放弃这条 |
| 7 槽圆面图集（`body_disc_static.bin`，1792×256）+ `MOON` 槽位 | **未做** | 接它会同时改 BUG-0049 的冷启动烘焙路径，要先决定"是否本轮就改图集" |
| 分支的 5 层 `CloudLayerSpec`（`MID_HIGH` / `HIGH_TOP`） | **已回退** | 它与 `CloudDomeShaderParityTest` 的常量表耦合，留给 A（云层）一起改，不要单独引入 |

### E 上轮遗留（与本轮无关，别顺手做）

- [`handoff-2026-12-06-navigation-and-nebula.md`](handoff-2026-12-06-navigation-and-nebula.md) 的 U1–U7
  （跃迁抵达写层级仍不过不变式、旧存档不回写、暗星云减法层、`HOME_PANORAMA` 向量只靠手动工具核对…）。

## 4. 注意事项

- **真机现在没连**：本轮收工跑过 `wifi-debug.ps1 -Action stop`，状态文件已删除、8020 无连接
  （收尾 `-Action status` 只剩 `emulator-5554`）。下一轮动真机前必须先接 USB 跑
  `-Action start`，并且**先要到负责人的明确开始指令**（`real-device-debug-gate.mdc`）。
- **`-Action stop` 现在幂等**（[BUG-0291](../bugs/BUG-0291-wifi-debug-stop-fails-when-offline.md)）：
  设备早已离线时输出「本来就没连（adb: no such device），已跳过」且**退出码 0**。
  写 PowerShell 工具脚本时记住这条根因：`$ErrorActionPreference = 'Stop'` 下原生命令的
  **stderr 是终止错误**，`2>&1` 不管用；要对"可能已不存在的对象"操作就走
  `Invoke-SpaceTravelerAdbGlobal`（判 `ExitCode`），别让 `trap` 接管幂等分支。
- **这台机器的 PowerShell 里直接敲 `adb` 找不到**（不在 PATH）；脚本内部自己解析 SDK 路径。
  想手敲命令时先 `Get-Command adb` 或走脚本，别把"命令找不到"当成"设备没连"。
- **`HostBudgetTest` 是棘轮，涨也红、跌也红**：`porthole/PortholeSpace.kt` 的 import 行预算现在是 **211**。
  往那里加 import 必须同时清掉等量的无用 import，否则构建期就红——这不是风格问题，是故意设的闸。
- **射流的形态常量只有一处**：要改羽丝条数 / 外扩半径 / 长度，改 `CompactStructure` 的
  `JET_PLUME_STRAND_COUNT` / `JET_OUTER_RADII` 等常量，`JetMesh` / `JetPlumeMesh` / `JetLayer` 都读它；
  不要在网格里另写一份数字（两份必然漂移，测试锁的是常量那一份）。
- **羽是一份合并网格**：`JetPlumeMesh` 把 6 条丝塞进一个 `StarMeshData`。要"每条丝单独控制显隐"就得改架构
  （6 个实体 / 6 次绘制），别在渲染循环里按丝分支。
- **云层三期不是"加贴图就行"**：`TextureResource.create` 单张 0.8–0.9 s（与像素数无关），
  三层冷启动 ≈ 13 s ⇒ 必须沿用"降落前 20 s 预烘 + 一帧最多建 1 张 + 一档最多 3 层"这套预算。
- **云的高度只有一个来源**：`CloudLayerSpec`（1 500 / 3 200 / 7 500 m，上界 8 000 m）。
  方案稿里任何"9.4 km 高云"之类的数字都是错的（那是分支 5 层版的值），已在本轮改掉。
- **`adb` 端口 8020 是 adbd 的端口**，与 in-app 的 8766 是两个东西：8766 是 `DebugCommandServer` 直连 HTTP，
  不需要 `adb forward`；8020 断了不影响 8766。
- **索引 `files.md` 只能一个文件一行**：`--seed` 会把新行追加到文件末尾（落在"测试"小节里），
  必须手工搬到所属模块小节并删掉尾部那份，否则同一个文件出现两行。

## 5. 不要做

- ❌ 没有负责人明确指令就动真机（「设备连着」「app 已打开」不算）。
- ❌ 在云层 M1 之前先改 `CloudProfile` 的观感参数 —— 换载体时那套参数会被重新解释一遍，改了等于白改。
- ❌ 把体积云着色器"再优化一版"当作云层任务：云量置 0 仍 3.4 fps 已证明瓶颈在着色器本身。
- ❌ 在 Q1 未测通的情况下先写播放器 UI / 播放列表（会做出一个"只能播 2 fps"的功能）。
- ❌ 为了让射流"看起来更亮"直接调 `SHEATH_COLOR_SHARE` 而不看层次：脊柱必须是最亮的，
  羽升到 0.3 以上就会与脊柱抢主次（两条丝一叠就 0.6）。
- ❌ 把分支的 5 层云、`PlanetLimbHalo`、7 槽图集"顺手"一起塞进来 —— 三件各自都会带出别的模块的改动。
- ❌ 用 `Select-String` 管道去查源码函数（本会话踩过：它只吃文件路径，会刷出 9 MB 报错，且一条都查不到）。
