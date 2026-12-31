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
    command: 'python -m http.server 4173 --directory site --bind 127.0.0.1',
    url: baseURL,
    reuseExistingServer: !process.env.CI,
    stdout: 'ignore',
    stderr: 'ignore'
  }
};
