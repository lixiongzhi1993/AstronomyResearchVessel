// ─── CDLOD 双阶段探针：一个 Custom Function 三输出，验证 normal/color 通道假设 ──
//
// 用途：在把「顶点坡面法线 → GeometryModifier.normal → 片元 ND_normal_vector3 world
// 读回 → 片元有限差分微法线」这条链路搬进产品着色器（`cdlodVertex.glsl`，T5）之前，
// 先用一个**球面补丁探针**验证两个通道假设是否成立：
//
//   H1（normal 通道）：片元阶段 `ND_normal_vector3 space="world"` 读到的是
//      GeometryModifier.normal 写出的**坡面法线**（顶点修改后的），不是网格原始法线。
//   H2（不干扰）：GeometryModifier.normal 与 modelPositionOffset 位移**互不干扰**
//      （位移照常生效、法线照常覆写，两者独立）。
//
// 这两个假设是全方案的生死闸门：mx_geometrymodifier_vertexshader.glsl 里
//   `#ifdef HAS_ATTRIBUTE_NORMAL` + `#ifdef HAS_MODIFIER_NORMAL` 分支写
//   `material.worldNormal = normalize(normal)`（顶点阶段覆写、插值到片元），
//   `modelPositionOffset` 则写 `material.worldPosition.xyz`（独立 if 块）。
// 源码上两者是独立的，但**平台行为**（尤其「normal 端口连了会不会把材质打掉」、
// 「片元读 world normal 是不是读到覆写后的值」）必须实测，不能靠读源码推断。
//
// ## 与 `dualStage.glsl` 的关系
//
// `dualStage.glsl`（DualStageProbeScene）验证的是「一个 Custom Function 双输出分别
// 驱动 vertex / fragment」+「#ifdef HAS_MODIFIER_POSITION 隔离 dFdx」。本文件在它之上
// 再加两个验证点：①顶点输出 **normal**（第三个输出）；②片元**读 world normal**（不靠
// dFdx 自己造，而是读顶点写出的坡面法线，再叠有限差分微法线）。
//
// ## 判据（打包期 + 运行时）
//
// 打包期：`CdlodDualStageProbeScene/CdlodDualStageProbeMaterial` 进 bundle
//   （`.CacheData/MaterialCache/...<材质>.material` 存在）。若 GeometryModifier.normal
//   接线或 3 输出让 matc 编译失败，材质会静默消失，verify_bundle.py 判据 C 拦下。
//
// 运行时（模拟器截图，可选项）：球冠拱起（H2 位移生效）+ 片元颜色 = 坡面法线可视化
//   `n*0.5+0.5`（H1 成立 → 球冠边缘法线倾斜、颜色从绿渐变；H1 不成立 → 恒绿
//   `(0.5,1.0,0.5)`，因为 Plane 原始法线恒 (0,1,0)）。微法线扰动让渐变带上高频颗粒。
//
// ## 为什么片元微法线采样直接用 worldPos（不传绝对整数格号）
//
// 探针的 Plane 摆在摄像机前几米，`worldPos` 是 Stage 空间的小量级（±几米），
// `worldPos / 格宽` 的 fract 不崩 —— 这里不模拟 CDLOD 的 6.4e6 大坐标。
// 产品的局部重定基（`TerrainChunkDetailFrame` 把绝对格号拆「整数 + 小数」）在 T3
// 的 `terrainChunk.glsl` 已经验证，T5 改造 `cdlodVertex.glsl` 时再把本文件的微法线
// 采样点换成「CPU 整数格号 + 格内小数 + 片元块内偏移」。本探针只证明**微法线能在
// 双阶段的片元分支里编译、且作用在顶点写出的坡面法线上**。
//
// 函数名故意不用 `ps*` 前缀：verify_bundle.py 判据 B 只查 ps* 命名空间，
// 这里不涉及产品着色器，避免被那套「未定义/晚定义」扫描误伤。

