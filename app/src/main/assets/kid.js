(function () {
  'use strict';
  if (window.top !== window || window.__kidTube) return;
  window.__kidTube = true;

  // ---- 1. Chỉ để lại khung video, giấu mọi thứ khác của YouTube ----
  var CSS =
    'html,body{background:#000!important;overflow:hidden!important}' +
    'body *{visibility:hidden!important;pointer-events:none!important;animation:none!important}' +
    'video{visibility:visible!important;position:fixed!important;left:0!important;top:0!important;' +
    'width:100vw!important;height:100vh!important;z-index:2147483647!important;object-fit:contain!important;' +
    'background:#000!important;transform:none!important;margin:0!important}';
  function addStyle() {
    var s = document.createElement('style');
    s.textContent = CSS;
    (document.head || document.documentElement).appendChild(s);
  }
  if (document.documentElement) addStyle();
  else document.addEventListener('DOMContentLoaded', addStyle);

  function video() { return document.querySelector('video'); }
  function player() { return document.getElementById('movie_player'); }
  function isAd() { return !!document.querySelector('.ad-showing, .ad-interrupting'); }

  // ---- 2. Báo trạng thái cho app ----
  var unmuted = false, endedSent = false;
  function report() {
    if (!window.KTP) return;
    var v = video(), p = player(), st = {};
    try {
      var pr = p && p.getPlayerResponse && p.getPlayerResponse();
      if (pr && pr.videoDetails) {
        st.vid = pr.videoDetails.videoId;
        st.ch = pr.videoDetails.channelId;
      }
      if (pr && pr.playabilityStatus) st.status = pr.playabilityStatus.status;
      var d = p && p.getVideoData && p.getVideoData();
      if (d) {
        if (!st.vid) st.vid = d.video_id;
        st.playable = d.isPlayable !== false && !d.errorCode;
      }
      if (p && p.getPlayerState) st.ps = p.getPlayerState();
    } catch (e) {}
    try {
      var m = location.search.match(/[?&]v=([\w-]{11})/);
      st.url = m ? m[1] : '';
    } catch (e) {}
    st.ad = isAd();
    if (v) {
      st.t = v.currentTime || 0;
      st.d = isFinite(v.duration) ? v.duration : 0;
      st.paused = v.paused;
      st.ended = v.ended;
      st.ready = v.readyState;
      // Bật tiếng (YouTube có thể tự tắt tiếng khi tự phát)
      if (!unmuted && !v.paused && !st.ad) {
        unmuted = true;
        try { if (p && p.unMute) p.unMute(); if (p && p.setVolume) p.setVolume(100); } catch (e) {}
        v.muted = false;
      }
    }
    try { KTP.state(JSON.stringify(st)); } catch (e) {}
  }
  setInterval(report, 400);

  document.addEventListener('ended', function (e) {
    if (e.target && e.target.tagName === 'VIDEO' && !isAd() && !endedSent && window.KTP) {
      endedSent = true;
      try { KTP.ended(); } catch (err) {}
    }
  }, true);

  // ---- 3. Lệnh từ nút của bé ----
  window.__ktCmd = function (cmd) {
    var v = video();
    if (!v) return;
    if (cmd === 'play') v.play();
    else if (cmd === 'pause') v.pause();
    else if (cmd === 'toggle') { if (v.paused) v.play(); else v.pause(); }
    else if (cmd === 'back10') v.currentTime = Math.max(0, v.currentTime - 10);
    else if (cmd === 'fwd10' && isFinite(v.duration)) {
      // Gần hết video thì dừng trước điểm cuối 1 giây, không nhảy quá
      v.currentTime = Math.max(v.currentTime, Math.min(v.duration - 1, v.currentTime + 10));
    }
    setTimeout(report, 100);
  };
})();
