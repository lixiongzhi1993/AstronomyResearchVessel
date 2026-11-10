# 缺陷知识库（Bug Knowledge Base）

**任何一次调试/修 bug 的第一站。** 先在这里查"是不是旧 bug 又冒出来了"，再决定怎么修。
规则：[`.cursor/rules/bug-knowledge-base.mdc`](../../.cursor/rules/bug-knowledge-base.mdc)。

本目录只放**缺陷**（现象 → 成因 → 修复 → 教训 → 锁）。设计与需求变更在
[`docs/changes/`](../changes/README.md)，现行设计在 [`docs/design/`](../design/README.md)，
一轮会话做了什么在 [`docs/handover/`](../handover/README.md)。三者不互相替代。

---

## 一、查库三步（修 bug 前必做）

1. **按关键词查**：在下面的索引表里找与现象同义的词（用户原话优先）。
   命令：`rg -n "转向.*自转|飞不离|星星.*消失" docs/bugs/`
2. **按模块查**：索引表的「影响模块」列。同一模块反复出问题，先读该模块全部记录。
3. **按症状形态查**：对照「二、症状 → 大概率是哪个 bug」——形态比措辞可靠。

命中即**旧 bug**：按第四节"旧 bug 复现"处理。
没命中即**新 bug**：按第五节"新 bug 建档"处理。
**判断不了**时按旧 bug 处理（宁可多记一次复现，也不要另起一份平行记录）。

---

## 二、症状 → 大概率是哪个 bug

| 你看到的现象（形态） | 先查 |
| --- | --- |
| 位置不动、表面/花纹在转；转向时天体不划出窗外 | [BUG-0001](BUG-0001-sky-body-pinned-in-view.md) |
| 整层东西"消失"（星点 / 星尘 / 深空），但日志说图层都在 | [BUG-0002](BUG-0002-starfield-layers-vanish.md) |
| 摄像机进天体内部 / 球面贴脸 / 越飞越近却不变大 | [BUG-0003](BUG-0003-near-body-inside-camera.md) |
| 到站只剩一个环、"只有虚线环"、中心天体没了 | [BUG-0004](BUG-0004-arrival-only-orbit-ring.md) |
| 运行一会儿 / 待机稍长闪退，日志 `Kill self because of LowMemory` | [BUG-0005](BUG-0005-lowmemory-crash.md) |
| 某类天体"永远不出现"（代理/真球从不激活） | [BUG-0006](BUG-0006-planet-proxy-never-updated.md) |
| 速度压不住：撞停无效、接触后又冲出去 | [BUG-0007](BUG-0007-sublight-brake-noop.md) |
| 数据"数量正常、字段全是假值"；整表偏移 | [BUG-0008](BUG-0008-catalog-record-misalignment.md) |
| 巡航时天体一顿一顿 / 阶跃 | [BUG-0009](BUG-0009-cruise-sky-step.md) |
| 发光面片侧看退化成一条线 | [BUG-0010](BUG-0010-glow-billboard-edge-on.md) |
| 帧率周期性掉、GC 抖动（热循环每帧兆级分配） | [BUG-0011](BUG-0011-surface-view-alloc.md) |
| 调试摆位"起点就不对"，验收数字自相矛盾 | [BUG-0012](BUG-0012-debug-placement-inverse.md) |
| 按钮 / 入口点了没反应，日志里也没有 | [BUG-0013](BUG-0013-open-stage-button-silent.md) |
| 天体半透明、透着星点、边缘有台阶 | [BUG-0014](BUG-0014-body-impostor-semi-transparent-jagged.md) |
| 飞不到地表、停在 100 km、窗外整片贴图、T3/T4 进不去 | [BUG-0015](BUG-0015-touchdown-unreachable.md) |
| 地平线/临边有台阶、天地分界硬切换 | [BUG-0016](BUG-0016-horizon-sampling-alias.md) |
| 跃迁档撞恒星不退、卡在 JUMP_SYSTEM、速度不变、恒星钉前方 | [BUG-0017](BUG-0017-jump-system-no-force-exit-near-star.md) |
| 锁上行星后立刻没了、锁定闪一下、`WARP-TARGET: 清空`、平板/HUD 锁不住行星 | [BUG-0018](BUG-0018-system-bodies-clear-lock.md) |
| 视线离开面板不收起、`自动收起=3/4` 不动、永远到不了 4/4 | [BUG-0019](BUG-0019-hud-auto-collapse-never-triggers.md) |
| 面板在视线上却 `命中=无`、`hud elevation` 后点不中、看着面板点不上 | [BUG-0020](BUG-0020-hud-elevation-offset-pick-mismatch.md) |
| 看不到指向光点、光点不出现、收起按钮/菜单图标点不开、手柄打不开面板 | [BUG-0021](BUG-0021-hud-collapsed-icon-no-ray-and-no-cursor.md) |
| 抓住光球松不开、握持键没反应、面板跟着鼠标没有尽头、`抓球=抓住` 不动 | [BUG-0022](BUG-0022-hud-hub-grab-cannot-release.md) |
| 松手后又被抓回来、松手就收起、面板跑到身后、`整组方位` 自己一路漂、面板每 3.4 s 闪一次 | [BUG-0023](BUG-0023-hud-grab-restick-and-collapse-flap.md) |
| 舷窗从房间外看是黑片 / 背面看不到东西 / 透过窗背面一片黑 | [BUG-0024](BUG-0024-porthole-backside-black.md) |
| `hud hide` 之后飞船模型也没了 / 标定物消失 / 截不了干净图 | [BUG-0025](BUG-0025-nav-anchor-hidden-by-hud-hide.md) |
| 原地转向星尘不转 / 星星是死的 / 转向没有速度感 | [BUG-0026](BUG-0026-star-dust-orientation-frozen-on-turn.md) |
| 删窗后挂载窗数只增不减 / 幽灵窗 / 删了窗还在写变换 | [BUG-0027](BUG-0027-porthole-world-deletion-leak.md) |
| 面板先缩回再滑出 / 动画中途反向跳一下 / 面板闪一下 | [BUG-0028](BUG-0028-hud-portal-reverse-jump.md) |
| 逃逸圈虚线很稀 / 虚线断得太碎 / 实空比例不对 | [BUG-0029](BUG-0029-escape-ring-dash-half.md) |
| 从房间外看窗后再回房间窗还是透明 / 星空不回来 / `closed PortalMaterial` / 换回材质失败 | [BUG-0030](BUG-0030-porthole-stuck-in-glass-on-return.md) |
| 锁定行星后轨道弧不变亮不变粗 / 分不清哪条是"我在去这里" / 首次日志后再无轨道弧日志 | [BUG-0031](BUG-0031-orbit-arc-locked-style-not-refreshed.md) |
| 星尘一阵一阵 / 断断续续 / 周期性 / 不连续流动 / 一顿一顿 / 卡顿 / 像分批刷新 / 条数涨落 / `换网格` 一直涨 | [BUG-0032](BUG-0032-star-dust-pulsing-rebuild-stall.md) |
| 锚点模型跟着轮盘转 / 标定物被转向带走 / 推杆模型自己拧 / 房间跟着转 | [BUG-0033](BUG-0033-anchor-model-rotates-with-wheel.md) |
| 圈的圈不重合 / 逃逸圈偏了 / 转向后圈跑了 / 导航球的圈和天空的对不上 | [BUG-0034](BUG-0034-nav-sphere-world-marker-missing-sky-rotation.md) |
| 拖完标定物航向变了 / 拖一下星空跳回开局 / 抓一下方向就丢 | [BUG-0035](BUG-0035-anchor-drag-writes-calibration-into-flight-attitude.md) |
| 星尘在静止时也有 / 停着也有拖尾 / 没速度却见星尘 / 拖尾不消失 | [BUG-0036](BUG-0036-star-dust-visible-when-stationary.md) |
| 转向太快 / 一碰就转 / 轮盘太灵敏 / 转得发晕 / 调试没收尾 | [BUG-0037](BUG-0037-turn-rate-too-fast-unlocated.md) |
| 星尘松手后还是斜的 / 拖尾不归位 / 停转后倾斜 / 光条不沿飞行方向 / 转向结束后残留倾角 | [BUG-0038](BUG-0038-star-dust-trail-keeps-turn-tilt.md) |
| 星尘拖尾反向 / 侧窗后窗顶窗反向 / 其他方向舷窗转向翻滚反着转 / 星尘与星点不同向 | [BUG-0039](BUG-0039-star-dust-in-place-rotation-not-circulating.md) |
| 原地翻滚星尘不动 / 星尘从前往后 / 星尘图像是死的 / 原地转向斜着往后跑 / 前进翻滚方向不对 / 后退星尘 | [BUG-0039](BUG-0039-star-dust-in-place-rotation-not-circulating.md) |
| 前进星尘消失 / 纯前进没有拖尾 / 只有转向才有星尘 | [BUG-0040](BUG-0040-star-dust-vanishes-on-forward-flight.md) |
| 正对大窗仍无星尘 / 机头对准看不见拖尾 / 窗距大于走廊 FAR | [BUG-0041](BUG-0041-star-dust-empty-when-window-far.md) |
| 斜看小窗看不到星尘 / 小角度斜视 / 贴着小舷窗走一圈就空 / 日志有光条数但画面空 | [BUG-0042](BUG-0042-star-dust-vanishes-on-oblique-small-window.md) |
| 模型金纹糊成脏痕 / 机腹暗淡无金纹 / 发动机口像 3D 扫描（资产观感，非代码） | [BUG-0043](BUG-0043-starship-smudged-gold-and-dark-belly.md) |
| 换了新版资产反而更差（重建后「不像原来那艘船」） | [BUG-0044](BUG-0044-starship-rebuild-worse-than-v1.md) |
| 工具窗口「启动 / 导出」在自检里直接退出、日志一行没有 / `main thread is not in main loop` | [BUG-0045](BUG-0045-gui-tool-cross-thread-tk-variable.md) |
| 在 Blender 里涂了贴图但模型外观没变（画笔落在金属度图上） | [BUG-0046](BUG-0046-paint-canvas-picks-wrong-texture.md) |
| 导航球上的标记闪烁 / 时隐时现 / 转向时闪 / 准星与目标光点重合时闪 / `Need Positions` / `目标箭头网格替换失败` | [BUG-0047](BUG-0047-nav-sphere-target-marker-flicker.md) |
| 导入 glb 后只有白模 / 纹理丢失 / SubCraft 里没有图层 / `only paint layers can be painted` | [BUG-0048](BUG-0048-subcraft-glb-import-loses-texture.md) |
| 弹窗「无响应」/ ANR / 进 Stage 后画面定住几秒 / `Input dispatching timed out` / `SpatialStubActivity is not responding` | [BUG-0049](BUG-0049-anr-startup-porthole-world-creation.md) |
| 删光窗再建之后一降档星点全没了 / 日志说「星点=限额」但窗外没星 / `lightStarPoints` | [BUG-0050](BUG-0050-light-star-points-survive-world-rebuild.md) |
| 降档没生效 / 补建出来的星点永远全量 / 出虚空档后星星变亮一倍 / 两套星点同亮 | [BUG-0051](BUG-0051-sky-layer-visibility-last-writer-wins.md) |
| 全窗休眠时还在掉帧 / 背对全部舷窗仍光栅化曲壳带 / `曲壳带光栅化` 画数不减 | [BUG-0052](BUG-0052-t2-surface-raster-ignores-dormant-tier.md) |
| 删窗 / 挪窗后某扇窗星尘节拍不对 / 逐窗重烘次数报错窗 / `bakeCountOf` 对不上 | [BUG-0053](BUG-0053-star-dust-state-keyed-by-index.md) |
| 窗外星空整片消失 / 几扇窗同时变玻璃 / 平台不给头姿 / 兜底眼位 / 眼位不可信 / `render tier` 全 DORMANT | [BUG-0054](BUG-0054-eye-trust-gate.md) |
| 底部小窗看不到星尘轨迹 / 星尘轨迹偶尔消失 / 时有时无 / 小舷窗里有星点没有拖尾 / 日志有光条数但画面空 / `残移` 大于孔径 / 掉帧星尘消失 | [BUG-0055](BUG-0055-star-dust-slides-out-of-small-aperture.md) |
| 底部舷窗画面完全静止 / 朝下的窗里只有静止星空 / 探针球也不见 / 红像素 0 / `allowClipping` | [BUG-0056](BUG-0056-portal-clipping-horizontal-porthole.md) |
| 飞船不在太阳系地球上空 / 窗口正中有地球但候选是星系团 / 锁定锁到星系团 / `WARP-CANDIDATE` 一直是星系团 / `systemBodyTargetsOf` | [BUG-0057](BUG-0057-system-body-lock-frame-mismatch.md) |
| 轨道线在飞船周围一圈 / 八条轨道叠成一条刺眼黄线 / 分不清哪条是哪颗行星的 / 最亮像素 `(255,254,87)` | [BUG-0058](BUG-0058-orbit-rings-additive-overlap-saturation.md) |
| 地球不在任何轨道线上 / 行星旁边的线断开一截 / 行星附近轨道线亮度为 0 / `nearEyeFade` | [BUG-0059](BUG-0059-earth-not-on-any-orbit-line.md) |
| 平板前面一大块银板 / 界面缩在板子正中 / 屏幕只占板子中间一半 / `Entity.load` 的模型比盒体大一倍 / `SHELL_GLB_RENDER_SCALE` | [BUG-0060](BUG-0060-glb-entity-load-renders-at-double-size.md) |
| 换机后模拟器一闪而过 / 起不来 / `Could not open backing file` / 找不到 `system.img` / `系统找不到指定的路径` / qcow2 里写着旧 SDK 路径 | [BUG-0061](BUG-0061-avd-qcow2-backing-old-sdk-path.md) |
| 脚本跑完了但命令不返回 / 模拟器起来了终端卡住 / 接管道 `Tee-Object` 后一直等 / 日志文件被 qemu 占用 | [BUG-0062](BUG-0062-restart-clean-hangs-when-output-piped.md) |

