# 上下文检查点 C5：R3 大气+预加载完成验收，转 R2 遗留（dFdx 法线）+ R4 真机

- 时间：2026-12-13 01:30 后
- 触发原因：主题切换（R3 收尾 → R2 遗留调研 + R4 准备）
- 运行目标：无缝登陆 v3 单树 CDLOD，自主迭代完整实施（R0→R4）

## 1. 当前计划与状态

| 任务 | 状态 | 说明 |
| --- | --- | --- |
| T1 R0 复审 | done | |
| T2 R1 单一树 MVP | done | |
| T3 R2 频带分解 | done | 遗留：dFdx 片元法线未做（径向 Lambert 替代）；反照率是通用状态色（非气候档） |
| T4 R3 大气+预加载 | **done** | 本检查点完成验收 |
| T5 R4 真机全流程 | todo | **需要真机授权**（当前无授权指令） |

## 2. 已完成的工作（含证据）

### R3 验收结论（本检查点新增，全部模拟器已验证）

### 2.1 大气层三图层
- 眼心天穹（D 层）+ 体心临边光晕（A 层）+ 太阳盘，实现并建件：
  `HALO: 临边光晕已建件 贴图=256² 外径比=1.16`、`T3-SKY: 地面天空穹顶模型已建`、
  `SUN-DISK` 日志。
- 高度曲线互补淡入（`AtmosphereLayerFade`：60→120 km smoothStep，穹+晕恒=1），
  经**新增 CDLOD-ATMOS 读数**验证三个采样点：
  - `land 5` → `大气=穹=1.00 晕=0.00`
  - `land 90000` → `大气=穹=0.50 晕=0.50`（smoothStep 中点精确）
  - `land 150000` → `大气=穹=0.00 晕=1.00`

### 2.2 预加载 prewarm
- `CdlodSurfaceRig.prewarm()` 已落地，两个触发点（都早于进 2°）：
  - 进系统即触发（`PortholeEditorHost` ~19625：`systemId != null && !isJump`）
  - 跃迁到站 `predictedLanding` 变化（~20184）
- 实测：`PRELOAD: 任务=CDLOD地形资源 状态=完成 用时=233ms 材质=true 网格=true`，
  进场景 8 s 内完成，远早于进 2°（90 s 级跑道）。D1=Option C 后无烘焙图，材质预热即全部。

## 3. 关键决策与依据

- **D1=Option C（全顶点算，不烘焙低频）**：R2 已定，R0 探针冷编 352 ms < 2 s 预算，
  512² 图集对 band 2 重建误差 RMS 118 m 超 30 cm 同源预算。→ R3 预加载无"烘焙图"项。
- **大气读数取证缺口已补**：CDLOD 路径原本无可 grep 大气读数（`TerrainLayerProbe.note`
  只服务 v2 瓦片流路径）。新增 `cdlodAtmosphereReadout` 字段 + 限流 `Log.i("CDLOD-ATMOS …")`
  （1 s 间隔），`surface cdlod rig status` / `surface gpu status` 末尾追加 `大气=穹=X 晕=Y 太阳盘=亮|收`。
- **prewarm 冷编只付一次**：`prewarmAttempted` 幂等门 + 进程级缓存 `cachedMaterial/cachedMesh`；
  网格/材质 `.toGlobal()` 钉成全局资源（BUG-0112 同机制，防 Stage 切换后 closed）。

## 4. 不可丢的事实

- 账本 run-id：`2026-12-12-1743-v3-cdlod-pico-space-pro-r0-r4`（`docs/handover/iterations/`）。
- `surface cdlod rig on|off|status` 命令在 `PortholeEditorHost` ~9781；`land <高> [行星序]`。
- 大气读数补丁位置：`PortholeEditorHost.kt` ~24248（`cdlodAtmosphereReadout` + `CDLOD-ATMOS` 限流日志），
  字段声明 ~3050，命令读出 ~9781。
- `CdlodSurfaceRig.prewarm()` 在 `surface/cdlod/adapter/CdlodSurfaceRig.kt` companion object ~411。
- 材质参数名：`CustomFunction_Default_7..10`（cameraBody/radiusM/sunDir/bodySeed）。
- 调试通道：`tools/debug/send-command.ps1 "…"`（HTTP 8766）；app 停在 2D 启动界面时用
  `npx pico-cli interact act --package com.spacetraveler --text "启动游戏" --action click` 进门。
- 打包脚本 `tools/asset/pack-shaders.ps1`；bundle `asset://editor-asset.bundle`。
- 模拟器截图：`python tools/emulator/shot.py <out.png> [--ascii N] [--burst N] [--diff a b]`。

## 5. 卡点与绕过

- **R4 真机全流程验证**：需要开发人员每轮明确授权（`real-device-debug-gate.mdc`）。
  本轮无授权 → 不擅自上真机。模拟器能验证的部分（R0-R3）已全部在模拟器完成。
  恢复条件：开发人员说「上真机 / 用真机测」，按 `real-device-debug-start` 技能开链路。

## 6. 下一步（优先级）

1. **R2 遗留：dFdx 片元法线**（P2，v3 §3.4 明确要）：当前用径向 Lambert（连续稳定但不含地形坡度）。
   调研「一份材质只能一个 Custom Function」限制是否有解法（KB 06 §4.0.8 第 3 条）。
   若不可解 → 按 design-first 判定：径向 Lambert 是否已满足 P2 状态正确（现有注释主张满足），
   观感留专门分支。
2. **R2 遗留：反照率气候档**（P2）：`cdBiomeElevation` 是通用状态色，火星应暖尘色而非深水蓝。
   评估是否归「观感」专门分支（第一性原理 §三：配色不判）。
3. **维护索引**：本轮新增 1 字段 + 1 函数体改动，无新增文件/类，`build_index.py --check` 应仍过；
   收尾跑一次确认。
