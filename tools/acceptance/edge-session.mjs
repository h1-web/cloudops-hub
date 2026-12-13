import { spawn } from 'node:child_process';
import { mkdir, readFile, writeFile } from 'node:fs/promises';
import { join } from 'node:path';
import { setTimeout as sleep } from 'node:timers/promises';

export class SmokeFailure extends Error {}

export function check(condition, code) {
  if (!condition) throw new SmokeFailure(code);
}

export async function waitFor(probe, code, timeout = 10_000) {
  const end = performance.now() + timeout;
  while (performance.now() < end) {
    const result = await probe();
    if (result) return result;
    await sleep(100);
  }
  throw new SmokeFailure(code);
}

function connect(url) {
  const target = new URL(url);
  check(target.protocol === 'ws:' && target.hostname === '127.0.0.1', 'unexpected-devtools-endpoint');
  const socket = new WebSocket(url);
  return new Promise((resolve, reject) => {
    const timer = setTimeout(() => {
      socket.close();
      reject(new SmokeFailure('devtools-open-timeout'));
    }, 5_000);
    socket.addEventListener('open', () => { clearTimeout(timer); resolve(socket); }, { once: true });
    socket.addEventListener('error', () => {
      clearTimeout(timer);
      reject(new SmokeFailure('devtools-connection-failed'));
    }, { once: true });
  });
}

export async function openEdge(edgePath, profile, origin) {
  await mkdir(profile);
  const env = Object.fromEntries(Object.entries(process.env).filter(([key]) => !/^CLOUDOPS_SMOKE_/i.test(key)));
  const child = spawn(edgePath, [
    '--headless=new', '--incognito', '--remote-debugging-address=127.0.0.1', '--remote-debugging-port=0',
    '--disable-background-networking', '--disable-sync', '--no-first-run', '--disable-default-apps',
    '--window-size=1440,1000', '--user-data-dir=' + profile, 'about:blank',
  ], { env, windowsHide: true, stdio: 'ignore' });
  let socket;
  let spawnFailed = false;
  child.once('error', () => { spawnFailed = true; });
  try {
    const port = await waitFor(async () => {
      check(!spawnFailed && child.exitCode === null, 'edge-launch-failed');
      const file = await readFile(join(profile, 'DevToolsActivePort'), 'utf8').catch(() => '');
      return /^([1-9][0-9]{0,4})\r?\n/.exec(file)?.[1];
    }, 'edge-devtools-port-timeout');
    const list = await fetch('http://127.0.0.1:' + port + '/json/list', { signal: AbortSignal.timeout(3_000) });
    const session = (await list.json()).find(tab => tab.type === 'page');
    check(session?.webSocketDebuggerUrl, 'edge-page-missing');
    socket = await connect(session.webSocketDebuggerUrl);
    const page = createPage(socket, child, origin);
    await page.send('Page.enable');
    await page.send('Network.enable');
    await page.send('Page.navigate', { url: origin + '/' });
    return page;
  } catch (error) {
    socket?.close();
    if (child.pid && child.exitCode === null) child.kill();
    throw error;
  }
}

