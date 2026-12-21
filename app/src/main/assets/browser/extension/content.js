/**
 * 扫描页面里的 `<video>`，把**可接管的地址**与它在屏幕上的位置上报给宿主应用。
 *
 * ## 为什么只报"最值得接管"的那一个
 *
 * 一个页面常有多段 `<video>`（广告、预览图、推荐位）。把 N 个都画成浮层按钮
 * 会把窗口糊满；用户真正想接管的只有一个。挑选规则（按优先级）：
 *
 * 1. 正在播且面积最大的；
 * 2. 还没播但面积最大的；
 * 3. 都没有时上报"没有视频"（宿主据此撤掉浮层）。
 *
 * ## 为什么位置用 0..1 的比例
 *
 * 内容脚本只知道 CSS 像素，宿主只知道自己的纹理像素，两边的换算系数
 * （`devicePixelRatio`、纹理缩放）不一样。归一化之后宿主不必关心 DPR，
 * 只要乘以自己的四边形尺寸就能把按钮贴到视频边上。
 *
 * ## 已知限制（写在这里，避免下次当成 bug 查）
 *
 * - **跨域 iframe**：脚本只注入**顶层文档**（`manifest.json` 的 `all_frames: false`），
 *   iframe 里的播放器看不到。要覆盖就得做跨框架转发（父页面不知道子框架里的矩形位置），
 *   代价大于收益，先不做。
 * - **`<video>` 在 canvas 里合成**：拿不到 `currentSrc`，宿主会显示"没拿到地址"。
 * - **`blob:` / `data:`**：地址拿得到，但平台播放器打不开，宿主显示原因而不是按钮。
 *
 * ## 调试期内的一条实测结论（别再踩）
 *
 * 页面 `console.log` **不会**进 logcat（2026-12-07 实测：`consoleOutput` 打开也收不到）。
 * 排查"脚本注入没有 / 原生消息通不通"只能看宿主侧日志：`BrowserVideoBridge` 收到消息会打
 * `BROWSER-VIDEO:` 前缀；脚本本身一条日志都不打。
 */
