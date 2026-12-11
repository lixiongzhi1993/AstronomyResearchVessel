# 检查点 01：真机全场景采集（本体 + 地表）

- run-id：`2026-12-10-2030-8`
- 设备：PICO Space Pro `PB3110MGLB140225B`，无线 adb `192.168.31.124:8020`，HTTP 命令口 `http://192.168.31.124:8766/cmd?c=`
- 命令工具：`docs\emulator\pico-sdk\platform-tools\adb.exe`（务必 `-s 192.168.31.124:8020`）；`pico-cli` 在 PATH

## 1. 当前计划与状态

| ID | 优先 | 状态 | 任务 |
| --- | --- | --- | --- |
| T1 | P1 | **done** | F 行星系 BGM 真机采集 |
| T2 | P1 | **done** | D 出舱/地表采集 + BUG-0344 A/B |
| T3 | P1 | todo | G/H 媒体通道（浏览器 / 3D 视频） |
| T4 | P1 | todo | C 天体接近瓶颈分解 |
| T5 | P1 | todo | 汇总读数 + 更新 perf 文档 + 索引 |

## 2. 已完成的工作（含证据）

### T1 F 行星系 BGM（`真机已验证`）

- `audio.bgmRender` = **32573.064 ms（32.57 s）**，`1440000 帧`。计划文档写的 2–4 s ⇒ **差 8–16 倍**。
  日志：`12-10 20:30:44.383 STAR-MUSIC: 渲染完成 system=gravity 1440000 帧 用时=32.573s`
- `audio.bgmPull` 179 次，均 **0.010 ms**，最大 0.041 ms ⇒ 拉 PCM 可忽略。
- 渲染线程单核 **81.6–88.2%**；主线程**未被打断**：帧体 8.9–13.8 ms，54.6–84.7 fps，最大帧间隔 44.4 ms。
- 整机 CPU 227–265%（单核口径）；PSS 峰值 544.8 MB（相对基线 +约 99 MB）。
- 触发入口：`sound star <系统id>`（例 `sound star gravity`）。

### T2 D 出舱/地表 + BUG-0344（`真机已验证`）

D 用例读数：

| 配置 | 帧间隔 | fps | 地形tick | 块 | 顶点 |
| --- | --- | --- | --- | --- | --- |
| 热态、全图层 | **22.2/22.2 ms** | 45 | 3.5/4.0 ms | 63/63 | 45423 |
| 出舱后关穹顶/云/飞船/指示器 | 33.3/44.4 ms | 22.5–30 | 3.4/3.8 ms | 63/63 | — |

BUG-0344 今天 3 次复现（全为**冷进程首次出舱 + 全图层**）：

| # | 时间 | pid | 存活 |
| --- | --- | --- | --- |
| 1 | 20:32:15 | 18381 | t+12 s |
| 2 | 20:48:08 | 25214 | t+32 s |
| 3 | 20:51:39 | 31401 | t+4 s 内（地表 Stage 就绪前） |

- 驱动证据（**dropbox 里查不到**，权威源是 stabd）：
  `stabd: gpu recovery: collect diagnostics end, fault_code=0x00A00100 pid=… thread=AndroidUI ctx_type=vulkan dir=/data/syslog/monitor/error_file_zip/stabd_0x00A00100_20261210204808`（另两个：`…20261210203215`、`…20261210205139`）
- **关键 A/B（唯一存活路径）**：出舱后 **1.5 s 内**关掉 `dome/cloud/ship/indicator`（只留 terrain）⇒ 存活 72 s+。
- **热态重出舱 + 全图层**也存活（64 s+，22.2 ms）⇒ 崩溃只发生在冷进程首次出舱。
- 崩溃前迹象：帧间隔从 22.2 ms 恶化到 44.4/155.6 ms，随后进程消失。
- 未定位到**单一**致崩图层（关层必须在地表 Stage 就绪后、崩溃之前，窗口只有约 1–2 s；第 3 次复现里 Stage 根本没就绪）。

## 3. 关键决策与依据

- BUG-0344 的取证命令改为 **`logcat | grep stabd`**，不再依赖 `dumpsys dropbox`（后者今天两次都没记录）。
- D 用例读数采用「热态全图层」为主值（22.2 ms），因为它是产品默认配置；「关层」配置只作 A/B 旁证。
- 不把 BGM 的 32.57 s 判为「功能失败」：它在帧外线程，主线程无损；但**与计划写明的 2–4 s 严重不符**，须建档。

## 4. 不可丢的事实

- **启动闸**：`am start -n com.spacetraveler/.platform.LaunchActivity` 只到「启动游戏」同意页，必须再点一下：
  `pico-cli interact query --package com.spacetraveler -d "192.168.31.124:8020" --format json`
  → 取 `name":"启动游戏"` 的 node → `pico-cli interact perform --node <n> --action-id 16`。
  不点，HTTP 命令口 8766 永远不起。
- **出舱前置**：必须 `landing status` 为 `模式=LANDING 阶段=DOCKED`（不是 `模式=FLIGHT 阶段=DOCKED`），
  否则 `egress` 回「需要先在 T3 贴地带」。取得方式：`landing takeoff` → 等 100 m → `landing start` → 等 21 s。
- **地表 Stage 不支持** `res` / `perf`：读数只能用 `surface world`（含 `帧=(a/b)ms 地形tick=(a/b)ms`）与 logcat 的 `T3-FRAME` / `T3-CLOUD` / `T3-TILED`。
- `surface world <层> off` 在出舱后**约 1 s 内**发会回「不属于飞行类」（分流竞态），需先轮询 `surface world` 直到返回 `SURFACE-WORLD`。
- 截图：`pico-cli capture screenshot --spatial --size 1536x1536 -d <serial> -o <path>`（已存在要加 `--replace`）。

## 5. 卡点与绕过

- **卡点 1（外部）**：BUG-0344 使 D 用例的「冷启动首次出舱」不可测。已绕过：改用热态重出舱采数（存活），
  并把崩溃本身作为结论记录。恢复条件：BUG-0344 修复后重跑冷启动首次出舱。
- **卡点 2（工具）**：模型看不了截图内容（图像未进上下文）。已绕过：改用像素统计 + 文本读数判画面。

## 6. 下一步（按优先）

1. **T3** G/H 媒体通道：`media open` 打不开显示屏 —— 先查 `media status` 与 Gecko/播放器日志，找根因。
2. **T4** C 天体接近：复测 200 km / 15 km 的 `terrain` / `flight` 逐帧重算。
3. **T5** 汇总写文档 + 索引结账。
