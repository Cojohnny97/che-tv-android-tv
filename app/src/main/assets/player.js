// Runs in every frame of every page (also inside embedded third-party players). It reports the
// state of the <video> to the app and carries out the commands of the app's native controls.
(function () {
  if (window.__cheTvInstalled || !window.cheTv) return;
  window.__cheTvInstalled = true;
  var current = null, siteUi = false, lastSent = 0;

  // While the app shows its own controls, only the running video is visible, over the full
  // screen. "visibility" keeps the site's player working underneath, including its ads.
  var CSS = 'html.cheTv, html.cheTv body { background:#000 !important; overflow:hidden !important }'
    + 'html.cheTv body * { visibility:hidden !important; transform:none !important; filter:none !important;'
    + ' perspective:none !important; contain:none !important; will-change:auto !important }'
    + 'html.cheTv video.cheTvVideo { visibility:visible !important; position:fixed !important; left:0 !important;'
    + ' top:0 !important; width:100vw !important; height:100vh !important; max-width:none !important;'
    + ' max-height:none !important; margin:0 !important; object-fit:contain !important; background:#000 !important }'
    + 'html.cheTv video::-webkit-media-controls { display:none !important }';

  /** Which episode this player shows. The player writes both into its title bar. */
  function words(e) {
    if (!e) return '';
    var parts = Array.from(e.querySelectorAll('span')).map(function (s) { return s.textContent.trim(); }).filter(Boolean);
    return (parts.length ? parts.join(' ') : e.textContent).replace(/\s+/g, ' ').trim();
  }
  var episode = /\/player\/(\d+\/\d+)/.exec(location.pathname);

  // The player goes on to the next episode without a new address; episodes.js says which one it is. That
  // counts once the old video is gone, so that its last position is not saved for the new episode.
  var following = '';
  window.addEventListener('message', function (e) {
    if (episode && e.source === window.parent && e.data && e.data.cheTv === 'episode') following = e.data.id;
  });
  function follow() {
    if (following) episode[1] = following;
    following = '';
  }

  function report(state) {
    if (!current) return;
    var v = current, live = v.duration === Infinity, b = v.buffered;
    lastSent = Date.now();
    try {
      window.cheTv.postMessage(JSON.stringify({
        s: state || (v.ended ? 'ended' : v.paused ? 'paused' : v.readyState < 3 ? 'buffering' : 'playing'),
        t: v.currentTime, d: isFinite(v.duration) ? v.duration : 0, live: live, r: v.playbackRate,
        b: b.length ? b.end(b.length - 1) : 0, muted: v.muted,
        id: episode ? episode[1] : '',
        show: words(document.querySelector('[class*="titlebox"] [class*="title-container"]')),
        title: words(document.querySelector('[class*="titlebox"] [class*="description"]'))
      }));
    } catch (e) {}
  }

  function applyLayout() {
    var on = !!document.fullscreenElement && !siteUi && !!current;
    if (on && !document.getElementById('cheTvCss')) {
      var style = document.createElement('style');
      style.id = 'cheTvCss';
      style.textContent = CSS;
      document.documentElement.appendChild(style);
    }
    document.documentElement.classList.toggle('cheTv', on);
    document.querySelectorAll('video').forEach(function (v) { v.classList.toggle('cheTvVideo', v === current); });
  }

  // Browsers only allow fullscreen shortly after a real press in the same frame.
  function goFullscreen() {
    if (document.fullscreenElement || !document.fullscreenEnabled) return;
    if (!(navigator.userActivation && navigator.userActivation.isActive)) return;
    var p = document.documentElement.requestFullscreen();
    if (p && p.catch) p.catch(function (e) { note('no full screen: ' + e); });
  }

  function area(e) { var r = e.getBoundingClientRect(); return r.width * r.height; }

  /** The video this embedded player is about, also if it starts without sound. */
  function isMain(v) { return window.top !== window && area(v) > 0.6 * innerWidth * innerHeight; }

  function mainVideo() {
    if (current && current.isConnected) return current;
    return Array.from(document.querySelectorAll('video')).filter(isMain)[0] || null;
  }

  function started(v) {
    if (v.duration < 1) return; // players test with an empty video whether they may start by themselves
    if (v.muted && chosen) v.muted = false;
    if (v.muted && !(v === current && document.fullscreenElement) && !isMain(v)) return; // silent teaser videos
    if (v !== current) follow();
    if (v !== current) setTimeout(function () { noteLayout('video of ' + Math.round(v.duration) + ' s started'); }, 1500);
    current = v;
    applyLayout();
    report();
    goFullscreen();
  }

  function on(name, fn) {
    document.addEventListener(name, function (e) { if (e.target.tagName === 'VIDEO') fn(e.target); }, true);
  }

  // The player loads the beginning of a video before it goes to the place it was told to begin at (startAt, only
  // from player.html). If the place is known before there is anything of the video, it loads only what is there.
  // It still goes there afterwards and would load the same again, if it heard of that.
  var place = episode && +new URLSearchParams(location.search).get('startAt') || null, placed = null, insist = 0;
  // In the channel's programme the app may only know how much of the video is over on TV and not how long it is.
  // The player's playlist says that in time (ahead.js). The rest is as in Stream.java and PlayerPage.java.
  var over = episode && /^che-tv (0\.\d+)$/.exec(window.name);
  function placeOnTv() {
    var at = window.__cheLength * over[1];
    return at < 30 ? 0 : Math.floor(Math.min(at, window.__cheLength - 60) / 6) * 6;
  }
  on('loadstart', function (v) {
    if (v.readyState > 0 || !/^blob:/.test(v.currentSrc)) return; // the player tests with a tiny video first
    if (over && window.__cheLength > 0) {
      place = placeOnTv();
      insist = 3; // the player remembers where this video was left, which does not matter here
    }
    over = null;
    if (place === null) return;
    if (place) v.currentTime = place;
    placed = v;
  });
  window.addEventListener('seeking', function (e) {
    if (e.target !== placed) return;
    var there = Math.abs(placed.currentTime - place) < 1;
    if (there || insist) e.stopImmediatePropagation();
    if (!there && insist) {
      insist--;
      placed.currentTime = place;
    }
  }, true);
  on('playing', function (v) { if (v === placed) placed = place = null; }); // the next one begins at its beginning
  on('playing', started);
  on('emptied', function (v) { if (v === current) follow(); });
  on('pause', function (v) { if (Date.now() - chosen < 3000) note('paused ' + (Date.now() - chosen) + ' ms after the press'); });
  on('volumechange', function (v) { if (!v.muted && !v.paused) started(v); });
  on('timeupdate', function (v) { if (v === current && Date.now() - lastSent > 900) report(); });
  ['pause', 'waiting', 'seeking', 'seeked', 'ended', 'durationchange', 'ratechange'].forEach(function (n) {
    on(n, function (v) { if (v === current) report((n === 'waiting' || n === 'seeking') && !v.paused ? 'buffering' : null); });
  });
  document.addEventListener('fullscreenchange', function () {
    if (!document.fullscreenElement) siteUi = false;
    applyLayout();
  });

  // A press on a video that is already running, but not full screen yet, enlarges it instead of
  // pausing it. Presses on the player's small buttons still reach the player.
  // When the app itself presses the player, nav.js announces it. Then the video is meant and not
  // the button that happens to be in the middle, also while the video is still loading.
  // An early press comes before there is anything of the video and only means full screen.
  var enlarge = false, announced = 0, chosen = 0, early = false;
  window.addEventListener('message', function (e) {
    if (!e.data || e.data.cheTv !== 'enlarge') return;
    e.stopImmediatePropagation();
    announced = Date.now();
    early = !!e.data.early;
    window.cheTv.postMessage(JSON.stringify({ ready: true }));
  }, true);

  /** Plays the chosen video as soon as it can, and undoes a pause that comes with the press. */
  function keepRunning() {
    var v = mainVideo(), since = Date.now() - chosen;
    if (!v || !chosen || since > 20000) return;
    var other = Array.from(document.querySelectorAll('video')).some(function (o) { return o !== v && !o.paused; });
    if (v.paused && v.duration >= 1 && !v.ended && !other) { var p = v.play(); if (p && p.catch) p.catch(function () {}); }
    else if (since > 1500 && !v.paused && v.duration >= 1) return;
    setTimeout(keepRunning, 250);
  }

  ['pointerdown', 'pointerup', 'touchstart', 'touchend', 'mousedown', 'mouseup', 'click'].forEach(function (n) {
    // "window" comes before everything the site has registered.
    window.addEventListener(n, function (e) {
      if (n === 'pointerdown') {
        enlarge = false;
        var main = mainVideo(), possible = main && !document.fullscreenElement && document.fullscreenEnabled;
        var meant = Date.now() - announced < 5000;
        if (innerWidth >= 300 && (main || meant)) {
          note('press' + (meant ? ' from the app' : '') + ' on ' + e.target.tagName + ', video ' + (!main ? 'none' : (main === current ? '' : 'not started, ')
            + (main.paused ? 'paused' : 'running') + (main.muted ? ', muted' : '') + ', ready ' + main.readyState + ', ' + main.duration + ' s'));
        }
        if (meant && (possible || early)) { // an early one never reaches the player
          enlarge = true;
        } else if (possible && !main.paused && e.target.getBoundingClientRect) {
          var v = main.getBoundingClientRect(), t = e.target.getBoundingClientRect();
          enlarge = e.clientX >= v.left && e.clientX <= v.right && e.clientY >= v.top && e.clientY <= v.bottom
            && t.width * t.height > 0.5 * v.width * v.height;
        }
      }
      if (!enlarge) return;
      e.stopImmediatePropagation();
      if (n === 'click') {
        e.preventDefault();
        enlarge = false;
        announced = 0;
        if (early) { goFullscreen(); return; }
        chosen = Date.now();
        var video = mainVideo();
        if (!video) return;
        video.muted = false;
        if (video.duration >= 1 && !video.paused) started(video); else goFullscreen();
        keepRunning();
      }
    }, true);
  });

  // Looks for the "skip ad" button the site shows after a few seconds. It can be in another frame
  // than the video, so every frame looks for itself.
  var offered = '';
  function findSkip() {
    var found = null;
    document.querySelectorAll('button, a, div, span, [role=button]').forEach(function (e) {
      if (found && !found.contains(e)) return;
      var name = (e.className && e.className.baseVal === undefined ? e.className : '') + ' ' + e.id;
      var text = e.childElementCount < 4 ? (e.textContent || '').trim() : '';
      if (!(text.length < 40 && /^(пропустить|skip)/i.test(text)) && !/(^|[-_ ])skip([-_ ]|$)|skip-?(ad|button|btn)/i.test(name)) return;
      if (/через|\bin\b|\d/i.test(text)) return; // still counting down
      var r = e.getBoundingClientRect();
      if (r.width < 8 || r.height < 8 || r.width > innerWidth * 0.6 || r.bottom < 0 || r.top > innerHeight) return;
      var s = getComputedStyle(e);
      if (s.display === 'none' || s.opacity === '0' || s.pointerEvents === 'none') return;
      if (s.visibility === 'hidden' && !document.documentElement.classList.contains('cheTv')) return;
      found = e;
    });
    return found;
  }
  setInterval(function () {
    if (innerWidth < 300 || (window.top === window && !document.fullscreenElement)) { if (!offered) return; }
    var e = findSkip(), r = e && e.getBoundingClientRect();
    var now = r ? ((r.left + r.width / 2) / innerWidth).toFixed(3) + ' ' + ((r.top + r.height / 2) / innerHeight).toFixed(3) : '';
    if (now === offered) return;
    offered = now;
    var at = now.split(' ');
    window.cheTv.postMessage(JSON.stringify(r ? { skip: true, x: +at[0], y: +at[1] } : { skip: false }));
    if (r) note('skip button: ' + e.outerHTML.slice(0, 400));
  }, 500);

  // The site starts the next episode before this one is over, in some shows almost two minutes. It counts
  // down five seconds before that, but full screen hides everything except the video, so nobody could stop
  // it. The cross in the countdown means: play this one to its end, and only then the next.
  setInterval(function () {
    if (!document.documentElement.classList.contains('cheTv')) return;
    var cross = document.querySelector('[class*="CountdownProgress"][class*="closeBtn"]');
    if (!cross) return;
    cross.click();
    note('the next episode waits for the end of this one');
  }, 500);

  // For some videos the owner of the rights has excluded other countries. The player then says "Код ошибки: 102
  // ... Это видео нельзя посмотреть в твоей стране" instead of starting.
  if (episode) var asking = setInterval(function () {
    if (current) return clearInterval(asking);
    if (!document.body || !/Код ошибки:?\s*102|в (?:твоей|вашей) стране/i.test(document.body.innerText)) return;
    clearInterval(asking);
    window.cheTv.postMessage(JSON.stringify({ blocked: episode[1] }));
  }, 700);

  function note(text) { try { window.cheTv.postMessage(JSON.stringify({ note: text })); } catch (e) {} }

  // For the report: how the page around the video is built, without scripts, styles and addresses' parameters.
  function outline(root) {
    var out = [];
    (function walk(e, depth) {
      if (out.length > 400 || depth > 40 || /^(SCRIPT|STYLE|LINK|META|NOSCRIPT|PATH|SVG)$/i.test(e.tagName)) return;
      var r = e.getBoundingClientRect(), c = typeof e.className === 'string' ? e.className : '';
      var text = e.childElementCount ? '' : (e.textContent || '').trim().slice(0, 40);
      out.push(' '.repeat(depth) + e.tagName.toLowerCase() + (e.id ? '#' + e.id : '') + (c ? '.' + c.trim().replace(/\s+/g, '.') : '')
        + ' [' + [r.left, r.top, r.width, r.height].map(Math.round) + ']'
        + (e.src ? ' src=' + String(e.src).split(/[?#]/)[0].slice(0, 200) : '') + (text ? ' "' + text + '"' : ''));
      for (var i = 0; i < e.children.length; i++) walk(e.children[i], depth + 1);
    })(root, 0);
    return out.join('\n');
  }
  var outlined = 0;
  function noteLayout(why) {
    if (outlined++ < 6) note(why + ' ' + innerWidth + 'x' + innerHeight + ' ' + location.host + location.pathname + '\n' + outline(document.body));
  }
  window.addEventListener('load', function () { if (innerWidth >= 300) setTimeout(function () { noteLayout('page loaded'); }, 3000); });

  window.cheTv.onmessage = function (e) {
    var v = current, m = String(e.data).split(':'), n = Number(m[1]);
    if (!v) return;
    if (m[0] === 'pause') chosen = 0; // meant this time
    if (m[0] === 'play') { var p = v.play(); if (p && p.catch) p.catch(function () { report(); }); }
    else if (m[0] === 'pause') v.pause();
    else if (m[0] === 'seek') v.currentTime = Math.max(0, v.duration ? Math.min(n, v.duration - 0.5) : n);
    else if (m[0] === 'rate') v.playbackRate = n;
    else if (m[0] === 'siteui') { siteUi = m[1] === 'on'; applyLayout(); }
  };
})();
