# tripo3d — 模型资产生成工具

调用 Tripo3D v3 API，把「飞船部件 / 舱内道具」生成为 GLB，并检查是否符合本项目的预算。

只依赖 Python 3.9+ 标准库，**不需要 pip install**，也不需要 Android Studio / Gradle。

> 本工具从 `CivilizationSandbox` 共享而来。**代码相同，预置与预算不同**：
> 那边是桌面沙盘（1 voxel = 2 cm、5 cm 人偶、2000 单位同屏），
> 本项目是**真实房间尺度（米）**。两边的 `presets/` 不可互换。

## 一次性设置

1. 复制凭据文件：

   ```powershell
   Copy-Item tools/tripo3d/.env.example tools/tripo3d/.env
   ```

2. 从 Tripo 控制台「API 密钥」页面复制 **secret key**（`tsk_` 开头）填入 `TRIPO_API_KEY`，
   同一页面的 **client_id**（`tcli_` 开头）可一并填入 `TRIPO_CLIENT_ID`（仅用于对账）。

   > ⚠️ `tcli_` 开头的是 **client_id**，不能用于鉴权。API 会直接返回
   > `Invalid API key ... API key must start with 'tsk_'`。

3. 确认区域。国内站与国际站是**两套独立账号，Key 不能跨区使用**：

   | 区域 | 开发者文档 | Base URL |
   | --- | --- | --- |
   | 国际站（当前持有） | `developers.tripo3d.ai` | `https://openapi.tripo3d.ai/v3` |
   | 国内站 | `developers.tripo3d.com` | `https://openapi.tripo3d.com/v3` |

   工具默认**先试国际站、再试国内站**（`DEFAULT_BASES` 的顺序就是这个），
   用 `TRIPO_BASE_URL` 可锁定其中一个。

4. 代理。国内网络中 `openapi.tripo3d.ai` 的 DNS 被污染（解析到无效地址，TCP 连不上），
   **必须走代理**；`openapi.tripo3d.com` 可直连。工具会按下面的顺序找代理：

   | 顺序 | 来源 |
   | --- | --- |
   | 1 | `TRIPO_PROXY`（写 `none` 强制直连） |
   | 2 | `HTTPS_PROXY` / `https_proxy` |
   | 3 | **Windows 系统代理**（Internet 选项 → 连接 → 局域网设置） |

   > Python 的 `urllib` 本身**不读 Windows 系统代理**，只认环境变量。
   > 所以 `tripo_client.resolve_proxy()` 会自己读注册表，否则「系统里明明配了代理，脚本却连不上」。

5. 体检（不消耗额度）：

   ```powershell
   python tools/tripo3d/tripo.py doctor
   ```

   `doctor` 会对**两个站点各发一次真实鉴权请求**（而不是探端口），
   因此能直接告诉你「这条 Key 属于哪个站点、额度多少、走的是哪个代理」。

## 为什么有预置（presets）

单个 prompt 生成不出稳定风格。预置把「主体描述」和「风格后缀 / 负面词 / 面数 / 目标高度」分开：

| 预置 | 内容 | 高度 | 面数上限 |
| --- | --- | --- | --- |
| `ship` | 控制台、座椅、舱门框、舱壁板、管束、储物柜 | 0.9–2.0 m | 8000 |
| `props` | 杯子、花盆、星图仪、日志本、采集标本 | 0.05–0.3 m | 3000 |
| `starship` | 飞船整机（外部外形）：一份几何、两套导入尺度 | 12 m / 0.19 m | 8000 |

- `height_m` 是**真实世界高度（米）**，导入时据此算缩放
- `style_suffix` 锁定风格。**目前是占位**：本项目美术方向未定，只在技术上保证可用
- `negative_prompt` 排除照片感、细长部件、透明材质——这几类是最贵的失败

改风格只改一处，所有条目跟着变。

## 常用命令

