// Runs in every frame. While a video starts, the app answers the site's pictures with "not found",
// because loading them delays the video (LatePictures.java). Here they are loaded afterwards.
(function () {
  if (window.__chePictures) return;
  var PICTURE = /\/uploads\//, failed = [], tried = new WeakSet(), late = false;

  function again(img) {
    tried.add(img);
    if (img.getAttribute('srcset')) img.srcset = img.srcset; else img.src = img.src;
  }

  function images() {
    late = true;
    failed.splice(0).forEach(again);
  }

  function backgrounds() {
    var found = [];
    document.querySelectorAll('body *').forEach(function (e) {
      var shown = getComputedStyle(e).backgroundImage;
      if (!PICTURE.test(shown)) return;
      // A picture from a style sheet is not asked for again, so it is written into the element.
      found.push({ style: e.style, picture: e.style.backgroundImage || shown,
        rank: e.style.getPropertyPriority('background-image') });
    });
    if (!found.length) return;
    found.forEach(function (f) { f.style.setProperty('background-image', 'none', 'important'); });
    document.body.offsetWidth; // the browser only asks again for a picture that was gone
    found.forEach(function (f) {
      f.style.removeProperty('background-image');
      f.style.setProperty('background-image', f.picture, f.rank);
    });
  }

  // The site must not notice, or it could replace or remove the picture. If a picture is still
  // missing at the second attempt, it really is, and the site hears about it.
  window.addEventListener('error', function (e) {
    var img = e.target;
    if (!img || img.tagName !== 'IMG' || tried.has(img) || !PICTURE.test(img.currentSrc || img.src)) return;
    e.stopImmediatePropagation();
    if (late) again(img); else failed.push(img);
  }, true);

  window.__chePictures = function () {
    images();
    backgrounds();
    document.querySelectorAll('iframe').forEach(function (f) {
      if (f.contentWindow) f.contentWindow.postMessage({ cheTv: 'pictures' }, '*');
    });
  };
  window.addEventListener('message', function (e) {
    if (e.data && e.data.cheTv === 'pictures') window.__chePictures();
  });
  setTimeout(images, 15000); // later than the app waits at most
})();
