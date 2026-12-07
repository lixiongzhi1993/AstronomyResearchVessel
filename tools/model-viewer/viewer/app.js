/**
 * 模型查看器前端。
 *
 * 做这几件事：
 * 1. 按「文件选择」或「路径输入」加载 `.glb` / `.gltf`（也可把文件拖进窗口）。
 * 2. 鼠标左键拖动旋转模型、滚轮缩放、中键拖动平移。
 * 3. 显示面数（三角面 / 顶点 / 网格 / 材质 / 贴图 / 包围盒）。
 * 4. 在「光照」与「网格」两种显示模式间切换。
 * 5. 调节光照颜色与亮度。
 * 6. 设置纯色背景。
 * 7. 场景里有一个可见的**光照球**（光源 gizmo）：**左键**按住拖拽移动光源，
 *    拖拽中配合 W/A/S/D 平移、Q/E 升降做精确微调（Shift 减速）。
 *
 * 鼠标分工（左键在「抓到光球」时优先给光源，否则才旋转模型）：
 * 左键 = 抓光球 / 旋转模型 · 滚轮 = 缩放 · 中键 = 平移。
 * 右键不参与任何操作——浏览器的右键手势会抢事件，拖拽手感不可靠。
 *
 * 单位约定：GLB 内 1 单位 = 1 米，尺寸显示按米保留三位小数。
 */

import * as THREE from 'three';
import { OrbitControls } from 'three/addons/controls/OrbitControls.js';
import { GLTFLoader } from 'three/addons/loaders/GLTFLoader.js';

// ---------------------------------------------------------------------------
// DOM
// ---------------------------------------------------------------------------

const dom = {
  stage: document.getElementById('stage'),
  canvas: document.getElementById('canvas'),
  fileInput: document.getElementById('file'),
  pathInput: document.getElementById('path'),
  repoList: document.getElementById('repo-models'),
  loadButton: document.getElementById('load'),
  fitButton: document.getElementById('fit'),
  exportViewsButton: document.getElementById('export-views'),
  status: document.getElementById('status'),
  stats: document.getElementById('stats'),
  modeLit: document.getElementById('mode-lit'),
  modeMesh: document.getElementById('mode-mesh'),
  lightColor: document.getElementById('light-color'),
  lightIntensity: document.getElementById('light-intensity'),
  lightValue: document.getElementById('light-value'),
  backgroundColor: document.getElementById('background-color'),
  envToggle: document.getElementById('env-toggle'),
  refractionRoom: document.getElementById('refraction-room'),
  resetAppearance: document.getElementById('reset-appearance'),
  lightReadout: document.getElementById('light-readout'),
  dropMask: document.getElementById('drop-mask'),
  exportViews: document.getElementById('export-views'),
};

/** 外观默认值，供「复位」恢复。 */
const APPEARANCE_DEFAULTS = {
  lightColor: '#ffffff',
  lightIntensity: 1,
  background: '#14171b',
  /** 环境反射默认开：金属材质没有它就只能靠直射光，看起来是黑的 */
  environment: true,
};

/** 环境反射强度（材质 `envMapIntensity`）。1.0 表示按环境贴图原亮度，不做额外加成。 */
const ENVIRONMENT_INTENSITY = 1.0;

/** 光源默认方位（相对模型中心的方向向量）：右上前方，能同时看到正面与顶面的明暗。 */
const LIGHT_DEFAULT_DIRECTION = new THREE.Vector3(0.85, 1.15, 0.95);

// ---------------------------------------------------------------------------
// 状态
// ---------------------------------------------------------------------------

const state = {
  /** 当前模型的网格列表；保存原材质，网格模式切换时用来还原 */
  meshes: [],
  /** 由「选择文件」加载时不需要服务器，这里只保留当前模型根节点 */
  root: null,
  /** 显示模式：'lit' 光照 / 'mesh' 网格 */
  mode: 'lit',
  /** 当前包围盒尺寸与中心，重置视角时用 */
  size: new THREE.Vector3(1, 1, 1),
  center: new THREE.Vector3(),
  /** 环境反射（IBL）是否开启；金属材质需要它才看得见反射 */
  environment: APPEARANCE_DEFAULTS.environment,
  /** 折射检验室：透明 / 折射材质需要背后有内容才看得出弯折 */
  refractionRoom: false,
};

// ---------------------------------------------------------------------------
// three.js 场景
// ---------------------------------------------------------------------------

// `preserveDrawingBuffer` 是为了截图取证：默认 false 时，浏览器在合成后会清空 drawing buffer，
// `snapshot()` 里的 `drawImage(canvas)` 会读到一张空白图（2026-12-06 实测：拿到纯白）。
// 代价是一点显存与带宽，查看器不在乎。
const renderer = new THREE.WebGLRenderer({
  canvas: dom.canvas,
  antialias: true,
  preserveDrawingBuffer: true,
});
renderer.setPixelRatio(Math.min(window.devicePixelRatio || 1, 2));
renderer.outputColorSpace = THREE.SRGBColorSpace;
renderer.toneMapping = THREE.ACESFilmicToneMapping;
renderer.toneMappingExposure = 1.0;

const scene = new THREE.Scene();
scene.background = new THREE.Color(APPEARANCE_DEFAULTS.background);

const camera = new THREE.PerspectiveCamera(45, 1, 0.01, 100);

/** 主光：给模型明确的明暗与高光方向，颜色与亮度都由控件驱动。 */
const keyLight = new THREE.DirectionalLight(0xffffff, 2.0);
keyLight.position.set(1.6, 2.2, 1.4);
scene.add(keyLight);

/** 平行光的照射目标：始终指向模型中心，移动光源就是改「来的方向」。 */
scene.add(keyLight.target);

/** 环境光：只负责把暗部抬起来，避免背光面全黑看不清轮廓。 */
const ambientLight = new THREE.HemisphereLight(0xffffff, 0x20262e, 0.45);
scene.add(ambientLight);

/**
 * 程序化「摄影棚」环境贴图（等距柱状投影），给金属材质做反射。
 *
 * 为什么必须自己造：金属的漫反射近似为 0，画面里金属的亮度几乎全部来自环境反射。
 * 没有环境贴图时，金属面只会被平行光照出一小块高光，其余部分接近纯黑 ——
 * 于是「加了 metallic-roughness 贴图」看上去反而更脏更暗，很容易被误判成贴图做坏了。
 * 用 canvas 生成而不引入 three 的 RoomEnvironment.js：少一个 vendor 文件、少一份许可，
 * 而且这套渐变能随项目风格调。
 */
function createStudioEnvironmentTexture() {
  const width = 1024;
  const height = 512;
  const canvas = document.createElement('canvas');
  canvas.width = width;
  canvas.height = height;
  const ctx = canvas.getContext('2d');

  // 竖向渐变：天顶亮、地平线中性、地面深。金属曲面会沿这个梯度出现明暗过渡，
  // 形状才读得出来；纯色环境会让金属变成一块没有起伏的灰片。
  const sky = ctx.createLinearGradient(0, 0, 0, height);
  sky.addColorStop(0.0, '#ffffff');
  sky.addColorStop(0.34, '#d8dee4');
  sky.addColorStop(0.5, '#8b939c');
  sky.addColorStop(0.62, '#4b525a');
  sky.addColorStop(1.0, '#1b1f24');
  ctx.fillStyle = sky;
  ctx.fillRect(0, 0, width, height);

  // 顶部条光 + 侧向柔光板：给金属提供可辨认的反射亮斑。
  // 判断「这处到底是不是金属」，靠的就是这种硬亮斑，而不是整体变亮变暗。
  ctx.filter = 'blur(26px)';
  ctx.fillStyle = 'rgba(255,255,255,0.95)';
  ctx.fillRect(width * 0.12, height * 0.06, width * 0.34, height * 0.1);
  ctx.fillStyle = 'rgba(226,236,247,0.75)';
  ctx.fillRect(width * 0.62, height * 0.12, width * 0.26, height * 0.14);
  ctx.fillStyle = 'rgba(255,244,224,0.55)';
  ctx.fillRect(width * 0.02, height * 0.3, width * 0.16, height * 0.3);
  ctx.filter = 'none';

  const equirect = new THREE.CanvasTexture(canvas);
  equirect.mapping = THREE.EquirectangularReflectionMapping;
  equirect.colorSpace = THREE.SRGBColorSpace;

  const generator = new THREE.PMREMGenerator(renderer);
  generator.compileEquirectangularShader();
  const target = generator.fromEquirectangular(equirect);
  // 源贴图与生成器都不再需要：只留 PMREM 结果给材质采样
  equirect.dispose();
  generator.dispose();
  return target.texture;
}

