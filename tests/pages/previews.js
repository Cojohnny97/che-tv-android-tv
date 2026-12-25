// The player's list of versions names a list of single pictures: the app has to be told where it is.
const { chromium } = require('playwright'), fs = require('fs');
const folder = (process.argv[2] || __dirname + '/../../app/src/main/assets') + '/';
const scripts = ['quality.js', 'previews.js'].map(name => fs.readFileSync(folder + name, 'utf8')).join('\n');
const site = 'http://127.0.0.1:8099';
const list = `#EXTM3U
#EXT-X-STREAM-INF:PROGRAM-ID=1,BANDWIDTH=3951000,RESOLUTION=1920x1080
index-f4-v1-a1.m3u8
#EXT-X-STREAM-INF:PROGRAM-ID=1,BANDWIDTH=816000,RESOLUTION=640x360
index-f1-v1-a1.m3u8

#EXT-X-I-FRAME-STREAM-INF:BANDWIDTH=519428,RESOLUTION=1920x1080,CODECS="avc1.640029",URI="iframes-f4-v1-a1.m3u8",VIDEO-RANGE=SDR
#EXT-X-I-FRAME-STREAM-INF:BANDWIDTH=129726,RESOLUTION=640x360,CODECS="avc1.4d4020",URI="iframes-f1-v1-a1.m3u8",VIDEO-RANGE=SDR
`;
let bad = 0;
const check = (name, ok, seen) => { if (!ok) bad++; console.log((ok ? 'ok   ' : 'FAIL ') + name + '  ' + JSON.stringify(seen)); };

(async () => {
  const browser = await chromium.launch({ args: ['--autoplay-policy=no-user-gesture-required'] });
  const told = async (path, text, load) => {
    const page = await browser.newPage(), messages = [];
    page.on('pageerror', e => check('no page error', false, e.message));
    await page.exposeBinding('__send', (source, m) => { const json = JSON.parse(m); if (json.previews) messages.push(json); });
    await page.addInitScript('window.cheTv={postMessage(m){window.__send(m)}};' + scripts);
    await page.route('**/vod/**', route => route.fulfill({ contentType: 'application/vnd.apple.mpegurl', body: text }));
    await page.goto(site + path);
    const seen = await page.evaluate(load);
    await page.waitForTimeout(200);
    await page.close();
    return { messages, seen };
  };
  const xhr = () => new Promise(done => {
    const r = new XMLHttpRequest();
    r.open('GET', '/vod/TOKEN/master.m3u8');
    r.onload = () => done(r.responseText);
    r.send();
  });
  const get = () => fetch('/vod/TOKEN/master.m3u8').then(r => r.text());
  const right = r => r.messages.length === 1 && r.messages[0].id === '843/3040032'
    && r.messages[0].previews === site + '/vod/TOKEN/iframes-f1-v1-a1.m3u8';

  for (const [name, load] of [['XMLHttpRequest', xhr], ['fetch', get]]) {
    let r = await told('/player/843/3040032', list, load);
    check(name + ': the smallest pictures, with their full address', right(r), r.messages);
    check(name + ': the player still gets its list', r.seen.includes('index-f4-v1-a1.m3u8') && r.seen.includes('RESOLUTION=80x45'), r.seen.length);
    r = await told('/player/843/3040032', list.split('\n').filter(l => !/I-FRAME/.test(l)).join('\n'), load);
    check(name + ': a list without pictures', r.messages.length === 0, r.messages);
    r = await told('/hls.html', list, load);
    check(name + ': only in the player', r.messages.length === 0, r.messages);
  }
  await browser.close();
  console.log(bad ? bad + ' FAILED' : 'all passed');
})();