---

## 三、索引表（**记录一有更新就要同步这张表**）

| ID | 现象关键词 | 一句话现象 | 次数 | 状态 | 回归锁 | 最近验证 |
| --- | --- | --- | --- | --- | --- | --- |
| [BUG-0001](BUG-0001-sky-body-pinned-in-view.md) | 转向天体不动, 天体自转, 飞不离星球, 钉在视野 | 天体停在原方位、只有花纹在转 | **2** | 已修复 · 待真机人眼 | `SkyFrameGeometryTest` · `StarLayerLayoutTest` | 2026-11-03 JVM 97 套 / 951 例 |
| [BUG-0002](BUG-0002-starfield-layers-vanish.md) | 星点消失, 星尘消失, 星星没了, 整层看不见 | 银河带在、星点/星尘整层没有 | **3** | 已修复 · 待真机人眼 | `SkyLayerDrawStyleTest` · `SkyLayerVisibilityTest`（建失败自愈**缺锁**） | 2026-11-03 JVM |
| [BUG-0003](BUG-0003-near-body-inside-camera.md) | 进入天体内部, 球面贴脸, 不变大, 眼净空 0.35 | 近距天体插进房间 / 看不到变大 | **2** | 已修复 · 待真机人眼 | `CelestialDepthCompressionTest` · `StarApproachTest` | 2026-11-03 模拟器日志 |
| [BUG-0004](BUG-0004-arrival-only-orbit-ring.md) | 只剩轨道环, 中心天体消失, 窗数=0, 视直径 0.05° | 到站窗外只有一个环 | **2** | 已修复 · 待模拟器人眼 | `SystemCruiseStateTest` · `StarApproachTest` | 2026-11-03 JVM |
| [BUG-0005](BUG-0005-lowmemory-crash.md) | 闪退, LowMemory, NO_MEMORY, 天球半径 2000, 待机闪退, Kill self, 退出到桌面 | 运行约 5 s / 待机后再进 Stage / 宿主内存顶格时被 SPR `Kill self` | **4** | **观察中** | 无 JVM 锁（平台内存）；冒烟冷启 ≥90 s + 宿主物理可用 > 0 | 2026-11-09 日志 `Kill self because of LowMemory`（无 Java 栈）；冷启后连续存活 >10 min |
| [BUG-0006](BUG-0006-planet-proxy-never-updated.md) | 行星不升格, 看不到行星球, 早退 return | 主星稍远行星代理永不更新 | 1 | 已修复 · 待真机 | 无（SDK 绑定，靠日志） | 2026-11-03 模拟器日志 |
| [BUG-0007](BUG-0007-sublight-brake-noop.md) | 撞停无效, 接触后又冲出去, 同档 setTier | 速度归零写了个空操作 | 1 | 已修复 | `FlightSessionTierTest` | 2026-11-03 模拟器日志 |
| [BUG-0008](BUG-0008-catalog-record-misalignment.md) | 星表错位, 字段假值, int32 面亮度 | 定长记录实际 26 B、文档 23 B | 1 | 已修复 | `CatalogDecodeTest` | 2026-11-02 JVM |
| [BUG-0009](BUG-0009-cruise-sky-step.md) | 巡航顿挫, 天体阶跃, 0.2 s 重建 | 重建真球 → 5 Hz 半角跳变 | 1 | 已修复 · 待模拟器人眼 | `CelestialDepthCompressionTest` | 2026-11-03 JVM |
| [BUG-0010](BUG-0010-glow-billboard-edge-on.md) | 光晕变线, 侧看消失, 法线固定 | 发光面片侧向时面积趋零 | 1 | 已修复 · 待真机 | 无（几何在 SDK 层） | 2026-11-02 模拟器截图 |
| [BUG-0011](BUG-0011-surface-view-alloc.md) | 每帧分配, 2 MB/帧, GC 抖动, T2 掉帧 | 曲壳光栅化每帧兆级临时分配 | 1 | 已修复（30 KB/帧） · 待真机 | `SurfaceViewAllocationTest` · `SeededNoiseScalarTest` | 2026-11-03 JVM |
| [BUG-0012](BUG-0012-debug-placement-inverse.md) | 摆位反解, 89° 落在球内, 眼到窗=0 | 验收脚本与产品公式不同源 | 1 | 已修复 | 无（调试入口，靠人工核对） | 2026-11-03 模拟器 |
| [BUG-0014](BUG-0014-body-impostor-semi-transparent-jagged.md) | 半透明, 无实体, 边缘锯齿, 透出星点, 加法混合 | 远景行星是"发光贴纸"不是实体 | 1 | 已修复 · 待真机人眼 | `BodyImpostorShapeTest` · `SkyLayerDrawStyleTest` | 2026-11-03 JVM 986 例 |
| [BUG-0013](BUG-0013-open-stage-button-silent.md) | 点了没反应, 按钮无效, 返回值丢弃 | 入口无反馈、四态结果无日志 | 1 | 已修复 | 无（UI 入口，靠日志） | 2026-11-01 模拟器 |
| [BUG-0015](BUG-0015-touchdown-unreachable.md) | 飞不到地表, 停在100km, 撞停, 触地, T4进不去 | 防抖间隙当碰撞面，地表永不参与判定 | 1 | 已修复 · 待模拟器人眼 | `SurfaceContactTest` · `TerrainSkyFillTest` · `SurfaceRaycastTest` | 2026-11-03 JVM 98 套件 |
| [BUG-0016](BUG-0016-horizon-sampling-alias.md) | 地平线锯齿, 边缘台阶, 硬切换, 天地分界 | 地/天分界点采样 → 1 纹素宽台阶 | 1 | 已修复 · 待模拟器人眼 | `HorizonAntialiasTest` | 2026-11-03 JVM 1,001 例 |
| [BUG-0017](BUG-0017-jump-system-no-force-exit-near-star.md) | 跃迁撞恒星, JUMP_SYSTEM卡死, 强制退出, 速度不变, 恒星钉前方 | 强制退档只绑 SUPERCRUISE，跃迁档空转 | 1 | 已修复 · 待模拟器人眼 | `SurfaceProximityTest` | 2026-11-03 JVM |
| [BUG-0018](BUG-0018-system-bodies-clear-lock.md) | 锁定后立刻清空, 锁不上行星, `WARP-TARGET: 清空`, setSystemBodies | 每帧刷星体表 ⇒ 每帧作废星体锁 | 1 | 已修复 · 待真机 | `FlightSessionBodyLockTest`（同 id 刷新不清锁 / 列表锁定不被重扫） | 2026-11-03 模拟器端到端 + JVM 1117 例 |
| [BUG-0019](BUG-0019-hud-auto-collapse-never-triggers.md) | 不自动收起, `自动收起=3/4`, 收起为图标日志没有, 四块全超时 | 计时表只装被指着过的槽位 ⇒ 全超时永远凑不齐 | 1 | 已修复 · 待真机 | `HudDeckInputTest.开始计时后四块全超时才一次性收起` | 2026-11-03 模拟器端到端（`HUD 面板收起为图标（视线离开 3 s）`） |
| [BUG-0020](BUG-0020-hud-elevation-offset-pick-mismatch.md) | 命中=无, hud elevation 点不中, 仰角偏移, 看着面板打不着 | 摆位带仰角偏移、命中没带 | 1 | 已修复 | `HudDeckInputTest.仰角偏移必须同时移动命中框` | 2026-11-03 模拟器（`命中=左下·飞行 落点=0.50,0.47`） |
| [BUG-0021](BUG-0021-hud-collapsed-icon-no-ray-and-no-cursor.md) | 指向光点, 光点不出现, 收起按钮, 菜单按钮, 打不开面板, 收起态, 图标 | 收起态只查注视不查手柄，且没有光标实体 | 1 | 已修复 · 待真机 | `HudDeckInputTest.收起态手柄射线指着图标也算命中` · `光标贴在命中点上且角尺寸不随距离变` · `DebugCommandParserTest.hud ray 注入一条手指射线且 off 能关掉` | 2026-11-04 模拟器端到端（`光标=显示(0.95 m 命中) 命中=收起图标` → `HUD 面板展开（指向图标）`） |
| [BUG-0022](BUG-0022-hud-hub-grab-cannot-release.md) | 松不开, 放开光球, 握持键没反应, `抓球=抓住`, 面板跟随鼠标, 整组方位冻结 | 抓球后松手判据几何上不可达（指针相对面板方位差恒为 ±36°），握持键又从未读取 | 1 | 已修复 · 待真机 | `HudDeckInputTest.抓住后扣扳机能松手` · `按住握持指着球立刻抓住且松开握持就松手` · `握持会话里指着面板不会被打断` · `整组方位为零时指着面板的松手判据不可达` | 2026-11-04 模拟器端到端（`hud ray 0 -20` → `抓球=抓住` → `hud release` → `HUD 已松手` / `抓球=未抓`） |
| [BUG-0023](BUG-0023-hud-grab-restick-and-collapse-flap.md) | 松手后又抓住, 松手即收起, 面板跑到身后, `整组方位` 自己漂, 面板每 3.4 s 闪, 盯着球收起 | 松手没有消抖门槛 + 抓取期间跳过的自动收起计时在松手那帧一次性爆掉 + 盯着球不算"看着面板" | 1 | 已修复 · 待真机 | `HudDeckInputTest.松手后必须离开球才允许再抓` · `调试复位之后指着球仍能直接抓` | 2026-11-04 模拟器（`HUD 抓住（指向球 0.3 s）` → `HUD 已松手` → 5 s 后 `抓球=未抓 · 自动收起=0/4 · 面板=展开`） |
| [BUG-0024](BUG-0024-porthole-backside-black.md) | 舷窗背面, 黑片, 黑色不可见, 从房间外看窗, doubleSide | 站在墙外看舷窗是一块黑底（Portal 背面不画，剩下不透明 PortalMaterial） | 1 | 已修复 · 待真机人眼 | `PortholeFaceSideTest`（消抖 5 例）+ `porthole force back` 日志判据 | 2026-11-04 模拟器（`porthole side back → 切到背面/玻璃`；`force back` → `背面玻璃已建立（2 三角形）`） |
| [BUG-0025](BUG-0025-nav-anchor-hidden-by-hud-hide.md) | `hud hide` 藏飞船, 标定物消失, 拍干净图拍不成, anchorVisible & linesVisible | `hud hide` 把锚点模型一起隐藏（本该只收叠加层） | 1 | 已修复 · 待真机 | `NavSphereLayerVisibilityTest`（4 例） | 2026-11-04 JVM 124 套件 0 失败 |
| [BUG-0026](BUG-0026-star-dust-orientation-frozen-on-turn.md) | 星尘不转, 星星是死的, 原地转向, `turn 90`, applyDustField 早退, `A · spinBody` 抵消 | 零位移转向时星尘朝向不更新（先按位置早退，真正原因是参考系取了 `A` 而非 `Δ`） | **3** | 已修复 · 模拟器读数已验证（第 3 次是旧包没装） | `DualFrameTest.原地转向时星尘实体朝向必须改变` | 2026-11-05 模拟器 `实体(−Z)→Stage` 与流向一致 |
| [BUG-0027](BUG-0027-porthole-world-deletion-leak.md) | 挂载窗数只增不减, 幽灵窗, 删窗后还在写变换, 没有 undecorate | 删舷窗后 `PortholeSpace` / `NavSpherePortalLayer` 仍持有已删世界根 | 1 | 已修复 · 待模拟器 | 无 JVM 锁（需 ECS 生命周期）；判据见记录 §6 | 2026-11-04 JVM 编译通过（未上设备） |
| [BUG-0028](BUG-0028-hud-portal-reverse-jump.md) | 面板先缩回再滑出, 动画反向跳, 面板闪一下, 自动收起 3 s 内看回 | 传送门动画中途反向时进度跳回 0 或 1 | 1 | 已修复 · 待真机 | `HudDeckPortalTest`（13 例，含 3 例反向/重复触发） | 2026-11-04 JVM 124 套件 0 失败 |
| [BUG-0029](BUG-0029-escape-ring-dash-half.md) | 逃逸圈虚线稀, 断得太碎, 实空 1:3, DASH_SEGMENTS - 1 | 每个虚实周期少画一条，统计函数复制同一处 `- 1` 自证一致 | 1 | 已修复 · 待模拟器人眼 | `NavSphereGeometryTest.逃逸圈每个虚实周期画满开段数` | 2026-11-04 JVM 124 套件 0 失败 |
| [BUG-0030](BUG-0030-porthole-stuck-in-glass-on-return.md) | 回到房间还是透明, 星空不回来, 不复原, `closed PortalMaterial`, 换回材质失败, toGlobal | 换侧把 `PortalMaterial` 写回窗面时它已被平台回收；缓存键又先记账后写入，失败后永久跳过重试 | 1 | 已修复 · 待真机人眼 | `PortholeFaceMaterialKeyTest`（4 例）+ `porthole force back/auto` 往返像素 A/B | 2026-11-04 模拟器端到端（往返两轮逐像素 0.000）+ JVM 125 套件 1230 例 |
| [BUG-0031](BUG-0031-orbit-arc-locked-style-not-refreshed.md) | 锁定后弧没变, 锁定高亮不生效, 不变亮不变粗, 首次日志后再无轨道弧日志, `orbitArcTargetsChanged` | 锁定只换样式不换角度，重建判据只比角度；两位账本又在比较前被写掉（空壳 `if` + `Int.MIN_VALUE` 哨兵） | 1 | 已修复 · 待真机人眼 | `OrbitArcTargetsTest.锁定状态变化必须重建轨道弧` · `账本自己记账，锁定与解锁都各重建一次` · `直接记账的路径不会被下一帧重复重建` · `OrbitArcMeshTest.锁定目标的弧既更亮又更粗` | 2026-11-04 模拟器（`轨道弧样式翻转 → 首条=锁定(亮 0.18°)`）+ JVM |
| [BUG-0032](BUG-0032-star-dust-pulsing-rebuild-stall.md) | 一阵一阵, 断断续续, 周期性, 不连续流动, 一顿一顿, 卡顿, 像分批刷新, 条数涨落, `换网格` 一直涨, `replaceWithMeshModel` 5600 顶点, 残余双计, 重生聚簇 | #1：每 25 ms 全量上传 5600 顶点（单次 53–64 ms，超预算 8 倍）。#2：残余算在重烘**之前**（烘完那一帧多叠 0.9 m / 5.7°）+ 重生只落在走廊远端 15%（全粒子同速 ⇒ 薄片，条数 160↔17） | **2** | **观察中**（#2 已修 · 待真机人眼） | `StarDustRigTest.烘完那一帧该窗残余必须为零` · `StarDustRigTest.前进时每窗条数必须恒等于预算` · `StarDustFieldTest` | 2026-11-05 JVM：烘完残余 = 0、前窗条数 400 帧恒等于预算；模拟器装包 6 窗全部装上 |
| [BUG-0033](BUG-0033-anchor-model-rotates-with-wheel.md) | 锚点模型跟着轮盘转, 标定物被转向带走, 推杆模型自己拧, `navAnchorAttitude`, updateNavSphere | 模型朝向直接读 `FlightState.attitude`（轮盘就在改这个量） | 1 | 已修复 · 待真机 | `NavAnchorPoseTest`（含 `anchorGripAllowed` 5 例） | 2026-11-04 模拟器（模型 `方位=0.0°` 恒定、`与飞船差=55.2°`；飞行中 grab 被拒） |
| [BUG-0034](BUG-0034-nav-sphere-world-marker-missing-sky-rotation.md) | 圈不重合, 逃逸圈偏了, 转向后圈跑了, 导航球和天空对不上, `Quat.identity()` 写圈 | 导航球上的圈用天球方向却按单位四元数摆位，漏了天球旋转 `R`（天球层那条圈是乘了 `R` 的） | 1 | 已修复 · 待真机人眼 | `NavSphereLayerVisibilityTest`（圈的四元数 = `skyRotation`） | 2026-11-04 JVM 126 类 1261 例 |
| [BUG-0035](BUG-0035-anchor-drag-writes-calibration-into-flight-attitude.md) | 拖完标定物航向变了, 星空跳回开局, 抓一下方向就丢, `resetAttitude` 写回 | 拖动以模型姿态为基准算完，又把结果当飞行姿态写回 ⇒ `A := δ·Δ`，丢掉轮盘累积的航向 | 1 | 已修复 · 待模拟器人眼 | `DualFrameTest.抓握标定保持 R 逐分量不变` · `抓握标定后 A = R⁻¹Δ` | 2026-11-04 JVM 126 类 1261 例 |
| [BUG-0036](BUG-0036-star-dust-visible-when-stationary.md) | 静止也有星尘, 停着也有拖尾, 拖尾不消失, `INTENSITY_BASE`, `STREAK_LENGTH_M` | 速度为 0 时星尘仍有 16% 亮度、1.2 m 长的拖尾（底亮度写死、拖尾长度不随速度收） | **2** | 已修复 · 模拟器读数 `亮度=0.00`（第 2 次是旧包没装） | `StarDustFieldTest.静止时亮度必须为零` · `原地转向时亮度必须大于零` · `悬停时最暗 飞行时变亮` · `停稳后几何仍然在` | 2026-11-05 模拟器 静止 30 s `活动度=0.00 亮度=0.00` |
| [BUG-0037](BUG-0037-turn-rate-too-fast-unlocated.md) | 转向太快, 一碰就转, 轮盘太灵敏, 转得发晕, 调试没收尾, `YAW_RATE_RAD_PER_SECOND` | 实测满行程 2 s 转角 `0.8101 rad ≈ 46.42°`，落在设计窗口内 ⇒ 非调试残留、非常数偏大，属手感取舍（H4 输入饱和仍待设备读数闭合） | **2** | **已测量 · 手感取舍**（未改常数，待拍板） | `FlightDynamicsTest.满行程 2 秒的偏航转角落在设计区间内` | 2026-11-05 模拟器 dt 校验（心跳间隔 2.000 s）+ 旧包报告 |
| [BUG-0038](BUG-0038-star-dust-trail-keeps-turn-tilt.md) | 星尘还是斜的, 拖尾不归位, 停转后倾斜, 拖尾歪了, `turnTilt`, `applyDustField` | 停转后星尘拖尾保留转向期间累积的倾角（满舵 8 s 实测 22.69°）；成因是累积的 `spinBody` 只增不减且被乘进朝向。已改为**瞬时**偏斜（`turnTilt`） | 1 | 已修复 · 待真机人眼 | `StarDustFieldTest.松手后偏斜必须精确归零` · `纯滚转不改变拖尾朝向` · `DualFrameTest.转向时拖尾偏离流向 松手后必须回到流向` | 2026-11-05 模拟器：转向中 17.65°，松手后 0.00° |
| [BUG-0039](BUG-0039-star-dust-in-place-rotation-not-circulating.md) | 原地翻滚星尘不动, 星尘从前往后, 星尘图像是死的, 原地转向斜着往后跑, 前进翻滚方向不对, 后退星尘, 侧窗方向不对, 后窗方向不对, 侧窗反向, 后窗反向, 顶窗反向, 星尘与星点不同向, 两簇光条, `StarDustRig`, `StarDustWindowFrame`, `residualRotation` | 拖尾 = `−(v+ω×p)` 单值场。**现行 P1**：一份 Stage 粒子、每窗固定球裁剪烘网格、实体不再乘窗旋。复现 #3 用架构消掉 A/B/C 方向链 | **3** | **已修复 · 待真机人眼** | `StarDustFieldTest` · `StarDustRigTest` · `StarDustDirectionSenseTest`（D1–D3） | 2026-11-05 JVM 全绿；真机六向未复验 |
| [BUG-0040](BUG-0040-star-dust-vanishes-on-forward-flight.md) | 前进星尘消失, 纯前进没有拖尾, 只有转向才有星尘, 裁剪球空, 走廊重生 | P1 粒子只出世界球才重生；纯前进冲到船尾仍在球内 → 前窗裁剪空 → 重烘 0 条。改为平移走廊约束 + 远端重生 | **1** | **已修复 · 待模拟器人眼** | `StarDustForwardVisibilityTest.纯前进两秒后前窗光条数不得塌缩` | 2026-11-05 JVM 通过；已装包待人眼 |
| [BUG-0041](BUG-0041-star-dust-empty-when-window-far.md) | 正对大窗无星尘, 机头对准仍看不见, 窗距, 走廊 FAR, 窗外半空间 | 走廊 FAR=3.8 短于真实前墙距；玻璃外侧半空间裁掉全部粒子 → 正对前进光条=0。**2026-11-05 结构性修复**：走廊 / FAR / 裁剪球删除，粒子改在孔径视锥里养，深度改为相对玻璃度量（成因消失） | **1** | **已修复 · 待模拟器人眼** | `StarDustRealRoomForwardVisibilityTest`（整墙窗 ≥ 预算−1 · 0.5 m 舷窗 ≥ 40 · 每条都在视锥内） | 2026-11-05 JVM 通过 |
| [BUG-0042](BUG-0042-star-dust-vanishes-on-oblique-small-window.md) | 斜看小窗无星尘, 小角度斜视, 绕小舷窗移动就空, 包围盒越界, `STAR_DUST_HALF_EXTENT_M`, `planeDepthM`, 贴墙斜视 | 视锥深度沿**墙法线**量（玻璃外 0.8–3.0 m），斜视时按 `1/垂直距离` 放大成 8–27 m 沿射线距离 ⇒ **89–100% 光条越出网格包围盒 `(5.0,3.4,5.6)`**、65–83% 越出 10 m 天球（同型于 BUG-0032 根因 C：盒偏小被提前剔除）。条数日志仍显示 40，故极易误判成"粒子没生成"。**2026-11-05 修复**：深度带加**离眼半径上限 8.5 m**（近深在逼近时 0.8→0.15 保底不空）+ 包围盒改按实际顶点现算 | **1** | **已修复 · 待模拟器人眼** | `StarDustObliqueApertureTest`（49 眼位不空 · 头部在孔径视锥内 · 离眼 ≤ 8.5 m · 盒半跨不发散 · 风挡预算不变 · 远窗硬边界） | 2026-11-05 JVM 通过（全量 1292 条）· 人眼待看 |
| [BUG-0043](BUG-0043-starship-smudged-gold-and-dark-belly.md) | 金色纹路模糊, 脏东西, 陈旧, 底部暗淡, 缺少金纹, 3D扫描, 发动机口糊, hull_v1, goldRatio, p05V | starship/hull/v1 由单张参考图一次成型：贴图把参考图的阴影与脏点一起抄进 albedo，机腹无装饰线、p05V 0.149；几何背面靠推断，发动机口只能靠贴图暗示。**2026-11-05 修复**：素模四视图 multiview-to-model（detailed）重建 + 独立 models/texture（面积约束提示词）得 hull/v2；仰视 p05V 0.149→0.208、侧视 goldRatio 0.0020→0.0739、meanV 0.338–0.451→0.466–0.729。PBR 路线实测更差（金纹全丢、暗部死黑、体积 5 倍）已弃用 | **2** | **观察中（修复被否决，2026-11-06 回退到 `hull/v1`）** | 无 JVM 锁（资产外观）；用 iew_stats.py 阈值（机腹 p05V ≥ 0.18、侧视 goldRatio 3%–10%）+ 人眼复测 | 2026-11-05 本机查看器同会话对照 |
| [BUG-0044](BUG-0044-starship-rebuild-worse-than-v1.md) | 不如初版, 效果不如, 找回初版模型, 重建更差, `hull_v2`, `multiview-to-model`, 素模重建, 层次丢失 | 按 BUG-0043 的路线重建 `hull/v2` 后，`view_stats` 四项指标全绿（侧视 `goldRatio` 0.002→0.074、仰视 `p05V` 0.149→0.208、`meanV` 0.34→0.47–0.73），但用户判定整体不如初版。根因：① 几何从**素模**四视图重新推断，凹槽 / 环带高低差 / 面板分块只剩轮廓信息，被平滑；② 贴图按新几何重画，金线画在平面上而非嵌在凹槽里；③ 验收口径错位——四个指标只描述「亮度 / 金色面积 / 边缘高频」，不描述「还是不是原来那艘船」。**2026-11-06 回退**：现役回到 `hull/v1`，v2 / v3 / anchor 标 `rejected` 留在 `out/` | **1** | **已回退 · 根因未消除** | 无 JVM 锁（资产观感）；判据 = 新旧**同角度并排**人眼比对，`view_stats` 仅作定位 | 2026-11-06 本机查看器并排比较 |
| [BUG-0045](BUG-0045-gui-tool-cross-thread-tk-variable.md) | main thread is not in main loop, RuntimeError, `blender_path.get()`, `paint_mode.get()`, 双击没反应, 自检直接退出 | `BlenderGLB` 的工作线程里读 `tkinter.Variable`。`mainloop()` 在跑时 Tcl 会 marshalling，人工点按钮看不出来；主线程不在 mainloop 时（自检 / 单测）必抛 `RuntimeError`，`--noconsole` 下表现为「进程直接退出、日志一行没有」。**2026-11-06 修复**：界面状态抄成 `_blender_path_value` / `_paint_mode_value` / `_export_mode_value` 三个普通字段（`trace_add` 在主线程同步），工作线程只读它们 | **1** | **已修复** | `gui_selftest.py` 第 5 步（工作线程真跑取贴图）；另加 `--guismoke` / `--opensmoke` / `--selftest` / `--texsmoke` 四条退出码 | 2026-11-06 `gui_selftest.py` 五步全过 + 冻结 exe 四条自检全过 |
| [BUG-0046](BUG-0046-paint-canvas-picks-wrong-texture.md) | 画了没变化, `image_paint.canvas`, `TEX_IMAGE`, 金属度图, roughness, 画布指错, 涂错图 | `_enter_paint_mode` 用「材质里第一个 `TEX_IMAGE` 节点」当画布，节点顺序不代表语义。多贴图模型（`hull/v1_mr.glb` 底色 + MR）上有概率把画笔指到 MR 图：涂色不改变外观，还会静默破坏金属度 / 粗糙度通道。旧资产只有一张贴图，缺陷被数据结构掩盖。**2026-11-06 修复**：新增 `_trace_image()`（沿 Separate Color / Normal Map 往上追）与 `_image_roles()`（按 Principled 槽位打角色），画布优先取 `base_color` | **1** | **已修复** | `selftest.py` 第 7/8 步（画布名必须带 `roles=['base_color']`）；`gui_selftest.py` 第 5 步走同一路径 | 2026-11-06 Blender 5.4 实测 `canvas_roles=['base_color']`，两条自检全过 |
| [BUG-0047](BUG-0047-nav-sphere-target-marker-flicker.md) | 导航球闪烁, 时隐时现, 转向时闪, 准星与目标光点重合, 准星也闪, `Need Positions`, `目标箭头网格替换失败`, `INVALID_CONTENT`, 每帧重建 | **① 第 1 版（日志级）**：目标跨进可见范围 ⇒ `targetBadges` 空 ⇒ 空几何送 `replaceWithMeshModel` 必失败（`Need Positions`）；失败不记账 ⇒ 每帧重试（实测 3,540 条）。转向时又按"量化档位"比方位 ⇒ 边界上每帧翻档；且换网格是原地改写正在被画的那份（房间 + 6 窗共用）。**② 修复**：空集只 `HIDE`、方位比对"已烘进网格的真实值"（0.75°）、箭头双缓冲 + 窗内侧同帧切、失败 500 ms 冷却。**③ 复现 #2**：`Need Positions` 归零但**准星也闪** ⇒ 另有共用原因。**2026-11-06 零改动 A/B 五组定位**：房间里**没有墙几何**（关镜像后窗孔内全没、窗孔外可见），唯一遮挡是舷窗 Portal 窗面（离眼 3.2–4.7 m）；球半径 5 m > 眼到窗面时，窗孔内那份被窗面挡掉、只能靠窗外侧镜像层，窗孔外由房间侧画 —— 两条渲染管线在窗孔边界不互补 ⇒ 整块闪 / 消失（位置平滑，不是丢帧）。判定量 = `球半径` vs `眼到窗`，不是绝对半径。**修复**：线条 `setDepthTest(false)` + 默认不建镜像层，可见性回到单一路径（代价：锚点飞船模型不再能挡线，用户 2026-11-06 已接受） | **3** | **已修复 · 待模拟器人眼** | `RibbonRefreshPolicyTest`（18 例，锁换页判定，**不锁现象**）；现象判据见记录 **§11.2**（`半径` vs `眼到窗`） | 2026-11-06 修复后 `compileDebugKotlin`/`installDebug` 通过、启动日志 `NAV: 窗外侧镜像 已停用`、`nav aim window` 后 `准星↔窗心=0.0°`/`眼到窗=3.23 m`/`半径=5.00 m`（修复前必闪条件）；人眼待复核 · JVM 135 套 1339 例 0 失败 |
| [BUG-0048](BUG-0048-subcraft-glb-import-loses-texture.md) | 只有白模, 白模, 纹理丢失, texture 丢失, 导入 glb 没贴图, `baseColorTexture`, `Import texture set as a fill layer`, `only paint layers can be painted` | SubCraft v0.2.1 的 `load_gltf`（`crates/mesh/src/import.rs`）把 `gltf::import` 返回的 `_images` **直接丢弃**，只取 POSITION / NORMAL / TEXCOORD_0 + 材质名 ⇒ 内嵌 `baseColorTexture` 永远不进图层，视口纯白、Layers 空。**第二个误解点**：新建 fill layer 后直接刷会被拒（`only paint layers can be painted`）—— fill 只能靠 Color 行的图片/程序化源。**修复（操作步骤，非改码）**：`extract_texture.py` 抽出 `*_albedo.jpg`（分类器 `crates/assets/src/texture_maps.rs:56` 认 `albedo`→BaseColor）→ Layers 工具栏 image 图标（`Import texture set as a fill layer…`）；投影默认就是 UV `scale 1 / rot 0 / offset 0`（`crates/doc/src/fill.rs`） | **1** | **已修复 · 待真机** | 无 JVM 锁（外部 GUI）；判据 = 抽出图与内嵌字节同哈希 + 人眼，见记录 §6 | 2026-11-06 `hull_v1_albedo.jpg` 与内嵌 SHA-256 逐位相同；SubCraft 导入器行为读源码确认，一键建层**未实跑** |
| [BUG-0049](BUG-0049-anr-startup-porthole-world-creation.md) | 无响应, ANR, not responding, 弹窗, 进 Stage 卡住几秒, `Input dispatching timed out`, `SpatialStubActivity is not responding`, `Waited 5000ms for FocusEvent`, `am_anr`, `user request after error`, 六窗同帧 | `PortholeScene.sync()` 在**一次调用**里给全部 6 扇窗建 ECS 几何：每窗一次 `MeshResource.createSphere`（10 m 星空球）+ 窗面 + 4 条边带网格，全部**原生同步在主线程**。暖机 ≈0.9 s，冷启动/高负载时数秒 ⇒ 越过 WindowManager 的 5 s 输入派发超时（`FocusEvent`）⇒ ANR 弹窗；点「关闭」则 `user request after error` 杀进程。**栈位置会漂**（球 / 窗面 / 边带三处轮流），但都在 `sync` 同一条同步链上。**2026-11-06 已定位；2026-11-06 深夜 Phase 1 已实施 A（分帧建窗）+ B（星空球网格共用）**，单帧最坏 5448→966–1407 ms、两次冷启动 `am_anr` 0；**2026-11-07 凌晨 Phase 1.5（三份图层网格每帧一份）+ Phase 3（6 世界收成 1 个共用世界）已落地**，第 1 扇建窗 **100 ms**、第 2–6 扇 **0 ms**，单帧最坏降到 **787 ms**，见记录 §4.3；C 懒建未做 | **15** | **已修（Phase 1 / 1.5 / 3）· 观察中** | `PortholeBuildQueueTest` 5 条（排队语义）；主线程时间预算仍只能靠 `am_anr` 为零 + `FRAME:` 帧探针 + 日志「建窗耗时」判 | 2026-11-06 `dumpsys activity lastanr` + `bugreport` 的 15 份 `/data/anr` 记录（subject 全同、7 份主线程栈）· 暖机逐窗 95–190 ms；2026-11-06 23:38 Phase 0 打点：单窗建世界最高 **5448 ms**（"其余"5003）、窗面最高 **2008 ms**，两处尖峰独立 ⇒ "一帧一扇"不充分；Phase 1 后两次冷启动：单帧最坏 **966–1407 ms**、其余 **60–154 ms/扇**、`am_anr` **0**；2026-11-07 00:55 冷启动：建窗 100/0/0/0/0/0 ms、首帧 **685 ms**、第二帧 **787 ms**、稳态 54–57 fps、`am_anr` **0** |
| [BUG-0050](BUG-0050-light-star-points-survive-world-rebuild.md) | `lightStarPoints`, 删光窗再建, 星点整体消失, 世界内容档=LIGHT 但没星, 对已销毁实体 setEntityVisible | `lightStarPoints` 挂在 `PortholeSpace` 而世界引用挂在 `SharedUniverseWorld`：删光窗拆世界后字段仍非空 ⇒ 降档时判成"轻量层已就绪"，隐藏全量星点、去点亮**已销毁实体**，`setEntityVisible` 静默失败，日志仍打 `星点=限额`。**2026-11-07 修复**：引用挪进 `SharedUniverseWorld`（`SkyRig` 只代理），世界一拆引用随之消失 | **1** | **已修复 · 待模拟器人眼** | 无 JVM 锁（ECS 生命周期）；判据见记录 §6（删光→重建→`force b` 后仍要看得见星点） | 2026-11-07 架构审查 + `compileDebugKotlin`/`testDebugUnitTest` 1412 例全绿；端到端待跑 |
| [BUG-0051](BUG-0051-sky-layer-visibility-last-writer-wins.md) | 降档没生效, 补建后星点永久全量, 出虚空档星星变亮一倍, 两套星点同亮, `applyWorldContentTier`, `attachSkyLayers`, `setStarCatalogVisible` | 三层可见性由三处各写一半（降档函数只在档位**变化**时写 / 补建挂层写一次后无人收敛 / 虚空档开关直接写 `visible` 覆盖档位维度）⇒ 结果取决于"谁最后写"：降档期间补建出来的全量星点永久可见；出虚空档时全量 + 限额**同时**可见（同星画两遍）。**2026-11-07 修复**：判定抽成纯函数 `skyLayerVisibility`，`applyWorldContentTier` 成为唯一写者并幂等收敛，补建 / 虚空档切换都走它 | **1** | **已修复 · 待模拟器人眼** | `WorldContentTierVisibilityTest` 6 例（四档组合 + "两套不同时可见"全组合 + 幂等） | 2026-11-07 JVM 1412 例全绿；补建 / 虚空档往返人眼待跑 |
| [BUG-0052](BUG-0052-t2-surface-raster-ignores-dormant-tier.md) | 全休眠还掉帧, 背对全部舷窗仍光栅化, `曲壳带光栅化` 画数不减, `rig.dormant` 没进判据, 15–20 ms 白花 | `showSurfaceView` 的逐窗判据只有「外周 / 非外周」二分，不认 `rig.dormant`（C 档）：Portal 已关、窗面是玻璃的窗照样每 200 ms 光栅化一次 15–20 ms ⇒ 6 窗全休眠时白烧 0.3–0.5 个核。**2026-11-07 修复**：判据抽成纯函数 `surfaceRasterDecision`（休眠 → 无贴图 → 外周双判据 → 注视 200 ms），新增 `surfaceDormantSkipCount` 读数；顺手修掉 `now - Long.MIN_VALUE` 溢出 | **1** | **已修复 · 待模拟器读数** | `SurfaceRasterThrottleTest` 5 例 | 2026-11-07 JVM；`Δ画≈0 / Δ休眠跳过≈5 Hz×窗数` 的模拟器读数未跑 |
| [BUG-0053](BUG-0053-star-dust-state-keyed-by-index.md) | 删窗后星尘节拍不对, 挪窗星尘跳一下, `bakeCountsByWindow` 对不上窗, `syncWindowTracking(count)`, 下标当身份 | 逐窗状态（`secondsSinceBake` / `bakeForced` / `bakeCountsByWindow`）按下标跟踪，且只在"窗数变了"时按**前缀**复制 ⇒ 删掉中间那扇窗后后面各窗整体继承前一扇的状态（节拍错位、遥测报错窗）；"窗数不变但换了窗"直接早退 ⇒ 新窗继承被顶替者的状态且不脏。**2026-11-07 修复**：`StarDustWindowFrame` 带 `windowId`，`syncWindowTracking` 按 id 重排（同 id 继承、新 id 标脏） | **1** | **已修复 · 待模拟器人眼** | `StarDustRigWindowIdentityTest` 3 例（删窗重排 / 同下标换窗 / 顺序不变不重置）+ 既有星尘回归族 | 2026-11-07 JVM 1412 例全绿；删窗后节拍读数待跑 |
| [BUG-0054](BUG-0054-eye-trust-gate.md) | 眼位不可信, 兜底眼位, 平台不给头姿, 零值占位, 窗外星空整片消失, 几扇窗同时变玻璃, `render tier` 全 DORMANT, E1, E3, 恢复防抖, 分级暂挂 | 判档的输入（眼位 / 前向）没有"是否可信"维度：`currentEyePositionM()` 无头姿时静默返回旧值（启动时 = 原点 + 1.6 m），`currentViewerPose()` 给 `Vec3.FORWARD` 兜底，两者被直接拿去判档 ⇒ 夹角超 69° 的窗被判 C 档、**真的关掉 Portal**。**2026-11-07 修复**：新增闸门 `shouldEvaluateActivityTiers(eyeTrusted)`，`cullInactiveWindows` 的 `eyeTrusted` 为**必填**参数；不可信 ⇒ 全部按 A 档 + 清历史 + 打降级日志；组合根一次采样绑定眼位/前向/可信；读数加 `眼位=可信 / 不可信（分级停用）`，未判过的窗显示 `未判`。**同日加固（E3）**：闸门升为三态 `EyeTrustGate`，恢复判档需连续可信 0.4 s（下降沿仍 0 延迟），读数加 `眼位=恢复防抖中 x.xx/0.40 s`，新增注入入口 `render trust drop` | **1** | **已修复** | `EyeTrustGateTest` 9 例（不对称防抖）+ `WindowActivityEyeTrustTest` 4 例 + `WindowActivityCullingTest` | 2026-11-07 JVM 1425 例全绿；模拟器注入 `render trust drop` 跑到 `DISTRUSTED → RECOVERING(0.00/0.40 s) → TRUSTED`，`RECOVERING` 那一帧 6 窗仍全 A 档；真机观感 `未验证` |
| [BUG-0055](BUG-0055-star-dust-slides-out-of-small-aperture.md) | 底部小窗看不到星尘, 小舷窗有星点没拖尾, 光条数有画面空, `残移`, `residualTravelM`, `secondsSinceBake`, 掉帧星尘消失, 每帧一扇, 孔径预算, 插队重烘 | 星尘几何按孔径裁剪后，两次重烘之间被**整块刚性平移** `9 m/s × 距上次重烘秒数`；模拟器帧间隔 1000 ms ⇒ 地面窗（孔径 0.60×0.40 m）残移 **9–18 m**，整块被推出开口 ⇒ 孔里一条都没有（`光条数=40` 仍正常）。横向流（侧/顶/底/后窗）最脆，前风挡因位移沿视线轴、孔径大而撑住。**已修**：A 残移/残转按孔径预算限幅 + B 位移超预算的窗插队重烘（仍每帧一扇）；1000 ms 本身是模拟器窗口未前台的平台节流（KB C43）。**复现 #2（2026-11-09）**：正常 37 fps 下仍复现 —— 预算 `孔径半尺寸 × 4` 与插队门槛 `pressure > 1.0` 恰好把最大残移 0.800 m 判成"正常"，而地面窗开口只有 0.40 m ⇒ 70–100% 时间整束在开口外；另发现 `secondsSinceBake` 用未截断 dt、纯轴向流不受 1 m 硬上限约束（**2026-11-09 均已修 + 各加一锁**，主因仍待拍板） | **2** | **观察中**（#2 已定位；F/G 已修） | `StarDustApertureCoherenceTest`（6 条，含 F/G 两条新锁）+ `StarDustRigTest` 全绿；**旧判据 `残移 ≤ 孔径半尺寸 × 4` 已被复现 #2 推翻，新判据应为 `残移 ≤ 孔径半尺寸`** | 2026-11-09 模拟器（37.2 fps、3 扇活跃窗）：地面窗 `残移=0.150–0.800 m` vs 开口 `0.300×0.200 m`、顶窗 `0.300–0.750 m` vs `0.280×0.280 m`；`亮度=0.66`/`实体=6`/`光条数=40` 恒定 ⇒ 排除亮度与图层缺失；G 修复后后窗 `残移` 544 m → **0.894–1.000 m**；JVM 150 套件 1461 例 |
| [BUG-0056](BUG-0056-portal-clipping-horizontal-porthole.md) | 底部舷窗完全静止, 没有星尘轨迹, 朝下的窗里只有静止星空, 探针球也不见, 红像素 0, `allowClipping`, `PortalComponent`, Portal 裁剪, 窗内只剩天球, 近场内容整层被裁 | 平台 `PortalComponent.allowClipping` 默认 `true`，在窗面放一块裁剪平面，把 Portal 世界的**近场内容整层剔掉**（星尘 0.8–8.5 m、窗外的探针球都不画），只剩 10 m 天球 ⇒ 窗外"完全静止、没有星尘轨迹"；朝下的地板窗最直观，所以先在底窗上被发现。数据层一切正常（`光条数=40`）。停泊态亮度本来就为 0（设计），只在飞行 / 转向时暴露。**已修**：挂 Portal 时 `allowClipping = false`（Portal 渲染的是另一份只有天球 / 天体 / 星尘的世界，舱壁不进这条管线，关裁剪无副作用） | **1** | **已修复 · 待真机人眼** | 无 JVM 锁（要平台 Portal 光栅化）；判据：红探针**整帧**红像素 > 0 + `starDustRenderProbe` 读数（实体/网格/位置/休眠） | 2026-11-07 模拟器 A/B（红探针 + `tier jump_system` + `lever 1`）：裁剪开 整帧红像素 **0**；裁剪关 **35,716**；前风挡侧副作用低于噪声地板（0.494 / 1,587 vs 0.527 / 1,839 px）；修复后 `窗#5(id=6) 光条数=40 平均拖尾 0.88–1.03 m 亮度=0.66 残移 0.45→0.80 m`；JVM 1429 例 0 失败 |
| [BUG-0057](BUG-0057-system-body-lock-frame-mismatch.md) | 飞船不在太阳系地球上空, 候选是星系团, 锁定锁到星系团, `WARP-CANDIDATE`, `systemBodyTargetsOf`, `SystemSkyLayout`, `SystemSkyFromCruise`, 显示约定角距, 物理角距, 8° 瞄准锥, 轨道线=0 | 星体锁定方向由 `systemBodyTargetsOf` **自己按 `SystemSkyLayout`（显示约定：行星 1.6°–34° 均分）重算**，而超巡时窗外画的是 `SystemSkyFromCruise`（按船位 + 半长轴的物理位置）⇒ 同一颗行星两套方向相差 10° 以上，8° 瞄准锥必然落空：开局地球就在窗外正中（日距 1.000 AU / 地距 123 362 km / 地球半角 2.96°），候选却是 8000 光年外的星系团。以前没炸是因为跃迁抵达与调试摆位都是 `R = I`（天球系 ≡ 房间系）。**已修**：`systemBodyTargetsOf(system, bodies, 观测距)` 改为接收**这一帧真正要画的那份 `bodies`**，9 个调用点全部传同源列表；顺带给 `refreshOrbitRings(force=true)` 补 `markDrawn`（`轨道线=0` 与每帧重建） | **1** | **已修复** | `SystemBodyTargetsTest`（新增「开局船头对地球能锁到地球」+「物理方向 ≠ 显示约定方向」两条锁） | 2026-11-08 模拟器：`OPENING … 天体=9 轨道线=8 地球半角=2.96°`、`WARP-CANDIDATE: 地球（行星） 可锁=true`、`face body 2 → 金星`、`face star → 星系团`、正前方 ~100 px 圆面在 `face star` 后消失；JVM 全量通过 |

