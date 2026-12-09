// Renders the wheel's toys to transparent PNGs for the app's resources.
const { chromium } = require('playwright');
const path = require('path');
const out = process.argv[2];
const toys = ['heart', 'plane', 'ring', 'blocks', 'bucket', 'stop', 'chest', 'tv', 'crayon', 'starPlush',
  'teddy', 'duck', 'rattle', 'balloon', 'moon', 'cloud', 'envelope', 'clock', 'calendar', 'abacus', 'house', 'pinwheel', 'bell', 'bubble'];
(async () => {
  const b = await chromium.launch();
  const p = await b.newPage({ viewport: { width: 200, height: 200 }, deviceScaleFactor: 1.5 });
  await p.goto('file://' + path.join(__dirname, 'hub.html'));
  await p.evaluate(() => document.fonts.ready);
  for (const t of toys) {
    await p.evaluate((t) => {
      document.body.innerHTML = `<div id="t" style="position:fixed;left:20px;top:20px;width:160px;height:160px">${TOYS[t]()}</div>`;
      document.body.style.background = 'transparent';
      document.querySelector('#t svg').style.cssText = 'width:100%;height:100%;display:block';
    }, t);
    await p.waitForTimeout(50);
    const name = 'toy_' + t.replace(/[A-Z]/g, m => '_' + m.toLowerCase()) + '.png';
    await p.screenshot({ path: path.join(out, name), omitBackground: true, clip: { x: 0, y: 0, width: 200, height: 200 } });
    console.log(name);
  }
  await b.close();
})();
