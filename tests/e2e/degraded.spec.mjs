import { test, expect, visit } from './support.mjs';

test('status page handles offline/blocked external probes without uncaught errors', async ({ page, baseURL }) => {
  const origin = new URL(baseURL).origin;
  let blockedExternal = 0;

  await page.route('**/*', (route) => {
    const reqUrl = new URL(route.request().url());
    if (reqUrl.origin === origin) {
      return route.continue();
    }
    blockedExternal += 1;
    return route.abort('failed');
  });

  const { pageErrors } = await visit(page, '/status.html', 'dark', {
    allowExternalConsoleErrors: true
  });

  const runBtn = page.locator('#run-status-btn');
  await expect(runBtn).toBeVisible();
  await runBtn.click();

  await expect(runBtn).toBeEnabled({ timeout: 15000 });
  await expect(runBtn).toHaveText(/Re-Run Endpoint Check/i);
  await expect(page.locator('#status-live-region')).toContainText(/Completed upstream feed reachability check/i);
  expect(blockedExternal).toBeGreaterThan(0);
  expect(pageErrors).toEqual([]);
});

test('index page handles aborted external requests without uncaught errors', async ({ page, baseURL }) => {
  const origin = new URL(baseURL).origin;

  await page.route('**/*', (route) => {
    const reqUrl = new URL(route.request().url());
    if (reqUrl.origin === origin) {
      return route.continue();
    }
    return route.abort('failed');
  });

  const { pageErrors } = await visit(page, '/index.html', 'dark', {
    allowExternalConsoleErrors: true
  });

  await expect(page.locator('main')).toBeVisible();
  expect(pageErrors).toEqual([]);
});