const environmentTexture = createStudioEnvironmentTexture();

const controls = new OrbitControls(camera, renderer.domElement);
controls.enableDamping = true;
controls.dampingFactor = 0.09;
controls.screenSpacePanning = true;
controls.rotateSpeed = 0.9;
controls.zoomSpeed = 0.9;
// 左键既要转模型又要抓光球：光球命中时由捕获阶段的事件拦下来，
// 未命中时才交给 OrbitControls 旋转。中键平移，右键不映射任何动作
// （浏览器的右键手势会抢事件，拖拽手感不可靠）。
controls.mouseButtons = {
  LEFT: THREE.MOUSE.ROTATE,
  MIDDLE: THREE.MOUSE.PAN,
  RIGHT: null,
};

const loader = new GLTFLoader();

/**
 * 网格模式用的线框材质。
 * 用 MeshBasicMaterial（不受光照影响）而不是给原材质开 wireframe：
 * 原材质可能被多个网格共享，直接改会把光照模式也一起改坏。
 */
const wireframeMaterial = new THREE.MeshBasicMaterial({
  color: 0x8fd0ff,
  wireframe: true,
});

// ---------------------------------------------------------------------------
// 光照球（光源 gizmo）
// ---------------------------------------------------------------------------

/**
 * 光照球相关的全部运行时状态。
 *
 * 为什么单独放一个对象：拖拽状态、平面、抓取偏移都是一次拖拽内的临时量，
 * 混进主 state 会让人以为它们是持久配置。
 */
const lightRig = {
  /** 包含球体 / 光晕 / 拾取球的组，位置就等于光源位置 */
  group: new THREE.Group(),
  /** 可见球体（示意光源位置） */
  sphere: null,
  /** 半透明光晕，让小球在浅色模型上也能看见 */
  halo: null,
  /** 不可见但可被射线命中的大球：把可抓取范围放大，避免精确点中 3 像素 */
  hit: null,
  /** 从光源指向模型中心的辅助线，用来看清「光从哪个方向来」 */
  aim: null,
  /** 是否正在拖拽 */
  dragging: false,
  /** 拖拽中的指针 id，用于 setPointerCapture 与 pointerup 配对 */
  pointerId: null,
  /** 拖拽平面（过光源、垂直于视线），鼠标射线与它求交得到新位置 */
  plane: new THREE.Plane(),
  /** 抓取点与光源中心的偏移，避免一按下去球就跳到鼠标位置 */
  grabOffset: new THREE.Vector3(),
  /** 球体当前半径（米），随模型尺寸变化 */
  radius: 0.03,
};

/** 当前按住的键（小写）；只在拖拽光源时参与移动计算。 */
const pressedKeys = new Set();

function buildLightGizmo() {
  const sphere = new THREE.Mesh(
    new THREE.SphereGeometry(1, 24, 16),
    new THREE.MeshBasicMaterial({
      color: 0xffffff,
      // 关闭深度测试：作为 gizmo 应该在模型前面，不该被挡在几何体后面
      depthTest: false,
      transparent: true,
      opacity: 0.96,
    })
  );
  sphere.renderOrder = 31;

  const halo = new THREE.Mesh(
    new THREE.SphereGeometry(1, 20, 14),
    new THREE.MeshBasicMaterial({
      color: 0xffffff,
      depthTest: false,
      transparent: true,
      opacity: 0.16,
      depthWrite: false,
    })
  );
  halo.renderOrder = 30;
  halo.scale.setScalar(2.1);

  const hit = new THREE.Mesh(
    new THREE.SphereGeometry(1, 12, 10),
    new THREE.MeshBasicMaterial({
      transparent: true,
      opacity: 0,
      depthWrite: false,
    })
  );
  hit.scale.setScalar(2.6);
  hit.renderOrder = 29;

  lightRig.sphere = sphere;
  lightRig.halo = halo;
  lightRig.hit = hit;
  lightRig.group.add(sphere, halo, hit);

  const aimGeometry = new THREE.BufferGeometry();
  aimGeometry.setAttribute('position', new THREE.BufferAttribute(new Float32Array(6), 3));
  const aim = new THREE.Line(
    aimGeometry,
    new THREE.LineBasicMaterial({
      color: 0xffffff,
      transparent: true,
      opacity: 0.28,
      depthTest: false,
    })
  );
  aim.renderOrder = 28;
  lightRig.aim = aim;

  scene.add(lightRig.group, aim);
  updateLightGizmo();
}

/** 按模型尺寸刷新球体半径：太大挡模型，太小时鼠标抓不住。 */
function refreshLightGizmoScale() {
  const maxDim = Math.max(state.size.x, state.size.y, state.size.z) || 1;
  lightRig.radius = Math.max(maxDim * 0.022, 1e-4);
}

/** 把光源放到模型右上前方的默认位置（换模型、复位外观时调用）。 */
function placeLightDefault() {
  const maxDim = Math.max(state.size.x, state.size.y, state.size.z) || 1;
  keyLight.position
    .copy(state.center)
    .add(LIGHT_DEFAULT_DIRECTION.clone().normalize().multiplyScalar(maxDim * 2.2));
  updateLightGizmo();
}

/** 约束光源到模型中心的距离：太近方向会退化，太远球会飞出可视区。 */
function clampLightPosition() {
  const maxDim = Math.max(state.size.x, state.size.y, state.size.z) || 1;
  const offset = keyLight.position.clone().sub(state.center);
  const distance = offset.length();
  const minDistance = maxDim * 0.15;
  const maxDistance = maxDim * 12;
  if (distance < 1e-6) {
    offset.copy(LIGHT_DEFAULT_DIRECTION).normalize();
  }
  const clamped = Math.min(Math.max(distance, minDistance), maxDistance);
  keyLight.position.copy(state.center).add(offset.normalize().multiplyScalar(clamped));
}

/** 同步 gizmo 的位置、大小与瞄准线；每帧调用（光源位置可能被拖拽或键盘改动）。 */
function updateLightGizmo() {
  if (!lightRig.sphere) return;
  const radius = lightRig.radius;
  lightRig.group.position.copy(keyLight.position);
  lightRig.sphere.scale.setScalar(radius);
  lightRig.halo.scale.setScalar(radius * 2.1);
  lightRig.hit.scale.setScalar(radius * 2.6);

  keyLight.target.position.copy(state.center);
  keyLight.target.updateMatrixWorld();

  const positions = lightRig.aim.geometry.attributes.position;
  positions.setXYZ(0, keyLight.position.x, keyLight.position.y, keyLight.position.z);
  positions.setXYZ(1, state.center.x, state.center.y, state.center.z);
  positions.needsUpdate = true;
  lightRig.aim.geometry.computeBoundingSphere();
}

/** 左上角显示光源相对模型中心的偏移，用键盘微调时能看到「动了多少米」。 */
function updateLightReadout() {
  if (!dom.lightReadout) return;
  const offset = keyLight.position.clone().sub(state.center);
  const maxDim = Math.max(state.size.x, state.size.y, state.size.z) || 1;
  const useCentimeters = maxDim < 1;
  const factor = useCentimeters ? 100 : 1;
  const unit = useCentimeters ? 'cm' : 'm';
  const values = [offset.x, offset.y, offset.z].map((value) => (value * factor).toFixed(2));
  dom.lightReadout.innerHTML =
    `光源 <b>${values.join(', ')}</b> ${unit}（相对模型中心）`;
}

