import AxeBuilder from '@axe-core/playwright';
import { test, expect, coreRoutes, visit, assertNoHorizontalOverflow } from './support.mjs';

for (const route of coreRoutes) {
  for (const theme of ['dark', 'light']) {
    test(`axe ${theme} ${route}`, async ({ page, browserName }) => {
      test.skip(browserName !== 'chromium', 'Run axe-core matrix in Chromium');
      await visit(page, route, theme, { allowExternalConsoleErrors: true });
      const result = await new AxeBuilder({ page })
        .withTags(['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa', 'wcag22aa'])
        .analyze();
      const blocking = result.violations
        .filter((v) => v.impact === 'serious' || v.impact === 'critical')
        .map((v) => ({ id: v.id, impact: v.impact, nodes: v.nodes.map((n) => n.target) }));
      expect(blocking, `Blocking a11y violations on ${route} (${theme})`).toEqual([]);
    });
  }

  test(`preferences and 200% zoom reflow ${route}`, async ({ page, browserName }) => {
    test.skip(browserName !== 'chromium', 'Run forced-colors/reduced-motion check in Chromium');
    await page.emulateMedia({ forcedColors: 'active', reducedMotion: 'reduce' });
    // At 200% browser zoom, a 1280x720 display exposes a 640x360 CSS viewport.
    await page.setViewportSize({ width: 640, height: 360 });
    await visit(page, route, 'dark', { allowExternalConsoleErrors: true });
    await assertNoHorizontalOverflow(page);
    await page.keyboard.press('Tab');
    await expect(page.locator(':focus-visible')).toHaveCSS('outline-style', /solid|auto|dashed|dotted/);
    const longRunningAnimations = await page.evaluate(() =>
      document.getAnimations().filter((anim) => {
        const timing = anim.effect?.getComputedTiming?.();
        return anim.playState === 'running' && typeof timing?.duration === 'number' && timing.duration > 20;
      }).length
    );
    expect(longRunningAnimations).toBe(0);
  });
}