function createPage(socket, child, origin) {
  let commandId = 0;
  let sequence = 0;
  const pending = new Map();
  const requests = new Map();
  const responses = [];

  socket.addEventListener('message', ({ data }) => {
    const message = JSON.parse(data);
    const command = pending.get(message.id);
    if (command) {
      pending.delete(message.id);
      clearTimeout(command.timer);
      if (message.error) command.reject(new SmokeFailure('devtools-command-failed'));
      else command.resolve(message.result);
    }
    const info = message.params;
    if (message.method === 'Network.requestWillBeSent') {
      const url = new URL(info.request.url);
      if (url.origin !== origin || !url.pathname.startsWith('/api/v1/') || url.pathname.endsWith('/csrf')) return;
      const query = Object.fromEntries(['beforeId', 'cloudAccountId', 'region', 'status']
        .map(name => [name, url.searchParams.getAll(name)]));
      requests.set(info.requestId, {
        sequence: ++sequence, method: info.request.method, path: url.pathname, query,
      });
    }
    if (message.method === 'Network.responseReceived') {
      const item = requests.get(info.requestId);
      if (item) responses.push({ ...item, status: info.response.status });
      requests.delete(info.requestId);
    }
    if (message.method === 'Network.loadingFailed') requests.delete(info.requestId);
  });
  socket.addEventListener('close', () => {
    for (const action of pending.values()) {
      clearTimeout(action.timer);
      action.reject(new SmokeFailure('devtools-session-closed'));
    }
    pending.clear();
  });

  function send(method, params = {}, timeout = 8_000) {
    return new Promise((resolve, reject) => {
      if (socket.readyState !== WebSocket.OPEN) return reject(new SmokeFailure('devtools-session-closed'));
      const id = ++commandId;
      const timer = setTimeout(() => {
        pending.delete(id);
        reject(new SmokeFailure('devtools-command-timeout'));
      }, timeout);
      pending.set(id, { resolve, reject, timer });
      socket.send(JSON.stringify({ id, method, params }));
    });
  }

  async function evaluate(fn, ...args) {
    const expression = '(' + fn + ')(...' + JSON.stringify(args) + ')';
    const result = await send('Runtime.evaluate', { expression, awaitPromise: true, returnByValue: true });
    check(!result.exceptionDetails, 'page-evaluation-failed');
    return result.result.value;
  }

  return {
    send, evaluate,
    pid: child.pid,
    mark: () => sequence,
    async responseSince(mark, method, path, status, beforeId) {
      const item = await waitFor(() => responses.find(row => row.sequence > mark && row.method === method
        && row.path === path && (beforeId === undefined || (beforeId === null
          ? row.query.beforeId.length === 0
          : row.query.beforeId.length === 1 && row.query.beforeId[0] === beforeId))), 'http-response-timeout');
      check(item.status === status, 'unexpected-http-' + item.status + '-expected-' + status);
      return item;
    },
    click(selector, label, rowText) {
      return waitFor(() => evaluate((query, text, key) => {
        const button = [...document.querySelectorAll(query)].find(element => {
          const cells = element.closest('tr')?.cells;
          return (!key || (cells && [...cells].some(cell => cell.textContent.trim() === key)))
            && (!text || element.innerText.trim() === text);
        });
        if (!button || button.disabled) return false;
        button.click();
        return true;
      }, selector, label ?? null, rowText ?? null), 'ui-button-unavailable');
    },
    fill(selector, value) {
      return waitFor(() => evaluate((query, content) => {
        const element = document.querySelector(query);
        if (!(element instanceof HTMLInputElement) || element.disabled) return false;
        Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value').set.call(element, content);
        element.dispatchEvent(new Event('input', { bubbles: true }));
        return true;
      }, selector, value), 'ui-input-unavailable');
    },
    choose(selector, value) {
      return waitFor(() => evaluate((query, choice) => {
        const element = document.querySelector(query);
        if (!(element instanceof HTMLSelectElement) || element.disabled
          || ![...element.options].some(option => option.value === choice)) return false;
        Object.getOwnPropertyDescriptor(HTMLSelectElement.prototype, 'value').set.call(element, choice);
        element.dispatchEvent(new Event('change', { bubbles: true }));
        return true;
      }, selector, value), 'ui-select-unavailable');
    },
    async failureScreenshot(file) {
      const safe = await evaluate(expected => location.origin === expected
        && !!document.querySelector('#tenant') && !document.querySelector('input[type="password"]'), origin);
      if (!safe) return false;
      const shot = await send('Page.captureScreenshot', { format: 'png', captureBeyondViewport: false });
      await writeFile(file, Buffer.from(shot.data, 'base64'));
      return true;
    },
    async close() {
      try {
        await send('Browser.close', {}, 2_000);
      } catch {
        // Closing the browser can close the websocket before it answers.
      } finally {
        socket.close();
      }
      const stopped = () => child.exitCode !== null || child.signalCode !== null;
      try {
        await waitFor(stopped, 'edge-shutdown-timeout', 2_000);
      } catch {
        if (!stopped()) child.kill();
        await waitFor(stopped, 'edge-shutdown-timeout', 3_000);
      }
    },
  };
}
