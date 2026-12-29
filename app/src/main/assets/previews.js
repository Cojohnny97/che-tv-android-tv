// Runs in the player's frame. The list of quality versions of a video also names a list of single
// pictures (every two seconds one). This tells the app where it is; the app loads some of them to
// show where a skip leads (Previews.java).
(function () {
  var episode = /\/player\/(\d+\/\d+)/.exec(location.pathname);
  if (window.__chePreviews || !window.cheTv || !episode) return;
  window.__chePreviews = true;
  // The next episode in the same player, see player.js. Its lists are only loaded after this.
  window.addEventListener('message', function (e) {
    if (e.source === window.parent && e.data && e.data.cheTv === 'episode') episode[1] = e.data.id;
  });

  function look(text, address) {
    var best = null;
    String(text).split(/\r?\n/).forEach(function (line) {
      if (line.indexOf('#EXT-X-I-FRAME-STREAM-INF') !== 0) return;
      var rate = /[:,]BANDWIDTH=(\d+)/.exec(line), uri = /[:,]URI="([^"]+)"/.exec(line);
      if (rate && uri && (!best || +rate[1] < best.rate)) best = { rate: +rate[1], uri: uri[1] };
    });
    if (best) window.cheTv.postMessage(JSON.stringify({ previews: new URL(best.uri, address).href, id: episode[1] }));
  }
  function safely(text, address) { try { look(text, address); } catch (e) {} }

  var isList = /\.m3u8/i;
  var open = XMLHttpRequest.prototype.open;
  XMLHttpRequest.prototype.open = function (method, address) {
    if (isList.test(address)) this.addEventListener('load', function () {
      if (!this.responseType || this.responseType === 'text') safely(this.responseText, this.responseURL);
    });
    return open.apply(this, arguments);
  };
  var originalFetch = window.fetch;
  window.fetch = function (request) {
    var answer = originalFetch.apply(this, arguments);
    if (isList.test(String(request && request.url || request))) answer.then(function (response) {
      if (response.ok) return response.clone().text().then(function (text) { safely(text, response.url); });
    }).catch(function () {});
    return answer;
  };
})();
