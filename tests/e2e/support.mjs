import { test, expect } from '@playwright/test';

export { test, expect };

export const coreRoutes = [
  '/index.html',
  '/features.html',
  '/catalog.html',
  '/compare.html',
  '/docs/index.html',
  '/status.html',
  '/support.html'
];

export const desktopViewport = { width: 1280, height: 720 };
export const mobileViewport = { width: 390, height: 844 };

function normalizeTheme(theme) {
  if (theme === 'light' || theme === 'day') return 'day';
  return 'night';
}

export async function visit(page, route, theme = 'dark', { allowExternalConsoleErrors = false } = {}) {
  // Keep localhost traffic out of analytics while preserving explicit page-level failure routes.
  await page.context().route('https://static.cloudflareinsights.com/**', request =>
    request.fulfill({ contentType: 'application/javascript', body: '', headers: {
      'access-control-allow-origin': '*'
    } }));
  const gsTheme = normalizeTheme(theme);
  const consoleErrors = [];
  const pageErrors = [];

  page.on('console', (msg) => {
    if (msg.type() === 'error') {
      const locUrl = msg.location().url || '';
      if (allowExternalConsoleErrors && locUrl && !locUrl.startsWith('http://127.0.0.1')) {
        return;
      }
      consoleErrors.push(`${msg.text()} ${locUrl}`.trim());
    }
  });
  page.on('pageerror', (err) => {
    pageErrors.push(err.message);
  });

  await page.addInitScript((value) => {
    try {
      window.localStorage.setItem('geosweep-theme', value);
    } catch {
      // Ignore storage restrictions in hardened contexts.
    }
  }, gsTheme);

  const response = await page.goto(route, { waitUntil: 'domcontentloaded' });
  expect(response, `Expected HTTP response for ${route}`).not.toBeNull();
  expect(response.status(), `Expected HTTP 200 for ${route}`).toBe(200);
  await expect(page.locator('main')).toHaveCount(1);
  await expect(page.locator('main')).toBeVisible();

  if (gsTheme === 'day') {
    await expect(page.locator('html')).toHaveAttribute('data-theme', 'day');
  } else {
    await expect(page.locator('html')).not.toHaveAttribute('data-theme', 'day');
  }

  await page.evaluate(async () => {
    if (document.fonts && document.fonts.ready) {
      await document.fonts.ready;
    }
  });

  return { consoleErrors, pageErrors };
}

export async function assertNoHorizontalOverflow(page) {
  const overflows = await page.evaluate(() =>
    [document.documentElement, document.querySelector('main')]
      .filter(Boolean)
      .map((el) => ({
        tag: el.tagName,
        delta: Math.round(el.scrollWidth - el.clientWidth)
      }))
      .filter((entry) => entry.delta > 1)
  );
  expect(overflows, `Unexpected horizontal overflow: ${JSON.stringify(overflows)}`).toEqual([]);
}
