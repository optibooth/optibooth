(function () {
  var D = document.body.dataset;
  var Q = D.q || '';
  var MAX_BYTES = Number(D.maxBytes) || Infinity;
  var ERRORS = {
    too_large: PB.t('js.frames.too_large', D.maxSide, D.maxMp),
    file_too_large: PB.t('js.frames.file_too_large', D.maxMb)
  };
  ['invalid_image', 'invalid_size', 'incomplete_body', 'busy', 'disabled'].forEach(function (e) { ERRORS[e] = PB.t('js.frames.' + e); });
  var ICON = { check: PB.icon('checkCircle'), trash: PB.icon('trash'), none: PB.icon('noFrame'), badge: PB.icon('check'), alert: PB.icon('alert') };
  var el = function (id) { return document.getElementById(id); };
  var fileInput = el('frameFile'), nameInput = el('frameName'), btn = el('uploadBtn'), st = el('status');
  var drop = el('drop'), bar = el('progress'), list = el('frameList'), rows = el('uploadList'), previewUrl = null;
  var btnText = btn.querySelector('span'), TEXT_UPLOAD = btnText.textContent, TEXT_ACTIVATE = el('activateText').textContent;
  var queue = [], total = 0, uploading = false;
  var cards = Object.create(null), loading = false, again = null, loadError = '';

  function httpError(status) {
    var e = new Error(status === 401 ? PB.t('js.frames.unauthorized') : 'HTTP ' + status);
    e.status = status;
    return e;
  }
  function setStatus(text, err) { st.className = 'status' + (err ? ' err' : ''); st.textContent = text || ''; if (err) PB.restart(st, 'shake'); }
  function fmtSize(b) { return b > 1048576 ? (b / 1048576).toLocaleString(document.documentElement.lang, { minimumFractionDigits: 1, maximumFractionDigits: 1 }) + ' MB' : Math.max(1, Math.round(b / 1024)) + ' KB'; }

  // Adds the page's access query (data-q: "?token=…" or empty) to a request.
  function url(path, params) {
    var q = [Q.replace(/^\?/, ''), params || ''].filter(Boolean).join('&');
    return path + (q ? '?' + q : '');
  }
  function frameName(file) { return file.name.replace(/\.[^.]+$/, '').replace(/[_-]+/g, ' ').slice(0, 40); }

  // One file: preview and editable name. Several: names from the files, one result row per file.
  function pick(picked) {
    var all = Array.prototype.slice.call(picked || []);
    if (!all.length) return;
    if (uploading) { PB.toast(ERRORS.busy, true); return; }
    var many = all.length > 1;
    if (!many && all[0].size > MAX_BYTES) { setStatus(ERRORS.file_too_large, true); return; }
    setStatus('');
    rows.innerHTML = '';
    rows.hidden = !many;
    queue = [];
    all.forEach(function (file) {
      var item = { file: file, row: many ? addRow(file) : null };
      if (file.size > MAX_BYTES) setRow(item, 'err', ERRORS.file_too_large);
      else queue.push(item);
    });
    total = all.length;
    if (!queue.length) { resetPicker(); return; }
    if (previewUrl) URL.revokeObjectURL(previewUrl);
    previewUrl = URL.createObjectURL(queue[0].file);
    el('dropImg').src = previewUrl;
    el('dropName').textContent = many ? PB.t('js.frames.files', total) : all[0].name;
    el('dropSize').textContent = fmtSize(all.reduce(function (sum, f) { return sum + f.size; }, 0));
    el('dropEmpty').hidden = true;
    el('dropPreview').hidden = false;
    PB.restart(el('dropPreview'), 'rise');
    showMany(many);
    if (!many && !nameInput.value) nameInput.value = frameName(all[0]);
    btn.disabled = false;
  }
  function showMany(many) {
    el('nameField').hidden = many;
    btnText.textContent = many ? PB.t('js.frames.upload_many', queue.length) : TEXT_UPLOAD;
    el('activateText').textContent = many ? PB.t('js.frames.activate_last') : TEXT_ACTIVATE;
  }
  function addRow(file) {
    var li = document.createElement('li'), ico = document.createElement('span'), body = document.createElement('div');
    var name = document.createElement('strong'), state = document.createElement('small');
    ico.className = 'up-ico';
    ico.setAttribute('aria-hidden', 'true');
    name.textContent = name.title = file.name;
    state.textContent = fmtSize(file.size);
    body.appendChild(name);
    body.appendChild(state);
    li.appendChild(ico);
    li.appendChild(body);
    rows.appendChild(li);
    return { li: li, ico: ico, state: state };
  }
  function setRow(item, cls, text) {
    if (!item.row) return;
    item.row.li.className = cls;
    item.row.ico.innerHTML = cls === 'ok' ? ICON.badge : cls === 'err' ? ICON.alert : '';
    item.row.state.textContent = text;
  }
  fileInput.addEventListener('change', function () { pick(fileInput.files); });

  // Files may be dropped anywhere; left to the browser, a miss would open the file instead of this page.
  function hasFiles(e) { return !!e.dataTransfer && Array.prototype.indexOf.call(e.dataTransfer.types || [], 'Files') >= 0; }
  ['dragenter', 'dragover'].forEach(function (t) {
    document.addEventListener(t, function (e) {
      if (!hasFiles(e)) return;
      e.preventDefault();
      e.dataTransfer.dropEffect = 'copy';
      drop.classList.add('over');
    });
  });
  document.addEventListener('dragleave', function (e) { if (!e.relatedTarget) drop.classList.remove('over'); });
  document.addEventListener('drop', function (e) {
    drop.classList.remove('over');
    if (!hasFiles(e)) return;
    e.preventDefault();
    pick(e.dataTransfer.files);
  });

  function setBar(share) { bar.style.transform = 'scaleX(' + share + ')'; }
  function setUploading(on) { uploading = on; fileInput.disabled = on; btn.disabled = on || !queue.length; }
  function resetPicker() {
    fileInput.value = ''; nameInput.value = ''; queue = []; btn.disabled = true;
    el('dropEmpty').hidden = false; el('dropPreview').hidden = true;
    showMany(false);
    setBar(0);
  }
  function celebrate() {
    var r = btn.getBoundingClientRect();
    PB.confetti({ x: r.left + r.width / 2, y: r.top });
  }

  // done(error, data): error is null or { text, unauthorized }.
  function send(file, name, activate, onProgress, done) {
    var xhr = new XMLHttpRequest();
    xhr.open('POST', url('/frames/upload', 'name=' + encodeURIComponent(name) + '&activate=' + (activate ? '1' : '0')));
    xhr.upload.onprogress = function (e) { if (e.lengthComputable) onProgress(e.loaded / e.total); };
    xhr.onload = function () {
      var data = {};
      try { data = JSON.parse(xhr.responseText) || {}; } catch (e) {}
      if (data.ok) done(null, data);
      else if (xhr.status === 401) done({ text: PB.t('js.frames.unauthorized'), unauthorized: true });
      else done({ text: ERRORS[data.error] || PB.t('js.frames.upload_failed') });
    };
    xhr.onerror = function () { done({ text: PB.t('js.frames.network_error') }); };
    xhr.send(file);
  }

  function uploadOne() {
    setStatus(PB.t('js.frames.uploading'));
    send(queue[0].file, nameInput.value.trim(), el('activateNow').checked, setBar, function (error, data) {
      if (error) {
        setStatus(error.text, true);
        setBar(0);
        setUploading(false);
        if (!error.unauthorized) refresh();
        return;
      }
      setStatus('');
      PB.toast(PB.t('js.frames.saved', data.label));
      celebrate();
      resetPicker();
      setUploading(false);
      load([data.id]);
    });
  }

  // Strictly one after the other. Nothing is activated on the way: the booth switches once, at the
  // end, to the last frame that made it.
  function uploadMany() {
    var items = queue, activate = el('activateNow').checked, saved = [];
    function next(i) {
      if (i === items.length) { finish(); return; }
      var item = items[i];
      setStatus(PB.t('js.frames.uploading_count', i + 1, items.length));
      setRow(item, 'now', PB.t('js.frames.uploading'));
      send(item.file, frameName(item.file).trim(), false, function (share) { setBar((i + share) / items.length); }, function (error, data) {
        if (error && error.unauthorized) {
          items.slice(i).forEach(function (rest) { setRow(rest, 'err', PB.t('js.frames.not_uploaded')); });
          end();
          setStatus(error.text, true);
          return;
        }
        if (error) setRow(item, 'err', error.text);
        else { saved.push(data); setRow(item, 'ok', PB.t('js.frames.uploaded')); }
        setBar((i + 1) / items.length);
        next(i + 1);
      });
    }
    function end() { resetPicker(); setUploading(false); }
    function finish() {
      var summary = PB.t('js.frames.uploaded_count', saved.length, total), last = saved[saved.length - 1];
      var ids = saved.map(function (d) { return d.id; });
      setStatus(summary, saved.length < total);
      if (saved.length === total) celebrate();
      if (!last || !activate) {
        if (last) PB.toast(summary);
        end();
        load(ids);
        return;
      }
      post('/frames/select/' + encodeURIComponent(last.id))
        .then(function () { PB.toast(PB.t('js.frames.now_active', last.label)); return true; })
        .catch(function (e) { setStatus(PB.t('js.frames.activate_failed', e.message), true); return e.status !== 401; })
        .then(function (reload) { end(); if (reload) load(ids); });
    }
    next(0);
  }

  btn.addEventListener('click', function () {
    if (uploading) return;
    if (!queue.length) { setStatus(PB.t('js.frames.pick_first'), true); return; }
    setUploading(true);
    if (rows.hidden) uploadOne(); else uploadMany();
  });

  function post(path) {
    return fetch(url(path), { method: 'POST' }).then(function (r) { if (!r.ok) throw httpError(r.status); });
  }

  function preview(f) {
    var prev = document.createElement('div');
    prev.className = 'frame-prev';
    if (f.hasPreview) {
      var img = document.createElement('img');
      img.alt = '';
      img.loading = 'lazy';
      img.draggable = false; // a dragged picture counts as a file and would be picked for upload
      img.src = url('/frames/preview/' + encodeURIComponent(f.id));
      prev.appendChild(img);
    } else prev.innerHTML = ICON.none;
    return prev;
  }

  // [prev]: picture of the card this one replaces (kept, so it does not blink).
  function card(f, i, highlight, prev) {
    var c = document.createElement('div');
    c.className = 'frame-card' + (f.active ? ' active' : '');
    c.style.setProperty('--i', String(i));
    c.appendChild(prev || preview(f));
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
          .then(function () { act.disabled = false; PB.buzz(15); PB.toast(PB.t('js.frames.now_active', f.label)); load(); })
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

  // Touches only cards that changed, so a refresh of an unchanged list is invisible.
  function render(items, highlight) {
    var next = Object.create(null), fresh = 0;
    var nodes = items.map(function (f) {
      var old = cards[f.id], sig = JSON.stringify(f), node = old && old.node;
      if (!old || old.sig !== sig) {
        var prev = old && old.preview === f.hasPreview ? node.querySelector('.frame-prev') : null;
        node = card(f, old ? 0 : fresh++, highlight.indexOf(f.id) >= 0, prev);
      }
      next[f.id] = { sig: sig, node: node, preview: f.hasPreview };
      return node;
    });
    Array.prototype.slice.call(list.children).forEach(function (n) { if (nodes.indexOf(n) < 0) n.remove(); });
    nodes.forEach(function (n, i) {
      if (list.children[i] === n) return;
      if (cards[items[i].id]) n.classList.add('still');
      list.insertBefore(n, list.children[i] || null);
    });
    cards = next;
    list.removeAttribute('aria-busy');
    el('frameCount').textContent = String(items.length);
  }

  // One request at a time; a load asked for meanwhile follows, because it may be about a newer state.
  // [quiet]: background refresh, only reports a lost access.
  function load(highlight, quiet) {
    if (loading) { again = (again || []).concat(highlight || []); return; }
    loading = true;
    fetch(url('/frames/list'))
      .then(function (r) { if (!r.ok) throw httpError(r.status); return r.json(); })
      .then(function (items) {
        render(items, highlight || []);
        if (loadError && st.textContent === loadError) setStatus('');
        loadError = '';
      })
      .catch(function (e) {
        if (quiet && e.status !== 401) return;
        loadError = PB.t('js.frames.load_failed', e.message);
        setStatus(loadError, true);
      })
      .then(function () {
        loading = false;
        var ids = again;
        again = null;
        if (ids) load(ids);
      });
  }
  // Frames may have been changed on another device while this page was in the background.
  function refresh() { if (!uploading && !loading && !document.hidden) load(null, true); }
  document.addEventListener('visibilitychange', refresh);
  window.addEventListener('focus', refresh);
  load();
})();