((global) => {
  const api = global.browser || global.chrome;

  if (!api || !api.runtime) return;

  // 只在**顶层框架**上报：iframe 内的比例对不上顶层视口，见文件头"已知限制"。
  //
  // 这里**不写 `if (global.top !== global)`**：内容脚本里的 `this` / `global` 是 Xray 沙箱
  // 对象，跟 `top`（页面 window 的包装）永远不相等，那个判断会把每个页面都当成 iframe
  // 直接 return —— 实测症状是"脚本注入了但一条上报也没有"。
  // 顶层限定交给 `manifest.json` 的 `all_frames: false`，那才是平台层面的真判据。

  /** 上一次上报的内容；相同就不再发，避免每秒重建宿主界面。 */
  let lastSignature = "";
  /** 定时器；页面不可见时停掉，回来再开。 */
  let timer = 0;

  const INTERVAL_MS = 800;

  /** 取一个视频的可接管信息；不可用时返回 `null`。 */
  function describe(video) {
    if (!video) return null;
    const rect = video.getBoundingClientRect();
    const viewportWidth = global.innerWidth || 1;
    const viewportHeight = global.innerHeight || 1;
    // 完全没显示（display:none / 尺寸 0）的占位视频不给按钮：点了也不会有画面。
    if (rect.width < 8 || rect.height < 8) return null;

    const source = video.currentSrc || video.src || "";
    return {
      src: source,
      // 像素尺寸：宿主用它算宽高比，决定四边形是 16:9 还是竖屏。
      width: Math.round(video.videoWidth || 0),
      height: Math.round(video.videoHeight || 0),
      // 秒；NaN（直播 / 元数据未到）统一报 0，宿主按"时长未知"处理。
      duration: Number.isFinite(video.duration) ? video.duration : 0,
      // 0..1 的比例：左上角与宽高。
      left: rect.left / viewportWidth,
      top: rect.top / viewportHeight,
      frameWidth: rect.width / viewportWidth,
      frameHeight: rect.height / viewportHeight,
      playing: !video.paused && !video.ended && video.readyState >= 2,
      // 面积，用来在多个视频里挑"最值得接管"的那个（不上报给宿主）。
      __area: rect.width * rect.height,
    };
  }

  /** 收集页面里所有 `<video>` 的描述（含 shadow DOM 里的一层，够用即可）。 */
  function collect() {
    const found = [];
    const push = (node) => {
      if (!node || found.includes(node)) return;
      found.push(node);
    };
    document.querySelectorAll("video").forEach(push);
    document.querySelectorAll("*").forEach((element) => {
      if (element.shadowRoot) element.shadowRoot.querySelectorAll("video").forEach(push);
    });

    const described = [];
    found.forEach((video) => {
      const item = describe(video);
      if (item) described.push(item);
    });
    if (described.length === 0) return null;

    described.sort((a, b) => {
      if (a.playing !== b.playing) return a.playing ? -1 : 1;
      return b.__area - a.__area;
    });
    return described[0];
  }

  /**
   * 把一条探测结果交给后台脚本转发。
   *
   * **不能在这里直接 `sendNativeMessage`**：原生消息只有后台脚本（扩展进程）能用，
   * 内容脚本调用会抛错。所以内容脚本 → `sendMessage` → 后台脚本 → `sendNativeMessage`。
   * 失败不重试：下一个 800 ms 周期会再报一次，重试只会放大消息量。
   */
  function send(message) {
    try {
      if (!api.runtime || typeof api.runtime.sendMessage !== "function") return;
      const pending = api.runtime.sendMessage(message);
      // 后台没有回执时会返回 undefined；有 Promise 时吞掉拒绝，避免未处理异常。
      if (pending && typeof pending.then === "function") {
        pending.catch(() => {});
      }
    } catch (error) {
      // 扩展被卸载 / 后台未就绪：静默跳过，下一次扫描再试。
    }
  }

  /** 组装一条消息并发送；内容（签名）没变就跳过，避免每 800 ms 重建宿主界面。 */
  function report() {
    let item = null;
    try {
      item = collect();
    } catch (error) {
      // 扫描本身失败（极少数页面结构会让 DOM 遍历抛错）：不中断定时器，下一周期再试。
      return;
    }
    const signature = item
      ? [
          item.src,
          item.playing ? 1 : 0,
          Math.round(item.left * 1000),
          Math.round(item.top * 1000),
          Math.round(item.frameWidth * 1000),
          Math.round(item.frameHeight * 1000),
          item.width,
          item.height,
          Math.round(item.duration * 10),
        ].join("|")
      : "none";
    if (signature === lastSignature) return;
    lastSignature = signature;

    const message = {
      // 版本号：宿主用它区分"本扩展上报"与别处的消息。
      spoVideo: 1,
      pageUrl: global.location ? global.location.href : "",
      // 有视频且正在播 = 页面上真的有东西在放（宿主用它当作"媒体活跃"信号）。
      mediaActive: !!(item && item.playing),
      item: item
        ? {
            src: item.src,
            width: item.width,
            height: item.height,
            duration: item.duration,
            left: item.left,
            top: item.top,
            frameWidth: item.frameWidth,
            frameHeight: item.frameHeight,
            playing: item.playing,
          }
        : null,
    };

    send(message);
  }

  // 一个绘制周期内只查询一次布局。后台页不扫描 DOM，恢复时立即重新探测。
  let frame = null;
  function scheduleReport() {
    if (document.hidden || frame !== null) return;
    frame = global.requestAnimationFrame(() => {
      frame = null;
      if (!document.hidden) report();
    });
  }

  const observer = new MutationObserver(scheduleReport);

  function start() {
    if (timer || document.hidden) return;
    observe();
    report();
    timer = global.setInterval(scheduleReport, INTERVAL_MS);
  }

  function stop() {
    observer.disconnect();
    if (frame !== null) global.cancelAnimationFrame(frame);
    frame = null;
    if (timer) global.clearInterval(timer);
    timer = 0;
  }

  const observe = () => {
    if (document.hidden || !document.documentElement) return;
    observer.observe(document.documentElement, { childList: true, subtree: true });
  };

  if (document.readyState === "loading") {
    document.addEventListener("DOMContentLoaded", observe, { once: true });
  }

  // 全屏进入 / 退出会改变视口比例，必须马上重报一次。
  document.addEventListener("fullscreenchange", scheduleReport, true);
  global.addEventListener("resize", scheduleReport, { passive: true });
  document.addEventListener("visibilitychange", () => {
    if (document.visibilityState === "visible") {
      start();
    } else {
      stop();
    }
  });

  // 播 / 停事件：`playing` 变化会改变"最值得接管"的挑选结果。
  document.addEventListener(
    "playing",
    (event) => {
      if (event.target && event.target.tagName === "VIDEO") scheduleReport();
    },
    true,
  );
  document.addEventListener(
    "pause",
    (event) => {
      if (event.target && event.target.tagName === "VIDEO") scheduleReport();
    },
    true,
  );

  start();
})(this);
