# 交接：导航层级自洽 + 银河系星云分布与光谱（2026-12-06 09:0x → 09:5x）

> 会话范围：2026-12-06 09:04 → 09:5x。
> 需求原话：[`requirements/notes-2026-12-06.md`](../requirements/notes-2026-12-06.md)（同日追加节）；
> 修改报告：[`changes/2026-12-06-warp-hierarchy-coherence.md`](../changes/2026-12-06-warp-hierarchy-coherence.md)、
> [`changes/2026-12-06-milky-way-nebula-distribution.md`](../changes/2026-12-06-milky-way-nebula-distribution.md)；
> 缺陷记录：[`bugs/BUG-0290`](../bugs/BUG-0290-hierarchy-contradicts-positioning-page.md)；
> 天文资料与依据：[`design/sky-generation-research.md`](../design/sky-generation-research.md) §5.4；
> 现行规格：[`design/sky-backdrop-and-approach.md`](../design/sky-backdrop-and-approach.md) §1.5.1。
> 本文件只写过程与现状，不复制规格。

## 1. 变更内容

| # | 改动 | 路径 |
| --- | --- | --- |
| 1 | 新增 `WarpHierarchy.coherent`：`systemId == Sol` ⇒ 清 `clusterId`、`galaxyId = galaxy:Milky Way`；已自洽返回同一实例 | `app/src/main/java/com/spacetraveler/flight/WarpHierarchy.kt`（新） |
| 2 | 层级修正点在**唯一写者**：`location` 初值（存档 / 默认开局）与 `forceLocationForDebug` | `app/src/main/java/com/spacetraveler/flight/FlightSession.kt` |
| 3 | 新增 `SkyNebulaBand`：盘面法向 + 核球方向 → 银纬 / 银经权重；两档坐标系 `GALACTIC` / `HOME_PANORAMA` | `app/src/main/java/com/spacetraveler/universe/SkyNebulaBand.kt`（新） |
| 4 | `SkyNebula` 改成**两类云**：电离氢区（Hα 粉，核心才掺 [O III] 青绿）与反射星云（12 000 K 蓝白，亮度 0.55×）；三条阈值按实测分位重标 | `app/src/main/java/com/spacetraveler/universe/SkyNebula.kt` |
| 5 | `SkyNebulaOverlay.gridOf(seed, band)` 增加坐标系参数，缓存键 = `(seed, band.label)` | `app/src/main/java/com/spacetraveler/universe/SkyNebulaOverlay.kt` |
| 6 | 程序化天图显式传 `GALACTIC`；母星系档按新朝向与新的两类云**重烘**叠加层 | `app/src/main/java/com/spacetraveler/universe/GalaxySkyTexture.kt`、`app/src/main/assets/stars/nebula_home_equirect_1024.png` |
| 7 | 新增盘面朝向核对工具（重解贴图 → PCA 法向 + 最亮方向，`--check` 判夹角与带 / 极比） | `tools/sky/inspect_band_orientation.py`（新） |
| 8 | 新增回归锁：`WarpHierarchyTest` / `FlightSessionDebugPlacementTest` / `SkyNebulaBandTest` / `SkyNebulaColorTest` / `HomeNebulaOverlayAssetTest` | `app/src/test/java/com/spacetraveler/` |
| 9 | 文档：缺陷记录、两份修改报告、设计 §5.4 / §1.5.1、需求索引与清单、索引探针 | `docs/**`、`docs/index/**` |

**没有改**：`FlightSave` 存档格式、`WarpTargeting`、抵达 / 降落写层级的两条路径（见 §3 U1）、
任何地形 / 云 / 水体 / 着色器。

## 2. 开发总结

| 判据 | 结论 | 档位 |
| --- | --- | --- |
| 全量单测 | **600 套 / 5 580 例 / 0 失败 / 0 错误 / 1 跳过**（`app/build/test-results/testDebugUnitTest`，最近写入 **2026-12-06 09:27:55**） | `模拟器已验证`（JVM） |
| 索引 | `python tools/index/build_index.py --check` 退出码 **0**（新增 7 个文件行 + 1 条跨包链路） | `模拟器已验证` |
| 层级矛盾复现与修复 | 把现场那份坏存档写回 `shared_prefs/flight_save.xml`（`cluster=chart:group/166084`、`galaxy=…/g0`、`system=Sol`）→ 冷启 → `cockpit screen`：`位置=-/Milky Way/Sol/太阳`、`定位 层级=行星系 星=13`；`hud status` 的 hud-1 同一条链 | `模拟器已验证`（读数） |
| 母星系星云叠加层 | 启动日志 `HOME-SKY: 星云叠加层已画上 stars/home_galaxy_equirect_4096.jpg（叠加层=stars/nebula_home_equirect_1024.png 耗时=57ms）` | `模拟器已验证`（日志） |
| 资产进包 | `app-debug.apk`（2026-12-06 09:29:37）内 `assets/stars/nebula_home_equirect_1024.png` = **61 077 B**，与仓库文件同尺寸 | `模拟器已验证`（构建产物） |
| 盘面朝向 | `python tools/sky/inspect_band_orientation.py --check` 通过，常量与贴图夹角 **0.00°** | `模拟器已验证`（工具） |
| 星云画面观感 | **未验证**：模拟器固定相机、舷窗只占屏幕一角；"粉多于青 / 云贴银带"要人眼或真机 | `未验证` |
| 真机 | 整条链路未上真机 | `未验证` |

