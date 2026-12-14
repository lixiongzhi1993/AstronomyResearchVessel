# 交接：宠物蜂鸟 + 平板商城 + 鸟的语言气泡（2026-12-11 晚）

- 日期：2026-12-11（第三份当日交接；前两份：`handoff-2026-12-11-real-device-perf.md`、
  `handoff-2026-12-11-terrain-seam-and-ship-lamp.md`）
- 分支：`feature/tiered-rendering`，本轮 5 个提交已落本地；`save` 远端（`F:/gitsave/.git_SpaceTraveler`）**未 push**
- 会话班次：模拟器开发（`EMULATOR`）

## 1. 变更内容

### 1.1 提交清单（本轮全部代码与资产）

| 提交 | 内容 |
| --- | --- |
| `12339b1` `feat(surface)` | 跨级地形缝合（`TerrainSeamStitch`，边界水密 ≤1 cm + 缝合边裙边 ≤1 m）+ `terrain edges/seam` 取证开关 + 夜面环境光地板 0.06→0.10 + 载具照明灯 `ShipLamp`（GLSL 端口 37/38） |
| `7601797` `feat(store)` | 平板商城 app（珍藏品 / 消耗品 / 天体收藏卡）+ 召唤物落点改「平板旁边、与平板同高」（`placement/StoreDeployAnchor` + `tablet/TabletDeployFrameHost`） |
| `814b7ae` `feat(companion)` | 宠物蜂鸟「小蜂」：饥饿 / 巡视 / 指令 / 手势 / 静音窗、道具抓放、花蜜抽干、鸟的语言气泡、振翅声换真实录音、栖杆缩放 |
| `3e35047` `feat(store)` | 主屏商城图标 + 天体收藏卡回传键前缀（`planet:<index>` / `moon:<name>`） |
| 本次 `docs` 提交 | 本交接 + 需求清单第 3 节 + 需求索引第 12 轮 + 鸟语言修改报告 + 索引结账 + `.gitignore` 排除 `docs/*.glb` |

### 1.2 本轮最后一段（鸟的语言气泡）改了什么

| 文件 | 改动 |
| --- | --- |
| `companion/CompanionUtterance.kt`（新） | 11 句鸟自己的话；`sound` 构造必填、`init` 拒绝 `WING_HUM` ⇒ 「有文本必有鸟叫」由类型保证 |
| `companion/adapter/CompanionSystem.kt` | `speak(utterance)` 成为气泡**唯一写入口**（先 `chirp` 再 `bubble.show`）；删除全部回显玩家指令的写法；静音期内两者都不给；技术故障只进日志；新增 `bird bloom [on\|off]` 与 `status` 的 `状态=` 读数 |
| `companion/adapter/StarNectarRig.kt` | 撤回 `Entity.setEnabled` 实验（SDK 不开放）；只切花瓣 / 花蕊的 `ModelComponent.isVisible`；写入后**回读**，不一致打 `Log.w` |
| `debug/command/DebugCommandParser.kt` | 登记 `bird bloom` |
| `docs/design/hummingbird-companion.md` | 新增 §6.2「气泡文本 = 鸟自己的话」；§10.2 与 §14.5 补本轮判据 |
| `docs/changes/2026-12-11-bird-language-bubbles.md`（新） | 修改报告（口径变更 + 类型保证 + 未决 3 条） |

### 1.3 未入库（有意）

| 路径 | 原因 |
| --- | --- |
| `docs/跃迁特效.glb`（69.5 MB）、`docs/传送出口.glb`（893 KB） | 评估用参考件，产品不加载；`.gitignore` 加了 `/docs/*.glb` 并写明理由与 `git check-ignore` 判据 |
| `tools/asset/candidates/warp_tunnel/`（11.7 MB） | 派生候选件缺来源与许可记录（沿用上一提交的口径，见 `5f0c96a` 提交信息） |
| `tools/asset/candidates/wing_hum/`（1.6 MB） | Freesound 原录音；产物已入库，来源/许可记在 `docs/asset-attribution.md` 与 `build_wing_hum.py` 头注释 |
| `tools/asset/_dump_glb*.py`、`_inspect2..7.py` | 一次性解析试写（按开发人员本轮选择：留在工作区不提交） |

## 2. 开发总结（只写跑过的）

### 2.1 已验证

| 判据 | 结论 | 档位 |
| --- | --- | --- |
| 全量单测 | `BUILD SUCCESSFUL`，6888 项 0 失败 / 1 跳过（750 份测试类结果统计；含新增 `CompanionUtteranceTest` 6 例、`ShipLampTest`、`TerrainSeamStitchTest` 4/4、`StoreDeployAnchorTest` 7 例） | 模拟器 / JVM |
| 气泡与伴音成对 | 日志 `BIRD: 气泡 → 啾！有蜜！（伴 birdChirpHungry，10 s）`、`啾～好甜（伴 birdChirpHappy，10 s）` —— 每次气泡都带一条 `伴 <声音键>` | 模拟器 |
| 花蜜抽干 → 花瓣 / 花蕊消失 | 三次采食吃完 200 点：`NECTAR: 花的状态=凋谢（只剩茎与花托）`；`bird status` 写 `状态=凋谢（只剩茎与花托） 花蜜=0/200.0（已抽干）`；同机位 A/B 差异 2.34% 像素、全落在花头（x≤380 / y 792–1475），掩码内均值 `(59,55,59) → (24,10,6)` | 模拟器 |
| 商城召唤落点 | `store use star_nectar` → `来源=平板旁 浮空=是`，花 `(1.04,1.78,−0.18)` 与平板 `(0.14,1.90,−0.79)` 同高、横向 0.46 m；浮空花仍可采食（花蜜 200→119→0） | 模拟器 |
| 花即时抓握 + 姿态恒平放 | 握拳当帧 `GRABBED 部位=nectar 进度=100%`（无 `CHARGING`）；`furniture turn 90` 回「不跟手腕转」 | 模拟器 |
| 索引 | `python tools/index/build_index.py --check` 退出码 0 | — |