> 三类输入走三条路径（参考图 / 纯文本 / 二次修改），判据与质量门见
> [`.cursor/skills/model-generation/SKILL.md`](../../.cursor/skills/model-generation/SKILL.md)
> 的「生成路径」一节。**有参考图就优先走图生模型**。

```powershell
# 环境体检（配置、密钥格式、域名连通性、额度）
python tools/tripo3d/tripo.py doctor

# 看有哪些预置和条目
python tools/tripo3d/tripo.py presets

# 只打印计划，不花钱
python tools/tripo3d/tripo.py batch --preset ship --dry-run

# 先做一个控制台，验证风格（成功后会**自动打开模型查看器**）
python tools/tripo3d/tripo.py generate --preset ship --item console

# 有参考图时走 image-to-model（不接受 prompt / negative_prompt，工具会过滤）
python tools/tripo3d/tripo.py generate --preset starship --item hull --dry-run
python tools/tripo3d/tripo.py generate --preset starship --item hull --seed 320644193

# 满意后出一批，每个条目 2 个变体
python tools/tripo3d/tripo.py batch --preset ship --only console,seat --variants 2

# 检查本地模型是否超标（不花钱）
python tools/tripo3d/tripo.py validate "tools/tripo3d/out/ship/console/*.glb" --max-triangles 8000

# 打开模型查看器：看最新生成的 / 指定资产 / 任意文件
python tools/tripo3d/tripo.py view
python tools/tripo3d/tripo.py view --asset starship/hull
python tools/tripo3d/tripo.py view --path app/src/main/assets/starship/hull_v2.glb

# 已有模型要更精致：四视图重建几何 + 重新贴图（两段式，会扣额度）
# ⚠️ 2026-11-06 已否决这条路线（hull/v2 指标更好但观感更差），用前先读技能路径 C 顶部
# 若只是贴图脏 / 暗 / 金纹丢了，优先只换贴图（见下面 extract/replace_texture）
# 四视图由模型查看器的「导出四视图」出（素模、光源挂相机、按内容裁切）
python tools/tripo3d/tripo.py reconstruct --item hull --variant 2 `
  --front docs/resources/starship/views/front-clay.png `
  --right docs/resources/starship/views/right-clay.png `
  --back  docs/resources/starship/views/back-clay.png `
  --left  docs/resources/starship/views/left-clay.png `
  --model v3.1-20260211 --face-limit 8000 --geometry-quality detailed `
  --texture-quality standard --texture-alignment geometry `
  --texture-prompt "<涂装提示词，见技能路径 C>"
# 崩在下载前也能续：直接复用已完成的云端任务，不重复扣几何额度
python tools/tripo3d/tripo.py reconstruct --item hull --variant 2 --resume <geometry_task_id>

# 同一造型的小改（起落架收起这类）：走本地顶点形变，零额度、不破面
python tools/tripo3d/retract_gear.py tools/tripo3d/out/starship/hull/v2.glb `
  tools/tripo3d/out/starship/anchor/v1.glb `
  --asset-id starship/anchor/v1 --derived-from starship/hull/v2

# 起落架绑骨 + 两段收放动画（**Tripo 不做这个**，见下面「绑骨与动画」）
# 需要本机 Blender 5.4，零额度、可复跑；产物含 4 骨 + gear_retract / gear_deploy
& "E:\blender-5.4.0-release\blender.exe" --background --factory-startup `
  --python tools/tripo3d/rig_landing_gear.py -- `
  --input docs/resources/shipland.glb `
  --output docs/resources/shipland_rigged.glb `
  --verify-dir tools/tripo3d/out/landing_gear/verify `
  --asset-id starship/shipland_rig/v1

# 机械关节要"能转"（望远镜镜筒这类）：拆成两件 + 轴心烘到关节，零额度
# 不绑骨：ADR-0014 §2.3 禁止机械刚性关节用骨骼；写关节变换在运行时也不出画（KB §7.5）
python tools/tripo3d/split_telescope.py tools/tripo3d/out/ship/telescope/v1.glb `
  --out-dir tools/tripo3d/out/telescope --stem telescope --height 1.60 --radius-limit 0.115 `
  --asset-id-mount telescope/mount/v1 --asset-id-tube telescope/tube/v1 `
  --derived-from ship/telescope/v1
