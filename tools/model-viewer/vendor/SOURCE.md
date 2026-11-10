# 第三方依赖来源

本目录存放 `model-viewer` 前端所需的 three.js 文件，**离线可用**，不依赖 CDN。

| 文件 | 内容 | 版本 |
| --- | --- | --- |
| `three.module.js` | three.js 核心（ES module） | r160 |
| `jsm/loaders/GLTFLoader.js` | GLB / glTF 加载器 | r160 |
| `jsm/controls/OrbitControls.js` | 轨道相机控制（拖动旋转 / 滚轮缩放 / 右键平移） | r160 |
| `jsm/utils/BufferGeometryUtils.js` | GLTFLoader 的相对依赖 | r160 |
| `LICENSE-three.txt` | 原始许可证全文 | r160 |

- 原始地址：<https://unpkg.com/three@0.160.0/>（`build/` 与 `examples/jsm/` 两个目录）
- 作者 / 维护：three.js authors（mrdoob 及贡献者）
- 许可证：**MIT**，可商用、可再分发；全文见 `LICENSE-three.txt`
- 获取日期：2026-11-05
- 改动：仅按官方目录结构存放（`jsm/` 下保持 `loaders` / `controls` / `utils` 的相对位置，
  使 `../utils/...` 这类相对导入直接可用），**未修改任何源码**。

升级方式：把上表文件按同版本整套替换，并确认 `import` 的相对路径结构未变；
`viewer/index.html` 里的 importmap 只需映射 `three` 与 `three/addons/` 两个前缀。
