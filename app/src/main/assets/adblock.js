(function () {
  'use strict';
  if (window.__ytAdFree) return;
  window.__ytAdFree = true;

  // ---------- 1. Gỡ dữ liệu quảng cáo khỏi phản hồi của YouTube ----------
  var AD_KEYS = ['adPlacements', 'adSlots', 'playerAds', 'adBreakHeartbeatParams'];

  function prune(o) {
    try {
      if (o && typeof o === 'object') {
        for (var i = 0; i < AD_KEYS.length; i++) {
          if (AD_KEYS[i] in o) delete o[AD_KEYS[i]];
        }
        if (o.playerResponse) prune(o.playerResponse);
        if (Array.isArray(o)) o.forEach(prune);
      }
    } catch (e) {}
    return o;
  }

  // JSON.parse
  var origParse = JSON.parse;
  JSON.parse = function () {
    return prune(origParse.apply(this, arguments));
  };

  // fetch(...).json()
  if (window.Response && Response.prototype.json) {
    var origJson = Response.prototype.json;
    Response.prototype.json = function () {
      return origJson.apply(this, arguments).then(prune);
    };
  }

  // Dữ liệu nhúng sẵn trong trang
  var initialPR;
  try {
    Object.defineProperty(window, 'ytInitialPlayerResponse', {
      configurable: true,
      get: function () { return initialPR; },
      set: function (v) { initialPR = prune(v); }
    });
  } catch (e) {}

  // ---------- 2. Ẩn các khối quảng cáo trên giao diện ----------
  var CSS = [
    'ad-slot-renderer',
    'ytm-ad-slot-renderer',
    'ytm-rich-item-renderer:has(ad-slot-renderer)',
    'ytm-promoted-sparkles-web-renderer',
    'ytm-promoted-sparkles-text-search-renderer',
    'ytm-promoted-video-renderer',
    'ytm-companion-ad-renderer',
    'ytm-companion-slot',
    'ytm-in-feed-ad-layout-renderer',
    'ytm-display-ad-renderer',
    'ytm-mealbar-promo-renderer',
    'ytm-paid-content-overlay-renderer',
    'ytd-ad-slot-renderer',
    'ytd-in-feed-ad-layout-renderer',
    'ytd-banner-promo-renderer',
    'ytd-promoted-sparkles-web-renderer',
    '#masthead-ad', '#player-ads',
    '.ytp-ad-overlay-container', '.ytp-ad-overlay-slot'
  ].join(',\n') + ' { display: none !important; }';

  function addStyle() {
    var s = document.createElement('style');
    s.textContent = CSS;
    (document.head || document.documentElement).appendChild(s);
  }
  if (document.documentElement) addStyle();
  else document.addEventListener('DOMContentLoaded', addStyle);

  // ---------- 3. Tự bỏ qua quảng cáo video nếu vẫn lọt qua ----------
  var inAd = false, userMuted = false;
  var SKIP_BTNS = '.ytp-ad-skip-button, .ytp-ad-skip-button-modern, .ytp-skip-ad-button, ' +
                  '.ytp-ad-skip-button-container button, button[class*="skip-ad"]';

  function skipAds() {
    var video = document.querySelector('video');
    var adShowing = document.querySelector('.ad-showing, .ad-interrupting');

    var btns = document.querySelectorAll(SKIP_BTNS);
    for (var i = 0; i < btns.length; i++) { try { btns[i].click(); } catch (e) {} }

    if (!video) return;
    if (adShowing) {
      if (!inAd) { userMuted = video.muted; inAd = true; }
      video.muted = true;
      try { video.playbackRate = 16; } catch (e) {}
      if (isFinite(video.duration) && video.duration > 0) {
        video.currentTime = video.duration;
      }
    } else if (inAd) {
      inAd = false;
      video.muted = userMuted;
      try { video.playbackRate = 1; } catch (e) {}
    }
  }
  setInterval(skipAds, 300);

  // ---------- 4. Cho phép phát tiếp khi chuyển app / tắt màn hình ----------
  try {
    Object.defineProperty(document, 'hidden', { get: function () { return false; } });
    Object.defineProperty(document, 'visibilityState', { get: function () { return 'visible'; } });
    Object.defineProperty(document, 'webkitHidden', { get: function () { return false; } });
    Object.defineProperty(document, 'webkitVisibilityState', { get: function () { return 'visible'; } });
    Document.prototype.hasFocus = function () { return true; };
    ['visibilitychange', 'webkitvisibilitychange'].forEach(function (ev) {
      document.addEventListener(ev, function (e) { e.stopImmediatePropagation(); }, true);
      window.addEventListener(ev, function (e) { e.stopImmediatePropagation(); }, true);
    });
  } catch (e) {}
})();
