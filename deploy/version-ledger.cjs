const fs = require('node:fs/promises');
const path = require('node:path');
const { randomUUID } = require('node:crypto');

const MAX = Number.MAX_SAFE_INTEGER;

function parseVersion(version) {
  if (typeof version !== 'string' || !/^(0|[1-9]\d*)\.(0|[1-9]\d*)\.(0|[1-9]\d*)$/.test(version)) {
    throw new RangeError(`Invalid numeric version: ${version}`);
  }
  const parts = version.split('.').map(Number);
  if (parts.some(part => !Number.isSafeInteger(part))) {
    throw new RangeError('Version components must be safe non-negative integers');
  }
  return parts;
}

function nextVersion(version) {
  const [major, minor, patch] = parseVersion(version);
  if (patch < MAX) return `${major}.${minor}.${patch + 1}`;
  if (minor < MAX) return `${major}.${minor + 1}.0`;
  if (major < MAX) return `${major + 1}.0.0`;
  throw new RangeError('Version has reached the maximum supported value');
}

function validateLedger(ledger) {
  if (!ledger || ledger.schemaVersion !== 1) {
    throw new Error('Unsupported or missing version ledger schemaVersion');
  }
  parseVersion(ledger.version);
}

async function withLedgerLock(ledgerPath, operation) {
  const lockPath = `${ledgerPath}.lock`;
  let lock;
  while (!lock) {
    try {
      lock = await fs.open(lockPath, 'wx');
    } catch (error) {
      if (error.code !== 'EEXIST') throw error;
      try {
        const age = Date.now() - (await fs.stat(lockPath)).mtimeMs;
        if (age > 5 * 60 * 1000) {
          await fs.rm(lockPath, { force: true });
          continue;
        }
      } catch (statError) {
        if (statError.code === 'ENOENT') continue;
        throw statError;
      }
      await new Promise(resolve => setTimeout(resolve, 10));
    }
  }
  try {
    return await operation();
  } finally {
    await lock.close();
    await fs.rm(lockPath, { force: true });
  }
}

async function allocateNextVersion({ ledgerPath, runId = 'local', now = new Date().toISOString() }) {
  if (!ledgerPath || typeof runId !== 'string' || !runId || typeof now !== 'string'
      || !Number.isFinite(Date.parse(now))) {
    throw new TypeError('ledgerPath, runId, and a valid ISO timestamp are required');
  }
  return withLedgerLock(ledgerPath, async () => {
    const source = await fs.readFile(ledgerPath, 'utf8');
    const ledger = JSON.parse(source);
    validateLedger(ledger);
    const version = nextVersion(ledger.version);
    const updated = {
      ...ledger,
      version,
      lastAllocation: { runId, allocatedAt: now },
    };
    const temporary = `${ledgerPath}.${process.pid}.${randomUUID()}.tmp`;
    try {
      await fs.writeFile(temporary, `${JSON.stringify(updated, null, 2)}\n`, { flag: 'wx' });
      await fs.rename(temporary, ledgerPath);
    } catch (error) {
      await fs.rm(temporary, { force: true }).catch(() => {});
      throw error;
    }
    return { version, ledger: updated };
  });
}

async function main(args) {
  const options = Object.fromEntries(args.map(arg => {
    const match = arg.match(/^--([^=]+)=(.*)$/);
    if (!match) throw new Error(`Expected --name=value argument: ${arg}`);
    return [match[1], match[2]];
  }));
  if (!options.ledger || !options['run-id'] || !options.output) {
    throw new Error('Usage: node deploy/version-ledger.cjs --ledger=PATH --run-id=ID --output=PATH');
  }
  const result = await allocateNextVersion({
    ledgerPath: options.ledger,
    runId: options['run-id'],
  });
  await fs.mkdir(path.dirname(path.resolve(options.output)), { recursive: true });
  await fs.writeFile(options.output, `${JSON.stringify(result, null, 2)}\n`);
  console.log(JSON.stringify(result));
}

if (require.main === module) {
  main(process.argv.slice(2)).catch(error => {
    console.error(error.message);
    process.exitCode = 1;
  });
}

module.exports = { allocateNextVersion, nextVersion, parseVersion };
