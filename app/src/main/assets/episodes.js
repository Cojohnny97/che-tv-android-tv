// Runs in the main page. Finds out which episode is playing, for the list of watched videos, and
// opens a certain episode: a show has one page, and its episodes are loaded into the player there.
(function () {
  if (window.top !== window) return;
  var PLAYER = /\/player\/(\d+\/\d+)/;

  function idOf(frame) { var m = PLAYER.exec(frame.src || ''); return m ? m[1] : null; }

  // The app adds the episode to the address: https://chetv.ru/show/name#chetv=843/3040032
  var wanted = /[#&]chetv=(\d+\/\d+)/.exec(location.hash), exchanged = false;
  if (wanted) {
    history.replaceState(history.state, '', location.pathname + location.search);
    var waiting = new MutationObserver(function () {
      var frame = document.querySelector('iframe[src*="/player/"]');
      if (!frame) return;
      waiting.disconnect();
      if (idOf(frame) === wanted[1]) return;
      exchanged = true; // what the page says about the episode is about another one
      frame.src = frame.src.replace(PLAYER, '/player/' + wanted[1]);
    });
    waiting.observe(document, { childList: true, subtree: true, attributes: true, attributeFilter: ['src'] });
    setTimeout(function () { waiting.disconnect(); }, 30000);
  }

  function text(selector, root) {
    var e = (root || document).querySelector(selector);
    return e ? e.textContent.replace(/\s+/g, ' ').trim() : '';
  }

  /** "63 выпуск ∙ 4 сезон" and "4 сезон. Серия 63" both give { episode: 63, season: 4 }. */
  function numbers(t) {
    var e = /(\d+)\s*(?:выпуск|серия|эпизод)/i.exec(t) || /(?:выпуск|серия|эпизод)\s*(\d+)/i.exec(t);
    var s = /(\d+)\s*сезон/i.exec(t) || /сезон\s*(\d+)/i.exec(t);
    return { episode: e && e[1], season: s && s[1] };
  }

  function picture(root) {
    if (!root) return '';
    var img = root.matches('img') ? root : root.querySelector('img');
    var address = img && (img.currentSrc || img.src || img.getAttribute('data-src'));
    if (address && !/^data:/.test(address)) return address;
    var all = [root].concat(Array.from(root.querySelectorAll('*')));
    for (var i = 0; i < all.length; i++) {
      var m = /url\(["']?([^"')]+)/.exec(getComputedStyle(all[i]).backgroundImage);
      if (m && /\/uploads\/|\.jpe?g|\.webp/i.test(m[1])) return new URL(m[1], location.href).href;
    }
    return '';
  }

  /** What the page knows about an episode, or null if its player is not on this page. */
  window.__cheEpisode = function (id, title) {
    if (!Array.from(document.querySelectorAll('iframe')).some(function (f) { return idOf(f) === id; })) return null;
    var caption = exchanged ? '' : text('[class*="episode-caption"], [class*="project__caption"]');
    var name = title || caption, n = numbers(name), cards = Array.from(document.querySelectorAll('.episode-link, .episode_card'));
    var card = cards.filter(function (c) {
      var m = numbers(text('[class*="title"]', c) || c.innerText || c.textContent);
      return n.episode && m.episode === n.episode && (!m.season || !n.season || m.season === n.season);
    })[0];
    if (!card && !n.episode && !exchanged) card = cards.filter(function (c) { return c.matches('.active, .watching'); })[0];
    var og = document.querySelector('meta[property="og:image"]');
    return {
      page: location.origin + location.pathname + location.search,
      show: text('[class*="project-title"], [class*="project__title"]') || text('.breadcrumbs__last-item'),
      episode: (card && text('[class*="title"]', card)) || name,
      image: picture(card) || picture(document.querySelector('[class*="project-poster"], [class*="project__cover"]'))
        || (og ? og.content : '')
    };
  };
})();
