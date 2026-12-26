# ADR-0005：模拟器的「环境系统」与房间几何来源

- 日期：**2026-10-30**（2026-10-30 晚修订：确认网格可扫，取消"自建环境"这条路）
- 状态：**已定** —— 房间几何一律来自 `sense` 的空间网格，不再自建环境、也不在应用里画墙
- 相关性：舷窗吸附（V5）、`MeshTrackingManager`、`PlaneTrackingManager`、模拟器阶段的所有空间验证

---

## 1. 结论先行

| 问题 | 结论 |
| --- | --- |
| 模拟器里能新增一个可选的「环境 / 场景」吗 | **不能**。场景列表写死在系统签名应用里，见 §3 |
| 需要自建一个"规则房间"环境吗 | **不需要**。环境本身带几何，直接扫 |
| 房间几何从哪来 | **`MeshTrackingManager` 的空间网格**（默认），平面检测作兜底 |
| 应用要不要自己画墙 | **不要**。画了就是"嵌套"，2026-10-30 已被明确否掉，代码已删除 |

**一句话**：*环境不用改；直接读它给的空间网格，墙就是那间屋真实的墙。*

---

## 2. 模拟器的「环境」是两层

看到的那间带家具的房间，和 `sense` 给的数据，来自**两套不同的东西**。

| 层 | 实体 | 负责什么 | 证据 |
| --- | --- | --- | --- |
| **A. 画面** | `emulator/resources/` 的 `Toren1BD.obj` / `.mtl` / `Toren1BD_Main.png` / `Toren1BD_Decor.png` / `Toren1BD.posters` | 透视里**看到的那间房**（地板、墙、墙面海报） | `posters`：`poster wall / size 2 2 / position -0.807 0.320 5.316` |
| **B. 数据** | `/system/priv-app/ScenarioProvider/ScenarioProvider.apk`（Unity，`com.pxr.scenarioprovider`，跑 `VirtualDisplayService`） | 给应用导 **mesh + 平面**（`GetSceneMeshInfos` / `GetScenePlaneInfos`）；左侧栏 Scene 按钮切换的就是它 | 日志 `switching scene to Prefabs/LivingroomDay`、`Set Scene mesh and plane Infos, size=69/69/69/97` |

A 的模型名在宿主程序里**是硬编码的**（整个 `docs/emulator/pico-sdk` 里 `Toren1BD` 只出现在
`resources/` 那几个文件自身中，没有任何二进制引用它）。

### B 层的内置场景（写死，不可增删）

```
Prefabs/BedroomDay      Prefabs/BedroomNight
Prefabs/LivingroomDay   Prefabs/LivingroomNight
Prefabs/MesumDay        Prefabs/MesumNight     ← "Mesum" 是它自己的拼写（Museum）
```

由系统下发的 Scene ID 驱动（日志 `Scene ID changed from 1 to 2`），应用层没有切换入口。

---

## 3. 「新增一个可选择的场景」为什么不可行

| 想法 | 结论 | 依据 |
| --- | --- | --- |
| 往 `ScenarioProvider` 加第 7 个 prefab | ❌ | prefab 编译进 Unity 的 `assets/bin/Data`，无外部加载入口 |
| 重打包 `ScenarioProvider.apk` | ❌ | 清单 `sharedUserId=android.uid.system`，必须厂商平台签名 |
| `setprop sys.pxr.emulator.sceneid` | ❌ | 只决定"选哪一档"，档位枚举在 APK 内；production build 拒绝 `adb root` |
| 模拟器里多放一个虚拟场景模型 | ❌ | 宿主按固定名 `Toren1BD` 加载，没有场景清单 |
| 让 PICO OS 的「环境」多一项 | ❌（同一原因） | 环境资产属系统级资源，选择界面在 `com.picovr.settings` |

**但这条路本来就不必走**：环境提供的网格已经足够。

---

## 4. 实测：模拟器的空间网格可用（2026-10-30）

官方文档里 `MeshTrackingManager` 是公开能力，但官方 Spatial Mesh 示例标注「需要 PICO OS 6 真机」，
所以「模拟器是否真的给网格」必须实测。结果：**给，而且很完整**。

```
MESH-PROBE: state=RUNNING waited=2000ms anchors=69 vertices=68941 triangles=78388
MESH-PROBE: dominant semantics -> UNKNOWN=36 LAMP=6 CABINET=5 CHAIR=4 PLANT=3
             WALL_ART=3 FLOOR=2 DOOR=2 WINDOW=2 TABLE=2 CEILING=1 SOFA=1 SCREEN=1 WALL=1
```