// ─── 32 位哈希 + 值噪声（与 cdlodVertex.glsl 的 cdHashU32 同构，探针独立一份）───
uint probeHashU32(ivec3 cell, uint seed)
{
    uint h = seed;
    h ^= uint(cell.x) * 0x9E3779B1u;
    h ^= uint(cell.y) * 0x85EBCA77u;
    h ^= uint(cell.z) * 0xC2B2AE3Du;
    h ^= h >> 15;
    h *= 0x2C1B3C6Du;
    h ^= h >> 12;
    h *= 0x297A2D39u;
    h ^= h >> 15;
    return h;
}

// 取低 24 位：float32 尾数正好 24 位，除法不引入额外量化。
float probeHash01(ivec3 cell, uint seed)
{
    return float(probeHashU32(cell, seed) & 0xFFFFFFu) / 16777216.0;
}

float probeSmooth(float t) { return t * t * t * (t * (t * 6.0 - 15.0) + 10.0); }

// 三线性插值的值噪声（格点哈希 → smoothstep 混合 → 8 角插值）。
float probeCellNoise(ivec3 cell, vec3 f, uint seed)
{
    vec3 s = vec3(probeSmooth(f.x), probeSmooth(f.y), probeSmooth(f.z));
    float c000 = probeHash01(cell + ivec3(0, 0, 0), seed);
    float c100 = probeHash01(cell + ivec3(1, 0, 0), seed);
    float c010 = probeHash01(cell + ivec3(0, 1, 0), seed);
    float c110 = probeHash01(cell + ivec3(1, 1, 0), seed);
    float c001 = probeHash01(cell + ivec3(0, 0, 1), seed);
    float c101 = probeHash01(cell + ivec3(1, 0, 1), seed);
    float c011 = probeHash01(cell + ivec3(0, 1, 1), seed);
    float c111 = probeHash01(cell + ivec3(1, 1, 1), seed);
    float x00 = mix(c000, c100, s.x);
    float x10 = mix(c010, c110, s.x);
    float x01 = mix(c001, c101, s.x);
    float x11 = mix(c011, c111, s.x);
    return mix(mix(x00, x10, s.y), mix(x01, x11, s.y), s.z);
}

// ─── 片元微法线：有限差分坡度 ───────────────────────────────────────────────
//
// 与 `terrainChunk.glsl` 的 `tcPerturbNormal` 同构：在坡面法线 n 的切平面里沿两个
// 方向各取一个噪声样本，用有限差分得到坡度，把 n 按坡度倾斜。这是「顶点之间的
// 微起伏」，不改真实几何（碰撞与轮廓仍由网格决定）。
//
// 探针里采样坐标用 worldPos（Stage 小坐标），产品里换成绝对整数格号（T5）。
//
// @param n 坡面法线（= 顶点写出的 worldNormal，片元读到后 normalize）
// @param p 片元世界位置（米；探针里是 Stage 小坐标）
// @param seed 噪声种子
// @return 叠加微法线后的单位法线
vec3 probePerturbNormal(vec3 n, vec3 p, uint seed)
{
    vec3 helper = (abs(n.y) < 0.9) ? vec3(0.0, 1.0, 0.0) : vec3(1.0, 0.0, 0.0);
    vec3 tangent = normalize(cross(n, helper));
    vec3 bitangent = cross(n, tangent);

    // 0.6 格步长 = 微起伏的采样间距（与 tcPerturbNormal 的 TC_DETAIL_BUMP_STEP_CELLS 同口径）。
    const float STEP_CELLS = 0.6;
    const float CELL_M = 0.5;   // 噪声格宽（米）：颗粒级微起伏的尺度
    vec3 cellPos = p / CELL_M;
    float h0 = probeCellNoise(ivec3(floor(cellPos)), fract(cellPos), seed);
    float h1 = probeCellNoise(
        ivec3(floor(cellPos + tangent * STEP_CELLS)), fract(cellPos + tangent * STEP_CELLS), seed);
    float h2 = probeCellNoise(
        ivec3(floor(cellPos + bitangent * STEP_CELLS)), fract(cellPos + bitangent * STEP_CELLS), seed);
    vec3 gradient = ((h1 - h0) * tangent + (h2 - h0) * bitangent) / STEP_CELLS;
    // 强度 0.55：与 tcPerturbNormal 的 TC_DETAIL_BUMP_STRENGTH 同口径（法线倾斜上限）。
    return normalize(n - gradient * 0.55);
}