# 加 --check-pitch 会逐 10° 量出"镜筒转到多少度会扎进支架"（约 15 s）

# 只换贴图（不动几何，最轻的修法）：取出 → 手工改 → 装回
python tools/tripo3d/extract_texture.py app/src/main/assets/starship/hull_v1.glb out.jpg
python tools/tripo3d/replace_texture.py app/src/main/assets/starship/hull_v1.glb out.jpg `
  tools/tripo3d/out/starship/hull/v1_retouch.glb
# ↑ 在 Blender 里直接画的话不用手敲：用 tools/blender-glb 的窗口，
#   把导出模式选成「仅贴图（几何不动）」即可，它走的是同一份实现。

# 让 Tripo 给「已有模型」重画贴图（只换涂装，不重建几何）
python tools/tripo3d/tripo.py retexture --glb app/src/main/assets/starship/hull_v1.glb `
  --variant 15 --texture-quality detailed --prompt "<涂装提示词>" --dry-run   # 先看计划
# 真跑；几何/UV 由后端导出，写完会打印三角面与包围盒对照
python tools/tripo3d/tripo.py retexture --glb app/src/main/assets/starship/hull_v1.glb `
  --variant 15 --texture-quality detailed --prompt "<涂装提示词>" --min-credits 100

# 把颜色锁进色板（Tripo 控制不了色相，见下面「项目配色规范」）
python tools/tripo3d/extract_texture.py tools/tripo3d/out/starship/hull/v15.glb v15_albedo.jpg
python tools/tripo3d/regrade_albedo.py v15_albedo.jpg v15r_albedo.jpg
# 写回模型：只替换图片字节，几何逐 accessor 校验
python tools/tripo3d/replace_texture.py tools/tripo3d/out/starship/hull/v15.glb `
  v15r_albedo.jpg tools/tripo3d/out/starship/hull/v15_regrade.glb

# 生成 Blender 模板笔刷（Stencil）用的透明贴纸：金/银细直线 + 银边暗红船名
python tools/tripo3d/make_stencil_decals.py
#   产物与用法见 docs/resources/starship/decals/README.md

# 导出 UV 线框叠加图（判断能不能在 2D 软件里改贴图）
python tools/tripo3d/export_uv_layout.py app/src/main/assets/starship/hull_v1.glb out\uv.png

