/* Reader UI core: state, bridge, header, tray, overlay layers (sheets / dialogs), snackbar, touch map.
   Talks to MuReaderActivity through window.KRBridge.post(json); native calls KRUI.recv(name, data). */
(function () {
  'use strict';
  var D = document, APP = D.getElementById('app'), KRB = window.KRBridge || null;
  var R = window.R = { H: {}, S: null };

  // ---------------------------------------------------------------- helpers
  R.$ = function (s, r) { return (r || D).querySelector(s); };
  R.$$ = function (s, r) { return Array.prototype.slice.call((r || D).querySelectorAll(s)); };
  R.send = function (o) { try { if (KRB) KRB.post(JSON.stringify(o)); else if (window.__krLog) window.__krLog(o); } catch (e) { /* bridge gone */ } };
  R.esc = function (s) { return String(s == null ? '' : s).replace(/[&<>"']/g, function (c) { return { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]; }); };
  R.isAr = function (s) { return /[؀-ۿݐ-ݿﭐ-﷿ﹰ-﻿]/.test(s || ''); };
  R.el = function (tag, cls, html) { var e = D.createElement(tag); if (cls) e.className = cls; if (html != null) e.innerHTML = html; return e; };
  R.FILL = ['#FFE066', '#8FE3A5', '#8EC9FF', '#FFA3C7', '#D2A8FF', '#FFC48A', '#FF9E9E', '#3A3F3C'];
  R.INK = ['#F2B705', '#2FB36A', '#3B8EEA', '#EA5A95', '#9B6BE8', '#F08A24', '#E5484D', '#1F2522'];
  R.TEXT_COLORS = 7;
  R.css = function (n) { if (typeof n === 'string') return n; return '#' + ('000000' + (n & 0xFFFFFF).toString(16)).slice(-6); };
  R.clamp = function (v, a, b) { return Math.max(a, Math.min(b, v)); };
  R.haptic = function (k) { R.send({ a: 'haptic', k: k }); };
  var L = (window.KR_STR || {}).ur || {};
  R.t = function (k) { return L[k] != null ? L[k] : k; };

  // ---------------------------------------------------------------- icons (24px grid, crisp self-explanatory v1.30 set)
  var P = {
    back: '<path d="M15 5l-7 7 7 7"/>',
    search: '<circle cx="10.5" cy="10.5" r="6.5"/><path d="M15.3 15.3 21 21"/>',
    mark: '<path class="mk" d="M6 3.5h12V21l-6-4.5L6 21z"/>',
    list: '<path d="M8 6h13M8 12h13M8 18h13"/><circle class="fl" cx="3.6" cy="6" r="1.2"/><circle class="fl" cx="3.6" cy="12" r="1.2"/><circle class="fl" cx="3.6" cy="18" r="1.2"/>',
    tray: '<rect x="3.5" y="4" width="17" height="16" rx="4"/><path d="M3.5 14.5h17"/><circle class="fl" cx="8.5" cy="17.3" r="1"/><circle class="fl" cx="12" cy="17.3" r="1"/><circle class="fl" cx="15.5" cy="17.3" r="1"/>',
    sliders: '<path d="M4 6.5h16M4 12h16M4 17.5h16"/><circle class="fl" cx="9" cy="6.5" r="2.2"/><circle class="fl" cx="15.5" cy="12" r="2.2"/><circle class="fl" cx="10.5" cy="17.5" r="2.2"/>',
    up: '<path d="M6 15l6-6 6 6"/>', down: '<path d="M6 9l6 6 6-6"/>',
    hl: '<path d="M16.8 3.7a2.1 2.1 0 0 1 3 3L9.4 17.1 4.5 18.5l1.4-4.9z"/><path d="M14.2 6.3l3 3"/><path d="M4 21h9.5"/>',
    under: '<path d="M7 4v7a5 5 0 0 0 10 0V4"/><path d="M5 20.5h14"/>',
    strike: '<path d="M16 7.5C15 5 9.5 4.5 8.5 8c-1 4 8 3 7 8-1 3.5-7 3.5-8 .5"/><path d="M4 12h16"/>',
    copy: '<rect x="9" y="9" width="11" height="11" rx="2.5"/><path d="M6 15V8a3 3 0 0 1 3-3h6"/>',
    note: '<path d="M5.5 3.5h13A2 2 0 0 1 20.5 5.5v9L15 20H5.5a2 2 0 0 1-2-2V5.5a2 2 0 0 1 2-2z"/><path d="M14.5 20v-5.5H20"/><path d="M7.5 8.5h9M7.5 12.5h5.5"/>',
    share: '<circle cx="18" cy="5.5" r="2.6"/><circle cx="6" cy="12" r="2.6"/><circle cx="18" cy="18.5" r="2.6"/><path d="M8.3 10.8l7.4-4.1M8.3 13.2l7.4 4.1"/>',
    trash: '<path d="M4.5 7h15"/><path d="M9.5 7V4.8c0-.5.4-.8.8-.8h3.4c.4 0 .8.3.8.8V7"/><path d="M6.5 7l.8 11.4c.1.9.8 1.6 1.7 1.6h6c.9 0 1.6-.7 1.7-1.6L17.5 7"/><path d="M10 11v5M14 11v5"/>',
    more: '<circle class="fl" cx="5.5" cy="12" r="1.6"/><circle class="fl" cx="12" cy="12" r="1.6"/><circle class="fl" cx="18.5" cy="12" r="1.6"/>',
    go: '<path d="M13 3.5h5a2 2 0 0 1 2 2v13a2 2 0 0 1-2 2h-5"/><path d="M3.5 12h11"/><path d="M10.5 8l4 4-4 4"/>',
    marker: '<path d="M15.2 3.4l5.4 5.4-8.8 8.8-5.4-5.4z"/><path d="M6.4 12.2l-2.6 4.9 3.6 1.6 4.4-1.1"/><path d="M4 21h16" stroke-width="2.6"/>',
    eraser: '<path d="M13.5 4.2l6.3 6.3a1.8 1.8 0 0 1 0 2.5L13.5 19.3H8.2l-4-4a1.8 1.8 0 0 1 0-2.5l6.8-8.6a1.8 1.8 0 0 1 2.5 0z"/><path d="M8.6 9.4l6.3 6.3"/><path d="M13 19.3h7.5"/>',
    undo: '<path d="M9 5.5L4 10.5l5 5"/><path d="M4.5 10.5H14a5.5 5.5 0 0 1 0 11h-2.5"/>',
    redo: '<path d="M15 5.5l5 5-5 5"/><path d="M19.5 10.5H10a5.5 5.5 0 0 0 0 11h2.5"/>',
    check: '<path d="M5 12.5l5 5L19 7"/>',
    pointer: '<path d="M3 6c2.7-.9 6-.8 9 1.1C15 5.2 18.3 5.1 21 6v12.5c-2.7-.9-6-.8-9 1.1-3-1.9-6.3-2-9-1.1z"/><path d="M12 7.1v12.5"/>',
    theme: '<circle cx="12" cy="12" r="4.4"/><path d="M12 3v2M12 19v2M3 12h2M19 12h2M5.6 5.6l1.4 1.4M17 17l1.4 1.4M18.4 5.6L17 7M7 17l-1.4 1.4"/><path class="fl" d="M12 7.6a4.4 4.4 0 0 1 0 8.8z"/>',
    library: '<rect x="3.5" y="4" width="4.8" height="15" rx="1.2"/><rect x="9.5" y="5.5" width="4.8" height="13.5" rx="1.2"/><path d="M15.8 6l3.8-.9 1.9 13.1-3.8.9z"/><path d="M2.5 20.8h19"/>',
    split: '<rect x="3.5" y="4" width="17" height="16" rx="3"/><path d="M12 4v16"/>',
    plus: '<path d="M12 5v14M5 12h14"/>',
    close: '<path d="M6 6l12 12M18 6 6 18"/>',
    line: '<path d="M5 19L19 5"/>', wave: '<path d="M3 14c3-8 6 8 9 0s6 8 9 0"/>'
  };
  R.I = function (n, cls) { return '<svg class="i' + (cls ? ' ' + cls : '') + '" viewBox="0 0 24 24" aria-hidden="true" focusable="false">' + (P[n] || '') + '</svg>'; };
  var I = R.I;

  // ---------------------------------------------------------------- state
  var S = R.S = {
    ur: true, th: 0, dim: 0, awake: false, title: '', total: 0, page: 1, opened: false, bars: true, searching: false,
    marks: [], outline: [], undo: false, redo: false,
    side: 0, auto: true, manual: false, trayOn: false, books: false,
    ink: { tool: 0, color: 0, rgb: 0, markerShape: 0, penShape: 0, snap: false, flat: true, eraseMode: 0, eraserW: 0.05, markerW: 0.024, penW: 0.006, markerAlpha: 70, penAlpha: 100 },
    recent: [], ins: { t: 0, b: 0, l: 0, r: 0 }, kb: 0, land: false, zoom: 1,
    stk: { def: 0.085, min: 0.012, max: 0.30 }
  };

  // ---------------------------------------------------------------- header + search bar
  var hdrWrap = D.getElementById('hdrWrap'), hdr = D.getElementById('hdr'), sbar = D.getElementById('sbar');
  var trayWrap = D.getElementById('trayWrap'), trayScroll = D.getElementById('trayScroll');
  var search = { n: 0, idx: 0, run: false };

  function btn(id, icon, label, extra) {
    return '<button type="button" class="ib" id="' + id + '" aria-label="' + R.esc(label) + '">' + I(icon, extra || '') + '</button>';
  }

  function buildHeader() {
    hdr.innerHTML = btn('bBack', 'back', R.t('back'), 'flip') + '<div class="ttl" id="title"></div>' +
      btn('bTray', 'tray', R.t('tray_btn')) + btn('bSearch', 'search', R.t('search')) +
      btn('bMark', 'mark', R.t('marks')) + btn('bList', 'list', R.t('contents'));
    sbar.innerHTML = btn('sBack', 'back', R.t('back'), 'flip') +
      '<input class="sinput" id="sInput" type="search" enterkeyhint="search" autocomplete="off" autocorrect="off" spellcheck="false" placeholder="' + R.esc(R.t('search')) + '">' +
      '<span class="scount" id="sCount"></span>' + btn('sUp', 'up', '') + btn('sDown', 'down', '');
    R.$('#title').textContent = S.title;
    R.$('#title').dir = 'auto';
    R.$('#bBack').onclick = function () { R.send({ a: 'close' }); };
    R.$('#bTray').onclick = function () { R.send({ a: 'trayToggle' }); };
    R.$('#bSearch').onclick = function () { openSearch(); };
    R.$('#bMark').onclick = function () { R.send({ a: 'mark' }); };
    R.$('#bList').onclick = function () { if (S.opened) R.H.openContents(); };
    R.$('#sBack').onclick = closeSearch;
    R.$('#sUp').onclick = function () { R.send({ a: 'searchNav', d: -1 }); };
    R.$('#sDown').onclick = function () { R.send({ a: 'searchNav', d: 1 }); };
    var inp = R.$('#sInput');
    inp.onkeydown = function (e) { if (e.key === 'Enter') { e.preventDefault(); runSearch(); } };
    inp.dir = 'auto';
    refreshHeader();
  }

  function refreshHeader() {
    var m = R.$('#bMark');
    if (!m) return;
    var on = S.marks.indexOf(S.page) >= 0;
    m.classList.toggle('on', on);
    var tb = R.$('#bTray');
    tb.hidden = S.auto;
    tb.classList.toggle('on', !S.auto && S.manual);
    R.$('#bSearch').disabled = R.$('#bList').disabled = m.disabled = !S.opened;
    R.$('#title').textContent = S.title;
  }
  R.refreshHeader = refreshHeader;

  function openSearch(q) {
    if (!S.opened) return;
    S.searching = true;
    hdrWrap.dataset.mode = 'search';
    R.send({ a: 'searchOpen' });
    var inp = R.$('#sInput');
    if (q != null) inp.value = q;
    inp.focus();
    R.send({ a: 'kb', on: true });
    R.hit();
  }
  R.openSearch = openSearch;

  function closeSearch() {
    S.searching = false;
    hdrWrap.dataset.mode = 'read';
    R.$('#sInput').blur();
    R.$('#sCount').textContent = '';
    search.n = 0;
    R.send({ a: 'searchClose' });
    R.send({ a: 'kb', on: false });
    R.hit();
  }
  R.closeSearch = closeSearch;

  function runSearch() {
    var q = R.$('#sInput').value;
    R.$('#sInput').blur();
    R.send({ a: 'kb', on: false });
    if (!q.trim()) return;
    var c = R.$('#sCount');
    c.textContent = '…';
    c.classList.add('run');
    R.send({ a: 'search', q: q });
  }
  R.runSearch = runSearch;

  R.H.search = function (d) {
    var c = R.$('#sCount');
    c.classList.remove('run');
    c.textContent = d.n > 0 ? (d.i + 1) + '/' + d.n : (d.done ? '0' : '…');
    if (d.done && d.n === 0) R.snack(R.t('noresult'));
    else if (!d.done) c.classList.add('run');
  };

  // ---------------------------------------------------------------- tray
  var TOOLS = [['pointer', 'read'], ['marker', 'tool_marker'], ['hl', 'tool_pen'], ['eraser', 'tool_eraser']];
  var lastTap = { t: 0, tool: -1 }, optsTimer = 0;

  function tbtn(id, icon, label, cls, extra) {
    return '<button type="button" class="tbtn ' + (cls || '') + '" id="' + id + '" aria-label="' + R.esc(label) + '">' + I(icon) + (extra || '') + '<span class="tlab">' + R.esc(label) + '</span></button>';
  }
  function buildTray() {
    var h = '';
    // read, marker, pen, eraser. Pen uses its own glyph.
    var icons = ['pointer', 'marker', 'pen', 'eraser'];
    var keys = ['read', 'tool_marker', 'tool_pen', 'tool_eraser'];
    for (var i = 0; i < 4; i++) {
      var badge = i === 0 ? '' : '<span class="tbadge" id="tbd' + i + '">' + I(i === 3 ? 'wave' : 'line') + '</span>';
      h += tbtn('tt' + i, icons[i], R.t(keys[i]), 'tool', badge);
    }
    h += '<i class="tdiv"></i>' + tbtn('tNote', 'note', R.t('note'), 'tact');
    h += '<i class="tdiv"></i>' + tbtn('tUndo', 'undo', R.t('undo'), 'tact') + tbtn('tRedo', 'redo', R.t('redo'), 'tact');
    h += '<i class="tdiv"></i>' + tbtn('tGoto', 'go', R.t('page'), 'tact') + tbtn('tTheme', 'theme', R.t('paper'), 'tact') + tbtn('tLook', 'sliders', R.t('look_s'), 'tact') +
      tbtn('tBooks', 'library', R.t('books_s'), 'tact');
    trayScroll.innerHTML = h;
    for (var k = 0; k < 4; k++) (function (tool) { R.$('#tt' + tool).onclick = function () { onToolTap(tool); }; })(k);
    R.$('#tNote').onclick = function () { R.send({ a: 'note' }); };
    R.$('#tUndo').onclick = function () { R.send({ a: 'undo' }); };
    R.$('#tRedo').onclick = function () { R.send({ a: 'redo' }); };
    R.$('#tGoto').onclick = function () { R.H.openJump(); };
    R.$('#tTheme').onclick = function () { R.send({ a: 'theme' }); };
    R.$('#tLook').onclick = function () { R.H.toggleLook(); };
    R.$('#tBooks').onclick = function () { R.send({ a: 'books' }); };
    refreshTray();
  }
  // pen glyph: the app's pencil/pen shape
  P.pen = '<path d="M15 4l5 5-9 9-5-5z"/><path d="M4 21h16"/><path d="M6 13l-1.4 5.6L10 17"/>';

  function refreshTray() {
    var k = S.ink;
    for (var i = 0; i < 4; i++) {
      var b = R.$('#tt' + i);
      if (!b) return;
      b.classList.toggle('on', k.tool === i);
      var bd = R.$('#tbd' + i);
      if (bd) {
        var on = i === 3 ? k.eraseMode === 1 : (i === 2 ? k.penShape : k.markerShape) === 1;
        bd.classList.toggle('show', on);
      }
    }
    R.$('#tUndo').classList.toggle('dis', !S.undo);
    R.$('#tRedo').classList.toggle('dis', !S.redo);
    R.$('#tTheme .tlab').textContent = R.t(S.th === 2 ? 'night' : S.th === 1 ? 'sepia' : 'paper');
    R.$('#tBooks').hidden = !S.books;
    R.$('#tray').style.visibility = '';
    R.refreshHeader();
  }
  R.refreshTray = refreshTray;

  function onToolTap(tool) {
    clearTimeout(optsTimer);
    var now = Date.now(), k = S.ink;
    if (tool !== 0 && tool === lastTap.tool && now - lastTap.t <= 300) {         // double tap: straight line / erase way on-off
      lastTap.t = 0; lastTap.tool = -1;
      if (k.tool !== tool) { R.H.closeCard(true); k.tool = tool; }
      if (tool === 3) k.eraseMode = k.eraseMode === 1 ? 0 : 1;
      else if (tool === 2) k.penShape = k.penShape === 1 ? 0 : 1;
      else k.markerShape = k.markerShape === 1 ? 0 : 1;
      R.haptic('key');
      R.inkChanged(true);
      return;
    }
    lastTap.t = now; lastTap.tool = tool;
    if (k.tool === tool && tool !== 0) {
      optsTimer = setTimeout(function () { R.H.toggleInkCard(); }, 300);          // opens only after the double-tap window
    } else {
      R.H.closeCard(true);
      k.tool = tool;
      R.inkChanged(true);
    }
  }

  /** Push the ink settings to native (and redraw what depends on them). */
  R.inkChanged = function (toolChanged, skipCard) {
    var k = S.ink;
    R.send({ a: 'ink', tool: k.tool, toolChanged: !!toolChanged, color: k.color, rgb: k.rgb, markerShape: k.markerShape, penShape: k.penShape, snap: k.snap, flat: k.flat,
      eraseMode: k.eraseMode, eraserW: k.eraserW, markerW: k.markerW, penW: k.penW, markerAlpha: k.markerAlpha, penAlpha: k.penAlpha });
    refreshTray();
    if (!skipCard && R.H.cardRefresh) R.H.cardRefresh();
  };

  function applyTray(d) {
    if (d.side != null) S.side = d.side;
    if (d.auto != null) S.auto = d.auto;
    if (d.manual != null) S.manual = d.manual;
    if (d.on != null) S.trayOn = d.on;
    trayWrap.dataset.side = String(S.side);
    trayWrap.dataset.on = S.trayOn ? '1' : '0';
    trayWrap.classList.toggle('nohdr', !S.bars);
    R.refreshHeader();
    if (!S.trayOn) R.H.closeCard(true);
    layoutSnack();
    R.hit();
  }

  // ---------------------------------------------------------------- bars
  function applyBars(on) {
    S.bars = on;
    hdrWrap.dataset.on = on ? '1' : '0';
    trayWrap.classList.toggle('nohdr', !on);
    if (R.H.layoutHandle) R.H.layoutHandle();
    if (!on && S.searching) { /* the search bar slides away with the header; the query stays */ }
    R.hit();
  }

  // ---------------------------------------------------------------- overlay layers: sheets + dialogs
  var ovl = D.getElementById('ovl'), layers = R.layers = [];
  var reduced = !!(window.matchMedia && matchMedia('(prefers-reduced-motion: reduce)').matches);

  /** o: {dialog, title, html, dismiss (default true), onClose(result), onOpen(layer)} -> {el, body, close(result)} */
  R.layer = function (o) {
    var lay = R.el('div', 'lay'), dismiss = o.dismiss !== false;
    var inner;
    if (o.dialog) inner = '<div class="dialogbox"><div class="dialog" role="dialog" aria-modal="true"><div class="body"></div></div></div>';
    else inner = '<div class="sheet" role="dialog" aria-modal="true"><div class="grab"><i></i></div>' + (o.title ? '<h2>' + R.esc(o.title) + '</h2>' : '') + '<div class="body"></div></div>';
    lay.innerHTML = '<div class="scrim"></div>' + inner;
    var body = R.$('.body', lay), panel = R.$(o.dialog ? '.dialog' : '.sheet', lay), scrim = R.$('.scrim', lay);
    if (o.html != null) body.innerHTML = o.html;
    ovl.hidden = false;
    ovl.appendChild(lay);
    var entry = { el: lay, body: body, panel: panel, dismiss: dismiss, closed: false };
    entry.close = function (res) {
      if (entry.closed) return;
      entry.closed = true;
      var i = layers.indexOf(entry);
      if (i >= 0) layers.splice(i, 1);
      lay.classList.remove('open');
      lay.classList.add('closing');
      lay.style.pointerEvents = 'none';
      var ae = D.activeElement;
      if (ae && lay.contains(ae)) { try { ae.blur(); } catch (e) { /* gone */ } R.send({ a: 'kb', on: false }); }
      setTimeout(function () { lay.remove(); if (!layers.length) ovl.hidden = true; R.hit(); }, reduced ? 0 : 260);
      try { if (o.onClose) o.onClose(res); } catch (e) { console.error(e); }
      R.hit();
    };
    if (dismiss) scrim.addEventListener('click', function () { entry.close(); });
    if (!o.dialog) enableDrag(panel, scrim, dismiss, entry);
    layers.push(entry);
    void lay.offsetWidth;
    lay.classList.add('open');
    if (o.onOpen) o.onOpen(entry);
    R.hit();
    return entry;
  };

  function enableDrag(panel, scrim, dismiss, entry) {
    var y0 = 0, t0 = 0, dy = 0, armed = false, drag = false;
    function settle() { panel.style.transition = ''; panel.style.transform = ''; scrim.style.opacity = ''; }
    panel.addEventListener('touchstart', function (e) {
      if (e.touches.length !== 1 || e.target.closest('textarea, input, .nodrag')) { armed = false; return; }
      y0 = e.touches[0].clientY; t0 = performance.now(); dy = 0; armed = true; drag = false;
    }, { passive: true });
    panel.addEventListener('touchmove', function (e) {
      if (!armed) return;
      var d = e.touches[0].clientY - y0;
      if (!drag) {
        if (d < -4) { armed = false; return; }
        if (d < 8) return;
        var sc = e.target.closest('.body, .list');
        while (sc && sc !== panel) { if (sc.scrollTop > 0) { armed = false; return; } sc = sc.parentElement && sc.parentElement.closest('.body, .list'); }
        drag = true;
        panel.style.transition = 'none';
      }
      dy = Math.max(0, d);
      if (e.cancelable) e.preventDefault();
      panel.style.transform = 'translateY(' + dy + 'px)';
      scrim.style.opacity = String(Math.max(0, 1 - dy / (panel.offsetHeight || 400)));
    }, { passive: false });
    function end() {
      if (!armed || !drag) { armed = false; return; }
      armed = false; drag = false;
      var v = dy / Math.max(1, performance.now() - t0);
      if (dismiss && (dy > panel.offsetHeight * 0.3 || v > 0.7)) {
        panel.style.transition = ''; panel.style.transform = ''; scrim.style.opacity = '';
        entry.close();
      } else settle();
    }
    panel.addEventListener('touchend', end);
    panel.addEventListener('touchcancel', end);
  }

  /** Back / scrim tap: closes the top layer. Returns true when something was closed (or consumed the key). */
  R.back = function () {
    var top = layers[layers.length - 1];
    if (top) { if (top.dismiss) top.close(); return true; }
    if (R.H.pickerOpen && R.H.pickerOpen()) { R.H.closePicker(); return true; }
    if (R.H.cardOpen && R.H.cardOpen()) { R.H.closeCard(); return true; }
    return false;
  };

  /** Simple yes / no dialog. */
  R.confirm = function (o) {
    var l = R.layer({ dialog: true, html: '<h2>' + R.esc(o.title) + '</h2>' + (o.text ? '<p>' + R.esc(o.text) + '</p>' : '') + '<div class="btns"><button class="btn" id="cNo">' + R.esc(o.no || R.t('cancel')) + '</button><button class="btn dngf" id="cYes">' + R.esc(o.yes || R.t('delete')) + '</button></div>' });
    R.$('#cNo', l.el).onclick = function () { l.close(); };
    R.$('#cYes', l.el).onclick = function () { l.close(); o.onYes(); };
  };

  // ---------------------------------------------------------------- snackbar
  var snackEl = D.getElementById('snack'), snackTimer = 0, snackToken = 0;
  function layoutSnack() {
    var lift = (S.trayOn && S.side === 0) ? 10 + 58 + 14 : 58;
    snackEl.style.bottom = S.kb ? (S.kb + 14) + 'px' : 'calc(var(--sab) + ' + lift + 'px)';
  }
  R.snack = function (msg, act, token) {
    clearTimeout(snackTimer);
    layoutSnack();
    R.$$('.toast', snackEl).forEach(function (n) { n.remove(); });
    var tn = R.el('div', 'toast' + (act ? ' act' : ''));
    tn.dir = 'auto';
    tn.innerHTML = '<span class="m">' + R.esc(msg) + '</span>' + (act ? '<button type="button">' + R.esc(act) + '</button>' : '');
    snackEl.appendChild(tn);
    function gone() { clearTimeout(snackTimer); tn.classList.add('leave'); setTimeout(function () { tn.remove(); R.hit(); }, 200); }
    if (act) R.$('button', tn).onclick = function () { gone(); R.send({ a: 'snackAct', token: token }); };
    snackTimer = setTimeout(gone, act ? 4600 : 2600);
    R.hit();
  };

  // ---------------------------------------------------------------- touch map for the native side
  var hitTimer = 0, lastHit = '';
  function rectOf(e) {
    var r = e.getBoundingClientRect();
    if (r.width < 1 || r.height < 1) return null;
    return [Math.floor(r.left) - 2, Math.floor(r.top) - 2, Math.ceil(r.right) + 2, Math.ceil(r.bottom) + 2];
  }
  function publishHit() {
    var rects = [];
    function add(e) { var r = e && rectOf(e); if (r) rects.push(r); }
    if (hdrWrap.dataset.on === '1') add(hdrWrap);
    if (trayWrap.dataset.on === '1') add(trayWrap);
    R.$$('.toast', snackEl).forEach(function (n) { if (!n.classList.contains('leave')) add(n); });
    R.$$('#pop .menu, #pop .pm, #pop .pmscrim', D).forEach(function (n) { if (!n.classList.contains('out')) add(n); });
    var picker = R.H.pickerOpen && R.H.pickerOpen();
    var card = R.H.cardOpen && R.H.cardOpen();
    var modal = layers.length > 0 || !!picker || !!card;
    var back = layers.length + (picker ? 1 : 0) + (card ? 1 : 0);
    var o = { a: 'hit', modal: modal, back: back, pop: !!(R.H.popOpen && R.H.popOpen()), rects: rects };
    var j = JSON.stringify(o);
    if (j !== lastHit) { lastHit = j; R.send(o); }
  }
  R.hit = function () { if (!hitTimer) hitTimer = requestAnimationFrame(function () { hitTimer = 0; publishHit(); }); };
  window.addEventListener('resize', R.hit);

  // ---------------------------------------------------------------- applying looks / insets
  function setLook(th) {
    S.th = th;
    APP.dataset.th = String(th);
    R.refreshTray();
  }
  function setLang(ur) {
    S.ur = ur;
    L = (window.KR_STR || {})[ur ? 'ur' : 'en'] || {};
    D.documentElement.lang = ur ? 'ur' : 'en';
    D.documentElement.dir = ur ? 'rtl' : 'ltr';
  }
  function setInsets(i) {
    S.ins = i;
    var s = APP.style;
    s.setProperty('--sat', i.t + 'px'); s.setProperty('--sab', i.b + 'px');
    s.setProperty('--sal', i.l + 'px'); s.setProperty('--sar', i.r + 'px');
    D.documentElement.style.setProperty('--sat', i.t + 'px'); D.documentElement.style.setProperty('--sab', i.b + 'px');
    D.documentElement.style.setProperty('--sal', i.l + 'px'); D.documentElement.style.setProperty('--sar', i.r + 'px');
    layoutSnack();
    if (R.H.layoutHandle) R.H.layoutHandle();
    R.hit();
  }

  // ---------------------------------------------------------------- native -> UI
  window.KRUI = {
    recv: function (name, d) { var f = R.H[name]; if (f) { try { f(d); } catch (e) { console.error(name, e); } } else console.warn('KRUI: no handler', name); },
    s: function (f, u) { if (R.H.scroll) R.H.scroll(f, !!u); },
    back: function () { R.back(); }
  };

  R.H.init = function (d) {
    setLang(!!d.ur);
    S.title = d.title || '';
    S.total = d.total || 0; S.page = d.page || 1;
    S.marks = d.marks || [];
    S.ink = Object.assign(S.ink, d.ink || {});
    S.recent = d.recent || [];
    S.books = !!d.books;
    S.undo = !!d.undo; S.redo = !!d.redo;
    S.land = !!d.land;
    if (d.stk) S.stk = d.stk;
    S.dim = d.dim || 0; S.awake = !!d.awake;
    setInsets(d.ins || S.ins);
    setLook(d.th || 0);
    buildHeader();
    buildTray();
    S.bars = d.bars !== false;
    hdrWrap.dataset.on = S.bars ? '1' : '0';
    applyTray({ side: d.side || 0, auto: d.auto !== false, manual: !!d.manual, on: !!d.trayOn });
    D.getElementById('spin').hidden = !!d.opened;
    S.opened = !!d.opened;
    R.refreshHeader();
    R.send({ a: 'uiReady' });
  };
  R.H.insets = function (d) { setInsets(d); };
  R.H.kb = function (px) { S.kb = px || 0; D.documentElement.style.setProperty('--kb', S.kb + 'px'); layoutSnack(); R.hit(); };
  R.H.look = function (d) { if (d.th != null) setLook(d.th); if (d.dim != null) S.dim = d.dim; if (d.awake != null) S.awake = d.awake; if (R.H.cardRefresh) R.H.cardRefresh(); };
  R.H.opened = function (d) { S.opened = true; S.total = d.total; D.getElementById('spin').hidden = true; R.refreshHeader(); R.hit(); };
  R.H.spin = function (on) { D.getElementById('spin').hidden = !on; };
  R.H.page = function (d) { S.page = d.p; S.total = d.total; R.refreshHeader(); if (R.H.pageChanged) R.H.pageChanged(); };
  R.H.marks = function (a) { S.marks = a || []; R.refreshHeader(); if (R.H.marksChanged) R.H.marksChanged(); };
  R.H.outline = function (a) { S.outline = a || []; };
  R.H.bars = function (d) { applyBars(!!d.on); };
  R.H.tray = function (d) { applyTray(d); };
  R.H.ink = function (d) { S.ink = Object.assign(S.ink, d); R.refreshTray(); if (R.H.cardRefresh) R.H.cardRefresh(); };
  R.H.undo = function (d) { S.undo = !!d.u; S.redo = !!d.r; R.refreshTray(); };
  R.H.snack = function (d) { R.snack(d.m, d.act, d.token); };
  R.H.openSearch = function (d) { openSearch(d.q); runSearch(); };
  R.H.title = function (s) { S.title = s; R.refreshHeader(); };
  R.H.closeSearch = function () { if (S.searching) closeSearch(); };
  R.H.hideKb = function () { var ae = D.activeElement; if (ae && ae.blur) ae.blur(); };
  R.H.setBooks = function (on) { S.books = !!on; R.refreshTray(); };

  window.addEventListener('contextmenu', function (e) { e.preventDefault(); });
})();
