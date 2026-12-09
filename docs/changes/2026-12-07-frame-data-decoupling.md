# 修改报告：帧数据与渲染解耦（后台数据没算完时继续画旧帧）

- 日期：2026-12-07
- 触发：开发人员自查提问——「画面渲染有对后台数据的依赖关系吗？如果有则需要解耦，
  数据没有计算出来时继续绘制旧帧，不卡当前帧的渲染」
- 影响面：设计（新增帧数据契约）· 代码（`frame` / `tablet` / `starmap/immersive`）·
  平台知识（KB C50 表述修正）

---

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计新增 | 无成文契约；"数据没到怎么办"各处各写一段注释 | `docs/design/frame-data-contract.md`：D1 不在帧内建资源 / D2 旧图可用 / D3 跨代际不采纳 / D4 单飞；Fresh / Stale / Missing 三态与允许画法 | 开发人员 2026-12-07 提问 |
| 2 | 实现 | 程序化天图 `TextureResource.create(2048×1024)` 在换天那一帧的主线程做（3 174 ms） | 注册移到 `galaxy-sky-register` 线程，主线程只做指针交换；注册期间继续画上一张天图 | 实测 3 174 ms / 次 |
| 3 | 实现 | 沉浸星图菜单 / HUD 每次内容变化同步 `create`（116–398 ms） | 光栅化留主线程（2–15 ms），注册移到 `immersive-chart-register`；旧图继续显示 | 实测 116 / 269 / 398 ms |
| 4 | 实现 | 没有统一的"结果还能不能用"判据 | 新增 `frame/FrameDataGate`（代际 + 想要的键 + 单飞 + 失败重试），两条链路共用 | 换星系 / 换选中时晚到的结果必须丢 |
| 5 | 平台知识修正 | KB C50 写"单次 800–919 ms，与像素数无关" | 追加本次三组采样（116 / 269–398 / 3 174 ms 对应 147k / 393k / 2.10M px），把"与像素数无关"改成"小图也在百毫秒量级、大图按面积增长且受池子余量影响" | 同进程同时段采样，与 C49 的 31–57 ms 并存 |

---

## 2. 展开

### 2.1 契约本身（变更 1）

- **原来的设计**：`docs/design/frame-scheduling.md` 只回答"什么时候该不该开工"
  （上下文 / 压力 / 节拍三层放行）。"开完工的东西回来还能不能用"散落在各处的注释里
  （`PortholeSpace` 的 `surfaceUploadExecutor`、`StarSurfaceBakeJob` 等），没有统一判据。
  后果是同一类问题反复出现：换星系之后晚到的天图可能被绑到新星系窗外（原则 2 的"该在的在"）。
- **新的设计**：四条判据 D1–D4 + 三态（Fresh / Stale / Missing）+ 明确列出"谁推进代际"
  （切档 / 改黑底 / 拆舞台 / 星图拆除）。其中 **Stale 是允许的、Missing 要分两种情况**：
  装饰性贴片（菜单）宁可不显示；背景（天图）必须画确定的替代（母星系 / 黑底）。
- **为什么**：口径的判据是"能不能把旧图继续画在屏幕上"，不是"快不快"。
  没有这条，实现者会在三处各写一套，且都会漏掉"代际"。

### 2.2 天图注册移出帧（变更 2）

- **原来的设计**：`bindProceduralSkyTexture` 在主线程 `TextureResource.create(bitmap)`。
- **新的设计**：两段拆开——注册（worker，3.2 s）与换绑（主线程，微秒）。
  `proceduralSkyGate` 负责"采纳 / 丢弃"，`ensureProceduralSkyRegistration` 负责"什么时候提交"（单飞）。
  失败路径 `abandon` 不走 `finish`，保证下一帧能重试（否则"失败"会被当成"过期"而永久堵住）。
- **为什么**：3 174 ms 的单帧卡顿就是用户说的"卡当前帧"。
- **影响**：`PortholeEditorHost.kt` 新增 4 个字段 + 3 个函数（已过 `HostBudgetTest` 棘轮）；
  `discardPendingProceduralSky` 在切档 / 拆舞台 / 改黑底三处推进代际。
- **没覆盖**：真机口径；"后台大图与主线程建件抢 CPU"（C54）的排序优化。

### 2.3 星图菜单 / HUD 贴图移出帧（变更 3、4）

- **原来的设计**：`updateMenu` / `updateHud` 里同步 `create`（每次换页或换选中）。
- **新的设计**：签名（内容键）→ 单飞 → 后台注册 → 主线程 `finish` 通过才换绑，旧图延迟退役。
  同一次连点（设置 → 航线 → 搜索）只会注册 1–2 张，不会排一队。
- **为什么**：HUD 换页是高频交互，398 ms 的卡顿直接可感知。
- **影响**：`ImmersiveStarMapRig.kt` 新增两个 `FrameDataGate` + 一条 `immersive-chart-register` 线程；
  星图拆除时 `invalidate()`。
- **没覆盖**：菜单 / HUD 的逐像素 A/B（只到实体可见 + 注册日志）。

---

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/design/frame-data-contract.md` | 新建（契约全文 + 取证 + 审计 + 复测清单） |
| `docs/design/README.md` | 索引加一段指针 |
| `docs/knowledge-base/pico-emulator/05-observed-limits.md` | C50 追加 2026-12-07 采样与表述修正 |
| `docs/knowledge-base/CHANGELOG.md` | 追加一行 |
| `docs/index/files.md` / `docs/index/modules.md` | 新文件探针 / 新链路一行 |

---

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `FrameDataGateTest`（8 例） | 代际作废、单飞拒绝、键不符丢弃但清在途、失败可重试、跨代际丢弃，全绿 | `模拟器已验证`（JVM） |
| 全量 `:app:testDebugUnitTest` | 5 793 例 0 失败 | `模拟器已验证`（JVM） |
| 模拟器 `sky procedural` | 注册 3 174 ms 在 `galaxy-sky-register`，主线程 `bind ok（后台注册）`；注册窗口帧间隔 50 ms、帧体 18–27 ms | `模拟器已验证` |
| 模拟器星图 HUD / 菜单 | 注册 116 / 269 / 398 ms 都在 `immersive-chart-register`；帧间隔 50–67 ms | `模拟器已验证` |
| 真机 | 未测 | `未验证` |

---

## 5. 未决

1. 真机单价与观感（真机上 `create` 更便宜，但"旧图继续画"的连续性仍要人眼确认）。
2. 星图 `createSprites()`（5 张 64²–128²）仍在主线程：本次按"小图成本低"判断不迁，
   缺一条"单张实测 > 100 ms"的判据落地。
3. `starmap/adapter/StarMapRig.kt` 的几处 `create` 未审计。
4. C54 的排序问题（后台大图注册与主线程建件抢 CPU）本轮未处理。
