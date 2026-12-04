'use strict';

const fs = require('node:fs/promises');
const path = require('node:path');
const { Client } = require('pg');

const imageName = /^[a-zA-Z0-9_-]+\.(jpg|jpeg|png)$/i;
const png = Buffer.from([137, 80, 78, 71, 13, 10, 26, 10]);
const timestampPattern = /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(?:\.\d{1,6})?(?:Z|[+-]\d{2}:\d{2})$/;

async function readImage(directory, name) {
  if (!name) return null;
  if (!directory || !imageName.test(name)) throw new Error('Invalid image reference');
  const file = path.join(directory, name);
  const info = await fs.lstat(file);
  if (!info.isFile() || info.size > 1000000) throw new Error('Invalid image file');
  const bytes = await fs.readFile(file);
  const valid = /\.png$/i.test(name)
    ? bytes.subarray(0, 8).equals(png)
    : bytes.length > 3 && bytes[0] === 255 && bytes[1] === 216 && bytes[2] === 255;
  if (!valid || bytes.length > 1000000) throw new Error('Invalid image format');
  return bytes;
}

async function run() {
  const args = process.argv.slice(2);
  const apply = args[0] === '--apply' && args.length === 1;
  const snapshot = process.env.LEARNSPACE_MONITOR_IMPORT_FILE;
  const images = process.env.LEARNSPACE_MONITOR_IMPORT_IMAGES;
  const database = process.env.LEARNSPACE_IMPORT_DATABASE_URL;
  if ((args.length && !apply) || !snapshot || !path.isAbsolute(snapshot) ||
      (images && !path.isAbsolute(images)) || !database) {
    throw new Error('Invalid arguments');
  }
  const records = JSON.parse(await fs.readFile(snapshot, 'utf8'));
  if (!Array.isArray(records)) throw new Error('Invalid snapshot');

  const client = new Client({ connectionString: database, connectionTimeoutMillis: 5000, statement_timeout: 15000 });
  const report = { mode: apply ? 'apply' : 'dry-run', source: records.length, matching: 0, pending: 0, images: 0, issues: [] };
  const ids = new Set();
  const names = new Set();
  try {
    await client.connect();
    await client.query(apply ? 'BEGIN' : 'BEGIN ISOLATION LEVEL REPEATABLE READ READ ONLY');
    if (apply) await client.query('LOCK TABLE exam_logs, monitoring_images IN SHARE ROW EXCLUSIVE MODE');
    const before = await client.query('SELECT COUNT(*)::int AS total FROM exam_logs');
    report.destinationBefore = before.rows[0].total;
    for (const [index, row] of records.entries()) {
      const issue = reason => report.issues.push({ row: index + 1, reason });
      if (!row || !Number.isInteger(row.id) || row.id < 1 || row.id >= 2147483647 ||
          typeof row.student !== 'string' || !row.student.trim() || row.student.length > 255 ||
          typeof row.event !== 'string' || !row.event.trim() || row.event.length > 100 ||
          (row.details != null && typeof row.details !== 'string') ||
          (row.image != null && typeof row.image !== 'string') ||
          typeof row.timestamp !== 'string' || !timestampPattern.test(row.timestamp) ||
          Number.isNaN(Date.parse(row.timestamp))) {
        issue('invalid record');
        continue;
      }
      const name = row.image || '';
      if (ids.has(row.id) || (name && names.has(name))) {
        issue('duplicate identifier or image reference');
        continue;
      }
      ids.add(row.id);
      if (name) names.add(name);
      let bytes;
      try {
        bytes = await readImage(images, name);
      } catch {
        issue('missing or invalid image');
        continue;
      }
      const owners = await client.query("SELECT id FROM users WHERE role = 'student' AND lower(email) = lower($1)",
        [row.student.trim()]);
      if (owners.rowCount !== 1 || (row.user_id != null && row.user_id !== owners.rows[0].id)) {
        issue('unresolved or conflicting student ownership');
        continue;
      }
      const values = [row.id, owners.rows[0].id, row.student, row.event, row.details ?? null, name, row.timestamp, bytes];
      const existing = await client.query(`
        SELECT (l.id = $1 AND l.user_id IS NOT DISTINCT FROM $2::integer
          AND l.student = $3 AND l.event = $4 AND l.details IS NOT DISTINCT FROM $5::text
          AND COALESCE(l.image_url, '') = $6 AND l.timestamp = $7::timestamptz
          AND i.image_bytes IS NOT DISTINCT FROM $8::bytea) AS matches
        FROM exam_logs l LEFT JOIN monitoring_images i ON i.log_id = l.id
        WHERE l.id = $1 OR ($6 <> '' AND l.image_url = $6)
      `, values);
      if (existing.rowCount) {
        if (existing.rowCount === 1 && existing.rows[0].matches) report.matching++;
        else issue('conflicting destination record or image');
        continue;
      }
      report.pending++;
      if (bytes) report.images++;
      if (apply) {
        await client.query(`INSERT INTO exam_logs (id, user_id, student, event, details, image_url, timestamp)
          VALUES ($1, $2, $3, $4, $5, $6, $7)`, values.slice(0, 7));
        if (bytes) await client.query('INSERT INTO monitoring_images (log_id, image_bytes) VALUES ($1, $2)', [row.id, bytes]);
      }
    }
    const commit = apply && report.issues.length === 0;
    if (commit && report.pending) {
      const max = await client.query('SELECT MAX(id) AS id FROM exam_logs');
      const sequence = await client.query("SELECT pg_get_serial_sequence('exam_logs', 'id') AS name");
      const current = await client.query('SELECT pg_sequence_last_value($1::regclass) AS value', [sequence.rows[0].name]);
      if (max.rows[0].id > Number(current.rows[0].value)) {
        await client.query('SELECT setval($1::regclass, $2, true)', [sequence.rows[0].name, max.rows[0].id]);
      }
    }
    await client.query(commit ? 'COMMIT' : 'ROLLBACK');
    report.inserted = commit ? report.pending : 0;
    report.destinationAfter = report.destinationBefore + report.inserted;
    console.log(JSON.stringify(report, null, 2));
    process.exitCode = report.issues.length ? 2 : 0;
  } finally {
    await client.end();
  }
}

run().catch(() => {
  console.error('Monitoring import failed. Check the isolated connection, snapshot format and database schema.');
  process.exitCode = 1;
});
