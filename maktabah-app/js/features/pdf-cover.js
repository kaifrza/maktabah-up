// First page of a PDF as a book cover (same native thumbnail the Library uses).
// Home uses it for books opened in the offline reader: downloaded books (found by their download id)
// and PDFs opened from the phone (found by path). The catalogue cover / typeset cover stays underneath
// until the page image is ready, and stays for good if the native side cannot make one.
import { getNativePlugin } from "./download-manager.js";
import { getDownloadRecord } from "./downloads-store.js";

const memo = new Map();          // key -> Promise<string|null>   (data URL of the first page)
const MAX = 40;

/** What native needs to find the file of `book`, or null when the book is not an offline PDF. */
export function pdfCoverSource(book){
  if(!book || !book.id) return null;
  const rec = getDownloadRecord(book.id);
  if(rec && rec.downloadId !== undefined && rec.downloadId !== null) return { id: rec.downloadId, key: `kr|${rec.bookId}|${rec.size}` };
  const path = book._local && book._local.path;
  if(path) return { path, key: String(path) };
  return null;
}

function thumb(src){
  const plugin = getNativePlugin();
  if(!plugin || typeof plugin.thumbnail !== "function") return Promise.resolve(null);
  let p = memo.get(src.key);
  if(!p){
    p = plugin.thumbnail({ ...(src.id !== undefined ? { id: src.id } : { path: src.path }), key: src.key, width: 240 })
      .then(res => (res && res.data) || null)
      .catch(() => null);
    memo.set(src.key, p);
    if(memo.size > MAX) memo.delete(memo.keys().next().value);
  }
  return p;
}

/** Puts the first page on top of the `.cover` element. Safe to call with a null source. */
export function applyPdfCover(coverEl, src){
  if(!coverEl || !src) return;
  thumb(src).then(url => {
    if(!url || !coverEl.isConnected) return;
    const img = new Image();
    img.alt = "";
    img.decoding = "async";
    img.addEventListener("load", () => img.classList.add("is-loaded"), { once: true });
    img.src = url;
    coverEl.appendChild(img);
  });
}