复验入口：
- 单测：`.\gradlew.bat :app:testDebugUnitTest --rerun-tasks`
- 索引：`python tools/index/build_index.py --check`
- 盘面朝向：`python tools/sky/inspect_band_orientation.py --check`
- 层级坏存档：把坏 `flight_save.xml` 写回 `shared_prefs` → 冷启 → `tools/debug/send-command.ps1 "cockpit screen"`
- 星云重烘：`$env:HOME_NEBULA_BAKE=1` 后跑 `HomeNebulaOverlayAssetTest`（会重写 `assets/stars/nebula_home_equirect_1024.png`）

## 3. 未完成工作（本轮明确没做，下一轮处理）

> 每项都写清"为什么这轮没做"与"下一轮的判据"，不要凭印象重做一遍。

### U1（最高优先）跃迁抵达 / 降落写层级的两条路径仍不过不变式

- **现状**：`FlightSession.arriveAtTarget()` 里 `location = landing?.location ?: targeting?.locationAfterArrival(...)`
  （约 2808 / 2946 行）直接把算出来的层级写进会话，**没有**过 `WarpHierarchy.coherent`。
  也就是说 BUG-0290 的坏组合仍可能由"目标图 `parentId` 写错 / 调试注入的 `WarpTarget`"再次产生。
- **为什么这轮没做**：不变式只守"外部输入进来的那两道门"（存档、调试摆位）；抵达路径是系统自己算的，
  本轮先用"目标图应当自洽"的前置假设放行，避免给每个抵达用例都加一次无意义的调用。
- **下一轮做法**：这两处各包一次 `coherent`（一行），并补一条 `FlightSession` 用例：
  注入 `systemId = Sol` + 程序化 `galaxyId` 的 `WarpTarget`，抵达后链条必须是 `- / Milky Way / Sol`。
- **判据**：上述用例在**去掉修正时变红**；模拟器上 `warp lock` 一个程序化星系再降落，读数不出现 `星系群 … / Sol`。

### U2 旧存档不回写

- **现状**：只在读入时修正，`shared_prefs/flight_save.xml` 里那份坏数据仍是坏的；功能上无影响（每次读档都修）。
- **下一轮做法**：启动后一次回写（走 `FlightSaveStore` 现成的保存路径，注意它不在主线程、且有节流）。
- **判据**：坏存档冷启一次后，`adb shell run-as com.spacetraveler cat shared_prefs/flight_save.xml` 里
  `cluster` 行为空、`galaxy` 行为 `galaxy:Milky Way`。

### U3 星云的"暗"没有画（大暗隙 / 尘埃带）

- **现状**：叠加层只做加法（`BlendMode.PLUS`），加法画不出"比背景更暗"。母星系档的银河带因此只有参考照片本身的对比，
  大暗隙那条裂缝不明显。**这不是观感调参**：它是"该有的结构没有"（P2 状态），只是需要新的渲染路径。
- **下一轮做法**：另做一层乘性 / 减法叠加（`MULTIPLY` 或先乘后加），与加法层同一份 `SkyNebulaBand` 权重但用不同噪声
  （尘埃带与 H II 区沿同一旋臂但不相邻）；同样离线烘一张小图。
- **判据**：同一机位叠加前后的 A/B —— 带内亮度标准差上升、星点亮度逐像素不变（减法层不能把星点也压暗）。

### U4 星云画面观感 / 真机

- **现状**：只有数值与日志判据（`模拟器已验证`），"看起来像不像银河"没有结论。
- **判据**：真机舷窗前自由观察 —— 云沿银带分布、银心一侧更密、粉红占多数、青绿只出现在小核心、带外基本干净。

### U5 星系内 0.3 kpc 重烘的星云像素 A/B（上一轮遗留，本轮仍未做）