| [BUG-0058](BUG-0058-orbit-rings-additive-overlap-saturation.md) | 轨道线在飞船周围一圈, 八条轨道叠成一条, 黄色饱和, 刺眼黄线, 分不清哪条是哪颗行星, `(255,254,87)`, 加法混合, 共面轨道, 同一个大圆 | 八条轨道共面、船又几乎在黄道面上 ⇒ 船在 6 条轨道圆内侧时每条都投成**同一个大圆**，加法混合按条数线性叠加 ⇒ 5–6 条重合线把 R/G 一起顶到 255。**已修**：`bandWeightOf` 按"投影覆盖整圈的条数"做重合归一（远景亮度 = 1/条数），只有覆盖整圈的线参与归一，锁定的那条不归一；外加行星 ±14° 就近高亮以便区分 | **1** | **已修复 · 待模拟器人眼** | `SystemOrbitRingsTest.重合归一 同一个大圆上的合计远景亮度不超过一条线` · `重合归一系数随船外移而变大` | 2026-11-08 模拟器：`轨道线已装上 条数=8 段数=1946`；截图近饱和黄色像素 1269 → **0**，峰值 `(255,255,139)` → `(255,237,139)` |
| [BUG-0059](BUG-0059-earth-not-on-any-orbit-line.md) | 地球不在任何轨道线上, 行星旁边的线断开, 行星附近亮度 0, `nearEyeFade`, 近距剔除, 22 万 km, 粗采样跳变, 165°, 星球被剔除 | 地球轨道线上靠近船的那一段被**两套机制同时**判成不可见：近距剔除 `0.15% × a = 224 396 km`（开局船距地球仅 123 362 km，采样点亮度恰为 0）+ 240 点均分时"船正下方"那一段方向跳变 165° 被整段丢弃。**已修**：删掉近距剔除，改为按相邻夹角二分加密（>4° 加密，最多 +240 点 / 7 轮），只有跨船舷那对（>6°）才压 0 | **1** | **已修复 · 待模拟器人眼** | `SystemOrbitRingsTest.地球落在一条可见的轨道线上` · `可见段的相邻夹角不超过断线阈值` | 2026-11-08 模拟器：段数 1920 → **1946**（近弧加密确实发生）；JVM 12 例全过（最近可见采样 < 8°）；人眼未验 |
| [BUG-0060](BUG-0060-glb-entity-load-renders-at-double-size.md) | 一大块银板, 界面缩在中间, 屏幕只占板子一半, 平板太大, `Entity.load`, `loadSuspend`, `SHELL_GLB_RENDER_SCALE`, 1790 px, 895 px | `Entity.load` / `loadSuspend` 加载的 glTF 在现代码世界里按 **约 2 倍**渲染：同一份 0.624 m 的几何，`createBox` 建出来与 0.608 m 的 Compose 面板等大（895 px），GLB 却是 1780 px ⇒ 界面缩在巨大银板正中。GLB 顶点数据与 `validate_glb` 读数都对（±0.312 / ±0.216 / ±0.0059），漂的是加载路径。**已修**：壳体实体 `scale = 0.5`，面板作为子节点反向 `scale = 2`（局部 z 偏移放大到 0.014）保持面板真实 60.8 × 41.6 cm；碰撞盒半尺寸同步乘 0.5 | **1** | **已修复** | 无 JVM 锁（要平台渲染）；判据：壳体屏上足迹 = 面板足迹 × 1.026 ± 5% | 2026-11-08 模拟器：修复后壳体与面板同为 **895 × 506 px**，平板区平均色 `(56,78,107)`（Compose 深色界面）；JVM 全量通过 |
| [BUG-0061](BUG-0061-avd-qcow2-backing-old-sdk-path.md) | 换机起不来, 模拟器一闪而过, `Could not open backing file`, 找不到 system.img, `系统找不到指定的路径`, qcow2, backing file, relocate-avd-paths | AVD 的 `system/vendor.img.qcow2` **头里**写死源机器 `E:\AndroidDev\pico-sdk\...` 的 backing file，重定位脚本只改 ini/txt 扫不到二进制头。**已修**：`qemu-img rebase -u` + 脚本新增 qcow2 段（顺带修 `Pico.ini` 的幂等） | **1** | **已修复** | 无 JVM 锁（工具链）；判据：两条 `backing file` 都落在仓库 `pico-sdk` 下 + 重定位连跑两次输出 `0 个文件 / 0 行` | 2026-11-10 模拟器：修后 `boot_completed=1`、`pm path` 有输出、app 前台、截图 2064×2208（mean 85 / var 7412）；故意改回旧路径 → 脚本 `2 个文件 / 2 行`，再跑 `0 / 0` |
| [BUG-0062](BUG-0062-restart-clean-hangs-when-output-piped.md) | 脚本不返回, 卡住, 管道, `Tee-Object`, `*>` 重定向, 等不到 EOF, qemu 继承句柄, 260 s | `restart-clean.ps1` 的四个阶段与完成行都打印了，但**调用方捕获输出时**偶发不结束：`Start-Process -RedirectStandardOutput` 只改子进程 stdio，挡不住后代继承调用方可继承句柄，qemu 握着写端 ⇒ EOF 不来。上一轮的修复只解决了"占着控制台"那一面 | **2** | **观察中** | 无 JVM 锁；判据：接管道连跑 10 次，每次 ≤30 s 返回且日志可独占打开 | 2026-11-10 模拟器：4 次中 2 次 >300 s 不返回；拿到"日志文件被模拟器进程树独占"的证据；未做结构性修复 |

