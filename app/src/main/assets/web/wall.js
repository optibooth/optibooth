(function () {
  var D = document.body.dataset, el = function (id) { return document.getElementById(id); };
  var stage = el('stage'), countEl = el('count'), empty = el('empty'), fresh = el('fresh'), bar = el('bar');
  var SLIDE_MS = 8000, LOAD_MS = 30000, photos = [], idx = -1, timer = 0, paused = false, freshTimer = 0, layer = null;
  try { photos = JSON.parse(D.init || '{}').photos || []; } catch (e) { photos = []; }
  document.body.style.setProperty('--dur', SLIDE_MS / 1000 + 's');

  /** Fades out every slide except [keep]: one whose successor never loaded is still among them. */
  function retire(keep) {
    Array.prototype.slice.call(stage.children).forEach(function (s) {
      if (s === keep) return;
      s.classList.remove('show');
      setTimeout(function () { s.remove(); }, 1500);
    });
  }

  function show(i, isNew) {
    if (!photos.length) { empty.hidden = false; layer = null; clearTimeout(timer); retire(null); return; }
    empty.hidden = true;
    idx = (i + photos.length) % photos.length;
    var p = photos[idx];
    var next = document.createElement('div');
    next.className = 'slide';
    var bg = document.createElement('div');
    bg.className = 'bg';
    var img;
    if (p.video) {
      img = document.createElement('video');
      img.muted = true; img.loop = true; img.autoplay = true; img.playsInline = true;
      img.setAttribute('muted', ''); img.setAttribute('playsinline', '');
    } else {
      img = new Image();
      img.decoding = 'async';
      img.alt = '';
    }
    img.style.setProperty('--ox', (20 + Math.random() * 60) + '%');
    img.style.setProperty('--oy', (20 + Math.random() * 60) + '%');
    next.appendChild(bg);
    next.appendChild(img);
    layer = next;
    var ready = function () {
      if (layer !== next) return;
      bg.style.backgroundImage = 'url("' + p.thumb + '")';
      stage.appendChild(next);
      void next.offsetWidth; // commit the hidden start state so the crossfade runs (rAF stalls in hidden tabs)
      next.classList.add('show');
      if (isNew) next.classList.add('new');
      retire(next);
      PB.restart(bar, 'run');
      preload(idx + 1);
      schedule(SLIDE_MS); // from here on: a slow download must not eat into the display time
    };
    if (p.video) img.addEventListener('loadeddata', ready, { once: true }); else img.onload = ready;
    img.onerror = function () { if (layer === next) schedule(1500); };
    img.src = p.video ? p.full : p.view;
    schedule(LOAD_MS);
  }
  function preload(i) {
    if (photos.length < 2) return;
    var p = photos[(i + photos.length) % photos.length];
    if (!p.video) { var im = new Image(); im.src = p.view; }
  }
  function schedule(ms) { clearTimeout(timer); if (!paused) timer = setTimeout(function () { show(idx + 1); }, ms); }

  function apply(list) {
    var known = {};
    photos.forEach(function (p) { known[p.id] = true; });
    var added = PB.added(list, function (p) { return known[p.id]; });
    var currentId = photos[idx] && photos[idx].id;
    photos = list;
    if (countEl.textContent !== String(list.length)) { countEl.textContent = String(list.length); PB.restart(countEl, 'bump'); }
    if (added.length && Object.keys(known).length) {
      fresh.hidden = false;
      PB.restart(fresh, 'fresh');
      clearTimeout(freshTimer);
      freshTimer = setTimeout(function () { fresh.hidden = true; }, 5000);
      show(list.indexOf(added[0]), true);
      if (!PB.reduced) { var r = stage.getBoundingClientRect(); PB.confetti({ x: r.width / 2, y: r.height * 0.4 }); }
      return;
    }
    var at = list.findIndex(function (p) { return p.id === currentId; });
    if (at < 0) show(Math.min(idx, list.length - 1)); else idx = at;
  }

  var etag = '';
  function poll() {
    fetch(D.feed, { cache: 'no-store', headers: etag ? { 'If-None-Match': etag } : {} })
      .then(function (r) {
        if (r.status === 401 || r.status === 403) { location.reload(); return null; }
        if (r.status === 304) { document.body.classList.remove('offline'); return null; }
        etag = r.headers.get('ETag') || '';
        return r.json();
      })
      .then(function (d) { if (d) { document.body.classList.remove('offline'); apply(d.photos || []); } })
      .catch(function () { document.body.classList.add('offline'); })
      .then(function () { setTimeout(poll, 5000); });
  }

  if (window.EventSource) {
    var es = new EventSource(D.events), failures = 0;
    es.addEventListener('photos', function (e) {
      failures = 0;
      document.body.classList.remove('offline');
      try { apply(JSON.parse(e.data).photos || []); } catch (x) {}
    });
    es.addEventListener('closed', function () { es.close(); setTimeout(poll, 2000); }); // no reload: without the booth a TV would be stuck on an error page
    es.onerror = function () {
      document.body.classList.add('offline');
      if (es.readyState === 2 || ++failures > 5) { es.close(); poll(); }
    };
  } else {
    poll();
  }

  function setPaused(v) {
    paused = v;
    document.body.classList.toggle('paused', v);
    el('pauseBtn').innerHTML = v ? PB.icon('play') : PB.icon('pause');
    el('pauseBtn').setAttribute('aria-label', PB.t(v ? 'js.wall.resume' : 'js.wall.pause'));
    if (v) clearTimeout(timer); else schedule(SLIDE_MS);
  }
  el('pauseBtn').addEventListener('click', function () { setPaused(!paused); });
  function fullscreen() {
    var d = document;
    if (d.fullscreenElement) { d.exitFullscreen && d.exitFullscreen(); return; }
    var root = d.documentElement;
    (root.requestFullscreen || root.webkitRequestFullscreen || function () {}).call(root);
  }
  el('fsBtn').addEventListener('click', fullscreen);
  document.addEventListener('keydown', function (e) {
    if (e.key === ' ') { e.preventDefault(); setPaused(!paused); }
    else if (e.key === 'ArrowRight') show(idx + 1);
    else if (e.key === 'ArrowLeft') show(idx - 1);
    else if (e.key === 'f' || e.key === 'F') fullscreen();
  });
  var idleTimer = 0;
  function wake() { document.body.classList.remove('idle'); clearTimeout(idleTimer); idleTimer = setTimeout(function () { document.body.classList.add('idle'); }, 3000); }
  ['mousemove', 'touchstart', 'keydown'].forEach(function (t) { document.addEventListener(t, wake, { passive: true }); });
  wake();
  show(0);
})();
