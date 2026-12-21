// 从项目根目录执行 node --test docs/testing/v1.0.1-render/browser.test.cjs
const assert = require("node:assert/strict");
const test = require("node:test");
const vm = require("node:vm");
const fs = require("node:fs");

function source(file) {
  return fs.readFileSync("app/src/main/assets/browser/" + file, "utf8");
}

function installDeferredLoader() {
  let notify;
  vm.runInNewContext(source("emulator/defer.js"), {
    document: {}, Node: { ELEMENT_NODE: 1 },
    MutationObserver: class {
      constructor(callback) { notify = callback; }
      observe() {}
    },
  });
  return (...addedNodes) => notify([{ addedNodes }]);
}

function movie(overrides) {
  return { nodeType: 1, localName: "video", readyState: 0, paused: true,
    preload: "metadata", src: "https://example.invalid/play.MP4?t=8", ...overrides };
}

test("仅延迟尚未播放的显式 metadata 直链，保留源地址和用户控件", () => {
  const add = installDeferredLoader();
  const element = movie({ controls: true });
  const nested = movie();
  const before = { ...element };
  add(element, { nodeType: 1, localName: "div", firstElementChild: nested,
    querySelectorAll: () => [nested] });
  assert.deepEqual(element, { ...before, preload: "none" });
  assert.equal(nested.preload, "none");
});

test("不改变自动播放、主动播放、已加载媒体、流媒体与作者的其他预载策略", () => {
  const add = installDeferredLoader();
  for (const fields of [{ autoplay: true }, { paused: false }, { readyState: 1 },
    { src: "blob:https://example.invalid/123" }, { src: "stream.m3u8" },
    { srcObject: {} }, { preload: "auto" }, { preload: "" }, { preload: "none" }]) {
    const element = movie(fields);
    const before = { ...element };
    add(element);
    assert.deepEqual(element, before);
  }
});

test("布局通知每绘制周期只扫描一次，隐藏取消，恢复补扫视频", () => {
  let notify, scans = 0, attached = false;
  const events = {}, frames = [], messages = [];
  const video = movie({ tagName: "VIDEO",
    getBoundingClientRect: () => ({ width: 320, height: 180, top: 0, left: 0 }) });
  const listen = (name, callback) => { events[name] = callback; };
  const document = {
    hidden: false, visibilityState: "visible", documentElement: {}, readyState: "complete",
    addEventListener: listen,
    querySelectorAll: (selector) => {
      if (selector === "video") { scans++; return [video]; }
      return [];
    },
  };
  vm.runInNewContext(source("extension/content.js"), {
    document, innerWidth: 640, innerHeight: 360, addEventListener: listen,
    browser: { runtime: { sendMessage: (item) => { messages.push(item); } } },
    MutationObserver: class {
      constructor(callback) { notify = callback; }
      observe() { attached = true; }
      disconnect() { attached = false; }
    },
    setInterval: () => 1, clearInterval() {},
    requestAnimationFrame: (callback) => { frames.push(callback); return frames.length; },
    cancelAnimationFrame: () => { frames.length = 0; },
  });
  assert.equal(scans, 1);
  assert.equal(messages[0].item.src, video.src);
  for (let i = 0; i < 100; i++) notify();
  events.resize();
  assert.equal(frames.length, 1);
  frames.shift()();
  assert.equal(scans, 2);
  assert.equal(messages.length, 1);
  events.resize();
  document.hidden = true;
  document.visibilityState = "hidden";
  events.visibilitychange();
  assert.equal(attached, false);
  events.resize();
  assert.equal(frames.length, 0);
  video.src = "new.mp4";
  document.hidden = false;
  document.visibilityState = "visible";
  events.visibilitychange();
  assert.equal(attached, true);
  assert.equal(scans, 3);
  assert.equal(messages[1].item.src, "new.mp4");
});
