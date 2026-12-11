# 修改报告：夜面地面可读性（环境光地板 + 载具照明灯）

- 日期：2026-12-11
- 触发：用户反馈「舷窗里地形都是黑色剪影」，并追加要求「如果是有大气行星，则应该补充微弱的环境光。先增加载具照明灯光，在模拟器查看效果」
- 影响面：设计（`design/landing-and-terrain.md` §5.5 / §5.6）· 代码（`surface` / `surface.gpu` / `surface.adapter` / `debug.command` / `content`）· 着色器（`terrainChunk.glsl`、`TerrainChunkScene.usda`）

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计数值 | 有大气夜面环境光 `AMBIENT_NIGHT_WITH_ATMOSPHERE = 0.06` | **0.10**（= 满昼 0.30 的 1/3，不变式上限） | 用户「地形都是黑色剪影」；实测脚下 (4, 2, 1)/255 vs 夜空底色 ≈38/255 |
| 2 | 新增功能 | 夜面只有环境光（无方向、整片平光） | **载具照明灯** `surface/ShipLamp.kt` + GLSL `tcShipLampAt`，产品增益 0.45、上限 1.5 | 用户「先增加载具照明灯光」；起伏需要方向性近场光 |
| 3 | 渲染接线 | 片元路径端口 36 个（0–35） | 新增端口 37（灯心相对块锚点，`vec3`）/ 38（增益，`float`），每帧按位移节流写 | 灯心随船逐帧变，不能烘进顶点或材质常量 |
| 4 | 调试通道 | 无载具灯扫值入口 | `surface lamp <0-1.5>` / `surface lamp status`（回执：开 / 增益 / 衰减 / 槽位数） | 需要在同一机位 A/B 扫增益 |
| 5 | 已知边界 | — | 顶点色路径（A 路）**没有灯端口**，`applyShipLamp()` 返回 0 | A 路把光照烘进顶点色，没有逐帧参数通道 |

## 2. 展开

### 2.1 环境光地板 0.06 → 0.10

- **原来**：`SurfaceColorizer.AMBIENT_NIGHT_WITH_ATMOSPHERE = 0.06`（2026-11-24「环境光跟着太阳走」那一轮定的）。
  当时的目标是"夜里读起来才是夜"，把夜面地面从 `92/255` 压到 `40/255`，低于同一天空的气辉底色。
- **现在**：`0.10`。实测火星夜面（`太阳·地法线 = −0.92`）脚下 `(4, 2, 1)/255`，
  与夜空 `38/255` 之间没有可读层次 —— 低于"夜"的合理下限，实际效果是"这块没画"。
  `0.10` 正好是满昼 `0.30` 的 1/3，**同时满足** `SurfaceAmbientBySunTest` 的不变式
  「夜面地板不得高于白昼 1/3」（该不变式正是为了拦住历史缺陷"夜面地面和正午一样亮"）。
- **为什么不再高**：0.12 以上就接近 0.4 × 白昼，夜面开始"发灰"；且这条路是**整片平光**，
  抬高只能让人看清色块，看不出坡向 —— 坡向交给载具灯。
- **同步**：Kotlin `SurfaceColorizer` 与 GLSL `TC_AMBIENT_NIGHT_WITH_ATMOSPHERE` 必须同值，
  由结构锁（`SurfaceAmbientBySunTest` / 着色器常量比对）卡住。

### 2.2 载具照明灯

- **分工（写进设计，防止互相顶替）**：

  | 现象 | 归谁 |
  | --- | --- |
  | 夜面**整片**地面比夜空还黑 | 环境光地板 |
  | 落点附近**地形起伏**看不见 | 载具灯（`ShipLamp`） |
  | 舱内 / 出舱后**身边一圈**亮 | `AvatarLamp` / `AvatarLampGlow`（已有） |

- **模型**（`ShipLamp` 是权威实现，GLSL 是同一公式的第二份；`ShipLampTest` 逐值锁两边）：

  ```
  illuminance = clampGain(gain) × falloff(d) × facing(n · toLamp)
  falloff(d)  = 1 / (1 + (d / 600m)²)
  facing(x)   = FACING_FLOOR + (1 − FACING_FLOOR) × clamp(x, 0, 1)，FACING_FLOOR = 0.25
  ```

