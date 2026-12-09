# 修改报告：唱片工作室「附近天体 · 收藏」入口落地（任务 O1）

- 日期：2026-12-09
- 触发：用户口述第 3 条 ——「做O1 收藏入口开发」
- 影响面：设计（"谁是附近天体" + 离地读数口径）· 代码（`musicbox` / `tablet` / 平板 UI）

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 产品入口 | 收藏只能靠调试 `music demo` 注入；平板空库提示写着"飞到天体附近按「收藏」"，界面上却没有按钮 | 平板唱片工作室左列顶行：`附近天体：<名> · 离地 <h> [收藏]`；点一下入收藏库 | 用户 2026-12-09 第 3 条；设计 §7.1 / 任务 O1 |
| 2 | 候选口径（新） | 未规定（只有阈值 `altitudeAu ≤ max(20 R, 0.0005 AU)`） | 宿主每帧挑**离地最低**的行星 / 卫星；中心天体不参与 | 设计 §3.1.1（本次补写） |
| 3 | 高度读数 | 用**球面离地**（相对平均半径），且格式 `"%.0f km"` | 有地形时用**扫掠后的真实离地**（与 `status` 同源）；文本走 `NearbyBodyText` 分档 | 见 §2.2 |
| 4 | 横幅可见性 | — | 只在该天体**可收藏**时出现；已收藏时原地换成「已收藏」 | 设计 §7.1 |

## 2. 展开

### 2.1 数据流向（单一来源）

```text
PortholeEditorHost.applyProximity（每颗天体一次）
  └── 本帧离地最低的行星 / 卫星 ⇒ NearbyBodyRef + label + radiusAu + altitudeAu
        └── MusicBoxSystem.updateNearbyBody(...)          ← 唯一写入口
              └── NearbyCollectTarget.collectable         ← 现算，判据只在 CollectRules
                    └── MusicBoxPanelAdapter.nearbyBody() ← 不可收藏返回 null（不显示横幅）
                          └── Compose「附近天体」行 → [收藏] → MusicBoxSystem.collectNearby()
                                └── NearbyCollectSource.descriptorOf(...) → collect(descriptor)
                                      └── 落盘 / 去重 / `MUSICBOX:` 日志（复用既有链路）
```

- **可收藏判据只有一份**：`musicbox/CollectRules.maxAltitudeAu(radiusAu)`；
  宿主只负责"挑最低的那颗"，不重复写阈值（否则"挑候选"与"判可收藏"迟早各说各话）。
- **平板重画时机**：`updateNearbyBody` 只在「天体换了」或「能不能收藏翻边」时才 `uiVersion += 1`。
  高度每帧都在变，若每帧 +1 版本，平板会每 250 ms 读一次收藏库（磁盘）。

### 2.2 为什么高度改用"真实离地"、为什么读数要分档

1. **两个高度不是同一个量**：球面离地 = `|船位 − 中心| − 平均半径`，在地形盆地里是**负数**；
   `status` / `landing status` 报的是**离面**（有高度场时 = 扫掠后的真实离地）。
   同一块屏幕上出现「离面 100 m」与「离地 −2 km」，玩家只会认为数字坏了（原则 2：状态一致）。
2. **20 R 判据不受影响**：20 R 量级（金星 ≈ 12.1 万 km）下，地形起伏（最多几十 km）完全不改变"能不能收藏"，
   所以换成真实离地**只改读数**，不改判定。
3. **格式必须分档**：`"%.0f km"` 会把 100 m 印成 `0 km`。现在的分档：
   - `< 1 km` → 米（`820 m`）
   - `< 1000 km` → 一位小数（`12.3 km`）
   - 其余 → 取整带千分位（`121,036 km`）
   - `NaN` / `∞` → `—`（不假装知道）

   平板行与 `music nearby` 读数**共用** `musicbox/NearbyBodyText`，避免两处显示两个数。

### 2.3 影响面

- `tablet/PortholeEditorHost.kt`：`applyProximity` 里挑候选（一个 `NearbyBodyRef` import，见 `HostBudgetRules` 的记账）；
  `updateNearbyBody` 每帧喂一次。
- `musicbox/adapter/MusicBoxSystem.kt`：`updateNearbyBody` / `clearNearbyBody` / `nearbyBody` / `nearbyReadout` / `collectNearby`。
- `musicbox/adapter/NearbyCollectTarget.kt`：身份 + 读数 + `collectable`（现算）。
- `musicbox/adapter/NearbyCollectSource.kt`：从当前行星系现算 `BodyDescriptor`（半径 / 种子 / 外观配方）。
- `musicbox/NearbyBodyText.kt`（新）：离地文本单一格式化入口。
- `musicbox/ui/MusicBoxPanel.kt` / `MusicBoxAppScreen.kt` / `MusicBoxPanelAdapter.kt`：`MusicBoxNearbyRow.altitudeKm: Double` → `altitudeText: String`。
- `res/values*/strings.xml`：`musicbox_nearby_altitude` 由 `离地 %1$,.0f km` 改为 `离地 %1$s`。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/design/celestial-music-box.md` | 新增 §3.1.1「谁是附近天体 + 读数口径」；§7.1 布局补现状（已实现的横幅 / 未做的召唤按钮）；§12 P2 与 §15 的状态改为"产品收藏入口已实现" |
| `docs/requirements/tasks-2026-12-08-record-player.md` | 现状表「把天体放进收藏库」改 ✅；O1 行标 ✅ 已完成并写验证读数 |
| `docs/changes/README.md` | 本报告一行 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| JVM：`NearbyBodyTextTest` | 5 例：米档 / 一位小数档 / 千分位档 / 负值照实 / 非有限值 `—` | JVM |
| JVM：`CollectRulesTest` / `NearbyCollectSourceTest` | 阈值与档案装配（既有锁）仍绿 | JVM |
| 全量单测 | `:app:testDebugUnitTest` **6 501 例 0 失败 / 1 跳过**（含本轮改 `HostBudgetRules` 后回归） | JVM |
| 模拟器：`land 5 1`（金星，`天球旋转=贴地覆盖`） | `music nearby` → `附近天体=金星 离地=100 m 上限=121,036 km 可收藏=是`（修前这里会是 `0km` 甚至负值） | `模拟器已验证` |
| 模拟器：`music collect` | `music：已收藏 金星（tier=5，直径=3.5cm）`；`music bodies` 列表出现 `金星 [fc1a076a] tier=5` | `模拟器已验证` |
| 模拟器：平板页 | `tablet music` → `路线=MusicBoxApp`；截图 `.tmp-shots/musicbox-nearby-banner-2026-12-09.png` | `模拟器已验证`（页面打开）；**横幅那一行的人眼观感未复核**（截图未逐像素判读） |

## 5. 未决

- **横幅在平板上的排版**（行高 40 dp 是否挤、长天体名是否截断、`[收藏]` 按钮位置）：
  只留了截图，未做人眼复核 —— 见任务表 O1 的"未复核"标注。
- **点「收藏」的烘焙耗时**：首次收藏该配方仍是一次 `BodyBake`（配方级缓存命中后 75 ms 量级，见
  `perf/2026-12-08-record-build-cost.md`）；本轮没有在平板点击路径上测这一段的界面反馈（生成进度只覆盖唱片生成）。
- **中心天体（恒星 / 黑洞）永远不参与收藏**：本机没有"恒星反照率地表"的烘焙路径，这是设计选择，
  不是缺陷；如果以后要收藏恒星，需要另做一套可见光球贴图。
