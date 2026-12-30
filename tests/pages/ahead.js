// The lists of a video are loaded before the player asks for them, and it gets the ones loaded early.
const { chromium } = require('playwright'), fs = require('fs');
const folder = __dirname + '/../../app/src/main/assets/';
const scripts = ['quality.js', 'previews.js', 'ahead.js'].map(name => fs.readFileSync(folder + name, 'utf8')).join('\n');
const site = 'http://127.0.0.1:8099';
const versions = `#EXTM3U
#EXT-X-STREAM-INF:PROGRAM-ID=1,BANDWIDTH=816000,RESOLUTION=640x360
index-f1.m3u8
#EXT-X-STREAM-INF:PROGRAM-ID=1,BANDWIDTH=3951000,RESOLUTION=1920x1080
index-f4.m3u8

#EXT-X-I-FRAME-STREAM-INF:BANDWIDTH=9519428,RESOLUTION=1920x1080,URI="iframes-f4.m3u8"
`;
const playlist = (...streams) => ({ playlist: { items: [{ streams, duration: 2665 }] } });
const hls = { protocol: 'HLS', drm_type: null, url: site + '/vod/A/master.m3u8?s=1' }, dash = { protocol: 'DASH', drm_type: null, url: site + '/vod/A/manifest.mpd' };
let bad = 0;
const check = (name, ok, seen) => { if (!ok) bad++; console.log((ok ? 'ok   ' : 'FAIL ') + name + '  ' + (JSON.stringify(seen) || '')); };

(async () => {
  const browser = await chromium.launch();
  // What the player does: the playlist, something else, and then the list of versions.
  const start = async (list, answers = [], path = '/player/843/3040032') => {
    const page = await browser.newPage(), asked = [];
    page.on('pageerror', e => /play\(\) failed/.test(e.message) || check('no page error', false, e.message));
    await page.addInitScript('window.cheTv={postMessage(){}};' + scripts);
    await page.route('**/playlist/**', r => r.fulfill({ status: list ? 200 : 400, json: list || [{ code: 104 }] }));
    await page.route('**/vod/A/**', r => {
      const name = /A\/([^?]+)/.exec(r.request().url())[1], status = name === 'master.m3u8' && answers.shift() || 200;
      asked.push(name);
      return r.fulfill({ status, headers: { 'cache-control': 'max-age=604800' }, contentType: 'application/vnd.apple.mpegurl', body: name === 'master.m3u8' ? versions + '# answer ' + asked.length : '#EXTM3U' });
    });
    await page.goto(site + path);
    const code = await page.evaluate(() => fetch('/playlist/843/3040032', { method: 'GET', headers: { 'X-Iframe': 'true' } }).then(r => r.json().then(j => r.status)));
    await page.waitForTimeout(500);
    const before = asked.slice(), length = await page.evaluate(() => window.__cheLength);
    const get = () => page.evaluate(url => fetch(url, { method: 'GET', headers: {} }).then(async r => ({ status: r.status, url: r.url, text: await r.text() })), hls.url);
    const first = await get(), after = asked.slice(), second = await get();
    await page.close();
    return { code, length, before, first, after, second, all: asked };
  };

  let r = await start(playlist(dash, hls));
  check('versions and the pieces of the best one are asked for at once', r.code === 200 && r.before.join() === 'master.m3u8,index-f4.m3u8', r.before);
  check('how long the video is', r.length === 2665, r.length);
  check('the player gets the list that is there, with its address', r.after.length === 2 && r.first.text.includes('# answer 1') && r.first.url === hls.url, r.after);
  check('and it is changed for the best quality', /640x360|80x45/.exec(r.first.text)[0] === '80x45' && r.first.text.includes('1920x1080'), r.first.text.length);
  check('the next time it is asked for as usual', r.second.text.includes('# answer 3'), r.all);
  r = await start(playlist(hls), [500]);
  check('if that fails the player asks by itself', r.before.join() === 'master.m3u8' && r.first.status === 200 && r.first.text.includes('# answer 2'), r.after);
  r = await start(playlist(dash, { ...hls, drm_type: 'fairplay' }));
  check('nothing is asked for if there is no such list', !r.before.length && r.first.status === 200, r.before);
  r = await start(null);
  check('an error stays an error', r.code === 400 && !r.before.length && r.first.status === 200, r.before);
  r = await start(playlist(hls), [], '/hls.html');
  check('only in the player', !r.before.length, r.before);
  await browser.close();
  console.log(bad ? bad + ' FAILED' : 'all passed');
})();
