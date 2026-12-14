# 修改报告：传送出口换 1 m 台子 + 弹窗只剩「确认」+ 地面回舱光圈

- 日期：2026-12-11
- 触发：用户反馈（当轮原话见 §2 各小节）
- 影响面：设计 · 代码（`egress` / `content` / `tablet` / `interaction`）· 资产（`assets/portal`）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 资产替换 | 程序化三层同心环「圆形出舱盖」，外径 1.20 m / 内盘 0.95 m | `portal/teleport_pad_v1.glb`（2,801 面，水平 1.000 × 0.978 m，高 0.166 m，底面 y=0）；占位环只作降级 | 用户提供 `docs/传送出口.glb` 并要求"做减面处理，水平大小压缩到 1 平方米范围内" |
| 2 | 触发半径 | 出舱 0.45 m 进入 / 0.60 m 退出 | 出舱 0.45 m 进入 / **0.51 m** 退出（= 台子水平最大半径 0.506 m） | "出舱弹窗仅在玩家站在此传送出口范围内才有，出此范围即消失" |
| 3 | 生命周期 | 停靠期间常驻；离场只隐藏 | **降落（`docked`）时刷新在玩家附近地板；起飞（`!docked`）即隐藏并清空摆位**，再降落按玩家附近地面重摆 | "飞船降落到天体上时刷新在玩家附近底面上……起飞时此传送门出口消失" |
| 4 | 交互 | 固定装置，不可搬动 | **自锁定抓握**（`teleport.pad`，握拳 3 s）；拖动 / 放手都夹回地板带，放手高度锁回 `floorYM`（水平放置） | "属于自锁定抓握，移动后放手，自动落到地面水平放置" |
| 5 | 弹窗按钮 | 左「取消」右「确认」 | **只有居中「确认」**；取消方式只有离开触发范围 | "登陆/返回弹窗修改为仅有『确认』按钮，取消方式只有玩家离开传送出口/光柱范围" |
| 6 | 回舱触发 | 笼统写"走进尾部光束区"，地面没有可见光圈 | 地表飞船出现**地面回舱光圈**（内 0.50 / 外 0.60 m，圆心 = 接引光柱落点，贴地 +5 mm）；回舱弹窗 0.55 m 进入 / 0.60 m 退出 | "登陆后，玩家回到飞船后面的光圈内出现返回飞船的确认弹窗" |
| 7 | 回舱取消 | `boardPromptCancelled` 把"这一次走进光圈"永久压掉 | 删除该状态：走出 0.60 m 即隐藏，再走回来重新询问 | 同 #5（取消只能靠离开范围） |

## 2. 每条变更的展开

### 2.1 传送出口换成 1 m 台子

- **原来**：`EgressHatchRig` 用三个程序化同心环（边框 + 金线 + 紫色内盘）拼一个 1.20 m 圆盖，
  没有外部模型。
- **现在**：`EgressHatchRig` 异步加载 `portal/teleport_pad_v1.glb`，挂到 `root` 下的一层
  `padHolder` 上；加载失败 / 未就绪时保留占位环（降级路径不变）。
- **加工**：`tools/asset/process_teleport_exit.py` —— `fast_simplification` 减面（5,948 → 2,801）、
  法线贴图 2048² → 1024²、按**最大水平边**缩到 1.0 m、底面归零、X/Z 居中；
  顶点属性（NORMAL / TANGENT / TEXCOORD_0/1）用 cKDTree 从原网格最近邻回填，UV 不丢。
- **尺寸**：X ∈ [−0.500, +0.500]、Z ∈ [−0.4888, +0.4888]，水平外接矩形 **0.9776 m² ≤ 1 m²**，
  最大水平半径 **0.506 m**，高 0.1659 m。
- **为什么取最大边 1.0 m 而不是面积恰好 1 m²**：用户要的是"1 平方米范围内"，
  最大边压到 1.0 m 后矩形面积必然 ≤ 1 m²，且"1 m 见方"更容易在场景里核对。

### 2.2 出舱弹窗只在台子范围内

- **原来**：0.45 m 进入 / 0.60 m 退出（按 1.20 m 圆盖的内盘口径）。
- **现在**：0.45 m 进入 / **0.51 m** 退出。0.51 = 台子水平最大半径 0.506 m 向上取整。
- **判据**：眼睛（头部）水平投影到台心；迟滞仍然保留，避免站在边界时逐帧闪。

### 2.3 生命周期：降落刷新、起飞消失

