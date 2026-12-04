const assert = require('assert');
const path = require('path');
const { spawnSync } = require('child_process');
const formatDateOnly = require('../../server/utils/dateOnly');

assert.strictEqual(formatDateOnly('2001-01-01'), '2001-01-01');
assert.strictEqual(formatDateOnly('2001-01-01T00:00:00.000Z'), '2001-01-01');
assert.strictEqual(formatDateOnly(null), '');
assert.strictEqual(formatDateOnly(new Date(Number.NaN)), '');

const helperPath = path.resolve(__dirname, '../../server/utils/dateOnly.js');
const childScript = [
  `const formatDateOnly = require(${JSON.stringify(helperPath)});`,
  'const databaseDate = new Date(2001, 0, 1);',
  'process.stdout.write(JSON.stringify({',
  '  dob: formatDateOnly(databaseDate),',
  '  timezoneOffset: databaseDate.getTimezoneOffset()',
  '}));'
].join('\n');

for (const [timezone, expectedOffset] of [
  ['UTC', 0],
  ['Asia/Kolkata', -330],
  ['America/Los_Angeles', 480]
]) {
  const result = spawnSync(process.execPath, ['-e', childScript], {
    encoding: 'utf8',
    env: { ...process.env, TZ: timezone }
  });
  assert.strictEqual(result.status, 0, result.stderr);
  const output = JSON.parse(result.stdout);
  assert.strictEqual(output.dob, '2001-01-01', `DOB changed in ${timezone}.`);
  assert.strictEqual(output.timezoneOffset, expectedOffset, `TZ was not applied: ${timezone}.`);
}

console.log('Date-only serialization tests passed across UTC, Asia/Kolkata, and America/Los_Angeles.');
