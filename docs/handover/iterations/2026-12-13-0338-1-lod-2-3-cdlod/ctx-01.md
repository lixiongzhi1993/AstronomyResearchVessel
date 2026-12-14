# 上下文检查点 C1：真机飞行测试暴露三个无缝降落画面缺陷，转入双端优化

- 时间：2026-12-13 03:38
- 触发原因：用户报告真机观感 + 明确要求「总结压缩旧上下文，丢弃旧上下文后继续研究优化」
- 新运行目标：修复三个画面缺陷（见下），遵循「时间换空间 + 内存换算力」原则

## 1. 当前计划与状态（新账本 run-id：2026-12-13-0338-1-lod-2-3-cdlod）

| 任务 | 优先级 | 状态 |
| --- | --- | --- |
| T1 调研三现象根因（bug库+设计+代码定位） | P1 | todo（本轮第一步） |
| T2 天体 LOD 加载跳变修复（分级装载交接不跳变） | P1 | todo |
| T3 天体遮挡背后星辰失败修复（深度遮挡） | P2 | todo |
| T4 CDLOD 地形交接替换可见优化 | P1 | todo |

## 2. 已完成的工作（旧 run 2026-12-12-1743-v3-cdlod-pico-space-pro-r0-r4，已收尾）

- CDLOD v3 单树 R0-R4 全部完成并在**模拟器**验收（单树 runner 替换多阶段、12段顶点噪声
  与 CPU 碰撞同源 32 位 tcHashU32、反照率+径向 Lambert 顶点色、大气三图层+prewarm 预加载）。
  证据与结论见旧 run `final-report.md` / `ctx-05.md`（`docs/handover/iterations/2026-12-12-1743-.../`）。
- **真机飞行测试（本轮会话已授权并跑通）**：火星 100m 起飞 → `route start LAND|地球|30.5|114.3`
  → 行星系超巡 → 绕行门 → SUBLIGHT → APPROACH→DESCENT→DOCKED，最终
  `纬度=+30.5004° 经度=114.2993° 离地=5.0m 着陆=已着陆`。**全程无场景跳变**（no-ship-teleport 机制生效）。

## 3. 用户本次报告的三个缺陷（这是新工作的唯一输入，不要再回读旧对话）

1. **天体模型在一定的距离直接消失，后又加载出来** —— 接近/远离天体时 LOD 档位切换造成
   pop-in/pop-out，无过渡。
2. **天体未成功遮挡背后的星辰，反而显示在天体表面** —— 星辰（星点/星尘/银河带）穿透天体，
   像素归属错误（原则 2）。
3. **地块加载缓慢，仍能看出不同距离下交接替换的过程** —— CDLOD 地形流式加载 + morph
   过渡不平滑，无缝降落不完善。降落后地形完整，降落过程中错乱不完整。

## 4. 关键决策与依据

- **用户明确优化原则**：加载问题 = 时间换空间（降低靠近天体速度）+ 内存换算力（预加载+缓存）。
- **调试环境**：真机 + 模拟器双端；**真机采集数据（logcat/读数），模拟器截图取证**。
- 三个缺陷均为画面状态（P2）问题，但 #1（接近过程不连续）与 #3（过渡）可能触及 P1 连续性。

## 5. 不可丢的事实（写指针，不抄正文）

- 新账本 run-id：`2026-12-13-0338-1-lod-2-3-cdlod`（`docs/handover/iterations/`）。
- 旧 run 结论：`docs/handover/iterations/2026-12-12-1743-v3-cdlod-pico-space-pro-r0-r4/`（final-report / ctx-05）。
- 真机设备 `PB3110MGLB140225B`，WiFi ADB `192.168.31.124:8020`；
  HTTP 命令 `http://192.168.31.124:8766/cmd?c=<命令>`（`tools/debug/send-command.ps1`）。
- 模拟器截图 `python tools/emulator/shot.py <out.png> [--ascii N] [--burst N] [--diff a b]`。
- 全量单测 `.\gradlew.bat :app:testDebugUnitTest`；编译 `.\gradlew.bat :app:assembleDebug`。
- 相关 bug（已修复/观察中，勿重复立档，先复读判断是否复现）：
  - BUG-0359 天体接近消失 / BUG-0147 天体灰白半透明球(GazeConeLod) / BUG-0373 天球层深度反了
    / BUG-0350 LOD换级阻塞T3 / BUG-0361 地形接缝 / BUG-0382 CDLOD morph变形。
- 调试口令：`render tiers status`（天体分级装载）、`render tier`（活跃度分级）、
  `surface cdlod rig status`、`landing status`、`surface where`。

## 6. 卡点与绕过

- 无（真机已授权，本轮真机采集数据 + 模拟器截图双端并行）。

## 7. 下一步（优先级）

1. 读 `docs/bugs/BUG-0382` 与 render tiers 分级装载相关设计/代码，定位三个现象各自根因，
   产出 research 记录（T1）。
2. 按现象逐个在模拟器复现（截图取证），确认是「旧 bug 复现」还是「新 bug」，
   复现则按 bug 规则追加复现历史。
