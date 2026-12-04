const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs/promises');
const os = require('node:os');
const path = require('node:path');
const { spawnSync } = require('node:child_process');

const script = path.join(__dirname, 'deploy-api.sh');

function run(env = {}, args = []) {
  const bash = process.platform === 'win32'
    ? 'D:/Program Files/Git/bin/bash.exe'
    : 'bash';
  const bashScript = process.platform === 'win32'
    ? script.replace(/^([A-Za-z]):/, (_, drive) => `/${drive.toLowerCase()}`).replace(/\\/g, '/')
    : script;
  const shellEnv = { ...process.env, ...env };
  if (process.platform === 'win32' && shellEnv.CLOUDMEET_API_ARCHIVE) {
    shellEnv.CLOUDMEET_API_ARCHIVE = shellEnv.CLOUDMEET_API_ARCHIVE
      .replace(/^([A-Za-z]):/, (_, drive) => `/${drive.toLowerCase()}`)
      .replace(/\\/g, '/');
  }
  return spawnSync(bash, [bashScript, ...args], {
    encoding: 'utf8',
    env: shellEnv,
  });
}

function createArchive(directory, filename) {
  const jar = path.join(directory, 'app.jar');
  require('node:fs').writeFileSync(jar, 'jar bytes');
  const result = spawnSync(process.platform === 'win32' ? 'tar.exe' : 'tar', ['-czf', filename, '-C', directory, 'app.jar'], {
    encoding: 'utf8',
  });
  assert.equal(result.status, 0, `${result.stderr}\n${result.stdout}`);
}

test('prints usage and required deployment metadata in help', () => {
  const result = run({}, ['--help']);
  assert.equal(result.status, 0, result.stderr);
  assert.match(result.stdout, /CLOUDMEET_API_ARCHIVE/);
  assert.match(result.stdout, /CLOUDMEET_API_HOST/);
  assert.match(result.stdout, /CLOUDMEET_API_INSTALL_DIR/);
  assert.match(result.stdout, /CLOUDMEET_API_SERVICE/);
});

test('rejects missing archive and target metadata', () => {
  const target = {
    CLOUDMEET_API_HOST: 'api.example.test',
    CLOUDMEET_API_SSH_USER: 'deploy',
    CLOUDMEET_API_INSTALL_DIR: '/opt/cloudmeet-api',
    CLOUDMEET_API_SERVICE: 'cloudmeet-api.service',
  };
  const missing = run({ ...target, CLOUDMEET_API_ARCHIVE: 'missing.tar.gz' });
  assert.notEqual(missing.status, 0);
  assert.match(missing.stderr, /not found/i);

  const directory = require('node:fs').mkdtempSync(path.join(os.tmpdir(), 'api-deploy-test-'));
  const archive = path.join(directory, 'cloudmeet-api-1.2.3.tar.gz');
  createArchive(directory, archive);
  try {
    const noTarget = run({ CLOUDMEET_API_ARCHIVE: archive });
    assert.notEqual(noTarget.status, 0);
    assert.match(noTarget.stderr, /CLOUDMEET_API_HOST/);
  } finally {
    require('node:fs').rmSync(directory, { recursive: true, force: true });
  }
});

test('validates the release archive name and prints a preflight target summary', () => {
  const directory = require('node:fs').mkdtempSync(path.join(os.tmpdir(), 'api-deploy-test-'));
  const archive = path.join(directory, 'cloudmeet-api-1.2.3.tar.gz');
  createArchive(directory, archive);
  const env = {
    CLOUDMEET_API_ARCHIVE: archive,
    CLOUDMEET_API_HOST: 'api.example.test',
    CLOUDMEET_API_SSH_USER: 'deploy',
    CLOUDMEET_API_INSTALL_DIR: '/opt/cloudmeet-api',
    CLOUDMEET_API_SERVICE: 'cloudmeet-api.service',
  };
  try {
    const result = run(env);
    assert.equal(result.status, 0, result.stderr);
    assert.match(result.stdout, /version:\s*1\.2\.3/);
    assert.match(result.stdout, /api\.example\.test/);
    assert.match(result.stdout, /\/opt\/cloudmeet-api/);
    assert.match(result.stdout, /cloudmeet-api\.service/);
    assert.match(result.stdout, /ssh-mcp-server/);

    const invalidArchive = path.join(directory, 'cloudmeet-api-bad.tar.gz');
    createArchive(directory, invalidArchive);
    const invalid = run({ ...env, CLOUDMEET_API_ARCHIVE: invalidArchive });
    assert.notEqual(invalid.status, 0);
    assert.match(invalid.stderr, /archive name/i);
  } finally {
    require('node:fs').rmSync(directory, { recursive: true, force: true });
  }
});

test('rejects a corrupt archive or one without exactly one JAR', () => {
  const directory = require('node:fs').mkdtempSync(path.join(os.tmpdir(), 'api-deploy-test-'));
  const archive = path.join(directory, 'cloudmeet-api-1.2.3.tar.gz');
  const env = {
    CLOUDMEET_API_ARCHIVE: archive,
    CLOUDMEET_API_HOST: 'api.example.test',
    CLOUDMEET_API_SSH_USER: 'deploy',
    CLOUDMEET_API_INSTALL_DIR: '/opt/cloudmeet-api',
    CLOUDMEET_API_SERVICE: 'cloudmeet-api.service',
  };
  try {
    require('node:fs').writeFileSync(archive, 'not a gzip archive');
    const corrupt = run(env);
    assert.notEqual(corrupt.status, 0);

    const empty = path.join(directory, 'empty.tar.gz');
    createArchive(directory, empty);
    const noJar = path.join(directory, 'cloudmeet-api-1.2.4.tar.gz');
    const source = path.join(directory, 'README.txt');
    require('node:fs').writeFileSync(source, 'not a jar');
    const packed = spawnSync(process.platform === 'win32' ? 'tar.exe' : 'tar', ['-czf', noJar, '-C', directory, 'README.txt'], { encoding: 'utf8' });
    assert.equal(packed.status, 0, packed.stderr);
    const wrongContents = run({ ...env, CLOUDMEET_API_ARCHIVE: noJar });
    assert.notEqual(wrongContents.status, 0);
  } finally {
    require('node:fs').rmSync(directory, { recursive: true, force: true });
  }
});

test('does not invoke ssh, scp, systemctl or remote execution', async () => {
  const source = await fs.readFile(script, 'utf8');
  assert.doesNotMatch(source, /(?:^|\s)(?:ssh|scp|systemctl)(?:\s|$)/m);
  assert.doesNotMatch(source, /remote execution/i);
});
