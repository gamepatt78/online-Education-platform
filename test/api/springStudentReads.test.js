const assert = require('assert');
const express = require('express');
const http = require('http');
const springStudentReads = require('../../server/middleware/springStudentReads');

async function listen(server) {
  const listening = new Promise((resolve, reject) => {
    server.once('listening', resolve);
    server.once('error', reject);
  });
  server.listen(0, '127.0.0.1');
  await listening;
  return server.address().port;
}

async function runTests() {
  const originalNodeEnv = process.env.NODE_ENV;
  const requests = [];
  let fallbackCalls = 0;
  let upstream;
  let frontend;

  try {
    process.env.NODE_ENV = 'production';
    assert.throws(
      () => springStudentReads('http://127.0.0.1:8080'),
      /can only be used in development/
    );

    process.env.NODE_ENV = 'development';
    upstream = http.createServer((req, res) => {
      let body = '';
      req.on('data', chunk => body += chunk);
      req.on('end', () => {
        requests.push({ method: req.method, url: req.url, headers: req.headers, body });
        if (req.url === '/api/students/courses?service-down=1' || req.url.includes('write-down=1')) {
          res.writeHead(503, { 'Content-Type': 'application/json' }).end('{"success":false}');
          return;
        }
        if (req.url === '/api/students/dashboard' && req.headers.authorization === 'Bearer invalid') {
          res.writeHead(401, { 'Content-Type': 'application/json' }).end(
            '{"success":false,"message":"Invalid token."}'
          );
          return;
        }
        res.writeHead(200, { 'Content-Type': 'application/json' });
        if (req.method === 'POST' && req.url === '/api/auth/login') {
          res.end('{"success":true,"token":"dev-token","user":{"role":"student"}}');
        } else if (req.url === '/api/students/dashboard') {
          res.end('{"success":true,"data":{"enrolled_courses_count":1}}');
        } else if (req.url === '/api/students/progress/901') {
          res.end('{"success":true,"data":{"courseId":901,"progress":0,"completed":false}}');
        } else if (req.url === '/api/students/billing') {
          res.end('{"success":true,"data":{"transactions":[]}}');
        } else if (req.url === '/api/students/profile') {
          res.end('{"success":true,"data":{"id":41,"name":"Test Student","email":"student@example.test","phone":"9876543210","dob":"2001-01-01","designation":"Student"}}');
        } else if (req.url === '/api/students/exam-results' || req.url === '/api/students/certificates') {
          res.end('{"success":true,"data":[]}');
        } else if (req.url === '/api/students/certificate/901') {
          res.end('{"success":true,"data":{"course_id":901}}');
        } else {
          res.end('{"success":true,"data":[],"enrollments":[]}');
        }
      });
    });
    const upstreamPort = await listen(upstream);

    const app = express();
    app.use(express.json());
    app.use((req, res, next) => {
      res.set('X-Learnspace-Backend', 'express');
      next();
    });
    app.use(springStudentReads(`http://127.0.0.1:${upstreamPort}`));
    app.use((req, res) => {
      fallbackCalls++;
      res.json({ success: true, handled: 'express' });
    });
    frontend = http.createServer(app);
    const frontendPort = await listen(frontend);
    const base = `http://127.0.0.1:${frontendPort}`;

    const login = await fetch(`${base}/api/auth/login`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', Accept: 'application/json' },
      body: JSON.stringify({ email: 'student@example.test', password: 'dev-password' })
    });
    assert.strictEqual(login.status, 200);
    assert.strictEqual(login.headers.get('x-learnspace-backend'), 'spring');
    assert.deepStrictEqual(await login.json(), {
      success: true,
      token: 'dev-token',
      user: { role: 'student' }
    });
    assert.deepStrictEqual(JSON.parse(requests[0].body), {
      email: 'student@example.test',
      password: 'dev-password'
    });

    const dashboard = await fetch(`${base}/api/students/dashboard`, {
      headers: { Authorization: 'Bearer dev-token' }
    });
    assert.strictEqual(dashboard.headers.get('x-learnspace-backend'), 'spring');
    assert.strictEqual(requests[1].headers.authorization, 'Bearer dev-token');
    assert.strictEqual((await dashboard.json()).data.enrolled_courses_count, 1);

    const courses = await fetch(`${base}/api/students/courses`, {
      headers: { Authorization: 'Bearer dev-token' }
    });
    assert.strictEqual(courses.headers.get('x-learnspace-backend'), 'spring');
    assert.deepStrictEqual((await courses.json()).data, []);

    const profile = await fetch(`${base}/api/students/profile`, {
      headers: { Authorization: 'Bearer dev-token' }
    });
    assert.strictEqual(profile.status, 200);
    assert.strictEqual(profile.headers.get('x-learnspace-backend'), 'spring');
    assert.strictEqual((await profile.json()).data.dob, '2001-01-01');

    for (const path of [
      '/api/students/progress/901',
      '/api/students/billing',
      '/api/students/exam-results',
      '/api/students/certificates',
      '/api/students/certificate/901'
    ]) {
      const response = await fetch(`${base}${path}`, {
        headers: { Authorization: 'Bearer dev-token' }
      });
      assert.strictEqual(response.status, 200, `${path} should be proxied to Spring.`);
      assert.strictEqual(response.headers.get('x-learnspace-backend'), 'spring');
      assert.strictEqual((await response.json()).success, true);
    }

    const unauthorized = await fetch(`${base}/api/students/dashboard`, {
      headers: { Authorization: 'Bearer invalid' }
    });
    assert.strictEqual(unauthorized.status, 401);
    assert.strictEqual(unauthorized.headers.get('x-learnspace-backend'), 'spring');
    assert.strictEqual(fallbackCalls, 0, 'Spring authorization failures must not fall through to Express.');

    const profileUpdate = await fetch(`${base}/api/students/profile`, {
      method: 'PUT',
      headers: {
        Authorization: 'Bearer dev-token',
        'Content-Type': 'application/json'
      },
      body: JSON.stringify({ name: 'Updated Student', dob: '2001-02-03' })
    });
    assert.strictEqual(profileUpdate.status, 200);
    assert.strictEqual(profileUpdate.headers.get('x-learnspace-backend'), 'spring');
    assert.strictEqual(fallbackCalls, 0, 'Profile updates are handled by Spring.');
    const profileRequest = requests.find(request => request.method === 'PUT');
    assert.deepStrictEqual(JSON.parse(profileRequest.body), {
      name: 'Updated Student',
      dob: '2001-02-03'
    });
    assert.strictEqual(profileRequest.headers['content-type'], 'application/json');

    const invalidProgress = await fetch(`${base}/api/students/progress/not-a-course`);
    assert.strictEqual(invalidProgress.headers.get('x-learnspace-backend'), 'express');
    assert.strictEqual((await invalidProgress.json()).handled, 'express');
    assert.strictEqual(fallbackCalls, 1, 'Unmatched paths must remain on Express.');

    const enrollment = await fetch(`${base}/api/students/enroll`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ courseId: 1 })
    });
    assert.strictEqual(enrollment.headers.get('x-learnspace-backend'), 'spring');
    assert.strictEqual((await enrollment.json()).success, true);
    assert.strictEqual(fallbackCalls, 1, 'Enrollment writes go to Spring and do not also run on Express.');

    const unavailable = await fetch(`${base}/api/students/courses?service-down=1`);
    assert.strictEqual(unavailable.headers.get('x-learnspace-backend'), 'express-fallback');
    assert.strictEqual((await unavailable.json()).handled, 'express');
    assert.strictEqual(fallbackCalls, 2, 'Read-only proxy outages may fall back to Express.');

    const unavailableWrite = await fetch(`${base}/api/students/enroll?write-down=1`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ courseId: 1 })
    });
    assert.strictEqual(unavailableWrite.status, 503);
    assert.strictEqual(unavailableWrite.headers.get('x-learnspace-backend'), 'spring');
    assert.strictEqual(fallbackCalls, 2, 'Failed writes must not fall back to Express.');

    for (const [method, path] of [
      ['GET', '/api/teachers/dashboard'],
      ['GET', '/api/teachers/attendance?course_id=1&date=2026-12-03'],
      ['POST', '/api/admin/login'],
      ['PUT', '/api/admin/courses/3/status'],
      ['DELETE', '/api/admin/categories/4'],
      ['POST', '/register'],
      ['POST', '/api/feedback'],
      ['GET', '/api/logs']
    ]) {
      const response = await fetch(`${base}${path}`, {
        method,
        headers: { Authorization: 'Bearer dev-token', 'Content-Type': 'application/json' },
        body: method === 'GET' ? undefined : '{}'
      });
      assert.strictEqual(response.status, 200, `${method} ${path} should reach Spring.`);
      assert.strictEqual(response.headers.get('x-learnspace-backend'), 'spring');
      await response.json();
    }
    assert.strictEqual(
      requests.some(request => request.url === '/api/teachers/attendance?course_id=1&date=2026-12-03'),
      true
    );

    const health = await fetch(`${base}/api/health`);
    assert.strictEqual(health.headers.get('x-learnspace-backend'), 'express');
    assert.strictEqual((await health.json()).handled, 'express');
    assert.strictEqual(fallbackCalls, 3, 'Health remains an Express response.');
    console.log('Spring development proxy tests passed (implemented API routes, read fallback, and write isolation).');
  } finally {
    if (frontend) await new Promise(resolve => frontend.close(resolve));
    if (upstream) await new Promise(resolve => upstream.close(resolve));
    if (originalNodeEnv === undefined) delete process.env.NODE_ENV;
    else process.env.NODE_ENV = originalNodeEnv;
  }
}

runTests().catch(error => {
  console.error(error);
  process.exitCode = 1;
});