要点：

1. **锚点按物体切分**：柜子一块、灯一块、地板一块……整套房的墙几乎都不在 `WALL` 语义里
   （69 个锚点里只有 **1 个** `WALL`，36 个是 `UNKNOWN`）。2026-10-30 晚补测发现：
   只收 `WALL / DOOR / WINDOW` 时三角形只有 6259 个，把 `UNKNOWN` 也算进来后是 **45807 个**
   —— 也就是 86% 的建筑几何没有语义标签。所以 `UNKNOWN` **必须**参与墙面计算，
   否则玩家正前方那面墙经常正好是漏掉的那面（实测窗被吸到侧后方 70°+ 的墙上）。
2. **语义是按顶点给的**：一个 320 顶点的柜子锚点会给出 320 个 `CABINET`。
   所以判断锚点性质要看**主导语义**，不能"出现过 WALL 就当墙"。
3. **场景坐标是旋转过的**：地面锚点 `rot=Quat(0, 0.9848, 0, 0.1736)`，即绕 Y 转 160°。
   必须先把顶点按 `position + q.rotate(v × scale)` 变换到 Stage 坐标，否则墙面法线整体偏 20°。
4. **地板界定"这一间屋"**：包含原点的地板锚点是 **14.62 × 10.90 m**，说明模拟器场景是一大片开放空间。
   不做这层收敛，会把整套房的墙算成一间屋。

见 `app/src/main/java/com/spacetraveler/room/MeshRoomScan.kt` 的实现与阈值说明。

---

## 5. 落地：房间几何的两条来源

| 来源 | 实现 | 何时用 |
| --- | --- | --- |
| **MESH**（默认） | `RoomScan.fromMesh()`：三角形按法线聚类 → 语义过滤 → 地板收敛 → 投影成矩形 | 模拟器与真机都优先 |
| **SENSE**（兜底） | `RoomScan.fromSense()`：平面锚点 → 只认 `VERTICAL/WALL` → 合并碎片 | 网格取不到或算不出墙时 |

两条来源输出同一个 `RoomScan`，上层（`bestWall` → 装窗）不感知差异。

### 已经踩过的坑（都修在代码里）

| 坑 | 现象 | 处理 |
| --- | --- | --- |
| 只用几何不看语义 | 35 面"墙"里混着柜子侧面、灯的立柱 | 按**主导语义**过滤；语义明确的家具（`CABINET`/`SOFA`/`TABLE`…）排除，`UNKNOWN` 保留 |
| 共面碎片无脑合并 | 出现 13.8 m 长的"墙"、14.8 × 12 m 的"房间" | `merged()` 增加**投影相邻**判据（间隙 ≤ 0.5 m 才合并） |
| 聚类拿"滚动均值"当平面 | 长墙上平面一路漂移，算出**几乎穿过玩家**的假墙（窗被吸到脸前 12 cm） | 每条簇锚定**第一个三角形的平面**，成员必须离锚点 ≤ 6 cm，漂移有上界 |
| 用包围盒当墙的范围 | 包围盒横跨门洞/走廊，窗心落在"没有墙皮"的空档 | 记录每个三角形的 u/v 矩形 → 取**最长连续段**当墙宽；装窗前再做**覆盖率校验**（5 × 3 采样） |
| 用包围盒中心当窗位 | 窗心可能落在门洞空档里 | 窗位改为"玩家投影到墙面上再夹进连续段"，见 §5.1 |
| 整套房混成一间 | 挑到隔壁房间的墙 | 2026-12-16 起，以当前头显水平位置选择地板区域，见 §9 |
| 调试用的房间包围盒线框 | 灰盒删掉后**仍能看到青色边线**（12 条棱） | 删除 `RoomWireframe.kt` 与 `addRoomWireframe` 调用，Stage 里不再画任何代价几何 |

### 5.1 舷窗吸附规则（2026-10-30 实测通过）

> 注（2026-10-31）：旧的 `addPortholeOnWall()` 已删除。规则本身仍然有效，
> 现在的落点是 `window/session` 的编辑会话 + `window/snap` 的吸附判定，见
> [`../design/porthole-editor.md`](../design/porthole-editor.md) §6。
> 另外「水平位置 / 高度夹取」已被区域面积重心吸附取代。

`addPortholeOnWall()` 不是"把窗摆到墙附近"，而是逐条几何约束：

