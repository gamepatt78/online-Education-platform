const exactRoutes = new Set([
  'POST /api/auth/login',
  'POST /api/auth/register',
  'POST /api/auth/register-teacher',
  'POST /api/auth/forgot-password',
  'POST /register',
  'POST /login',
  'POST /forgot-password',
  'GET /api/students/dashboard',
  'GET /api/students/courses',
  'GET /api/students/profile',
  'PUT /api/students/profile',
  'GET /api/students/billing',
  'POST /api/students/enroll',
  'GET /api/students/exam-results',
  'POST /api/students/exam-results',
  'GET /api/students/certificates',
  'POST /api/students/certificates',
  'GET /api/teachers/dashboard',
  'GET /api/teachers/courses',
  'POST /api/teachers/courses',
  'GET /api/teachers/assignments',
  'POST /api/teachers/assignments',
  'GET /api/teachers/students',
  'GET /api/teachers/attendance',
  'POST /api/teachers/attendance',
  'GET /api/teachers/reports',
  'GET /api/teachers/proctor-logs',
  'POST /api/admin/login',
  'GET /api/admin/stats',
  'GET /api/admin/students',
  'POST /api/admin/students/toggle-status',
  'GET /api/admin/teachers',
  'POST /api/admin/teachers/toggle-status',
  'GET /api/admin/courses',
  'POST /api/admin/courses',
  'GET /api/admin/categories',
  'POST /api/admin/categories',
  'GET /api/admin/enrollments',
  'GET /api/admin/assignments',
  'GET /api/admin/reports',
  'GET /api/admin/notifications',
  'POST /api/admin/notifications',
  'GET /api/admin/settings',
  'POST /api/admin/settings',
  'POST /api/feedback',
  'POST /api/admission',
  'POST /api/log',
  'GET /api/logs',
  'POST /submit-feedback',
  'POST /submit-admission',
  'POST /monitor-event'
]);

const resourceRoutes = [
  /^GET \/api\/students\/(?:progress|certificate)\/\d+$/,
  /^PUT \/api\/admin\/courses\/\d+\/status$/,
  /^DELETE \/api\/admin\/(?:courses|categories)\/\d+$/
];

function proxied(method, path) {
  const route = `${method} ${path}`;
  return exactRoutes.has(route) || resourceRoutes.some(pattern => pattern.test(route));
}

module.exports = function springStudentReads(origin) {
  if (!origin) return (_req, _res, next) => next();
  if (process.env.NODE_ENV !== 'development') {
    throw new Error('LEARNSPACE_SPRING_STUDENT_ORIGIN can only be used in development.');
  }

  const upstream = new URL(origin);
  if (upstream.protocol !== 'http:' || !['127.0.0.1', 'localhost', '[::1]'].includes(upstream.hostname) ||
      !upstream.port || upstream.username || upstream.password || upstream.pathname !== '/' ||
      upstream.search || upstream.hash) {
    throw new Error('LEARNSPACE_SPRING_STUDENT_ORIGIN must specify a loopback HTTP origin with a port.');
  }

  return async (req, res, next) => {
    if (!proxied(req.method, req.path)) {
      return next();
    }

    const mutating = req.method !== 'GET' && req.method !== 'HEAD';
    let response;
    let body;
    try {
      const headers = { Accept: 'application/json' };
      const authorization = req.get('Authorization');
      if (authorization) headers.Authorization = authorization;
      const options = {
        method: req.method,
        headers,
        redirect: 'manual',
        signal: AbortSignal.timeout(8000)
      };
      if (mutating) {
        headers['Content-Type'] = 'application/json';
        options.body = JSON.stringify(req.body === undefined ? {} : req.body);
      }
      response = await fetch(new URL(req.originalUrl, upstream), options);
      if (!mutating && [502, 503, 504].includes(response.status)) {
        await response.body?.cancel();
        console.warn(`Spring development proxy returned ${response.status}; using Express fallback for a read.`);
        res.set('X-Learnspace-Backend', 'express-fallback');
        return next();
      }
      body = await response.text();
    } catch (error) {
      if (mutating) {
        console.warn(`Spring development proxy unavailable for a write: ${error.message}`);
        res.set('X-Learnspace-Backend', 'spring');
        res.set('Cache-Control', 'no-store');
        return res.status(503).json({
          success: false,
          message: 'The Spring Boot service is unavailable.'
        });
      }
      console.warn(`Spring development proxy unavailable; using Express fallback: ${error.message}`);
      res.set('X-Learnspace-Backend', 'express-fallback');
      return next();
    }

    res.set('X-Learnspace-Backend', 'spring');
    res.set('Cache-Control', 'no-store');
    res.type(response.headers.get('content-type') || 'application/json');
    return res.status(response.status).send(body);
  };
};