- **现状**：`SkyNebulaOverlay` 的"同种子逐像素不变"只有纯函数层保证；本轮又改了阈值与盘面坐标系，
  **更没有**做过"同一星系飞一段再回来，两张天图的星云分量逐像素相同"的实测。
- **下一轮做法**：同星系内触发两次重烘（`sky follow status` 看桶变化），各导一张天图，扣掉银河带亮度后比较星云分量。
- **判据**：同 `(u, v)` 的星云 RGB 全等（允许 ±1 的取整误差）；不同则说明有观察点漏进了签名。

### U6 `HOME_PANORAMA` 的两个向量只有手动工具在核对

- **现状**：`SkyNebulaBandTest` 明确**不**解图（Android 单测没有 `javax.imageio`），只锁权重形状；
  贴图朝向靠 `tools/sky/inspect_band_orientation.py --check` **手动**跑。换 2K / 4K / 8K 贴图或重烘全景时，
  忘了跑工具 ⇒ 星云整体偏出银河带，而单测仍然全绿。
- **下一轮做法**：把"重解贴图 → 核对两个向量"移进构建期或 CI（脚本已在，只差接入）；
  或把全景降采样成一张小 PNG 交给 JVM 侧核对（`TestPngDecoder` 能读 PNG）。
- **判据**：故意把 `pole` 改 5° 时，构建期检查（而不是"人记得跑工具"）必须红。

### U7 只有太阳系有"编制系统"的不变式

- **现状**：`WarpHierarchy` 只认 `SolarSystem.ID`。将来若新增第二个编制行星系，它挂在哪个星系不由这里兜底 ——
  这是**有意的**（见 `WarpHierarchy.kt` 类注释"不做的事"），但下一个人很容易把新系统直接塞进调试摆位。
- **下一轮做法**：等真的出现第二个编制系统时，把"编制系统 → 父星系"做成一张显式表，而不是继续 `if`。

## 4. 注意事项

- **两张截图不是两个 bug**。信息页、定位页、舷窗天图档读的是**同一份** `WarpLocation` 的三个字段；
  以后见到"某页说的和别处不一样"，先怀疑数据而不是渲染。
- **不要在组合根再包一层**。`WarpHierarchy` 最初试着放在 `PortholeEditorHost`，立刻触发 `HostBudgetTest`
  的 import / 一级包棘轮；正解是在唯一写者（`FlightSession`）上修。同理，`WarpHierarchy` 不能放进 `warp` 包
  （`warp → universe` 是冻结债务，只许减少）。
- **星云三条阈值不是手感数**：`REFLECTION_THRESHOLD = 0.575`、密度窗 `0.500–0.720`、`CORE_START = 0.85` 都是
  按 360×180 方向的原始场 / 类型噪声**分位实测**定的。改任何一个都要重新量分位，不能"看着偏青就往下调"。
- **反射星云的判据用绿通道**，不要用红蓝比较：Hα 粉的线性蓝分量本来就高（≈0.92），`r > b` 会把电离氢区判成反射星云。
- **改了星云参数必须重烘叠加层**：`$env:HOME_NEBULA_BAKE=1` 跑 `HomeNebulaOverlayAssetTest`；
  忘了重烘时同名 `.txt` 指纹锁会让单测红 —— 这是**故意**的，不要去改指纹。
- **母星系全景是赤道系**。`v = 0.5` 不是银道面；任何"按贴图中线撒东西"的写法（云、星点、尘埃）都会撒在没有银河带的地方。
- **`inspect_band_orientation.py` 是手动关**（U6）。换贴图的人必须跑，不能指望单测。
- **加法叠加的星云不能压暗背景**：后续做尘埃层时，别把减法混进同一张叠加图里（会把底图的星点一起压掉）。

## 5. 不要做

- ❌ 为了让信息页"好看"去改显示层文案或隐藏某一级 —— 矛盾在数据，改显示只会让第二处也错。
- ❌ 在 `warp` 包里读 `SolarSystem` / `HomeGalaxy`（冻结债务只许减少）。
- ❌ 在 `PortholeEditorHost` 里再包一次 `coherent`（结构棘轮会红，且等于两处写同一份状态）。
- ❌ 用 `r > b` 判"是不是电离氢区"（见 §4）。
- ❌ 凭观感调星云阈值 / `PEAK_STRENGTH` / 反射亮度 0.55 —— 改之前先量分位并写进 `SkyNebula` 常量注释。
- ❌ 把星云叠加层直接烤进 `home_galaxy_equirect_*.jpg`（会焊死底图与叠加层，改一次参数要重烤三档资产）。



