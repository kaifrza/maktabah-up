/* Reader UI: floating menus next to a selection / highlight / drawing / sticky note, and the scroll handle. */
(function () {
  'use strict';
  var R = window.R, S = R.S, D = document, t = R.t, esc = R.esc, I = R.I;
  var pop = D.getElementById('pop'), cur = null, pm = null, pmScrim = null;

  R.H.popOpen = function () { return !!cur || !!pm; };

  function clearPm() {
    if (pm) { var p = pm; pm = null; p.classList.remove('in'); p.classList.add('out'); setTimeout(function () { p.remove(); }, 160); }
    if (pmScrim) { pmScrim.remove(); pmScrim = null; }
  }
  R.H.closePops = function () { clearPm(); hideMenu(); };
  R.H.menuHide = function () { hideMenu(); };

  function hideMenu() {
    clearPm();
    if (!cur) return;
    var m = cur; cur = null;
    m.classList.remove('in'); m.classList.add('out');
    setTimeout(function () { m.remove(); R.hit(); }, 140);
    R.hit();
  }

  function place(card, a, pad) {
    var W = window.innerWidth, H = window.innerHeight, ins = S.ins;
    var mw = card.offsetWidth, mh = card.offsetHeight;
    var x = Math.round((a[0] + a[2]) / 2 - mw / 2);
    x = R.clamp(x, 12, Math.max(12, W - mw - 12));
    var minTop = ins.t + 10, maxBottom = H - ins.b - 10;
    var y = Math.round(a[1]) - pad - mh;
    if (y < minTop) { y = Math.round(a[3]) + pad; if (y + mh > maxBottom) y = minTop + 8; }
    y = R.clamp(y, minTop, Math.max(minTop, maxBottom - mh));
    card.style.left = x + 'px'; card.style.top = y + 'px';
  }

  function mount(card) {
    hideMenu();
    pop.appendChild(card);
    cur = card;
    return card;
  }
  function appear(card) { void card.offsetWidth; card.classList.add('in'); R.hit(); }

  function swRow(n, selC, selRgb, attr) {
    var h = '';
    for (var i = 0; i < n; i++) h += '<button type="button" class="sw' + (!selRgb && i === selC ? ' on' : '') + '" data-' + attr + '="' + i + '" style="--c:' + R.INK[i] + '" aria-label="' + esc(t('c' + i)) + '">' + I('check') + '</button>';
    return h;
  }
  function paint(card, sel, val) { Array.prototype.forEach.call(card.querySelectorAll(sel), function (b) { b.classList.toggle('on', b._v === val); }); }

  // ---------------------------------------------------------------- selection / highlight / drawing menu
  R.H.menu = function (d) {
    if (d.kind === 'stk') { stickerCard(d); return; }
    var card = R.el('div', 'menu'), a = d.anchor, existing = d.kind !== 'sel';
    var curC = d.c, curS = d.s;
    if (d.kind === 'ink') {
      var nc = d.marker ? R.TEXT_COLORS : 8;
      card.innerHTML = '<div class="r1">' + swRow(nc, d.rgb ? -1 : d.c, d.rgb, 'c') + '</div>' +
        '<div class="sl"><span class="lbl">' + esc(t('thick')) + '</span><input type="range" min="0" max="100" value="' + d.wp + '"></div>' +
        '<div class="r2"><button type="button" class="act dng" data-x="del">' + I('trash') + '<span>' + esc(t('delete')) + '</span></button></div>';
    } else {
      var sty = [['hl', 'highlight'], ['under', 'underline'], ['strike', 'strike']].map(function (x, i) {
        return '<button type="button" class="sty' + (curS === i ? ' on' : '') + '" data-s="' + i + '" aria-label="' + esc(t(x[1])) + '">' + I(x[0]) + '</button>';
      }).join('');
      var last = existing
        ? '<button type="button" class="act dng" data-x="del">' + I('trash') + '<span>' + esc(t('delete')) + '</span></button>'
        : '<button type="button" class="act" data-x="search">' + I('search') + '<span>' + esc(t('search_sel')) + '</span></button>';
      card.innerHTML = '<div class="r1">' + swRow(R.TEXT_COLORS, curC, 0, 'c') + '<i class="vd"></i>' + sty + '</div>' +
        '<div class="r2"><button type="button" class="act" data-x="copy">' + I('copy') + '<span>' + esc(t('copy')) + '</span></button>' +
        '<button type="button" class="act" data-x="share">' + I('share') + '<span>' + esc(t('share')) + '</span></button>' + last + '</div>';
    }
    card.style.maxWidth = Math.min(330, window.innerWidth - 24) + 'px';
    card.style.width = Math.min(330, window.innerWidth - 24) + 'px';
    mount(card);
    var id = d.id;
    Array.prototype.forEach.call(card.querySelectorAll('.sw'), function (b) {
      b._v = +b.dataset.c;
      b.onclick = function () {
        var c = b._v;
        if (d.kind === 'sel') { R.send({ a: 'selCommit', c: c }); hideMenu(); return; }
        R.send({ a: 'hlColor', id: id, c: c });
        paint(card, '.sw', c);
      };
    });
    Array.prototype.forEach.call(card.querySelectorAll('.sty'), function (b) {
      b._v = +b.dataset.s;
      b.onclick = function () {
        var s = b._v;
        if (d.kind === 'sel') R.send({ a: 'selStyle', s: s }); else R.send({ a: 'hlStyle', id: id, s: s });
        paint(card, '.sty', s);
      };
    });
    var rg = R.$('input[type=range]', card);
    if (rg) {
      R.bindRange(rg, function (p) { R.send({ a: 'inkW', id: id, p: p, fin: false }); }, function (p) { R.send({ a: 'inkW', id: id, p: p, fin: true }); });
    }
    Array.prototype.forEach.call(card.querySelectorAll('[data-x]'), function (b) {
      b.onclick = function () {
        var x = b.dataset.x;
        if (x === 'copy') R.send({ a: d.kind === 'sel' ? 'selCopy' : 'hlCopy', id: id });
        else if (x === 'share') R.send({ a: d.kind === 'sel' ? 'selShare' : 'hlShare', id: id });
        else if (x === 'search') R.send({ a: 'selSearch' });
        else if (x === 'del') R.send({ a: 'hlDelete', id: id });
        hideMenu();
      };
    });
    place(card, a, existing ? 10 : 30);
    appear(card);
  };

  // ---------------------------------------------------------------- sticky-note card (read mode)
  function stickerCard(d) {
    var card = R.el('div', 'menu notecard'), ar = R.isAr(d.note), a = d.anchor, W = window.innerWidth, H = window.innerHeight, ins = S.ins;
    card.style.setProperty('--nc', d.fill);
    card.innerHTML = '<div class="nt note-txt' + (ar ? ' ar' : '') + '"></div><button type="button" class="ib" aria-label="' + esc(t('edit')) + '">' + I('more') + '</button>';
    R.$('.nt', card).textContent = String(d.note || '').trim();
    mount(card);
    var edge = 12, gap = 10, minTop = ins.t + 10, maxBottom = H - ins.b - 10;
    var maxW = Math.min(280, W - 2 * edge);
    var availW = [W - 2 * edge, W - 2 * edge, W - edge - a[2] - gap, a[0] - gap - edge];
    var availH = [a[1] - gap - minTop, maxBottom - a[3] - gap, maxBottom - minTop, maxBottom - minTop];
    var side = -1, nt = R.$('.nt', card);
    card.style.width = 'max-content';
    for (var k = 0; k < 4; k++) {
      var w = Math.min(maxW, availW[k]);
      if (w < 150) continue;
      card.style.maxWidth = w + 'px';
      if (card.offsetHeight <= availH[k]) { side = k; break; }
    }
    if (side < 0) {
      side = availH[0] >= availH[1] ? 0 : 1;
      card.style.maxWidth = maxW + 'px';
      var hh = Math.max(120, Math.min(availH[side], 360));
      nt.style.maxHeight = (hh - 4) + 'px';
    }
    var mw = card.offsetWidth, mh = card.offsetHeight, cx = (a[0] + a[2]) / 2, cy = (a[1] + a[3]) / 2, x, y;
    if (side === 0) { x = cx - mw / 2; y = a[1] - gap - mh; }
    else if (side === 1) { x = cx - mw / 2; y = a[3] + gap; }
    else if (side === 2) { x = a[2] + gap; y = cy - mh / 2; }
    else { x = a[0] - gap - mw; y = cy - mh / 2; }
    x = R.clamp(x, edge, Math.max(edge, W - mw - edge)); y = R.clamp(y, minTop, Math.max(minTop, maxBottom - mh));
    card.style.left = x + 'px'; card.style.top = y + 'px';
    card.style.transformOrigin = R.clamp(cx - x, 0, mw) + 'px ' + (side === 0 ? '100%' : side === 1 ? '0' : '50%');
    R.$('.ib', card).onclick = function (e) { e.stopPropagation(); optionsPop(R.$('.ib', card), d.id); };
    appear(card);
  }

  function optionsPop(from, id) {
    if (pm) { clearPm(); return; }
    var r = from.getBoundingClientRect();
    pmScrim = R.el('div', 'pmscrim');
    pmScrim.style.cssText = 'position:fixed;inset:0;pointer-events:auto;z-index:4';
    pmScrim.onclick = function () { clearPm(); };
    pop.appendChild(pmScrim);
    pm = R.el('div', 'pm');
    pm.innerHTML = '<button type="button" data-x="edit">' + I('pen') + '<span>' + esc(t('edit')) + '</span></button><button type="button" class="dng" data-x="del">' + I('trash') + '<span>' + esc(t('delete')) + '</span></button>';
    pop.appendChild(pm);
    var w = pm.offsetWidth, h = pm.offsetHeight, x = R.clamp(r.right - w, 8, window.innerWidth - w - 8), y = R.clamp(r.bottom, 8, window.innerHeight - h - 8);
    pm.style.left = x + 'px'; pm.style.top = y + 'px';
    pm.onclick = function (e) {
      var b = e.target.closest('[data-x]');
      if (!b) return;
      var edit = b.dataset.x === 'edit';
      clearPm(); hideMenu();
      R.send({ a: edit ? 'stkEdit' : 'hlDelete', id: id });
    };
    void pm.offsetWidth; pm.classList.add('in'); R.hit();
  }

  // ---------------------------------------------------------------- scroll handle (drag = fast scroll, tap = go to page)
  var hs = D.getElementById('hs'), zone = R.$('.zone', hs), rail = R.$('.rail', hs), bp = R.$('.bp', hs), bt = R.$('.bt', hs), slide = R.$('.slide', hs);
  var H = { frac: 0, shown: false, held: false, dragging: false, moved: false, pressed: false, wasShown: false, hideT: 0, suppressUntil: 0, grabDy: 0, downY: 0, lastPage: -1, sent: '', raf: 0, pend: null, ticksOn: false };
  var THUMB = 58, ZONE_H = 92;

  function geom() {
    var ins = S.ins, hgt = window.innerHeight;
    var top = S.bars ? (ins.t + 64) : 6;
    var bottom = ins.b + 12 + ((S.trayOn && S.side === 0) ? 10 + 58 : 0);
    return { top: top, bottom: bottom, track: Math.max(1, hgt - top - bottom) };
  }
  function thumbCy() { var g = geom(); return g.top + THUMB / 2 + H.frac * Math.max(0, g.track - THUMB); }
  function enabled() { return S.total > 1 && S.opened; }
  function layoutHandle() {
    var g = geom(), left = S.side === 2;
    hs.classList.toggle('left', left);
    rail.style.top = (g.top + THUMB / 2) + 'px';
    rail.style.height = Math.max(0, g.track - THUMB) + 'px';
    position();
    reportHandle();
  }
  R.H.layoutHandle = layoutHandle;
  function position() {
    zone.style.height = ZONE_H + 'px';
    zone.style.transform = 'translateY(' + Math.round(thumbCy() - ZONE_H / 2) + 'px)';
  }
  function reportHandle() {
    var g = geom(), ins = S.ins || {}, o = { a: 'hs', en: enabled(), shown: H.shown || H.held, left: S.side === 2, top: g.top, bottom: g.bottom, th: THUMB, ins: Math.round((S.side === 2 ? ins.l : ins.r) || 0) };
    var j = JSON.stringify(o);
    if (j !== H.sent) { H.sent = j; R.send(o); }
  }
  function setShown(on) {
    H.shown = on;
    hs.classList.toggle('shown', on);
    reportHandle();
  }
  function keepAlive() {
    clearTimeout(H.hideT);
    if (!H.dragging && !H.pressed) H.hideT = setTimeout(function () { if (!H.dragging && !H.pressed) setShown(false); }, 1400);
  }
  function showHandle() { if (!enabled()) return; if (!H.shown) setShown(true); keepAlive(); }

  R.H.scroll = function (f, user) {
    if (H.dragging) return;
    H.frac = R.clamp(f, 0, 1);
    position();
    if (user && enabled() && Date.now() >= H.suppressUntil) showHandle();
  };
  R.H.suppressHandle = function (ms) { H.suppressUntil = Date.now() + ms; };
  R.H.pageChanged = function () {
    bp.textContent = S.page; bt.textContent = ' / ' + S.total;
    if (H.dragging && S.page !== H.lastPage) { H.lastPage = S.page; R.haptic('tick'); }
    reportHandle();
  };
  R.H.ticks = function (arr) {
    R.$$('.tick', slide).forEach(function (n) { n.remove(); });
    var g = geom();
    (arr || []).forEach(function (f) {
      var n = R.el('i', 'tick');
      n.style.top = (g.top + THUMB / 2 + R.clamp(f, 0, 1) * Math.max(0, g.track - THUMB)) + 'px';
      slide.appendChild(n);
    });
  };

  function modalUp() { return R.layers.length > 0 || (R.H.cardOpen && R.H.cardOpen()) || (R.H.pickerOpen && R.H.pickerOpen()); }
  function frac(y) { var g = geom(); return R.clamp((y - H.grabDy - g.top - THUMB / 2) / Math.max(1, g.track - THUMB), 0, 1); }

  D.addEventListener('pointerdown', function (e) {
    if (!enabled() || modalUp() || H.pressed) return;
    var tg = e.target;
    if (tg !== D.body && tg !== D.documentElement && tg !== zone && !zone.contains(tg)) return;
    var W = window.innerWidth, left = S.side === 2;
    var insX = left ? ((S.ins && S.ins.l) || 0) : ((S.ins && S.ins.r) || 0);
    if (left ? e.clientX > insX + 68 : e.clientX < W - insX - 68) return;
    H.pressed = true; H.moved = false; H.wasShown = H.shown;
    H.downY = e.clientY; H.grabDy = e.clientY - thumbCy();
    try { D.documentElement.setPointerCapture(e.pointerId); } catch (x) { /* ok */ }
    H.pid = e.pointerId;
    H.held = true; hs.classList.add('held'); hs.classList.add('shown');
    clearTimeout(H.hideT);
    e.preventDefault();
    reportHandle();
  }, true);
  D.addEventListener('pointermove', function (e) {
    if (!H.pressed || e.pointerId !== H.pid) return;
    if (!H.moved && Math.abs(e.clientY - H.downY) > 8) {
      H.moved = true; H.dragging = true; H.lastPage = S.page;
      R.send({ a: 'scrubState', on: true });
      R.haptic('key');
    }
    if (H.moved) {
      H.frac = frac(e.clientY);
      position();
      H.pend = H.frac;
      if (!H.raf) H.raf = requestAnimationFrame(function () { H.raf = 0; if (H.pend != null) { R.send({ a: 'scrub', f: H.pend }); H.pend = null; } });
    }
    e.preventDefault();
  }, true);
  function up(e) {
    if (!H.pressed || (e && e.pointerId !== H.pid)) return;
    var wasDrag = H.dragging, tap = !H.moved && e && e.type === 'pointerup';
    H.pressed = false; H.dragging = false; H.held = false;
    hs.classList.remove('held');
    if (H.pend != null) { R.send({ a: 'scrub', f: H.pend }); H.pend = null; }
    if (wasDrag) R.send({ a: 'scrubState', on: false });
    keepAlive();
    reportHandle();
    if (tap && H.wasShown) R.H.openJump();
  }
  D.addEventListener('pointerup', up, true);
  D.addEventListener('pointercancel', up, true);
  window.addEventListener('resize', layoutHandle);

  var baseOpened = R.H.opened;
  R.H.opened = function (d) { baseOpened(d); bp.textContent = S.page; bt.textContent = ' / ' + S.total; layoutHandle(); };
  var baseBars = R.H.bars;
  R.H.bars = function (d) { baseBars(d); H.suppressUntil = Date.now() + 700; layoutHandle(); };
  var baseTray = R.H.tray;
  R.H.tray = function (d) { baseTray(d); layoutHandle(); };
  var baseInit = R.H.init;
  R.H.init = function (d) { baseInit(d); bp.textContent = S.page; bt.textContent = ' / ' + S.total; H.frac = d.frac || 0; layoutHandle(); };
})();
