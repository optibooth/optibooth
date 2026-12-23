(function () {
  var D = document.body.dataset;
  var MAX_BYTES = Number(D.maxBytes) || Infinity;
  var ERRORS = {
    too_large: PB.t('js.frames.too_large', D.maxSide, D.maxMp),
    file_too_large: PB.t('js.frames.file_too_large', D.maxMb)
  };
  ['invalid_image', 'invalid_size', 'incomplete_body', 'busy', 'disabled'].forEach(function (e) { ERRORS[e] = PB.t('js.frames.' + e); });
  var ICON = { check: PB.icon('checkCircle'), trash: PB.icon('trash'), none: PB.icon('noFrame'), badge: PB.icon('check') };
  var el = function (id) { return document.getElementById(id); };
  var fileInput = el('frameFile'), nameInput = el('frameName'), btn = el('uploadBtn'), st = el('status');
  var drop = el('drop'), bar = el('progress'), list = el('frameList'), previewUrl = null;

  function httpError(status) { return new Error(status === 401 ? PB.t('js.frames.unauthorized') : 'HTTP ' + status); }
  function setStatus(text, err) { st.className = 'status' + (err ? ' err' : ''); st.textContent = text || ''; if (err) PB.restart(st, 'shake'); }
  function fmtSize(b) { return b > 1048576 ? (b / 1048576).toLocaleString(document.documentElement.lang, { minimumFractionDigits: 1, maximumFractionDigits: 1 }) + ' MB' : Math.max(1, Math.round(b / 1024)) + ' KB'; }

  function pick(file) {
    if (!file) return;
    if (file.size > MAX_BYTES) { setStatus(ERRORS.file_too_large, true); return; }
    setStatus('');
    if (previewUrl) URL.revokeObjectURL(previewUrl);
    previewUrl = URL.createObjectURL(file);
    el('dropImg').src = previewUrl;
    el('dropName').textContent = file.name;
    el('dropSize').textContent = fmtSize(file.size);
    el('dropEmpty').hidden = true;
    el('dropPreview').hidden = false;
    PB.restart(el('dropPreview'), 'rise');
    if (!nameInput.value) nameInput.value = file.name.replace(/\.[^.]+$/, '').replace(/[_-]+/g, ' ').slice(0, 40);
    btn.disabled = false;
    btn._file = file;
  }
  fileInput.addEventListener('change', function () { pick(fileInput.files && fileInput.files[0]); });
  ['dragenter', 'dragover'].forEach(function (t) { drop.addEventListener(t, function (e) { e.preventDefault(); drop.classList.add('over'); }); });
  ['dragleave', 'drop'].forEach(function (t) { drop.addEventListener(t, function (e) { e.preventDefault(); drop.classList.remove('over'); }); });
  drop.addEventListener('drop', function (e) { var f = e.dataTransfer && e.dataTransfer.files[0]; if (f) pick(f); });

  function resetPicker() {
    fileInput.value = ''; nameInput.value = ''; btn._file = null; btn.disabled = true;
    el('dropEmpty').hidden = false; el('dropPreview').hidden = true;
    bar.style.transform = 'scaleX(0)';
  }

  btn.addEventListener('click', function () {
    var file = btn._file;
    if (!file) { setStatus(PB.t('js.frames.pick_first'), true); return; }
    btn.disabled = true;
    setStatus(PB.t('js.frames.uploading'));
    var activate = el('activateNow').checked ? '1' : '0';
    var xhr = new XMLHttpRequest();
    xhr.open('POST', '/frames/upload?name=' + encodeURIComponent(nameInput.value.trim()) + '&activate=' + activate);
    xhr.withCredentials = true;
    xhr.upload.onprogress = function (e) { if (e.lengthComputable) bar.style.transform = 'scaleX(' + (e.loaded / e.total) + ')'; };
    xhr.onload = function () {
      var data = {};
      try { data = JSON.parse(xhr.responseText); } catch (e) {}
      if (data.ok) {
        setStatus('');
        PB.toast(PB.t('js.frames.saved', data.label));
        var r = btn.getBoundingClientRect();
        PB.confetti({ x: r.left + r.width / 2, y: r.top });
        resetPicker();
        load(data.id);
      } else {
        setStatus(xhr.status === 401 ? PB.t('js.frames.unauthorized') : ERRORS[data.error] || PB.t('js.frames.upload_failed'), true);
        btn.disabled = false;
        bar.style.transform = 'scaleX(0)';
      }
    };
    xhr.onerror = function () { setStatus(PB.t('js.frames.network_error'), true); btn.disabled = false; bar.style.transform = 'scaleX(0)'; };
    xhr.send(file);
  });

  function post(path) {
    return fetch(path, { method: 'POST', credentials: 'same-origin' }).then(function (r) { if (!r.ok) throw httpError(r.status); });
  }

  function card(f, i, highlight) {
    var c = document.createElement('div');
    c.className = 'frame-card' + (f.active ? ' active' : '');
    c.style.setProperty('--i', String(i));
    var prev = document.createElement('div');
    prev.className = 'frame-prev';
    if (f.hasPreview) {
      var img = document.createElement('img');
      img.alt = '';
      img.loading = 'lazy';
      img.src = '/frames/preview/' + encodeURIComponent(f.id);
      prev.appendChild(img);
    } else prev.innerHTML = ICON.none;
    c.appendChild(prev);
    if (f.active) {
      var b = document.createElement('span');
      b.className = 'badge';
      b.innerHTML = ICON.badge + '<span>' + PB.t('js.frames.active') + '</span>';
      c.appendChild(b);
    }
    var body = document.createElement('div');
    body.className = 'frame-body';
    var label = document.createElement('span');
    label.className = 'frame-label';
    label.textContent = f.label;
    label.title = f.label;
    body.appendChild(label);
    if (!f.active) {
      var act = document.createElement('button');
      act.type = 'button';
      act.className = 'icon-btn go';
      act.setAttribute('aria-label', PB.t('js.frames.activate') + ': ' + f.label);
      act.title = PB.t('js.frames.activate');
      act.innerHTML = ICON.check;
      act.addEventListener('click', function () {
        act.disabled = true;
        post('/frames/select/' + encodeURIComponent(f.id))
          .then(function () { PB.buzz(15); PB.toast(PB.t('js.frames.now_active', f.label)); load(); })
          .catch(function (e) { act.disabled = false; setStatus(PB.t('js.frames.activate_failed', e.message), true); });
      });
      body.appendChild(act);
    }
    if (f.custom) {
      var del = document.createElement('button');
      del.type = 'button';
      del.className = 'icon-btn danger';
      del.setAttribute('aria-label', PB.t('js.frames.delete') + ': ' + f.label);
      del.title = PB.t('js.frames.delete');
      del.innerHTML = ICON.trash;
      del.addEventListener('click', function () {
        if (!confirm(PB.t('js.frames.delete_confirm', f.label))) return;
        del.disabled = true;
        post('/frames/delete/' + encodeURIComponent(f.id))
          .then(function () { c.classList.add('leaving'); setTimeout(load, 380); PB.toast(PB.t('js.frames.deleted')); })
          .catch(function (e) { del.disabled = false; setStatus(PB.t('js.frames.delete_failed', e.message), true); });
      });
      body.appendChild(del);
    }
    c.appendChild(body);
    if (highlight) c.classList.add('pop');
    return c;
  }

  function load(highlightId) {
    return fetch('/frames/list', { credentials: 'same-origin' })
      .then(function (r) { if (!r.ok) throw httpError(r.status); return r.json(); })
      .then(function (items) {
        list.innerHTML = '';
        list.removeAttribute('aria-busy');
        items.forEach(function (f, i) { list.appendChild(card(f, i, f.id === highlightId)); });
        el('frameCount').textContent = String(items.length);
      })
      .catch(function (e) { setStatus(PB.t('js.frames.load_failed', e.message), true); });
  }
  load();
})();