// ---------------------------------------------------------------------------
// 显示：状态栏 / 统计
// ---------------------------------------------------------------------------

/** 状态栏文字；isError=true 时标红。 */
function setStatus(text, isError = false) {
  dom.status.textContent = text;
  dom.status.classList.toggle('error', isError);
}

/** 数字加千分位，面数更易读。 */
function formatInt(value) {
  return Number(value).toLocaleString('en-US');
}

/** 长度按同一个单位显示：最大值小于 1 米时整行用厘米，避免出现「100.0 cm × 3.4 cm」混排。 */
function formatSizeRow(size) {
  const maxDim = Math.max(size.x, size.y, size.z);
  const useCentimeters = Math.abs(maxDim) < 1;
  const values = [size.x, size.y, size.z].map((value) =>
    useCentimeters ? (value * 100).toFixed(1) : value.toFixed(3)
  );
  return `${values.join(' × ')} ${useCentimeters ? 'cm' : 'm'}`;
}

/** 统计模型信息并刷新左上角读数。 */
function updateStats(label) {
  let triangles = 0;
  let vertices = 0;
  let meshCount = 0;
  const materials = new Set();
  const textures = new Set();
  const textureSlots = [
    'map', 'normalMap', 'roughnessMap', 'metalnessMap', 'aoMap',
    'emissiveMap', 'alphaMap', 'bumpMap', 'displacementMap',
  ];

  for (const { mesh } of state.meshes) {
    meshCount += 1;
    const geometry = mesh.geometry;
    const position = geometry.attributes.position;
    if (position) {
      vertices += position.count;
      triangles += geometry.index ? geometry.index.count / 3 : position.count / 3;
    }
    const list = Array.isArray(mesh.material) ? mesh.material : [mesh.material];
    for (const material of list) {
      if (!material) continue;
      materials.add(material.uuid);
      for (const slot of textureSlots) {
        const texture = material[slot];
        if (texture) textures.add(`${texture.image ? texture.image.width : 0}x${texture.image ? texture.image.height : 0}`);
      }
    }
  }

  const triangleCount = Math.round(triangles);
  dom.stats.innerHTML = '';

  const main = document.createElement('div');
  main.className = 'stat-main';
  main.innerHTML = `三角面 <span class="value">${formatInt(triangleCount)}</span>`;
  dom.stats.appendChild(main);

  const sub = document.createElement('div');
  sub.className = 'stat-sub';
  const parts = [
    `顶点 <b>${formatInt(vertices)}</b>`,
    `网格 <b>${formatInt(meshCount)}</b>`,
    `材质 <b>${formatInt(materials.size)}</b>`,
    `贴图 <b>${textures.size ? [...textures].join(' / ') : '无'}</b>`,
  ];
  sub.innerHTML = parts.join(' · ');
  dom.stats.appendChild(sub);

  const sizeRow = document.createElement('div');
  sizeRow.className = 'stat-sub';
  sizeRow.innerHTML = `${label} · 尺寸 <b>${formatSizeRow(state.size)}</b>`;
  dom.stats.appendChild(sizeRow);

  // 明细同时写进控制台，方便复制到文档里
  console.info('[model-viewer] 统计', {
    label,
    triangles: triangleCount,
    vertices,
    meshes: meshCount,
    materials: materials.size,
    textures: [...textures],
    sizeMeters: state.size.toArray().map((v) => Number(v.toFixed(4))),
  });
}

// ---------------------------------------------------------------------------
// 视角
// ---------------------------------------------------------------------------

/** 把模型摆到画面正中：按包围盒对角线算距离，保证整台设备完整入画。 */
function fitView() {
  const maxDim = Math.max(state.size.x, state.size.y, state.size.z) || 1;
  const fovRadians = (camera.fov * Math.PI) / 180;
  // 透明/透射材质要更近：薄壳水晶在小画幅里只剩一圈轮廓，看不出切面与折射。
  // 1.9 是给不透明件的"整台设备完整入画"，1.25 让透射件占满画面约 2/3。
  const usesTransmission = state.meshes.some(({ original }) => {
    const materials = Array.isArray(original) ? original : [original];
    return materials.some((material) => material && material.transmission > 0);
  });
  const framing = usesTransmission ? 1.25 : 1.9;
  const distance = (maxDim / 2 / Math.tan(fovRadians / 2)) * framing;

  camera.near = Math.max(maxDim / 5000, 0.0001);
  camera.far = maxDim * 500;
  camera.updateProjectionMatrix();

  // 固定的四分之三视角：既能看侧影高度，也能看出左右对称与宽度
  camera.position.copy(state.center).add(
    new THREE.Vector3(1.0, 0.62, 1.35).normalize().multiplyScalar(distance)
  );
  controls.target.copy(state.center);
  controls.minDistance = maxDim * 0.02;
  controls.maxDistance = maxDim * 40;
  controls.update();
}// ---------------------------------------------------------------------------
// 显示模式 / 光照 / 背景
// ---------------------------------------------------------------------------

/** 切换光照（原材质）与网格（线框）显示；按钮高亮同步。 */
function setMode(mode) {
  state.mode = mode;
  dom.modeLit.classList.toggle('on', mode === 'lit');
  dom.modeMesh.classList.toggle('on', mode === 'mesh');
  for (const { mesh, original } of state.meshes) {
    mesh.material = mode === 'mesh' ? wireframeMaterial : original;
  }
}

/**
 * 应用光色与亮度。
 * 亮度同时缩放主光与环境光，这样拖到 0 就是全黑、拖到 3 是过曝，
 * 便于判断贴图本身是不是过暗（而不是被环境光「垫」出了一个假亮度）。
 */
function applyLighting() {
  const color = dom.lightColor.value;
  const intensity = Number(dom.lightIntensity.value);
  keyLight.color.set(color);
  ambientLight.color.set(color);
  keyLight.intensity = 2.0 * intensity;
  ambientLight.intensity = 0.45 * intensity;
  dom.lightValue.textContent = intensity.toFixed(2);

  // 光照球跟着光色变：一眼能看出「现在打的是什么颜色的光」
  if (lightRig.sphere) {
    lightRig.sphere.material.color.set(color);
    lightRig.halo.material.color.set(color);
    lightRig.aim.material.color.set(color);
  }
}

/** 背景取纯色；网格模式默认背景更暗，线框对比更清楚，但用户改了就以用户为准。 */
function applyBackground() {
  // 折射检验室开着时背景由房间盒子提供；再设纯色会从盒子外漏出来（缩放后能看见）。
  scene.background = state.refractionRoom ? null : new THREE.Color(dom.backgroundColor.value);
}

/**
 * 折射检验室的格子贴图：深色底 + 亮色网格线。
 *
 * 为什么要高频格子而不是一张好看的房间照片：`KHR_materials_transmission` 是**屏幕空间**的 ——
 * 它只弯折"画面上已有的像素"。背景是低频渐变色时，折射前后采样到的是同一种颜色，
 * 画出来跟普通半透明一模一样，肉眼无法区分"真折射"和"alpha 混合"。
 * 格子提供高频参照：同一个切面内的格子被整体推开，相邻切面推开方向不同，
 * 于是"透过水晶看到的房间"出现错位与拉伸 —— 这才是折射生效的判据。
 */
