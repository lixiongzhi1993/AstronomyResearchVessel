# 资料来源：`props/bell`（水晶化的黄铜校铃）

- 采用日期：2026-12-08（同日第二次提交：第一版误取教堂钟，已按用户指正换成本件）
- 来源档位：**第 2 档「公开可商用素材」**（CC0 1.0，见 [`.cursor/rules/asset-sourcing.mdc`](../../../../../.cursor/rules/asset-sourcing.mdc)）
- 原始资产：`mint_handbell.glb`（下载件在 `tools/asset/out/candidates/bell/`，该目录被 `.gitignore` 忽略，不进仓库）
- 加工命令：
  ```powershell
  python tools/asset/bake_crystal_asset.py tools/asset/out/candidates/bell/mint_handbell.glb `
      --out app/src/main/assets/props/bell/handbell_crystal_v1.glb `
      --target-triangles 6000 --height-m 0.20
  ```

## 一、出处与许可（逐条可查）

| 项 | 内容 |
| --- | --- |
| 资产页 | <https://mint.gg/free-3d-models/brass-school-hand-bell> |
| 直链（已实测可下载，1,253,612 B） | `https://mint.gg/free-3d-models/download/brass-school-hand-bell` |
| 名称 | **Brass School Hand Bell** |
| 发布方 | Mint（由 Mint Modeler 生成），上传于 2026-12-03 |
| 许可 | **CC0 1.0 Universal** —— 页面「License: CC0 1.0 Universal」段与「Can I use it commercially」问答均明示可商用、可修改、免署名，且授予覆盖 3 张贴图 |
| 许可原文位置 | 站点无随包 `LICENSE.txt`，只有页面声明 + CC0 公共契约链接 |
| AI 披露 | **是 AI 生成**：页面自述「Mint generated the 19,140-triangle model and applied CC0 to it, so the grant comes from the maker」 |

> **证据强度提示**：这条许可只有**站点页面声明**，没有随包许可文件（对比 Grab3D 的
> `LICENSE.txt` 有原文）。赛事若要求逐条溯源，本件的证据链弱于自建程序化资产与 Grab3D 件。
> 采用它是用户 2026-12-08 的决定（原话「采用这个模型，水晶材质化」），记录在此以免日后误用。

## 二、交付件

| 项 | 值 |
| --- | --- |
| 工程内路径 | `app/src/main/assets/props/bell/handbell_crystal_v1.glb` |
| 文件大小 / sha256 前 32 位 | 109,792 B（107.2 KB） / `b63e886ef962c8129c62e96f0f2d9234` |
| 三角面 / 顶点 | **6,000 / 3,008**（预算 8,000，占用 75%） |
| 网格 / 材质 / 贴图 | 1 / 1 / **0**（水晶不需要贴图，原 3 张 PBR 贴图已丢弃） |
| 包围盒 | **0.122 × 0.200 × 0.122 m**（宽 × 高 × 深） |
| 朝向 | +Y 向上，**底面 `y = 0`**，X/Z 水平居中；原点在铃口中心 |
| 扩展 | `KHR_materials_transmission` / `_volume` / `_ior` / `_clearcoat` / `_iridescence`；**`extensionsRequired` 为空** |

## 三、做了哪些加工（不是原样搬运）

| 原文件 | 加工后 | 为什么 |
| --- | --- | --- |
| 19,140 面 | **6,000 面**（四边面坍缩，`fast_simplification`） | 原面数是预算 2.4 倍；实测三档（19,140 / 6,000 / 3,000）在查看器里 6,000 与原先几乎无差，3,000 时柄部轮廓开始出现折角 |
| 三角面汤（每面 3 个独立顶点） | 先**按位置焊接**再减面（9,578 顶点） | 不共享边时坍缩会在接缝处裂开；焊接也是减面的前提 |
| 1.897 m 高（AI 生成的任意尺度） | **0.200 m 高**（等比 0.1055） | 真实校铃约 20 cm（铃口约 12 cm）；工程约定「按真实米交付」 |
| 原点在几何中心（底面 `y = −0.950`） | 水平居中、底面贴 `y = 0` | 使用方不必再猜原点，直接放桌面 |
| 单材质 + 3 张 PBR 贴图（黄铜漆面 / 黑柄） | 单材质 + **0 贴图** | 水晶的颜色来自体积吸收而不是 albedo；保留漆面贴图会变成"带花纹的玻璃" |
| 平滑法线（原件自带） | **重算面积加权平滑法线** | 减面后原件法线已失效；水晶要"抛光玻璃"的连续高光，棱线亮边交给 `clearcoat` |

材质参数与 [`tools/asset/build_crystal_instruments.py`](../../../../../tools/asset/build_crystal_instruments.py)
的钢琴 / 琵琶**完全同源**（`transmission 0.68` / `ior 1.55` / `volume thickness 0.15 m` 等），
所以三件水晶放在一起是同一套光学口径。

## 四、已知边界

1. **铃体是薄壳**：透明后能直接看到铃腔内壁，这是对的；但"厚实冰雕"感不要期待
   （同钢琴 / 琵琶的结论，见
   [`docs/changes/2026-12-06-crystal-refraction-instruments.md`](../../../../../docs/changes/2026-12-06-crystal-refraction-instruments.md)）。
2. **钟舌是原件的一部分**，减面后仍然保留；它没有独立节点，不能单独摆。
3. **没有色散**：引擎与 three.js r160 都不认 `KHR_materials_dispersion`，棱线不会有七色分离。
4. **尺寸 20 cm**：当桌面摆件合适；要当手持道具给角色，按需乘 1.0（真人手持校铃就是 20 cm）。
5. **尚未接线**：资产已进 `assets/`，但**没有任何 Kotlin 代码加载它**（截至 2026-12-08）。
6. **设备端未验证**：只在桌面查看器（three.js r160）出画，APK / 模拟器 / 真机都没跑过。
