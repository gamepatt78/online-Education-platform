'use strict';

const http = require('node:http');
const express = require('express');
const path = require('node:path');

const [backendPort, staticDirectory, frontendPort = '3000'] = process.argv.slice(2);
for (const port of [backendPort, frontendPort]) {
  if (!/^\d+$/.test(port || '') || Number(port) < 1 || Number(port) > 65535) {
    throw new Error('Supply a valid loopback backend and frontend port.');
  }
}
if (!staticDirectory) throw new Error('Supply the generated static frontend directory.');

const app = express();
app.disable('x-powered-by');
const aliases = new Set(['/register', '/login', '/forgot-password', '/submit-feedback', '/submit-admission', '/monitor-event']);
app.use((req, res, next) => {
  if (!req.path.startsWith('/api/') && !aliases.has(req.path)) return next();
  const upstream = http.request({
    hostname: '127.0.0.1',
    port: Number(backendPort),
    path: req.path === '/api/health' ? '/actuator/health' : req.originalUrl,
    method: req.method,
    headers: req.headers,
    timeout: 15000
  }, response => {
    res.writeHead(response.statusCode, response.headers);
    response.pipe(res);
  });
  upstream.on('timeout', () => upstream.destroy());
  upstream.on('error', () => {
    if (res.headersSent) res.destroy();
    else res.status(503).json({ success: false, message: 'The local Java backend is unavailable.' });
  });
  req.on('aborted', () => upstream.destroy());
  req.pipe(upstream);
});
app.get('/vercel.json', (_req, res) => res.sendStatus(404));
app.use(express.static(path.resolve(staticDirectory), { dotfiles: 'deny' }));
app.listen(Number(frontendPort), '127.0.0.1', () => {
  console.log('Learnspace frontend at http://127.0.0.1:' + frontendPort);
});
