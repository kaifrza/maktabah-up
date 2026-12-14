/* Reader UI: the floating card above the tray (ink settings, appearance, colour picker). */
(function () {
  'use strict';
  var R = window.R, S = R.S, D = document, t = R.t, esc = R.esc, I = R.I;
  var card = D.getElementById('card'), scrim = D.getElementById('cardScrim'), trayWrap = D.getElementById('trayWrap');
  var kind = null;                       // null | 'ink' | 'look' | 'pick'
  var MIN_W = 0.003, MAX_W = 0.07, ERASER_MAX_W = 0.16;
  var hsv = [200, 1, 1], dragging = false;
  var closeT = 0;

  R.H.cardOpen = function () { return kind !== null; };

  function layout() {
    if (!kind) return;
    var W = window.innerWidth, H = window.innerHeight, ins = S.ins, gap = 8;
    var top = (S.bars ? ins.t + 8 + 52 : ins.t) + gap;
    var st = card.style;
    st.transformOrigin = '50% 100%';
    if (S.side === 0) {
      var bottom = ins.b + 10 + 58 + gap;
      var w = Math.min(400, Math.max(240, W - ins.l - ins.r - 2 * gap));
      st.width = w + 'px';
      st.left = Math.round((W - w) / 2) + 'px';
      st.right = 'auto'; st.top = 'auto';
      st.bottom = bottom + 'px';
      st.maxHeight = Math.max(160, H - top - bottom) + 'px';
    } else {
      var strip = 62 + 8 + 8, w2 = Math.max(230, Math.min(300, W - strip - 8 - 2 * gap));
      st.width = w2 + 'px';
      st.top = 'auto'; st.bottom = (ins.b + 12) + 'px';
      st.maxHeight = Math.max(160, H - top - ins.b - 12) + 'px';
      if (S.side === 1) { st.left = (ins.l + strip) + 'px'; st.right = 'auto'; st.transformOrigin = '0 100%'; }
      else { st.right = (ins.r + strip) + 'px'; st.left = 'auto'; st.transformOrigin = '100% 100%'; }
    }
  }
  window.addEventListener('resize', function () { layout(); R.hit(); });

  function show(k) {
    clearTimeout(closeT);
    var was = kind;
    kind = k;
    scrim.hidden = false;
    card.hidden = false;
    render();
    layout();
    if (!was) { card.classList.remove('open'); void card.offsetWidth; }
    card.classList.add('open');
    R.hit();
  }

  R.H.closeCard = function (quiet) {
    if (!kind) return;
    kind = null;
    scrim.hidden = true;
    card.classList.remove('open');
    closeT = setTimeout(function () { if (!kind) { card.hidden = true; card.innerHTML = ''; } }, 200);
    R.hit();
  };
  scrim.addEventListener('click', function () { R.H.closeCard(); });

  R.H.toggleInkCard = function () {
    if (S.ink.tool === 0) return;
    if (kind === 'ink') R.H.closeCard(); else show('ink');
  };
  R.H.toggleLook = function () {
    if (!S.opened) return;
    if (kind === 'look') { R.H.closeCard(); return; }
    R.send({ a: 'lookOpen' });
    show('look');
  };
  R.H.zoom = function (z) { S.zoom = z; if (kind === 'look') render(); };
  R.H.cardRefresh = function () {
    if (!kind || dragging) return;
    if (kind === 'ink' && S.ink.tool === 0) { R.H.closeCard(); return; }
    render();
  };
  R.H.trayLayout = function () { layout(); };

  function render() {
    if (kind === 'ink') renderInk();
    else if (kind === 'look') renderLook();
    else if (kind === 'pick') renderPick();
  }

  // range sliders: filled track + "dragging" flag so a re-render never interrupts a drag
  function bindRange(inp, onInput, onEnd) {
    function paint() { var p = (inp.value - inp.min) / (inp.max - inp.min) * 100; inp.style.setProperty('--p', p + '%'); }
    paint();
    inp.addEventListener('input', function () { paint(); onInput(+inp.value); });
    inp.addEventListener('touchstart', function () { dragging = true; }, { passive: true });
    var end = function () { dragging = false; if (onEnd) onEnd(+inp.value); };
    inp.addEventListener('touchend', end);
    inp.addEventListener('touchcancel', end);
    inp.addEventListener('change', function () { dragging = false; });
  }
  R.bindRange = bindRange;
  R.setDragging = function (v) { dragging = v; };

  // ---------------------------------------------------------------- ink card
  function isPreset(tk) { return tk >= 0 && tk < R.FILL.length; }
  function swCss(tk) { return isPreset(tk) ? R.INK[tk] : R.css(tk & 0xFFFFFF); }
  function toRgbInt(r, g, b) { return ((0xFF << 24) | (r << 16) | (g << 8) | b) | 0; }

  function saveRecent() { R.send({ a: 'recent', list: S.recent }); }
  function touchRecent(tk) {
    S.recent = S.recent.filter(function (x) { return x !== tk; });
    S.recent.unshift(tk);
    if (S.recent.length > 24) S.recent.length = 24;
    saveRecent();
  }

  function previewHtml() {
    var k = S.ink, h = 30, w = 52;
    if (k.tool === 3) {
      var rad = Math.max(3, (k.eraserW / ERASER_MAX_W) * (h - 6) / 2);
      return '<svg width="' + w + '" height="' + h + '"><circle cx="' + w / 2 + '" cy="' + h / 2 + '" r="' + rad + '" fill="none" stroke="currentColor" stroke-width="1.6"/></svg>';
    }
    var width = k.tool === 2 ? k.penW : k.markerW, alpha = k.tool === 2 ? k.penAlpha : k.markerAlpha;
    var th = R.clamp(width * window.innerWidth, 1.5, h - 4);
    var base = k.rgb ? R.css(k.rgb & 0xFFFFFF) : (k.tool === 1 ? R.FILL : R.INK)[Math.min(k.color, 7)];
    var flat = k.tool === 1 && k.flat, y = (h - th) / 2;
    return '<svg width="' + w + '" height="' + h + '"><rect x="9" y="' + y + '" width="' + (w - 18) + '" height="' + th + '" rx="' + (flat ? 0 : th / 2) + '" fill="' + base + '" fill-opacity="' + alpha / 100 + '"/></svg>';
  }

  function renderInk() {
    var k = S.ink, eraser = k.tool === 3, marker = k.tool === 1, freeErase = eraser && k.eraseMode === 1;
    var shape = k.tool === 2 ? k.penShape : k.markerShape;
    var h = '';
    if (eraser) {
      h += '<div class="row">' + [0, 1].map(function (i) {
        return '<button type="button" class="chip grow ' + (k.eraseMode === i ? 'on' : '') + '" data-er="' + i + '">' + esc(t(i ? 'erase_free' : 'erase_whole')) + '</button>';
      }).join('') + '</div>';
    } else {
      var presets = marker ? R.TEXT_COLORS : R.FILL.length;
      if (k.color >= presets) k.color = 0;
      var order = [];
      S.recent.forEach(function (tk) { if ((!isPreset(tk) || tk < presets) && order.indexOf(tk) < 0) order.push(tk); });
      for (var i = 0; i < presets; i++) if (order.indexOf(i) < 0) order.push(i);
      h += '<div class="colors" id="colRow"><button type="button" class="sw add" id="swAdd" aria-label="' + esc(t('pick_new')) + '">' + I('plus') + '</button>';
      order.forEach(function (tk) {
        var on = k.rgb ? tk === k.rgb : tk === k.color;
        h += '<button type="button" class="sw' + (on ? ' on' : '') + '" data-tk="' + tk + '" style="--c:' + swCss(tk) + '" aria-label="' + (isPreset(tk) ? esc(t('c' + tk)) : '') + '">' + I('check') + '</button>';
      });
      h += '</div>';
    }
    if (!eraser || freeErase) {
      var maxW = eraser ? ERASER_MAX_W : MAX_W, w = eraser ? k.eraserW : (k.tool === 2 ? k.penW : k.markerW);
      var tp = Math.round(Math.sqrt(R.clamp((w - MIN_W) / (maxW - MIN_W), 0, 1)) * 100);
      h += '<div class="sl"><span class="lbl">' + esc(t('thick')) + '</span><input type="range" id="rgT" min="0" max="100" value="' + tp + '"><span class="prev" id="prev">' + previewHtml() + '</span></div>';
    }
    if (!eraser) {
      var a = k.tool === 2 ? k.penAlpha : k.markerAlpha;
      h += '<div class="sl"><span class="lbl">' + esc(t('opacity')) + '</span><input type="range" id="rgA" min="0" max="100" value="' + Math.round((a - 15) / 0.85) + '"></div>';
      h += '<div class="row">' + ['shape_free', 'shape_line', 'shape_box'].map(function (key, i) {
        return '<button type="button" class="chip ' + (shape === i ? 'on' : '') + '" data-sh="' + i + '">' + esc(t(key)) + '</button>';
      }).join('') + '</div>';
      if (marker) {
        h += '<div class="row">' + (shape !== 2 ? '<button type="button" class="chip ' + (k.snap ? 'on' : '') + '" id="chSnap">' + esc(t('snap')) + '</button>' : '') +
          '<button type="button" class="chip" id="chTip">' + esc(t(k.flat ? 'tip_flat' : 'tip_round')) + '</button></div>';
      }
    }
    card.innerHTML = h;
    card.dir = 'ltr';
    Array.prototype.forEach.call(card.querySelectorAll('[data-er]'), function (b) { b.onclick = function () { k.eraseMode = +b.dataset.er; R.inkChanged(false); }; });
    Array.prototype.forEach.call(card.querySelectorAll('[data-sh]'), function (b) {
      b.onclick = function () { if (k.tool === 2) k.penShape = +b.dataset.sh; else k.markerShape = +b.dataset.sh; R.inkChanged(false); };
    });
    var sn = D.getElementById('chSnap'); if (sn) sn.onclick = function () { k.snap = !k.snap; R.inkChanged(false); };
    var tip = D.getElementById('chTip'); if (tip) tip.onclick = function () { k.flat = !k.flat; R.inkChanged(false); };
    var add = D.getElementById('swAdd'); if (add) add.onclick = function () { openPicker(); };
    Array.prototype.forEach.call(card.querySelectorAll('[data-tk]'), function (b) {
      var tk = +b.dataset.tk;
      b.onclick = function () {
        if (isPreset(tk)) { k.color = tk; k.rgb = 0; } else k.rgb = tk;
        touchRecent(tk);
        Array.prototype.forEach.call(card.querySelectorAll('[data-tk]'), function (x) { x.classList.toggle('on', x === b); });
        var pv = D.getElementById('prev'); if (pv) pv.innerHTML = previewHtml();
        R.inkChanged(false, true);
      };
      if (!isPreset(tk)) {                                              // hold a custom colour to remove it
        var lp = 0;
        b.addEventListener('touchstart', function () { lp = setTimeout(function () { lp = -1; removeCustom(tk); }, 520); }, { passive: true });
        ['touchend', 'touchmove', 'touchcancel'].forEach(function (ev) { b.addEventListener(ev, function () { clearTimeout(lp); }, { passive: true }); });
      }
    });
    var rt = D.getElementById('rgT');
    if (rt) bindRange(rt, function (p) {
      var tt = p / 100, mw = eraser ? ERASER_MAX_W : MAX_W, v = R.clamp(MIN_W + tt * tt * (mw - MIN_W), MIN_W, mw);
      if (eraser) k.eraserW = v; else if (k.tool === 2) k.penW = v; else k.markerW = v;
      D.getElementById('prev').innerHTML = previewHtml();
      R.inkChanged(false, true);
    });
    var ra = D.getElementById('rgA');
    if (ra) bindRange(ra, function (p) {
      var v = R.clamp(15 + Math.round(p * 0.85), 15, 100);
      if (k.tool === 2) k.penAlpha = v; else k.markerAlpha = v;
      var pv = D.getElementById('prev'); if (pv) pv.innerHTML = previewHtml();
      R.inkChanged(false, true);
    });
    card.scrollTop = 0;
  }

  function removeCustom(tk) {
    S.recent = S.recent.filter(function (x) { return x !== tk; });
    if (S.ink.rgb === tk) S.ink.rgb = 0;
    saveRecent();
    R.haptic('long');
    R.inkChanged(false);
  }

  // ---------------------------------------------------------------- colour picker
  function hsvToRgb(h, s, v) {
    var c = v * s, x = c * (1 - Math.abs((h / 60) % 2 - 1)), m = v - c, r = 0, g = 0, b = 0;
    if (h < 60) { r = c; g = x; } else if (h < 120) { r = x; g = c; } else if (h < 180) { g = c; b = x; }
    else if (h < 240) { g = x; b = c; } else if (h < 300) { r = x; b = c; } else { r = c; b = x; }
    return [Math.round((r + m) * 255), Math.round((g + m) * 255), Math.round((b + m) * 255)];
  }
  function rgbToHsv(r, g, b) {
    r /= 255; g /= 255; b /= 255;
    var mx = Math.max(r, g, b), mn = Math.min(r, g, b), d = mx - mn, h = 0;
    if (d) { if (mx === r) h = ((g - b) / d) % 6; else if (mx === g) h = (b - r) / d + 2; else h = (r - g) / d + 4; h *= 60; if (h < 0) h += 360; }
    return [h, mx ? d / mx : 0, mx];
  }
  function hex6() { var c = hsvToRgb(hsv[0], hsv[1], hsv[2]); return '#' + c.map(function (n) { return ('0' + n.toString(16)).slice(-2); }).join('').toUpperCase(); }

  function openPicker() {
    var k = S.ink;
    var base = k.rgb ? R.css(k.rgb & 0xFFFFFF) : R.INK[Math.max(0, Math.min(7, k.color))];
    var n = parseInt(base.slice(1), 16);
    hsv = rgbToHsv((n >> 16) & 255, (n >> 8) & 255, n & 255);
    show('pick');
  }

  function renderPick() {
    card.dir = 'ltr';
    card.innerHTML = '<div class="ct">' + esc(t('pick_new')) + '</div><div class="sv" id="sv"><i id="svk"></i></div><div class="hue" id="hue"><i id="hk"></i></div>' +
      '<div class="hexrow"><span class="dot" id="pdot"></span><input class="hex" id="hex" maxlength="7" autocomplete="off" spellcheck="false"></div>' +
      '<div class="btns"><button class="btn" id="pNo" style="height:44px;border-radius:22px">' + esc(t('cancel')) + '</button><button class="btn pri" id="pOk" style="height:44px;border-radius:22px">' + esc(t('pick_add')) + '</button></div>';
    var sv = D.getElementById('sv'), hue = D.getElementById('hue'), hex = D.getElementById('hex');
    function paint(fromHex) {
      var rgb = hsvToRgb(hsv[0], hsv[1], hsv[2]), css = hex6();
      sv.style.setProperty('--h', hsv[0]);
      D.getElementById('svk').style.cssText = 'left:' + hsv[1] * 100 + '%;top:' + (1 - hsv[2]) * 100 + '%';
      var hk = D.getElementById('hk'); hk.style.left = (11 + hsv[0] / 360 * (hue.clientWidth - 22)) + 'px';
      hk.style.setProperty('--hc', 'hsl(' + hsv[0] + ',100%,50%)');
      D.getElementById('pdot').style.setProperty('--c', css);
      if (!fromHex) hex.value = css;
    }
    function drag(el, fn) {
      el.addEventListener('pointerdown', function (e) {
        dragging = true; el.setPointerCapture(e.pointerId); fn(e); e.preventDefault();
        var mv = function (ev) { fn(ev); }, up = function () { dragging = false; el.removeEventListener('pointermove', mv); el.removeEventListener('pointerup', up); el.removeEventListener('pointercancel', up); };
        el.addEventListener('pointermove', mv); el.addEventListener('pointerup', up); el.addEventListener('pointercancel', up);
      });
    }
    drag(sv, function (e) { var r = sv.getBoundingClientRect(); hsv[1] = R.clamp((e.clientX - r.left) / r.width, 0, 1); hsv[2] = 1 - R.clamp((e.clientY - r.top) / r.height, 0, 1); paint(); });
    drag(hue, function (e) { var r = hue.getBoundingClientRect(); hsv[0] = R.clamp((e.clientX - r.left - 11) / (r.width - 22), 0, 1) * 359.9; paint(); });
    hex.addEventListener('input', function () {
      var v = hex.value.trim().replace('#', '');
      if (/^[0-9a-fA-F]{6}$/.test(v)) { var n = parseInt(v, 16); hsv = rgbToHsv((n >> 16) & 255, (n >> 8) & 255, n & 255); paint(true); }
    });
    hex.addEventListener('keydown', function (e) { if (e.key === 'Enter') { hex.blur(); R.send({ a: 'kb', on: false }); } });
    D.getElementById('pNo').onclick = function () { show('ink'); };
    D.getElementById('pOk').onclick = function () {
      var c = hsvToRgb(hsv[0], hsv[1], hsv[2]), tk = toRgbInt(c[0], c[1], c[2]);
      S.ink.rgb = tk;
      touchRecent(tk);
      R.inkChanged(false, true);
      show('ink');
    };
    paint();
  }

  // ---------------------------------------------------------------- appearance card
  function renderLook() {
    card.dir = S.ur ? 'rtl' : 'ltr';
    var names = [t('paper'), t('sepia'), t('night')], sides = [t('tray_bottom'), t('tray_left'), t('tray_right')];
    var h = '<div class="ct">' + esc(t('look')) + '</div><div class="row">' + names.map(function (n, i) {
      return '<button type="button" class="chip grow ' + (S.th === i ? 'on' : '') + '" data-th="' + i + '">' + esc(n) + '</button>';
    }).join('') + '</div>';
    h += '<div class="sec lbl">' + esc(t('brightness')) + '</div><div class="sl"><input type="range" id="rgB" min="0" max="70" value="' + (70 - Math.round(S.dim * 100)) + '"></div>';
    h += '<div class="opt"><span>' + esc(t('awake')) + '</span><button type="button" class="switch" id="swAwake" role="switch" aria-checked="' + !!S.awake + '"><i></i></button></div>';
    h += '<div class="sec lbl">' + esc(t('tray_pos')) + '</div><div class="seg">' + sides.map(function (n, i) {
      return '<button type="button" class="chip grow ' + (S.side === i ? 'on' : '') + '" data-sd="' + i + '">' + esc(n) + '</button>';
    }).join('') + '</div>';
    h += '<div class="opt" style="margin-top:6px"><span>' + esc(t('tray_auto')) + '</span><button type="button" class="switch" id="swAuto" role="switch" aria-checked="' + !!S.auto + '"><i></i></button></div>';
    if (!S.auto) h += '<p class="hint">' + esc(t('tray_auto_hint')) + '</p>';
    h += '<button type="button" class="chip" id="chFit" style="width:100%;margin-top:8px">' + esc(t('fit')) + '  ·  ' + Math.round((S.zoom || 1) * 100) + '%</button>';
    h += '<div class="foot">' + S.total + ' ' + esc(t('pages')) + '</div>';
    card.innerHTML = h;
    Array.prototype.forEach.call(card.querySelectorAll('[data-th]'), function (b) {
      b.onclick = function () { var th = +b.dataset.th; S.th = th; document.getElementById('app').dataset.th = String(th); R.send({ a: 'theme', th: th }); R.refreshTray(); render(); };
    });
    bindRange(D.getElementById('rgB'), function (p) { S.dim = (70 - p) / 100; R.send({ a: 'dim', v: S.dim }); });
    D.getElementById('swAwake').onclick = function () { S.awake = !S.awake; this.setAttribute('aria-checked', String(S.awake)); R.send({ a: 'awake', on: S.awake }); };
    D.getElementById('swAuto').onclick = function () { S.auto = !S.auto; R.send({ a: 'trayAuto', on: S.auto }); render(); R.refreshHeader(); layout(); };
    Array.prototype.forEach.call(card.querySelectorAll('[data-sd]'), function (b) {
      b.onclick = function () { var v = +b.dataset.sd; if (v === S.side) return; S.side = v; R.send({ a: 'traySide', v: v }); trayWrap.dataset.side = String(v); render(); layout(); R.hit(); };
    });
    D.getElementById('chFit').onclick = function () { R.send({ a: 'fit' }); R.H.closeCard(); };
    card.scrollTop = 0;
  }
})();