function createRefractionRoomTexture() {
  const size = 512;
  const canvas = document.createElement('canvas');
  canvas.width = size;
  canvas.height = size;
  const ctx = canvas.getContext('2d');
  ctx.fillStyle = '#262e38';
  ctx.fillRect(0, 0, size, size);

  const cells = 8;
  const step = size / cells;
  // 交替格底色：让格子既有线也有面，折射时能看出"面被拉伸"而不只是"线错位"。
  for (let row = 0; row < cells; row += 1) {
    for (let column = 0; column < cells; column += 1) {
      if ((row + column) % 2 === 0) {
        ctx.fillStyle = '#333c48';
        ctx.fillRect(column * step, row * step, step, step);
      }
    }
  }
  ctx.strokeStyle = '#b4cae6';
  ctx.lineWidth = 5;
  for (let index = 0; index <= cells; index += 1) {
    const position = index * step;
    ctx.beginPath();
    ctx.moveTo(position, 0);
    ctx.lineTo(position, size);
    ctx.moveTo(0, position);
    ctx.lineTo(size, position);
    ctx.stroke();
  }
  // 一盏斜放的亮斑：给高光一个"可辨认的反射源"，也让折射后的亮斑不会撞到同一处。
  const glow = ctx.createRadialGradient(size * 0.62, size * 0.3, size * 0.02, size * 0.62, size * 0.3, size * 0.42);
  glow.addColorStop(0, 'rgba(255,252,240,0.95)');
  glow.addColorStop(0.35, 'rgba(226,238,255,0.35)');
  glow.addColorStop(1, 'rgba(226,238,255,0)');
  ctx.fillStyle = glow;
  ctx.fillRect(0, 0, size, size);

  const texture = new THREE.CanvasTexture(canvas);
  texture.colorSpace = THREE.SRGBColorSpace;
  texture.wrapS = THREE.RepeatWrapping;
  texture.wrapT = THREE.RepeatWrapping;
  texture.repeat.set(2, 2);
  return texture;
}

/** 折射检验室：一个内翻的大盒子，把模型与相机一起包住。 */
let refractionRoomMesh = null;

/**
 * 按当前模型尺寸重建房间盒子。
 *
 * 边长取包围球半径的 4 倍：相机默认在 2.6×半径处，盒子必须比相机更远，
 * 否则相机会跑到盒子外面、房间消失。盒子用 `BackSide`，所以从里面看得到内壁。
 */
function updateRefractionRoom() {
  if (!refractionRoomMesh) return;
  const radius = Math.max(state.size.length() * 0.5, 0.4);
  refractionRoomMesh.geometry.dispose();
  refractionRoomMesh.geometry = new THREE.BoxGeometry(radius * 8, radius * 8, radius * 8);
  refractionRoomMesh.position.copy(state.center);
}

/** 开关折射检验室；开启时把纯色背景让给房间内壁。 */
function applyRefractionRoom() {
  if (state.refractionRoom && !refractionRoomMesh) {
    // MeshBasicMaterial：房间是"背景板"，不该被主光照亮或被环境反射影响，
    // 否则 A/B 时光照一变、格子亮度也跟着变，判据就不稳了。
    refractionRoomMesh = new THREE.Mesh(
      new THREE.BoxGeometry(1, 1, 1),
      new THREE.MeshBasicMaterial({ map: createRefractionRoomTexture(), side: THREE.BackSide })
    );
    scene.add(refractionRoomMesh);
  }
  if (refractionRoomMesh) {
    refractionRoomMesh.visible = state.refractionRoom;
    if (state.refractionRoom) updateRefractionRoom();
  }
  dom.refractionRoom.classList.toggle('on', state.refractionRoom);
  applyBackground();
}

/**
 * 开关环境反射（IBL）。
 *
 * 为什么要让用户能关：金属度贴图生效的前提是有环境反射，关掉之后金属区域会变黑。
 * A/B 一眼就能分辨「金色是不是真的变金属了」，而不是「整体变亮/变暗了」。
 * 切换后必须让材质重编译：环境贴图属于着色器宏，不标 needsUpdate 会继续用旧的。
 */
function applyEnvironment() {
  const enabled = state.environment;
  scene.environment = enabled ? environmentTexture : null;
  for (const { original } of state.meshes) {
    const materials = Array.isArray(original) ? original : [original];
    for (const material of materials) {
      if (!material) continue;
      material.envMapIntensity = ENVIRONMENT_INTENSITY;
      material.needsUpdate = true;
    }
  }
  dom.envToggle.classList.toggle('on', enabled);
}

// ---------------------------------------------------------------------------
// 加载与释放
// ---------------------------------------------------------------------------

/** 释放当前模型占用的 GPU 资源，避免连续换模型时显存只增不减。 */
function disposeCurrentModel() {
  if (state.root) {
    const textures = new Set();
    state.root.traverse((object) => {
      if (!object.isMesh) return;
      if (object.geometry) object.geometry.dispose();
      const list = Array.isArray(object.material) ? object.material : [object.material];
      for (const material of list) {
        if (!material) continue;
        for (const value of Object.values(material)) {
          if (value && value.isTexture && value !== wireframeMaterial) textures.add(value);
        }
        // 线框材质是全局共享的，不能随某个模型一起 dispose
        if (material !== wireframeMaterial) material.dispose();
      }
    });
    for (const texture of textures) texture.dispose();
    scene.remove(state.root);
  }

  state.root = null;
  state.meshes = [];
}

/** 记录模型统计信息并结束加载：取景、刷新读数、切回光照模式。 */
function finishLoad(label) {
  state.root.traverse((object) => {
    if (!object.isMesh) return;
    state.meshes.push({ mesh: object, original: object.material });
  });

  if (!state.meshes.length) {
    setStatus('模型里没有可显示的网格', true);
    return;
  }

  const bbox = new THREE.Box3().setFromObject(state.root);
  bbox.getSize(state.size);
  bbox.getCenter(state.center);

  setMode(state.mode);
  // 新模型的材质是新的：envMapIntensity 与环境贴图开关都要重新应用一次
  applyEnvironment();
  fitView();
  // 新模型可能换了尺寸：折射检验室的盒子要重新包住它
  if (state.refractionRoom) applyRefractionRoom();
  // 新模型换尺寸了：光照球半径要跟着变，光源默认位置也重新摆一次
  refreshLightGizmoScale();
  placeLightDefault();
  updateLightReadout();
  updateStats(label);
  setStatus(`已加载：${label}`);

  // 透射材质（`KHR_materials_transmission`）必须背后有东西才看得出透明与折射：
  // 纯色背景下它与普通半透明在画面上完全一样，很容易被误判成"材质没导进来"。
  // 所以这里自动打开折射检验室 —— 这是工具的正确默认，用户随时可以关。
  const usesTransmission = state.meshes.some(({ original }) => {
    const materials = Array.isArray(original) ? original : [original];
    return materials.some((material) => material && material.transmission > 0);
  });
  if (usesTransmission && !state.refractionRoom) {
    state.refractionRoom = true;
    applyRefractionRoom();
    setStatus(`已加载：${label}（透射材质：已自动打开「折射检验室」，否则看不出折射）`);
  }
}

/**
 * 解析一份模型二进制并换成当前显示。
 * 先 `fetch` 再 `parse` 而不是直接 `loader.load(url)`：HTTP 错误时能把服务端返回的
 * 中文提示原样显示出来，否则 GLTFLoader 只会抛一个难懂的 JSON 解析错误。
 *
 * @param source 产生 ArrayBuffer 的异步函数
 * @param label 显示在状态栏与统计里的来源描述
 */
async function loadModelBuffer(source, label) {
  setStatus(`加载中… ${label}`);
  let buffer;
  try {
    buffer = await source();
  } catch (error) {
    setStatus(`加载失败：${error && error.message ? error.message : error}`, true);
    return;
  }

  loader.parse(
    buffer,
    '',
    (gltf) => {
      disposeCurrentModel();
      state.root = gltf.scene;
      scene.add(state.root);
      finishLoad(label);
    },
    (error) => {
      console.error('[model-viewer] 解析失败', error);
      setStatus(
        `解析失败：${error && error.message ? error.message : error}（.gltf 若引用外部贴图/模型，请改用 .glb）`,
        true
      );
    }
  );
}