- **数值依据**：
  - `FALLOFF_M = 600 m`：100 m 悬停 → 0.97；600 m → 0.50；2 km → 0.08；5 km → 0.014。
  - 曲线用 `1/(1+x²)` 而非 `smoothstep`：后者在截断距离处有**可见边界环**。
  - `FACING_FLOOR = 0.25`：纯余弦会在背坡褶皱留下纯黑死区（像"没画"）。
  - `DEFAULT_GAIN = 0.45`：地面从 0.12 抬到 ≈0.57（≈0.8 × 满昼直射），读得清但不被照成白昼。
  - `MAX_GAIN = 1.5`；非有限值按 0（不把 NaN 交给 GPU）。
- **灯心**：Kotlin 每帧写「观察者 − 块锚点」（double 相减后转 float，大数不进片元），
  与 `eyeOffsetFromAnchorBody` 同算法同精度约定。舱内观察者就在船里 ⇒ 灯心 ≈ 船心。
  位移 < `SHIP_LAMP_REFRESH_STEP_M` 且增益未变时跳过写入；改增益**必须当帧写**。
- **不乘 `terrainShadow`**：灯在船体上、离地几十米；山影是"远处山脊挡太阳"，
  与近场人造光无关。乘上去会让灯在背光山谷里完全消失。
- **性能**：每块片元多一次 `length()` + 两次乘除；`gain ≤ 0.0001` 早退，
  A 路与关灯时零成本。端口写入按位移节流，不是每帧全量重写。

### 2.3 调试通道

`surface lamp <增益>` 改 `DebugSwitches.shipLampGain` 并立即应用到当前 rig；
`surface lamp status` 回执 `开=是/否 增益=… 衰减=600m 槽位=<n>`（槽位数 0 = 还没有片元槽位）。
命令挂在舱内宿主（`PortholeEditorHost`）与贴地 Stage（`SurfaceStage`）两处，
与 `terrain edges` / `terrain seam` 同一套"贴地也收得到"的处理方式。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/design/landing-and-terrain.md` §5.5 | `AMBIENT` 行改 0.10 并写不变式；新增 `SHIP_LAMP` 行 |
| `docs/design/landing-and-terrain.md` §5.6（新增） | 分工表 / 模型 / 每个参数的取值依据 / 灯心来源 / 不乘阴影的原因 / 已知边界 / 档位 |
| `docs/requirements/notes-2026-12-11.md` | 追加本轮需求与"已实现未记录"条目 |
| `docs/requirements/index.md` | 新增 2026-12-11 第 11 轮一行 |
| `docs/index/files.md` | `ShipLamp.kt` 探针 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `ShipLampTest`（衰减 / 朝向 / 夹取 / NaN / 关灯早退） | 全绿 | JVM |
| 着色器常量与 Kotlin 常量比对（结构锁） | 同值 | JVM |
| 全量 `:app:testDebugUnitTest` | 6882 项 0 失败 | JVM |
| 模拟器三帧分区亮度（`dock-lamp-off` / `day-lamp-off` / `ship-lamp-on`） | 灯开帧近地 128.5 vs 关灯 67.6 / 55.1；**三帧机位不同，不能隔离灯效** | 模拟器读数（未验证灯效） |
| **同机位 A/B**（固定机位 `surface lamp 0` vs `0.45`） | **未做**（三次截图机位不同，不能当 A/B） | 未验证 |
| 真机 | **未做** | 未验证 |

## 5. 未决问题

1. 载具灯是否要**随船的姿态转向**（现在是以观察者为球心的全球面，不区分船头方向）。
   若将来做"聚光"（只照船头下方），需要在纯函数里加一个锥角项 —— 先等 A/B 证据。
2. 顶点色路径（A 路）是否补灯：A 路的光照烘在顶点色里，补灯意味着把灯也写进顶点色，
   而顶点色是建块时烘的、灯心是逐帧变的 ⇒ 必须每帧重建网格，代价不可接受。
   当前结论：**A 路不补灯**，降级时日志说明。
3. 无大气夜面是否也需要这盏灯：当前两处夜面共用同一模型，`AMBIENT_NIGHT_AIRLESS` 未改（仍是 0.03）。
   无大气夜面更黑，人眼可能需要更强的灯；这一条没有实测，留给真机。
