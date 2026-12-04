const test = require('node:test');
const assert = require('node:assert/strict');
const { selectExecutableJar } = require('./archive.cjs');

test('requires exactly one executable Spring Boot JAR candidate', () => {
  assert.throws(() => selectExecutableJar([]), /exactly one/i);
  assert.equal(selectExecutableJar(['target/cloudmeet-api.jar']), 'target/cloudmeet-api.jar');
  assert.equal(
    selectExecutableJar(['target/cloudmeet-api.jar', 'target/cloudmeet-api-plain.jar']),
    'target/cloudmeet-api.jar',
  );
  assert.throws(() => selectExecutableJar(['target/one.jar', 'target/two.jar']), /exactly one/i);
});

test('workflow packages only the selected jar and release metadata, not runtime data', () => {
  const fs = require('node:fs');
  const workflow = fs.readFileSync('.github/workflows/release-api.yml', 'utf8');
  assert.match(workflow, /archive="cloudmeet-api-\$\{VERSION\}\.tar\.gz"/);
  assert.match(workflow, /tar\s+-czf\s+"\$archive"/);
  assert.match(workflow, /find target .* -name '\*\.jar'/);
  assert.match(workflow, /path:\s*cloudmeet-api-\$\{\{\s*needs\.allocate\.outputs\.version\s*\}\}\.tar\.gz/);
  assert.doesNotMatch(workflow, /\b(?:data|logs|\.env|application\.ya?ml)\/|JWT_SECRET|DATABASE_PASSWORD/i);
});
