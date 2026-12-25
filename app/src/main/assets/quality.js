// The player gets a list of quality versions of a video. It chooses by the speed of the line, but
// never more than fits its size on the page, so that it stays at 720p although there is 1080p.
// Here all versions but the best are listed as very small: the size then no longer matters, and
// the player takes the best version for which the line is fast enough.
(function () {
  if (window.__cheTvQuality) return;
  window.__cheTvQuality = true;
  var noted = {}, DONE = '# che-tv';

  function best(text) {
    var lines = text.split(/\r?\n/), versions = [];
    lines.forEach(function (line, i) {
      if (line.indexOf('#EXT-X-STREAM-INF') !== 0) return;
      var next = i + 1;
      while (next < lines.length && (!lines[next] || lines[next][0] === '#')) next++;
      var rate = /[:,]BANDWIDTH=(\d+)/.exec(line), size = /RESOLUTION=(\d+x\d+)/.exec(line);
      versions.push({ from: i, to: next, rate: rate ? +rate[1] : 0, size: size ? size[1] : '?' });
    });
    var ranked = versions.slice().sort(function (a, b) { return b.rate - a.rate; });
    var list = ranked.map(function (v) { return v.size + ' ' + Math.round(v.rate / 1000) + ' kbit/s'; }).join(', ');
    if (list && !noted[list]) {
      noted[list] = true;
      try { window.cheTv.postMessage(JSON.stringify({ note: 'qualities: ' + list })); } catch (e) {}
    }
    versions.forEach(function (v) {
      if (v === ranked[0]) return;
      lines[v.from] = lines[v.from].replace(/RESOLUTION=(\d+)x(\d+)/, function (all, w, h) {
        return 'RESOLUTION=' + Math.round(w / 8) + 'x' + Math.round(h / 8);
      });
    });
    return lines.join('\n') + '\n' + DONE + '\n';
  }

  function isList(text) {
    return typeof text === 'string' && text.slice(0, 20).indexOf('#EXTM3U') >= 0 && text.indexOf('#EXT-X-STREAM-INF') > 0
      && text.indexOf(DONE) < 0;
  }

  ['response', 'responseText'].forEach(function (name) {
    var original = Object.getOwnPropertyDescriptor(XMLHttpRequest.prototype, name);
    Object.defineProperty(XMLHttpRequest.prototype, name, {
      configurable: true, enumerable: true,
      get: function () {
        var value = original.get.call(this);
        return this.readyState === 4 && isList(value) ? best(value) : value;
      }
    });
  });

  var originalFetch = window.fetch;
  window.fetch = function (request) {
    var address = String(request && request.url || request), answer = originalFetch.apply(this, arguments);
    if (!/\.m3u8/i.test(address)) return answer;
    return answer.then(function (response) {
      if (!response.ok) return response;
      return response.clone().text().then(function (text) {
        if (!isList(text)) return response;
        var changed = new Response(best(text), { status: response.status, headers: response.headers });
        Object.defineProperty(changed, 'url', { value: response.url });
        return changed;
      });
    });
  };

  // For the report: the size of the picture that is really being shown.
  document.addEventListener('resize', function (e) {
    var v = e.target;
    if (v.tagName !== 'VIDEO' || !v.videoWidth || v.duration < 1) return;
    try { window.cheTv.postMessage(JSON.stringify({ note: 'picture is ' + v.videoWidth + 'x' + v.videoHeight })); } catch (x) {}
  }, true);
})();
