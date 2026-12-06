// Screenshots and a geometric audit of an exported viewer page, in headless Chromium over the DevTools protocol (no dependencies).
//
//   node scripts/viewer-shots.mjs <page.html> <out-dir> [name]
//
// Writes <name>-desktop-{dark,light}.png, <name>-desktop-select-{dark,light}.png, <name>-phone-{375,390}-{dark,light}.png and
// <name>-phone-390-select-light.png, the phone shots of the whole page, and <name>-desktop-zoom-dark.png after a zoom and a drag that
// must pan without selecting anything. When the page has a base, it writes the Change tab at the end of its animation
// (<name>-desktop-change-{dark,light}.png, <name>-phone-390-change-{dark,light}.png), at its start (<name>-desktop-change-before-dark.png)
// and halfway (<name>-desktop-change-mid-dark.png). When an edge breaks a rule, it writes <name>-desktop-rule-{dark,light}.png and
// <name>-phone-390-rule-light.png after a click on the warning sign of the first such edge, which must select the node the map selects
// for that edge. It also writes the page as a site embeds it, with ?embed and the theme: <name>-embed-688-{dark,light}.png, as wide as the
// docs site's column, and <name>-embed-390-{dark,light}.png. For each shot, it prints the problems the audit finds in the
// browser: edges through a label, a glyph or a group name (edges may cross a group's region), a group region holding another node or touching another region, a label
// or a caption overflowing its glyph or closer than 16px to the frame, horizontal overflow, external requests and JavaScript errors.
import { spawn } from "node:child_process";
import { mkdtempSync, mkdirSync, readFileSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { basename, join, resolve } from "node:path";

const [pageArg, outArg, nameArg] = process.argv.slice(2);
if (!pageArg || !outArg) {
  console.error("usage: node scripts/viewer-shots.mjs <page.html> <out-dir> [name]");
  process.exit(2);
}
const page = "file://" + resolve(pageArg), out = resolve(outArg), name = nameArg || basename(pageArg, ".html");
mkdirSync(out, { recursive: true });
const sleep = ms => new Promise(r => setTimeout(r, ms));

// The browsers still running and their profiles, killed and removed however the script ends: an error, an exit or a signal.
const browsers = new Set();
const removeProfile = browser => {
  browsers.delete(browser);
  rmSync(browser.profile, { recursive: true, force: true, maxRetries: 10, retryDelay: 100 });
};
process.on("exit", () => {
  for (const browser of [...browsers]) {
    browser.chrome.kill("SIGKILL");
    removeProfile(browser);
  }
});
for (const [signal, code] of [["SIGINT", 130], ["SIGTERM", 143], ["SIGHUP", 129]]) process.on(signal, () => process.exit(code));

// One fresh browser per shot, as a session reused across sizes after a full-page capture can stall.
async function launch() {
  const port = 9300 + Math.floor(Math.random() * 600);
  const profile = mkdtempSync(join(tmpdir(), "wiremap-shots-"));
  const chrome = spawn("/usr/bin/chromium", ["--headless=new", `--remote-debugging-port=${port}`, `--user-data-dir=${profile}`,
    "--no-first-run", "--hide-scrollbars", "about:blank"], { stdio: "ignore" });
  let spawnError = null;
  chrome.on("error", e => { spawnError = e; }); // a missing binary, reported below instead of ending the process
  const browser = { chrome, profile };
  browsers.add(browser);
  // Chromium must have exited before its profile goes, or it writes in the profile while it is being removed.
  const quit = async () => {
    const exited = chrome.exitCode !== null || chrome.signalCode !== null || spawnError ? Promise.resolve() : new Promise(r => chrome.once("exit", r));
    chrome.kill();
    if (!(await Promise.race([exited.then(() => true), sleep(5000).then(() => false)]))) chrome.kill("SIGKILL");
    removeProfile(browser);
  };
  // Chromium and its profile go when any step of the startup fails too.
  try {
    let url;
    for (let i = 0; i < 100 && !url && !spawnError; i++) {
      try { const p = (await (await fetch(`http://127.0.0.1:${port}/json/list`)).json()).find(t => t.type === "page"); if (p) url = p.webSocketDebuggerUrl; } catch { /* starting */ }
      if (!url) await sleep(100);
    }
    if (!url) throw new Error("chromium did not start" + (spawnError ? `: ${spawnError.message}` : ""));
    const ws = new WebSocket(url);
    await new Promise((res, rej) => {
      ws.addEventListener("open", res, { once: true });
      ws.addEventListener("error", () => rej(new Error("could not connect to chromium")), { once: true });
      ws.addEventListener("close", () => rej(new Error("chromium closed the connection")), { once: true });
    });
    let id = 0;
    const pending = new Map(), errors = [], requests = [];
    ws.addEventListener("message", ev => {
      const m = JSON.parse(ev.data);
      if (m.id && pending.has(m.id)) { const { res, rej } = pending.get(m.id); pending.delete(m.id); return m.error ? rej(new Error(m.error.message)) : res(m.result); }
      if (m.method === "Runtime.exceptionThrown") errors.push("exception: " + (m.params.exceptionDetails.exception?.description || m.params.exceptionDetails.text));
      if (m.method === "Runtime.consoleAPICalled" && ["error", "warning", "assert"].includes(m.params.type)) errors.push(`console.${m.params.type}: ` + m.params.args.map(a => a.value ?? a.description).join(" "));
      if (m.method === "Network.requestWillBeSent" && !/^(file|data|about):/.test(m.params.request.url)) requests.push(m.params.request.url);
    });
    // Requests still waiting when the connection drops fail instead of hanging.
    ws.addEventListener("close", () => { for (const { rej } of pending.values()) rej(new Error("chromium closed the connection")); pending.clear(); });
    const send = (method, params = {}) => new Promise((res, rej) => { const i = ++id; pending.set(i, { res, rej }); ws.send(JSON.stringify({ id: i, method, params })); });
    const evaluate = async expr => {
      const r = await send("Runtime.evaluate", { expression: expr, awaitPromise: true, returnByValue: true });
      if (r.exceptionDetails) throw new Error(r.exceptionDetails.exception?.description || r.exceptionDetails.text);
      return r.result.value;
    };
    await send("Page.enable"); await send("Runtime.enable"); await send("Network.enable");
    const close = async () => { ws.close(); await quit(); };
    return { send, evaluate, close, errors, requests };
  } catch (e) {
    await quit();
    throw e;
  }
}

// The audit, in screen pixels, as P4's phone check did it.
const AUDIT = `(() => {
  const svg = document.getElementById('g'), wrap = document.getElementById('wrap').getBoundingClientRect();
  const ctm = svg.getScreenCTM(), k = ctm.a;
  const shown = g => getComputedStyle(g).display !== 'none';
  const nodes = [...svg.querySelectorAll('.node')].filter(shown).map(g => ({
    id: g.dataset.id, plates: [...g.querySelectorAll('.plate')].map(p => p.getBoundingClientRect()),
    shape: g.querySelector('.shape, .hubring').getBoundingClientRect(), inner: [...g.querySelectorAll('text.lbl:not(.out), text.cap:not(.out)')] }));
  const inside = (r, x, y, pad) => x > r.left - pad && x < r.right + pad && y > r.top - pad && y < r.bottom + pad;
  const hit = (r, o, pad) => r.left - pad < o.right && o.left - pad < r.right && r.top - pad < o.bottom && o.top - pad < r.bottom;
  const holds = (outer, inner) => inner.left >= outer.left && inner.right <= outer.right && inner.top >= outer.top && inner.bottom <= outer.bottom;
  const groups = [...svg.querySelectorAll('.group:not(.boundary)')].map(g => ({ id: g.dataset.id, box: g.querySelector('.gbox').getBoundingClientRect(),
    name: g.querySelector('.gname').getBoundingClientRect(), nodes: WM.D.groups.find(x => x.id === g.dataset.id).nodes }));
  const problems = [];
  for (const g of groups) {
    for (const b of nodes) if (!g.nodes.includes(b.id) && [b.shape, ...b.plates].some(r => hit(g.box, r, 4))) problems.push('group ' + g.id + ' holds ' + b.id);
    for (const o of groups) if (o.id > g.id && !holds(g.box, o.box) && !holds(o.box, g.box) && hit(g.box, o.box, 6)) problems.push('groups ' + g.id + ' and ' + o.id + ' touch');
    for (const b of nodes) if ([b.shape, ...b.plates].some(r => hit(g.name, r, 3))) problems.push('group name ' + g.id + ' / ' + b.id);
  }
  for (const eg of [...svg.querySelectorAll('.edge')].filter(shown)) {
    const e = [...WM.D.edges, ...(WM.D.bundles || []).flatMap(b => b.edges)].find(x => x.id === eg.dataset.id), line = eg.querySelector('.line'), L = line.getTotalLength();
    const pad = (eg.classList.contains('pipe') ? 6 : 1.5) * k, pts = [];
    for (let s = 0; s <= L; s += 1.5) { const p = line.getPointAtLength(s); pts.push([s, new DOMPoint(p.x, p.y).matrixTransform(ctm)]); }
    for (const g of groups) if (pts.some(([, q]) => inside(g.name, q.x, q.y, pad))) problems.push(e.id + ' crosses the name of group ' + g.id);
    for (const b of nodes) {
      const own = b.id === e.src || b.id === e.tgt;
      const near = pts.filter(([s]) => !(own && (s < 5 || s > L - 5))).map(([, q]) => q);
      if (near.some(q => b.plates.some(r => inside(r, q.x, q.y, pad)))) problems.push(e.id + ' crosses the label of ' + b.id);
      if (!own && near.some(q => inside(b.shape, q.x, q.y, pad))) problems.push(e.id + ' crosses the glyph of ' + b.id);
    }
  }
  let minMargin = 1e9;
  for (const r of [...nodes.flatMap(b => b.plates), ...groups.map(g => g.name)]) {
    const m = Math.min(r.left - wrap.left, wrap.right - r.right, r.top - wrap.top, wrap.bottom - r.bottom);
    minMargin = Math.min(minMargin, m);
  }
  if (minMargin < 16 && matchMedia("(max-width: 760px)").matches) problems.push('a label is ' + minMargin.toFixed(1) + 'px from the frame');
  for (const b of nodes) for (const t of b.inner) {
    const r = t.getBoundingClientRect();
    if (r.left < b.shape.left + 2 || r.right > b.shape.right - 2 || r.top < b.shape.top || r.bottom > b.shape.bottom) problems.push((t.classList.contains('cap') ? 'caption' : 'label') + ' overflows ' + b.id);
  }
  if (document.documentElement.scrollWidth > innerWidth) problems.push('horizontal overflow');
  const external = [...document.querySelectorAll('script[src], link[href], img[src], iframe')].map(x => x.outerHTML.slice(0, 80));
  if (external.length) problems.push('external references: ' + external.join(', '));
  return { problems, labelPx: +((matchMedia("(max-width: 760px)").matches ? 11 : 12.5) * k).toFixed(1), minMargin: +minMargin.toFixed(1) };
})()`;

// The node of the head with the most edges, to show a selection, or its first node when it has no edges, or null without nodes. What the
// head removed is only on the Change tab.
const busiest = `(() => { const live = x => !x || x.ch !== "del", c = new Map();
  for (const e of WM.D.edges) if (live(e) && live(WM.N.get(e.src)) && live(WM.N.get(e.tgt))) for (const n of [e.src, e.tgt]) c.set(n, (c.get(n) || 0) + 1);
  const top = [...c.entries()].sort((a, b) => b[1] - a[1] || (a[0] < b[0] ? -1 : 1))[0], first = WM.D.nodes.find(live);
  return top ? top[0] : first ? first.id : null; })()`;

const D = [1440, 900];
const html = readFileSync(resolve(pageArg), "utf8");
const pageData = (() => {
  const m = /const EMBEDDED = (.*?);\r?\nconst LINK/s.exec(html);
  if (!m) throw new Error(`${pageArg} is not an exported viewer page: its data is missing`);
  return JSON.parse(m[1]);
})();
const live = x => !x || x.ch !== "del";
const hasChange = !!pageData.change;
const hasBroken = pageData.edges.some(e => live(e) && e.breaks.length > 0);
const shots = [
  ["desktop-dark", D, "dark"],
  ["desktop-light", D, "light"],
  ["desktop-select-dark", D, "dark", "select"],
  ["desktop-select-light", D, "light", "select"],
  ["desktop-zoom-dark", D, "dark", "zoom"],
  ["phone-390-light", [390, 844], "light"],
  ["phone-390-dark", [390, 844], "dark"],
  ["phone-375-light", [375, 812], "light"],
  ["phone-390-select-light", [390, 844], "light", "select"],
  ...(hasChange ? [
    ["desktop-change-dark", D, "dark", "change"],
    ["desktop-change-light", D, "light", "change"],
    ["desktop-change-before-dark", D, "dark", "change-before"],
    ["desktop-change-mid-dark", D, "dark", "change-mid"],
    ["phone-390-change-dark", [390, 844], "dark", "change"],
    ["phone-390-change-light", [390, 844], "light", "change"],
  ] : []),
  ...(hasBroken ? [
    ["desktop-rule-dark", D, "dark", "rule"],
    ["desktop-rule-light", D, "light", "rule"],
    ["phone-390-rule-light", [390, 844], "light", "rule"],
  ] : []),
  ["embed-688-dark", [688, 700], "dark", "embed"],
  ["embed-688-light", [688, 700], "light", "embed"],
  ["embed-390-dark", [390, 844], "dark", "embed"],
  ["embed-390-light", [390, 844], "light", "embed"],
];

let bad = 0;
for (const [tag, [w, h], theme, action] of shots) {
  const b = await launch();
  try {
    // A phone below the page's breakpoint; an embed as wide as the docs' column is below it too, but in a desktop browser.
    const embed = action === "embed", phone = w <= 760 && !(embed && w > 500);
    await b.send("Emulation.setDeviceMetricsOverride", { width: w, height: h, deviceScaleFactor: phone ? 3 : 1, mobile: phone, screenWidth: w, screenHeight: h });
    await b.send("Emulation.setTouchEmulationEnabled", { enabled: phone, maxTouchPoints: phone ? 5 : 1 });
    await b.send("Emulation.setEmulatedMedia", { features: [{ name: "prefers-color-scheme", value: theme }, { name: "prefers-reduced-motion", value: "no-preference" },
      ...(phone ? [{ name: "hover", value: "none" }, { name: "pointer", value: "coarse" }] : [])] });
    const tab = /^change/.test(action || "") ? "change" : "map";
    await b.send("Page.navigate", { url: page + (embed ? `?embed&theme=${theme}` : "") + "#" + tab });
    for (let i = 0; i < 100; i++) { if (await b.evaluate("document.readyState === 'complete' && !!window.WM").catch(() => false)) break; await sleep(100); }
    await b.evaluate("document.fonts.ready.then(() => true)");
    await sleep(300);
    if (action === "select") await b.evaluate(`(() => { const id = ${busiest}; if (id !== null) WM.view.clickNode(WM.N.get(id)); scrollTo(0, 0); return id; })()`);
    const tabProblems = [];
    // A real click on the warning sign of the first edge that breaks a rule, which must select the node the map selects for the edge.
    if (action === "rule") {
      const at = await b.evaluate(`(() => { const e = WM.D.edges.find(x => x.ch !== "del" && x.breaks.length), m = document.querySelector('.edge[data-id="' + CSS.escape(e.id) + '"] .warnmark');
        if (!m) return null; m.scrollIntoView({ block: 'center' }); const r = m.getBoundingClientRect(); return [r.x + r.width / 2, r.y + r.height / 2, ["publish", "consume"].includes(e.kind) ? e.tgt : e.src]; })()`);
      if (!at) tabProblems.push("the first edge that breaks a rule has no warning sign");
      else {
        await b.send("Input.dispatchMouseEvent", { type: "mousePressed", x: at[0], y: at[1], button: "left", buttons: 1, clickCount: 1 });
        await b.send("Input.dispatchMouseEvent", { type: "mouseReleased", x: at[0], y: at[1], button: "left", buttons: 0, clickCount: 1 });
        await sleep(300);
        const sel = await b.evaluate("WM.view.sel");
        if (sel !== at[2]) tabProblems.push(`the warning sign selected ${sel}, not ${at[2]}`);
        if (!await b.evaluate("!!document.querySelector('#panel .eitem.broken .brk')")) tabProblems.push("the panel shows no rule the edge breaks");
        await b.evaluate("scrollTo(0, 0), true");
      }
    }
    if (action === "change") await sleep(2600);
    if (action === "change-before" || action === "change-mid")
      await b.evaluate(`(() => { const v = WM.view; clearTimeout(v.timer); cancelAnimationFrame(v.raf); v.set(${action === "change-mid" ? 0.45 : 0}); return true; })()`);
    // Real input events: a ctrl+wheel zoom (what a trackpad pinch sends) at the frame's centre, then a drag, which must pan and select nothing.
    const zoomProblems = [];
    if (action === "zoom") {
      const r = await b.evaluate("(() => { const r = document.getElementById('wrap').getBoundingClientRect(); return [r.x + r.width / 2, r.y + r.height / 2]; })()");
      const box = () => b.evaluate("document.getElementById('g').getAttribute('viewBox')");
      const before = await box();
      await b.send("Input.dispatchMouseEvent", { type: "mouseWheel", x: r[0], y: r[1], deltaX: 0, deltaY: -120, modifiers: 2 });
      await sleep(200);
      const zoomed = await box();
      if (zoomed === before) zoomProblems.push("ctrl+wheel did not zoom");
      await b.send("Input.dispatchMouseEvent", { type: "mousePressed", x: r[0], y: r[1], button: "left", buttons: 1, clickCount: 1 });
      for (let i = 1; i <= 10; i++) await b.send("Input.dispatchMouseEvent", { type: "mouseMoved", x: r[0] + 12 * i, y: r[1] + 6 * i, button: "left", buttons: 1 });
      await b.send("Input.dispatchMouseEvent", { type: "mouseReleased", x: r[0] + 120, y: r[1] + 60, button: "left", buttons: 0, clickCount: 1 });
      await sleep(200);
      if (await box() === zoomed) zoomProblems.push("drag did not pan");
      if (await b.evaluate("WM.view.sel")) zoomProblems.push("drag selected a node");
    }
    await sleep(500);
    const audit = await b.evaluate(AUDIT);
    const height = phone || embed ? await b.evaluate("document.documentElement.scrollHeight") : h;
    const shot = await b.send("Page.captureScreenshot", { format: "png", captureBeyondViewport: phone || embed, clip: { x: 0, y: 0, width: w, height, scale: 1 } });
    const file = join(out, `${name}-${tag}.png`);
    writeFileSync(file, Buffer.from(shot.data, "base64"));
    const problems = [...audit.problems, ...zoomProblems, ...tabProblems, ...b.errors, ...b.requests.map(r => "request " + r)];
    if (problems.length) bad++;
    console.log(`${file}: ${w}x${height} ${theme}, labels ${audit.labelPx}px${phone ? `, min label-frame ${audit.minMargin}px` : ""}${problems.length ? "\n  " + problems.join("\n  ") : " ok"}`);
  } finally {
    await b.close(); // Chromium and its profile go even when a step fails
  }
}
process.exit(bad ? 1 : 0);