/** 按路径加载（绝对路径或仓库内相对路径）。 */
function loadFromPath(rawPath) {
  const path = (rawPath || '').trim();
  if (!path) {
    setStatus('请先填写模型路径', true);
    dom.pathInput.focus();
    return;
  }
  loadModelBuffer(async () => {
    const response = await fetch(`/api/open?path=${encodeURIComponent(path)}`);
    if (!response.ok) {
      const message = await response.text();
      throw new Error(message || `HTTP ${response.status}`);
    }
    return response.arrayBuffer();
  }, path);
}

/** 按浏览器选中的文件加载；不需要服务器读盘，任意位置的文件都能用。 */
function loadFromFile(file) {
  if (!file) return;
  if (!/\.(glb|gltf)$/i.test(file.name)) {
    setStatus('只支持 .glb / .gltf 文件', true);
    return;
  }
  dom.pathInput.value = '';
  loadModelBuffer(() => file.arrayBuffer(), file.name);
}

// ---------------------------------------------------------------------------
// 事件绑定
// ---------------------------------------------------------------------------

function bindEvents() {
  dom.fileInput.addEventListener('change', () => {
    const file = dom.fileInput.files && dom.fileInput.files[0];
    loadFromFile(file);
    // 清空以便再次选同一个文件也能触发 change
    dom.fileInput.value = '';
  });

  dom.loadButton.addEventListener('click', () => loadFromPath(dom.pathInput.value));

  dom.pathInput.addEventListener('keydown', (event) => {
    if (event.key === 'Enter') loadFromPath(dom.pathInput.value);
  });

  dom.fitButton.addEventListener('click', fitView);

  dom.exportViewsButton.addEventListener('click', () => {
    // 导出期间禁用按钮：一张 1024² 图要渲染 + base64 + 写盘，连点会排队并互相覆盖
    dom.exportViewsButton.disabled = true;
    exportMultiviews()
      .catch((error) => setStatus(`导出失败：${error.message}`, true))
      .finally(() => {
        dom.exportViewsButton.disabled = false;
      });
  });

  dom.modeLit.addEventListener('click', () => setMode('lit'));
  dom.modeMesh.addEventListener('click', () => setMode('mesh'));

  dom.lightColor.addEventListener('input', applyLighting);
  dom.lightIntensity.addEventListener('input', applyLighting);
  dom.backgroundColor.addEventListener('input', applyBackground);

  dom.envToggle.addEventListener('click', () => {
    state.environment = !state.environment;
    applyEnvironment();
    setStatus(
      state.environment
        ? '环境反射已开'
        : '环境反射已关：金属区域会发黑，此时不要用它判断金属贴图的好坏'
    );
  });

  dom.refractionRoom.addEventListener('click', () => {
    state.refractionRoom = !state.refractionRoom;
    applyRefractionRoom();
    setStatus(
      state.refractionRoom
        ? '折射检验室已开：背后是格子房间，透明材质的弯折才看得出来'
        : '折射检验室已关：纯色背景下的透明与折射在画面上无法区分'
    );
  });

  dom.resetAppearance.addEventListener('click', () => {
    dom.lightColor.value = APPEARANCE_DEFAULTS.lightColor;
    dom.lightIntensity.value = String(APPEARANCE_DEFAULTS.lightIntensity);
    dom.backgroundColor.value = APPEARANCE_DEFAULTS.background;
    state.environment = APPEARANCE_DEFAULTS.environment;
    state.refractionRoom = false;
    applyLighting();
    applyBackground();
    applyEnvironment();
    applyRefractionRoom();
    // 光方位也算「外观」：复位时一并回到默认右上前方
    placeLightDefault();
    updateLightReadout();
  });

  // 拖放：从资源管理器把 .glb 拖进窗口即可加载
  let dragDepth = 0;
  window.addEventListener('dragenter', (event) => {
    event.preventDefault();
    dragDepth += 1;
    dom.dropMask.classList.remove('hidden');
  });
  window.addEventListener('dragover', (event) => event.preventDefault());
  window.addEventListener('dragleave', (event) => {
    event.preventDefault();
    dragDepth = Math.max(0, dragDepth - 1);
    if (dragDepth === 0) dom.dropMask.classList.add('hidden');
  });
  window.addEventListener('drop', (event) => {
    event.preventDefault();
    dragDepth = 0;
    dom.dropMask.classList.add('hidden');
    const file = event.dataTransfer && event.dataTransfer.files && event.dataTransfer.files[0];
    if (file) loadFromFile(file);
  });

  bindLightDragEvents();
}

// ---------------------------------------------------------------------------
// 光源拖拽与键盘微调
// ---------------------------------------------------------------------------

const raycaster = new THREE.Raycaster();
const pointerNdc = new THREE.Vector2();
const scratchVector = new THREE.Vector3();
const scratchVector2 = new THREE.Vector3();

/** 把鼠标事件换算成 [-1,1] 的归一化设备坐标（NDC），射线用。 */
function updatePointerNdc(event) {
  const rect = renderer.domElement.getBoundingClientRect();
  pointerNdc.x = ((event.clientX - rect.left) / rect.width) * 2 - 1;
  pointerNdc.y = -((event.clientY - rect.top) / rect.height) * 2 + 1;
}

/** 射线是否命中光照球（用放大后的拾取球，容忍手抖）。 */
function hitLightGizmo(event) {
  if (!lightRig.hit) return false;
  updatePointerNdc(event);
  raycaster.setFromCamera(pointerNdc, camera);
  return raycaster.intersectObject(lightRig.hit, false).length > 0;
}

/** 开始拖拽光源：记录抓取偏移与拖拽平面，并暂停轨道控制避免抢事件。 */
function beginLightDrag(event) {
  const rect = renderer.domElement.getBoundingClientRect();
  pointerNdc.x = ((event.clientX - rect.left) / rect.width) * 2 - 1;
  pointerNdc.y = -((event.clientY - rect.top) / rect.height) * 2 + 1;
  raycaster.setFromCamera(pointerNdc, camera);

  // 拖拽平面过光源、垂直于当前视线：鼠标怎么走，光源就怎么在「屏幕平面」上走
  camera.getWorldDirection(scratchVector);
  lightRig.plane.setFromNormalAndCoplanarPoint(scratchVector, keyLight.position);

  if (!raycaster.ray.intersectPlane(lightRig.plane, scratchVector2)) return;

  lightRig.grabOffset.copy(keyLight.position).sub(scratchVector2);
  lightRig.dragging = true;
  lightRig.pointerId = event.pointerId;

  // 拖拽期间关掉轨道控制，避免左键同时被当成「转模型」
  controls.enabled = false;
  renderer.domElement.style.cursor = 'grabbing';
  renderer.domElement.setPointerCapture(event.pointerId);
  setStatus('拖拽光源中：W/A/S/D 平移 · Q/E 升降 · Shift 微调（Esc 退出）');
}

/** 拖拽中：把鼠标射线投到拖拽平面上，加上抓取偏移就是光源新位置。 */
function moveLightWithPointer(event) {
  if (!lightRig.dragging || event.pointerId !== lightRig.pointerId) return;
  updatePointerNdc(event);
  raycaster.setFromCamera(pointerNdc, camera);

  if (!raycaster.ray.intersectPlane(lightRig.plane, scratchVector)) return;

  keyLight.position.copy(scratchVector).add(lightRig.grabOffset);
  clampLightPosition();
  updateLightGizmo();
  updateLightReadout();
}

/** 结束拖拽：恢复轨道控制与光标。 */
function endLightDrag() {
  if (!lightRig.dragging) return;
  if (lightRig.pointerId !== null && renderer.domElement.hasPointerCapture(lightRig.pointerId)) {
    renderer.domElement.releasePointerCapture(lightRig.pointerId);
  }
  lightRig.dragging = false;
  lightRig.pointerId = null;
  controls.enabled = true;
  renderer.domElement.style.cursor = '';
  setStatus('光源已移动（「复位」可恢复默认方位）');
}

