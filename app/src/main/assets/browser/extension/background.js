/**
 * 把内容脚本的探测结果转成宿主应用的"原生消息"。
 *
 * ## 为什么要一层后台脚本
 *
 * Gecko 的内容脚本跑在页面进程里，`runtime.sendNativeMessage` 只有**后台脚本**
 * （扩展进程）能用。所以内容脚本只能 `runtime.sendMessage`，这里收到后再转发。
 *
 * ## 为什么只转发、不做归并
 *
 * 内容脚本各自上报（同源 iframe 也各有自己的视口坐标）。归并需要知道
 * "哪个 iframe 在顶层页面的哪个位置"，那要跨框架通信；而宿主真正需要的只是
 * "最值得接管的那一个视频在屏幕上的大致位置"，这件事由原生侧按面积挑更简单。
 * 所以这里保持逐条转发，宿主侧用纯函数挑。
 *
 * ## 前置条件（2026-12-07 实测，别再试）
 *
 * 原生消息要求 `manifest.json` 的 `permissions` 里同时有 `nativeMessaging` 与
 * `geckoViewAddons`：GeckoView 136 的 `ExtensionParent` 用 `hasPermission("geckoViewAddons")`
 * 决定要不要把连接交给宿主。少了后者，`sendNativeMessage` 一律以
 * `"An unexpected error occurred"` 拒绝。
 */
((global) => {
  // GeckoView 的扩展环境里两个名字都在；优先用 promise 版 `browser`。
  const api = global.browser || global.chrome;
  if (!api || !api.runtime) return;

  api.runtime.onMessage.addListener((message) => {
    if (!message || message.spoVideo !== 1) return undefined;
    // 把转发结果**回给内容脚本**：原生消息失败是彻底静默的（后台页没有可见日志），
    // 回执让内容脚本侧能区分"发出去了"与"被拒了"。
    try {
      const pending = api.runtime.sendNativeMessage("spacetraveler", message);
      return pending.then(
        () => "native-ok",
        (error) => `native-err ${error && error.message ? error.message : error}`,
      );
    } catch (error) {
      // 抛错也不阻断：扩展的责任是"报得出去就报"，报不出去不影响网页正常播放。
      return `native-throw ${error && error.message ? error.message : error}`;
    }
  });
})(this);
