import test from "node:test";
import assert from "node:assert/strict";
import {
  sourceOf,
  normalizeView,
  nextView,
  formatBytes,
  totalBytes,
  progressInfo,
  buildSources,
  filterAndSort,
  buildNativeLibraryPayload
} from "./library-model.js";

test("sourceOf classifies device paths accurately", () => {
  assert.equal(sourceOf("/storage/emulated/0/Download/Maktabah/seerat.pdf"), "maktabah");
  assert.equal(sourceOf("/storage/emulated/0/Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Documents/a.pdf"), "whatsapp");
  assert.equal(sourceOf("/storage/emulated/0/Telegram/Telegram Documents/book.pdf"), "telegram");
  assert.equal(sourceOf("/storage/emulated/0/Download/tafseer.pdf"), "download");
  assert.equal(sourceOf("/storage/emulated/0/Documents/notes.pdf"), "documents");
  assert.equal(sourceOf("/storage/emulated/0/Books/random.pdf"), "other");
});

test("normalizeView and nextView cycle cleanly across editorial, grid, and list", () => {
  assert.equal(normalizeView("editorial"), "editorial");
  assert.equal(normalizeView("grid"), "grid");
  assert.equal(normalizeView("list"), "list");
  assert.equal(normalizeView("unknown"), "editorial");
  assert.equal(normalizeView(null), "editorial");
  assert.equal(nextView("editorial"), "grid");
  assert.equal(nextView("grid"), "list");
  assert.equal(nextView("list"), "editorial");
  assert.equal(nextView("invalid"), "grid");
});

test("buildSources returns empty for single source and ordered chips for multi-source", () => {
  const single = [
    { kind: "kr", id: "b1", src: "maktabah", size: 1000 },
    { kind: "kr", id: "b2", src: "maktabah", size: 2000 }
  ];
  assert.deepEqual(buildSources(single), []);

  const multi = [
    ...single,
    { kind: "dev", path: "/wa/1.pdf", src: "whatsapp", size: 4000 },
    { kind: "dev", path: "/dl/2.pdf", src: "download", size: 3000 }
  ];
  const chips = buildSources(multi);
  assert.deepEqual(chips.map(c => [c.key, c.count, c.icon]), [
    ["all", 4, "library"],
    ["maktabah", 2, "book"],
    ["whatsapp", 1, "whatsapp"],
    ["download", 1, "download"]
  ]);
});

test("filterAndSort handles recent, date, name, size and source/query filters", () => {
  const items = [
    { kind: "kr", id: "a", title: "Zaid", src: "maktabah", size: 500, date: 100, hay: "zaid" },
    { kind: "kr", id: "b", title: "Ahmad", src: "maktabah", size: 900, date: 300, hay: "ahmad" },
    { kind: "dev", path: "/wa/c.pdf", title: "Bilal", src: "whatsapp", size: 200, date: 200, hay: "bilal" }
  ];
  const progress = {
    "file:/wa/c.pdf": { page: 10, totalPages: 50, updatedAt: "2026-12-14T12:00:00Z" },
    a: { page: 5, totalPages: 100, updatedAt: "2026-12-13T12:00:00Z" }
  };

  assert.deepEqual(filterAndSort(items, { sort: "recent", progressMap: progress }).map(x => x.title), ["Bilal", "Zaid", "Ahmad"]);
  assert.deepEqual(filterAndSort(items, { sort: "name" }).map(x => x.title), ["Ahmad", "Bilal", "Zaid"]);
  assert.deepEqual(filterAndSort(items, { sort: "size" }).map(x => x.title), ["Ahmad", "Zaid", "Bilal"]);
  assert.deepEqual(filterAndSort(items, { src: "maktabah", query: "ahm" }).map(x => x.title), ["Ahmad"]);
});

test("progressInfo, formatBytes and totalBytes compute accurate metrics", () => {
  assert.equal(formatBytes(512), "512 B");
  assert.equal(formatBytes(2048), "2 KB");
  assert.equal(formatBytes(15 * 1048576), "15.0 MB");
  assert.equal(totalBytes([{ size: 100 }, { size: 250 }]), 350);
  const pLow = progressInfo({ kind: "kr", id: "x", pages: 100 }, { x: { page: 1, totalPages: 100 } });
  assert.equal(pLow.started, true);
  assert.equal(pLow.done, false);
  assert.equal(pLow.pct, 3);
  const pDone = progressInfo({ kind: "kr", id: "y", pages: 100 }, { y: { page: 99, totalPages: 100 } });
  assert.equal(pDone.done, true);
});