# 查看已生成资产与累计消耗
python tools/tripo3d/tripo.py manifest
```

> 观感问题（暗 / 脏 / 糊）先量再改：
> `python tools/model-viewer/view_stats.py <views 目录>/*-texture.png`。
> 判据与坑见技能路径 C3 —— **跨会话导出的图不可直接比**。

## 生成完自动看模型

`generate` / `batch` 只要**真的产出了新文件**，就会自动启动模型查看器并打开页面，
直接展示刚生成的那一个（`?path=` 带过去的绝对路径）：

| 情况 | 是否自动打开 |
| --- | --- |
| 新生成成功 | ✅ |
| `--dry-run` | ❌ |
| `--no-view` | ❌ |
| 全部被去重跳过 / 全部失败 | ❌ |

查看器见 [`tools/model-viewer/`](../model-viewer/README.md)：面数读数、光照↔网格切换、
光色亮度、背景色，全部零安装（three.js 已 vendored）。

- 已经有查看器在跑时**复用**它（不会起第二个进程），只新开一个带 `?path=` 的页面
- 端口默认 8777，被占用自动往后找；`--view-port` 可改
- 服务是 detached 进程：生成命令退出后页面仍然可用

## 产物

```
tools/tripo3d/out/<category>/<name>/v<N>.glb
tools/tripo3d/out/<category>/<name>/v<N>_preview.png
tools/tripo3d/manifest.json
```

`manifest.json` 是唯一事实来源，每个资产记录：prompt、全部参数、两个 seed、task_id、实际消耗额度、
SHA256、三角面数、真实尺寸、材质/贴图，以及**导入 Spatial Editor 要用的缩放和底部偏移**
（字段名 `spatial`，不是 `unity`——本项目没有 Unity）。

- `source_image`：图生模型的参考图路径与 sha256（没有这个字段就是文生模型）
- `target_axis`：`spatial.scale` 是按包围盒哪一轴比出来的。竖直部件是 `y`，
  横放飞船是长度轴（本项目 `starship` 实测是本地 `x`）；工具会在最长轴与它不一致时报警
- `spatial_variants`：一份几何多个用途时的全部 scale（例：`exterior` 12 m / `anchor_model` 0.19 m）

## 尺寸与轴心怎么处理（省钱的关键）

不去调 `convert`（会产生新任务、消耗额度），而是：

1. 生成后用 `validate_glb` 量出真实尺寸
2. 按 `height_m` 反算 `scale`
3. 用包围盒 `min.y` 反算「底部偏移」
4. 两个数都写进 `manifest.json` 的 `spatial` 字段

## 去重与可复现

- `model_seed` 由 `预设名 + prompt + 变体号` 稳定派生，同样的命令重跑得到同一个模型
- `dedupe_key` 由 prompt + 参数哈希得到；已存在且文件在场就跳过，不会重复扣额度
- 需要多样性用 `--variants N`（每个变体不同的派生 seed），不要靠随机
- `--force` 强制重跑

## 成本控制

- 每次生成都会打印实际 `credits_consumed`
- `--dry-run` 不调用 API
- `--min-credits N` 在可用额度低于阈值时中止
- 预览图 `rendered_image_url` 会一并下载，先看预览再决定要不要留

## 已知约束

- `validate` 不带参数时按**最紧预算**判（3,000 面 / 1,024 贴图），所以整机与舱段部件要显式
  `--max-triangles 8000`；否则 7,775 面的整机会被 3,000 的默认值判 FAIL
- `model` 在 v3 的生成接口上是**必填**（`text-to-model` / `image-to-model` / `multiview-to-model`）。
  不传直接 `400 code=1004`，所以工具在 `--dry-run` 阶段就拦（`_validate_task_params`）
- `face_limit` 有硬区间：`P1-20260311` 50–20,000；`P2-20260801` 三角面 48–50,000、
  `quad=true` 时 48–25,000。超区间同样是 400，工具在花钱前就报错
- `texture_quality=fast` 只支持 `texture_version=v3.5-20260815`，工具会自动补齐；其它版本返回 1004
- **P 系列的 `standard` 贴图普遍是 2048×2048**（2026-11-05 实测），而本项目预算是 1024。
  `validate` 会给出 WARN——要么接受（内存代价要实测），要么走 `convert --texture-size 1024`（另扣额度）
- `model_url` 只有 5 分钟有效期，工具会立即下载；不要手动复制链接延后下载
- 轮询间隔 2 s，全局限速 1 req/s，避免触发限流
- Tripo 的 `export_orientation` 只影响生成阶段，且文档明确警告：后续还有后处理任务时不要设。
  本项目统一不设，朝向在 Spatial Editor 导入侧处理
- 国内站与国际站账号隔离：同一把 Key 只能对一个区域有效
- `tcli_` 是 client_id，仅用于对账/统计，不能鉴权
- **创建任务的 POST 不重试、不换区**。5xx / 超时都可能是「服务端已接单但回包丢了」，
  重发会扣两次额度；工具只对 429（明确未接单）重试，其余情况报错并提示先去控制台核对任务记录
- **额度不足（HTTP 403 + `code=2010`）与 Key 无效（401）是两回事**。工具会分别报
  `[credit]` 与 `[auth]`，退出码分别为 `3` 和 `2`；看到 `[credit]` 不要再去查 Key 格式
- `balance` 在额度 ≤ 0 时**也返回退出码 3**，并在 stderr 说明「Key 有效、额度为 0」。
  这是刻意的：脚本里不该把「余额为 0」当成成功

## 绑骨与动画（Tripo 不做，用 `rig_landing_gear.py`）

Tripo 的动画接口是给**生物**用的，飞船这类机械件走不通（2026-11-07 实测）：

| 接口 | 结果 |
| --- | --- |
| `POST /animations/rig-check` | `shipland.glb` 返回 `riggable=false`、`rig_type=quadruped`（0 credits） |
| `POST /animations/rig` | 只能选生物拓扑（biped / quadruped / hexapod / octopod / avian / serpentine / aquatic / others），**请求体没有 `prompt`** |
| `POST /animations/retarget` | 只能套预设动作（walk / run / jump …），没有自定义关键帧 |

所以起落架收放由 `rig_landing_gear.py` 在**本机 Blender** 里做：按连通分量分出三条腿 →
4 骨（`hull_root` + 三腿）→ 硬权重 → 两段 2.0 s 片段（`gear_retract` 与逐帧反向的 `gear_deploy`）→ 导出 + 登记 manifest。
脚本会自己打印分组、逐帧位移与「收起后有多少腿顶点进入机腹内」，产物用
`tripo.py validate --allow-skin` 校验。设计与例外依据见
[`docs/changes/2026-11-07-landing-gear-skeleton-animation.md`](../../docs/changes/2026-11-07-landing-gear-skeleton-animation.md) 与 ADR-0014 §2.3。

> 坐标系坑：Blender 的 glTF 导入器把顶点转成 `(gltf.x, −gltf.z, gltf.y)`。脚本里的阈值与枢轴
> 全按 glTF 原始坐标写，读写时换算；不换算会把左右两条腿判到一起。

## 项目配色规范与「提示词控制不了色相」

飞船涂装的配色是**可验收**的（详见
[修改报告](../../docs/changes/2026-11-06-starship-livery-grey-white-palette.md)）：

| 层 | 目标 | 量化判据 |
| --- | --- | --- |
| 底 | 磨砂灰白 | sRGB 三通道相等（±2）；明度 0.62–0.90；带细颗粒噪点 |
| 次 | 香槟金 | 色相 0.06–0.19、饱和 ≥0.22；面积约 5–15% |
| 点 | 酒红 / 银 | 各 ≤5% |
| 禁 | 其它色相 | 蓝 / 青 / 绿 / 紫 / 粉 / 橙 / 棕 一律不合格 |

**`models/texture` 做不到这件事**，2026-11-06 用 v11–v15 五次实测确认：

| 提示词写法 | 实际产出 |
| --- | --- |
| `pearl-white` + 负面词 `no yellow tint` | 米黄 `#F4DE99`（负面词反而把黄引出来） |
| `neutral grey-white, R G B perfectly balanced` | 近白 `#EAEEF1`（明度 0.93，像塑料） |
| 写「灰白覆盖 88%、金 7%、红 3%」 | 金纹完全消失（面积比例会压掉装饰） |
| `matte grey-white with a faintest cool stone undertone` | 冷蓝灰 `#B3C0D2` |

三条可复用经验：

1. **不要用 `no <某色>`**。负面词只对「脏 / 糊 / 文字」有效；对色相会起反效果。
2. **不要给面积百分比**。想留装饰就用「clearly readable at a glance」这类可见性语言。
3. **色相与明度都交给本地脚本**：`regrade_albedo.py` 负责锁色板，Tripo 只负责纹样构图。

```powershell
python tools/tripo3d/regrade_albedo.py <albedo.jpg> <out.jpg> [--gold-min-sat 0.22] [--grain 0.012]
```

`--gold-min-sat` 调高会把发灰的橄榄色像素打回灰白，用来压金色占比；
`--grain` 是磨砂颗粒强度（纯色平涂才像塑料）。

> 「磨砂」严格说属于 roughness 而不是 albedo。当前 Tripo 产物固定
> `metallicFactor=0 / roughnessFactor=0.9`，本来就偏哑光，所以这里靠
> **压明度 + 加颗粒**在 albedo 上近似，不额外做 MR 贴图（理由见
> `.cursor/skills/model-generation/SKILL.md` 路径 C0+ 的实测）。

## 账号与额度状态（2026-11-05）

当前 `.env` 用的是**国际站**新 Key（client_id `tcli_d87c…5f5f`）：

| 项 | 结果 |
| --- | --- |
| Key 站点 | **国际站** `openapi.tripo3d.ai`（同一把 Key 打国内站返回 401） |
| 网络路径 | 经 Windows 系统代理 `http://127.0.0.1:7897`；直连不可达 |
| 鉴权 | 通过 |
| 额度 | **4340.00**（初始 5000；已用于 mug 试产 110 + `starship/hull` 试产 5 次共 550） |
| 验证 | `python tools/tripo3d/tripo.py doctor` 退出码 0；一次真实生成跑通（task → GLB → validate） |

> 换新 Key 后先跑 `doctor`，再用 `generate --preset props --item mug` 单条试产。
> **不要**在 `doctor` 没过的情况下跑 `batch`。

## 工具结构

```
tools/tripo3d/
├── tripo.py            # CLI 入口
├── tripo_client.py     # API 客户端（urllib，零依赖，含限速/重试/区域切换）
├── validate_glb.py     # GLB 静态检查（面数/尺寸/材质/贴图/骨骼）
├── retract_gear.py     # 派生变体：在已有网格上做局部形变（起落架收起）
├── rig_landing_gear.py # 派生变体：起落架绑骨 + 两段收放动画（Blender 无头；Tripo 不做绑骨）
├── split_telescope.py  # 派生变体：机械关节拆件（支架 / 镜筒），把转动件轴心烘到关节
├── glb_io.py           # GLB 容器读写（共同底座；numpy 只在 accessor API 里惰性导入）
├── glb_texture.py      # 贴图槽位识别 + 就地替换 + 几何逐字节校验（GUI 与命令行共用）
├── extract_texture.py  # 把内嵌贴图取出来（手工修贴图的第一步）
├── replace_texture.py  # 把改好的贴图装回 GLB（只换图片，几何/UV 不动）
├── presets/*.json      # ship / starship（含 hull 与 anchor 两个条目）
├── .env / .env.example # 凭据（.env 已 gitignore）
├── out/                # 生成产物（已 gitignore）
└── manifest.json       # 资产事实来源（含派生产物的 derived_from）
```

### `glb_texture.py` —— 「只换贴图」的唯一实现

| 函数 | 作用 |
| --- | --- |
| `read_slots(glb)` | 列出内嵌贴图：下标 / 角色（底色 / MR / 法线…）/ 尺寸 / 字节数 / MIME |
| `pick_base_color(slots)` | 找底色那张（绘制改的就是它） |
| `patch_textures(src, out, {index: bytes})` | 只替换图片字节，写出新 GLB，并逐 accessor 校验几何未变 |
| `probe_image_size(blob)` | 读 PNG / JPEG 的宽高（自己解析头，不为一句提示引入 PIL） |

为什么单独抽出来：`tools/blender-glb/app.py` 的「仅贴图」导出要用同一套逻辑。
两处各写一份的后果是「一边修了 4 字节对齐、另一边没修」，产出打不开的文件。

**刻意只依赖标准库**：`glb_texture` 与 `glb_io` 会被打进 `BlenderGLB.exe`，
引入 numpy / PIL 会让 exe 多 20 MB 以上，而读尺寸只需要 struct 解析几个头字段。
