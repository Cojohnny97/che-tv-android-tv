// The end of an episode: it is shown completely, and then the next one of the same show follows.
const { chromium } = require('playwright'), fs = require('fs');
const assets = (process.argv[2] || __dirname + '/../../app/src/main/assets') + '/';
const scripts = ['layout.js', 'pictures.js', 'quality.js', 'previews.js', 'player.js', 'episodes.js', 'nav.js'].map(f => fs.readFileSync(assets + f, 'utf8')).join('\n');
let bad = 0;
const check = (name, ok, x) => { if (!ok) bad++; console.log((ok ? 'ok   ' : 'FAIL ') + name + (x === undefined ? '' : '  ' + JSON.stringify(x))); };

(async () => {
  const browser = await chromium.launch({ args: ['--autoplay-policy=no-user-gesture-required'] });
  const open = async path => {
    const page = await browser.newPage({ viewport: { width: 1280, height: 720 } });
    page.on('pageerror', e => check('no page error', false, e.message));
    page.sent = [];
    await page.exposeBinding('__send', (source, m) => { const json = JSON.parse(m); if (!json.note) page.sent.push(json); });
    await page.route('**/pictures.m3u8', r => r.fulfill({ body: '#EXTM3U\n#EXT-X-I-FRAME-STREAM-INF:BANDWIDTH=9,URI="i.m3u8"\n' }));
    await page.addInitScript('window.cheTv={postMessage(m){window.__send(m)}};' + scripts);
    await page.goto('http://127.0.0.1:8099' + path);
    // Like the site: when an episode is over, its page looks whether another show has to follow.
    await page.evaluate(() => { window.heard = []; addEventListener('message', e => e.data.event && heard.push(e.data.event)); });
    await page.waitForTimeout(1300);
    return page;
  };
  const player = page => page.frames().find(f => /\/player\//.test(f.url()));
  const fullscreen = async page => {
    await page.evaluate(() => window.__cheNav('on'));
    const r = await page.evaluate(() => window.__cheNav('player'));
    await page.waitForTimeout(100);
    await page.mouse.click(r.tap.x * 1280, r.tap.y * 720);
    await page.waitForTimeout(500);
  };
  /** The site's countdown, as its player builds it: the button starts the next episode, the cross in it does not. */
  const countdown = async page => {
    await player(page).evaluate(() => {
      window.done = [];
      c.insertAdjacentHTML('beforeend', '<div id=next class="index-module__wrapper--qmxKJ"><button class="CountdownProgress-module__btn--J8iSp">'
        + '<span class="CountdownProgress-module__fill--Oqwc5"></span><span class="CountdownProgress-module__closeBtn--zPBZ5"><svg width=14 height=14></svg></span>'
        + '<span class="CountdownProgress-module__textLight--cdiXA">Следующая серия</span></button></div>');
      const next = document.getElementById('next');
      next.querySelector('button').onclick = () => { done.push('next episode'); next.remove(); };
      next.querySelector('[class*=closeBtn]').onclick = e => { e.stopPropagation(); done.push('watch to the end'); next.remove(); };
    });
    await page.waitForTimeout(1200);
    return player(page).evaluate(() => done.join());
  };
  const say = async (page, event) => { await player(page).evaluate(event => parent.postMessage({ event }, '*'), event); await page.waitForTimeout(150); };
  /** The player goes on to another episode. The page then changes its address, like the site. */
  const announce = async (page, id) => {
    await player(page).evaluate(id => parent.postMessage({ event: 'new_track', payload: { trackDescription: { trackId: id, canonicalUrl: 'http://127.0.0.1:8099/show/vlad/' + id } } }, '*'), id);
    await page.waitForTimeout(150);
    await page.evaluate(id => history.pushState({}, '', '/show/vlad/' + id), id);
  };
  const heard = page => page.evaluate(() => heard.splice(0).join());

  await Promise.all([async () => {
    const page = await open('/show/vlad');
    check('on the page the countdown is visible: not touched', await countdown(page) === '');
    await player(page).evaluate(() => document.getElementById('next').remove());
    await fullscreen(page);
    check('full screen', await page.evaluate(() => !!document.fullscreenElement));
    const once = await countdown(page), paused = await player(page).evaluate(() => v.paused);
    check('full screen hides the countdown: the episode is shown to its end', once === 'watch to the end' && !paused, [once, paused]);
    await player(page).evaluate(() => window.cheTv.onmessage({ data: 'siteui:on' }));
    check('the site\'s own player shows the countdown: not touched', await countdown(page) === '');
  }, async () => {
    const page = await open('/show/vlad');
    await say(page, 'ended');
    check('the page\'s own episode is over: the page knows', await heard(page) === 'ended');
  }, async () => {
    const page = await open('/show/vlad#chetv=843/3040032');
    await say(page, 'started'); await say(page, 'ended');
    const first = await heard(page);
    check('another episode is over: the page does not take it for its newest one', first === 'started', first);
    await announce(page, 3040037); await say(page, 'ended');
    const then = await heard(page);
    check('after the next episode the page is right again', then === 'new_track,ended', then);
  }, async () => {
    const page = await open('/show/vlad#chetv=843/3040032'), last = () => page.sent.filter(m => m.s).pop();
    const name = id => page.evaluate(id => window.__cheEpisode(id, ''), id);
    check('before: the episode from the list', last().id === '843/3040032', last().id);
    await announce(page, 3040037);
    await player(page).evaluate(() => { v.pause(); });
    await page.waitForTimeout(200);
    check('announced, but the old video is still there: its position stays with it', last().id === '843/3040032' && last().d > 1, last());
    const from = page.sent.length;
    await player(page).evaluate(() => { v.src = '/raw.webm?next'; return v.play(); });
    await page.waitForTimeout(600);
    const after = page.sent.slice(from).filter(m => m.s);
    check('the new video is saved under its own number', after.length > 0 && after.every(m => m.id === '843/3040037'), after.map(m => m.id + ' ' + m.s));
    const now = await name('843/3040037');
    check('with its own name and picture', now && now.episode === '64 выпуск ∙ 4 сезон' && now.image.endsWith('/3040037.jpg'), now);
    check('the old one is no longer in the player', await name('843/3040032') === null);
    await player(page).evaluate(() => fetch('/pictures.m3u8').then(r => r.text()));
    await page.waitForTimeout(200);
    const pictures = page.sent.filter(m => m.previews).pop();
    check('the pictures for skipping belong to the new one', pictures && pictures.id === '843/3040037', pictures);
    await page.evaluate(() => { const f = document.querySelector('iframe'); f.src = f.src; });
    await page.waitForTimeout(1300);
    check('the old one chosen again: its own number', last().id === '843/3040032' && !!await name('843/3040032'), last().id);
  }].map(t => t().catch(e => check('test ran', false, e.message))));
  await browser.close();
  console.log(bad ? bad + ' FAILED' : 'all passed');
})();
