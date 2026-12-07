# 交接：悬浮舷窗自愈 + 望远镜前墙固定（第六 / 第七轮，2026-12-05）

> 会话范围：2026-12-05 15:3x → 16:1x。第六轮实现修复，第七轮只做复验与记录。
> 条目索引 [`requirements/notes-2026-12-05.md`](../requirements/notes-2026-12-05.md) 第六 / 第七轮；
> 设计变更 [`changes/2026-12-05-porthole-restore-reattach-and-front-wall.md`](../changes/2026-12-05-porthole-restore-reattach-and-front-wall.md)；
> 缺陷 [`bugs/BUG-0279`](../bugs/BUG-0279-porthole-stuck-detached-after-rescan.md)。
> 本文件只写过程与现状，不复制规格。

## 1. 变更内容

用户一次报了三条（望远镜没贴墙 / 大舷窗看不到星空 / 4 个 HUD 不见了），其中两条是同一个
"房间重扫导致平面 id 漂移"的两侧表现。

| # | 改动 | 路径 |
| --- | --- | --- |
| 1 | 新增纯函数 `attachFloatingToFrontWall`（+ `DEFAULT_WALL_SLACK_M = 5 cm`）：恢复时把"轮廓仍落在前墙矩形内"的悬浮窗吸附回前墙，`anchor` / `outline` 不动 | `app/src/main/java/com/spacetraveler/window/render/PortholePlaneFrames.kt` |
| 2 | `restorePortholesIfNeeded` 在 `reconcileHosts` 之后多跑一道自愈 | `app/src/main/java/com/spacetraveler/tablet/PortholeEditorHost.kt` |
| 3 | `sync()` 的前墙选择删掉"注册表非空 ⇒ `bestWall`"分支，**一律** `noseWall() ?: bestWall(...)` | 同上 |
| 4 | 新增回归锁 8 例 | `app/src/test/java/com/spacetraveler/window/render/PortholeRestoreAttachmentTest.kt` |
| 5 | 缺陷记录 + 修改报告 + 需求 / 设计同步 | `docs/bugs/BUG-0279…`、`docs/changes/2026-12-05-porthole-restore-reattach-and-front-wall.md`、`docs/design/porthole-editor.md` §5.4、`docs/design/flight-controls.md`、`docs/requirements/index.md` |

**没有改**：HUD 代码（第三条不是缺陷）、望远镜资产、舷窗渲染管线、存档格式（仍是 v1）。

## 2. 开发总结

| 判据 | 结论 | 档位 |
| --- | --- | --- |
| 单测 | `.\gradlew.bat :app:testDebugUnitTest` **567 套 / 5 383 例 / 0 失败 / 1 skipped**（新增 8 例） | `模拟器已验证`（JVM） |
| 冷启恢复（第一次，平面 `15434401`） | `PORTHOLE-RESTORE: 已恢复 1 扇（悬浮 0，重新吸附回前墙 1）`、`PORTHOLE-RENDER -> UNIVERSE`、`porthole side 显示=星空 Portal=开` | `模拟器已验证` |
| 冷启恢复（第二次，平面 `15762102`，id 又变了） | 同样自愈；`porthole list` 写 `墙=前墙(平面=15762102)` | `模拟器已验证` |
| 前墙不再随注册表切换 | 恢复出舷窗后 `room retry`（注册表非空）：`SurfaceKind.FRONT` 仍是 `6.55 × 3.21 m` 那面 | `模拟器已验证` |
| 望远镜贴墙 | `TELESCOPE-INSTALL: 墙=6.55x3.21 m 锚点x=-1.610 m`、`装配=(-0.078,0.000,-3.745) 窗心=(-0.091,1.226,-4.365)` | `模拟器已验证`（读数） |
| 望远镜窗内星空 | `Portal 已挂上（allowClipping=false）`、`TELESCOPE: 安装完成 关节=就位 Portal=true 窗框=true` | `模拟器已验证`（读数） |
| 墙面挖孔 | `舷窗挖孔区 窗=1（吸附=1 离墙=0不挖） 望远镜=1 合计=2` → `挖掉三角形=3475` | `模拟器已验证` |
| HUD 四块 | `hud status`：`实体=4/4 光标=显示`，四块均为"收起"态（设计如此，视线落上去才展开） | `模拟器已验证` |
| 舷窗 / 望远镜的像素级星空 | **未取到**（空间层截图冻结，KB C20 / C93），只有内部读数 | `未验证` |
| 真机 | 未验 | `未验证` |

安装到模拟器的 APK 是本轮 `:app:assembleDebug` 产物（含上述 1–4 项改动）。

## 3. 未完成工作

- **空间锚点（长期项）**：存档仍是 `planeId` + 墙面平面坐标。真机换房间 / 换设备时靠
  `attachFloatingToFrontWall` 几何兜底，但会丢"在哪面墙"的语义。前置：先把锚点格式定成
  "房间坐标 + 相对墙面"还是"平台 anchor UUID"，没有定论前不要动存档版本。
- **侧墙窗的自愈**：只对 `SurfaceKind.FRONT` 成立。侧墙没有"轮廓落在这面墙内"的默认落面口径，
  要做得先定义"哪面侧墙"（玩家没有这个选择，只能按平面朝向反查）。
- **舷窗像素 A/B**：需要在真机上补一次（模拟器取证通道拿不到空间层逐帧证据）。
  判据口径见 `emulator-screenshot` 技能 §4.5 与 BUG-0127 §6 第 6 条。
- **`bestWall` 兜底未实测**：`noseWall()` 返回 null（房间只有小墙）时望远镜会装到最近的墙上，
  可能被 `WALL_MARGIN_M` 夹到墙心。

## 4. 注意事项

- **不要按 `planeId` 判"窗是不是贴墙"**：模拟器上同一面墙每次重扫都可能换 id。
  判据用 `porthole list` 的 `墙=` 字段（自愈后应写 `前墙(平面=…)`），不是存档里的数字。
- **`encode()` 不写悬浮窗的 `host=` 行**：所以"悬浮"一旦落盘就是粘性的。
  任何让窗转悬浮的新路径都要同时想清楚"怎么挂回来"，否则会重现 BUG-0279。
- **`reconcileHosts` 的"绝不挪到另一面墙"仍然有效**：自愈只补 `host`，不移动 `anchor` / `outline`。
  不要为了让判定更容易通过而改坐标 —— 那会让玩家的布置"自己跑了"。
- **`SurfaceKind.FRONT` 是全局单一出口**：望远镜安装面、离墙窗默认落面、风挡全用它。
  改选墙口径等于同时改这三处，改动前先跑 `PortholeRestoreAttachmentTest`。
- **模拟器取证纪律**：普通 `am start` 不进 Stage（KB C85），指令通道 8766 会"能 forward 但无回包"；
  取证前先 `force-stop`，再 `am start … --ez com.spacetraveler.extra.OPEN_STAGE true`。
- **取证脚本收尾要成对恢复**：`panel show` / `tablet show` / **`hud show`**。
  第三条"4 个 HUD 不见了"就是上一轮脚本 `hud hide` 没收尾（`hudPanelHidden` 只在内存，重启即恢复）。
- **不要用单张截图断言窗里没有星空**：模拟器空间层会冻结成同一帧（KB C93），
  判据落 `PORTHOLE-RENDER` / `porthole side` / `TELESCOPE: 安装完成 Portal=true`。