/**
 * 键盘微调光源。
 *
 * 只在拖拽光源期间生效：
 * - W/A/S/D 在「相机的水平面」上移动，符合人对「屏幕里往哪推」的直觉；
 * - Q/E 沿世界 Y 升降（向上是绝对方向，不随相机的俯仰翻转）；
 * - 按住 Shift 降到 1/4 速度，用于毫米级对位。
 * 速度按模型尺寸缩放，换一个 12 m 的船和一个 19 cm 的锚点模型手感一致。
 */
function moveLightWithKeys(deltaSeconds) {
  if (!lightRig.dragging) return;
  if (!pressedKeys.size) return;

  let forwardAmount = 0;
  let rightAmount = 0;
  let upAmount = 0;
  if (pressedKeys.has('w')) forwardAmount += 1;
  if (pressedKeys.has('s')) forwardAmount -= 1;
  if (pressedKeys.has('d')) rightAmount += 1;
  if (pressedKeys.has('a')) rightAmount -= 1;
  if (pressedKeys.has('q')) upAmount += 1;
  if (pressedKeys.has('e')) upAmount -= 1;
  if (!forwardAmount && !rightAmount && !upAmount) return;

  const maxDim = Math.max(state.size.x, state.size.y, state.size.z) || 1;
  const speed = maxDim * (pressedKeys.has('shift') ? 0.16 : 0.65) * deltaSeconds;

  // 相机朝向压到水平面，避免俯视时按 W 变成「往地里钻」
  camera.getWorldDirection(scratchVector);
  scratchVector.y = 0;
  if (scratchVector.lengthSq() < 1e-8) scratchVector.set(0, 0, -1);
  scratchVector.normalize();
  const rightAxis = scratchVector2.crossVectors(scratchVector, camera.up).normalize();

  keyLight.position
    .addScaledVector(scratchVector, forwardAmount * speed)
    .addScaledVector(rightAxis, rightAmount * speed);
  keyLight.position.y += upAmount * speed;

  clampLightPosition();
  updateLightGizmo();
  updateLightReadout();
}

function bindLightDragEvents() {
  const canvas = renderer.domElement;

  // 关键的取舍：左键既要「抓光球」又要「转模型」。
  // OrbitControls 的 pointerdown 监听在 canvas 上，只要它收到事件就会开始旋转；
  // 所以在 document 的**捕获阶段**先判一次是否命中光球，命中就拦下事件，
  // 让它根本传不到 canvas（顺带把 controls.enabled 关掉），未命中则不插手。
  document.addEventListener(
    'pointerdown',
    (event) => {
      if (event.button !== 0) return;
      if (event.target !== canvas) return;
      if (!hitLightGizmo(event)) return;
      event.preventDefault();
      event.stopPropagation();
      beginLightDrag(event);
    },
    true
  );

  canvas.addEventListener('pointermove', (event) => {
    if (lightRig.dragging) {
      moveLightWithPointer(event);
      return;
    }
    // 只在没有按键按下时做悬停反馈：旋转中改光标会闪，且此时不该提示「可抓」
    if (event.buttons !== 0) return;
    canvas.style.cursor = hitLightGizmo(event) ? 'grab' : '';
  });

  // 松开即结束：拖拽由指针捕获维持，鼠标移出画布再松开也能收到
  canvas.addEventListener('pointerup', () => endLightDrag());
  canvas.addEventListener('pointercancel', () => endLightDrag());

  // 切窗口 / 失焦时收尾，否则会一直卡在「拖拽中」
  window.addEventListener('blur', () => endLightDrag());

  window.addEventListener('keydown', (event) => {
    const tag = (event.target && event.target.tagName) || '';
    if (['INPUT', 'SELECT', 'TEXTAREA'].includes(tag)) return;
    const key = event.key.toLowerCase();
    if (['w', 'a', 's', 'd', 'q', 'e', 'shift'].includes(key)) {
      pressedKeys.add(key);
      if (lightRig.dragging) event.preventDefault();
    }
    // Esc 中止拖拽，方便误抓时退出
    if (key === 'escape' && lightRig.dragging) endLightDrag();
  });

  window.addEventListener('keyup', (event) => {
    pressedKeys.delete(event.key.toLowerCase());
  });
}

/** 取路径输入框的自动补全候选（仓库内已有模型）。 */async function loadRepoModelList() {
  try {
    const response = await fetch('/api/repo-models', { cache: 'no-store' });
    if (!response.ok) return;
    const paths = await response.json();
    dom.repoList.innerHTML = '';
    for (const path of paths) {
      const option = document.createElement('option');
      option.value = path;
      dom.repoList.appendChild(option);
    }
    // 仓库里有模型时预填第一个并直接加载，省掉一次手打；
    // 想换别的模型，改路径框或「选择文件…」即可
    if (paths.length && !dom.pathInput.value) {
      dom.pathInput.value = paths[0];
      loadFromPath(paths[0]);
    }
  } catch {
    // 补全只是便利功能，失败不影响加载
  }
}

/** 读取 `?path=`：生成工具启动查看器时用它指定「就看这一个模型」。 */
function readRequestedPath() {
  const params = new URLSearchParams(location.search);
  return (params.get('path') || '').trim();
}

// ---------------------------------------------------------------------------
// 多视图导出（给 Tripo 多视图重建用）
// ---------------------------------------------------------------------------

/**
 * 导出配置。
 *
 * 为什么是正投影：Tripo 的多视图重建假设四张图是「同一物体、同一光照」，透视畸变
 * 会让四个方向的比例对不上，重建出来的机头会偏胖或机翼被拉歪。
 */
const MULTIVIEW_EXPORT = {
  /** 输出边长（像素）。Tripo 只要求 ≥256，1024 足够看清金色环带这类细结构 */
  pixelSize: 1024,
  /**
   * 底色：中性中灰。
   *
   * 为什么不用纯白：这艘船的主色就是近白（贴图 p50≈0.92），白底会让轮廓和亮面板糊在一起，
   * 既影响 Tripo 判轮廓，也让「按内容裁切」和统计测不准。纯黑又会吃掉暗部细节。
   */
  background: 0x8f8f8f,
  /**
   * 背景色的 RGB 三元组，用于「按内容裁切」时识别背景像素。
   * 必须单独写死，不能从 THREE.Color 反算：three.js 默认开启颜色管理，
   * `new THREE.Color(0xf2f2f2).r` 得到的是线性值 0.876，反算成 223 与真实 242 差 19，
   * 会让整张图被判成「全是模型」，裁切静默失效。
   */
  backgroundRgb: [143, 143, 143],
  /** 素模（clay）颜色：中性灰，只表达形体，不带任何贴图信息 */
  clayColor: 0xc8c8c8,
  /** 留白比例：裁切后四周各留 6% 边距，防止机翼尖端被裁掉，也符合 Tripo「整个物体在画面内」的要求 */
  marginRatio: 0.06,
  /** 落盘目录（仓库内相对路径）；每次导出覆盖同名文件，避免视图版本越堆越多 */
  outputDir: 'docs/resources/starship/views',
};

/**
 * 四个正交视角。模型按 Tripo 导出约定「+X 为机头、+Y 为上方」，
 * 所以机头方向取包围盒最长轴并且正方向朝前。
 *
 * `extra` 为 true 的视角只用于人工自查，不上传 Tripo（仰视图能直接看底部有没有金色纹路）。
 */
const MULTIVIEW_VIEWS = [
  { name: 'front', direction: [1, 0, 0], extra: false },
  { name: 'right', direction: [0, 0, 1], extra: false },
  { name: 'back', direction: [-1, 0, 0], extra: false },
  { name: 'left', direction: [0, 0, -1], extra: false },
  { name: 'bottom', direction: [0, -1, 0], extra: true },
];

