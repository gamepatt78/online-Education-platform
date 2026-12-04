'use strict';

const fs = require('node:fs/promises');
const path = require('node:path');
const { Client } = require('pg');

const learningDatasets = ['courses', 'enrollments', 'attendance', 'certificates'];
const supportingDatasets = ['assignments', 'submissions', 'categories', 'notifications', 'quizzes'];

function id(value) {
  return /^(?:[1-9]\d*)$/.test(String(value)) && Number.isSafeInteger(Number(value))
    ? Number(value) : null;
}

function unique(records, key, label, issues) {
  const seen = new Set();
  for (const record of records) {
    const value = key(record);
    if (value === null || seen.has(value)) issues.push(label);
    else seen.add(value);
  }
  return seen;
}

async function main() {
  const snapshot = process.env.LEARNSPACE_IMPORT_DATA_DIR;
  const database = process.env.LEARNSPACE_IMPORT_DATABASE_URL;
  const args = process.argv.slice(2);
  const apply = args.includes('--apply');
  const includeSupporting = args.includes('--include-supporting');
  const includePractice = args.includes('--include-practice');
  const datasets = [...learningDatasets, ...(includeSupporting ? supportingDatasets : []),
    ...(includePractice ? ['exam_results'] : [])];
  if (!snapshot || !path.isAbsolute(snapshot) || !database ||
      new Set(args).size !== args.length || args.some(arg => !['--apply', '--include-supporting', '--include-practice'].includes(arg))) {
    console.error('Set LEARNSPACE_IMPORT_DATA_DIR and LEARNSPACE_IMPORT_DATABASE_URL for the isolated restore. Use --apply to enable writes.');
    return 1;
  }
  const input = {};
  for (const dataset of datasets) {
    const records = JSON.parse(await fs.readFile(path.join(snapshot, dataset + '.json'), 'utf8'));
    if (!Array.isArray(records) || records.some(record => !record || typeof record !== 'object' || Array.isArray(record))) {
      console.error('Expected an array of objects in ' + dataset + '.json.');
      return 1;
    }
    input[dataset] = records;
  }

  const client = new Client({
    connectionString: database, connectionTimeoutMillis: 5000, statement_timeout: 15000
  });
  try {
    await client.connect();
    await client.query(apply ? 'BEGIN ISOLATION LEVEL REPEATABLE READ' : 'BEGIN ISOLATION LEVEL REPEATABLE READ READ ONLY');
    const issues = [];
    const { rows: users } = await client.query('SELECT id, email, role FROM users');
    const byId = new Map(users.map(user => [user.id, user]));
    const normalized = value => typeof value === 'string' ? value.trim().toLowerCase() : '';
    const byEmail = new Map();
    for (const user of users) {
      const email = normalized(user.email);
      if (byEmail.has(email)) issues.push('duplicate destination account email');
      byEmail.set(email, user);
    }
    function owner(record, role, idKey, emailKey) {
      const accountId = id(record[idKey]);
      const email = normalized(record[emailKey]);
      const account = email ? byEmail.get(email) : byId.get(accountId);
      return account?.role === role && (record[idKey] == null || account.id === accountId) ? account.id : null;
    }
    const courses = unique(input.courses, row => id(row.id), 'invalid or duplicate course ID', issues);
    for (const row of input.courses) {
      if (!normalized(row.title)) issues.push('course title is missing');
      if ((row.teacher_id != null || normalized(row.teacher_email)) &&
          !owner(row, 'teacher', 'teacher_id', 'teacher_email')) issues.push('unresolved course teacher');
    }
    for (const dataset of learningDatasets.slice(1)) {
      unique(input[dataset], row => id(row.id), 'invalid or duplicate ' + dataset + ' ID', issues);
      for (const row of input[dataset]) {
        if (!courses.has(id(row.course_id))) issues.push('orphaned ' + dataset + ' course');
      }
    }
    const learner = row => owner(row, 'student', 'user_id', 'user_email');
    for (const dataset of ['enrollments', 'certificates']) {
      unique(input[dataset], row => {
        const user = learner(row);
        return user ? user + ':' + id(row.course_id) : null;
      }, 'unresolved or duplicate learner/course in ' + dataset, issues);
    }
    unique(input.certificates, row => normalized(row.certificate_id) || null, 'invalid or duplicate certificate number', issues);
    unique(input.attendance, row => {
      const teacher = owner(row, 'teacher', 'teacher_id', 'teacher_email');
      const date = /^\d{4}-\d{2}-\d{2}$/.test(row.date) ? new Date(row.date) : null;
      if (!teacher || !date || Number.isNaN(date.valueOf()) || date.toISOString().slice(0, 10) !== row.date ||
          !Array.isArray(row.records)) return null;
      unique(row.records, record => {
        if (!record || !['present', 'absent', 'late'].includes(record.status)) return null;
        return owner(record, 'student', 'student_id', 'user_email');
      }, 'invalid or duplicate attendance student', issues);
      return teacher + ':' + id(row.course_id) + ':' + row.date;
    }, 'invalid or duplicate attendance session', issues);

    if (includeSupporting) {
      for (const dataset of supportingDatasets) {
        unique(input[dataset], row => id(row.id), 'invalid or duplicate ' + dataset + ' ID', issues);
      }
      const assignments = new Set(input.assignments.map(row => id(row.id)).filter(value => value !== null));
      for (const row of [...input.assignments, ...input.quizzes]) {
        if (!courses.has(id(row.course_id))) issues.push('orphaned assignment or quiz course');
      }
      for (const row of input.submissions) {
        if (!assignments.has(id(row.assignment_id))) issues.push('orphaned submission assignment');
        if (!learner(row)) issues.push('unresolved submission learner');
      }
    }

    if (includePractice) {
      unique(input.exam_results, row => id(row.id), 'invalid or duplicate practice result ID', issues);
      for (const row of input.exam_results) {
        if (!learner(row) || !Array.isArray(row.answers)) issues.push('invalid practice result learner or answers');
      }
    }
    const reconciliation = {};
    for (const dataset of datasets) {
      // Dataset names are fixed above. Values always use parameters.
      const table = 'legacy_' + dataset;
      const { rows: [target] } = await client.query(
        'SELECT jsonb_array_length(records) AS count, records = $1::jsonb AS same FROM ' +
        table + ' WHERE id = 1' + (apply ? ' FOR UPDATE' : ''), [JSON.stringify(input[dataset])]
      );
      if (!target) throw new Error('Missing migration row');
      if (target.count && !target.same) issues.push('non-matching destination ' + dataset);
      reconciliation[dataset] = {
        source: input[dataset].length, destination: target.count, matches: target.same
      };
    }
    const counts = Object.create(null);
    for (const issue of issues) counts[issue] = (counts[issue] || 0) + 1;
    if (apply && issues.length === 0) {
      for (const dataset of datasets) {
        if (!reconciliation[dataset].matches) {
          await client.query('UPDATE legacy_' + dataset + ' SET records = $1::jsonb WHERE id = 1',
            [JSON.stringify(input[dataset])]);
        }
        reconciliation[dataset].destination = input[dataset].length;
        reconciliation[dataset].matches = true;
      }
    }
    await client.query(apply && !issues.length ? 'COMMIT' : 'ROLLBACK');
    console.log(JSON.stringify({ mode: apply ? 'apply' : 'dry-run', reconciliation, issues: counts }, null, 2));
    return issues.length ? 2 : 0;
  } finally {
    await client.end();
  }
}

main().then(status => { process.exitCode = status; }).catch(() => {
  console.error('Import failed. Check snapshot format, isolated database access and migration state.');
  process.exitCode = 1;
});
