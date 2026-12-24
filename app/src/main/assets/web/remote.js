(function () {
  var Q = document.body.dataset.q || '';
  var STATES = ['ready', 'countdown', 'paused', 'capturing', 'other', 'busy', 'no_camera', 'offline', 'revoked'];
  var HINTS = ['ready', 'busy', 'paused', 'other'];
  function stateText(st) { return PB.t('js.remote.' + (STATES.indexOf(st) >= 0 ? st : 'offline')); }
  function hintText(st) { return HINTS.indexOf(st) >= 0 ? PB.t('js.remote.hint_' + st) : ''; }
  var TONE = { ready: 'ok', countdown: 'active', capturing: 'active', paused: 'active' };
  var el = function (id) { return document.getElementById(id); };
  var shutter = el('shutter'), num = el('shutterNum'), icon = el('shutterIcon'), aperture = el('shutterAperture'), ring = el('ring');
  var ticket = PB.recall('ticket'), timer = null, stopped = false, sending = false, lastResult = '', lastCount = null, lastState = '', lastText = '', lastCamera = null;

  function renderShots(s) {
    var box = el('shots');
    var show = s.total > 1 && (s.state === 'countdown' || s.state === 'capturing' || s.state === 'paused');
    box.hidden = !show;
    if (!show) return;
    if (box.children.length !== s.total) {
      box.innerHTML = '';
      for (var i = 0; i < s.total; i++) box.appendChild(document.createElement('i'));
    }
    for (var k = 0; k < box.children.length; k++) {
      box.children[k].className = k + 1 < s.shot ? 'done' : (k + 1 === s.shot ? 'now' : '');
    }
  }

  // Whose session is it? Only the phone that started it counts along, flashes and vibrates.
  var RUNNING = ['countdown', 'paused', 'capturing'], mine = false, running = false;
  function shownState(s) {
    if (s.state === 'offline') return s.state;
    var now = RUNNING.indexOf(s.state) >= 0, pending = !!s.result && s.result.state === 'pending';
    if (now) mine = (running && mine) || sending || pending;
    running = now;
    return now && !mine ? 'other' : s.state;
  }

  function render(s) {
    var st = shownState(s);
    document.body.setAttribute('data-state', st);
    var text = stateText(st);
    if ((st === 'capturing' || st === 'countdown') && s.total > 1 && s.shot > 0) text = PB.t('js.remote.shot', s.shot, s.total);
    var label = el('statusText');
    if (text !== lastText) { label.textContent = text; PB.restart(label, 'swap'); lastText = text; }
    el('status').setAttribute('data-tone', TONE[st] || (st === 'busy' || st === 'other' ? 'idle' : 'error'));
    el('hint').textContent = hintText(st);
    renderShots(st === 'other' ? { total: 0 } : s);
    var counting = (st === 'countdown' || st === 'paused') && s.countdown != null;
    num.hidden = !counting;
    aperture.hidden = st !== 'capturing';
    icon.hidden = counting || st === 'capturing';
    if (counting) {
      if (lastCount !== s.countdown) {
        num.textContent = String(s.countdown);
        PB.restart(num, 'tick');
        if (st === 'countdown') PB.restart(ring, 'tick'); else ring.classList.remove('tick');
        PB.buzz(s.countdown === 1 ? 60 : 20);
      }
      lastCount = s.countdown;
    } else {
      lastCount = null;
      ring.classList.remove('tick');
    }
    if (st === 'capturing' && lastState !== 'capturing' && !PB.reduced) {
      PB.restart(el('flash'), 'go');
      PB.buzz(40);
    }
    // Free again: a short sign for those who waited.
    if (st === 'ready' && lastState === 'other') PB.buzz(60);
    lastState = st;
    shutter.disabled = st !== 'ready' || sending;
    shutter.classList.toggle('live', st === 'countdown' || st === 'capturing' || st === 'paused');
    // Without a connection the finished photo stays; it is not announced again afterwards.
    if (st !== 'offline') renderResult(s.result);
    el('hint').hidden = st === 'ready' && !el('result').hidden;
    renderCamera(s.camera);
    renderIdle(s.idle);
    renderStyle(s, st);
  }

  function renderIdle(idle) {
    var btn = el('wake');
    btn.hidden = !idle;
    if (idle) btn.lastElementChild.textContent = PB.t(idle === 'blackout' ? 'js.remote.wake_blackout' : 'js.remote.wake_attract');
  }

  // Template, frame and look: the same choices as on the booth screen, if the operator allows it.
  var style = null, styleLoading = false, openKind = '', choosing = false;
  var bar = el('styles'), sheet = el('sheet'), sheetBody = el('sheetBody');

  function renderStyle(s, st) {
    // An open sheet stays and says why nothing can be chosen right now.
    var locked = st !== 'ready', note = el('sheetNote');
    sheet.classList.toggle('off', locked);
    note.hidden = !locked;
    note.textContent = locked ? stateText(st) : '';
    if (st === 'offline') { bar.classList.add('off'); return; }
    if (!s.style) { style = null; bar.hidden = true; closeSheet(); return; }
    bar.classList.toggle('off', s.state !== 'ready');
    if ((!style || style.rev !== s.style) && !styleLoading && !choosing) loadStyle();
  }

  function loadStyle() {
    styleLoading = true;
    fetch('/remote/style' + Q, { cache: 'no-store' })
      .then(function (r) { return r.ok ? r.json() : null; })
      .then(function (d) { styleLoading = false; if (d && !choosing) showStyle(d); })
      .catch(function () { styleLoading = false; });
  }

  function chosen(section) { return section.options.filter(function (o) { return o.selected; })[0]; }

  function showStyle(d) {
    style = d;
    if (!sheet.showModal) return; // browser without <dialog>: the shutter works, choosing does not
    bar.innerHTML = '';
    d.sections.forEach(function (section) {
      var b = document.createElement('button'), now = chosen(section);
      b.type = 'button';
      b.className = 'style-btn';
      b.innerHTML = PB.icon(section.kind) + '<span><small></small><strong></strong></span>';
      b.querySelector('small').textContent = section.title;
      b.querySelector('strong').textContent = now ? now.label : '–';
      b.addEventListener('click', function () { if (!bar.classList.contains('off')) openSheet(section.kind); });
      bar.appendChild(b);
    });
    bar.hidden = false;
    if (sheet.open) fillSheet();
  }

  function openSheet(kind) {
    openKind = kind;
    fillSheet();
    if (!sheet.open) {
      sheet.showModal();
      history.pushState({ pbSheet: 1 }, '');
      sheetPushed = true;
    }
    var now = sheetBody.querySelector('[aria-pressed="true"]');
    if (now) now.scrollIntoView({ block: 'center' });
  }

  function closeSheet() { if (sheet.open) sheet.close(); }

  // The phone's back button closes the sheet instead of leaving the page.
  var sheetPushed = false;
  window.addEventListener('popstate', function () { sheetPushed = false; closeSheet(); });
  sheet.addEventListener('close', function () { if (sheetPushed) { sheetPushed = false; history.back(); } });

  function fillSheet() {
    var section = style.sections.filter(function (x) { return x.kind === openKind; })[0];
    if (!section) { closeSheet(); return; }
    el('sheetTitle').textContent = section.title;
    var tiles = section.options.some(function (o) { return o.preview; });
    var group = null, list = null, top = sheetBody.scrollTop;
    sheetBody.innerHTML = '';
    section.options.forEach(function (o) {
      if (!list || (o.group || '') !== group) {
        group = o.group || '';
        if (group) {
          var h = document.createElement('h3');
          h.textContent = group;
          sheetBody.appendChild(h);
        }
        list = document.createElement('div');
        list.className = tiles ? 'tiles' : 'chips';
        sheetBody.appendChild(list);
      }
      list.appendChild(optionButton(section, o, tiles));
    });
    sheetBody.scrollTop = top;
  }

  function optionButton(section, o, tile) {
    var b = document.createElement('button');
    b.type = 'button';
    b.className = tile ? 'tile' : 'chip';
    b.setAttribute('aria-pressed', String(o.selected));
    if (tile) {
      var pic = document.createElement('span');
      pic.className = 'pic';
      if (o.preview) {
        var img = document.createElement('img');
        img.loading = 'lazy';
        img.alt = '';
        img.src = o.preview + '&' + Q.slice(1);
        pic.appendChild(img);
      } else pic.innerHTML = PB.icon(o.id === 'none' ? 'none' : 'look');
      b.appendChild(pic);
    }
    var label = document.createElement('span');
    label.textContent = o.label;
    b.appendChild(label);
    b.addEventListener('click', function () { choose(section.kind, o.id); });
    return b;
  }

  function choose(kind, id) {
    if (choosing || sheet.classList.contains('off')) return;
    choosing = true;
    PB.buzz(20);
    fetch('/remote/style' + Q + '&kind=' + encodeURIComponent(kind) + '&id=' + encodeURIComponent(id), { method: 'POST', cache: 'no-store' })
      .then(function (r) { return r.ok ? r.json() : null; })
      .then(function (d) {
        choosing = false;
        closeSheet();
        if (d) showStyle(d);
        else PB.toast(PB.t('js.remote.busy'), true);
        if (!stopped) poll();
      })
      .catch(function () { choosing = false; closeSheet(); PB.toast(PB.t('js.remote.offline'), true); schedule(500); });
  }

  el('sheetClose').addEventListener('click', closeSheet);
  sheet.addEventListener('click', function (e) { if (e.target === sheet) closeSheet(); });

  el('wake').addEventListener('click', function () {
    PB.buzz(20);
    fetch('/remote/wake' + Q, { method: 'POST', cache: 'no-store' })
      .then(function () { if (!stopped) poll(); })
      .catch(function () { PB.toast(PB.t('js.remote.offline'), true); schedule(500); });
  });

  function renderResult(r) {
    var key = r ? r.state + '|' + (r.thumb || '') : '';
    if (key === lastResult) return;
    lastResult = key;
    var box = el('result'), link = el('resultLink'), photo = el('resultPhoto'), img = el('resultImg');
    if (!r || r.state === 'pending') { box.hidden = true; return; }
    // The photo is in the tab bar from now on; coming back must not announce it again.
    PB.remember('ticket', null);
    box.hidden = false;
    PB.restart(box, 'result');
    el('resultError').hidden = r.state !== 'failed';
    var hasPhoto = r.state === 'done' && !!r.thumb && !!r.share;
    link.hidden = !hasPhoto;
    if (hasPhoto) {
      link.href = r.share;
      PB.remember('photo', { href: r.share, thumb: r.thumb });
      PB.tabs();
      img.classList.remove('loaded');
      photo.classList.remove('loaded');
      img.src = r.thumb;
      PB.develop(img, function () {
        var rect = img.getBoundingClientRect();
        PB.confetti({ x: rect.left + rect.width / 2, y: rect.top + rect.height / 2 });
      });
    }
    // Nothing to show without photo sharing.
    if (r.state === 'done' && !hasPhoto) box.hidden = true;
    if (r.state === 'done') PB.buzz([30, 60, 30]);
    if (r.state === 'failed') PB.restart(el('resultError'), 'shake');
  }

  // Only the operator link gets the camera state.
  function renderCamera(c) {
    var lines = (c && c.warnings || []).map(function (w) { return PB.t('js.remote.warn_' + w); });
    var battery = c && c.battery != null ? PB.t('js.remote.battery', c.battery) : '';
    var key = lines.join('|') + '|' + battery;
    if (key === lastCamera) return;
    lastCamera = key;
    var box = el('camera');
    box.innerHTML = '';
    if (battery) lines.push(battery);
    lines.forEach(function (text, i) {
      var p = document.createElement('p');
      p.textContent = text;
      if (i < lines.length - (battery ? 1 : 0)) p.className = 'warn';
      box.appendChild(p);
    });
    box.hidden = !lines.length;
  }

  function schedule(ms) {
    clearTimeout(timer);
    if (!stopped && !document.hidden) timer = setTimeout(poll, ms);
  }

  // [dead]: the link is void; otherwise the remote is only switched off for now.
  function revoke(dead) {
    stopped = true;
    clearTimeout(timer);
    // A link that no longer works must not come back through the tab bar.
    if (dead) {
      document.querySelector('.tab[data-tab="remote"]').dataset.gone = '1';
      PB.remember('remote', null);
    }
    render({ state: 'revoked' });
  }

  // One lost request is normal in a crowded Wi-Fi; only several in a row mean there is no connection.
  var misses = 0;
  function missed() {
    misses++;
    if (misses >= 3) render({ state: 'offline' });
    schedule(misses >= 3 ? 3000 : 700);
  }

  function poll() {
    var url = '/remote/status' + Q + (ticket ? '&ticket=' + encodeURIComponent(ticket) : '');
    var abort = window.AbortController ? new AbortController() : null;
    var limit = setTimeout(function () { if (abort) abort.abort(); }, 4000);
    fetch(url, { cache: 'no-store', signal: abort ? abort.signal : undefined })
      .then(function (r) {
        if (r.status === 401 || r.status === 403) { revoke(r.status === 401); return null; }
        if (!r.ok) throw new Error(String(r.status));
        return r.json();
      })
      .then(function (s) {
        clearTimeout(limit);
        if (!s || stopped) return;
        misses = 0;
        render(s);
        var active = RUNNING.indexOf(s.state) >= 0 || (s.result && s.result.state === 'pending');
        // The countdown ticks with the booth: ask more often, or its steps come unevenly.
        schedule(s.state === 'countdown' && mine ? 150 : active ? 300 : 1500);
      })
      .catch(function () { clearTimeout(limit); if (!stopped) missed(); });
  }

  shutter.addEventListener('click', function () {
    if (shutter.disabled || sending) return;
    sending = true;
    shutter.disabled = true;
    PB.restart(shutter, 'pressed');
    PB.buzz(30);
    fetch('/remote/trigger' + Q, { method: 'POST', cache: 'no-store' })
      .then(function (r) {
        if (r.status === 401 || r.status === 403) { revoke(r.status === 401); return null; }
        return r.json();
      })
      .then(function (d) {
        sending = false;
        if (d && d.ok) { ticket = d.ticket; PB.remember('ticket', ticket); }
        else if (d) {
          PB.restart(shutter, 'shake');
          PB.buzz([40, 40, 40]);
          if (d.error === 'cooldown') PB.toast(PB.t('js.remote.cooldown'), true);
        }
        if (!stopped) poll();
      })
      .catch(function () { sending = false; PB.restart(shutter, 'shake'); PB.toast(PB.t('js.remote.offline'), true); schedule(500); });
  });

  document.addEventListener('visibilitychange', function () {
    if (!document.hidden && !stopped) poll();
  });
  poll();
})();
