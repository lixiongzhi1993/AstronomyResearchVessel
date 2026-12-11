# 修改报告：平板商城 app（珍藏品 / 消耗品）与两件消耗品的世界动作

- 日期：2026-12-11
- 触发：负责人 2026-12-11 提出 8 条商城需求（商城 app、两类商品、皮肤替换、天体收藏卡、天星花蜜）
- 影响面：需求（新增 8 条）· 设计（新建 [`design/store.md`](../design/store.md)）· 代码
  （新包 `store/`、`tablet/StoreHost`、`tablet/ui/TabletApps`、`store/ui/StoreAppScreen`、
  `companion/adapter/StarNectarRig`、调试通道 `store` 指令）

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 需求新增 | 平板没有商城 app，唱片机 / 蜂鸟 / 花只有调试指令能取 | 平板新增**商城 app**，商品分珍藏品 / 消耗品 | 需求第 1 条 |
| 2 | 规则 | 无 | 珍藏品买断（最多 1 件）、消耗品可叠加（最多 99 件），价格全 0 | 需求第 2、3、4、5 条 |
| 3 | 规则 | 无 | 同皮肤组至多一键在装：取出另一款 = **替换** | 需求第 6 条 |
| 4 | 新交互 | 唱片工作室的「附近天体 · 收藏」是唯一收藏入口 | 天体收藏卡：**行星系结构图**选天体 → 收藏 → 扣 1 张；取消不扣 | 需求第 7 条 |
| 5 | 新交互 | `bird flower` 只放一朵（调试） | 天星花蜜：取出新的即刻销毁旧的、底面吸附水平面、一朵补 200 点、采空只剩茎 | 需求第 8 条 |
| 6 | 命名 | 「唱片工厂」 | 「天体唱片」（界面文案与设计文档统一） | 需求第 7 条原话 |
| 7 | 调试通道 | `tablet store` 只能"打开商城 app" | 新增根指令 `store <status\|buy\|take\|put\|use\|collect>`，代替玩家点卡片 | 模拟器不能注入平板触控（KB C13） |

## 2. 展开

### 2.1 商城 app：两类商品，两套规则

- **原来的设计**：不存在。唱片机 / 蜂鸟 / 花各自有调试指令，没有"玩家怎么获得"这一层。
- **新的设计**：见 [`design/store.md`](../design/store.md) §2–§4。
  - 目录是**静态表**（5 件商品，价格 0）：`turntable_piano` / `turntable_pipa` /
    `pet_hummingbird`（珍藏品），`celestial_card` / `star_nectar`（消耗品）。
  - 界面是**两张卡片 + 一个动作弹层**：珍藏品买过之后价格位变「已购买」，点卡片弹「取出 / 收起」；
    消耗品显示「拥有 X/99」，弹「购买 / 使用」。
- **为什么这么做**：两类规则差得太多（一次买断 vs 可叠加消耗），用一个 `isConsumable` 布尔会让
  "上限 1 / 上限 99""能不能取出""用一件扣一件"这些规则散到界面里。现在它们是 `StoreState` 的
  四条可断言不变式，JVM 单测直接锁。
- **影响**：`tablet/ui/TabletApps` 多一个 app 图标与页面路由；`tablet/StoreHost` 成为世界动作唯一入口。
- **没覆盖的**：支付、账号、跨设备同步（价格全 0，存档在 `SharedPreferences`）。

### 2.2 皮肤替换：状态改在商城，换实体由宿主做

- **原来的设计**：无。
- **新的设计**：`StoreState.takeOut` 返回 `TakenOut(replacedId)`，`replacedId` 非空表示同组旧皮肤
  被替换；商城只改状态，**宿主负责把旧实体换掉**。`StoreState` 保证每组至多一件在装。
- **为什么**：商城不知道世界里有几台唱片机，也不该知道；反过来世界不该直接写商城的在装映射
  （两个写者必然漂移）。
- **验证**：模拟器 `store take turntable_pipa` 后 `store status` 读到 `钢琴=1/收 琵琶=1/装`。

### 2.3 天体收藏卡：结构图选天体

- **原来的设计**：收藏天体的唯一入口是唱片工作室左列的「附近天体 · 收藏」（只有脚下那一颗）。
- **新的设计**：见 [`design/store.md`](../design/store.md) §4.2。
  - 结构图**复用 hud-2 轨道图的轨道半径、相位角与配色**（`hudSystemBodiesOf`），
    所以同一个行星系在两张图上的位置一致；
  - 卫星不进轨道圈（尺度差三个数量级），选中母行星后以「卫星」小格列出；
  - 命中阈值 = 短边 × 0.07（平板约 2 cm），最近优先；
  - **取消 / 关闭不扣卡**，只有「收藏」成功才对世界动作 + 扣 1 张。
- **为什么**：需求要求"显示当前行星系结构图（天体轨道 + 天体）"，同时要求"取消不扣"——
  这是两件事：一张图负责"选得对"，一次成功回执负责"扣得对"。
- **影响**：新增 `store/StoreCardDiagram`（纯几何，JVM 可测）；`CardPicker` 从文字列表换成 Canvas 图；
  `music` 收藏链路复用既有入口。
