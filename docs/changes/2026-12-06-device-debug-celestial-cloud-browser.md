# 修改报告：真机调试链路、天体外观算法整合与云层/浏览器方案

- 日期：2026-12-06
- 触发：用户反馈（真机到手、局域网调试端口 8020、云层卡顿）+ 分支算法整合要求
- 影响面：需求 · 设计 · 代码（`compact` / `star` / `tablet/surface` / `porthole` / `surface`）
- 档位：代码整合 `模拟器已验证`（编译 + 5581 项单测）；画面效果 `未验证`；
  真机调试链路 `真机已验证`

---

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 需求新增 | 无线调试端口无约定（历史文档写 8091 / 5555） | 本机约定 **8020**，一条命令开关 | 用户 2026-12-06 分配 |
| 2 | 流程新增 | 无真机调试开关技能 | 新增「开始真机调试」「停止调试」两个技能 + 授权闸规则 | 用户 2026-12-06 要求 |
| 3 | 设计修正 | 中子星射流 = 两层锥面（核 + 鞘），长 48R | 细亮**脊柱**（恒粗、144R）+ 六条**羽丝**（外扩到 5.2R） | 分支第七轮 + 参照图 |
| 4 | 设计修正 | 射流构图半径 48R、包络另算 | 构图半径 = 结构包络（≈180.7R），三者同源 | 分支改造（避免"抵达时射流已暗 30%"） |
| 5 | 需求修正 | 射流在 45° 归零 | 45° 后停在 0.55 近域档（贴脸看得见根部） | 负责人口径 |
| 6 | 设计修正 | T2 光球不吃曝光增益（跨带亮度跳 1.4 倍） | T2 经 `applyDisplayGain` 吃同一档增益 | 分支实测 118 vs 166 |
| 7 | 设计新增 | 无「月面」预置（月亮画成沙丘球） | `PlanetPreset.MOON`（中性灰五段、云量 0、海平面 0） | 分支 2026-12-06 |
| 8 | 需求修正 | 地表云走体积/合成天空着色器 | **几何视差贴图云**（世界锚定的多层云壳） | 用户要求 + 真机 2.4 fps 实测 |
| 9 | 需求新增 | Full Stage 内无法看视频/网页 | 规划应用内浏览能力（先视频，后网页） | 用户 2026-12-06 要求 |
| 10 | 文档新增 | — | 两份设计文档 + 本报告 | 本轮 |

---

## 2. 每条变更的展开

### 2.1 无线调试端口 8020 + 两个技能

- **原来的设计**：`docs/testing/real-device-debugging.md` §1.4 推荐 Android 16 的
  TLS 配对（`adb pair`），对旧式 `tcpip` 持保留态度，端口无约定。
- **新的设计**：经典 TCP 模式、端口 **8020**，由
  `tools/device/wifi-debug.ps1 -Action start|stop|status` 一键开关；
  技能 `real-device-debug-start` / `real-device-debug-stop` 负责流程与判据，
  授权闸规则 `real-device-debug-gate.mdc` 负责"什么时候允许开工"。
- **为什么改**：用户明确分配 8020；TLS 配对在 Wi-Fi 掉线时会被系统自动关掉开关，
  而经典 TCP 端口在 `adb start-server` 之后可由脚本幂等重建。
- **影响**：`tools/device/wifi-debug.ps1`（新）、`tools/device/README.md`、
  `docs/testing/real-device-debugging.md` §1.4 / §9、
  `docs/knowledge-base/pico-device/01-connection-and-logs.md` §2。
- **实测**：开 → 关 → 再开全流程通过；关的时候 `service.adb.tcp.port` 回到 `0`。
- **没覆盖的**：Android 16 TLS 无线调试本机未走（仍标 `未验证`）。

### 2.2 中子星射流：锥面 → 脊柱 + 羽

- **原来的设计**：`compact/CompactStructure.kt` 的锥面中心线（16° 甩尾、`falloff` 亮度），
  `star/JetMesh.kt` 用 `radiusTan` 建两层锥面，`JetLayer` 用 0.30 的鞘亮度。
