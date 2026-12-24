(function () {
  var Q = document.body.dataset.q || '';
  var STATES = ['ready', 'countdown', 'paused', 'capturing', 'busy', 'no_camera', 'offline', 'revoked'];
  var HINTS = ['ready', 'busy', 'paused'];
  function stateText(st) { return PB.t('js.remote.' + (STATES.indexOf(st) >= 0 ? st : 'offline')); }
  function hintText(st) { return HINTS.indexOf(st) >= 0 ? PB.t('js.remote.hint_' + st) : ''; }
  var TONE = { ready: 'ok', countdown: 'active', capturing: 'active', paused: 'active' };
  var el = function (id) { return document.getElementById(id); };
  var shutter = el('shutter'), num = el('shutterNum'), icon = el('shutterIcon'), aperture = el('shutterAperture'), ring = el('ring');
  var ticket = null, timer = null, stopped = false, sending = false, lastResult = '', lastCount = null, lastState = '', lastText = '', lastCamera = null;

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

  function render(s) {
    var st = s.state;
    document.body.setAttribute('data-state', st);
    var text = stateText(st);
    if ((st === 'capturing' || st === 'countdown') && s.total > 1 && s.shot > 0) text = PB.t('js.remote.shot', s.shot, s.total);
    var label = el('statusText');
    if (text !== lastText) { label.textContent = text; PB.restart(label, 'swap'); lastText = text; }
    el('status').setAttribute('data-tone', TONE[st] || (st === 'busy' ? 'idle' : 'error'));
    el('hint').textContent = hintText(st);
    renderShots(s);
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
    lastState = st;
    shutter.disabled = st !== 'ready' || sending;
    shutter.classList.toggle('live', st === 'countdown' || st === 'capturing' || st === 'paused');
    renderResult(s.result);
    renderCamera(s.camera);
  }

  function renderResult(r) {
    var key = r ? r.state + '|' + (r.thumb || '') : '';
    if (key === lastResult) return;
    lastResult = key;
    var box = el('result'), photo = el('resultPhoto'), img = el('resultImg');
    if (!r || r.state === 'pending') { box.hidden = true; return; }
    box.hidden = false;
    PB.restart(box, 'result');
    el('resultError').hidden = r.state !== 'failed';
    var hasPhoto = r.state === 'done' && !!r.thumb;
    photo.hidden = !hasPhoto;
    el('resultLinkRow').hidden = !(r.state === 'done' && r.share);
    if (r.share) el('resultLink').href = r.share;
    if (hasPhoto) {
      img.classList.remove('loaded');
      photo.classList.remove('loaded');
      img.src = r.thumb;
      PB.develop(img, function () {
        var rect = img.getBoundingClientRect();
        PB.confetti({ x: rect.left + rect.width / 2, y: rect.top + rect.height / 2 });
      });
    }
    if (r.state === 'done') PB.buzz([30, 60, 30]);
    if (r.state === 'failed') PB.restart(el('resultError'), 'shake');
    setTimeout(function () { box.scrollIntoView({ behavior: PB.reduced ? 'auto' : 'smooth', block: 'nearest' }); }, 150);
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

  function revoke() {
    stopped = true;
    clearTimeout(timer);
    render({ state: 'revoked' });
  }

  function poll() {
    var url = '/remote/status' + Q + (ticket ? '&ticket=' + encodeURIComponent(ticket) : '');
    fetch(url, { cache: 'no-store' })
      .then(function (r) {
        if (r.status === 401 || r.status === 403) { revoke(); return null; }
        if (!r.ok) throw new Error(String(r.status));
        return r.json();
      })
      .then(function (s) {
        if (!s) return;
        render(s);
        var active = s.state === 'countdown' || s.state === 'capturing' || s.state === 'paused' ||
          (s.result && s.result.state === 'pending');
        schedule(active ? 300 : 1500);
      })
      .catch(function () { render({ state: 'offline' }); schedule(3000); });
  }

  shutter.addEventListener('click', function () {
    if (shutter.disabled || sending) return;
    sending = true;
    shutter.disabled = true;
    PB.restart(shutter, 'pressed');
    PB.buzz(30);
    fetch('/remote/trigger' + Q, { method: 'POST', cache: 'no-store' })
      .then(function (r) {
        if (r.status === 401 || r.status === 403) { revoke(); return null; }
        return r.json();
      })
      .then(function (d) {
        sending = false;
        if (d && d.ok) ticket = d.ticket;
        else if (d) {
          PB.restart(shutter, 'shake');
          PB.buzz([40, 40, 40]);
          if (d.error === 'cooldown') PB.toast(PB.t('js.remote.cooldown'), true);
        }
        if (!stopped) poll();
      })
      .catch(function () { sending = false; PB.restart(shutter, 'shake'); render({ state: 'offline' }); schedule(2000); });
  });

  document.addEventListener('visibilitychange', function () {
    if (!document.hidden && !stopped) poll();
  });
  poll();
})();
