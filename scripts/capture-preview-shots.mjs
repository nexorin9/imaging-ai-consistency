#!/usr/bin/env node
/* 预览页截图与量宽脚本（开发期取证工具）
 *
 * 为什么不用 `chrome --headless --screenshot --window-size=390`：macOS 上的 Chrome
 * 会把窗口宽度钳到 500px 下限，390 这一档截出来的图其实是按 500px 排版后被裁掉的，
 * 看着"不塌"其实是假象。这里改用 CDP 的 Emulation.setDeviceMetricsOverride，
 * 视口宽度是真正按像素给的，量出来的 scrollWidth / clientWidth 也才作数。
 *
 * 用法：
 *   node scripts/capture-preview-shots.mjs <页面 file:// URL> <输出目录> [状态,状态...]
 *   例：node scripts/capture-preview-shots.mjs \
 *        "file://$PWD/ui/card-preview/index.html" ui/card-preview/screenshots default,loading,empty,error
 *
 * 产物：每档视口一张 PNG，并打印该档的量宽结果（OVERFLOW_PX / WIDE）。
 * 只依赖 Node 内置能力（fetch + WebSocket），不装任何包。
 */
import { spawn } from 'node:child_process';
import { mkdirSync, writeFileSync, rmSync } from 'node:fs';
import { setTimeout as sleep } from 'node:timers/promises';

const CHROME = process.env.CF_CHROME
  || '/Applications/Google Chrome.app/Contents/MacOS/Google Chrome';
const PORT = Number(process.env.CF_CDP_PORT || 9223);
const WIDTHS = [1440, 1024, 768, 390];
const HEIGHT = 1400;

const pageUrl = process.argv[2];
const outDir = process.argv[3];
const states = (process.argv[4] || 'default').split(',').filter(Boolean);

if (!pageUrl || !outDir) {
  console.error('用法：node scripts/capture-preview-shots.mjs <file:// URL> <输出目录> [状态,状态...]');
  process.exit(2);
}

mkdirSync(outDir, { recursive: true });
const profile = `/tmp/cf-cdp-profile-${process.pid}`;

const chrome = spawn(CHROME, [
  '--headless=new',
  '--disable-gpu',
  '--no-sandbox',
  '--hide-scrollbars',
  '--force-color-profile=srgb',
  `--remote-debugging-port=${PORT}`,
  `--user-data-dir=${profile}`,
  'about:blank',
], { stdio: 'ignore' });

function cleanup() {
  try { chrome.kill('SIGKILL'); } catch { /* 已退出 */ }
  try { rmSync(profile, { recursive: true, force: true }); } catch { /* 临时目录，忽略 */ }
}

async function waitForDevtools() {
  for (let i = 0; i < 80; i++) {
    try {
      const res = await fetch(`http://127.0.0.1:${PORT}/json/version`);
      if (res.ok) return await res.json();
    } catch { /* 端口还没起来 */ }
    await sleep(250);
  }
  throw new Error('CDP 端口未就绪');
}

function connect(url) {
  return new Promise((resolve, reject) => {
    const ws = new WebSocket(url);
    const pending = new Map();
    let seq = 0;
    ws.onmessage = (ev) => {
      const msg = JSON.parse(ev.data);
      if (msg.id && pending.has(msg.id)) {
        const { resolve: ok, reject: bad } = pending.get(msg.id);
        pending.delete(msg.id);
        if (msg.error) bad(new Error(JSON.stringify(msg.error)));
        else ok(msg.result);
      }
    };
    ws.onopen = () => resolve({
      send(method, params = {}) {
        return new Promise((ok, bad) => {
          const id = ++seq;
          pending.set(id, { resolve: ok, reject: bad });
          ws.send(JSON.stringify({ id, method, params }));
        });
      },
      close: () => ws.close(),
    });
    ws.onerror = () => reject(new Error(`WebSocket 连接失败：${url}`));
  });
}

const MEASURE = `JSON.stringify({
  innerWidth: window.innerWidth,
  clientWidth: document.documentElement.clientWidth,
  scrollWidth: document.documentElement.scrollWidth,
  wide: Array.from(document.querySelectorAll('body *')).filter(function (el) {
    var r = el.getBoundingClientRect();
    return r.width > 0 && r.right > document.documentElement.clientWidth + 1;
  }).map(function (el) {
    return el.tagName + '.' + (el.className || '');
  }).slice(0, 8)
})`;

async function capture(state, width) {
  const target = await (await fetch(
    `http://127.0.0.1:${PORT}/json/new?${encodeURIComponent('about:blank')}`,
    { method: 'PUT' },
  )).json();

  const cdp = await connect(target.webSocketDebuggerUrl);
  try {
    await cdp.send('Page.enable');
    await cdp.send('Emulation.setDeviceMetricsOverride', {
      width, height: HEIGHT, deviceScaleFactor: 1, mobile: false,
    });
    const url = state === 'default' ? pageUrl : `${pageUrl}?state=${state}`;
    await cdp.send('Page.navigate', { url });
    await sleep(1400);

    const measured = await cdp.send('Runtime.evaluate', {
      expression: MEASURE, returnByValue: true,
    });
    const metrics = JSON.parse(measured.result.value);

    const shot = await cdp.send('Page.captureScreenshot', {
      format: 'png', captureBeyondViewport: false,
    });
    const file = `${outDir}/preview-${state}-${width}.png`;
    writeFileSync(file, Buffer.from(shot.data, 'base64'));

    const overflow = metrics.scrollWidth - metrics.clientWidth;
    const line = `${file}  viewport=${metrics.innerWidth}  client=${metrics.clientWidth}`
      + `  scroll=${metrics.scrollWidth}  OVERFLOW_PX=${overflow}`
      + `  WIDE=${metrics.wide.length}`
      + (metrics.wide.length ? ` :: ${metrics.wide.join(' | ')}` : '');
    console.log(line);
    return { file, overflow, wide: metrics.wide.length };
  } finally {
    cdp.close();
    await fetch(`http://127.0.0.1:${PORT}/json/close/${target.id}`);
  }
}

let failures = 0;
try {
  await waitForDevtools();
  for (const state of states) {
    for (const width of WIDTHS) {
      const r = await capture(state, width);
      if (r.overflow > 0 || r.wide > 0) failures += 1;
    }
  }
} finally {
  cleanup();
}

if (failures > 0) {
  console.error(`量宽失败 ${failures} 处（存在横向溢出或越界元素）`);
  process.exit(1);
}
console.log('全部视口无横向溢出。');
