// ─── 地平线图接线探针（Custom Function 源文件）───────────────────────────────
//
// 来源：本项目自写。
//
// ## 它只回答两个问题（其它一概不测）
//
// 1. **贴图节点的颜色能不能当参数喂进 Custom Function**
//    （`ND_image_color3` 的 `color3f outputs:out` → NodeGraph 的 `color3f` 端口）。
//    地形自阴影的地平线图必须"在片元里采样"，而采样点只能在节点图里（Custom Function
//    拿不到 sampler）。若这条不通，整个片元方案不成立，得退回顶点属性。
// 2. **节点图里能不能做点积**（`ND_dotproduct_vector3`）。
//    贴图的 UV 必须由**片元 object 空间位置**算出来（`MeshModel` 没有 UV 通道），
//    而世界/天体坐标 → 地平线图平面坐标是一个点积（投影到东 / 北基向量）。
//    没有点积节点，UV 就只能靠逐分量乘加堆出来（节点数翻三倍）。
//
// ## 输出怎么读（一次截图三通道）
//
// | 通道 | 内容 | 判据 |
// | --- | --- | --- |
// | R | 贴图红通道（节点图的 UV = position.xz + 0.5） | 出现硬边明暗分区 ⇒ 贴图进了 Custom Function |
// | G | `dot(position, (1,0,0))` 线性映射到 0–1 | 左暗右亮的**平滑**渐变 ⇒ 点积节点可用 |
// | B | 常量 0.5 | 恒 0.5 ⇒ 这个函数确实在跑（不是旧材质残留） |
//
// 三条同时成立才说明"片元阶段查外部图"这条路能走。
// R 恒 0（黑）而 B=0.5 ⇒ 贴图没进来（端口类型或连线不对）；
// G 恒定 ⇒ 点积节点不存在（材质可能整份消失，看 bundle 体积与 `NO_ENTRY`）。
//
// @param imageColor 节点图里 `ND_image_color3` 采到的颜色
// @param dotEast 节点图里 `dot(objectPosition, (1,0,0))` 的值（立方体 ±0.2 m）
// @param colorOut 输出色（见上表）
void horizonWiring(vec3 imageColor, float dotEast, out vec3 colorOut)
{
    colorOut = vec3(
        clamp(imageColor.r, 0.0, 1.0),
        clamp(dotEast * 2.5 + 0.5, 0.0, 1.0),
        0.5);
}
