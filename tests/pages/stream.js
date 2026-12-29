// The channel's programme: the player says that a video may not be watched here, and another
// episode is opened on the page that is already there.
const { chromium } = require('playwright'), fs = require('fs');
const folder = (process.argv[2] || __dirname + '/../../app/src/main/assets') + '/';
const scripts = ['layout.js', 'pictures.js', 'quality.js', 'player.js', 'episodes.js', 'nav.js']
  .map(f => fs.readFileSync(folder + f, 'utf8')).join('\n');
let bad = 0;
const check = (name, ok, more) => {
  if (!ok) bad++;
  console.log((ok ? 'ok   ' : 'FAIL ') + name + (more === undefined ? '' : '  ' + JSON.stringify(more)));
};
(async () => {
  const browser = await chromium.launch({ args: ['--autoplay-policy=no-user-gesture-required'] });
  const open = async (path, blocked) => {
    const page = await browser.newPage({ viewport: { width: 1280, height: 720 } });
    page.messages = [];
    page.on('pageerror', e => check('no page error', false, e.message));
    await page.exposeBinding('__send', (source, m) => page.messages.push(JSON.parse(m)));
    await page.addInitScript('window.cheTv={postMessage(m){window.__send(m)}};' + scripts);
    // What the site's player shows instead of the video, seen in Germany in December 2026.
    if (blocked) await page.route('**/player/**', r => r.fulfill({ contentType: 'text/html;charset=utf-8',
      body: '<body><div><p>Код ошибки: 102</p><p>Это видео нельзя посмотреть в твоей стране. А еще не забудь отключить VPN!</p></div>' }));
    await page.goto('http://127.0.0.1:8099' + path);
    await page.waitForTimeout(2500);
    return page;
  };
  const player = page => page.frames().map(f => f.url()).filter(u => /\/player\//.test(u)).join();
  const reports = page => page.messages.filter(m => m.blocked);

  let page = await open('/show/vlad#chetv=843/3040032', true);
  check('blocked video is reported once, with its number', reports(page).length === 1 && reports(page)[0].blocked === '843/3040032', reports(page));
  page = await open('/show/vlad#chetv=843/3040032');
  check('a video that plays is not', reports(page).length === 0 && page.messages.some(m => m.s === 'playing'));
  check('the wanted episode is open', /843\/3040032/.test(player(page)), player(page));

  await page.evaluate(() => { location.href = location.pathname + '#chetv=843/3040035'; }); // as WebView.loadUrl does
  await page.waitForTimeout(2500);
  check('another episode on the same page', /843\/3040035/.test(player(page)), player(page));
  check('and it plays', page.messages.filter(m => m.s === 'playing').pop().id === '843/3040035');
  await browser.close();
  console.log(bad ? bad + ' FAILED' : 'all passed');
})();
