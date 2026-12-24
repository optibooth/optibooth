// iPhones reach the booth over plain HTTP: no share sheet there, and a download ends up in the Files
// app. The way into Photos is to press and hold the picture, so this sheet shows it large.
PB.holdToSave = !window.isSecureContext &&
  (/iP(hone|ad|od)/.test(navigator.userAgent) || (navigator.platform === 'MacIntel' && navigator.maxTouchPoints > 1));
(function () {
  var sheet = document.getElementById('saveSheet'), open = false, pushed = false, ownBack = false, lastFocus = null, locked = false;
  PB.saving = function () { return open; };
  if (!sheet) return;
  function close() {
    if (!open) return;
    open = false;
    sheet.hidden = true;
    if (!locked) document.documentElement.classList.remove('viewer-lock');
    if (lastFocus) lastFocus.focus();
    if (pushed) { pushed = false; ownBack = true; history.back(); }
  }
  PB.savePhoto = function (url) {
    PB.buzz(15);
    lastFocus = document.activeElement;
    locked = document.documentElement.classList.contains('viewer-lock');
    document.getElementById('saveImg').src = url;
    sheet.hidden = false;
    open = true;
    document.documentElement.classList.add('viewer-lock');
    history.pushState({ pbSave: 1 }, '');
    pushed = true;
    document.getElementById('saveClose').focus();
  };
  // Registered before the viewer's own listener: back closes only this sheet, not the viewer below it.
  window.addEventListener('popstate', function (e) {
    if (!open && !ownBack) return;
    e.pbSaveSheet = true;
    ownBack = false;
    pushed = false;
    close();
  });
  document.getElementById('saveClose').addEventListener('click', close);
  sheet.addEventListener('click', function (e) { if (e.target === sheet) close(); });
  document.addEventListener('keydown', function (e) { if (e.key === 'Escape') close(); });
})();
PB.viewer = (function () {
  'use strict';
  var EASE = 'cubic-bezier(.22,1,.36,1)';
  var root, bg, track, countEl, dlBtn, prevBtn, nextBtn;
  var items = [], index = 0, originFor = null, isOpen = false, pushed = false, lastFocus = null, raf = 0;
  var z = { s: 1, x: 0, y: 0 }, zImg = null;
  var pts = new Map(), g = null, lastTap = 0, tapX = 0, tapY = 0, tapTimer = 0;

  function build() {
    root = document.createElement('div');
    root.className = 'viewer';
    root.hidden = true;
    root.setAttribute('role', 'dialog');
    root.setAttribute('aria-modal', 'true');
    root.setAttribute('aria-label', PB.t('js.viewer.label'));
    root.innerHTML = '<div class="viewer-bg"></div><div class="viewer-track"></div>' +
      '<div class="viewer-bar top"><span class="viewer-count" aria-live="polite"></span>' +
      '<button class="icon-btn" type="button" data-act="close" aria-label="' + PB.t('js.viewer.close') + '">' + PB.icon('close') + '</button></div>' +
      '<button class="icon-btn nav prev" type="button" data-act="prev" aria-label="' + PB.t('js.viewer.prev') + '">' + PB.icon('left') + '</button>' +
      '<button class="icon-btn nav next" type="button" data-act="next" aria-label="' + PB.t('js.viewer.next') + '">' + PB.icon('right') + '</button>' +
      '<div class="viewer-bar bottom"><a class="btn btn-primary viewer-dl" download>' + PB.icon('download') + '<span>' + PB.t('js.viewer.save') + '</span></a></div>';
    document.body.appendChild(root);
    bg = root.querySelector('.viewer-bg');
    track = root.querySelector('.viewer-track');
    countEl = root.querySelector('.viewer-count');
    dlBtn = root.querySelector('.viewer-dl');
    prevBtn = root.querySelector('.prev');
    nextBtn = root.querySelector('.next');
    root.addEventListener('click', function (e) {
      var b = e.target.closest('[data-act]');
      if (!b) return;
      var act = b.getAttribute('data-act');
      if (act === 'close') close(false);
      else go(index + (act === 'next' ? 1 : -1));
    });
    dlBtn.addEventListener('click', function (e) {
      if (PB.holdToSave) { e.preventDefault(); PB.savePhoto(items[index].full); return; }
      PB.buzz(25);
      PB.done(dlBtn, PB.t('js.viewer.download_started'));
    });
    track.addEventListener('scroll', function () {
      if (raf) return;
      raf = requestAnimationFrame(function () {
        raf = 0;
        var i = Math.round(track.scrollLeft / Math.max(1, track.clientWidth));
        if (i !== index) setIndex(i);
      });
    }, { passive: true });
    track.addEventListener('pointerdown', down);
    track.addEventListener('pointermove', move);
    track.addEventListener('pointerup', up);
    track.addEventListener('pointercancel', up);
    document.addEventListener('keydown', function (e) {
      if (!isOpen || PB.saving()) return;
      if (e.key === 'Escape') close(false);
      else if (e.key === 'ArrowRight') go(index + 1);
      else if (e.key === 'ArrowLeft') go(index - 1);
    });
    window.addEventListener('popstate', function (e) { if (isOpen && !e.pbSaveSheet) { pushed = false; close(true); } });
    window.addEventListener('resize', function () { if (isOpen) track.scrollLeft = index * track.clientWidth; });
  }

  function imgAt(i) { var s = track.children[i]; return s ? s.firstChild : null; }

  var settled = 0; // time the opening animation ends; large photos are swapped in after it
  function size(img, w, h) {
    if (!w || !h) return;
    img.style.setProperty('--r', w / h);
    img.classList.add('sized');
  }

  function load(i) {
    var it = items[i], img = imgAt(i);
    if (!it || !img || img.getAttribute('data-state')) return;
    img.setAttribute('data-state', 'thumb');
    var tile = originFor && originFor(i);
    if (tile && tile.naturalWidth) size(img, tile.naturalWidth, tile.naturalHeight);
    else img.addEventListener('load', function () { size(img, img.naturalWidth, img.naturalHeight); }, { once: true });
    img.src = it.thumb || it.full;
    if (it.full && it.full !== it.thumb) {
      var hi = new Image();
      hi.src = it.full;
      (hi.decode ? hi.decode() : Promise.resolve()).then(function () {
        return new Promise(function (r) { setTimeout(r, Math.max(0, settled - performance.now())); });
      }).then(function () {
        img.src = it.full;
        img.setAttribute('data-state', 'full');
      }).catch(function () {});
    }
  }

  function setIndex(i) {
    resetZoom(false);
    index = Math.max(0, Math.min(items.length - 1, i));
    load(index);
    var at = index, near = function () { if (index === at) { load(at + 1); load(at - 1); } };
    var wait = settled - performance.now();
    if (wait > 0) setTimeout(near, wait); else near();
    countEl.textContent = (index + 1) + ' / ' + items.length;
    dlBtn.href = items[index].dl;
    prevBtn.disabled = index === 0;
    nextBtn.disabled = index === items.length - 1;
  }

  function go(i) {
    if (i < 0 || i >= items.length) return;
    track.scrollTo({ left: i * track.clientWidth, behavior: PB.reduced ? 'auto' : 'smooth' });
  }

  function baseRect(img) {
    var t = img.style.transform;
    img.style.transform = 'none';
    var r = img.getBoundingClientRect();
    img.style.transform = t;
    return r;
  }

  // Visible picture inside an <img>: object-fit contain letterboxes, cover overflows the box.
  function fit(el) {
    var r = el.getBoundingClientRect(), cs = getComputedStyle(el), nw = el.naturalWidth, nh = el.naturalHeight;
    if (!nw || !nh || el.tagName !== 'IMG') return { rect: r, cover: false };
    if (cs.objectFit === 'cover') return { rect: r, cover: true };
    if (cs.objectFit !== 'contain') return { rect: r, cover: false };
    var s = Math.min(r.width / nw, r.height / nh), w = nw * s, h = nh * s;
    return { rect: { left: r.left + (r.width - w) / 2, top: r.top + (r.height - h) / 2, width: w, height: h, bottom: r.bottom }, cover: false };
  }

  function morph(fromFit, to) {
    var from = fromFit.rect;
    var s = fromFit.cover ? Math.max(from.width / to.width, from.height / to.height) : from.width / to.width;
    var dx = (from.left + from.width / 2) - (to.left + to.width / 2);
    var dy = (from.top + from.height / 2) - (to.top + to.height / 2);
    return 'translate(' + dx + 'px,' + dy + 'px) scale(' + s + ')';
  }

  function visible(r) { return r && r.width > 0 && r.bottom > 0 && r.top < window.innerHeight; }

  function open(list, i, origin) {
    if (!list.length) return;
    if (!root) build();
    items = list;
    originFor = origin || null;
    lastFocus = document.activeElement;
    track.innerHTML = '';
    for (var k = 0; k < list.length; k++) {
      var s = document.createElement('div');
      s.className = 'slide';
      var im = document.createElement('img');
      im.alt = '';
      im.draggable = false;
      s.appendChild(im);
      track.appendChild(s);
    }
    root.classList.remove('chrome-off', 'zoomed');
    root.classList.toggle('single', list.length < 2);
    root.hidden = false;
    document.documentElement.classList.add('viewer-lock');
    index = -1;
    settled = performance.now() + 520;
    track.scrollLeft = i * track.clientWidth;
    setIndex(i);
    isOpen = true;
    try { history.pushState({ pbViewer: 1 }, ''); pushed = true; } catch (e) { pushed = false; }
    var img = imgAt(index), src = originFor && originFor(index);
    var from = src && fit(src);
    requestAnimationFrame(function () {
      root.classList.add('open');
      if (PB.reduced || !img.animate) return;
      if (from && visible(from.rect) && img.complete && img.naturalWidth) {
        img.animate([{ transform: morph(from, baseRect(img)) }, { transform: 'none' }],
          { duration: 460, easing: EASE });
      } else {
        img.animate([{ opacity: 0, transform: 'scale(.9)' }, { opacity: 1, transform: 'none' }], { duration: 360, easing: EASE });
      }
    });
    PB.buzz(10);
    root.querySelector('[data-act=close]').focus({ preventScroll: true });
  }

  function close(fromPop) {
    if (!isOpen) return;
    isOpen = false;
    if (pushed && !fromPop) { pushed = false; history.back(); }
    clearTimeout(tapTimer);
    var img = imgAt(index), target = originFor && originFor(index);
    if (target && target.scrollIntoView) {
      var tr = target.getBoundingClientRect();
      if (!visible(tr) || tr.top < 60 || tr.bottom > window.innerHeight - 20) target.scrollIntoView({ block: 'center' });
    }
    var to = target && fit(target);
    root.classList.remove('open', 'zoomed', 'dragging');
    bg.style.opacity = '';
    var finished = false;
    function finish() {
      if (finished) return;
      finished = true;
      root.hidden = true;
      track.innerHTML = '';
      document.documentElement.classList.remove('viewer-lock');
      z = { s: 1, x: 0, y: 0 }; zImg = null;
      if (target && target.classList) PB.restart(target.closest('.tile') || target, 'landed');
      if (lastFocus && lastFocus.focus) lastFocus.focus({ preventScroll: true });
    }
    if (PB.reduced || !img || !img.animate || !img.naturalWidth) { finish(); return; }
    var cur = img.style.transform || 'none', anim;
    img.style.transition = 'none';
    if (to && visible(to.rect)) {
      anim = img.animate([{ transform: cur }, { transform: morph(to, baseRect(img)) }],
        { duration: 380, easing: EASE, fill: 'forwards' });
    } else {
      anim = img.animate([{ transform: cur, opacity: 1 }, { transform: cur + ' scale(.85)', opacity: 0 }],
        { duration: 260, easing: EASE, fill: 'forwards' });
    }
    anim.onfinish = function () { anim.cancel(); img.style.transform = ''; finish(); };
    // Safety net: a stalled animation (hidden tab, throttled timeline) must never leave the viewer open.
    setTimeout(function () { if (!finished) { anim.cancel(); img.style.transform = ''; finish(); } }, 900);
  }

  function apply(img, animate) {
    img.style.transition = animate ? 'transform .32s cubic-bezier(.22,1,.36,1)' : 'none';
    img.style.transform = (z.s === 1 && !z.x && !z.y) ? '' : 'translate(' + z.x + 'px,' + z.y + 'px) scale(' + z.s + ')';
    root.classList.toggle('zoomed', z.s > 1.01);
  }

  function resetZoom(animate) {
    if (zImg) { z = { s: 1, x: 0, y: 0 }; apply(zImg, animate); zImg = null; }
    if (root) root.classList.remove('zoomed');
  }

  function clamp(img) {
    var mx = Math.max(0, (img.offsetWidth * z.s - window.innerWidth) / 2);
    var my = Math.max(0, (img.offsetHeight * z.s - window.innerHeight) / 2);
    z.x = Math.min(mx, Math.max(-mx, z.x));
    z.y = Math.min(my, Math.max(-my, z.y));
  }

  function center(img) {
    var r = img.getBoundingClientRect();
    return { x: r.left + r.width / 2 - z.x, y: r.top + r.height / 2 - z.y };
  }

  function two() { var v = Array.from(pts.values()); return [v[0], v[1]]; }

  function down(e) {
    var img = imgAt(index);
    if (!img) return;
    pts.set(e.pointerId, { x: e.clientX, y: e.clientY });
    if (pts.size === 1) {
      g = { type: 'tap', sx: e.clientX, sy: e.clientY, zx: z.x, zy: z.y, img: img, dy: 0 };
    } else if (pts.size === 2) {
      var p = two(), c = center(img), mx = (p[0].x + p[1].x) / 2, my = (p[0].y + p[1].y) / 2;
      g = { type: 'pinch', img: img, d0: Math.hypot(p[0].x - p[1].x, p[0].y - p[1].y) || 1, s0: z.s,
        cx: c.x, cy: c.y, ux: (mx - c.x - z.x) / z.s, uy: (my - c.y - z.y) / z.s };
      clearTimeout(tapTimer);
    }
  }

  function move(e) {
    if (!g || !pts.has(e.pointerId)) return;
    pts.set(e.pointerId, { x: e.clientX, y: e.clientY });
    if (g.type === 'pinch') {
      if (pts.size < 2) return;
      var p = two(), mx = (p[0].x + p[1].x) / 2, my = (p[0].y + p[1].y) / 2;
      var ns = Math.max(0.8, Math.min(5, g.s0 * Math.hypot(p[0].x - p[1].x, p[0].y - p[1].y) / g.d0));
      z.s = ns; z.x = mx - g.cx - ns * g.ux; z.y = my - g.cy - ns * g.uy;
      zImg = g.img; apply(g.img, false);
      return;
    }
    var dx = e.clientX - g.sx, dy = e.clientY - g.sy;
    if (g.type === 'tap' && Math.hypot(dx, dy) > 8) {
      g.type = z.s > 1.01 ? 'pan' : (Math.abs(dy) > Math.abs(dx) ? 'dismiss' : 'none');
    }
    if (g.type === 'pan') {
      z.x = g.zx + dx; z.y = g.zy + dy; zImg = g.img; apply(g.img, false);
    } else if (g.type === 'dismiss') {
      g.dy = dy;
      var k = Math.min(Math.abs(dy) / window.innerHeight, 1);
      g.img.style.transition = 'none';
      g.img.style.transform = 'translate(' + (dx * 0.35) + 'px,' + dy + 'px) scale(' + (1 - k * 0.35) + ')';
      root.classList.add('dragging');
      bg.style.opacity = String(1 - Math.min(1, k * 1.6) * 0.85);
    }
  }

  function up(e) {
    pts.delete(e.pointerId);
    if (!g) return;
    var img = g.img;
    if (g.type === 'pinch') {
      if (pts.size === 1) {
        var p = Array.from(pts.values())[0];
        g = { type: 'pan', sx: p.x, sy: p.y, zx: z.x, zy: z.y, img: img, dy: 0 };
        return;
      }
      if (pts.size === 0) {
        if (z.s < 1.05) z = { s: 1, x: 0, y: 0 }; else clamp(img);
        apply(img, true); g = null;
      }
      return;
    }
    if (g.type === 'pan') { clamp(img); apply(img, true); }
    else if (g.type === 'dismiss') {
      root.classList.remove('dragging');
      if (e.type !== 'pointercancel' && Math.abs(g.dy) > 110) { bg.style.opacity = ''; close(false); }
      else {
        bg.style.opacity = '';
        img.style.transition = 'transform .45s cubic-bezier(.34,1.56,.64,1)';
        img.style.transform = '';
      }
    } else if (g.type === 'tap' && e.type === 'pointerup') tap(e, img);
    g = null;
  }

  function tap(e, img) {
    var now = performance.now();
    if (now - lastTap < 300 && Math.hypot(e.clientX - tapX, e.clientY - tapY) < 40) {
      clearTimeout(tapTimer);
      lastTap = 0;
      if (z.s > 1.01) z = { s: 1, x: 0, y: 0 };
      else {
        var c = center(img), ux = (e.clientX - c.x) / z.s, uy = (e.clientY - c.y) / z.s;
        z.s = 2.6; z.x = e.clientX - c.x - z.s * ux; z.y = e.clientY - c.y - z.s * uy;
        clamp(img);
      }
      zImg = img; apply(img, true); PB.buzz(8);
      return;
    }
    lastTap = now; tapX = e.clientX; tapY = e.clientY;
    tapTimer = setTimeout(function () { toggleChrome(e.target.closest('.slide') ? imgAt(index) : null); }, 300);
  }

  function toggleChrome(img) {
    var from = img && !img.style.transform && img.getBoundingClientRect();
    root.classList.toggle('chrome-off');
    if (!from || PB.reduced || !img.animate) return;
    img.animate([{ transform: morph({ rect: from }, img.getBoundingClientRect()) }, { transform: 'none' }], { duration: 300, easing: EASE });
  }

  return { open: open, close: close };
})();
