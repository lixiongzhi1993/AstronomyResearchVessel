// ─── 方案 B 探针：一个 Custom Function 双输出分别驱动顶点与片元 ──────────────
//
// 目标：验证「一个 Custom Function 的两个输出能否分别接到
//   outputs:spatial:vertex（顶点，GeometryModifier）与
//   outputs:mtlx:surface（片元，UnlitSurface）」，
// 从而让 CDLOD 片元能做 dFdx 法线 + 细节 —— 突破「一份材质只能一个 Custom Function」
// （KB 06 §4.0.4.0 / §4.0.8 第 3 条）这条挡板。
//
// ## 三态实验结论（2026-12-13 打包期实测，已回写 KB 06 §4.0.8）
//
// 判据：`.CacheData/MaterialCache/…/<材质>.material` 存在 = 进 bundle；
//       只有 `.mat`/`.mtlx` 没有 `.material` = `spatialbundle pack` 静默跳过（编译失败）。
//
//   dualStageNoDfdx  → 进 bundle：**双阶段通道本身通**。一个 Custom Function 的
//                       Default_1（offset，经 ToVector3 接 modelPositionOffset）与
//                       Default_2（color，直接接 UnlitSurface.inputs:color）分别在
//                       vertex 与 fragment 各生成一次调用。
//   dualStageDfdx    → 消失（已从本文件移除，仅留结论）：dFdx/dFdy 是片元专用内置，
//                       MaterialX 会把函数体**整体 inline 到引用它的每个阶段**，
//                       裸 dFdx 出现在顶点阶段 = GLSL 编译错误 = pack 静默丢材质。
//   dualStageGuarded → 进 bundle：**破局成立**。生成器在 vertex 阶段注入
//                       `#define HAS_MODIFIER_POSITION`（fragment 没有），
//                       用 `#ifdef` 让 dFdx 只出现在 fragment 分支，matc 在各自阶段
//                       展开后 vertex 无 dFdx、fragment 有 dFdx，两边都能编译。
//
// ## 结论对 CDLOD 的意义
//
// 挡板突破后，CDLOD 可以用**同一个** Custom Function 双输出：
//   vertex 分支：算几何位移 offset（球面投影 + morph + 高度），color 给常量；
//   fragment 分支：算 dFdx/dFdy 微法线 + 细节着色 color，offset 给常量。
// 顶点阶段那 2 次坡面差分 cdHeight 调用可以删掉（省一半顶点 ALU），
// 片元阶段拿回高频微法线（v3 §3.4），消除 96.4% 的「4.8 m 顶点粒度色块」平坦观感。
//
// 函数名故意不用 `ps*` 前缀：verify_bundle.py 判据 B 只查 ps* 命名空间，
// 这里不涉及产品着色器，避免被那套「未定义/晚定义」扫描误伤。

void dualStageNoDfdx(vec3 position, out vec3 offset, out vec3 color)
{
    // 顶点逻辑：沿 +Y 抬 0.5 m（验证顶点阶段执行，modelPositionOffset 真实位移）。
    offset = vec3(0.0, 0.5, 0.0);
    // 片元逻辑：object 空间 position 渐变（验证片元阶段执行，UnlitSurface 拿到 color）。
    color = position * 0.5 + vec3(0.5);
}

// ─── 思路 A：同一函数内用阶段宏区分，dFdx 只在片元分支编译 ──────────────
//
// 破局机制：生成器在 vertex 阶段注入 `#define HAS_MODIFIER_POSITION`（见 .mat 产物），
// fragment 阶段没有。`#ifdef` 让 dFdx 只出现在 fragment 分支：
//   - vertex 分支：算位移 offset，color 给常量（该分支的 color 也会被复制进顶点，
//     但顶点阶段不消费 color，无副作用）；
//   - fragment 分支：算 dFdx/dFdy 微法线 color，offset 给常量（片元不消费 offset）。
void dualStageGuarded(vec3 position, out vec3 offset, out vec3 color)
{
#ifdef HAS_MODIFIER_POSITION
    // 顶点分支：只算位移，绝不出现 dFdx。
    offset = vec3(0.0, 0.5, 0.0);
    color = vec3(0.0);
#else
    // 片元分支：屏幕导数微法线。
    offset = vec3(0.0);
    float h = sin(position.x * 6.0) * sin(position.z * 6.0) * 0.2;
    vec3 worldPos = position + vec3(0.0, h, 0.0);
    vec3 n = normalize(cross(dFdx(worldPos), dFdy(worldPos)));
    color = n * 0.5 + vec3(0.5);
#endif
}