> 「次数」= **同一现象被独立报告或独立复现的次数**，不是根因条数、不是修改次数。> 状态只有六种：`已修复` / `已修复 · 待模拟器人眼` / `已修复 · 待真机` / `观察中` / `已测量 · 手感取舍`（量完数字、判定不是缺陷，是否改设计待决定）/ `已关闭（无法复现）`。

---

## 四、旧 bug 复现：只追加，不新开

1. 打开命中的记录，在**「复现历史」**表末尾追加一行：
   日期 · 环境（模拟器/真机/单测）· 触发条件 · **为什么上次的修复/锁没拦住** · 本次与上次的差异。
2. 「次数」+1；若状态从"已修复"退回，改成 `观察中` 并写明回退原因。
3. **次数 > 2（即第 3 次起）强制**：为该 bug 补 BDD/TDD（纯函数抽出 + 场景命名），
   并把它的测试加进「复测清单」，**每次编译后都跑**。
   第 2 次不强制，但只要能写成纯函数锁，就当场补 —— 这类"顺手补"的锁在本项目拦截过多起回归。
4. 同步更新本文件索引表的该行（次数 / 状态 / 最近验证）。
5. 在交接文档里写一行"旧 bug 复现 + 本次根因"，不要另写一份长文。

**反复复发的判定**：同一现象在**三个不同日期**出现，或同一文件/同一函数被同一类修复改过三次
→ 不再接受"再修一次"，必须改为结构性修复（统一入口 / 类型约束 / 移除可选路径），
并在记录的「教训」里写清"为什么局部修复无效"。