- `PortholeEditorHost.advanceCabinEgress`：
  - `!docked` → `setVisible(false)` + `clearPlacement()` + `egressHatchScanToken = -1`
    + 弹窗收起 + `egressPadHost.resetForNextLanding()`（下一次降落允许再加载一次 GLB）；
  - `docked` 且 `spot == null` / 扫描换版本 → 按 `PortalPlacement.defaultHatchSpot`
    在**玩家附近的地板**上重新摆一次（默认正前方 1.2 m）。
- 含义：台子**不是**持久化的固定装置，重启 / 起飞后不会留在旧位置。

### 2.4 自锁定抓握 + 放手落地

- 新增 `EgressPadGrab`（`FurnitureGrabPort`），部位 id `teleport.pad`（`GrabCatalog.teleportPad`，
  `SELF_LOCKING`，3 s），与立式门框的 `portal.frame` 分开，避免"先摸门框再摸台子"被当成同一部位计时。
- 抓握壳：扁圆柱（半径 0.50 m、半高 0.083 m），只有真的摸到台面 / 侧沿才算。
- 拖动：只写预览变换（`previewOffset`）；`commit` 才更新 `EgressHatchRig.spot`。
- 放手：`targetSpot` 只取水平位移并 `PortalPlacement.clampHatchCenter` 夹回
  `floorHalf − 0.55 − 0.05` 的可用带；Y 恒为 `spot.floorYM`。地板放不下 → 写回原位并拒绝。
- 已知取舍：**保留偏航**（用户可以转台子），"水平放置"指的是不悬空 / 不倾斜，不是朝向固定。

### 2.5 弹窗只剩「确认」

- `EgressPromptButton` 只保留 `CONFIRM`；`buttonAt` 只判 0.26–0.74 × 0.60–0.90 的居中按钮。
- `EgressPromptRasterizer` 只画一个居中「确认」。
- `SurfaceStage.advanceBoardPrompt` 删除 `boardPromptCancelled`；`PortholeEditorHost` 删除
  取消相关分支。取消 = 距离超过退出半径。

### 2.6 地面回舱光圈

- `SurfaceShipRig` 新增 `boardingRing`（`ModelEntity` + 共用 `ringMeshModel(内径, 外径)` 几何），
  挂在飞船 `root` 下，位置 = 中间出舱口锚点（含机尾外移量）、Y = 落点地形接触面 − 飞船原点高度 + 5 mm。
- 圆心与 `SurfaceStage.boardingBeaconXZ`（回舱弹窗触发中心）是**同一个落点**。
- 可见性：`hullVisible && 中间槽位点亮`；材质加法浅蓝、双面、不写深度、**不跟光柱强度衰减**。
- 为什么不能沿用光柱强度：玩家站进圈里时光柱会被整体隐藏（`BEACON_INSIDE_RADIUS_M = 0.45 m`），
  而这条圈正是"这里能回舱"的唯一地面标记。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/design/egress.md` | 顶部「现行形态」按 12-11 重写；§2.2.1 新增地面光圈；§3.1–3.4 换资产 / 抓握 / 新半径；§4 状态图；§7 模块表；§8 验收判据；§9 新增 V7–V10；§10 新增四条"不要做" |
| `docs/asset-attribution.md` | §1.1 新增 P（DevPoly3D, CC BY 4.0）；§2.1 逐字声明（含 Modified 行）；§2.3 明细指针；§3 门类行补例外 |
| `app/src/main/assets/portal/SOURCE.md` | 追加"地表传送出口台"一节（来源 / 许可 / 尺寸 / 加工脚本 / 复现） |
| `app/src/main/assets/ASSETS.md` | 标题加入"传送出口台"；新增该资产小节（路径 / 大小 / sha256 / 面数 / 包围盒 / 加载者 / 署名指针） |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `python tools/asset/process_teleport_exit.py` + 独立解析 GLB | 2,801 面 / 9 材质 / 4 贴图 / 水平 1.000 × 0.978 m / 最大半径 0.506 m / 9 个 bufferView 越界 0 | 文件级已验证 |
| `.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.egress.*"` | 退出码 0（更新后的 `EgressPromptTest` / `EgressPromptAffordanceTest` 全过，含新增 3 例夹回用例） | JVM 已验证 |
| 模拟器：台子出画 / 起飞消失 / 抓握落位 / 地面光圈 | 见下方逐条 | `模拟器已验证` |
| 真机：抓握手感 / 观感 | 未跑 | `未验证` |

模拟器逐条（2026-12-11，`emulator-5554`，火星 5 m 停靠）：

