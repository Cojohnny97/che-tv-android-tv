// Before the first piece of a video the player needs three lists, one after the other: what there is of the video
// (/playlist/), its versions (master.m3u8) and the pieces of a version. It asks for the versions only after some other
// answers, and each new server costs time. Here the next list is loaded as soon as it is known where it is, and the
// player gets that one when it asks. If it asks for anything else, nothing is different.
(function () {
  if (window.__cheTvAhead || location.pathname.indexOf('/player/') !== 0) return;
  window.__cheTvAhead = true;
  var original = window.fetch, SERVERS = ['https://anubis.ctc.ru', 'https://horus.ctc.ru'];
  var known = '', answer = null;

  function connect() {
    SERVERS.splice(0).forEach(function (server) {
      var link = document.createElement('link');
      link.rel = 'preconnect';
      link.crossOrigin = '';
      link.href = server;
      document.head.appendChild(link);
    });
  }

  function loadVersions(playlist) {
    window.__cheLength = playlist.playlist.items[0].duration; // for player.js
    var stream = playlist.playlist.items[0].streams.filter(function (s) { return s.protocol === 'HLS' && !s.drm_type; })[0];
    if (!stream) return;
    known = stream.url;
    answer = original(known).then(function (response) {
      if (!response.ok) throw new Error();
      response.clone().text().then(function (text) { loadPieces(text, response.url); }).catch(function () {});
      return response;
    });
    answer.catch(function () {}); // then the player asks by itself
  }

  /** Into the WebView's cache, where the player finds it. */
  function loadPieces(versions, address) {
    var best = 0, list = '', line = /#EXT-X-STREAM-INF:(?:.*[:,])?BANDWIDTH=(\d+).*\r?\n([^#\s]+)/g;
    for (var found; (found = line.exec(versions)); ) if (+found[1] > best) { best = +found[1]; list = found[2]; }
    if (list) original(new URL(list, address).href).catch(function () {});
  }

  window.fetch = function (request) {
    var address = String(request && request.url || request), self = this, all = arguments;
    if (answer && address === known) {
      var early = answer;
      answer = null;
      return early.catch(function () { return original.apply(self, all); });
    }
    var usual = original.apply(this, arguments);
    if (/\/playlist\/\d+\/\d+$/.test(address)) {
      try { connect(); } catch (e) {}
      usual.then(function (response) { return response.clone().json(); }).then(loadVersions).catch(function () {});
    }
    return usual;
  };
})();
