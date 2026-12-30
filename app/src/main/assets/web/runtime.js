document.documentElement.classList.add('js');
var PB = (function () {
  'use strict';
  var reduced = !!(window.matchMedia && matchMedia('(prefers-reduced-motion: reduce)').matches);
  // Icons come from the page's <template id="pb-icons"> (markup stays server-side, scripts stay static).
  function icon(name) {
    var t = document.getElementById('pb-icons');
    var n = t && (t.content || t).querySelector('[data-i="' + name + '"]');
    return n ? n.innerHTML : '';
  }
  // Texts of this page's scripts in the guest's language (assets/web/i18n), handed over on <body>.
  var texts = null;
  function t(key) {
    if (!texts) texts = JSON.parse(document.body.dataset.texts || '{}');
    var args = Array.prototype.slice.call(arguments, 1);
    return (texts[key] || key).replace(/\{(\d+)\}/g, function (m, i) { return i in args ? String(args[i]) : m; });
  }
  function buzz(p) { try { if (navigator.vibrate) navigator.vibrate(p); } catch (e) {} }
  document.addEventListener('pointerdown', function (e) {
    var b = e.target.closest && e.target.closest('.btn,.icon-btn');
    if (!b || b.disabled || reduced) return;
    var r = b.getBoundingClientRect(), d = Math.max(r.width, r.height) * 2.4;
    var s = document.createElement('span');
    s.className = 'ripple';
    s.style.width = s.style.height = d + 'px';
    s.style.left = (e.clientX - r.left - d / 2) + 'px';
    s.style.top = (e.clientY - r.top - d / 2) + 'px';
    b.appendChild(s);
    setTimeout(function () { s.remove(); }, 700);
  }, { passive: true });
  var toastEl = null, toastTimer = 0;
  function toast(text, isError) {
    if (!toastEl) {
      toastEl = document.createElement('div');
      toastEl.className = 'toast';
      toastEl.setAttribute('role', 'status');
      toastEl.setAttribute('aria-live', 'polite');
      document.body.appendChild(toastEl);
    }
    toastEl.classList.toggle('err', !!isError);
    toastEl.innerHTML = icon(isError ? 'alert' : 'check') + '<span></span>';
    toastEl.lastChild.textContent = text;
    requestAnimationFrame(function () { toastEl.classList.add('show'); });
    clearTimeout(toastTimer);
    toastTimer = setTimeout(function () { toastEl.classList.remove('show'); }, 2800);
  }
  /**
   * New photos of a feed, newest first. The feed has a limit: once a photo is deleted an old one moves
   * up at its end, and nobody wants to hear about that one.
   */
  function added(list, isKnown) {
    var last = -1;
    list.forEach(function (p, i) { if (isKnown(p)) last = i; });
    return list.filter(function (p, i) { return !isKnown(p) && (last < 0 || i < last); });
  }
  function develop(img, onLoad) {
    function done() {
      img.classList.add('loaded');
      var box = img.closest('.skel');
      if (box) box.classList.add('loaded');
      if (onLoad) onLoad(img);
    }
    // Decoded before it is shown: unpacking a large photo would otherwise stall the running animation.
    function ready() { if (img.decode) img.decode().then(done, done); else done(); }
    if (img.complete && img.naturalWidth) ready();
    else {
      img.addEventListener('load', ready, { once: true });
      img.addEventListener('error', function () { img.classList.add('loaded'); var box = img.closest('.skel'); if (box) box.classList.add('loaded'); }, { once: true });
    }
  }
  function reveal(nodes) {
    if (!('IntersectionObserver' in window) || reduced) { nodes.forEach(function (n) { n.classList.add('in'); }); return; }
    if (!reveal.io) {
      reveal.io = new IntersectionObserver(function (entries) {
        var k = 0;
        entries.forEach(function (en) {
          if (!en.isIntersecting) return;
          en.target.style.setProperty('--i', String(k++));
          en.target.classList.add('in');
          reveal.io.unobserve(en.target);
        });
      }, { rootMargin: '0px 0px -4% 0px' });
    }
    nodes.forEach(function (n) { reveal.io.observe(n); });
  }
  function confetti(at) {
    if (reduced) return;
    var c = document.createElement('canvas');
    c.className = 'confetti';
    document.body.appendChild(c);
    var ctx = c.getContext('2d'), dpr = Math.min(1.5, window.devicePixelRatio || 1);
    var W = window.innerWidth, H = window.innerHeight;
    c.width = W * dpr; c.height = H * dpr; ctx.scale(dpr, dpr);
    var colors = ['#fbe9c6', '#e8cfa0', '#c7a467', '#ffffff', '#f4a6b8', '#a5b4fc', '#86efac'];
    var ox = at && at.x != null ? at.x : W / 2, oy = at && at.y != null ? at.y : H * 0.35;
    var parts = [];
    for (var i = 0; i < 90; i++) {
      var a = Math.random() * Math.PI * 2, v = 4 + Math.random() * 10;
      parts.push({ x: ox, y: oy, vx: Math.cos(a) * v, vy: Math.sin(a) * v - 7, w: 5 + Math.random() * 6, h: 8 + Math.random() * 9,
        r: Math.random() * 6.28, vr: (Math.random() - 0.5) * 0.35, c: colors[i % colors.length], round: Math.random() < 0.28 });
    }
    var t0 = performance.now();
    function frame(now) {
      var t = now - t0, alive = false;
      ctx.clearRect(0, 0, W, H);
      ctx.globalAlpha = Math.max(0, 1 - Math.max(0, t - 1600) / 1400);
      for (var j = 0; j < parts.length; j++) {
        var p = parts[j];
        p.vy += 0.3; p.vx *= 0.986; p.vy *= 0.986; p.x += p.vx; p.y += p.vy; p.r += p.vr;
        if (p.y < H + 30) alive = true;
        ctx.save(); ctx.translate(p.x, p.y); ctx.rotate(p.r); ctx.fillStyle = p.c;
        if (p.round) { ctx.beginPath(); ctx.arc(0, 0, p.w / 2, 0, 6.283); ctx.fill(); }
        else ctx.fillRect(-p.w / 2, -p.h / 2, p.w, p.h * (0.35 + Math.abs(Math.cos(p.r * 1.7)) * 0.65));
        ctx.restore();
      }
      if (alive && t < 3000) requestAnimationFrame(frame); else c.remove();
    }
    requestAnimationFrame(frame);
  }
  function done(btn, text, ms) {
    if (!btn || btn.classList.contains('is-done')) return;
    var ico = btn.querySelector('svg'), lbl = btn.querySelector('span');
    var oldIco = ico ? ico.outerHTML : '', oldText = lbl ? lbl.textContent : '';
    btn.classList.add('is-done');
    if (ico) ico.outerHTML = icon('check');
    if (lbl) lbl.textContent = text;
    setTimeout(function () {
      btn.classList.remove('is-done');
      var cur = btn.querySelector('svg');
      if (cur && oldIco) cur.outerHTML = oldIco;
      if (lbl) lbl.textContent = oldText;
    }, ms || 2600);
  }
  // <dialog> at the bottom of the screen: the phone's back button, a tap beside it and [closeBtn] close it.
  function sheet(dialog, closeBtn) {
    var pushed = false;
    dialog.tabIndex = -1;
    function close() { if (dialog.open) dialog.close(); }
    window.addEventListener('popstate', function () { pushed = false; close(); });
    dialog.addEventListener('close', function () { if (pushed) { pushed = false; history.back(); } });
    dialog.addEventListener('click', function (e) { if (e.target === dialog) close(); });
    closeBtn.addEventListener('click', close);
    return {
      open: function () {
        if (dialog.open) return;
        dialog.showModal();
        dialog.focus(); // not the close button: Safari would draw its focus ring there
        history.pushState({ pbSheet: 1 }, '');
        pushed = true;
      },
      close: close
    };
  }
  // Per browser tab: the guest's own photo and, on the operator's phone, its remote link.
  function recall(key) { try { return JSON.parse(sessionStorage.getItem('pb-' + key)); } catch (e) { return null; } }
  function remember(key, value) {
    try {
      if (value == null) sessionStorage.removeItem('pb-' + key); else sessionStorage.setItem('pb-' + key, JSON.stringify(value));
    } catch (e) {}
  }
  function here() { return location.pathname + location.search; }
  // Fills the remembered links into the tab bar and everything else that leads to the same page.
  // Without one the entry is as the server sent it, also when the page returns from the browser's cache.
  function tabs() {
    var body = document.body, nav = document.getElementById('tabs');
    if (body.classList.contains('link-dead')) {
      ['photo', 'remote'].forEach(function (k) { var m = recall(k); if (m && m.href === here()) remember(k, null); });
    }
    if (!nav) return;
    ['photo', 'remote'].forEach(function (kind) {
      var current = nav.querySelector('[data-tab="' + kind + '"][aria-current]');
      // Guests get their remote link from the server on every page; a remembered one could be outdated.
      var keep = kind === 'photo' || body.dataset.operator === 'true';
      if (current && keep && !current.dataset.gone) remember(kind, { href: here(), thumb: body.dataset.thumb });
      var m = recall(kind);
      document.querySelectorAll('[data-tab="' + kind + '"]').forEach(function (a) {
        if (!a.pbSent) a.pbSent = { href: a.getAttribute('href'), hidden: a.hidden };
        if (a !== current && !a.dataset.off) {
          var href = m ? m.href : a.pbSent.href;
          if (href) a.href = href; else a.removeAttribute('href');
          a.hidden = m ? false : a.pbSent.hidden;
        }
        var ico = a.querySelector('.tab-ico'), old = ico && ico.querySelector('img');
        if (old) old.remove();
        if (!ico || !m || !m.thumb) return;
        var img = document.createElement('img');
        img.alt = '';
        img.src = m.thumb;
        img.onerror = function () { img.remove(); };
        ico.appendChild(img);
      });
    });
    nav.hidden = nav.querySelectorAll('.tab:not([hidden])').length < 2;
    body.classList.toggle('has-tabs', !nav.hidden);
  }
  // Opened by address: change to the booth's name once this phone has found the same booth under it.
  // What the browser tab remembers belongs to the address, so it travels along behind the '#'.
  var KEPT = ['photo', 'remote', 'ticket', 'visits'], CARRY = '#pb=';
  function isPath(p) { return typeof p === 'string' && /^\/(?![\/\\])[\x21-\x7e]*$/.test(p); }
  (function unpack() {
    if (location.hash.indexOf(CARRY) !== 0) return;
    var parts = location.hash.slice(CARRY.length).split('&'), kept = {};
    try { kept = JSON.parse(decodeURIComponent(parts[0])) || {}; } catch (e) {}
    ['photo', 'remote'].forEach(function (k) {
      var m = kept[k];
      if (m && isPath(m.href)) remember(k, { href: m.href, thumb: isPath(m.thumb) ? m.thumb : undefined });
    });
    if (/^[\w-]{8,64}$/.test(kept.ticket)) remember('ticket', kept.ticket);
    if (Array.isArray(kept.visits)) remember('visits', kept.visits.filter(isPath));
    history.replaceState(history.state, '', here() + (parts[1] ? '#' + parts[1] : ''));
  })();
  function useName() {
    var name = document.body.dataset.name, busy = false, found = false, since = Date.now();
    if (!name || !window.AbortController) return;
    function target(path) {
      var at = path.split('#'), kept = {};
      KEPT.forEach(function (k) { var v = recall(k); if (v != null) kept[k] = k === 'visits' ? v.slice(-10) : v; });
      return 'http://' + name + at[0] + CARRY + encodeURIComponent(JSON.stringify(kept)) + (at[1] ? '&' + at[1] : '');
    }
    var limit = new AbortController();
    setTimeout(function () { limit.abort(); }, 8000);
    document.addEventListener('pointerdown', function () { busy = true; }, { once: true, capture: true });
    fetch('http://' + name + '/hello', { cache: 'no-store', signal: limit.signal })
      .then(function (r) { return r.text(); })
      .then(function (id) {
        found = id === document.body.dataset.booth;
        // Not under the finger of a guest who already uses the page: then with the next link.
        if (found && !busy && Date.now() - since < 2500) location.replace(target(here() + location.hash));
      })
      .catch(function () {});
    document.addEventListener('click', function (e) {
      var a = e.target.closest && e.target.closest('a[data-tab]'), path = a && a.getAttribute('href');
      if (!found || !isPath(path) || e.defaultPrevented || e.ctrlKey || e.metaKey || e.shiftKey) return;
      e.preventDefault();
      location.href = target(path);
    });
  }
  // Going back returns to the same place; browsers only do that for the page itself, not for the scroller.
  function keepPlace() {
    var box = document.getElementById('scroller'), nav = performance.getEntriesByType && performance.getEntriesByType('navigation')[0];
    if (!box) return;
    var y = (recall('places') || {})[here()];
    if (nav && (nav.type === 'back_forward' || nav.type === 'reload') && y) box.scrollTop = y;
    window.addEventListener('pagehide', function () {
      var places = recall('places') || {}, known = Object.keys(places);
      if (known.length > 30) delete places[known[0]];
      places[here()] = Math.round(box.scrollTop);
      remember('places', places);
    });
  }
  document.addEventListener('DOMContentLoaded', tabs);
  document.addEventListener('DOMContentLoaded', keepPlace);
  document.addEventListener('DOMContentLoaded', useName);
  window.addEventListener('pageshow', function (e) { if (e.persisted) tabs(); });
  function restart(el, cls) { el.classList.remove(cls); void el.offsetWidth; el.classList.add(cls); }
  return { reduced: reduced, icon: icon, t: t, buzz: buzz, toast: toast, added: added, develop: develop, reveal: reveal, confetti: confetti, done: done, restart: restart, sheet: sheet, recall: recall, remember: remember, here: here, tabs: tabs };
})();