/**
 * 把当前模型渲染成一组正投影视图并写回仓库。
 *
 * 两种材质各出一套：
 * - `clay`：中性灰素模。用于「只要几何」的重建路径——旧贴图再脏也不会被带进新模型。
 * - `texture`：带原贴图。用于「几何+贴图一起重建」的路径——金色环带能被识别并保留。
 *
 * 每张图画完会按内容裁切（只留 6% 边距）：
 * 不裁的话，机头方向的投影只占画面 8%，Tripo 会把大半张图当成空白，
 * 重建出来的细节密度和比例都吃亏。
 *
 * @param options.outputDir 覆盖默认落盘目录（相对仓库根）
 * @param options.materials 只导出指定材质，默认两套都出
 * @param options.suffix 文件名后缀，用于同一次导出里区分不同变体（如 `-nogear`）
 * @param options.clipBelowY 裁切面高度（已居中坐标系，米）。低于该面的几何不参与渲染，
 *        用于「起落架收起」变体：把突出的起落架整体切掉，四视图里就只剩干净机腹。
 * @returns 每张图的仓库内相对路径
 */
async function exportMultiviews(options = {}) {
  if (!state.root || !state.meshes.length) {
    setStatus('先加载模型，再导出四视图', true);
    return [];
  }

  const outputDir = (options.outputDir || MULTIVIEW_EXPORT.outputDir).replace(/\/+$/, '');
  const materials = options.materials || ['clay', 'texture'];
  const suffix = options.suffix || '';
  const pixelSize = MULTIVIEW_EXPORT.pixelSize;

  // 独立的离屏渲染器：不能复用主渲染器，否则会改掉用户当前看到的画布尺寸与背景
  const exportCanvas = document.createElement('canvas');
  exportCanvas.width = pixelSize;
  exportCanvas.height = pixelSize;
  const exportRenderer = new THREE.WebGLRenderer({
    canvas: exportCanvas,
    antialias: true,
    // 读像素前不做一次额外渲染也能拿到内容
    preserveDrawingBuffer: true,
  });
  exportRenderer.setPixelRatio(1);
  exportRenderer.setSize(pixelSize, pixelSize, false);
  exportRenderer.outputColorSpace = THREE.SRGBColorSpace;
  // 不做色调映射：ACES 会把高光压暗并把金色压成土黄，
  // 导出的图会被 Tripo 当成真实颜色抄进新模型的贴图
  exportRenderer.toneMapping = THREE.NoToneMapping;
  exportRenderer.localClippingEnabled = Boolean(options.clipBelowY !== undefined);

  const exportScene = new THREE.Scene();
  exportScene.background = new THREE.Color(MULTIVIEW_EXPORT.background);

  // 克隆一份并居中：相机与平行光都以世界原点为参照，居中后四视图的比例才一致
  const clone = state.root.clone(true);
  const bbox = new THREE.Box3().setFromObject(clone);
  const size = new THREE.Vector3();
  const center = new THREE.Vector3();
  bbox.getSize(size);
  bbox.getCenter(center);
  clone.position.sub(center);
  exportScene.add(clone);

  // 每个视角都必须「同一套光照」，否则 Tripo 会把明暗差异当成形体差异。
  // 做法是把光挂在相机上：光源随相机一起转，四张图看到的明暗关系完全相同。
  const exportCamera = new THREE.OrthographicCamera(-1, 1, 1, -1, 0.01, 1000);
  exportScene.add(exportCamera);

  const keyLight = new THREE.DirectionalLight(0xffffff, 2.4);
  keyLight.position.set(2.4, 3.2, 2.0);
  exportCamera.add(keyLight);
  const fillLight = new THREE.DirectionalLight(0xffffff, 0.85);
  fillLight.position.set(-3.2, 0.4, 1.2);
  exportCamera.add(fillLight);
  const ambientLight = new THREE.HemisphereLight(0xffffff, 0x8a8f96, 0.75);
  exportScene.add(ambientLight);

  // 统一的正交框：取所有视角里最大的投影范围，四张图尺度一致（重建时才不会忽大忽小）
  const uniformHalfSize = computeUniformHalfSize(size, center, clone.position);
  exportCamera.left = -uniformHalfSize;
  exportCamera.right = uniformHalfSize;
  exportCamera.top = uniformHalfSize;
  exportCamera.bottom = -uniformHalfSize;
  exportCamera.near = Math.max(uniformHalfSize / 1000, 0.0001);
  exportCamera.far = uniformHalfSize * 100;
  exportCamera.updateProjectionMatrix();

  // 材质：素模共享一个；贴图模式保留原材质（替身网格各自引用原材质，不复制贴图）
  const clayMaterial = new THREE.MeshStandardMaterial({
    color: MULTIVIEW_EXPORT.clayColor,
    roughness: 0.62,
    metalness: 0.0,
    // 裁切面挂在材质上：起落架收起变体靠它把突出的起落架整体切掉
    clippingPlanes:
      options.clipBelowY === undefined
        ? []
        : [new THREE.Plane(new THREE.Vector3(0, 1, 0), -options.clipBelowY)],
    clipShadows: true,
  });
  const originalMaterials = new Map();
  clone.traverse((object) => {
    if (!object.isMesh) return;
    originalMaterials.set(object, object.material);
    if (options.clipBelowY !== undefined) {
      // 贴图模式也要裁切：副本材质是共享引用，不能直接改原材质
      const source = Array.isArray(object.material) ? object.material : [object.material];
      const clipped = source.map((material) => {
        const copy = material.clone();
        copy.clippingPlanes = [new THREE.Plane(new THREE.Vector3(0, 1, 0), -options.clipBelowY)];
        copy.side = THREE.DoubleSide;
        return copy;
      });
      object.userData.clippedMaterials = clipped;
    }
  });

  const written = [];
  const distance = Math.max(size.x, size.y, size.z) * 3 || 1;
  const flatten = document.createElement('canvas');
  flatten.width = pixelSize;
  flatten.height = pixelSize;
  const flattenContext = flatten.getContext('2d', { willReadFrequently: true });

  try {
    for (const materialMode of materials) {
      for (const [object, material] of originalMaterials) {
        if (materialMode === 'clay') {
          object.material = clayMaterial;
        } else {
          object.material = object.userData.clippedMaterials || material;
        }
      }

      for (const view of MULTIVIEW_VIEWS) {
        if (view.extra && options.includeExtra === false) continue;

        const direction = new THREE.Vector3(...view.direction).normalize();
        exportCamera.position.copy(direction).multiplyScalar(distance);
        // 只对仰视/俯视需要换 up，否则 lookAt 会因共线退化
        exportCamera.up.set(0, 1, 0);
        exportCamera.lookAt(0, 0, 0);
        exportCamera.updateMatrixWorld(true);

        exportRenderer.render(exportScene, exportCamera);

        // 把 WebGL 画布拷到 2D 画布再读像素：WebGL 的 readPixels 需要自己处理翻转与格式
        flattenContext.drawImage(exportCanvas, 0, 0, pixelSize, pixelSize);
        const cropped = cropToContent(flatten, flattenContext, pixelSize);
        const dataUrl = cropped.toDataURL('image/png');
        const relativePath = `${outputDir}/${view.name}-${materialMode}${suffix}.png`;
        const response = await fetch('/api/save-image', {
          method: 'POST',
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify({ path: relativePath, data: dataUrl }),
        });
        if (!response.ok) {
          throw new Error(`保存 ${relativePath} 失败：${await response.text()}`);
        }
        written.push(relativePath);
      }
    }
  } finally {
    for (const [object, material] of originalMaterials) object.material = material;
    for (const [object] of originalMaterials) {
      for (const copy of object.userData.clippedMaterials || []) copy.dispose();
      delete object.userData.clippedMaterials;
    }
    clayMaterial.dispose();
    exportRenderer.dispose();
    exportScene.remove(clone);
  }

  setStatus(`已导出 ${written.length} 张视图到 ${outputDir}`);
  return written;
}

