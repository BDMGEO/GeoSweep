import {
  test,
  expect,
  coreRoutes,
  desktopViewport,
  mobileViewport,
  visit,
  assertNoHorizontalOverflow
} from './support.mjs';

for (const route of coreRoutes) {
  test(`desktop smoke ${route}`, async ({ page }) => {
    await page.setViewportSize(desktopViewport);
    const { consoleErrors, pageErrors } = await visit(page, route, 'dark', {
      allowExternalConsoleErrors: true
    });
    await expect(page.locator('main')).toHaveCount(1);
    await expect(page.locator('h1')).toHaveCount(1);
    await expect(page.locator('h1')).toBeVisible();
    await assertNoHorizontalOverflow(page);
    expect(pageErrors, `Uncaught pageerrors on ${route}`).toEqual([]);
    expect(consoleErrors, `Console errors on ${route}`).toEqual([]);
  });

  test(`mobile smoke ${route}`, async ({ page }) => {
    await page.setViewportSize(mobileViewport);
    const { consoleErrors, pageErrors } = await visit(page, route, 'dark', {
      allowExternalConsoleErrors: true
    });
    await expect(page.locator('main')).toHaveCount(1);
    await expect(page.locator('h1')).toHaveCount(1);
    await expect(page.locator('h1')).toBeVisible();
    await assertNoHorizontalOverflow(page);
    expect(pageErrors, `Uncaught pageerrors on mobile ${route}`).toEqual([]);
    expect(consoleErrors, `Console errors on mobile ${route}`).toEqual([]);
  });
}
