const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');

test('release workflow is manual, serialized, main-only and release-only', () => {
  const workflow = fs.readFileSync('.github/workflows/release-api.yml', 'utf8');
  assert.match(workflow, /^on:\s*\n\s+workflow_dispatch:/m);
  assert.match(workflow, /if:\s*github\.ref\s*==\s*'refs\/heads\/main'/);
  assert.match(workflow, /cancel-in-progress:\s*false/);
  assert.match(workflow, /contents:\s*write/);
  assert.match(workflow, /setup-java/);
  assert.match(workflow, /distribution:\s*temurin/);
  assert.match(workflow, /java-version:\s*['"]?17/);
  assert.match(workflow, /mvn\s+-B\s+package/);
  assert.match(workflow, /git\s+push/);
  assert.match(workflow, /commit_sha:\s*\$\{\{\s*steps\.commit\.outputs\.commit_sha\s*\}\}/);
  assert.match(workflow, /git\s+rev-parse\s+HEAD/);
  assert.match(workflow, /ref:\s*\$\{\{\s*needs\.allocate\.outputs\.commit_sha\s*\}\}/);
  assert.match(workflow, /actions\/upload-artifact@v4/);
  assert.match(workflow, /actions\/download-artifact@v4/);
  assert.match(workflow, /name:\s*Checkout release repository/);
  assert.match(workflow, /ref:\s*\$\{\{\s*needs\.allocate\.outputs\.commit_sha\s*\}\}/);
  assert.match(workflow, /gh\s+release\s+create[\s\S]*?working-directory:\s*\$\{\{\s*github\.workspace\s*\}\}/);
  assert.match(workflow, /needs:\s*\[allocate, build\]/);
  assert.match(workflow, /gh\s+release\s+create/);
  assert.match(workflow, /gh\s+release\s+create\s+"v\$\{VERSION\}"/);
  assert.match(workflow, /cloudmeet-api-\$\{VERSION\}\.tar\.gz/);
  assert.match(workflow, /actions\/upload-artifact@v4/);
  assert.doesNotMatch(workflow, /deploy(?:-api)?\.sh|systemctl|ssh\s|scp\s/i);
  assert.doesNotMatch(workflow, /workflow_dispatch:\s*\n\s+inputs:/);
  assert.doesNotMatch(workflow, /JWT_SECRET|DATABASE_PASSWORD|ADMIN_PASSWORD/);
});

test('runs packaged-JAR contract test after Spring Boot repackage', () => {
  const pom = fs.readFileSync('pom.xml', 'utf8');
  const contractTest = fs.readFileSync(
    'src/test/java/com/jitsimeet/api/config/StorageBackendContractTest.java',
    'utf8',
  );
  assert.match(pom, /maven-failsafe-plugin/);
  assert.match(pom, /<goal>integration-test<\/goal>[\s\S]*?<goal>verify<\/goal>/);
  assert.match(contractTest, /@Tag\("packaged-artifact"\)/);
  assert.match(pom, /<lifecycle\.test\.excludedGroups>[^<]*packaged-artifact<\/lifecycle\.test\.excludedGroups>/);
  assert.match(pom, /<groups>packaged-artifact<\/groups>/);
});