| 判据 | 读数 / 日志 | 结论 |
| --- | --- | --- |
| 降落即刷新在玩家附近地板、不卡墙 | `HATCH: 已摆放 中心=(-0.00,-1.46) 地面Y=0.391 离人=1.20m 夹进地板=false 放得下=true` | 通过（椅前 1.20 m、贴地板、无夹取） |
| GLB 真的挂上（不是占位环） | `HATCH: 传送出口 GLB 已挂上（水平 1.00 × 0.98 m，底面 y=0）→ 占位层已隐藏`（首次停靠 4.0 s、二次 6.5 s） | 通过 |
| 弹窗只在台子范围内 | `walk 1.2`（站上台子）→ `HUD_PROMPT: 显示 kind=EGRESS` + `HATCH: 玩家已站进传送出口`；`walk 0`（退回原点）→ `HUD_PROMPT: 隐藏 kind=EGRESS` + `玩家已离开传送出口` | 通过（进入 / 离开各一次，无按钮取消） |
| 自锁定抓握 + 放手落地水平 | `furniture grab teleport.pad` → `furniture move 0.35 0.15 0.25` → `furniture grab off`：`EGRESS-PAD-GRAB: 松手落位 中心=(0.35,-1.21) 地面Y=0.391 … 夹进地板=true 放得下=true` | 通过（抬高 0.15 m 后仍落回 `floorY`，水平位置被夹回地板带内 = 防卡墙） |
| 起飞即消失 | `landing takeoff` → `阶段=FLIGHT`：`furniture status` 的 `可抓=[]`、`furniture grab teleport.pad` 回「现在不可抓（还没建好 / 已收起 / 正在移动）」 | 通过 |
| 再降落会重新刷新 | 下一次 `landing start` 到 `DOCKED` 后再次出现 `HATCH: 已摆放 …` + `GLB 已挂上` | 通过 |
| 地面回舱光圈建出且与触发中心同点 | `EGRESS: 飞船整机已加载 … 光柱=3 光环=3 地面光圈=1`、`飞船整机可见 光柱槽位=[1]`、`SURFACE-WORLD: 光柱落点=(0.00,-0.26)`；实体名 `SurfaceShipBoardingRing` 已实例化 | 实体级通过；**像素级 A/B 未做** |
| 回舱弹窗只在光圈内 | 出舱点就在光圈上 → `BOARD: 已走出光圈，回舱提示武装`；走回 `HUD_PROMPT: 显示 kind=BOARD`；再走开 `HUD_PROMPT: 隐藏 kind=BOARD` | 通过（含"先离开才武装"，落点不会一落地就弹） |
| 单「确认」按钮真的能回舱 | `spatial tap 0 1.72 -1.16` → `HUD_PROMPT: 平台点击 uv=(0.50,0.73) → CONFIRM kind=BOARD` → `STAGE-SWITCH[回舱光束弹窗确认]: 回舱开始 closeStage()` → `开舱内 Stage` | 通过（端到端） |
| 全量单测 | `.\gradlew.bat :app:testDebugUnitTest` = 0 失败（6 891 例 / 1 跳过） | 通过 |
| 索引校验 | `python tools/index/build_index.py --check` 退出码 0（文件 +2 行、`EgressPadHost` / `EgressPadGrab` 探针人写，`symbols` 已重生成；2026-12-11） | 通过 |

## 5. 未决问题

- **光圈在真实地面上的贴合**：目前按"落点地形接触面"给一个水平圆环；斜坡上会不会一侧悬空 / 埋地，
  需要模拟器截图确认后决定是否改成沿法线贴地（未验证）。
- **抓握是否应允许转偏航**：用户只要求"水平放置"，当前保留偏航；若希望朝向固定，
  按 `FurnitureGrabPort.acceptsYaw = false` 一行即可（未决）。
- **资产高度 0.166 m 与"贴地不凸起"**：旧圆盖口径是 ≤ 0.03 m；新台子是用户指定的实体模型，
  不做碰撞，但玩家视线里会有 16.6 cm 台阶（观感项，留待真机判断）。
- **光圈像素级取证未做**：本条只有实体级判据（`地面光圈=1` + 实体名实例化 + 触发中心与光柱落点同点）。
  模拟器截图在本机拿不到可判读的逐帧证据（KB C93 截图管道冻结），要在真机或换机位再补一次 A/B。
- **模拟器长时间反复进出 Stage 会 OOM**（与本次改动无关，已另记 `BUG-0362`）：
  同一进程内连续 4–5 轮「`egress` → `board`」后 Java 堆爬到 191/192 MB、平台调度线程抛
  `OutOfMemoryError` 把进程打死。单项验收不受影响（冷进程单轮全通），但一次会话里做多轮
  进出时每轮读一次 `res status` 的 `Java=`，逼近上限就重启应用。
