// BUG-0294。仅在 x86 GeckoView 注册。保留原 src、控件和主动播放，
// 不拦截网络请求，不碰直播、MSE、自动播放或已经开始加载的媒体。
(() => {
  "use strict";
  function defer(video) {
    if (video.autoplay || !video.paused || video.readyState !== 0 || video.srcObject) return;
    if (video.preload !== "metadata" || !/\.mp4(?:[?#]|$)/i.test(video.src)) return;
    video.preload = "none";
  }
  const observer = new MutationObserver((changes) => {
    for (const change of changes) {
      for (const node of change.addedNodes) {
        if (node.nodeType !== Node.ELEMENT_NODE) continue;
        if (node.localName === "video") defer(node);
        else if (node.firstElementChild) node.querySelectorAll("video").forEach(defer);
      }
    }
  });
  observer.observe(document, { childList: true, subtree: true });
})();
