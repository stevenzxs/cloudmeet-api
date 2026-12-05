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
  assert.match(workflow, /needs:\s*\[allocate, build, publish-image\]/);
  assert.match(workflow, /gh\s+release\s+create/);
  assert.match(workflow, /gh\s+release\s+create\s+"v\$\{VERSION\}"/);
  assert.match(workflow, /cloudmeet-api-\$\{VERSION\}\.tar\.gz/);
  assert.match(workflow, /actions\/upload-artifact@v4/);
  assert.match(workflow, /packages:\s*write/);
  assert.match(workflow, /publish-image:\n\s+needs:\s*allocate/);
  assert.match(workflow, /image=ghcr\.io\/\$\{GITHUB_REPOSITORY,,\}/);
  assert.match(workflow, /images:\s*ghcr\.io\/\$\{\{\s*github\.repository\s*\}\}/);
  assert.match(workflow, /docker\/setup-qemu-action@v3/);
  assert.match(workflow, /docker\/setup-buildx-action@v3/);
  assert.match(workflow, /docker\/login-action@v3/);
  assert.match(workflow, /registry:\s*ghcr\.io/);
  assert.match(workflow, /docker\/metadata-action@v5/);
  assert.match(workflow, /docker\/build-push-action@v6/);
  assert.match(workflow, /file:\s*\.\/Dockerfile/);
  assert.match(workflow, /platforms:\s*linux\/amd64,linux\/arm64/);
  assert.match(workflow, /push:\s*true/);
  assert.match(workflow, /type=raw,value=\$\{\{\s*needs\.allocate\.outputs\.version\s*\}\}/);
  assert.match(workflow, /type=raw,value=v\$\{\{\s*needs\.allocate\.outputs\.version\s*\}\}/);
  assert.match(workflow, /steps\.build-push\.outputs\.digest/);
  assert.match(workflow, /GITHUB_STEP_SUMMARY/);
  assert.match(workflow, /IMAGE_API=\$\{IMAGE\}@\$\{DIGEST\}/);
  assert.match(workflow, /\$\{IMAGE\}@\$\{IMAGE_DIGEST\}/);
  assert.doesNotMatch(workflow, /deploy(?:-api)?\.sh|systemctl|ssh\s|scp\s/i);
  assert.doesNotMatch(workflow, /workflow_dispatch:\s*\n\s+inputs:/);
  assert.doesNotMatch(workflow, /JWT_SECRET|DATABASE_PASSWORD|ADMIN_PASSWORD/);
});

test('Dockerfile builds a deployment-neutral image with runtime config external', () => {
  const dockerfile = fs.readFileSync('Dockerfile', 'utf8');
  const dockerignore = fs.readFileSync('.dockerignore', 'utf8');
  assert.match(dockerfile, /FROM maven:3\.9-eclipse-temurin-17 AS build/);
  assert.match(dockerfile, /FROM eclipse-temurin:17-jre/);
  assert.match(dockerfile, /COPY --from=build \/workspace\/app\.jar \/app\/app\.jar/);
  assert.match(dockerfile, /EXPOSE 9000/);
  assert.match(dockerfile, /ENTRYPOINT \["java", "-jar", "\/app\/app\.jar"\]/);
  assert.doesNotMatch(dockerfile, /sqlite/i);
  assert.doesNotMatch(dockerfile, /JITSI_MEET_DB_URL|JITSI_MEET_DB_PASSWORD|JITSI_TOKEN_APP_SECRET|JITSI_ROLE_CHECK_SECRET|INITIAL_ADMIN_PASSWORD|VOLUME/);
  assert.match(dockerignore, /^data$/m);
  assert.match(dockerignore, /^logs$/m);
  assert.match(dockerignore, /^target$/m);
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
