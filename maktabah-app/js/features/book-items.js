// Book tiles shared by the Favorites and Class screens: a 3-up cover card (grid) or a rounded row (list),
// each with a heart that adds / removes the favorite in place.
import { typesetCover, HEART } from "../components/book-card.js";
import { coverMarkup } from "../utils/cover.js";
import { icon } from "../utils/icons.js";
import { readLine } from "../utils/read-line.js";
import { escapeHTML, formatPages } from "../utils/helpers.js";

export const bookTitle = (b, ur) => ur ? b.title : (b.titleEn || b.title);
export const bookTypeLabel = (b, ur) =>
  b.isArchive ? "Archive.org" : (b.bookType === "matn" ? (ur ? "متون" : "Matn") : (ur ? "شروحات" : "Commentary"));

export const heartLabel = (faved, ur) =>
  ur ? (faved ? "پسندیدہ سے ہٹائیں" : "پسندیدہ میں شامل کریں") : (faved ? "Remove from favorites" : "Add to favorites");

// Keeps one heart button in step with the stored state (no re-render of the list)
export function paintHeart(btn, faved, ur, dim = false) {
  btn.classList.toggle("active", faved);
  btn.setAttribute("aria-pressed", String(faved));
  const label = heartLabel(faved, ur);
  btn.setAttribute("aria-label", label); btn.title = label;
  if (dim) btn.closest(".file-card, .file-row")?.classList.toggle("is-unfaved", !faved);
}

// dim: a book that is no longer a favorite stays in the list but looks quiet (Favorites screen only)
export function bookItemHTML(b, { lang, grid, faved, pct, dim = false }) {
  const ur = lang === "ur";
  const id = escapeHTML(b.id), title = escapeHTML(bookTitle(b, ur)), author = escapeHTML(b.author || "");
  const art = `${typesetCover(bookTitle(b, ur), b.author, b.id)}${b.cover ? coverMarkup(escapeHTML(b.cover)) : ""}`;
  const off = b.status !== "available";
  const unavail = ur ? "فی الحال دستیاب نہیں" : "Currently unavailable";
  const label = escapeHTML(heartLabel(faved, ur));
  const heart = `<button type="button" class="favorite-btn fv-heart${faved ? " active" : ""}" data-heart="${id}" aria-label="${label}" title="${label}" aria-pressed="${faved}">${HEART}</button>`;
  const cls = `${off ? " is-off" : ""}${dim && !faved ? " is-unfaved" : ""}`;
  if (grid) {
    return `<article class="file-card fv-card${cls}">
        <button class="file-card-main" type="button" data-open="${id}">
          <span class="cover file-card-cover file-thumb">${art}</span>
          ${readLine(b.id, lang)}
          <strong class="file-card-title">${title}</strong>
          <span class="file-card-meta"><span>${off ? escapeHTML(unavail) : (author || escapeHTML(bookTypeLabel(b, ur)))}</span></span>
        </button>${heart}</article>`;
  }
  const pages = formatPages(b.pages, lang);
  const meta = [bookTypeLabel(b, ur), pages, pct > 0 ? `${Math.round(pct)}%` : ""].filter(Boolean).map(escapeHTML).join(" · ");
  return `<article class="file-row fv-row${cls}">
        <button class="file-main" type="button" data-open="${id}">
          <span class="cover is-mini file-thumb">${art}</span>
          <span class="file-info">
            <strong class="file-title">${title}</strong>
            ${author ? `<span class="file-sub">${author}</span>` : ""}
            <span class="file-meta"><span>${meta}</span></span>
            ${off ? `<span class="file-flag">${icon("alert")}${escapeHTML(unavail)}</span>` : ""}
            ${readLine(b.id, lang, false)}
          </span>
        </button>${heart}</article>`;
}