---

## 五、新 bug 建档

1. 复制 [`TEMPLATE.md`](TEMPLATE.md) → `BUG-XXXX-<英文短横线主题>.md`；ID 顺延，**永不复用、永不删除**。
2. 必填：现象（含**用户原话关键词**）、复现条件、根因、修复、验证档位、踩坑教训、复测清单。
3. 修复前先写一条能失败的测试（或写明"本 bug 无法在 JVM 表达，用何判据复测"）。
4. 修复后必须给出：`模拟器已验证` / `真机已验证` / `未验证` 三档之一，**不许把"官方文档写了"当验证**。
5. 在本文件第二节「症状表」与第三节「索引表」各加一行。

---

## 六、每次编译后的复测（硬要求）

```powershell
# 1) 全量单测（当前基线：150 套件 / 1461 例 / 0 失败，2026-11-09）
.\gradlew.bat :app:testDebugUnitTest

# 2) 次数 > 2 的 bug 的锁（按记录里的「复测清单」逐条跑）
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.universe.SkyFrameGeometryTest"

# 3) 索引（改了 .kt 就要结账）
python tools/index/build_index.py --check
```

无法在 JVM 表达的（内存、人眼观感、真机输入），按记录里的**冒烟复测清单**做，
并把结论与日期写回该记录的「验证历史」。**没跑就不要写"已验证"。**

