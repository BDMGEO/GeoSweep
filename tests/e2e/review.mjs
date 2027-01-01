import { execFile } from 'node:child_process';
import { mkdir, mkdtemp, rm } from 'node:fs/promises';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { promisify } from 'node:util';

const exec = promisify(execFile);
const root = fileURLToPath(new URL('../../', import.meta.url));
const reports = path.join(root, 'verification-reports');
const node = process.execPath;
const python = process.platform === 'win32' ? 'python' : 'python3';
const base = process.argv[2] ?? 'origin/main';
const playwright = ['tests/e2e/node_modules/@playwright/test/cli.js', 'test',
  '--config', 'playwright.config.mjs'];

async function run(label, program, args, env = {}) {
  const start = Date.now();
  const result = await exec(program, args, {
    cwd: root, env: { ...process.env, ...env }, maxBuffer: 16 * 1024 * 1024
  });
  console.log(`${label} passed in ${((Date.now() - start) / 1000).toFixed(1)}s`);
  return result.stdout.trim();
}

async function browserReview() {
  const sha = await run('Resolve base', 'git', ['rev-parse', '--verify', '--end-of-options', base + '^{commit}']);
  console.log('Reference commit', sha);
  const temp = await mkdtemp(path.join(reports, 'base-'));
  try {
    const archive = path.join(temp, 'site.tar');
    await run('Export base', 'git', ['archive', '--format=tar', '--output', archive, sha, 'site']);
    await run('Extract base', 'tar', ['-xf', archive, '-C', temp]);
    const snapshotDir = path.join(temp, 'snapshots');
    await run('Record reference', node, [...playwright, 'visual.spec.mjs', '--project', 'chromium',
      '--update-snapshots=all', '--reporter=list'], {
      GEOSWEEP_SITE_DIR: path.join(temp, 'site'), GEOSWEEP_SNAPSHOT_DIR: snapshotDir
    });
    await run('Chromium review', node, [...playwright, '--project', 'chromium',
      '--update-snapshots=none'], {
      GEOSWEEP_SITE_DIR: path.join(root, 'site'), GEOSWEEP_SNAPSHOT_DIR: snapshotDir
    });
  } finally {
    if (path.dirname(temp) === reports && path.basename(temp).startsWith('base-')) {
      await rm(temp, { recursive: true, force: true });
    }
  }
}

await mkdir(reports, { recursive: true });
const results = await Promise.allSettled([
  browserReview(),
  run('Site and policy', python, ['tools/run_checks.py']),
  run('Web behavior and consumer contracts', node, ['--test', '--test-concurrency=2',
    'tools/tests/webapp/*.test.mjs', 'contracts/consumer.test.mjs'])
]);
for (const result of results) {
  if (result.status === 'rejected') {
    console.error(result.reason.stdout ?? '', result.reason.message);
    process.exitCode = 1;
  }
}
if (results[0].status === 'fulfilled') console.log('Open', path.join(reports, 'review.html'));
