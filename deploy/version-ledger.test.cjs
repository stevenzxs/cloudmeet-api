const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs/promises');
const os = require('node:os');
const path = require('node:path');
const { allocateNextVersion, nextVersion, parseVersion } = require('./version-ledger.cjs');

async function withLedger(version = '0.0.0', run) {
  const directory = await fs.mkdtemp(path.join(os.tmpdir(), 'cloudmeet-api-version-'));
  const ledgerPath = path.join(directory, 'version-ledger.json');
  await fs.writeFile(ledgerPath, JSON.stringify({ schemaVersion: 1, version }));
  try {
    return await run(ledgerPath);
  } finally {
    await fs.rm(directory, { recursive: true, force: true });
  }
}

test('allocates 0.0.1 from the initial ledger', async () => {
  await withLedger('0.0.0', async ledgerPath => {
    const result = await allocateNextVersion({ ledgerPath });
    assert.equal(result.version, '0.0.1');
    assert.equal(JSON.parse(await fs.readFile(ledgerPath, 'utf8')).version, '0.0.1');
  });
});

test('increments patch and carries into minor and major components', () => {
  assert.equal(nextVersion('0.0.9'), '0.0.10');
  assert.equal(nextVersion('0.1.9007199254740991'), '0.2.0');
  assert.equal(nextVersion('0.9007199254740991.9007199254740991'), '1.0.0');
  assert.throws(() => nextVersion('9007199254740991.9007199254740991.9007199254740991'), /maximum/i);
});

test('rejects malformed and unsafe version components', () => {
  for (const value of ['1.2', '01.2.3', '-1.2.3', '1.2.3-beta', '9007199254740992.0.0']) {
    assert.throws(() => parseVersion(value), RangeError);
  }
});

test('rejects unsupported or malformed ledgers without changing them', async () => {
  const directory = await fs.mkdtemp(path.join(os.tmpdir(), 'cloudmeet-api-version-'));
  const ledgerPath = path.join(directory, 'version-ledger.json');
  try {
    await fs.writeFile(ledgerPath, '{bad json');
    await assert.rejects(allocateNextVersion({ ledgerPath }));
    assert.equal(await fs.readFile(ledgerPath, 'utf8'), '{bad json');
    await fs.writeFile(ledgerPath, JSON.stringify({ schemaVersion: 2, version: '0.0.0' }));
    await assert.rejects(allocateNextVersion({ ledgerPath }), /schemaVersion/);
    await fs.writeFile(ledgerPath, JSON.stringify({ schemaVersion: 1, version: 'bad' }));
    await assert.rejects(allocateNextVersion({ ledgerPath }), /version/i);
  } finally {
    await fs.rm(directory, { recursive: true, force: true });
  }
});

test('serializes concurrent allocations without duplicate versions', async () => {
  await withLedger('0.0.0', async ledgerPath => {
    const results = await Promise.all(Array.from({ length: 12 }, () => allocateNextVersion({ ledgerPath })));
    assert.equal(new Set(results.map(result => result.version)).size, 12);
    assert.equal(JSON.parse(await fs.readFile(ledgerPath, 'utf8')).version, '0.0.12');
  });
});
