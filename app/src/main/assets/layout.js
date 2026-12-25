// Runs in the main page before it is built. A TV reports a screen only 960 CSS pixels wide, for
// which the site leaves out part of its menu. This lays the page out like on a notebook.
(function () {
  if (window.top !== window) return;
  var WANTED = 'width=1280';

  function apply() {
    if (!document.head) return;
    var metas = document.querySelectorAll('meta[name="viewport" i]');
    if (!metas.length && document.readyState !== 'loading') {
      var meta = document.createElement('meta');
      meta.name = 'viewport';
      meta.content = WANTED;
      document.head.appendChild(meta);
    }
    metas.forEach(function (m) { if (m.getAttribute('content') !== WANTED) m.setAttribute('content', WANTED); });
  }

  // Empty frames that remain where the app has left out a banner.
  document.addEventListener('DOMContentLoaded', function () {
    var style = document.createElement('style');
    style.textContent = '[id^="adfox_" i], [id^="yandex_rtb" i], [id^="begun_" i], [class*="adfox" i],'
      + ' ins.adsbygoogle, [id^="google_ads"], [id^="div-gpt-ad"] { display:none !important }';
    document.head.appendChild(style);
  });

  var building = new MutationObserver(apply);
  building.observe(document, { childList: true, subtree: true });
  document.addEventListener('DOMContentLoaded', function () {
    building.disconnect();
    apply();
    new MutationObserver(apply).observe(document.head,
      { childList: true, subtree: true, attributes: true, attributeFilter: ['content'] });
  });
})();