/**
 * 双阶段探针入口。
 *
 * @param position   object 空间 Plane 顶点坐标（±0.5；连线 ND_position_vector3 object）
 * @param worldPos   片元世界位置（米；连线 ND_position_vector3 world，片元微法线采样用）
 * @param worldNormal world 空间法线（连线 ND_normal_vector3 world；片元读顶点写出的坡面法线）
 * @param bump       位移幅度（米，参数）：顶点分支把 Plane 拱成球冠/波纹的高度
 * @param seed       噪声种子（参数；0–16777215，float32 精确）
 * @param sunDir     主星方向（参数 vec3，单位；Lambert 判据用）
 * @param offset     输出：顶点位移（连 modelPositionOffset）
 * @param normalOut  输出：顶点坡面法线（连 GeometryModifier.normal）
 * @param color      输出：片元颜色（连 UnlitSurface.inputs:color）
 */
void cdlodDualStageProbe(
    vec3 position,
    vec3 worldPos,
    vec3 worldNormal,
    float bump,
    float seed,
    vec3 sunDir,
    out vec3 offset,
    out vec3 normalOut,
    out vec3 color)
{
#ifdef HAS_MODIFIER_POSITION
    // ── 顶点分支：球面补丁位移 + 坡面法线（H2 验证位移 + 造出可判读的坡面法线）──
    // 位移：把 Plane 沿 +Y 拱成一个波纹球冠（低频解析函数，便于闭式求导算坡面法线）。
    // 幅度 bump（参数，默认 0.25 m）让拱起在侧视图里一眼可辨（H2 位移生效）。
    float h = bump * (sin(position.x * 6.0) * cos(position.z * 6.0));
    offset = vec3(0.0, h, 0.0);
    // 坡面法线：对位移场做解析导数（sin/cos 有闭式导），再拼成法线。
    // 平面 p 上抬 h(p)，切向量 (1, dh/dx, 0) 与 (0, dh/dz, 1)，法线 = 二者叉积。
    float dhdx = bump * 6.0 * cos(position.x * 6.0) * cos(position.z * 6.0);
    float dhdz = -bump * 6.0 * sin(position.x * 6.0) * sin(position.z * 6.0);
    normalOut = normalize(vec3(-dhdx, 1.0, -dhdz));
    // 顶点阶段不消费 color；给常量避免未初始化输出（matc 可能要求所有 out 都被写）。
    color = vec3(0.0);
#else
    // ── 片元分支：读坡面法线（H1）+ 有限差分微法线 + 法线可视化 ──
    // H1 判据：normalize(worldNormal) 若等于顶点写出的坡面法线（球冠边缘倾斜），
    // 下面的法线可视化会给出随位置变化的颜色；若 H1 不成立，读到 Plane 原始 (0,1,0)，
    // 画面恒为 (0.5,1.0,0.5) 纯绿。
    vec3 n = normalize(worldNormal);
    // 微法线：在坡面法线上叠有限差分高频扰动（证明微法线能在双阶段片元分支工作）。
    n = probePerturbNormal(n, worldPos, uint(seed));
    // 法线可视化：n → [0,1]。这是探针判据的主体（比 Lambert 更直接：
    // Lambert 需要太阳方向与几何，法线可视化直接暴露「读到的是不是坡面法线」）。
    color = n * 0.5 + vec3(0.5);
    // 片元阶段不消费 offset / normalOut（它们只被 vertex 链的 GeometryModifier 引用），
    // 但函数体会被整体 inline 到片元，必须写全所有 out 参数（dualStage.glsl 同款约定）。
    offset = vec3(0.0);
    normalOut = vec3(0.0);
#endif
}
