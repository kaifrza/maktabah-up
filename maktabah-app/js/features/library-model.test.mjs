import test from "node:test";
import assert from "node:assert/strict";
import {
  sourceOf,
  normalizeView,
  formatBytes,
  totalBytes,
  progressInfo,
  buildFolders,
  pickSpotlight,
  filterAndSort
} from "./library-model.js";

test("sourceOf classifies device paths accurately", () => {
  assert.equal(sourceOf("/storage/emulated/0/Download/Maktabah/seerat.pdf"), "maktabah");
  assert.equal(sourceOf("/storage/emulated/0/Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Documents/a.pdf"), "whatsapp");
  assert.equal(sourceOf("/storage/emulated/0/Telegram/Telegram Documents/book.pdf"), "telegram");
  assert.equal(sourceOf("/storage/emulated/0/Download/tafseer.pdf"), "download");
  assert.equal(sourceOf("/storage/emulated/0/Documents/notes.pdf"), "documents");
  assert.equal(sourceOf("/storage/emulated/0/Books/random.pdf"), "other");
});

test("normalizeView supports editorial, grid, and list with editorial fallback", () => {
  assert.equal(normalizeView("editorial"), "editorial");
  assert.equal(normalizeView("grid"), "grid");
  assert.equal(normalizeView("list"), "list");
  assert.equal(normalizeView("unknown"), "editorial");
  assert.equal(normalizeView(null), "editorial");
});

test("buildFolders returns empty for single source and ordered folders for multi-source", () => {
  const single = [
    { kind: "kr", id: "b1", src: "maktabah", size: 1000 },
    { kind: "kr", id: "b2", src: "maktabah", size: 2000 }
  ];
  assert.deepEqual(buildFolders(single), []);

  const multi = [
    ...single,
    { kind: "dev", path: "/wa/1.pdf", src: "whatsapp", size: 4000 },
    { kind: "dev", path: "/dl/2.pdf", src: "download", size: 3000 }
  ];
  const folders = buildFolders(multi);
  assert.deepEqual(folders.map(f => [f.key, f.count]), [
    ["all", 4],
    ["maktabah", 2],
    ["whatsapp", 1],
    ["download", 1]
  ]);
  assert.equal(folders[0].bytes, 10000);
});

test("pickSpotlight selects most recently read non-missing book", () => {
  const items = [
    { kind: "kr", id: "b1", title: "Book 1", pages: 300, size: 1000, date: 10 },
    { kind: "kr", id: "b2", title: "Book 2", pages: 200, size: 2000, date: 20 },
    { kind: "dev", path: "/wa/p.pdf", title: "PDF 3", pages: 100, size: 3000, date: 30 }
  ];
  const progress = {
    b1: { page: 50, totalPages: 300, updatedAt: "2026-12-10T10:00:00Z" },
    b2: { page: 90, totalPages: 200, updatedAt: "2026-12-14T10:00:00Z" },
    "file:/wa/p.pdf": { page: 20, totalPages: 100, updatedAt: "2026-12-12T10:00:00Z" }
  };

  // b2 is newest
  const s1 = pickSpotlight(items, progress, [], new Set());
  assert.equal(s1?.item.id, "b2");
  assert.equal(Math.round(s1?.progress.pct), 45);

  // When b2 is missing, falls back to next most recently read PDF 3
  const s2 = pickSpotlight(items, progress, [], new Set(["b2"]));
  assert.equal(s2?.item.path, "/wa/p.pdf");
  assert.equal(s2?.progress.page, 20);

  // Returns null when nothing started
  assert.equal(pickSpotlight(items, {}, [], new Set()), null);
});

test("filterAndSort handles recent, date, name, size and folder/query filters", () => {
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

test("formatBytes and totalBytes format readable sizes", () => {
  assert.equal(formatBytes(512), "512 B");
  assert.equal(formatBytes(2048), "2 KB");
  assert.equal(formatBytes(15 * 1048576), "15.0 MB");
  assert.equal(totalBytes([{ size: 100 }, { size: 250 }]), 350);
  assert.equal(progressInfo({ kind: "kr", id: "x", pages: 100 }, { x: { page: 1, totalPages: 100 } }).pct, 3);
});