/**
 * 把渲染结果按「非背景像素」的包围盒裁切，四周留固定边距。
 *
 * 为什么不用相机框架直接贴合：四个视角的长宽比不同，用同一个正方框时，
 * 机头方向的投影只占画面 8%。裁切后每张图都是「物体 + 均匀留白」，
 * 与 Tripo 参考图规范（整个物体在画面内、留一点边距、均匀光照）一致。
 */
function cropToContent(flattenCanvas, context, pixelSize) {
  const pixels = context.getImageData(0, 0, pixelSize, pixelSize).data;

  const backgroundRgb = MULTIVIEW_EXPORT.backgroundRgb;
  // 抗锯齿会在轮廓外留下 1–2 px 的混合色，容差给 12 才不会切掉最外圈机翼
  const tolerance = 12;

  let minX = pixelSize;
  let minY = pixelSize;
  let maxX = -1;
  let maxY = -1;
  for (let y = 0; y < pixelSize; y += 1) {
    const rowOffset = y * pixelSize * 4;
    for (let x = 0; x < pixelSize; x += 1) {
      const index = rowOffset + x * 4;
      const isModel =
        Math.abs(pixels[index] - backgroundRgb[0]) > tolerance ||
        Math.abs(pixels[index + 1] - backgroundRgb[1]) > tolerance ||
        Math.abs(pixels[index + 2] - backgroundRgb[2]) > tolerance;
      if (!isModel) continue;
      if (x < minX) minX = x;
      if (x > maxX) maxX = x;
      if (y < minY) minY = y;
      if (y > maxY) maxY = y;
    }
  }

  // 空画面（模型全被裁切面切掉）时直接返回原图，让调用方看到全底色而不是崩掉
  if (maxX < minX || maxY < minY) return flattenCanvas;

  const width = maxX - minX + 1;
  const height = maxY - minY + 1;
  const padding = Math.max(Math.round(Math.max(width, height) * MULTIVIEW_EXPORT.marginRatio), 8);
  const cropWidth = Math.min(width + padding * 2, pixelSize);
  const cropHeight = Math.min(height + padding * 2, pixelSize);
  const startX = Math.min(Math.max(minX - padding, 0), pixelSize - cropWidth);
  const startY = Math.min(Math.max(minY - padding, 0), pixelSize - cropHeight);

  const cropped = document.createElement('canvas');
  cropped.width = cropWidth;
  cropped.height = cropHeight;
  const croppedContext = cropped.getContext('2d');
  croppedContext.drawImage(
    flattenCanvas,
    startX,
    startY,
    cropWidth,
    cropHeight,
    0,
    0,
    cropWidth,
    cropHeight
  );
  return cropped;
}

/**
 * 计算所有正交视角共用的一半边长（世界单位）。
 *
 * 逐个视角把包围盒八个角投影到相机的 right/up 轴上，取全部视角的最大范围，
 * 再留边距。这样四张图的「每米像素数」完全相同。
 */
function computeUniformHalfSize(size, center, offset) {
  const halfExtents = { x: size.x / 2, y: size.y / 2, z: size.z / 2 };
  let maxExtent = 0;

  for (const view of MULTIVIEW_VIEWS) {
    if (view.extra) continue;
    const forward = new THREE.Vector3(...view.direction).normalize();
    const up = new THREE.Vector3(0, 1, 0);
    // 仰视/俯视时 forward 与 up 共线，换一个参考轴算 right
    const right = new THREE.Vector3().crossVectors(up, forward);
    if (right.lengthSq() < 1e-6) right.crossVectors(new THREE.Vector3(0, 0, 1), forward);
    right.normalize();
    const cameraUp = new THREE.Vector3().crossVectors(forward, right).normalize();

    let width = 0;
    let height = 0;
    for (const sx of [-1, 1]) {
      for (const sy of [-1, 1]) {
        for (const sz of [-1, 1]) {
          const corner = new THREE.Vector3(
            sx * halfExtents.x,
            sy * halfExtents.y,
            sz * halfExtents.z
          ).add(offset);
          width = Math.max(width, Math.abs(corner.dot(right)) * 2);
          height = Math.max(height, Math.abs(corner.dot(cameraUp)) * 2);
        }
      }
    }
    maxExtent = Math.max(maxExtent, width, height);
  }

  return (maxExtent / 2) * (1 + MULTIVIEW_EXPORT.marginRatio * 2);
}

// ---------------------------------------------------------------------------
// 启动
// ---------------------------------------------------------------------------

/** 画布跟随窗口大小；尺寸为 0（窗口最小化）时跳过，并夹住上限防止尺寸爆炸。 */
function resize() {
  const width = Math.min(dom.stage.clientWidth, 4096);
  const height = Math.min(dom.stage.clientHeight, 4096);
  if (width < 2 || height < 2) return;
  renderer.setSize(width, height, false);
  camera.aspect = width / height;
  camera.updateProjectionMatrix();
}

new ResizeObserver(resize).observe(dom.stage);
resize();
buildLightGizmo();
applyLighting();
applyBackground();
bindEvents();

// 生成工具会用 `?path=` 直接指定要看的模型；没有参数时才回退到「仓库里最新的一个」
const requestedPath = readRequestedPath();
if (requestedPath) {
  dom.pathInput.value = requestedPath;
  loadFromPath(requestedPath);
}
loadRepoModelList();

/** 上一帧时间戳（毫秒），用于把键盘移动换算成「每秒多少米」。 */
let lastFrameTime = performance.now();

renderer.setAnimationLoop((time) => {
  // 键盘微调按时间积分：不同帧率下同样按 1 秒，光源走得一样远
  const deltaSeconds = Math.min((time - lastFrameTime) / 1000, 0.1);
  lastFrameTime = time;

  moveLightWithKeys(deltaSeconds);
  controls.update();
  renderer.render(scene, camera);
});

// 供浏览器控制台排查用（例如确认贴图是否加载、背景色是否生效）；不参与渲染逻辑
window.__modelViewer = {
  scene,
  camera,
  renderer,
  controls,
  state,
  keyLight,
  ambientLight,
  lightRig,
  // 供截图取证 / A/B：直接开关折射检验室，不必点按钮
  setRefractionRoom: (enabled) => {
    state.refractionRoom = Boolean(enabled);
    applyRefractionRoom();
  },
  /**
   * 直接把当前 WebGL 画面导成 dataURL（PNG）。
   *
   * **为什么不用浏览器截图**：查看器所在标签在后台时 `requestAnimationFrame` 被节流，
   * 浏览器不会重新合成，`browser_take_screenshot` / `Page.captureScreenshot` 会拿到旧帧；
   * 而 `readPixels` 已证明像素其实是新的（2026-12-06 实测：材质改成纯红、读像素得 (250,16,20)，
   * 截图仍是原画面）。所以取证必须从 canvas 本身取。
   *
   * 必须**先渲染、再在同一段同步代码里读**：`preserveDrawingBuffer` 是 false，
   * 一旦让出事件循环，buffer 就被清空。
   *
   * @param width 输出宽度（像素）；内部用 2D canvas 缩放，避免几 MB 的原始 PNG
   */
  snapshot: (width = 1200) => {
    renderer.render(scene, camera);
    const source = renderer.domElement;
    const target = document.createElement('canvas');
    target.width = width;
    target.height = Math.max(1, Math.round((source.height * width) / source.width));
    const context = target.getContext('2d');
    context.drawImage(source, 0, 0, target.width, target.height);
    return target.toDataURL('image/png');
  },
  // 供生成脚本/控制台触发多视图导出（生成流程要用，不依赖人手点按钮）
  exportMultiviews,
};
