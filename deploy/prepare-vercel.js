const fs = require('node:fs');
const path = require('node:path');

const [backendUrl, outputDir] = process.argv.slice(2);
if (!backendUrl || !outputDir) {
  throw new Error('Usage: node deploy/prepare-vercel.js <backend HTTPS origin> <new output directory>');
}
const backend = new URL(backendUrl);
if (backend.protocol !== 'https:' || backend.origin !== backendUrl) {
  throw new Error('Supply an HTTPS origin without credentials, path, or trailing slash.');
}

const design = path.resolve(__dirname, '../design');
const destination = path.resolve(outputDir);
const extensions = new Set([
  '.html', '.css', '.js', '.png', '.webp', '.jpeg', '.jpg', '.gif',
  '.svg', '.avif', '.ico', '.woff', '.woff2', '.ttf', '.eot', '.pdf',
  '.mp4', '.webm', '.mp3', '.ogg'
]);
fs.mkdirSync(destination);
fs.copyFileSync(path.join(design, 'dashbord.html'), path.join(destination, 'index.html'));

for (const directory of ['assets', 'student', 'teacher', 'admin', 'css', 'js']) {
  fs.cpSync(path.join(design, directory), path.join(destination, directory), {
    recursive: true,
    filter(source) {
      const entry = fs.lstatSync(source);
      const name = path.basename(source);
      return !name.startsWith('.') && name !== 'node_modules' &&
        (entry.isDirectory() || (entry.isFile() && extensions.has(path.extname(name).toLowerCase())));
    }
  });
}

const aliases = ['/register', '/login', '/forgot-password', '/submit-feedback', '/submit-admission', '/monitor-event'];
fs.writeFileSync(path.join(destination, 'vercel.json'), JSON.stringify({
  rewrites: [
    { source: '/api/health', destination: backend.origin + '/actuator/health' },
    { source: '/api/:path*', destination: backend.origin + '/api/:path*' },
    ...aliases.map(source => ({ source, destination: backend.origin + source }))
  ],
  redirects: [
    { source: '/Teacher/:path*', destination: '/teacher/:path*', permanent: true },
    { source: '/images/:path*', destination: '/assets/images/:path*', permanent: true }
  ]
}, null, 2) + '\n');
