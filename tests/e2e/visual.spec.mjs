import { test, expect } from './support.mjs';
import { existsSync } from 'node:fs';

const now = new Date('2026-12-28T18:03:00Z');
const transparentTile = Buffer.from(
  'iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII=', 'base64'
);

test.use({
  timezoneId: 'UTC', locale: 'en-US', deviceScaleFactor: 1, reducedMotion: 'reduce',
  launchOptions: { args: ['--use-angle=swiftshader', '--enable-unsafe-swiftshader',
    '--font-render-hinting=none', '--disable-lcd-text'] }
});

async function dover(page, baseURL, mode, stale) {
  await page.clock.install({ time: now });
  // Let the four-tile-per-second queue advance until the first frame is displayed.
  const headers = { 'access-control-allow-origin': '*' };
  await page.context().route('**/*', route => {
    const url = new URL(route.request().url());
    if (url.origin === baseURL) {
      if (route.request().method() === 'HEAD') {
        return route.fulfill({ headers: { date: now.toUTCString() }, body: '' });
      }
      return route.continue();
    }
    if (url.hostname === 'tiles.openfreemap.org' && url.pathname.startsWith('/styles/')) {
      return route.fulfill({ headers, json: { version: 8, sources: {}, layers: [
        { id: 'fixture', type: 'background', paint: { 'background-color': '#17212b' } }
      ] } });
    }
    if (url.hostname === 'iem.weather.im' && url.pathname.endsWith('/n0q_0.json')) {
      return route.fulfill({ headers, json: { meta: { site: 'USCOMP', product: 'N0Q',
        valid: stale ? '2026-12-28T17:50:00Z' : '2026-12-28T18:00:00Z' } } });
    }
    if (['mesonet.agron.iastate.edu', 'iem.weather.im'].includes(url.hostname) &&
        url.pathname.endsWith('.png')) {
      return route.fulfill({ headers, contentType: 'image/png', body: transparentTile });
    }
    return route.abort('blockedbyclient');
  });
  await page.goto('/app/?lat=39.0707&lon=-75.5602&zoom=8&mode=' + mode);
  await expect(page.locator('#main-content')).toHaveAttribute('data-mode', mode);
  await expect(page.locator('#status')).toHaveAttribute('data-state', stale ? 'stale' : 'live',
    { timeout: 30000 });
  await expect(page.locator('.status-copy')).toHaveText(stale ? /^STALE -13m/ : /^LIVE /);
  await page.clock.setFixedTime(now);
  await page.evaluate(() => document.fonts.ready);
  expect(await page.context().cookies()).toEqual([]);
}

async function compare(page, info, key) {
  const name = key + '.png';
  const expected = info.snapshotPath(name);
  if (existsSync(expected) && info.config.updateSnapshots === 'none') {
    await info.attach('baseline', { path: expected, contentType: 'image/png' });
  }
  await info.attach('preview', {
    body: await page.screenshot({ animations: 'disabled' }), contentType: 'image/png'
  });
  const tree = await page.locator('#main-content').ariaSnapshot({ boxes: true });
  expect.soft(tree).toMatchSnapshot(key + '.aria.txt');
  await expect(page).toHaveScreenshot(name, {
    animations: 'disabled', scale: 'css', threshold: 0, maxDiffPixels: 0
  });
}

for (const [mode, width, height, stale] of [
  ['full', 1440, 900, false], ['full', 390, 844, true],
  ['car', 960, 540, false], ['widget', 390, 844, false]
]) {
  test(`Dover ${mode} ${width}x${height}`, async ({ page, baseURL, browserName }, info) => {
    test.skip(browserName !== 'chromium', 'Pinned Chromium renderer');
    await page.setViewportSize({ width, height });
    await dover(page, baseURL, mode, stale);
    expect(await page.locator('#map').boundingBox()).toEqual({ x: 0, y: 0, width, height });
    const selectors = ['#status', ...(mode === 'full' ?
      ['.zoom-control', '.map-tools', '#playback'] : ['#simple-bar'])];
    const boxes = [];
    for (const selector of selectors) {
      const element = page.locator(selector);
      await expect(element).toBeVisible();
      const box = await element.boundingBox();
      expect(box.x, selector).toBeGreaterThanOrEqual(0);
      expect(box.y, selector).toBeGreaterThanOrEqual(0);
      expect(box.x + box.width, selector).toBeLessThanOrEqual(width);
      expect(box.y + box.height, selector).toBeLessThanOrEqual(height);
      for (const other of boxes) {
        expect(box.x >= other.x + other.width || other.x >= box.x + box.width ||
          box.y >= other.y + other.height || other.y >= box.y + box.height,
          selector + ' overlaps ' + other.selector).toBe(true);
      }
      boxes.push({ selector, ...box });
    }
    const panel = boxes.at(-1);
    expect(panel.y).toBeGreaterThan(height / 2);
    await info.attach('HUD bounds', { body: JSON.stringify(boxes), contentType: 'application/json' });
    if (mode === 'full') {
      const [status, zoom, tools] = boxes;
      expect(Math.abs(status.x + status.width / 2 - width / 2)).toBeLessThanOrEqual(1);
      expect(zoom.y).toBe(tools.y);
      expect(zoom.x).toBe(width - tools.x - tools.width);
    }
    await compare(page, info, mode + '-' + width);
  });
}

for (const sheet of ['layer', 'settings']) {
  test('Dover mobile ' + sheet + ' sheet', async ({ page, baseURL, browserName }, info) => {
    test.skip(browserName !== 'chromium', 'Pinned Chromium renderer');
    await page.setViewportSize({ width: 390, height: 844 });
    await dover(page, baseURL, 'full', false);
    if (sheet === 'settings') {
      await page.locator('#settings').click();
      await page.locator('#open-settings').click();
    } else {
      await page.locator('#layers').click();
    }
    const dialog = page.locator('#' + sheet + '-sheet');
    await expect(dialog).toBeVisible();
    const done = dialog.getByRole('button', { name: 'Done', exact: true });
    await expect(done).toBeInViewport({ ratio: 1 });
    expect(await dialog.evaluate(el => el.scrollWidth - el.clientWidth)).toBeLessThanOrEqual(1);
    await compare(page, info, sheet + '-390');
    await done.click();
    await expect(dialog).toBeHidden();
    await expect(page.locator('#playback')).toBeInViewport({ ratio: 1 });
  });
}