### 2.2 未验证

- **STT**：按开发人员指示暂缓（需真机；模拟器没有麦克风与系统语音服务）。
- 真机：鸟的握拳手感 / 误抓率、振翅音色"像不像"（必须人耳拍板）、商城界面真实点击、
  结构图上拖选、三格间距观感。
- `bird bloom on` 在模拟器上**只恢复组件读数、画面不重绘**（产品路径不走这条）。
- 地形：整幅缝合前后同机位 A/B（C3/C4，截图管道冻结需重建 Stage）、真机读数。

## 3. 未完成工作

1. **真机验收**（需开发人员明确授权，见 `real-device-debug-gate.mdc`）：
   STT 接入（新增一个文本生产者，不改领域层）、鸟的抓握手感、振翅音色、商城触控。
2. **「关于」页署名展示**：`docs/asset-attribution.md` 已备好文本，界面按当轮选择推迟（`about_page=later`）。
3. **地形 P2**（强制 2:1 平衡）等开发人员拍板；见 `docs/design/continuous-terrain-research.md` §7。
4. **`save` 远端未 push**：本轮 5 个提交只在本地。push 需要 `F:` 网络盘可达（断网时不可用）。
5. **AI 通道的 TTS 文本**：接进来后仍受「有文本必有声音」约束；"AI 长回答是否走 3 行 × 9 字气泡"
   需要拍板（见鸟语言修改报告 §5 未决 1）。

## 4. 注意事项

### 4.1 不要做

- ❌ **不要再改花的凋谢状态**：开发人员两次确认「花蜜吃完，花瓣花蕊消失成功」「当前花的状态是
  符合要求的，不需要再改」。`bird bloom on` 只是调试后门，模拟器上不重绘，不要为它引入
  `Entity.setEnabled` 之类不开放的 API（编译期就会 `Unresolved reference`）。
- ❌ **不要把玩家指令写回气泡**：句子只从 `CompanionUtterance` 出；`CompanionCommand.rawText`
  只用于日志与调试回执。
- ❌ **不要绕过 `CompanionSystem.speak` 直接 `bubble.show(...)`**：那会破坏「有文本必有鸟叫」。
- ❌ **不要用平台 `INVERSE_SQUARED` 曲线代替 `CompanionVoice.wingHumGain`**：`soundRadiusLevel`
  语义未核实，改了就写不出"1 m 外一定是 0"的判据。
- ❌ **不要把 `docs/*.glb` 强行 `git add`**：`.gitignore` 里有理由与判据；确需入库时用 `git add -f`
  并在 `docs/asset-attribution.md` 登记来源与许可。

### 4.2 容易踩的坑

- **气泡排版上限 3 行 × 9 全角字**：新句子先跑 `CompanionUtteranceTest`（它锁"不被截断"）。
- **吃与吃完必须不同音色**（`CHIRP_HUNGRY` vs `CHIRP_HAPPY`）：两者相隔数秒先后触发，
  同一条素材会听起来只叫了一声。
- **技术故障不画气泡**：那时鸟不在场，气泡没有挂点。
- **抓放读的是实测包围盒**（`CompanionPropShapes` 的几何中心，不是底面）；换模型要同步改包围盒。
- **`terrain seam off` 改动要 `rebuildAllChunks()` 才生效**（缝合烘在顶点里）。
- **商城召唤物不吸附房间平面**：落点由平板帧给出；平板不在场时才退回旧口径。

### 4.3 真机调试入口（沿用第 11 轮）

`powershell -File tools\device\wifi-debug.ps1 -Action start`（端口 **8020**）→
`tools\device\test-session.ps1 -Action start`；收工 `-Action stop` + `-Action finish`。
**没有开发人员当轮的明确"上真机"指令，不许开工**（`real-device-debug-gate.mdc`）。

## 5. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/design/hummingbird-companion.md` | 新增 §6.2；§10.2 / §14.5 补本轮判据 |
| `docs/changes/2026-12-11-bird-language-bubbles.md`（新） | 本轮口径变更报告 |
| `docs/changes/README.md` | 新报告一行 |
| `docs/requirements/notes-2026-12-11.md` | 追加第 3 节「晚：宠物蜂鸟 + 平板商城 + 鸟的语言气泡」 |
| `docs/requirements/index.md` | 新增第 12 轮一行 |
| `docs/index/files.md` / `modules.md` / `symbols.*` | 新增 `CompanionUtterance`（+测试）文件行、功能链路一行；`symbols` 重生成 |
| `.gitignore` | 新增 `/docs/*.glb`（参考模型不入库，含判据） |
| `README.md` §6 | 无需更新（本机环境事实未变） |