- **新的设计**（整份文件来自分支快照）：
  - `CompactStructure`：144R 轴向、蛇形中心线（±0.043 rad，前 55% 不转方位）、
    均匀折点、`emissionLevel` 沿长度"中段恒定 → 亮结 → 末端衰减 → 羽化收 0"、
    羽丝 6 条（`plumeStrandCenter/Radius/Level`，交织 1.7 波、相位错开 1/6 圈）；
  - `star/JetMesh.kt`：脊柱网格，恒粗 0.5R，根部喷口收口到 12%；
  - `star/JetPlumeMesh.kt`（**新文件**）：6 条羽丝合并成一份网格（1 实体 / 1 次绘制）；
  - `star/adapter/JetLayer.kt`：实体改名 `UniverseJetSpine` / `UniverseJetPlume`。
- **为什么改**：参照图里外层不是连续曲面，而是"互相穿插、末端化开的丝"；
  加法混合的锥面无论怎么调半径都是一层硬边漏斗。体积积分在平台上没有入口
  （`gpu-dual-path.mdc`），所以只能靠真几何。
- **影响**：`CompactStructureTest` / `JetMeshTest` 全部改写为新形态的断言；
  `SystemSkyLayoutTest` 的抵达距离改为读 `framingRadii`。
- **没覆盖的**：**画面未截图复核**。羽的相对亮度常量在分支快照里写 0.34、KDoc 推导写 0.18；
  本轮取 **0.18** 并把这层关系写进 `JetLayer.SHEATH_COLOR_SHARE` 的注释
  （0.34 是"同一条视线上叠两条丝"的**结果值**，不是单丝基色比例）。
  仍需模拟器跑一次中子星系统做画面复核（判据：脊柱最亮、丝读成半透明）。

### 2.3 构图半径与射流淡出

- **原来的设计**：`framingRadii`（48）与 `envelopeRadii`（另算）分开；`jetLevel` 在 45° 归零。
- **新的设计**：`framingRadii = structureRadii`（同一个数，≈180.7R）；
  `jetLevel` 在 25°–45° 线性淡到 `JET_NEAR_LEVEL = 0.55` 后**不再归零**。
- **为什么改**：三个数不同源会出现"抵达时结构半角 36°、射流先暗 30%"；
  归零会让射流在 T2 接管（约 59°）之前整条消失，近景只剩一张发光地面。
- **影响**：`SystemSkyLayout.arrivalDistanceAu`（已有实现）与抵达构图；
  T2 接管点的可见性。

### 2.4 T2 光球吃同一档曝光增益

- **原来的设计**：`StarExposure.surfaceGain` 只作用于 T1 圆面（材质基色）。
- **新的设计**：新增 `StarExposure.applyDisplayGain(linear, gain)`（先 sRGB 编码 →
  乘增益 → 解码回线性），`PhotosphereSurfacePainter` 新增 `exposureGain` 参数，
  `SurfaceBandAssembly` 用 `asin(R/d)` 算出增益传进去。
- **为什么改**：分支实测 T1 圆面 118 vs T2 窗面 166（增益 0.55 时），接管那一帧整块亮 1.4 倍。
- **影响**：跨带亮度台阶消失；`PhotosphereSurfacePainter` 的默认参数为 1f，
  其它调用点行为不变。

### 2.5 云层：体积云 → 几何视差贴图云

- **原来的设计**：合成天空着色器里做体积步进（分支的 `GPU_SKY`）。
- **新的设计**：见 [`parallax-texture-cloud-plan.md`](../design/parallax-texture-cloud-plan.md)。
  要点：天空底回到顶点色；云拆成**世界锚定的多层球面壳**（1.5 / 3.2 / 7.5 km，直接取 `CloudLayerSpec`），
  每层一张预烘贴图，视差由**壳的真实半径差**给出；远带合成成一张，近带分层；
  降级链从最高层开始砍。
- **为什么改**：真机实测体积云 2.4 fps、云量置 0 仍 3.4 fps（元凶是着色器本身），
  而顶点色天空 32.7 fps、预烘贴图穹顶 27–35 fps。
- **影响**：这是**方案**，代码一行未动。现有载体开关是 `DebugSwitches.cloudGpu`
  （`cloud` 指令 + `SurfaceStage` 的 `CLOUD · 实现=GPU|CPU` 读数），方案里的
  `CloudRenderMode { TEXTURE, GPU_SKY, VERTEX }` **尚未存在**，是 M1 要新建的组合根开关；
  `VERTEX`（顶点色穹顶 `CloudDomeMesh`）保留为回退档。
