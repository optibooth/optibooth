(function () {
  var data = document.body.dataset;
  var photo = document.getElementById('openViewer'), img = document.getElementById('previewImg');
  var shareBtn = document.getElementById('shareBtn'), downloadBtn = document.getElementById('downloadBtn');
  var glow = document.querySelector('.glow');
  var isVideo = data.video === 'true';
  // Opened from the gallery it may be anybody's: "my photo" stays the guest's own.
  var mine = PB.recall('photo');
  if ((PB.recall('visits') || []).indexOf(PB.here()) >= 0 && !(mine && mine.href === PB.here())) {
    var tab = document.querySelector('.tab[data-tab="photo"]');
    tab.removeAttribute('aria-current');
    tab.hidden = true;
  }
  if (glow) PB.develop(glow, function () { if (photo) photo.style.setProperty('--r', glow.naturalWidth / glow.naturalHeight); });
  if (img) PB.develop(img, function () {
    var key = 'pb-confetti-' + data.key;
    try {
      if (sessionStorage.getItem(key)) return;
      sessionStorage.setItem(key, '1');
    } catch (e) {}
    setTimeout(function () {
      var r = img.getBoundingClientRect();
      PB.confetti({ x: r.left + r.width / 2, y: r.top + r.height * 0.45 });
      PB.buzz([20, 40, 20]);
    }, 650);
  });
  if (photo) photo.addEventListener('click', function () {
    PB.viewer.open([{ thumb: img.currentSrc || img.src, full: data.full, dl: downloadBtn.href }], 0, function () { return img; });
  });
  downloadBtn.addEventListener('click', function () { PB.buzz(25); PB.done(downloadBtn, PB.t('js.share.download_started')); });

  // The booth serves plain HTTP on the LAN, so there is no secure context and therefore no Web
  // Share. Android saves downloads straight into the gallery's Downloads album; iOS Safari would
  // put them into the Files app instead, so iOS gets its native long-press "Add to Photos".
  var ios = /iP(hone|ad|od)/.test(navigator.userAgent) || (navigator.platform === 'MacIntel' && navigator.maxTouchPoints > 1);
  if (ios && !window.isSecureContext && isVideo) {
    // Safari's own player has "Save Video" in its share menu.
    var open = document.createElement('a');
    open.className = 'btn btn-primary';
    open.href = data.full;
    open.target = '_blank';
    open.rel = 'noopener';
    open.innerHTML = PB.icon('photos') + '<span>' + PB.t('js.share.save_to_photos') + '</span>';
    document.getElementById('actions').insertBefore(open, downloadBtn);
    document.getElementById('actions').classList.add('dual');
    downloadBtn.classList.replace('btn-primary', 'btn-secondary');
    downloadBtn.querySelector('span').textContent = PB.t('js.share.as_file');
    return;
  }
  if (ios && !window.isSecureContext) {
    var sheet = document.getElementById('saveSheet'), saveImg = document.getElementById('saveImg');
    var photosBtn = document.createElement('button');
    photosBtn.type = 'button';
    photosBtn.id = 'photosBtn';
    photosBtn.className = 'btn btn-primary';
    photosBtn.innerHTML = PB.icon('photos') + '<span>' + PB.t('js.share.save_to_photos') + '</span>';
    document.getElementById('actions').insertBefore(photosBtn, downloadBtn);
    document.getElementById('actions').classList.add('dual');
    downloadBtn.classList.replace('btn-primary', 'btn-secondary');
    downloadBtn.querySelector('span').textContent = PB.t('js.share.as_file');
    var lastFocus = null;
    photosBtn.addEventListener('click', function () {
      PB.buzz(15);
      lastFocus = document.activeElement;
      saveImg.src = data.full;
      sheet.hidden = false;
      document.documentElement.classList.add('viewer-lock');
      document.getElementById('saveClose').focus();
    });
    function closeSheet() {
      sheet.hidden = true;
      document.documentElement.classList.remove('viewer-lock');
      if (lastFocus) lastFocus.focus();
    }
    document.getElementById('saveClose').addEventListener('click', closeSheet);
    sheet.addEventListener('click', function (e) { if (e.target === sheet) closeSheet(); });
    document.addEventListener('keydown', function (e) { if (e.key === 'Escape' && !sheet.hidden) closeSheet(); });
    return;
  }

  // Native share sheet only where the browser really supports sharing files
  // (secure context + Web Share Level 2). Otherwise the download stays the primary action.
  if (!window.isSecureContext || !navigator.share || !navigator.canShare) return;
  fetch(data.full)
    .then(function (r) { if (!r.ok) throw new Error(String(r.status)); return r.blob(); })
    .then(function (blob) {
      var file = new File([blob], data.name, { type: blob.type || data.mime });
      if (!navigator.canShare({ files: [file] })) return;
      shareBtn.hidden = false;
      downloadBtn.classList.replace('btn-primary', 'btn-secondary');
      document.getElementById('actions').classList.add('dual');
      shareBtn.addEventListener('click', function () {
        PB.buzz(15);
        navigator.share({ files: [file], title: 'Optibooth' }).catch(function (e) {
          if (!e || e.name !== 'AbortError') downloadBtn.click();
        });
      });
    })
    .catch(function () {});
})();