test("buildNativeLibraryPayload deduplicates device PDFs, resolves i18n titles, and packs progress/history", () => {
  const downloads = [
    { bookId: "b1", downloadId: 42, filename: "Seerat.pdf", title: "سیرت", titleEn: "Seerat", author: "مولانا", authorEn: "Maulana", size: 5000, savedAt: 1700000000000 },
    { bookId: "b2", downloadId: null, filename: "Fiqh.pdf", title: "فقہ", size: 2000, savedAt: 1700000005000 }
  ];
  const deviceFiles = [
    { path: "/storage/emulated/0/Download/Maktabah/seerat.pdf", name: "seerat.pdf", size: 5000, modified: 1700000000000 }, // duplicate of b1
    { path: "/storage/emulated/0/WhatsApp/Media/WhatsApp Documents/Notes.PDF", name: "Notes.PDF", size: 1200, modified: 1700000010000 }
  ];
  const books = [
    { id: "b1", title: "سیرت النبی", titleEn: "Seerat un Nabi", author: "شبلی نعمانی", authorEn: "Shibli Nomani", cover: "https://example.com/c.jpg", pages: 320 }
  ];
  const progressMap = {
    b1: { page: 160, totalPages: 320, updatedAt: "2026-12-15T08:00:00Z" },
    "file:/storage/emulated/0/WhatsApp/Media/WhatsApp Documents/Notes.PDF": { page: 12, totalPages: 12, updatedAt: "2026-12-15T09:00:00Z" }
  };
  const history = ["file:/storage/emulated/0/WhatsApp/Media/WhatsApp Documents/Notes.PDF", "b1"];
  const pagesMap = { "/storage/emulated/0/WhatsApp/Media/WhatsApp Documents/Notes.PDF|1200|1700000010000": 12 };

  const enPayload = buildNativeLibraryPayload({
    theme: "dark",
    lang: "en",
    view: "grid",
    sort: "recent",
    granted: true,
    known: true,
    downloads,
    deviceFiles,
    books,
    progressMap,
    history,
    pagesMap,
    activeDownloads: 2,
    failedDownloads: 1,
    multiSupported: true,
    mwTitles: ["Seerat", ""]
  });

  assert.equal(enPayload.theme, "dark");
  assert.equal(enPayload.lang, "en");
  assert.equal(enPayload.view, "grid");
  assert.equal(enPayload.sort, "recent");
  assert.equal(enPayload.activeDownloads, 2);
  assert.equal(enPayload.failedDownloads, 1);
  assert.deepEqual(enPayload.mwTitles, ["Seerat"]);
  assert.equal(enPayload.items.length, 3); // duplicate seerat.pdf skipped!

  const b1 = enPayload.items.find(x => x.id === "b1");
  assert.equal(b1.title, "Seerat un Nabi");
  assert.equal(b1.author, "Shibli Nomani");
  assert.equal(b1.downloadId, 42);
  assert.equal(b1.pages, 320);
  assert.equal(b1.prStarted, true);
  assert.equal(b1.prDone, false);
  assert.equal(b1.prPct, 50);
  assert.equal(b1.histRank, 1);

  const b2 = enPayload.items.find(x => x.id === "b2");
  assert.equal(b2.downloadId, -1);
  assert.equal(b2.title, "فقہ"); // falls back cleanly when titleEn missing
  assert.equal(b2.histRank, 2147483647);

  const dev = enPayload.items.find(x => x.kind === "dev");
  assert.equal(dev.title, "Notes"); // strips .PDF case-insensitively
  assert.equal(dev.src, "whatsapp");
  assert.equal(dev.pages, 12);
  assert.equal(dev.prDone, true);
  assert.equal(dev.histRank, 0);

  // Urdu titles + granted=false excludes device files
  const urPayload = buildNativeLibraryPayload({
    theme: "invalid",
    lang: "ur",
    view: "bad",
    sort: "bad",
    granted: false,
    downloads,
    deviceFiles,
    books
  });
  assert.equal(urPayload.theme, "light");
  assert.equal(urPayload.view, "editorial");
  assert.equal(urPayload.sort, "date");
  assert.equal(urPayload.items.length, 2);
  assert.equal(urPayload.items[0].title, "سیرت النبی");
  assert.doesNotThrow(() => JSON.stringify(enPayload));
});
