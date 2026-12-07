# 交接：座舱三件套接入 + 三分类抓握 + 房间遮挡（2026-12-03）

- 本轮模式：`自主迭代`（账本 `docs/handover/iterations/2026-12-03-0330-iteration/state.json`）
- 入口需求：用户三条（① 三件接入并映射平板输入 + 推杆前后刻度 + 仪表台双托盘；
  ② 三分类抓握、锁定件长按 3 s；③ 房间 mesh 与舱内物体的遮挡关系）
- 修改报告：`docs/changes/2026-12-03-cockpit-flight-controls-integration.md`

## 1. 本轮做完的

| # | 内容 | 落地位置 |
| --- | --- | --- |
| 1 | 推杆 / 摇杆 v3 进产品，关节按飞控状态每帧写 | `cockpit/adapter/CockpitAssemblyRig.kt` |
| 2 | 推杆底座槽前后两条行程刻度（红=越界 / 黄=降档） | 模型侧（`tools/asset/build_flight_controls.py`），`cockpit/SOURCE.md` §84 记位置 |
| 3 | 中央仪表台双托盘：左六边形地形、右黄色线框飞船（姿态 + 起落架 78°） | `cockpit/adapter/CockpitConsoleTrays.kt`、`cockpit/CockpitTerrainHex.kt`、`cockpit/CockpitShipWire.kt` |
| 4 | 三分类抓握 + 3 s 长按闸 + 调试后门（`cockpit grab/move/release`） | `cockpit/CockpitGrab.kt`、`cockpit/adapter/CockpitFixtureGrab.kt` |
| 5 | 房间遮挡（CPU 可见性，墙矩形 + 九点采样，全挡才藏） | `room/occlusion/RoomOcclusion.kt`、`cockpit/adapter/CockpitOcclusionRig.kt` |
| 6 | 模拟器取证与两份单测 | `cockpit/CockpitDomainTest`、`room/occlusion/RoomOcclusionTest` |

## 2. 关键结论（可直接引用）

- **摆位是固定坐标**：`CockpitLayout` 里 `(0,0,−0.98)` / `(±0.46,0,−0.84)`，相对 Stage 原点。
  理由：扫描面在模拟器与真机不是同一张，锚过去会让三件相对位置随机漂。
  代价：玩家走动后三件留在原地（"座舱跟随"是另一条需求）。
- **遮挡只能做到"整件"**：平台 `UnlitMaterial` 只有 `setDepthWrite`，颜色一写就盖住真实房间。
  现有实现是"九点全被墙挡才隐藏"，家具（桌柜）不在遮挡体里。
- **调试抓握必须有冻结位**：模拟器输入恒为空，产品路径每帧会把调试写入清掉（BUG-0252）。

## 3. 未完成 / 下一轮入口

| 优先级 | 事项 | 前置 / 说明 |
| --- | --- | --- |
| P1 | 舷窗（边框）、三维星图（白桌）、传送门（门框）接锁定抓握 | 三个宿主每帧重写位置（星图跟地板、舷窗/门锚墙面），需先加"被抓时暂停重定位"的闸 |
| P1 | 平移关节出画的**逐块像素**判定 | 现在只有回读（`滑架z=−0.0350m`）。按 `design/flight-controls-model-motion.md` §8 两步法补同机位 A/B：滑架区变化、未被滑架遮挡的底板区 0 变化 |
| P2 | 家具级遮挡 | 需要在房间扫描时留一份网格三角形副本（现在是"用完就丢"） |
| P2 | 中央屏画面 | 前置未验：`WindowContainer` 能否与 Stage 同屏（`cockpit-systems.md` §5.3）；退路 = 3D 面 + 贴图（望远镜 `SceneCaptureComponent` 已跑通） |
| P3 | 抓握后落盘（重启还在新位置） | 目前只在运行时；`PortholeEditorHost` 的存档链路不涉及三件 |

## 4. 怎么复测（模拟器）

```
.\tools\debug\send-command.ps1 "cockpit status"
.\tools\debug\send-command.ps1 "cockpit lever 0"      # 滑架 z = +0.0350
.\tools\debug\send-command.ps1 "cockpit lever 1"      # 滑架 z = −0.0350
.\tools\debug\send-command.ps1 "cockpit stick 18 18"  # 对角极限，姿态显示平滑跟随
.\tools\debug\send-command.ps1 "cockpit gear off"     # 托盘起落架折起
.\tools\debug\send-command.ps1 "cockpit grab console"
.\tools\debug\send-command.ps1 "cockpit move 0 0 -3.5"  # 搬过前墙
.\tools\debug\send-command.ps1 "cockpit release"        # 之后 status 应报 遮挡=1 件隐藏
.\tools\debug\send-command.ps1 "cockpit grab console"
.\tools\debug\send-command.ps1 "cockpit move 0 0 3.5"   # 搬回
.\tools\debug\send-command.ps1 "cockpit release"        # 遮挡=0 件隐藏
```

判据：`cockpit status` 必须含 `关节=就位`、`托盘=地形+飞船(`、`抓握=`、`遮挡=` 四段。

## 5. 索引结账

本轮新增文件 / 类 / 函数：`app/src/main/java/com/spacetraveler/room/occlusion/RoomOcclusion.kt`、
`app/src/main/java/com/spacetraveler/cockpit/adapter/CockpitOcclusionRig.kt`、
`app/src/test/java/com/spacetraveler/room/occlusion/RoomOcclusionTest.kt`，
以及 `DebugCommand` 的 `CockpitGrab/CockpitMove/CockpitRelease`。
`python tools/index/build_index.py --check` 结论：`[ok] 索引校验通过`（退出码 0，2026-12-03）。
索引：`files.md` 补 5 行（`RoomOcclusion.kt` / `CockpitOcclusionRig.kt` / `RoomOcclusionTest.kt` 等）、
`modules.md` 新增 `cockpit` 行；`symbols.json` 重生成（含此前未结账的改动，files 1165 → 1255）。

## 7. 验证状态

索引校验：已通过（2026-12-03）。全量单测：`:app:testDebugUnitTest` 0 失败。

## 6. 注意事项（会坑下一次的）

- **v3 部署参数不通用**：真实米 + 底面中心 + scale 1，不要套 Tripo 版的"最长轴归一到 1.0"。
- **杆位语义**：0.5 = 零速（关节 `z = 0`），初始值不要设 0。
- **摇杆只写旋转**：球心 `0.086` 在节点 `matrix` 上，写位置会把杆挪走。
- **限位只夹一处**：功能层权威，模型层只 `coerceIn` 兜底。
- **每帧直写**：不累乘四元数、不记上一帧。
- **模拟器取证**：C20（改状态不刷新截图）/ C69（半幅帧）—— 用 `shot.py --burst` 筛帧。
