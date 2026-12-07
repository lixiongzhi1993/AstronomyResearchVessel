# 交接：托盘小飞船改为半透明黄色素体壳（2026-12-03）

- 入口需求：用户原话「中央仪表台的飞船 mesh 改为飞船模型，即换成半透明黄色素体模型，
  能否实现？即半透明 3D 模型轮廓」
- 修改报告：`docs/changes/2026-12-03-cockpit-tray-ship-shell.md`
- 缺陷记录：`docs/bugs/BUG-0254-cockpit-shell-bounding-box.md`
- 需求清单：`docs/requirements/notes-2026-12-03.md` 第五轮追加节

## 1. 变更内容

| # | 内容 | 关键路径 |
| --- | --- | --- |
| 1 | 新资产生成脚本：从 `starship_v1_rigged.glb` 抽三角形壳，按"径向朝外"筛掉 2 100 个朝内面 | `tools/asset/build_ship_shell.py` |
| 2 | 新资产：`ship_shell.json`（177 786 B / 5 484 面 / `scale_reference_m = 17.4413`） | `app/src/main/assets/cockpit/ship_shell.json` |
| 3 | 领域层：资产解析（`ShipShell` / `ShellPart` / `ShellGear`）+ 几何与假光照（顶点法线 +Y → 亮度 0.24–1.00） | `app/src/main/java/com/spacetraveler/cockpit/CockpitShipShell.kt` |
| 4 | 适配层：壳材质（透明混合 / 琥珀黄 / 0.60 不透明度 / 背面剔除 / 测深度开、写深度关）+ 壳优先、线框降级的装配链；`shellBox` 改真实 min/max | `app/src/main/java/com/spacetraveler/cockpit/adapter/CockpitConsoleTrays.kt` |
| 5 | 装配根加载与日志、`cockpit status` 双形态读数 | `cockpit/adapter/CockpitAssemblyRig.kt`、`tablet/PortholeEditorHost.kt` |
| 6 | 单测：资产面数 / 缩放基准 / 髋部口径 / 法线单位长度 / 亮度区间 / 俯视内切圆 | `app/src/test/java/com/spacetraveler/cockpit/CockpitShipShellTest.kt` |
| 7 | 文档：SOURCE 资产表与 sha256、需求清单第五轮、修改报告、BUG-0254 及其索引行 | 见文首四个路径 + `app/src/main/assets/cockpit/SOURCE.md` |
| 8 | 知识库：`emulator start` 不拒绝已在跑的实例（双设备歧义） | `docs/knowledge-base/pico-emulator/02-environment.md` §3.1 + `CHANGELOG.md` |

## 2. 开发总结（已验证）

**模拟器已验证（`emulator-5554`，debug 包）**

- 加载：`TABLET: 壳体模型已加载（耗时 1745.4 ms → 3442.3 ms）`、
  `COCKPIT: 壳体 机身=4515 面 顶点=2802 起落架[front 325 / left 324 / right 320 面]`
- 装配：`COCKPIT: 右托盘小飞船(半透明壳)已建立 缩放=0.0084 不透明度=0.60 机身=4515面 起落架=3`
- 状态：`cockpit status` → `托盘=地形+飞船壳(4515+969面) 托盘抬升=20.0mm`
- 画面：右托盘圆面内可见**半透明黄色飞船**（机头 / 机翼 / 尾部可辨，盘面透出船体）
- 洋红 A/B（定位"壳一个像素都不出"）：修复前 **0 px** → 修复后 **16 124 px**
  （bbox `x 753–889 / y 955–1203`，放大为完整俯视轮廓）
- 修 bug 后重启应用与模拟器重启各一次，同一视角重拍与修复前**逐像素一致**
  （琥珀像素 25 501），说明改动不依赖会话内状态

**JVM 已验证**

- `.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.cockpit.*"`：0 失败
- `python tools/index/build_index.py --check`：`[ok] 索引校验通过`（退出码 0）

**未验证**

- 真机 GPU：顶点色 × 半透明 × 不写深度写 的组合是否与模拟器一致
- 强制降级到线框时的画面（只推过代码路径，没做一次真降级取证）
- `terrainBox()` 的同类隐患（仍从原点起算，地形几何居中故未暴露）

## 3. 未完成工作

| 优先级 | 事项 | 前置 / 说明 |
| --- | --- | --- |
| P1 | 真机观感复测 | 需真机；判据 = 右托盘能看到黄色半透明飞船且能透出盘面，不是实心黄也不是空盘 |
| P2 | 强制降级取证 | 临时改名 `ship_shell.json` 或让 `CockpitShellAsset.parse` 返回 `null`，确认回退线框且日志有 `半透明壳装配失败 → 降级到线框` |
| P2 | `terrainBox()` 是否一并改成真实 min/max | 按 BUG-0254 的判据；改之前先确认地形现有画面基线（改包围盒可能改变剔除行为） |
| P3 | 不透明度 / 亮度下限的逐档 A/B | 现只有 0.60 与 0.24 一个实测取值；0.5 / 0.7 与 0.32 / 0.18 未做 |

## 4. 注意事项（会坑下一次的）

- **"日志全绿 + 状态全绿 + 画面空白"要先怀疑包围盒 / 剔除，不要先调材质。**
  本轮前 40 分钟调不透明度、深度测试、假光照，画面**逐像素不变**（200 px / max 56），
  因为几何根本没进渲染管线。详见 BUG-0254 §7。
- **A/B 用极端颜色（洋红），不要用"更黄一点"**：半透明黄叠在黄绿托盘上肉眼分不出有没有东西。
- **`BoundingBox` 必须按真实 min/max**：`ship_shell.json` 顶点是原始 GLB 坐标（未居中），
  X ±7.09 / Z ±8.72 m；任何"从原点起算"的写法都会把一半几何排除在外。
- **壳与线框共用 `scale_reference_m` 与髋部口径**：改其中一个的资产参数时必须同步另一个，
  否则降级时船会跳位。
- **壳开深度测试、地形仍关**：不要为了"统一"把地形也打开 —— 地形只有一层，
  开测深度后会被曲面盘沿按像素咬掉（同一处 2026-12-03 的实测）。
- **调试通道要先确认只有一台模拟器**：`pico-cli emulator start` 在已有实例时**不会拒绝**，
  会再拉起 `Pico_Emulator_6_2`（`emulator-5556`）；此时不带 `-s` 的 `adb` 全部失败，
  `tools/debug/send-command.ps1` 的 `adb forward` 也会被卡住。
  处理：`adb -s <serial> shell pidof com.spacetraveler` 找对那台，`adb -s <serial> emu kill` 收掉多余的。
- **复现视角**（三次 `capture camera move -d emulator-5554`，先 `reset`）：
  `{"verticalDegrees":-22}` → `{"horizontalDegrees":30}` → `{"horizontalDegrees":6}`
- 索引已结账（`--check` 退出码 0）；本轮 `files.md` 补了
  `cockpit/CockpitShipShell.kt` 与 `CockpitShipShellTest.kt` 两行语义探针。

## 5. 不要做

- ❌ 不要用"调不透明度 / 加发光"解决"看不到" —— 先证几何有没有进管线（洋红 A/B）
- ❌ 不要把壳的 `setDepthTest` 关掉（会回到"一团黄"）
- ❌ 不要把线框资产删掉或改其 `scale_reference_m`（它是唯一降级路径）
- ❌ 不要假设 `emulator stop` 已经生效（不同步，必须 `adb devices` 确认）