- **未覆盖**：卫星的独立轨道示意图（不需要：一行小格足够选）。

### 2.4 天星花蜜：吸附、替换、200 点、采空只剩茎

- **原来的设计**：花只有 `bird flower` 调试指令生成，没有数量与消耗口径。
- **新的设计**：见 [`design/store.md`](../design/store.md) §4.3。
  - **先用后扣**：世界动作（找平面 + 生成）成功后才扣件；失败不扣并回一行原因；
  - **旧花即刻销毁**：取出新的先销毁旧的，场景里始终至多一朵；
  - **底面吸附水平面**：吸附不到就失败，不生成"半空里的花"（鸟也吃不到）；
  - **200 点容量**：`CompanionHunger.CAPACITY = 200`，鸟一次进食补满到 100，花蜜按实际补量扣；
  - **采空即凋谢**：`WITHERED` 时隐藏花瓣与花蕊节点，只剩茎与花托。
- **为什么**：需求第 8 条原文"一朵可以补充的饥饿值为 200，消耗完毕时，花朵和花蕊消失"。
- **影响**：`StarNectarRig` 的 `blooming` 状态与节点显隐；`StoreHost.spawnNectar()`。
- **未覆盖**：花在真实房间网格上的吸附精度（模拟器只有演示房间）。

### 2.5 调试通道 `store`

模拟器**不能注入平板触控**（KB C13），所以商城只能靠"平板里真点"是验不了的。
新增根指令 `store <动作> [参数]`，走的是**产品方法**（`StoreHost` 与界面同一条路），
不是另一条实现：

| 动作 | 例子 | 回执 |
| --- | --- | --- |
| `status` | `store status` | 每件商品「持有 / 在装」+ 本系可收藏天体 |
| `buy` | `store buy celestial_card` | `已购买「天体收藏卡」，持有 1/99` |
| `take` / `put` | `store take turntable_piano` | `已取出天体唱片机` / `已收起…` |
| `use` | `store use star_nectar` | `天星花蜜已放到眼前的平面上（剩 0 件）` |
| `collect` | `store collect planet:2` | `music：地球 已在收藏库（卡剩 0 张）` |

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`design/store.md`](../design/store.md) | **新建**：商品目录、状态不变式、界面三种动作、结构图几何、花蜜规则、宿主接线顺序、验证档位 |
| [`design/celestial-music-box.md`](../design/celestial-music-box.md) | §7 标题与正文的「唱片工作室」改成「天体唱片」（2026-12-11 改名） |
| [`glossary.md`](../glossary.md) | 「天体唱片」改指平板 app、「天体唱片文件」指那个 `.jpg`；旧名表补 唱片工厂 / 唱片工作室 → 天体唱片 |
| [`design/README.md`](../design/README.md) | 新增一行指针 |
| [`changes/README.md`](README.md) | 本报告一行索引 |
| [`design/hummingbird-companion.md`](../design/hummingbird-companion.md) | 不改正文：饥饿 / 采食的数值与状态只在本文与 `CompanionHunger` 里，商城只调它 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `:app:compileDebugKotlin` / `installDebug` | 编译通过、装到 `emulator-5554` | 模拟器已验证 |
| `store status`（初始） | 5 件全 0、`不在行星系内` | 模拟器已验证 |
| `store buy turntable_piano` → `store status` | `持有 1/1`，状态 `1/装` | 模拟器已验证 |
| `store buy turntable_pipa` → `store take turntable_pipa` | `钢琴=1/收 琵琶=1/装`（同组替换） | 模拟器已验证 |
| `store buy celestial_card` → `store collect planet:2` | 回执 `music：地球 已在收藏库（卡剩 0 张）`；`music bodies` 里出现 `地球` | 模拟器已验证 |
| `store buy star_nectar` → `store use star_nectar` | `已放到眼前的平面上（剩 0 件）`；`bird status` 读到 `花@(…已放平) 花蜜=200/200` | 模拟器已验证 |
| `store buy pet_hummingbird` → `store take` → `store put` | `bird status` 先 `在场=true 任务=栖杆休息`，收起后 `在场=false` | 模拟器已验证 |
| `StoreStateTest` / `StoreStateCodecTest` / `StoreCardDiagramTest` | 见 §5 | JVM 已验证 |

## 5. 未决问题 / 没覆盖的

| # | 项 | 说明 |
| --- | --- | --- |
| 1 | 界面真实点击链路（点卡片 → 弹层 → 按钮；结构图上拖选天体） | 模拟器不能注入平板触控，只能靠 JVM 几何测试 + 调试通道；真机班次再验 |
| 2 | 花在真实房间网格上的吸附精度 | 模拟器只有演示房间；真机量"底面贴面误差" |
| 3 | 卫星小格在结构图上的排版（多卫星时是否溢出） | 现在最多两颗卫星期望可用；真机看平板字号三档 |
| 4 | 「唱片工厂 / 唱片工作室」→「天体唱片」 | 已落：界面文案（`app_musicbox` = 天体唱片 / Celestial Records）、设计文档 §7、词汇表（旧名 → 新名；那个 `.jpg` 容器改称**天体唱片文件**，避免一词两义） |
