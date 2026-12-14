// Class screen (v1.16 Step 6i): the books inside one class (also used for "All books" and for one category).
// Same language as Library and Favorites: search pill, type chips with counts, one bar (count, sort, grid/list),
// 3-up cover grid or rounded rows, a heart on every book, "Show more" for long lists.
import { attachScrubMenu } from "./scrub-menu.js";
import { bookItemHTML, paintHeart, bookTitle } from "./book-items.js";
import { icon } from "../utils/icons.js";
import { readPercent } from "../utils/read-line.js";
import { escapeHTML } from "../utils/helpers.js";
import { haptic } from "../utils/haptics.js";
import { getFavorites, toggleFavorite } from "../utils/storage.js";

const PAGE = 60;
const VIEW_KEY = "krl_class_view_v1";
const readView = () => { try { return localStorage.getItem(VIEW_KEY) === "list" ? "list" : "grid"; } catch { return "grid"; } };
const saveView = v => { try { localStorage.setItem(VIEW_KEY, v); } catch { } };

// Sort survives re-renders of the same class (coming back from a book), resets for another class
const ui = { key: "", sort: "default" };

export function renderClassScreen(ctx) {
  const { app, lang, L, all, id, title, subtitle, books: classBooks, routeName, params, kind = "class", navigate, syncUrl, goBack, backBtnHTML, searchBooks, wireCover } = ctx;
  const ur = lang === "ur";
  const key = `${routeName}:${id || ""}`;
  if (ui.key !== key) { ui.key = key; ui.sort = "default"; }

  const S = ur
    ? { find: "اس جماعت میں تلاش کریں", findAll: "تمام کتب میں تلاش کریں", clear: "صاف کریں", sortBy: "ترتیب", viewList: "فہرست کا انداز", viewGrid: "گرڈ کا انداز", filterBy: "کتب کی قسم",
        sort: { default: "عام ترتیب", title: "عنوان", newest: "نئی پہلے" }, sortShort: { default: "عام", title: "عنوان", newest: "نئی" },
        chip: { all: L.filterAll, matn: L.filterMatn, sharah: L.filterSharah },
        count: n => n === 1 ? "1 کتاب" : `${n} کتب`, showing: (n, m) => `${n} از ${m}`, more: "مزید دکھائیں",
        noMatch: n => `“${n}” کے لیے کوئی کتاب نہیں ملی۔`, noMatchHint: "کوئی اور لفظ یا فلٹر آزمائیں۔", clearAll: "فلٹر ہٹائیں",
        emptyHint: "دوسری جماعت دیکھ لیں یا تمام کتب کھولیں۔" }
    : { find: "Search this class", findAll: "Search all books", clear: "Clear", sortBy: "Sort by", viewList: "List view", viewGrid: "Grid view", filterBy: "Book type",
        sort: { default: "Default order", title: "Title A–Z", newest: "Newest first" }, sortShort: { default: "Default", title: "Title", newest: "Newest" },
        chip: { all: L.filterAll, matn: L.filterMatn, sharah: L.filterSharah },
        count: n => `${n} ${n === 1 ? "book" : "books"}`, showing: (n, m) => `${n} of ${m}`, more: "Show more",
        noMatch: n => `No books found for “${n}”.`, noMatchHint: "Try a different word or filter.", clearAll: "Clear filters",
        emptyHint: "Try another class, or open all books." };
  const cat = kind === "category";
  const findText = all ? S.findAll : cat ? (ur ? "اس زمرے میں تلاش کریں" : "Search this category") : S.find;
  const emptyText = cat ? L.noCategoryBooks : L.noClassBooks;
  const emptyHint = cat ? (ur ? "دوسرا زمرہ دیکھ لیں یا تمام کتب کھولیں۔" : "Try another category, or open all books.") : S.emptyHint;
  const fromParams = all ? { fromCatalogue: "1" } : cat ? { fromCategory: id } : { fromClass: id };

  let type = params.type === "matn" || params.type === "sharah" ? params.type : null;
  let query = String(params.q || "");
  let view = readView(), shown = PAGE;
  const favs = new Set(getFavorites());

  const page = document.createElement("main");
  page.className = "fav-screen fv-page cl-page";
  page.setAttribute("aria-label", title);
  page.innerHTML = `<header class="fav-top">
      ${backBtnHTML("classBack", L.back)}
      <div class="fv-heading"><strong class="fav-title">${escapeHTML(title)}</strong>${subtitle ? `<small class="fv-sub">${escapeHTML(subtitle)}</small>` : ""}</div>
    </header>
    <section class="page"><div class="fv-wrap">
      <form class="search-pill lb-search fv-search" id="clSearchForm" role="search" hidden><span class="search-pill-icon" aria-hidden="true">${icon("search")}</span><input id="clSearch" type="search" placeholder="${escapeHTML(findText)}" aria-label="${escapeHTML(findText)}" autocomplete="off" enterkeyhint="search"><button class="search-pill-clear" id="clSearchClear" type="button" hidden aria-label="${escapeHTML(S.clear)}"><svg viewBox="0 0 24 24" aria-hidden="true" focusable="false"><path d="M6 6l12 12M18 6 6 18"/></svg></button></form>
      <div class="lb-chips" id="clChips" role="radiogroup" aria-label="${escapeHTML(S.filterBy)}" hidden></div>
      <div class="lb-bar fv-bar" id="clBar" hidden>
        <p class="lb-status" id="clStatus" role="status"></p>
        <div class="lb-sortwrap">
          <button type="button" class="lb-sortbtn" id="clSortBtn" aria-haspopup="menu" aria-expanded="false" aria-label="${escapeHTML(S.sortBy)}"><span id="clSortLabel"></span>${icon("chevdown")}</button>
          <div class="lb-menu" id="clMenu" role="menu" aria-label="${escapeHTML(S.sortBy)}" hidden>
            ${["default", "title", "newest"].map(k => `<button type="button" role="menuitemradio" aria-checked="false" data-sort="${k}"><span>${escapeHTML(S.sort[k])}</span>${icon("check")}</button>`).join("")}
          </div>
        </div>
        <button type="button" class="lb-viewbtn" id="clView"></button>
      </div>
      <div class="fv-list" id="clList"></div>
    </div></section>`;
  app.innerHTML = "";
  app.appendChild(page);
  page.querySelector("#classBack").onclick = () => goBack();

  const $ = s => page.querySelector(s);
  const searchForm = $("#clSearchForm"), search = $("#clSearch"), clearBtn = $("#clSearchClear"), chipsBox = $("#clChips"), bar = $("#clBar");
  const statusEl = $("#clStatus"), sortBtn = $("#clSortBtn"), menu = $("#clMenu"), viewBtn = $("#clView"), listBox = $("#clList");
  search.value = query; clearBtn.hidden = !query;
  searchForm.hidden = !(classBooks.length >= 8 || query);

  const baseParams = () => (all ? {} : { id });
  const syncRoute = () => {
    const next = baseParams();
    if (type) next.type = type;
    if (query.trim()) next.q = query.trim();
    syncUrl(routeName, next);
  };

  const typeCounts = { matn: 0, sharah: 0 };
  classBooks.forEach(b => { if (b.bookType in typeCounts) typeCounts[b.bookType]++; });
  const chipKeys = ["all", ...["matn", "sharah"].filter(k => typeCounts[k] > 0)];
  if (type && !chipKeys.includes(type)) type = null;
  const showChips = !cat && chipKeys.length > 2;
  chipsBox.hidden = !showChips;
  if (!showChips) type = null;

  function paintChips() {
    if (!showChips) return;
    chipsBox.innerHTML = chipKeys.map(k => {
      const n = k === "all" ? classBooks.length : typeCounts[k];
      const on = (type || "all") === k;
      return `<button type="button" class="lb-chip" role="radio" aria-checked="${on}" data-type="${k}">${escapeHTML(S.chip[k])}<span class="fv-n">${n}</span></button>`;
    }).join("");
  }
  function paintView() {
    const next = view === "grid" ? "list" : "grid", label = next === "list" ? S.viewList : S.viewGrid;
    viewBtn.innerHTML = icon(next);
    viewBtn.setAttribute("aria-label", label); viewBtn.title = label;
  }
  function paintSort() {
    $("#clSortLabel").textContent = S.sortShort[ui.sort];
    menu.querySelectorAll("[data-sort]").forEach(b => b.setAttribute("aria-checked", String(b.dataset.sort === ui.sort)));
  }

  const emptyHTML = (ico, head, text, cta, cls = "") =>
    `<div class="lb-empty fv-empty${cls}"><span class="lb-empty-ico">${ico}</span><h2>${escapeHTML(head)}</h2><p>${escapeHTML(text)}</p>${cta}</div>`;

  function currentList() {
    const q = query.trim();
    let list = classBooks.filter(b => !type || b.bookType === type);
    if (q) list = searchBooks(list, q);
    if (ui.sort === "title") list = list.slice().sort((a, b) => String(bookTitle(a, ur)).localeCompare(String(bookTitle(b, ur)), ur ? "ur" : "en"));
    else if (ui.sort === "newest") list = list.slice().sort((a, b) => String(b.addedAt || "").localeCompare(String(a.addedAt || "")));
    return list;
  }

  function paint(animate) {
    const q = query.trim();
    const list = currentList();
    const filtered = Boolean(q) || Boolean(type);
    bar.hidden = classBooks.length < 1;
    statusEl.textContent = filtered ? S.showing(list.length, classBooks.length) : S.count(classBooks.length);
    paintChips(); paintSort();
    listBox.classList.remove("fv-in");
    if (animate) { void listBox.offsetWidth; listBox.classList.add("fv-in"); }
    if (!classBooks.length) {
      listBox.innerHTML = emptyHTML(icon("library"), emptyText, emptyHint,
        all ? "" : `<a class="cta-btn" href="#catalogue">${escapeHTML(L.allBooks)}</a>`);
      return;
    }
    if (!list.length) {
      listBox.innerHTML = emptyHTML(icon("search"), L.noSearch, q ? S.noMatch(q) : S.noMatchHint,
        `<button type="button" class="cta-btn" data-clact="clear">${escapeHTML(S.clearAll)}</button>`, " is-nomatch");
      return;
    }
    const grid = view === "grid", part = list.slice(0, shown);
    listBox.innerHTML = `<div class="${grid ? "file-grid" : "file-list"}">${part.map(b => bookItemHTML(b, { lang, grid, faved: favs.has(b.id), pct: readPercent(b.id) })).join("")}</div>
      ${list.length > part.length ? `<div class="lb-more"><button class="lb-more-btn" type="button" data-clact="more">${escapeHTML(S.more)}<span>${list.length - part.length}</span></button></div>` : ""}`;
    listBox.querySelectorAll(".file-thumb").forEach(wireCover);
  }

  listBox.addEventListener("click", e => {
    const hb = e.target.closest("[data-heart]");
    if (hb) {
      const bid = hb.dataset.heart;
      toggleFavorite(bid);
      const now = getFavorites().includes(bid);
      if (now) favs.add(bid); else favs.delete(bid);
      paintHeart(hb, now, ur);
      hb.classList.remove("pop"); void hb.offsetWidth; hb.classList.add("pop");
      haptic("tick");
      return;
    }
    const op = e.target.closest("[data-open]");
    if (op) {
      navigate("book", { id: op.dataset.open, ...fromParams, type: type || "", q: query.trim() });
      return;
    }
    const act = e.target.closest("[data-clact]");
    if (!act) return;
    if (act.dataset.clact === "more") { shown += PAGE; paint(); }
    else { type = null; query = ""; search.value = ""; clearBtn.hidden = true; shown = PAGE; syncRoute(); paint(true); }
  });
  listBox.addEventListener("animationend", e => { if (e.target.classList?.contains("favorite-btn")) e.target.classList.remove("pop"); });
  chipsBox.addEventListener("click", e => {
    const c = e.target.closest("[data-type]");
    if (!c) return;
    const next = c.dataset.type === "all" ? null : c.dataset.type;
    if (next === type) return;
    type = next; shown = PAGE; haptic("tick"); syncRoute(); paint(true);
  });
  attachScrubMenu({ button: sortBtn, menu, onPick: k => { if (k === ui.sort) return; ui.sort = k; shown = PAGE; paint(true); } });
  viewBtn.addEventListener("click", () => {
    view = view === "grid" ? "list" : "grid"; saveView(view); haptic("tick");
    paintView(); paint(true);
  });
  searchForm.addEventListener("submit", e => { e.preventDefault(); search.blur(); });
  let timer = 0;
  search.addEventListener("input", () => {
    query = search.value; clearBtn.hidden = !query;
    clearTimeout(timer);
    timer = setTimeout(() => { shown = PAGE; syncRoute(); paint(); }, 160);
  });
  clearBtn.addEventListener("click", () => {
    clearTimeout(timer);
    search.value = ""; query = ""; clearBtn.hidden = true; shown = PAGE; syncRoute(); paint(); search.focus();
  });

  paintView();
  paint();
}