---

## 七、与其它文档的分工

| 文档 | 记什么 | 谁写 |
| --- | --- | --- |
| `docs/bugs/**`（这里） | **缺陷**：现象 → 成因 → 修复 → 教训 → 锁 → 复现历史 | 修 bug 的人，修完当场写 |
| [`docs/changes/**`](../changes/README.md) | **设计/需求变更**：从什么改到什么 + 为什么 | 改设计的人 |
| [`docs/design/**`](../design/README.md) | **现行**设计（只写"现在是什么"） | 改行为时同步 |
| [`docs/handover/**`](../handover/README.md) | 一轮会话做了什么、剩什么 | `handoff-session` 技能 |
| `docs/knowledge-base\` | **平台事实**（模拟器/SDK/赛事） | 见 `shared-knowledge-base.mdc` |

一次修复如果**同时**改了设计（例如为了让角径可达而改公式），两份都要写：
`docs/bugs/` 记现象与根因，`docs/changes/` 记设计改动，互相链接。

---

## 八、不要做

- ❌ 修完不建档（"下次再补"= 一定不会补）
- ❌ 旧 bug 复现时新开一份记录（次数就丢了，永远触发不了 BDD/TDD 门槛）
- ❌ 把"我改好了"当验证（必须写判据与档位）
- ❌ 把 `docs/changes/` 的修改报告当 bug 记录用（那里没有复现次数与教训）
- ❌ 为了让索引表好看而删记录 / 合并不同现象的记录
- ❌ 只改记录不改索引表（下次查不到）


