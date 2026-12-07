# 交接：侧墙舷窗自愈 + 前墙兜底收窄 + 选墙 / 锚点夹取可测化（第八轮，2026-12-05）

> 会话范围：2026-12-05 16:1x → 17:0x。承接上一轮（第六 / 第七轮）交接 §3 的四项未完成工作。
> 条目索引 [`requirements/notes-2026-12-05.md`](../requirements/notes-2026-12-05.md) 第八轮；
> 设计变更 [`changes/2026-12-05-porthole-sidewall-restore-and-front-wall-api.md`](../changes/2026-12-05-porthole-sidewall-restore-and-front-wall-api.md)；
> 缺陷 [`bugs/BUG-0279`](../bugs/BUG-0279-porthole-stuck-detached-after-rescan.md)（追加根因 C / 复现历史第 2 行）。
> 本文件只写过程与现状，不复制规格。

## 1. 变更内容

| # | 改动 | 路径 |
| --- | --- | --- |
| 1 | 新增纯函数 `attachFloatingToStoredWall` + `WallReattach` / `WallReattachResult`：失配窗按存档 `host` 的半宽 + 半高找**唯一**尺寸一致的墙（±5 cm），轮廓仍在该墙矩形内才吸回；多面同尺寸不吸 | `app/src/main/java/com/spacetraveler/window/render/PortholePlaneFrames.kt` |
| 2 | `attachFloatingToFrontWall` 改签名并收窄：只处理"坐标属于前墙"的窗（存档无 `host` 行，或存档墙宽度与本次前墙相差 ≤ 5 cm）；侧墙窗一律不参与 | 同上 |
| 3 | 恢复顺序改为 `reconcileHosts` → `attachFloatingToStoredWall` → `attachFloatingToFrontWall`；日志拆成 `按存档墙 N + 前墙兜底 M`，并逐条打找回结果 / 歧义 id | `app/src/main/java/com/spacetraveler/tablet/PortholeEditorHost.kt` |
| 4 | 新增 `RoomScan.chooseFrontWall(...)`（`noseWall() ?: bestWall(...)` 的唯一出口），`sync()` 改为调用它 | `app/src/main/java/com/spacetraveler/room/FrontWallChoice.kt`、`tablet/PortholeEditorHost.kt` |
| 5 | 新增 `TelescopeInstallPlacement.clampWallAnchorX(...)`（墙太窄退墙心的唯一判据），适配层改为调用它 | `app/src/main/java/com/spacetraveler/telescope/TelescopeInstallPlacement.kt`、`telescope/adapter/TelescopeInstallationRig.kt` |
| 6 | 新增 / 扩充回归锁：`PortholeRestoreWallMatchTest` 9 例、`FrontWallChoiceTest` 4 例、`PortholeRestoreAttachmentTest` +2 例、锚点夹取 3 例 | `app/src/test/java/com/spacetraveler/{window/render,room,telescope}/` |
| 7 | 文档：修改报告、BUG 记录、设计 §2.1、需求索引、notes 第八轮、索引 | 见文首链接 |

**没有改**：存档格式（仍是 v1）、`SurfaceKind` 方位判据、望远镜资产 / 渲染管线、HUD、空间锚点。

## 2. 开发总结

| 判据 | 结论 | 档位 |
| --- | --- | --- |
| 全量单测 | **569 套 / 5 401 例 / 0 失败 / 1 skipped**（新增 15 例） | `模拟器已验证`（JVM） |
| 侧墙正路径 | 虚拟小窗挂左墙（平面 `18558621`），注入 `host=99900001` 后冷启：`已恢复 1 扇（悬浮 0，重新吸附 1 = 按存档墙 1 + 前墙兜底 0）`、`#2 按存档墙面尺寸找回 → 左墙(平面=18558621)`、`porthole list 墙=左墙`；修复后包 16:34 用 `99900005` 复验同样通过 | `模拟器已验证` |
| 侧墙负路径 | REAL 整墙窗挂左墙（轮廓 ±3.16 m > 左墙半宽 2.27 m），注入 `99900003`：`悬浮 1`、`墙=悬浮`、`porthole side 显示=玻璃 Portal=未挂` | `模拟器已验证` |
| 修复前对照 | 同一布置、未修复的包：`按存档墙 0 + 前墙兜底 1`、`墙=前墙` ⇒ 缺陷可复现 | `模拟器已验证` |
| 前墙按尺寸找回 | 前墙窗注入 `99900004`：`按存档墙 1 → 前墙(平面=16566481)`，`重心=(-0.307,-0.033)` 与存档一致 | `模拟器已验证` |
| 正常冷启 | `已恢复 1 扇（悬浮 0，重新吸附 0 = 按存档墙 0 + 前墙兜底 0）`、`porthole side 显示=星空 Portal=开` | `模拟器已验证` |
| 前墙稳定 | 恢复后 `room retry`：`ROOM-SURFACE: FRONT#16566481 … 6.55x3.40 m` 不变 | `模拟器已验证` |
| 望远镜 | `TELESCOPE-INSTALL: 墙=6.55x3.40 m 锚点x=-1.051 m`、`r=0.809m（限1.10）`、`Portal 已挂上` | `模拟器已验证`（读数） |
| HUD | `hud status`：`实体=4/4` | `模拟器已验证` |
| 舷窗像素 A/B | **未取到**（空间层截图冻结，KB C93）；只有内部读数 | `未验证` |
| 真机 | 未验 | `未验证` |

