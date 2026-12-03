// Local production-bundle server. No runtime npm dependencies.
import http from 'node:http';
import { createReadStream } from 'node:fs';
import { stat } from 'node:fs/promises';
import { resolve, sep, extname } from 'node:path';
import { fileURLToPath } from 'node:url';
import { pipeline } from 'node:stream';

const root = fileURLToPath(new URL('./dist/', import.meta.url));
const index = resolve(root, 'index.html');
await stat(index);
const prefixes = ['/api', '/ask-ai', '/recipe-creator', '/generate-image'];
const types = { '.html':'text/html; charset=utf-8', '.js':'text/javascript; charset=utf-8', '.css':'text/css; charset=utf-8', '.json':'application/json', '.png':'image/png', '.svg':'image/svg+xml', '.ico':'image/x-icon', '.woff2':'font/woff2', '.webmanifest':'application/manifest+json', '.txt':'text/plain; charset=utf-8' };
function headers(source) {
  const result = { ...source };
  const tokens = String(result.connection || '').toLowerCase().split(',').map(x => x.trim());
  for (const key of [...tokens, 'connection','keep-alive','proxy-authenticate','proxy-authorization','te','trailer','transfer-encoding','upgrade']) delete result[key];
  return result;
}
const gatewayHost = process.env.GATEWAY_HOST || 'localhost';
const gatewayPort = Number(process.env.GATEWAY_PORT || 8095);
function proxy(req, res) {
  const upstream = http.request({
    hostname: gatewayHost, port: gatewayPort, method: req.method, path: req.url,
    headers: { ...headers(req.headers), host: gatewayHost + ':' + gatewayPort },
    timeout: 3700000
  }, response => {
    res.writeHead(response.statusCode || 502, headers(response.headers));
    res.flushHeaders();
    pipeline(response, res, () => {});
  });
  upstream.on('timeout', () => upstream.destroy(new Error('Gateway timeout')));
  upstream.on('error', () => {
    if (res.headersSent) res.destroy();
    else { res.writeHead(502, {'content-type':'application/json'}); res.end(JSON.stringify({error:'API Gateway unavailable'})); }
  });
  res.on('close', () => { if (!res.writableFinished) upstream.destroy(); });
  req.on('aborted', () => upstream.destroy());
  req.on('error', () => upstream.destroy());
  req.pipe(upstream);
}
const server = http.createServer(async (req, res) => {
  try {
    if (!req.url?.startsWith('/') || req.url.startsWith('//')) { res.writeHead(400).end(); return; }
    const pathname = decodeURIComponent(new URL(req.url, 'http://localhost').pathname);
    if (prefixes.some(p => pathname === p || pathname.startsWith(p + '/'))) { proxy(req, res); return; }
    if (req.method !== 'GET' && req.method !== 'HEAD') { res.writeHead(405, {allow:'GET, HEAD'}).end(); return; }
    let file = resolve(root, '.' + pathname);
    if (file !== resolve(root) && !file.startsWith(resolve(root) + sep)) { res.writeHead(403).end(); return; }
    let info = await stat(file).catch(() => null);
    if (!info?.isFile()) {
      if (pathname !== '/' && (extname(pathname) || !String(req.headers.accept || '').includes('text/html'))) { res.writeHead(404).end(); return; }
      file = index;
      info = await stat(file);
    }
    res.writeHead(200, {
      'content-type': types[extname(file)] || 'application/octet-stream',
      'content-length': info.size,
      'cache-control': 'no-cache',
      'x-content-type-options': 'nosniff'
    });
    if (req.method === 'HEAD') res.end();
    else pipeline(createReadStream(file), res, () => {});
  } catch {
    if (res.headersSent) res.destroy();
    else res.writeHead(500).end();
  }
});
server.listen(3000, process.env.FRONTEND_HOST || 'localhost', () => console.log('AI Studio production bundle: http://localhost:3000'));
