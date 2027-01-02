import path from 'node:path';
import { fileURLToPath } from 'node:url';

const rootDir = path.dirname(fileURLToPath(import.meta.url));
const python = process.platform === 'win32' ? 'python' : 'python3';
const baseURL = 'http://127.0.0.1:4173';
const siteDirectory = path.resolve(rootDir, process.env.GEOSWEEP_SITE_DIR || 'site');

export default {
  testDir: './tests/e2e',
  workers: 2,
  fullyParallel: true,
  timeout: 60000,
  outputDir: 'verification-reports/playwright-results',
  snapshotPathTemplate: (process.env.GEOSWEEP_SNAPSHOT_DIR || '{testDir}/__screenshots__') +
    '/{testFilePath}/{arg}{ext}',
  reporter: [
    ['list'],
    ['./tests/e2e/review-gallery.mjs'],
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
    // Chromium opens a burst of connections for the app's ES module graph.
    command: `${python} -c "import http.server as h; h.ThreadingHTTPServer.request_queue_size = 128; h.test(HandlerClass=h.SimpleHTTPRequestHandler, port=4173, bind='127.0.0.1')"`,
    cwd: siteDirectory,
    url: baseURL,
    reuseExistingServer: false,
    stdout: 'ignore',
    stderr: 'ignore'
  }
};