平面 id 注入方法（可复现）：`porthole attach <id> <side>` + `porthole save` 摆好窗，
`force-stop` 后 `adb shell "run-as com.spacetraveler sed -i s/host=<真实id>/host=<不存在id>/ shared_prefs/porthole_layout.xml"`，
再 `am start … --ez com.spacetraveler.extra.OPEN_STAGE true`。只构造"同一面墙换了 id"的前置，不动几何。

模拟器 APK 是本轮 `:app:assembleDebug` 产物（最终 16:37 安装；之后未再改代码）。

## 3. 未完成工作

- **空间锚点（长期项，需产品决策）**：存档仍是 `planeId` + 墙面平面坐标。改成"房间坐标 + 相对墙面"
  还是"平台 anchor UUID"会影响换房间 / 换设备的语义与迁移，**没有定论前不动存档 v1**。
- **舷窗 / 望远镜的像素级星空 A/B**：模拟器取证通道拿不到空间层逐帧证据（KB C93），需真机。
  判据口径见 `emulator-screenshot` 技能 §4.5 与 BUG-0127 §6 第 6 条。
- **`bestWall` 兜底的设备端**：需要"全屋墙高 1.75–1.8 m"的房间，模拟器与演示房间都有大墙，
  构造不出；只有 `FrontWallChoiceTest` 的 JVM 用例。真机遇到时看 `TELESCOPE-INSTALL: 锚点x=`
  是否被夹到 0（那是"望远镜被摆到墙心"的唯一读数）。
- **侧墙找回的容差**（5 cm）样本少：真机重扫漂移更大时命中率会降；若真机出现"窗外又只剩玻璃"，
  先查 `PORTHOLE-RESTORE` 的 `按存档墙` 计数与存档 `host` 尺寸，再决定是否放宽 `sizeSlackM`。

## 4. 注意事项

- **`host == null` 有两种来源，坐标属于不同平面**：① 从来就悬浮（坐标按默认面前墙解释）；
  ② 原墙失配（坐标是原那面墙的）。任何"自愈"都要先问"这扇窗的坐标是哪面墙的"，
  只按落点判断会把窗挪到另一面墙（本轮实测的根因 C）。
- **前墙兜底只认宽度**：同一间屋所有墙层高相同，前墙高度实测会在 3.21 / 3.40 m 之间变
  （差 19 cm），用高度匹配会把真正的前墙窗判成"不是前墙"。宽度是区分前墙与侧墙的主特征。
- **侧墙找回要求唯一命中**：对称房间两面墙尺寸相同时**不吸**（`ambiguousIds`），
  宁可留玻璃也不猜 —— 猜错等于玩家的窗"自己跑到另一面墙"。
- **`SurfaceKind.FRONT` 仍是全局单一出口**：望远镜安装面、离墙窗默认落面、风挡。
  改选墙口径只改 `RoomScan.chooseFrontWall` 一处。
- **模拟器取证纪律**：普通 `am start` 不进 Stage（KB C85）；先 `force-stop` 再
  `am start … --ez com.spacetraveler.extra.OPEN_STAGE true`；进 Stage 后约 20 s 才完全就绪，
  太早发 `porthole side` 会读到"当前没有舷窗"。
- **取证脚本收尾要成对恢复**：`panel show` / `tablet show` / **`hud show`**。
- **不要用单张截图断言窗里没有星空**：空间层会冻结成同一帧（KB C93）。

## 5. 建议的下一步（按优先级）

1. 真机跑一次冷启 + `porthole attach <id> left` + 重启，确认侧墙正 / 负路径与模拟器一致；
   同时补舷窗像素 A/B。
2. 空间锚点格式先让用户拍板（两种方案的影响见修改报告 §5），再动存档 v2。
3. 若真机重扫漂移大导致找回率低，再评估"多候选取尺寸差最小"作为第二判据。
