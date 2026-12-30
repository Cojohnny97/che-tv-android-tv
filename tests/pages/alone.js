// The page with nothing but the player (player.html), as the app opens it for a chosen video.
const { chromium } = require('playwright'), fs = require('fs');
const assets = (process.argv[2] || __dirname + '/../../app/src/main/assets') + '/';
const scripts = ['layout.js', 'pictures.js', 'quality.js', 'previews.js', 'player.js', 'episodes.js', 'nav.js'].map(f => fs.readFileSync(assets + f, 'utf8')).join('\n');
let bad = 0;
const check = (name, ok, x) => { if (!ok) bad++; console.log((ok ? 'ok   ' : 'FAIL ') + name + (x === undefined ? '' : '  ' + JSON.stringify(x))); };
const EPISODE = 'https://chetv.ru/show/vlad/4-sezon/63-vypusk';

(async () => {
  const browser = await chromium.launch({ args: ['--autoplay-policy=no-user-gesture-required'] });
  const open = async (video, at, over) => {
    const page = await browser.newPage({ viewport: { width: 1280, height: 720 } });
    page.on('pageerror', e => check('no page error', false, e.message));
    page.sent = [];
    await page.exposeBinding('__send', (source, m) => page.sent.push(JSON.parse(m)));
    await page.addInitScript('window.cheTv={postMessage(m){window.__send(m)}};' + scripts);
    await page.route('**/che-tv-player*', r => r.fulfill({ contentType: 'text/html;charset=utf-8', body: fs.readFileSync(assets + 'player.html') }));
    await page.route('https://odysseus.ctc.ru/**', r => {
      const path = new URL(r.request().url()).pathname;
      r.fulfill({ path: __dirname + '/web' + (path.startsWith('/player/') ? '/sitepl.html' : path) });
    });
    await page.goto('http://127.0.0.1:8099/che-tv-player?' + new URLSearchParams({ video, page: EPISODE, ...(at === undefined ? {} : { at }), ...(over === undefined ? {} : { over }) }));
    await page.waitForTimeout(1300);
    return page;
  };
  const player = page => page.frames().find(f => /\/player\//.test(f.url()));
  const say = async (page, event, payload) => {
    await player(page).evaluate(m => parent.postMessage(m, '*'), { event, payload });
    await page.waitForTimeout(200);
  };
  const said = (page, key) => page.sent.filter(m => key in m);

  await Promise.all([async () => {
    const page = await open('843/3040032', 754);
    check('the wanted video begins where it was left', player(page).url() === 'https://odysseus.ctc.ru/player/843/3040032?autoplay=1&startAt=754', player(page).url());
    const box = await page.evaluate(() => { const r = document.querySelector('iframe').getBoundingClientRect(); return [r.left, r.top, r.width - innerWidth, r.height - innerHeight].map(Math.round).join(); });
    check('the player fills the screen', box === '0,0,0,0', box);
    check('and plays', said(page, 's').some(m => m.s === 'playing' && m.id === '843/3040032'));
    const tap = (await page.evaluate(() => window.__cheNav('player'))).tap;
    await page.waitForTimeout(100);
    await page.mouse.click(tap.x * 1280, tap.y * 720);
    await page.waitForTimeout(500);
    check('one press leads to full screen', await page.evaluate(() => !!document.fullscreenElement) && !(await player(page).evaluate(() => v.paused)));

    const answer = await player(page).evaluate(() => new Promise(ok => {
      const asked = Date.now();
      addEventListener('message', e => { if (e.data.event === 'setPageLocation') ok([e.data.location, Date.now() - asked]); });
      parent.postMessage({ event: 'getPageLocation' }, '*');
    }));
    check('the player does not have to wait for the address of its page', answer[0] === EPISODE && answer[1] < 500, answer);

    const name = await page.evaluate(() => window.__cheEpisode('843/3040032', '4 сезон. 63 выпуск'));
    check('what is playing', name && name.page === EPISODE && name.episode === '4 сезон. 63 выпуск' && name.image === '', name);
    await say(page, 'inited', { tracks: { next: { trackId: 3040037, caption: '64 выпуск', canonicalUrl: 'https://chetv.ru/show/vlad/4-sezon/64-vypusk' } } });
    await say(page, 'ended');
    check('something follows: not over', said(page, 'over').length === 0);
    await page.waitForTimeout(500);
    await say(page, 'new_track', { trackDescription: { trackId: 3040037, canonicalUrl: 'https://chetv.ru/show/vlad/4-sezon/64-vypusk' } });
    const next = await page.evaluate(() => window.__cheEpisode('843/3040037', '4 сезон. 64 выпуск'));
    check('what follows has its own page', next && next.page === 'https://chetv.ru/show/vlad/4-sezon/64-vypusk', next);
    await say(page, 'inited', { tracks: { previous: { trackId: 3040032 }, next: null } });
    await say(page, 'ended');
    check('nothing follows: the app is told', said(page, 'over').length === 1);
    await page.waitForTimeout(3200);
    check('the player went on by itself', said(page, 'next').length === 0);
  }, async () => {
    const page = await open('843/3040032', undefined, '0.4200');
    // Where the video is sent to until it plays, if the player itself wants to go somewhere else first.
    const begins = (page, length, own) => player(page).evaluate(async ([length, own]) => {
      const sent = [], heard = [], wait = ms => new Promise(ok => setTimeout(ok, ms));
      window.__cheLength = length;
      v.pause();
      let at = 0;
      Object.defineProperty(v, 'currentTime', { configurable: true, get: () => at, set(to) { sent.push(at = to); setTimeout(() => v.dispatchEvent(new Event('seeking'))); } });
      v.onseeking = () => heard.push(at);
      v.src = URL.createObjectURL(await (await fetch('/raw.webm')).blob());
      await wait(400);
      if (own) v.currentTime = own;
      await wait(100);
      v.dispatchEvent(new Event('playing'));
      const seen = JSON.stringify([sent, heard, at]);
      v.currentTime = 5; // somebody jumps
      await wait(50);
      return seen + (heard.pop() === 5 ? '' : ' and hears of no jump');
    }, [length, own]);
    check('the address says nothing of it', !/0\.42/.test(player(page).url()), player(page).url());
    let seen = await begins(page, 2665);
    check('as far as it is on TV', seen === '[[1116],[],1116]', seen);
    seen = await begins(page, 2665);
    check('only the first one', seen === '[[],[],0]', seen);
    seen = await begins(await open('843/3040032', undefined, '0.4200'), 2665, 685);
    check('not where the player has left it', seen === '[[1116,685,1116],[],1116]', seen);
    seen = await begins(await open('843/3040032', undefined, '0.0050'), 2665, 685);
    check('from the beginning', seen === '[[685,0],[],0]', seen);
    seen = await begins(await open('843/3040032', undefined, '0.9900'), 2665);
    check('no further than a minute before the end', seen === '[[2604],[],2604]', seen);
    seen = await begins(await open('843/3040032', undefined, '0.4200'), undefined, 685);
    check('without the length it is up to the player', seen === '[[685],[685],685]', seen);
  }, async () => {
    const page = await open('843/3038397');
    await say(page, 'inited', { tracks: { next: { trackId: 3038402, caption: '57 выпуск', canonicalUrl: '/show/vlad/4-sezon/57-vypusk' } } });
    await say(page, 'ended');
    await say(page, 'play');
    await page.waitForTimeout(3200);
    check('the end once more: nothing yet', said(page, 'next').length === 0);
    await say(page, 'ended');
    await page.waitForTimeout(2300);
    check('the player gets some time to go on', said(page, 'next').length === 0);
    await page.waitForTimeout(900);
    const next = said(page, 'next');
    check('it does not: the app is told what follows', next.length === 1 && next[0].next === '843/3038402' && next[0].name === '57 выпуск' && /\/show\/vlad\/4-sezon\/57-vypusk$/.test(next[0].page), next);
  }, async () => {
    const page = await open('843/3040032');
    check('without a place the player decides', player(page).url() === 'https://odysseus.ctc.ru/player/843/3040032?autoplay=1', player(page).url());
    await say(page, 'inited', { tracks: null });
    await say(page, 'error', { code: 105, type: 'TECHNICAL_ERROR', track_id: 3040032 });
    check('another error is only noted', said(page, 'blocked').length === 0 && said(page, 'note').some(m => /105/.test(m.note)));
    await say(page, 'error', { code: 102, type: 'GEOBLOCK_ERROR', track_id: 3040040 });
    check('a video that is not shown here, also a following one', JSON.stringify(said(page, 'blocked')) === '[{"blocked":"843/3040040"}]', said(page, 'blocked'));
    await page.evaluate(() => postMessage({ event: 'ended' }, '*'));
    await page.waitForTimeout(200);
    check('only the player is believed', said(page, 'over').length === 0);
  }, async () => {
    const page = await open('843/3040032', 2);
    await say(page, 'inited-player');
    check('the app hears that the player is there', said(page, 'player').length === 1);
    // Before there is anything of the video: like the site's player, which gets its videos piece by piece.
    await player(page).evaluate(() => { v.pause(); v.removeAttribute('src'); v.load(); window.pressed = 0; c.onclick = () => pressed++; });
    const press = async command => {
      const tap = (await page.evaluate(c => window.__cheNav(c), command)).tap;
      await page.waitForTimeout(100);
      await page.mouse.click(tap.x * 1280, tap.y * 720);
      await page.waitForTimeout(400);
    };
    await press('early');
    check('full screen while the video is still loading', await page.evaluate(() => !!document.fullscreenElement) && await player(page).evaluate(() => v.paused && !pressed));
    await press('early');
    check('a second press does nothing', await page.evaluate(() => !!document.fullscreenElement) && await player(page).evaluate(() => !pressed));
    const seen = await player(page).evaluate(async () => {
      const heard = [];
      ['loadedmetadata', 'seeking', 'seeked', 'playing'].forEach(n => v.addEventListener(n, () => heard.push(n + ' ' + v.currentTime.toFixed(0))));
      const file = await (await fetch('/raw.webm')).blob(), wait = ms => new Promise(ok => setTimeout(ok, ms));
      v.src = URL.createObjectURL(file);
      v.addEventListener('loadedmetadata', () => { v.currentTime = 2; v.play(); }, { once: true }); // as the site's player does
      await wait(900);
      const first = heard.splice(0).join();
      v.currentTime = 1; await wait(300);
      const jump = heard.splice(0).join();
      v.src = URL.createObjectURL(file); v.play(); await wait(500);
      return [first, jump, heard.join()];
    });
    check('begins at its place at once, and the player hears of no jump', /^loadedmetadata 2,/.test(seen[0]) && /playing 2/.test(seen[0]) && !/seeking/.test(seen[0]), seen);
    check('every other jump is heard', /seeking 1/.test(seen[1]), seen[1]);
    check('the next video begins at its beginning', /^loadedmetadata 0/.test(seen[2]), seen[2]);
  }, async () => {
    const page = await open('../../x');
    check('nothing but a video is opened', await page.evaluate(() => document.querySelectorAll('iframe').length) === 0);
  }].map(t => t().catch(e => check('test ran', false, e.message))));
  await browser.close();
  console.log(bad ? bad + ' FAILED' : 'all passed');
})();