1. **选墙**：只考虑放得下的墙 → 排除水平方向明显在身后的（>90°）→ 排除网格覆盖率 < 50% 的
   → 先按"离视野中心的角度"分档（5°/档）再按距离排序。为什么不是"面积最大"：
   面积最大的墙常是 13 m 长的外墙，墙心离玩家 6 m，窗装上去看不见也验不了。
2. **窗心水平位置**：把玩家位置投到墙面 → 夹进墙的连续段（留半个窗宽 + 5 cm）→
   再在 ±1 m 内搜覆盖率最高的位置（避开门窗空档）。
3. **窗心高度**：`窗台高 0.95 + 窗高/2` = 1.35 m；墙面上下沿放不下时在墙内居中。
4. **贴合**：窗心沿墙面法线往房间内推 2 cm（窗框背面埋进墙 5 mm），窗框与窗面都按墙法线旋转
   （`quatFromTo(FORWARD, normal)`；不转的话侧墙上的 5 cm 厚的框会斜着扎进墙里）。
5. **复检并打日志**：`PORTHOLE-FIT` 一次给出三个判据 —— 窗心离墙距离、是否整个窗框在墙矩形内、
   网格覆盖率。

实测一次（模拟器，`--ez com.spacetraveler.extra.OPEN_STAGE true` 直接进 Stage）：

```
MESH-SCAN: anchors=69 structural=43 triangles=45807 vertical=2741 clusters=504 walls=19 room=floor=10.06x14.51m
PORTHOLE: host wall -> wall@0.46,1.55,-3.36 n=(-0.04,0.09,1.00) WALL(mesh) 6.65x3.48 m
PORTHOLE-FIT: center=Vector3(x=0.14, y=1.35, z=-3.35) 距玩家=3.62m 偏视野=2.4° 窗心离墙=0.00m
              u=-0.31(±3.32) v=-0.20(±1.74) 网格覆盖=100% 整个窗框在墙内=true
```

含义：窗心严格落在墙面上（离墙 0.00 m），整个 1.2 × 0.8 m 窗框都在墙的连续段内，
墙面网格 100% 覆盖窗框，位置在正前方 3.62 m、偏离视野中心 2.4°。

对应的几何单测在 `app/src/test/java/com/spacetraveler/room/RoomScanSnapTest.kt`
（选墙、夹进墙矩形、覆盖率、斜墙平面一致性）。

---

## 6. 仍然待定

1. ~~**窗位偏好**~~（已定，见 §5.1）：按"朝向优先 + 距离次之"选墙，窗心是玩家在墙上的投影点。
   实测这么选会把窗装到正前方 3.6 m 的墙上；旧版"面积最大"会装到 6 m 外的侧墙上。
2. **真机差异**：真机的网格由 SLAM 生成，会被家具打断、精度低于模拟器预设场景。
   `merged()` 的 0.5 m 间隙容差、0.8 m² 面积阈值可能需要按真机数据调整。
3. **多个房间**。已改为前台持续检测，见 §9。走动跨房间的真机验证仍待完成。
4. **窗的可见性**：模拟器里玩家可能正好面朝一条走廊（正前方 5 m 内没有墙），
   此时窗会落到 60°~85° 的侧墙上，初始视野里看不到 —— 数值上吸附正确，但体验上"像没装"。
   是否改成"没有正前方墙时用一块悬浮的舱壁"仍未定。

---

## 7. 复现方式

```powershell
# 1) 网格总量与语义分布
adb logcat -d -s SpaceTraveler | Select-String "MESH-PROBE"

# 2) 聚类结果（三角形数、簇数、墙数、收敛到的房间）
adb logcat -d -s SpaceTraveler | Select-String "MESH-SCAN"

# 3) 合并结果与最终窗位
adb logcat -d -s SpaceTraveler | Select-String "ROOM-SCAN: merged|PORTHOLE"

# 4) 调试入口：带参数启动，直接进 Stage
adb shell am force-stop com.spacetraveler
adb shell am start -n com.spacetraveler/.platform.LaunchActivity --ez com.spacetraveler.extra.OPEN_STAGE true
```

---

## 8. 相关

- [`PICO-emulator-capability.md`](PICO-emulator-capability.md) §6.2：环境系统与平面数据的实测细节
- [`ADR-0004`](ADR-0004-stage-immersion-and-singleton.md) §4.7：应用内画墙的过渡方案（**已移除**）
- [`../design/cockpit-systems.md`](../design/cockpit-systems.md) §2.2：舷窗结构

## 9. 持续扫描与稳定确认

