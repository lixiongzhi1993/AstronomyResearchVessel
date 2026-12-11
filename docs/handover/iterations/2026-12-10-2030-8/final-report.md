# 自主迭代报告：2026-12-10-2030-8

- 目标：全场景真机性能测试：把 8 个用例的读数全部采齐并落文档
- 生成时间：2026-12-10 21:01:33

## 1. 本轮自主迭代完成的工作

- **T1（P1）F 行星系 BGM 真机采集（含 32.6s 渲染耗时偏差建档）**：证据 audio.bgmRender=32573.064ms(32.57s,计划写2-4s,差8-16倍); audio.bgmPull 179次 均0.010ms 最大0.041ms; 渲染线程81.6-88.2%单核; 主线程帧体8.9-13.8ms/54.6-84.7fps 最大间隔44.4ms; 整机单核227-265%; PSS峰值544.8MB(+99MB); 日志 12-10 20:30:44.383 渲染完成 1440000帧 用时=32.573s
- **T2（P1）D 出舱/地表真机采集：BUG-0344 逐层 A/B 定位 GPU_NO_RETIRE**：证据 D用例读数: 热态全图层 帧22.2/22.2ms=45fps 地形tick3.5ms 63/63块 45423顶点 云GPU合成; 仅地形配置 33.3/44.4ms; BUG-0344 真机3次复现(20:32:15 pid18381 t+12s / 20:48:08 pid25214 t+32s / 20:51:39 pid31401), stabd fault_code=0x00A00100 thread=AndroidUI ctx=vulkan, dropbox查不到; 关键A/B: 出舱后1.5s内关穹顶/云/飞船/指示器=>存活72s, 全图层=>必崩且崩在地表Stage就绪前
- **T3（P1）G/H 媒体通道真机采集：定位 media open 打不开显示屏**：证据 G 浏览器: media open+nav 成功(窗口实际已建 Result=0), 页面像素 1440x767 均亮203, 帧间隔22.4ms p95 22.2 max33.3 帧体16.3ms=44.7fps, GPU 86.1%, 切片 systemCruise8.833 cruiseSurfaceBand5.301 updateHud1.819 furnitureGrab1.452, 兄弟进程 gpu5.5% tab8 4.6%; H 窗口播放 50.1fps/20.0ms/帧体15.7ms; H 沉浸180 88.2fps/11.34ms/帧体0.98ms/非我方10.37ms, video.rebuild 4次均25.3最大55.8ms; 切换源尖峰 305.4ms均/3.3fps/最大1877.8ms; 关键更正: media status 是过期探针(播放页未回写), 窗口其实开着
- **T4（P1）C 天体接近瓶颈分解：terrain/flight 逐帧重算量化**：证据 C 天体接近(地球,同日同机): 200km 帧间隔66.2ms p95 100 =15.1fps 帧体61.9ms, systemCruise54.027 cruiseSurfaceBand50.482 t2Raster28.930(出现129/246帧,出现时55.168); 15km 46.9ms p95 88.9 max444.4 =21.3fps 帧体41.2ms, systemCruise32.682 cruiseSurfaceBand28.786 t2Raster17.952(124/341,出现时49.368) updateHud最大375.101ms; 5m(切T3地形接管) 22.4ms=44.7fps systemCruise8.368 cruiseSurfaceBand5.226; 结论: cruiseSurfaceBand 是接近段唯一主因, t2Raster 隔帧触发, 200km比15km更差
- **T5（P1）汇总全场景读数并更新 perf 文档 + 索引**：证据 docs/perf/2026-12-10-real-device-frame-probe-plan.md 新增 §7 全场景收口: 八用例读数表 + 五条结论 + §7.1-7.7(D用例与BUG-0344 / 切片嵌套更正 / media status过期探针 / G与H复现步骤 / 缺口); §3 补启动闸(启动游戏按钮)与位置设定闸(LANDING+DOCKED)与地表读数口; §6.4 改为首轮vs第二轮对照; docs/perf/README.md 同步; docs/bugs/BUG-0344 补 §3.1图层A/B + 4条复现历史 + stabd取证更正; docs/bugs/README.md 索引行次数1→4并更正判据

## 2. 不可抗力卡点与绕过

- 无

## 3. 已解决卡点

- 无

## 4. 未完成与仍阻塞

- 无

## 5. 上下文检查点

- C1 `ctx-01.md`（threshold）

## 6. 验证与证据缺口

- 所有已完成任务均登记了证据。

## 7. 调研与产物

- 无调研记录
- 账本：`E:\pico\SpaceTraveler\docs\handover\iterations\2026-12-10-2030-8\state.json`
