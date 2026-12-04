'use strict';

const fs = require('node:fs/promises');
const path = require('node:path');
const { Client } = require('pg');

const ROLES = new Set(['student', 'teacher', 'admin']);

function indexAccounts(records) {
  const byEmail = new Map();
  const byId = new Map();
  let invalid = 0;
  let duplicateEmails = 0;
  let duplicateIds = 0;
  for (const row of records) {
    const email = typeof row?.email === 'string' ? row.email.trim().toLowerCase() : '';
    const id = Number(row?.id);
    const role = typeof row?.role === 'string' ? row.role.trim().toLowerCase() : '';
    const active = row?.is_active;
    if (!email || !Number.isSafeInteger(id) || id < 1 || !ROLES.has(role) || typeof active !== 'boolean') {
      invalid++;
      continue;
    }
    if (byEmail.has(email)) duplicateEmails++;
    if (byId.has(id)) duplicateIds++;
    byEmail.set(email, { id, role, active });
    byId.set(id, email);
  }
  return { byEmail, byId, invalid, duplicateEmails, duplicateIds };
}

async function main() {
  const { LEARNSPACE_RECONCILE_DATABASE_URL: url, LEARNSPACE_RECONCILE_DATA_DIR: directory } = process.env;
  if (!url || !directory || !path.isAbsolute(directory)) {
    console.error('Set LEARNSPACE_RECONCILE_DATABASE_URL and the absolute LEARNSPACE_RECONCILE_DATA_DIR for the isolated restore.');
    return 1;
  }

  const legacyRows = JSON.parse(await fs.readFile(path.join(directory, 'users.json'), 'utf8'));
  if (!Array.isArray(legacyRows)) throw new Error('Invalid account snapshot.');
  const client = new Client({ connectionString: url, connectionTimeoutMillis: 5000, statement_timeout: 10000 });
  try {
    await client.connect();
    await client.query('BEGIN ISOLATION LEVEL REPEATABLE READ READ ONLY');
    const { rows: sqlRows } = await client.query('SELECT id, email, role, is_active FROM public.users');
    const { rows: [schema] } = await client.query(`
      SELECT to_regclass('public.schema_migrations') IS NOT NULL AS migration_ledger,
             EXISTS (
               SELECT 1 FROM information_schema.columns
               WHERE table_schema = 'public' AND table_name = 'users'
                 AND column_name = 'qualifications' AND data_type = 'jsonb'
             ) AS teacher_qualifications
    `);
    const legacy = indexAccounts(legacyRows);
    const sql = indexAccounts(sqlRows);
    const counts = {
      sqlAccounts: sqlRows.length, legacyAccounts: legacyRows.length,
      sqlInvalid: sql.invalid, legacyInvalid: legacy.invalid,
      sqlDuplicateEmails: sql.duplicateEmails, legacyDuplicateEmails: legacy.duplicateEmails,
      sqlDuplicateIds: sql.duplicateIds, legacyDuplicateIds: legacy.duplicateIds,
      sqlOnly: 0, legacyOnly: 0, idMismatch: 0, roleMismatch: 0, activeMismatch: 0,
      reusedIds: 0
    };
    for (const [email, local] of legacy.byEmail) {
      const database = sql.byEmail.get(email);
      if (!database) {
        counts.legacyOnly++;
        continue;
      }
      if (database.id !== local.id) counts.idMismatch++;
      if (database.role !== local.role) counts.roleMismatch++;
      if (database.active !== local.active) counts.activeMismatch++;
    }
    for (const [email, account] of sql.byEmail) {
      if (!legacy.byEmail.has(email)) counts.sqlOnly++;
      const owner = legacy.byId.get(account.id);
      if (owner && owner !== email) counts.reusedIds++;
    }
    await client.query('COMMIT');
    console.log(JSON.stringify({ counts, schema }, null, 2));
    const { sqlAccounts, legacyAccounts, ...differences } = counts;
    return Object.values(differences).some(Boolean) || Object.values(schema).some(value => !value) ? 2 : 0;
  } finally {
    await client.end();
  }
}

main().then(status => { process.exitCode = status; }).catch(() => {
  console.error('Account comparison failed. Check snapshot format, database access, and schema.');
  process.exitCode = 1;
});
