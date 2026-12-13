import { createServer, request } from 'node:http';
import { createReadStream } from 'node:fs';
import { realpath, stat } from 'node:fs/promises';
import { extname, isAbsolute, join, relative, sep } from 'node:path';
import { pipeline } from 'node:stream/promises';

const [, , distArgument, appArgument, gatewayArgument] = process.argv;
const appPort = Number(appArgument);
const gatewayPort = Number(gatewayArgument);
const validPort = port => Number.isInteger(port) && port > 0 && port <= 65535;
const types = new Map([
  ['.html', 'text/html; charset=utf-8'],
  ['.js', 'text/javascript; charset=utf-8'],
  ['.css', 'text/css; charset=utf-8'],
  ['.svg', 'image/svg+xml'],
  ['.png', 'image/png'],
  ['.webp', 'image/webp'],
  ['.ico', 'image/x-icon'],
  ['.woff2', 'font/woff2'],
]);
const hopHeaders = ['connection', 'proxy-connection', 'keep-alive', 'upgrade', 'transfer-encoding',
  'te', 'trailer', 'proxy-authenticate', 'proxy-authorization'];

function end(response, status) {
  if (!response.headersSent) response.writeHead(status, { 'Cache-Control': 'no-store' });
  response.end();
}

function forwardHeaders(headers) {
  const connection = String(headers.connection ?? '').toLowerCase().split(',').map(name => name.trim());
  return Object.fromEntries(Object.entries(headers)
    .filter(([name]) => !hopHeaders.includes(name) && !connection.includes(name)));
}

function proxy(incoming, outgoing) {
  const headers = forwardHeaders(incoming.headers);
  headers.host = '127.0.0.1:' + appPort;
  const upstream = request({
    hostname: '127.0.0.1', port: appPort, method: incoming.method, path: incoming.url, headers,
  }, response => {
    outgoing.writeHead(response.statusCode, forwardHeaders(response.headers));
    void pipeline(response, outgoing).catch(() => outgoing.destroy());
  });
  upstream.setTimeout(15_000, () => upstream.destroy());
  upstream.on('error', () => {
    if (outgoing.headersSent) outgoing.destroy();
    else end(outgoing, 502);
  });
  outgoing.on('close', () => {
    if (!outgoing.writableFinished) upstream.destroy();
  });
  void pipeline(incoming, upstream).catch(() => upstream.destroy());
}

async function serveAsset(dist, path, incoming, outgoing) {
  if (!['GET', 'HEAD'].includes(incoming.method)) return end(outgoing, 405);
  const asset = path === '/' ? '/index.html' : path;
  if (asset !== '/index.html' && !/^\/assets\/[A-Za-z0-9._/-]+$/.test(asset)) return end(outgoing, 404);
  const type = types.get(extname(asset));
  if (!type) return end(outgoing, 404);
  let file, metadata;
  try {
    file = await realpath(join(dist, asset.slice(1)));
    const inside = relative(dist, file);
    if (isAbsolute(inside) || inside === '..' || inside.startsWith('..' + sep)) return end(outgoing, 404);
    metadata = await stat(file);
    if (!metadata.isFile()) return end(outgoing, 404);
  } catch {
    return end(outgoing, 404);
  }
  outgoing.writeHead(200, {
    'Content-Type': type, 'Content-Length': metadata.size, 'Cache-Control': 'no-store',
    'X-Content-Type-Options': 'nosniff',
  });
  if (incoming.method === 'HEAD') return outgoing.end();
  await pipeline(createReadStream(file), outgoing);
}

try {
  if (!distArgument || !validPort(appPort) || !validPort(gatewayPort) || appPort === gatewayPort) {
    throw new Error('invalid configuration');
  }
  const dist = await realpath(distArgument);
  if (!(await stat(join(dist, 'index.html'))).isFile()) throw new Error('missing index');
  const server = createServer((incoming, outgoing) => {
    if (!incoming.url?.startsWith('/') || incoming.url.startsWith('//')) return end(outgoing, 400);
    const path = new URL(incoming.url, 'http://127.0.0.1').pathname;
    if (path.startsWith('/api/') && incoming.url.startsWith('/api/')) return proxy(incoming, outgoing);
    void serveAsset(dist, path, incoming, outgoing).catch(() => outgoing.destroy());
  });
  server.on('error', () => {
    console.error('SMOKE_GATEWAY_FAILURE');
    process.exitCode = 1;
  });
  const stop = () => {
    server.close();
    server.closeAllConnections();
  };
  process.once('SIGINT', stop);
  process.once('SIGTERM', stop);
  server.listen(gatewayPort, '127.0.0.1', () => console.log('SMOKE_GATEWAY_READY'));
} catch {
  console.error('SMOKE_GATEWAY_CONFIGURATION_FAILURE');
  process.exitCode = 1;
}
