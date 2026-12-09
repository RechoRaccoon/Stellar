// Renders each mockup page to previews/<name>.png at 2x.
const { chromium } = require('playwright');
const path = require('path');
(async () => {
  const browser = await chromium.launch();
  const page = await browser.newPage({ viewport: { width: 412, height: 915 }, deviceScaleFactor: 2 });
  for (const name of (process.argv[2] ? process.argv.slice(2) : ['hub', 'profile', 'post'])) {
    await page.goto('file://' + path.join(__dirname, name + '.html'));
    await page.evaluate(() => document.fonts.ready);
    await page.waitForTimeout(300);
    await page.screenshot({ path: path.join(__dirname, 'previews', name + '.png') });
    console.log('rendered', name);
  }
  await browser.close();
})();
