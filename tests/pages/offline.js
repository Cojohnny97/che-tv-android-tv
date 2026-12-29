// The page the app shows if the site cannot be opened, in both languages.
const { chromium } = require('playwright'), path = require('path');
const file = path.resolve(process.argv[2] || __dirname + '/../../app/src/main/assets', 'offline.html');
let bad = 0;
const check = (name, ok, x) => { if (!ok) bad++; console.log((ok ? 'ok   ' : 'FAIL ') + name + '  ' + JSON.stringify(x)); };
(async () => {
  const browser = await chromium.launch(), page = await browser.newPage();
  const open = async language => {
    await page.goto('file://' + file + '?url=' + encodeURIComponent('https://chetv.ru/show/x') + '&err=TEST' + language);
    return page.evaluate(() => document.body.innerText.replace(/\s*\n\s*/g, '|'));
  };
  const russian = await open('&lang=ru'), german = await open('&lang=de');
  check('Russian', russian === 'Сайт не открывается|Проверьте интернет и попробуйте ещё раз|Повторить|TEST', russian);
  check('Russian without a language', await open('') === russian, await open(''));
  check('German, no Russian left', /^Die Website .*\|Noch einmal\|TEST$/.test(german) && !/[а-я]/i.test(german), german);
  await open('&lang=de');
  const link = await page.evaluate(() => document.getElementById('r').href);
  check('the button leads to the page', link === 'https://chetv.ru/show/x', link);
  await browser.close();
  console.log(bad ? bad + ' FAILED' : 'all passed');
})();
