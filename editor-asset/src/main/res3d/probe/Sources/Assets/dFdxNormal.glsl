// ─── V4 探针：片元阶段 dFdx/dFdy 屏幕导数法线 ─────────────────────────────
//
// 用途：R0 取证 V4（`seamless-landing-v3-continuous-cdlod.md` §7）——
// 量"法线 0 份额外高度求值"这条链的**冷编译时间**。真机判据：冷编 ≤ 1 s。
//
// ## 它回答的唯一问题
//
// v3 方案 §3.4 的片元法线是 `normalize(cross(dFdx(worldPos), dFdy(worldPos)))`：
// 用屏幕空间导数从**位移后的世界坐标**直接求法线，**不再在片元里重算高度**。
// 这避开 BUG-0343 §11 的"同一噪声子树内联 4 份 → 编译 12.3 s"陷阱。V4 要确认的是：
// dFdx/dFdy + cross + normalize 这条链在 Adreno 上的编译成本**不是**又一个灾难
// （dFdx/dFdy 是内置函数，预期毫秒级，但要真机读数，不能凭估算 —— BUG-0343 的教训）。
//
// ## 为什么高度扰动用 sin 而不是哈希噪声
//
// V4 只量 dFdx/dFdy 链的编译成本。引入哈希噪声子树会把它混成"噪声编译 + dFdx 编译"
// 的合数，反而测不出这条链本身。sin 是内置函数、编译成本可忽略，只负责让
// worldPos 有**非平凡起伏**（否则平面网格上 dFdx/dFdy 求出的法线是常数，
// 编译器可能把它折叠掉，量到的是"空函数"的编译时间）。
//
// ## 参数顺序
//
// 必须与 `dFdxNormalScene.usda` 里 `CustomFunction` 的端口顺序严格一致
// （KB 06 §4.0.4 第 2 条）。本函数只有 1 个连线输入（fragPos）+ 1 个输出（color3）。

/**
 * 片元阶段屏幕导数法线。
 *
 * @param fragPos object 空间片元位置（米）。真实方案里这是"球面投影 + 位移后"的世界坐标
 *        （由顶点着色器经插值通道传入）；本探针用一个解析 sin 起伏代替真实高度位移，
 *        只让 dFdx/dFdy 有非平凡结果。
 * @param color 输出颜色（法线 n 映射到 n*0.5+0.5，各分量落在 [0,1]）
 */
void dFdxNormal(vec3 fragPos, out vec3 color)
{
    // 解析高度扰动（±0.3 m，sin 内置函数，编译成本可忽略）。
    float h = sin(fragPos.x * 1.7) * sin(fragPos.z * 1.3) * 0.3;
    vec3 worldPos = fragPos + vec3(0.0, h, 0.0);

    // 屏幕导数法线：0 份额外高度求值（v3 §3.4）。
    // dFdx/dFdy 是 GLES3 内置函数；叉积在探针网格上不会退化（法线总朝 +Y 附近）。
    vec3 normal = normalize(cross(dFdx(worldPos), dFdy(worldPos)));

    color = normal * 0.5 + vec3(0.5);
}
