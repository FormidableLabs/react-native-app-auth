// Compares the files `npm pack` would publish with test-fixtures/package-files.json.
// `npm pack` runs `prepare` first, so lib/ and plugin/build/ are rebuilt from source before they are listed.
// Usage: node scripts/check-pack.mjs [--update]
import { execFileSync } from 'node:child_process';
import { readFileSync, writeFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const root = join(dirname(fileURLToPath(import.meta.url)), '..');
const snapshotPath = join(root, 'test-fixtures/package-files.json');

// Never publishable, whatever the snapshot says.
const forbidden = [
  /(^|\/)__(tests|fixtures|mocks)__\//,
  /\.(spec|test)\.[jt]sx?$/,
  /^type-tests\//,
  /^scripts\//,
  /^(android|ios)\/build\//,
  /\.tsbuildinfo$/,
];

const output = execFileSync('npm', ['pack', '--dry-run', '--json', '--loglevel=silent'], {
  cwd: root,
  encoding: 'utf8',
  stdio: ['ignore', 'pipe', 'inherit'],
});

// npm prints the prepare script's own output (bob's log) before the JSON report, whatever the
// log level, so read the report from the last line that opens a top-level array, and check its
// shape before trusting it.
const readReport = text => {
  const start = text.lastIndexOf('\n[') + 1;
  const parsed = JSON.parse(text.slice(start));
  if (!Array.isArray(parsed) || parsed.length !== 1 || !Array.isArray(parsed[0]?.files)) {
    throw new Error('Unexpected npm pack --json output');
  }
  return parsed[0];
};
const files = readReport(output).files.map(file => file.path).sort();

if (process.argv.includes('--update')) {
  const snapshot = {
    description:
      'Every file `npm pack` publishes, sorted. Checked by `yarn check:pack`; update it with `yarn check:pack --update` and review the diff.',
    files,
  };
  writeFileSync(snapshotPath, `${JSON.stringify(snapshot, null, 2)}\n`);
  console.log(`Wrote ${files.length} files to test-fixtures/package-files.json`);
  process.exit(0);
}

const expected = JSON.parse(readFileSync(snapshotPath, 'utf8')).files;
const unexpected = files.filter(file => !expected.includes(file));
const missing = expected.filter(file => !files.includes(file));
const banned = files.filter(file => forbidden.some(pattern => pattern.test(file)));

for (const [label, list] of [
  ['Not in the snapshot', unexpected],
  ['Missing from the package', missing],
  ['Must never be published', banned],
]) {
  if (list.length) {
    console.error(`${label}:\n${list.map(file => `  ${file}`).join('\n')}`);
  }
}

if (unexpected.length || missing.length || banned.length) {
  process.exit(1);
}
console.log(`npm pack: ${files.length} files, matching test-fixtures/package-files.json`);
