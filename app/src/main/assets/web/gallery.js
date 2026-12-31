(function () {
  var grid = document.getElementById('grid'), countEl = document.getElementById('count');
  var empty = document.getElementById('empty'), pill = document.getElementById('newPill');
  var FEED = document.body.dataset.feed || '';
  function tiles() { return Array.prototype.filter.call(grid.children, function (t) { return !t.classList.contains('leaving'); }); }
  function wire(t) {
    var img = t.querySelector('img');
    PB.develop(img, function () {
      var r = img.naturalWidth / Math.max(1, img.naturalHeight);
      if (r > 1.2 && r < 1.9) t.classList.add('cover');
      else {
        t.style.setProperty('--bg', 'url("' + (img.currentSrc || img.src) + '")');
        t.classList.add('backdrop');
      }
    });
  }
  tiles().forEach(wire);
  PB.reveal(tiles());

  var target = location.hash && document.getElementById(location.hash.slice(1));
  if (target) {
    target.classList.add('in', 'focus');
    requestAnimationFrame(function () { target.scrollIntoView({ block: 'center' }); });
  }

  var scroller = document.getElementById('scroller');
  scroller.addEventListener('scroll', function () {
    if (pill && scroller.scrollTop < 120) pill.classList.remove('show');
  }, { passive: true });

  grid.addEventListener('click', function (e) {
    var t = e.target.closest('.tile');
    if (!t || e.metaKey || e.ctrlKey || e.shiftKey || e.altKey || e.button) return;
    // Clips open their own page (looping video); the photo viewer is for stills.
    if (t.classList.contains('clip')) {
      PB.remember('visits', (PB.recall('visits') || []).concat(t.getAttribute('href')).slice(-50));
      return;
    }
    e.preventDefault();
    var list = tiles().filter(function (x) { return !x.classList.contains('clip'); }), i = list.indexOf(t);
    PB.viewer.open(list.map(function (x) {
      var im = x.querySelector('img');
      return { thumb: im.currentSrc || im.src, view: x.dataset.view, full: x.dataset.full, dl: x.dataset.dl };
    }), i, function (k) { return list[k] && list[k].querySelector('img'); });
  });

  function setCount(n) {
    if (countEl.textContent === String(n)) return;
    countEl.textContent = String(n);
    PB.restart(countEl, 'bump');
  }

  function makeTile(p) {
    var a = document.createElement('a');
    a.className = 'tile skel' + (p.video ? ' clip' : '');
    a.id = p.id;
    a.href = p.share;
    a.dataset.view = p.view;
    a.dataset.full = p.full;
    a.dataset.dl = p.dl;
    a.setAttribute('aria-label', PB.t('js.gallery.open'));
    var img = document.createElement('img');
    img.alt = '';
    img.decoding = 'async';
    img.src = p.thumb;
    a.appendChild(img);
    if (p.video) {
      var badge = document.createElement('span');
      badge.className = 'clip-badge';
      badge.setAttribute('aria-hidden', 'true');
      badge.innerHTML = PB.icon('loop');
      a.appendChild(badge);
    }
    return a;
  }

  if (pill) pill.addEventListener('click', function () {
    pill.classList.remove('show');
    scroller.scrollTo({ top: 0, behavior: PB.reduced ? 'auto' : 'smooth' });
  });

  // A phone browser cannot pack or share several files here (plain HTTP), but it takes one download after
  // the other. iPhones save photos by press and hold, one at a time: no button there.
  var saveAll = document.getElementById('saveAll');
  if (saveAll && !PB.holdToSave) {
    saveAll.hidden = false;
    saveAll.addEventListener('click', function () {
      if (saveAll.disabled) return;
      saveAll.disabled = true;
      var links = tiles().map(function (t) { return t.dataset.dl; }), i = 0;
      PB.downloading(saveAll);
      (function next() {
        if (i >= links.length) { saveAll.disabled = false; return; }
        var a = document.createElement('a');
        a.href = links[i++];
        a.download = '';
        document.body.appendChild(a);
        a.click();
        a.remove();
        setTimeout(next, 800);
      })();
    });
  }

  // Changing the set is no step to go back through.
  document.querySelectorAll('.set[href]').forEach(function (a) {
    a.addEventListener('click', function (e) {
      if (e.ctrlKey || e.metaKey || e.shiftKey) return;
      e.preventDefault();
      location.replace(a.href);
    });
  });

  if (!FEED) return;
  var timer = 0;
  // Tiles glide to their new place instead of jumping when photos come or go.
  function glide(change) {
    var before = PB.reduced || !grid.animate ? [] : tiles().map(function (t) { return { t: t, r: t.getBoundingClientRect() }; })
      .filter(function (x) { return x.r.bottom > -200 && x.r.top < window.innerHeight + 200; });
    change();
    var moves = before.map(function (x) {
      var r = x.t.getBoundingClientRect();
      return { t: x.t, dx: x.r.left - r.left, dy: x.r.top - r.top };
    });
    moves.forEach(function (m) {
      if (m.t.isConnected && (m.dx || m.dy)) {
        m.t.animate([{ transform: 'translate(' + m.dx + 'px,' + m.dy + 'px)' }, { transform: 'none' }], { duration: 380, easing: 'cubic-bezier(.22,1,.36,1)' });
      }
    });
  }
  /** Same photo in a new look: its links have a new version. */
  function refresh(t, p) {
    var img = t.querySelector('img');
    if (img.getAttribute('src') === p.thumb) return;
    t.dataset.view = p.view;
    t.dataset.full = p.full;
    t.dataset.dl = p.dl;
    img.src = p.thumb;
    if (t.classList.contains('backdrop')) t.style.setProperty('--bg', 'url("' + p.thumb + '")');
  }
  function sync(list) {
    var ids = {};
    list.forEach(function (p) { ids[p.id] = true; });
    tiles().forEach(function (t) {
      if (ids[t.id]) return;
      t.classList.add('leaving');
      setTimeout(function () { glide(function () { t.remove(); }); }, 300);
    });
    var isKnown = function (p) { var t = document.getElementById(p.id); return t && !t.classList.contains('leaving'); };
    var added = PB.added(list, isKnown).length, prev = null;
    glide(function () { list.forEach(function (p) {
      var t = document.getElementById(p.id);
      if (!t || t.classList.contains('leaving')) {
        t = makeTile(p);
        if (prev) prev.after(t); else grid.prepend(t);
        t.classList.add('in', 'fresh');
        wire(t);
      } else refresh(t, p);
      prev = t;
    }); });
    setCount(list.length);
    empty.hidden = list.length > 0;
    if (added) {
      PB.buzz(15);
      if (scroller.scrollTop > 160) {
        pill.lastChild.textContent = added === 1 ? PB.t('js.gallery.new_one') : PB.t('js.gallery.new_many', added);
        pill.classList.add('show');
      }
    }
  }
  function schedule(ms) { clearTimeout(timer); if (!document.hidden) timer = setTimeout(poll, ms); }
  var etag = '', misses = 0, live = document.getElementById('live');
  function online(on) {
    if (document.body.classList.contains('offline') === !on) return;
    document.body.classList.toggle('offline', !on);
    live.lastElementChild.textContent = on ? 'Live' : PB.t('js.gallery.offline');
  }
  function poll() {
    // Unchanged feed → empty 304 (ETag), no re-render.
    fetch(FEED, { cache: 'no-store', headers: etag ? { 'If-None-Match': etag } : {} })
      .then(function (r) {
        // Closed by the operator: the server's page says so.
        if (r.status === 401 || r.status === 403) { location.reload(); return null; }
        if (r.status !== 304 && !r.ok) throw new Error(String(r.status));
        misses = 0;
        online(true);
        if (r.status === 304) return null;
        etag = r.headers.get('ETag') || '';
        return r.json();
      })
      .then(function (d) { if (d) sync(d.photos || []); schedule(4000); })
      .catch(function () { if (++misses >= 2) online(false); schedule(4000); });
  }
  document.addEventListener('visibilitychange', function () { if (!document.hidden) poll(); else clearTimeout(timer); });
  schedule(4000);
})();
