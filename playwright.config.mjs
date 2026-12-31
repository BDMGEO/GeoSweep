import path from 'node:path';
import { fileURLToPath } from 'node:url';

const rootDir = path.dirname(fileURLToPath(import.meta.url));
const python = process.platform === 'win32' ? 'python' : 'python3';
const baseURL = 'http://127.0.0.1:4173';

export default {
  testDir: './tests/e2e',
  workers: 2,
  timeout: 60000,
  outputDir: 'verification-reports/playwright-results',
  reporter: [
    ['list'],
    ['html', { outputFolder: 'verification-reports/playwright-report', open: 'never' }]
  ],
  use: {
    baseURL,
    trace: 'retain-on-failure',
    serviceWorkers: 'block'
  },
  projects: ['chromium', 'firefox', 'webkit'].map((browserName) => ({
    name: browserName,
    use: { browserName }
  })),
  webServer: {
    command: `${python} -m http.server 4173 --directory site --bind 127.0.0.1`,
    cwd: rootDir,
    url: baseURL,
    reuseExistingServer: !process.env.CI,
    stdout: 'ignore',
    stderr: 'ignore'
  }
};