**2026-12-25 补充**。稳态网格由更新通知和定期复核共同驱动。订阅随前台观察周期建立和取消。通知仅递增版本，忽略自身读取产生的 LOADED。每轮继续采集平面。旧快照只包含应用复制的数据，复用条件见[持续环境检测](../design/porthole-editor.md#601-持续环境检测)。持窗、确认变化、跟踪中断、权限恢复、坐标映射变化和主动重扫都保留全量路径。SDK 挂起调用仍可能在主线程分发完成通知，减少重复读取与减少回调内的工作需要分开验证。

**2026-12-18 补充**。抓住舷窗时，应用内抓握状态驱动每秒一次的串行轮询，成功采样后立即发布所有合格新墙和新点。未抓握时沿用 10 秒新增确认。仅已贴墙真窗覆盖的区域保留 20 秒删除确认，暂停或读取中断不累计。比较前将窗形转换到原始扫描空间，发布后将墙心和支撑点统一转换到内容空间。网格到期只影响吸附候选，原位舷窗的坐标、星空和开孔独立保留。预览和释放按[真实窗形内的三点支撑](../design/porthole-editor.md#61-判定)选墙。

**2026-12-16 已采纳并实现，真机回正待验。** 开发人员要求玩家进入新房间后能识别新墙，临时遮挡不能反复改变已有布置。[持续环境检测](../design/porthole-editor.md#601-持续环境检测)给出时间和交互规则。

**决定一，持续采样，分对象确认。** `UniverseStage` 仅在前台运行一个串行的 [RoomMonitor](../../app/src/main/java/com/spacetraveler/room/adapter/RoomMonitor.kt)。网格按当前头显所在的地板区域收敛，未命中地板时保留候选墙。网格没有可用墙才用平面识别补充。首扫允许为空。空间权限被拒后保留手动重试入口，恢复轮询不会反复弹出同一次权限请求。

[StableRoom](../../app/src/main/java/com/spacetraveler/room/StableRoom.kt) 按几何关系匹配墙，按覆盖区域比较墙面变化，容忍三角形重排。遮挡网格按锚点 ID 跟踪，比较语义、变换与局部边界。每个候选单独计时，读数异常或采样长时间中断会重新确认。一个移动中的物体不会延缓其他墙面生效。

**决定二，分开维护可选墙面和已放置舷窗。** `PortholeEditorHost` 更新可选面和遮挡节点，保留注册表和场景。`PortholeEditSession` 保存旧窗需要的平面坐标系。[RoomMeshOccluder](../../app/src/main/java/com/spacetraveler/room/adapter/RoomMeshOccluder.kt) 只替换发生变化的节点，移动或删除窗后从已确认的网格恢复旧开孔。启动时的恢复另见 [ADR-0006 §8](ADR-0006-porthole-custom-shape.md#8-真实窗分层与虚拟窗合并)。

**决定三，已有场景的房间更新独立于星空贴图（2026-12-17，已实现）。** 12 月 16 日真机排查发现，退出疾驰档释放母星系贴图后，扫描仍在继续，承载面列表却停在旧版本。[`PortholeEditorHost`](../../app/src/main/java/com/spacetraveler/tablet/PortholeEditorHost.kt) 仅在首次创建 `PortholeSpace` 时等待贴图。已有场景可直接接收已确认的房间数据，无需重建场景或手动重扫。保留扫描与应用两个序号，便于区分采样停滞、应用延迟和墙面未通过准入。现场验证边界见[持续环境检测](../design/porthole-editor.md#601-持续环境检测)。

**决定四，复用未变化的墙面计算结果（2026-12-18，已实现）。** [RoomMonitor](../../app/src/main/java/com/spacetraveler/room/adapter/RoomMonitor.kt) 串行读取锚点，在后台计算墙面。相对上次计算时的头部位置偏移小于 1 cm，且网格数量、顺序、ID、语义、几何指纹、位姿与边界一致时，复用 `RoomScan.fromMesh` 的结果。平面数据和缺失计时仍逐轮更新。[WallSamples](../../app/src/main/java/com/spacetraveler/room/WallSamples.kt) 保留顶点，按三角形高度在内部补点，减少细长三角形的重复采样。

[模拟器持窗记录](../changes/2026-12-18-wall-support.md)中，连续 8 轮采样起点间隔 1000 至 1031 ms，单轮耗时 182 至 270 ms。单轮耗时包含等待读取的时间，不能换算成渲染帧耗时。尚无同场景更新前后的平均帧率、1% Low 或真机对照数据。

**回正信号的局限。** 头姿跳变仅触发复核和飞控召回。房间定位使用原物理锚点及已确认的结构分块，详见 [ADR-0035](ADR-0035-room-calibration.md)。
