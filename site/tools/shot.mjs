// Full-page screenshot via Chrome DevTools Protocol.
// usage: node tools/shot.mjs <url> <out.png> [width] [scale]
const [url, out, widthArg = "1440", scaleArg = "1"] = process.argv.slice(2);
const width = Number(widthArg);
const scale = Number(scaleArg);
const PORT = process.env.CDP_PORT || 9222;

const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

const json = async (path) => (await fetch(`http://127.0.0.1:${PORT}${path}`)).json();

const main = async () => {
  let ver;
  for (let i = 0; i < 60; i++) {
    try { ver = await json("/json/version"); break; } catch { await sleep(250); }
  }
  if (!ver) throw new Error("devtools endpoint not reachable");

  const ws = new WebSocket(ver.webSocketDebuggerUrl);
  let id = 0;
  const pending = new Map();
  const events = new Map();
  await new Promise((res, rej) => { ws.onopen = res; ws.onerror = rej; });

  ws.onmessage = (ev) => {
    const msg = JSON.parse(ev.data);
    if (msg.id && pending.has(msg.id)) {
      const { resolve, reject } = pending.get(msg.id);
      pending.delete(msg.id);
      msg.error ? reject(new Error(JSON.stringify(msg.error))) : resolve(msg.result);
    } else if (msg.method && events.has(msg.method)) {
      events.get(msg.method).forEach((fn) => fn(msg.params));
      events.delete(msg.method);
    }
  };

  const send = (method, params = {}, sessionId) =>
    new Promise((resolve, reject) => {
      const mid = ++id;
      pending.set(mid, { resolve, reject });
      ws.send(JSON.stringify({ id: mid, method, params, sessionId }));
    });

  const once = (method) => new Promise((resolve) => {
    const list = events.get(method) || [];
    list.push(resolve);
    events.set(method, list);
  });

  const { targetId } = await send("Target.createTarget", { url: "about:blank" });
  const { sessionId } = await send("Target.attachToTarget", { targetId, flatten: true });

  await send("Page.enable", {}, sessionId);
  await send("Network.enable", {}, sessionId);
  await send("Network.setCacheDisabled", { cacheDisabled: true }, sessionId);
  await send("Emulation.setDeviceMetricsOverride",
    { width, height: 900, deviceScaleFactor: scale, mobile: false }, sessionId);
  await send("Emulation.setEmulatedMedia",
    { features: [{ name: "prefers-reduced-motion", value: "reduce" }] }, sessionId);

  const loaded = once("Page.loadEventFired");
  await send("Page.navigate", { url }, sessionId);
  await loaded;
  await sleep(1200); // fonts, images, reveal state

  const measure = async () =>
    (await send("Runtime.evaluate", {
      expression: "Math.ceil(document.documentElement.scrollHeight)",
      returnByValue: true,
    }, sessionId)).result.value;

  // Grow the viewport to the full document, then capture the viewport itself.
  // captureBeyondViewport + clip re-lays out the page and shifts content.
  let pageHeight = await measure();
  await send("Emulation.setDeviceMetricsOverride",
    { width, height: pageHeight, deviceScaleFactor: scale, mobile: false }, sessionId);
  await sleep(600);
  const recheck = await measure();
  if (recheck !== pageHeight) {
    pageHeight = recheck;
    await send("Emulation.setDeviceMetricsOverride",
      { width, height: pageHeight, deviceScaleFactor: scale, mobile: false }, sessionId);
    await sleep(400);
  }

  const shot = await send("Page.captureScreenshot", { format: "png" }, sessionId);

  const { writeFile } = await import("node:fs/promises");
  await writeFile(out, Buffer.from(shot.data, "base64"));
  console.log(`saved ${out} ${width}x${pageHeight} @${scale}x`);
  await send("Target.closeTarget", { targetId });
  ws.close();
};

main().catch((err) => { console.error(err.message); process.exit(1); });
