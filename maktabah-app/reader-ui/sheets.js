/* Reader UI: contents / bookmarks / highlights / notes sheet, jump, password, highlight + sticky-note editors, book shelf. */
(function () {
  'use strict';
  var R = window.R, S = R.S, D = document, t = R.t, esc = R.esc, I = R.I;

  R.focus = function (el) { try { el.focus(); } catch (e) { /* gone */ } R.send({ a: 'kb', on: true }); };
  function dateOf(ms) { try { return new Date(ms).toLocaleDateString(S.ur ? 'ur-PK' : undefined, { year: 'numeric', month: 'short', day: 'numeric' }); } catch (e) { return ''; } }
  function arCls(s) { return R.isAr(s) ? ' ar' : ''; }

  // ---------------------------------------------------------------- annotation list (pushed by native)
  var HL = R.HL = { items: [], onChange: null };
  R.H.hlList = function (d) { HL.items = d.items || []; if (HL.onChange) HL.onChange(); };
  function byId(id) { for (var i = 0; i < HL.items.length; i++) if (HL.items[i].id === id) return HL.items[i]; return null; }

  // ---------------------------------------------------------------- contents sheet
  var cs = { tab: 0, q: '', filter: -1, layer: null };

  R.H.openContents = function (tab) {
    if (!S.opened || cs.layer) return;
    if (typeof tab === 'number') cs.tab = tab;
    R.send({ a: 'hlList', on: true });
    var l = R.layer({
      html: '<div class="tabs" id="cTabs"></div>' +
        '<div class="tools" id="cTools" hidden><input class="field" id="cQ" type="search" enterkeyhint="search" autocomplete="off" spellcheck="false" dir="auto"><button type="button" class="ib" id="cShare" aria-label="' + esc(t('share_all')) + '">' + I('share') + '</button><button type="button" class="ib" id="cClear" style="color:var(--danger)" aria-label="' + esc(t('clear_all')) + '">' + I('trash') + '</button></div>' +
        '<div class="filters" id="cFilters" hidden></div><div class="list" id="cList"></div>',
      onClose: function () { cs.layer = null; HL.onChange = null; R.H.marksChanged = null; R.send({ a: 'hlList', on: false }); }
    });
    cs.layer = l;
    var q = R.$('#cQ', l.el);
    q.value = cs.q;
    q.oninput = function () { cs.q = q.value; renderBody(); };
    q.onkeydown = function (e) { if (e.key === 'Enter') { q.blur(); R.send({ a: 'kb', on: false }); } };
    R.$('#cShare', l.el).onclick = function () { R.send({ a: 'shareAll', notes: cs.tab === 3 }); };
    R.$('#cClear', l.el).onclick = function () {
      var notes = cs.tab === 3;
      if (!rows(notes).length) return;
      R.confirm({ title: t(notes ? 'clear_q_n' : 'clear_q'), onYes: function () { R.send({ a: 'clearAll', notes: notes }); } });
    };
    HL.onChange = function () { renderTabs(); renderBody(); };
    R.H.marksChanged = function () { renderTabs(); renderBody(); };
    renderTabs(); renderBody();
  };

  function rows(notes) {
    var l = HL.items.filter(function (h) { return (h.k === 3) === notes; });
    l.sort(function (a, b) { return a.p !== b.p ? a.p - b.p : (a.y || 0) - (b.y || 0); });
    return l;
  }

  function renderTabs() {
    var el = R.$('#cTabs', cs.layer.el), nn = rows(true).length, n = rows(false).length;
    var names = [t('contents'), t('marks') + (S.marks.length ? ' ' + S.marks.length : ''), t('highlights') + (n ? ' ' + n : ''), t('notes') + (nn ? ' ' + nn : '')];
    el.innerHTML = names.map(function (s, i) { return '<button type="button" class="tab' + (cs.tab === i ? ' on' : '') + '" data-i="' + i + '">' + esc(s) + '</button>'; }).join('');
    Array.prototype.forEach.call(el.children, function (b) { b.onclick = function () { cs.tab = +b.dataset.i; renderTabs(); renderBody(); }; });
  }

  function emptyHtml(title, sub, btn) {
    return '<div class="empty"><h3>' + esc(title) + '</h3>' + (sub ? '<p>' + esc(sub) + '</p>' : '') + (btn ? '<button type="button" class="chip" id="cEmptyBtn">' + esc(btn) + '</button>' : '') + '</div>';
  }

  function renderBody() {
    var le = cs.layer.el, list = R.$('#cList', le), tools = R.$('#cTools', le), fl = R.$('#cFilters', le), hlTab = cs.tab >= 2, notes = cs.tab === 3;
    tools.hidden = !hlTab;
    R.$('#cQ', le).placeholder = t(notes ? 'search_notes' : 'search_hl');
    list.style.height = 'min(' + (hlTab ? 42 : 50) + 'vh, 440px)';
    if (!hlTab) {
      fl.hidden = true;
      var h = '';
      if (cs.tab === 1) {
        if (!S.marks.length) { list.innerHTML = emptyHtml(t('nomarks'), '', t('bm_this')); R.$('#cEmptyBtn', le).onclick = function () { R.send({ a: 'mark' }); }; return; }
        S.marks.slice().sort(function (a, b) { return a - b; }).forEach(function (p) {
          h += '<div class="li" data-p="' + (p - 1) + '" role="button"><span class="nm">' + esc(t('page') + ' ' + p) + '</span><span class="pg">' + p + '</span><button type="button" class="ib x" data-rm="' + p + '" aria-label="' + esc(t('delete')) + '">' + I('close') + '</button></div>';
        });
      } else {
        if (!S.outline.length) { list.innerHTML = emptyHtml(t('nocontents')); return; }
        S.outline.forEach(function (o, i) {
          h += '<div class="li" data-p="' + o.p + '" role="button" style="padding-inline-start:' + (6 + Math.min(o.l || 0, 4) * 16) + 'px"><span class="nm' + ((o.l || 0) === 0 ? ' b' : '') + '" dir="auto">' + esc(o.t || '—') + '</span><span class="pg">' + (o.p >= 0 ? o.p + 1 : '') + '</span></div>';
        });
      }
      list.innerHTML = h;
      Array.prototype.forEach.call(list.querySelectorAll('.li'), function (r) {
        r.onclick = function (e) {
          var rm = e.target.closest('[data-rm]');
          if (rm) { R.send({ a: 'markRemove', p: +rm.dataset.rm }); return; }
          var p = +r.dataset.p;
          if (p >= 0) { R.send({ a: 'goto', p0: p, hide: true }); cs.layer.close(); }
        };
      });
      return;
    }
    var all = rows(notes), counts = {};
    all.forEach(function (h) { counts[h.c] = (counts[h.c] || 0) + 1; });
    if (cs.filter >= 0 && !counts[cs.filter]) cs.filter = -1;
    fl.hidden = !all.length || notes;
    if (!fl.hidden) {
      var fh = '<button type="button" class="fchip' + (cs.filter === -1 ? ' on' : '') + '" data-f="-1">' + esc(t('all') + ' ' + all.length) + '</button>';
      for (var c = 0; c < 8; c++) if (counts[c]) fh += '<button type="button" class="fchip' + (cs.filter === c ? ' on' : '') + '" data-f="' + c + '" aria-label="' + esc(t('c' + c)) + '"><i style="--c:' + R.INK[c] + '"></i>' + counts[c] + '</button>';
      fl.innerHTML = fh;
      Array.prototype.forEach.call(fl.children, function (b) { b.onclick = function () { cs.filter = +b.dataset.f; renderBody(); }; });
    }
    var needle = cs.q.trim().toLowerCase();
    var shown = all.filter(function (h) {
      if (!notes && cs.filter >= 0 && h.c !== cs.filter) return false;
      var body = h.k === 3 ? h.note : h.text;
      return !needle || String(body || '').toLowerCase().indexOf(needle) >= 0;
    });
    if (!shown.length) {
      if (!all.length) {
        list.innerHTML = notes ? emptyHtml(t('no_notes'), t('no_notes_sub'), t('add_note')) : emptyHtml(t('no_hl'), t('no_hl_sub'), t('start_hl'));
        R.$('#cEmptyBtn', le).onclick = function () { cs.layer.close(); R.send({ a: notes ? 'noteFromList' : 'startMark' }); };
      } else list.innerHTML = emptyHtml(t('noresult'));
      return;
    }
    list.innerHTML = shown.map(function (h) {
      var body;
      if (h.ink) body = h.thumb ? '<img alt="" src="' + h.thumb + '">' : '<div class="q">' + esc(t(h.k === 2 ? 'shape_box' : h.marker ? 'tool_marker' : 'tool_pen')) + '</div>';
      else if (h.k === 3) body = '<div class="q note-txt' + arCls(h.note) + '" dir="auto">' + esc(h.note || t('sticker_empty')) + '</div>';
      else body = '<div class="q" dir="auto">' + esc(h.text || '—') + '</div>';
      var meta = (h.k === 3 ? t('sticker') + '  ·  ' : '') + t('page') + ' ' + h.p + (h.d ? '  ·  ' + dateOf(h.d) : '');
      return '<div class="li hl" data-id="' + esc(h.id) + '" role="button"><span class="bar" style="--c:' + h.col + '"></span><div class="mid">' + body + '<div class="meta">' + esc(meta) + '</div></div>' +
        '<button type="button" class="ib more" data-more="' + esc(h.id) + '" aria-label="' + esc(t('note')) + '">' + I('more') + '</button></div>';
    }).join('');
    Array.prototype.forEach.call(list.querySelectorAll('.li'), function (r) {
      r.onclick = function (e) {
        var id = r.dataset.id, h = byId(id);
        if (!h) return;
        if (e.target.closest('[data-more]')) { if (h.k === 3) openStk(h, false); else openHl(h); return; }
        cs.layer.close();
        R.send({ a: 'gotoHl', id: id });
      };
    });
  }

  // ---------------------------------------------------------------- jump to page
  R.H.openJump = function () {
    if (!S.opened) return;
    var l = R.layer({ title: t('jump') + '  (1 – ' + S.total + ')', html: '<input class="field big" id="jIn" type="text" inputmode="numeric" pattern="[0-9]*" autocomplete="off"><div class="btns"><button class="btn pri" id="jGo">' + esc(t('go')) + '</button></div>' });
    var inp = R.$('#jIn', l.el);
    inp.value = String(S.page);
    function go() {
      var n = parseInt(inp.value, 10);
      if (n >= 1 && n <= S.total) { R.send({ a: 'goto', p0: n - 1, hide: true }); l.close(); return; }
      inp.classList.remove('err'); void inp.offsetWidth; inp.classList.add('err');
    }
    R.$('#jGo', l.el).onclick = go;
    inp.onkeydown = function (e) { if (e.key === 'Enter') { e.preventDefault(); go(); } };
    setTimeout(function () { R.focus(inp); inp.select(); }, 280);
  };

  // ---------------------------------------------------------------- password
  R.H.needPw = function (d) {
    D.getElementById('spin').hidden = true;
    var l = R.layer({ dialog: true, dismiss: false, html: '<h2>' + esc(t('pw_title')) + '</h2><input class="field" id="pwIn" type="password" autocomplete="off" placeholder="' + esc(t('pw_hint')) + '" dir="ltr">' +
      (d.wrong ? '<div class="errmsg">' + esc(t('pw_wrong')) + '</div>' : '') + '<div class="btns"><button class="btn" id="pwNo">' + esc(t('cancel')) + '</button><button class="btn pri" id="pwOk">' + esc(t('ok')) + '</button></div>' });
    var inp = R.$('#pwIn', l.el);
    function submit() { var v = inp.value; l.close(); D.getElementById('spin').hidden = false; R.send({ a: 'pw', v: v }); }
    R.$('#pwOk', l.el).onclick = submit;
    R.$('#pwNo', l.el).onclick = function () { l.close(); R.send({ a: 'pwCancel' }); };
    inp.onkeydown = function (e) { if (e.key === 'Enter') { e.preventDefault(); submit(); } };
    setTimeout(function () { R.focus(inp); }, 260);
  };

  // ---------------------------------------------------------------- highlight editor
  function swatches(n, cur, rgb, fill) {
    var out = '';
    for (var i = 0; i < n; i++) out += '<button type="button" class="sw' + (!rgb && i === cur ? ' on' : '') + '" data-c="' + i + '" style="--c:' + (fill ? R.FILL : R.INK)[i] + '" aria-label="' + esc(t('c' + i)) + '">' + I('check') + '</button>';
    return out;
  }

  function openHl(h) {
    var cur = { c: h.c, s: h.s, rgb: h.rgb || 0 };
    var nSw = h.ink && !h.marker ? 8 : R.TEXT_COLORS;
    var styleBtns = '';
    if (!h.ink) styleBtns = [['hl', 'highlight'], ['under', 'underline'], ['strike', 'strike']].map(function (x, i) {
      return '<button type="button" class="sty' + (cur.s === i ? ' on' : '') + '" data-s="' + i + '" aria-label="' + esc(t(x[1])) + '">' + I(x[0]) + '</button>';
    }).join('');
    var quote = h.ink ? (h.thumb ? '<img alt="" src="' + h.thumb + '">' : '<div>' + esc(t(h.k === 2 ? 'shape_box' : h.marker ? 'tool_marker' : 'tool_pen')) + '</div>') : '<div dir="auto">' + esc(h.text || '—') + '</div>';
    var acts = (h.ink ? '' : '<button type="button" class="act" id="hCopy">' + I('copy') + '<span>' + esc(t('copy')) + '</span></button><button type="button" class="act" id="hShare">' + I('share') + '<span>' + esc(t('share')) + '</span></button>') +
      '<button type="button" class="act" id="hGo">' + I('go', 'flip') + '<span>' + esc(t('goto')) + '</span></button>';
    var l = R.layer({
      html: '<div class="shead"><b>' + esc(t(h.ink ? 'drawing' : 'highlight')) + '</b><span class="pgchip">' + esc(t('page') + ' ' + h.p) + '</span></div>' +
        '<div class="quote" style="--c:' + h.col + '"><span class="bar" id="hBar"></span>' + quote + '</div>' +
        '<div class="palette">' + swatches(nSw, cur.c, cur.rgb) + '<span class="sp"></span>' + styleBtns + '</div>' +
        '<div class="acts">' + acts + '</div>' +
        '<div class="btns"><button class="btn dng" id="hDel">' + esc(t('delete')) + '</button><button class="btn pri w14" id="hDone">' + esc(t('done')) + '</button></div>'
    });
    var e = l.el;
    Array.prototype.forEach.call(e.querySelectorAll('.sw'), function (b) {
      b.onclick = function () {
        var c = +b.dataset.c;
        if (cur.rgb || cur.c !== c) { R.send({ a: 'hlColor', id: h.id, c: c }); cur.c = c; cur.rgb = 0; h.c = c; h.rgb = 0; h.col = R.INK[c]; }
        Array.prototype.forEach.call(e.querySelectorAll('.sw'), function (x) { x.classList.toggle('on', x === b); });
        R.$('.quote', e).style.setProperty('--c', R.INK[c]);
      };
    });
    Array.prototype.forEach.call(e.querySelectorAll('.sty'), function (b) {
      b.onclick = function () {
        var s = +b.dataset.s;
        if (cur.s !== s) { R.send({ a: 'hlStyle', id: h.id, s: s }); cur.s = s; h.s = s; }
        Array.prototype.forEach.call(e.querySelectorAll('.sty'), function (x) { x.classList.toggle('on', x === b); });
      };
    });
    var cp = R.$('#hCopy', e); if (cp) cp.onclick = function () { R.send({ a: 'hlCopy', id: h.id }); };
    var sh = R.$('#hShare', e); if (sh) sh.onclick = function () { R.send({ a: 'hlShare', id: h.id }); };
    R.$('#hGo', e).onclick = function () { R.layers.slice().forEach(function (x) { x.close(); }); R.send({ a: 'gotoHl', id: h.id }); };
    R.$('#hDone', e).onclick = function () { l.close(); };
    R.$('#hDel', e).onclick = function () { R.send({ a: 'hlDelete', id: h.id }); l.close(); };
  }
  R.H.openHl = function (d) { openHl(d.item); };

  // ---------------------------------------------------------------- sticky-note editor
  function openStk(h, focusNote) {
    var st = { c: h.c, rgb: h.rgb || 0, a: h.a || 100, z: h.z || S.stk.def };
    var szMin = S.stk.min, szMax = S.stk.max, span = Math.log(szMax / szMin), def = S.stk.def;
    var szProg = Math.round(R.clamp(100 * Math.log(Math.max(szMin, st.z) / szMin) / span, 0, 100));
    var paper = '';
    for (var i = 0; i < 6; i++) paper += '<button type="button" class="sw' + (!st.rgb && i === st.c ? ' on' : '') + '" data-c="' + i + '" style="--c:' + R.FILL[i] + '" aria-label="' + esc(t('c' + i)) + '">' + I('check') + '</button>';
    var deleted = false;
    R.send({ a: 'stkOpen', id: h.id });
    var l = R.layer({
      html: '<div class="shead"><b>' + esc(t('sticker')) + '</b><span class="pgchip">' + esc(t('page') + ' ' + h.p) + '</span></div>' +
        '<textarea class="field note-txt' + arCls(h.note) + '" id="sNote" rows="4" dir="auto" placeholder="' + esc(t('note_hint')) + '"></textarea>' +
        '<div class="palette" style="justify-content:flex-start;gap:10px">' + paper + '</div>' +
        '<div class="sl"><span class="lbl">' + esc(t('opacity')) + '</span><input type="range" id="sOp" min="0" max="85" value="' + R.clamp(st.a - 15, 0, 85) + '"><span class="val" id="sOpV"></span><span class="prevsw" id="sPrev"><i></i></span></div>' +
        '<div class="sl"><span class="lbl">' + esc(t('size')) + '</span><input type="range" id="sSz" min="0" max="100" value="' + szProg + '"><span class="val" id="sSzV"></span><span style="width:28px;flex:none"></span></div>' +
        '<div class="btns"><button class="btn dng" id="sDel">' + esc(t('delete')) + '</button><button class="btn pri" id="sDone">' + esc(t('done')) + '</button></div>',
      onClose: function () {
        R.send({ a: 'stkClose', id: h.id, note: note.value.trim(), c: st.c, rgb: st.rgb, alpha: st.a, z: st.z, deleted: deleted });
        if (cs.layer) setTimeout(function () { R.send({ a: 'hlList', on: true }); }, 60);
      }
    });
    var e = l.el, note = R.$('#sNote', e);
    note.value = h.note || '';
    function prev() { var p = R.$('#sPrev', e); p.style.setProperty('--c', st.rgb ? R.css(st.rgb & 0xFFFFFF) : R.FILL[st.c]); p.style.setProperty('--o', st.a / 100); R.$('#sOpV', e).textContent = st.a + '%'; R.$('#sSzV', e).textContent = Math.round(st.z / def * 100) + '%'; }
    function live() { R.send({ a: 'stkLive', id: h.id, c: st.c, rgb: st.rgb, alpha: st.a, z: st.z }); }
    prev();
    note.oninput = function () { note.classList.toggle('ar', R.isAr(note.value)); };
    Array.prototype.forEach.call(e.querySelectorAll('.sw'), function (b) {
      b.onclick = function () { st.c = +b.dataset.c; st.rgb = 0; Array.prototype.forEach.call(e.querySelectorAll('.sw'), function (x) { x.classList.toggle('on', x === b); }); prev(); live(); };
    });
    R.bindRange(R.$('#sOp', e), function (p) { st.a = 15 + p; prev(); live(); });
    R.bindRange(R.$('#sSz', e), function (p) { st.z = szMin * Math.exp(span * p / 100); prev(); live(); });
    R.$('#sDone', e).onclick = function () { l.close(); };
    R.$('#sDel', e).onclick = function () { deleted = true; l.close(); };
    if (focusNote) setTimeout(function () { R.focus(note); }, 300);
  }
  R.H.openStk = function (d) { openStk(d.item, !!d.focus); };

  // ---------------------------------------------------------------- book shelf
  var picker = D.getElementById('picker'), pk = { open: false, io: null };
  var TONES = [['#2F5582', '#3E7EBF'], ['#5B3A29', '#8A5A3C'], ['#2B3F6B', '#4A66A8'], ['#5A2B4D', '#8C4A7A'], ['#3F4B1F', '#6B7F35'], ['#6B2B2B', '#A84A4A'], ['#1F4F5A', '#3A8497'], ['#4A3A1F', '#8A6D2F']];
  R.H.pickerOpen = function () { return pk.open; };
  function hash(s) { var h = 0; for (var i = 0; i < s.length; i++) h = (h * 31 + s.charCodeAt(i)) | 0; return Math.abs(h); }

  R.H.books = function (d) {
    if (pk.open) return;
    pk.open = true;
    var items = d.items || [], together = !!d.together;
    var h = '<div class="ph"><button type="button" class="ib" id="pkBack" aria-label="' + esc(t('books_close')) + '">' + I('back', 'flip') + '</button><h2>' + esc(t('books_title')) + '</h2><span class="cnt">' + items.length + '</span></div>' +
      '<div class="phint">' + esc(t(together ? 'books_hint_t' : 'books_hint')) + '</div><div class="stage">';
    if (!items.length) h += '<div class="none">' + esc(t('books_none')) + '</div>';
    else {
      h += '<div id="shelf">';
      items.forEach(function (it, i) {
        var tone = TONES[hash(it.t || '') % TONES.length];
        h += '<div class="bk' + '" data-i="' + i + '" style="transition-delay:' + (i < 6 ? 90 + i * 60 : 0) + 'ms"><div class="cover" style="--a:' + tone[0] + ';--b:' + tone[1] + '" data-open="' + i + '"><div class="ph" dir="auto">' + esc(it.t || '') + '</div><img alt="" data-k="' + esc(it.k) + '">' +
          (it.pg > 1 ? '<span class="pgb">' + esc(t('books_page') + ' ' + it.pg) + '</span>' : '') + '</div><div class="nm" dir="auto">' + esc(it.t || '') + '</div>' + (it.a ? '<div class="au" dir="auto">' + esc(it.a) + '</div>' : '') +
          '<div class="bb"><button type="button" class="o" data-open="' + i + '">' + esc(t('books_open')) + '</button>' + (together ? '<button type="button" class="t" data-tog="' + i + '">' + I('split') + esc(t('books_together')) + '</button>' : '') + '</div></div>';
      });
      h += '</div>';
    }
    h += '</div>';
    picker.innerHTML = h;
    picker.hidden = false;
    void picker.offsetWidth;
    picker.classList.add('open');
    Array.prototype.forEach.call(picker.querySelectorAll('.bk'), function (b) { b.classList.add('in'); });
    R.$('#pkBack', picker).onclick = R.H.closePicker;
    picker.onclick = function (e) {
      var o = e.target.closest('[data-open]'), g = e.target.closest('[data-tog]');
      if (o) { R.send({ a: 'openBook', k: items[+o.dataset.open].k, mode: 'here' }); }
      else if (g) { R.send({ a: 'openBook', k: items[+g.dataset.tog].k, mode: 'together' }); }
    };
    var shelf = D.getElementById('shelf');
    if (shelf && window.IntersectionObserver) {
      pk.io = new IntersectionObserver(function (es) {
        es.forEach(function (en) {
          var img = R.$('img', en.target);
          if (!img) return;
          if (en.isIntersecting && !img.src) {
            img.onload = function () { img.parentNode.classList.add('ld'); };
            img.src = '/cover?k=' + encodeURIComponent(img.dataset.k) + '&w=360';
          }
        });
      }, { root: shelf, rootMargin: '0px 400px 0px 400px' });
      Array.prototype.forEach.call(picker.querySelectorAll('.bk'), function (b) { pk.io.observe(b); });
    }
    R.hit();
  };

  R.H.closePicker = function () {
    if (!picker.classList.contains('open') && picker.hidden) return;
    pk.open = false;
    picker.classList.remove('open');
    if (pk.io) { pk.io.disconnect(); pk.io = null; }
    setTimeout(function () { if (!pk.open) { picker.hidden = true; picker.innerHTML = ''; } }, 220);
    R.send({ a: 'pickerClosed' });
    R.hit();
  };
})();
