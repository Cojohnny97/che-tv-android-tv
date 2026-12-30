// Lets the arrow keys jump from object to object (cards, buttons, menu, the player) instead of
// moving a pointer. Nothing is remembered between key presses except the selected element: what
// can be selected is looked up again each time, so content the site adds later is included.
(function () {
  if (window.top !== window) return;
  var EPISODE = '.episode-link, .episode_card';
  var CLICKABLE = EPISODE + ', a[href], button, input:not([type=hidden]), select, textarea, iframe, video, summary,'
    + ' [role=button], [role=tab], [role=link], [role=option], [onclick], [tabindex]:not([tabindex="-1"])';
  var selected = null, last = null, lastInPopover = false, frame = null, active = false, shown = '';

  function box(e) { return e.getBoundingClientRect(); }

  /** The header stays on the screen while scrolling; for the arrows it is at the top of the page. */
  function pinned(e) {
    for (; e && e !== document.body; e = e.parentElement) {
      var p = getComputedStyle(e).position;
      if (p === 'fixed' || p === 'sticky') return e;
    }
    return null;
  }

  /** An open pop-over in the middle of the screen: only its own objects can be selected. */
  function popover() {
    var e = document.elementFromPoint(innerWidth / 2, innerHeight / 2), p = e && pinned(e);
    if (!p || getComputedStyle(p).position !== 'fixed') return null;
    var r = box(p);
    return r.width * r.height > 0.15 * innerWidth * innerHeight ? p : null;
  }

  function usable(e) {
    var r = box(e);
    if (r.width < 14 || r.height < 14 || e.disabled) return false;
    if (r.right < -4000 || r.left > innerWidth + 8000) return false;
    var s = getComputedStyle(e);
    if (s.visibility === 'hidden' || s.pointerEvents === 'none') return false;
    for (var p = e; p; p = p.parentElement) if (getComputedStyle(p).opacity === '0') return false;
    // Something else lies on top of it (the pinned header does not count: the page can scroll).
    var x = r.left + r.width / 2, y = r.top + r.height / 2;
    if (x > 0 && y > 0 && x < innerWidth && y < innerHeight) {
      var top = document.elementFromPoint(x, y);
      if (top && !e.contains(top) && !top.contains(e) && !pinned(top)) return false;
    }
    return true;
  }

  function candidates() {
    var root = popover() || document.body, found = new Set(root.querySelectorAll(CLICKABLE));
    // Objects that are clickable only through a script show it by their mouse pointer.
    root.querySelectorAll('div, li, span, img, svg, label, a:not([href])').forEach(function (e) {
      var r = box(e);
      if (r.width < 14 || r.height < 14 || r.bottom < -innerHeight || r.top > 2 * innerHeight) return;
      if (getComputedStyle(e).cursor !== 'pointer' || getComputedStyle(e.parentElement).cursor === 'pointer') return;
      if (!e.closest('a[href], button') && !e.querySelector(CLICKABLE)) found.add(e);
    });
    return Array.from(found).filter(usable);
  }

  /** Position on the page, independent of how far it is scrolled. */
  function place(e) {
    var r = box(e), dy = pinned(e) ? 0 : scrollY;
    return { l: r.left, r: r.right, t: r.top + dy, b: r.bottom + dy };
  }

  function gap(a1, a2, b1, b2) { return Math.max(0, b1 - a2, a1 - b2); }

  function nearest(from, dir) {
    var best = null, bestScore = Infinity;
    candidates().forEach(function (e) {
      if (e === selected || (selected && (e.contains(selected) || selected.contains(e)))) return;
      var p = place(e), ahead, side;
      if (dir === 'left' || dir === 'right') {
        ahead = dir === 'left' ? from.l - p.r : p.l - from.r;
        // Left and right stay in the row.
        side = gap(from.t, from.b, p.t, p.b);
        if (side > 0 || ahead < -8) return;
        side = Math.abs(from.t + from.b - p.t - p.b) / 2;
      } else {
        ahead = dir === 'up' ? from.t - p.b : p.t - from.b;
        if (ahead < -8) return;
        side = gap(from.l, from.r, p.l, p.r) * 2 + Math.abs(from.l - p.l) * 0.1;
        // Cards of a carousel that are outside of the screen are reached with left and right.
        if (p.l >= innerWidth || p.r <= 0) return;
      }
      var score = Math.max(0, ahead) + side;
      if (score < bestScore) { bestScore = score; best = e; best.__ahead = ahead; }
    });
    return best;
  }

  function first() {
    var list = candidates().filter(function (e) {
      var r = box(e);
      return r.top >= 0 && r.top < innerHeight * 0.9 && r.left >= 0 && r.left < innerWidth;
    });
    var main = list.filter(function (e) { var r = box(e); return r.width * r.height > 20000 && !(pinned(e) && !popover()); });
    return (main.length ? main : list).sort(function (a, b) {
      var p = box(a), q = box(b);
      return Math.abs(p.top - q.top) > 20 ? p.top - q.top : p.left - q.left;
    })[0] || null;
  }

  function reveal(e) {
    var slide = e.closest('.swiper-slide'), holder = slide && slide.closest('.swiper'), s = holder && holder.swiper;
    var r = box(e);
    if (r.left < 0 || r.right > innerWidth) {
      if (s && s.slides && s.slideTo) s.slideTo(Array.prototype.indexOf.call(s.slides, slide));
      else e.scrollIntoView({ block: 'nearest', inline: 'center' });
    }
    if (pinned(e)) return;
    r = box(e);
    var above = 110, below = 40;
    if (r.top < above || r.bottom > innerHeight - below) {
      var room = innerHeight - above - below;
      scrollBy({ top: r.height > room ? r.top - above : r.top - above - (room - r.height) / 2, behavior: 'instant' });
    }
  }

  function findPlayer() {
    var player = document.querySelector('iframe[src*="/player/"]'), r = player && box(player);
    return r && r.width > 100 && r.height > 100 ? player : null;
  }

  /** The video is selected when its page opens, and again when another episode is put into it. */
  function followPlayer() {
    var player = findPlayer(), id = player && /\/player\/(\d+\/\d+)/.exec(player.src);
    var now = player ? (id ? id[1] : player.src) : '';
    if (now === shown || now && popover()) return;
    shown = now;
    if (player && !document.fullscreenElement) select(player);
  }

  function draw() {
    if (!active) return;
    requestAnimationFrame(draw);
    followPlayer();
    if (selected && !selected.isConnected) selected = null;
    var show = selected && !document.fullscreenElement;
    if (!frame) {
      frame = document.createElement('div');
      frame.style.cssText = 'position:fixed;z-index:2147483647;pointer-events:none;box-sizing:border-box;border:4px solid #e8532b;'
        + 'border-radius:8px;box-shadow:0 0 0 3px #fff,0 0 18px 6px rgba(0,0,0,.45);transition:all .12s ease-out;left:0;top:0';
    }
    if (!frame.isConnected) document.documentElement.appendChild(frame);
    if (!show) { frame.style.display = 'none'; return; }
    var r = box(selected);
    last = place(selected);
    var l = Math.max(3, r.left - 6), t = Math.max(3, r.top - 6);
    var w = Math.min(innerWidth - 3, r.right + 6) - l, h = Math.min(innerHeight - 3, r.bottom + 6) - t;
    // Channel up/down can scroll the selected object off the screen.
    var visible = w > 8 && h > 8;
    frame.style.display = visible ? 'block' : 'none';
    if (!visible) return;
    frame.style.transform = 'translate(' + l + 'px,' + t + 'px)';
    frame.style.width = w + 'px';
    frame.style.height = h + 'px';
  }

  function select(e) {
    selected = e;
    if (!e) return;
    reveal(e);
    last = place(e);
    lastInPopover = !!popover();
  }

  /** A spot of the selected element where a press really reaches it. */
  function spot(e) {
    var r = box(e), l = Math.max(0, r.left), t = Math.max(0, r.top);
    var w = Math.min(innerWidth, r.right) - l, h = Math.min(innerHeight, r.bottom) - t;
    var tries = [[.5, .5], [.5, .25], [.5, .75], [.25, .5], [.75, .5], [.1, .5], [.9, .5]];
    for (var i = 0; i < tries.length; i++) {
      var x = l + w * tries[i][0], y = t + h * tries[i][1], top = document.elementFromPoint(x, y);
      var v = visualViewport;
      if (top && (e.contains(top) || top.contains(e))) {
        return { x: (x - v.offsetLeft) / v.width, y: (y - v.offsetTop) / v.height };
      }
    }
    return null;
  }

  /** Tells the player's frame (player.js) that the coming press means its video. */
  function announce(player, early) {
    (player.matches('iframe') ? player.contentWindow : window).postMessage({ cheTv: 'enlarge', early: early }, '*');
  }

  window.__cheNav = function (command) {
    if (command === 'off') {
      active = false;
      if (frame) frame.remove();
      return { ok: true };
    }
    if (!document.body) return { ok: true };
    if (command === 'player' || command === 'early') {
      var player = findPlayer();
      if (!player) return { ok: true };
      if (active) select(player); else reveal(player);
      var middle = spot(player);
      if (!middle) return { ok: true };
      announce(player, command === 'early');
      return { ok: true, tap: middle, player: true };
    }
    if (!active) { active = true; requestAnimationFrame(draw); }
    followPlayer();
    if (selected && (!selected.isConnected || !usable(selected))) selected = null;
    var pop = popover();
    if (selected && pop && !pop.contains(selected)) selected = null;
    if (!selected && lastInPopover && !pop) last = null; // the pop-over was closed: start afresh
    if (command === 'on') { if (!selected) select(first()); return { ok: true }; }
    if (command === 'ok') {
      if (!selected) { select(first()); return { ok: true }; }
      reveal(selected);
      var at = spot(selected);
      var isPlayer = selected.matches('iframe, video');
      if (at && isPlayer) announce(selected);
      return at ? { ok: true, tap: at, player: isPlayer,
        episode: !!selected.closest(EPISODE) } : { ok: true };
    }
    if (!selected && !(last && !pop)) { select(first()); return { ok: true }; }
    var next = nearest(selected ? place(selected) : last, command), vertical = command === 'up' || command === 'down';
    // Nothing close by in this direction: scroll, so that text in between can be read.
    var far = !next || next.__ahead > innerHeight * 0.9 && (box(next).top > innerHeight * 0.8 || box(next).bottom < 110);
    if (vertical && far && !pop) {
      var before = scrollY;
      scrollBy({ top: (command === 'down' ? 0.6 : -0.6) * innerHeight, behavior: 'smooth' });
      var end = command === 'down' ? before + innerHeight >= document.documentElement.scrollHeight - 2 : before <= 0;
      if (!end || !next) return { ok: true };
    }
    if (next) select(next);
    return { ok: true };
  };
})();