- **没覆盖的**：本报告只定方案，**代码未落地**（M1–M4 见该文档 §5）。

### 2.6 应用内浏览能力

- **原来的设计**：无。Full Stage 独占，看视频要摘头显退出。
- **新的设计**：见 [`in-app-vr-browser-research.md`](../design/in-app-vr-browser-research.md)。
  先做视频（投影纯函数 + 自建网格，Media3 解码），网页浏览等平台问号 Q1/Q2 实测后再定。
- **为什么改**：用户明确要求"部分弥补 Full Stage 无法使用其他 app 的缺点"。
- **没覆盖的**：Q1（视频帧 → `TextureResource`）与 Q2（2D 窗口里的 WebView）
  都是 `未验证`，**未开工**。

---

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/testing/real-device-debugging.md` | §1.4 改为 8020 经典 TCP + 脚本；§9 档位表更新为真机已验证 |
| `docs/knowledge-base/pico-device/01-connection-and-logs.md` | §2 无线调试改写（三条硬事实）；§5/§6 同步 |
| `tools/device/README.md` | 加 `wifi-debug.ps1` 用法与端口约定 |
| `.cursor/rules/skill-triggers.mdc` | 新增两个触发词 + 授权闸说明 |
| `.cursor/rules/real-device-debug-gate.mdc` | 新文件（授权闸） |
| `docs/design/parallax-texture-cloud-plan.md` | 新文件（云层方案） |
| `docs/design/in-app-vr-browser-research.md` | 新文件（浏览器调研） |
| `docs/design/README.md` | 索引加两行 |
| `docs/changes/README.md` | 索引加本报告一行 |
| `docs/requirements/index.md` | 「已定」表顶部加 4 行（真机链路 / 射流 / 云层 / 浏览器） |
| `docs/requirements/notes-2026-12-06.md` | 追加第三段（本轮 5 条需求 + 3 条 Agent 改进 + 2 条「已实现未记录」） |
| `docs/handover/handoff-2026-12-06-device-debug-celestial-browser.md` | 新文件（本轮交接，下一轮实现清单在 §3） |
| `README.md` | 状态表「真机验证」改为链路已通；§6 加真机与局域网地址两条事实 |
| `docs/index/files.md` | `JetMesh` / `JetPlumeMesh` / `CompactStructure` / `JetLayer` 与两个射流测试的探针按"脊柱 + 羽"改写 |

---

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `gradlew :app:compileDebugKotlin` | 通过 | 本机 |
| `gradlew :app:testDebugUnitTest` | **5581 项全绿**（含改写的射流测试） | 本机 |
| `wifi-debug.ps1 start/stop/status` | 开 → 关（`service.adb.tcp.port=0`）→ 再开 全通过 | `真机已验证` |
| 无线装包 / 启动 / 8766 / 空间截图 | 均通过（94.75 MB / 9.2 s） | `真机已验证` |
| 中子星射流画面 | **未截图复核** | `未验证` |
| 云层与浏览器 | 仅方案，未实施 | `未验证` |

---

## 5. 未决问题

1. 羽的亮度比例：代码取 **0.18**（注释里写清 0.34 是"两条丝叠出来的结果值"），
   仍需一次画面复核（脊柱最亮、丝读成半透明）。
2. 分支的 `PlanetLimbHalo` 重写（+563/−191）依赖 `DiscParking`，**该文件在分支快照、
   `labs/` 与主项目里都不存在**，因此本轮**没有整合**；需要负责人确认是否还有那份文件。
3. 分支的 7 槽圆面图集（`body_disc_static.bin`，1792×256）与 `MOON` 槽位、
   `BodyDiscAtlasFile` 解码器是一组；本轮的 `PlanetPreset.MOON` 只落了**预置**，
   图集与槽位未接（接它会同时改 BUG-0049 的冷启动烘焙路径）。
4. 分支的 5 层 `CloudLayerSpec`（新增 `MID_HIGH` / `HIGH_TOP`）与着色器常量表
   `CloudDomeShaderParityTest` 是耦合的，本轮**已回退**，留给云层任务一起改。
5. 浏览器 Q1/Q2 两个平台问号未实测。
