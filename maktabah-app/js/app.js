import { loadLibraryData, libraryNeedsSync, loadEmergencyLibrary, ensureAllBooksLoaded, searchBooksPage, resetSearchState, mergeBooksIntoLibrary, getLibraryCacheInfo, loadClassStats, loadCategoryStats, fetchBooksByIds } from "./data/data-loader.js";
import { state } from "./state.js";
import { readRoute, navigate, replaceRoute, ensureAppHistory, isAppHistoryEntry, syncHashNavigation, lockScrollSave } from "./router.js";
import { showBottomNav, hideBottomNav, tabName, BOTTOM_NAV_TABS } from "./components/bottom-nav.js";
import { haptic } from "./utils/haptics.js";
import { readPercent } from "./utils/read-line.js";
import { pdfCoverSource, applyPdfCover } from "./features/pdf-cover.js";
import { bookCard, typesetCover, paletteIndex, HEART, ARCHIVE_ICON } from "./components/book-card.js";
import { coverPalette } from "./utils/palette.js";
import { icon } from "./utils/icons.js";
import { identityFor } from "./utils/identity.js";
import { watchInsets } from "./features/insets.js";
import { ensureUrduFont } from "./features/fonts.js";
import { initPerf } from "./features/perf.js";
import { runScan } from "./features/device-scan.js";
import { watchNativePtr, syncNativePtr } from "./features/native-ptr.js";
import { searchBooks } from "./features/search.js";
import { searchArchive, getArchiveBook, hydrateArchiveBook, resolveArchivePdf, isArchiveId } from "./features/archive-search.js";
import { applyTheme, changeTheme, watchSystemTheme } from "./features/theme.js";
import { getFavorites, toggleFavorite, addHistory, getHistory, clearHistory, getBookProgress, setProgress, setLanguage, rememberOpened, getOpenedMeta } from "./utils/storage.js";
import { escapeHTML, formatPages } from "./utils/helpers.js";
import { coverMarkup, wireCover, prefetchCovers } from "./utils/cover.js";
import { downloadManager, DOWNLOAD_STATES, nativeDiagnostics, getNativePlugin, BUILD_TAG, recoverPendingDownloads } from "./features/download-manager.js";
import { openInNativeReader, nativeReaderWanted } from "./features/native-reader.js";
import { getDownloadRecord, getDownloads } from "./features/downloads-store.js";
import { renderLibrary, cleanupLibrary } from "./features/library-screen.js";
import { renderDownloadsScreen, cleanupDownloadsScreen } from "./features/downloads-screen.js";
import { initMultiWindow } from "./features/multi-window.js";
import { initHeaderBehavior } from "./features/header-behavior.js";
import { initTouchFeel } from "./features/touch-feel.js";
import { beginTransition, endTransition } from "./features/transitions.js";
import { renderMoreScreen, renderSettingsScreen, SETTINGS_SECTIONS } from "./features/more-screen.js";
import { showToast, confirmDialog as askConfirm, closeTopOverlay, clearActionToast, openSheet } from "./features/overlays.js";
import { attachScrubMenu } from "./features/scrub-menu.js";
import { renderClassScreen } from "./features/class-screen.js";
import { bookItemHTML, paintHeart, bookTitle, bookTypeLabel, heartLabel } from "./features/book-items.js";
const app = document.querySelector("#app");
let data;
let activeSearchScrollHandler = null;
function cleanupSearchScroll(){
  if(activeSearchScrollHandler){
    window.removeEventListener("scroll", activeSearchScrollHandler);
    activeSearchScrollHandler = null;
  }
}

const t = {
  ur: {
    brand:"مکتبہ", tagline:"اردو و اسلامی کتب کا ڈیجیٹل کتب خانہ", search:"کتاب، مصنف یا لفظ تلاش کریں",
    classes:"جماعت کے لحاظ سے", featured:"منتخب کتب", recent:"حال ہی میں شامل کتب", continue:"جہاں چھوڑا تھا",
    available:"دستیاب", back:"واپس", read:"پڑھیں", download:"ڈاؤنلوڈ", downloaded:"ڈاؤنلوڈ شدہ", alreadyDownloaded:"یہ کتاب پہلے سے ڈاؤنلوڈ ہے، لائبریری میں دیکھیں۔", fav:"پسندیدہ کتب", source:"اصل ماخذ",
    openSource:"اصل ویب سائٹ دیکھیں", report:"مسئلہ رپورٹ کریں", more:"مزید", empty:"ابھی کوئی کتاب موجود نہیں۔",
    clearHistory:"مطالعہ کی تاریخ صاف کریں", clearData:"مقامی ڈیٹا صاف کریں", clearOffline:"محفوظ شدہ کتب صاف کریں", confirmClear:"پسندیدہ، مطالعہ کی تاریخ اور پیش رفت صاف کر دیں؟",
    cleared:"مقامی ڈیٹا صاف کر دیا گیا۔", theme:"ظاہری انداز", language:"زبان", rights:"ذرائع اور حقوق",
    browse:"سب جماعتیں دیکھیں", allBooks:"تمام کتب", catalogue:"تمام کتب", searchResults:"تلاش کے نتائج", noSearch:"کوئی کتاب نہیں ملی",
    noSearchHint:"عنوان، مصنف یا کوئی دوسرا لفظ آزما کر دیکھیں۔", noClassBooks:"اس جماعت میں ابھی کوئی کتاب دستیاب نہیں۔", noCategoryBooks:"اس زمرے میں ابھی کوئی کتاب دستیاب نہیں۔", noFavorites:"ابھی کوئی پسندیدہ کتاب نہیں۔", filterAll:"تمام کتب", filterMatn:"متون", filterSharah:"شروحات", continueAction:"مطالعہ جاری رکھیں", pageOf:"صفحہ",
    reportSoon:"رپورٹ فیچر ابھی دستیاب نہیں ہے۔", related:"ملتی جلتی کتب", relatedHint:"اسی جماعت یا زمرے کی مزید کتب", sourceMissing:"اس کتاب کا PDF ماخذ ابھی دستیاب نہیں ہے۔", favoriteAdded:"کتاب پسندیدہ میں شامل ہوگئی۔", favoriteRemoved:"کتاب پسندیدہ سے ہٹا دی گئی۔",
    historyCleared:"مطالعہ کی تاریخ صاف کر دی گئی۔", dataCleared:"مقامی ڈیٹا صاف کر دیا گیا۔", quickClasses:"جماعتیں", quickCategories:"زمرے",
    quickFavorites:"پسندیدہ", quickHistory:"حالیہ مطالعہ", about:"مختصر تعارف", unavailable:"فی الحال دستیاب نہیں", quickSettings:"فوری ترتیبات", librarySection:"لائبریری", offlineSection:"آف لائن کتب", dataSection:"ڈیٹا اور اسٹوریج", appearanceShort:"ظاہری انداز", languageShort:"زبان", savedBooks:"محفوظ شدہ کتب", storageUsed:"استعمال شدہ جگہ", clearHistoryShort:"مطالعہ کی تاریخ صاف کریں", clearDataShort:"تمام مقامی ڈیٹا صاف کریں", clearOfflineShort:"صاف کریں", sourceRightsShort:"ذرائع اور حقوق", aboutApp:"Maktabah کے بارے میں", systemTheme:"سسٹم", lightTheme:"لائٹ", darkTheme:"ڈارک",
    syncLoading:"فہرست لوڈ ہو رہی ہے…", syncFailed:"آف لائن · فہرست اپ ڈیٹ نہیں ہوئی", syncStale:"پرانی محفوظ فہرست دکھائی جا رہی ہے", syncRetry:"دوبارہ",
    offline:"آپ آف لائن ہیں؛ محفوظ شدہ کتب دکھائی جا رہی ہیں۔", online:"انٹرنیٹ بحال ہوگیا۔", cached:"محفوظ شدہ ڈیٹا استعمال ہو رہا ہے۔", readerLoading:"کتاب لوڈ ہو رہی ہے…", readerPageError:"صفحہ دکھایا نہیں جا سکا", readerLoadError:"PDF لوڈ نہیں ہو سکی",
    openPdf:"PDF کھولیں", readerSource:"اصل ماخذ کھولیں", previous:"پچھلا صفحہ", next:"اگلا صفحہ", zoomOut:"زوم کم کریں",
    zoomIn:"زوم بڑھائیں", fullscreen:"مکمل اسکرین", hideControls:"کنٹرول چھپائیں", showControls:"کنٹرول دکھائیں", retry:"دوبارہ کوشش کریں", alternateReader:"متبادل ریڈر استعمال کریں", readerViewerHint:"اگر PDF یہاں نظر نہ آئے تو متبادل ریڈر استعمال کریں۔", readerClosed:"مطالعہ بند کر دیا گیا۔", refresh:"تازہ کریں", refreshing:"کتب تازہ کی جا رہی ہیں…", refreshed:"کتب تازہ ہوگئیں۔", refreshFailed:"تازہ کاری ناکام ہوگئی۔"
  },
  en: {
    brand:"Maktabah", tagline:"A Digital Home for Urdu & Islamic Books", search:"Search books, authors or keywords",
    classes:"Browse by Class", featured:"Featured Books", recent:"Recently Added", continue:"Continue Reading",
    available:"Available", back:"Back", read:"Read", download:"Download", downloaded:"Downloaded", alreadyDownloaded:"Already downloaded. Find it in Library.", fav:"Favorites", source:"Original Source",
    openSource:"View Original Source", report:"Report a Problem", more:"More", empty:"No books found.",
    clearHistory:"Clear reading history", clearData:"Clear local data", clearOffline:"Clear saved offline books", confirmClear:"Clear favorites, reading history and reading progress?",
    cleared:"Local data cleared.", theme:"Appearance", language:"Language", rights:"Sources & Rights",
    browse:"View all classes", allBooks:"All books", catalogue:"All books", searchResults:"Search results", noSearch:"No books found",
    noSearchHint:"Try a different title, author, or keyword.", noClassBooks:"No books are available in this class yet.", noCategoryBooks:"No books are available in this category yet.", noFavorites:"No favorite books yet.", filterAll:"All books", filterMatn:"Matn", filterSharah:"Commentary", continueAction:"Continue reading", pageOf:"Page",
    reportSoon:"Reporting is not available yet.", related:"Related books", relatedHint:"More books from the same class or category", sourceMissing:"A PDF source is not currently available for this book.", favoriteAdded:"Book added to favorites.", favoriteRemoved:"Book removed from favorites.",
    historyCleared:"Reading history cleared.", dataCleared:"Local data cleared.", quickClasses:"Classes", quickCategories:"Categories",
    quickFavorites:"Favorites", quickHistory:"Recent", about:"About this book", unavailable:"Currently unavailable", quickSettings:"Quick settings", librarySection:"Library", offlineSection:"Offline books", dataSection:"Data & storage", appearanceShort:"Appearance", languageShort:"Language", savedBooks:"Saved books", storageUsed:"Storage used", clearHistoryShort:"Clear reading history", clearDataShort:"Clear all local data", clearOfflineShort:"Clear", sourceRightsShort:"Sources & Rights", aboutApp:"About Maktabah", systemTheme:"System", lightTheme:"Light", darkTheme:"Dark",
    syncLoading:"Loading books…", syncFailed:"Offline · list not updated", syncStale:"Showing saved list", syncRetry:"Retry",
    offline:"You are offline; showing cached library data.", online:"Internet connection restored.", cached:"Using cached library data.", readerLoading:"Loading book…", readerPageError:"Page could not be rendered", readerLoadError:"Unable to load PDF",
    openPdf:"Open PDF", readerSource:"Open Source", previous:"Previous page", next:"Next page", zoomOut:"Zoom out",
    zoomIn:"Zoom in", fullscreen:"Fullscreen", hideControls:"Hide controls", showControls:"Show controls", retry:"Retry", alternateReader:"Use alternate reader", readerViewerHint:"If the PDF does not appear here, use the alternate reader.", readerClosed:"Reading closed.", refresh:"Refresh", refreshing:"Refreshing library…", refreshed:"Library refreshed.", refreshFailed:"Refresh failed."
  }
};

const langName = (c, lang) => lang === "ur" ? c.name : (c.nameEn || c.name);
function currentLang(){ return state.language; }
function setDirection(){
  const rtl = currentLang() === "ur";
  document.documentElement.lang = rtl ? "ur" : "en";
  document.documentElement.dir = rtl ? "rtl" : "ltr";
}
function httpsUrl(url){
  if(typeof url!=="string" || !url.trim()) return null;
  try{
    const u=new URL(url.trim());
    if(u.protocol==="http:") u.protocol="https:";
    return u.protocol==="https:" && !u.username && !u.password ? u.href : null;
  }catch{ return null; }
}
function validExternalUrl(url){ return httpsUrl(url)!==null; }
function openExternal(url){ const safe=httpsUrl(url); if(safe) window.open(safe, "_blank", "noopener,noreferrer"); }
function archiveIdentifierFromUrl(url){
  try{
    const u=new URL(url,location.href);
    if(!/(^|\.)archive\.org$/i.test(u.hostname))return null;
    const parts=u.pathname.split('/').filter(Boolean);
    for(const marker of ['download','details','embed']){
      const i=parts.indexOf(marker);
      if(i>=0&&parts[i+1])return decodeURIComponent(parts[i+1]);
    }
  }catch{}
  return null;
}

function readerSourceForBook(book){
  const type=String(book?.pdfSourceType||'').toLowerCase();
  const driveId=String(book?.driveFileId||'').trim();
  if(type==='drive' || driveId){
    if(driveId)return {kind:'drive',url:`https://drive.google.com/file/d/${encodeURIComponent(driveId)}/preview`};
  }
  for(const candidate of [book?.source?.pageUrl,book?.pdfUrl]){
    try{
      const u=new URL(candidate,location.href);
      const m=u.pathname.match(/^\/file\/d\/([A-Za-z0-9_-]+)/i);
      if(/(^|\.)drive\.google\.com$/i.test(u.hostname) && m?.[1]){
        return {kind:'drive',url:`https://drive.google.com/file/d/${encodeURIComponent(m[1])}/preview`};
      }
    }catch{}

    const identifier=archiveIdentifierFromUrl(candidate);
    if(identifier)return {kind:'archive',url:`https://archive.org/embed/${encodeURIComponent(identifier)}`};
  }
  const safePdf=httpsUrl(book?.pdfUrl);
  if(safePdf)return {kind:'external',url:safePdf};
  return null;
}

function driveDirectDownloadUrl(id){
  return `https://drive.usercontent.google.com/download?id=${encodeURIComponent(id)}&export=download&confirm=t`;
}

// Direct download link for a book: Google Drive uses the public export link, everything else
// (Archive.org etc.) uses the stored PDF address. Returns null when the book has no usable source.
function downloadUrlForBook(book){
  const driveId=String(book?.driveFileId||'').trim();
  if(driveId) return driveDirectDownloadUrl(driveId);
  for(const candidate of [book?.pdfUrl,book?.source?.pageUrl]){
    try{
      const u=new URL(candidate,location.href);
      const m=u.pathname.match(/^\/file\/d\/([A-Za-z0-9_-]+)/i);
      if(/(^|\.)drive\.google\.com$/i.test(u.hostname) && m?.[1]) return driveDirectDownloadUrl(m[1]);
    }catch{}
  }
  return httpsUrl(book?.pdfUrl);
}

function formatDownloadBytes(bytes){
  if(!Number.isFinite(bytes) || bytes < 0) return "—";
  const units=["B","KB","MB","GB"];
  let n=bytes, i=0;
  while(n>=1024 && i<units.length-1){ n/=1024; i++; }
  const digits=i===0?0:(n>=100?0:n>=10?1:2);
  return `${n.toFixed(digits)} ${units[i]}`;
}

function formatDownloadSpeed(bytesPerSecond){
  return Number.isFinite(bytesPerSecond) && bytesPerSecond > 0 ? `${formatDownloadBytes(bytesPerSecond)}/s` : "";
}

function formatDownloadEta(seconds){
  if(!Number.isFinite(seconds) || seconds < 0) return "";
  const total=Math.ceil(seconds);
  if(total < 60) return `${total}s`;
  const minutes=Math.floor(total/60);
  const secs=total%60;
  if(minutes < 60) return `${minutes}m ${secs}s`;
  const hours=Math.floor(minutes/60);
  return `${hours}h ${minutes%60}m`;
}

function ensureDownloadStatus(){
  let region=document.querySelector(".download-status-region");
  if(!region){
    region=document.createElement("div");
    region.className="download-status-region";
    region.setAttribute("aria-live","polite");
    region.setAttribute("aria-atomic","false");
    document.body.appendChild(region);
  }
  return region;
}

function updateDownloadStatus(payload){
  const region=ensureDownloadStatus();
  if(payload.state===DOWNLOAD_STATES.IDLE || !payload.bookId) return;

  const key=String(payload.bookId).replace(/[^A-Za-z0-9_-]/g,"_");
  clearTimeout(updateDownloadStatus["timer_"+key]);
  let card=region.querySelector('[data-download-id="'+CSS.escape(String(payload.bookId))+'"]');
  if(!card){
    card=document.createElement("section");
    card.className="download-status is-entering";
    card.dataset.downloadId=String(payload.bookId);
    region.appendChild(card);
    setTimeout(()=>card.classList.remove("is-entering"),400);
  }

  const title=payload.filename ? payload.filename.replace(/\.pdf$/i,"") : (currentLang()==="ur" ? "کتاب" : "Book");
  const ur=currentLang()==="ur";
  let statusText=ur ? "ڈاؤن لوڈ ہو رہی ہے…" : "Downloading…";
  if(payload.state===DOWNLOAD_STATES.PREPARING) statusText=ur ? "ڈاؤن لوڈ تیار ہو رہا ہے…" : "Preparing download…";
  if(payload.state===DOWNLOAD_STATES.COMPLETING) statusText=ur ? "فائل تیار ہو رہی ہے…" : "Finishing…";
  if(payload.state===DOWNLOAD_STATES.PAUSED) statusText=ur ? "ڈاؤن لوڈ رکا ہوا ہے" : "Download paused";
  if(payload.state===DOWNLOAD_STATES.CANCELLING) statusText=ur ? "ڈاؤن لوڈ منسوخ ہو رہا ہے…" : "Cancelling download…";
  if(payload.state===DOWNLOAD_STATES.HANDING_OFF) statusText=ur ? "فائل براؤزر کے حوالے کی جا رہی ہے…" : "Handing download to browser…";
  if(payload.state===DOWNLOAD_STATES.HANDED_OFF) statusText=ur ? "ڈاؤن لوڈ براؤزر کے حوالے ہوگیا" : "Download handed to browser";
  if(payload.state===DOWNLOAD_STATES.COMPLETED) statusText=ur ? "ڈاؤن لوڈ مکمل ہوگیا" : "Download complete";
  if(payload.state===DOWNLOAD_STATES.FAILED) statusText=ur ? "ڈاؤن لوڈ ناکام ہوگیا" : "Download failed";
  if(payload.state===DOWNLOAD_STATES.CANCELLED) statusText=ur ? "ڈاؤن لوڈ منسوخ ہوگیا" : "Download cancelled";

  const percent=Number.isFinite(payload.percentage) ? Math.max(0,Math.min(100,payload.percentage)) : null;
  const hasTotal=Number.isFinite(payload.totalBytes) && payload.totalBytes>0;
  let bytesLine;
  if(hasTotal) bytesLine=formatDownloadBytes(payload.downloadedBytes||0)+" / "+formatDownloadBytes(payload.totalBytes);
  else if(Number.isFinite(payload.downloadedBytes)) bytesLine=formatDownloadBytes(payload.downloadedBytes)+" · "+(ur ? "کل سائز معلوم نہیں" : "size unknown");
  else bytesLine=ur ? "سائز معلوم کیا جا رہا ہے" : "Checking file size…";

  const progressLabel=percent===null ? "" : percent.toFixed(percent>=10 ? 0 : 1)+"%";
  const speed=formatDownloadSpeed(payload.speedBytesPerSecond);
  const eta=formatDownloadEta(payload.etaSeconds);
  let details=speed;
  if(eta) details+=(details ? " · " : "")+(ur ? "باقی " : "left ")+eta;
  if(payload.state===DOWNLOAD_STATES.FAILED && payload.errorMessage) details=payload.errorMessage;
  if(payload.state===DOWNLOAD_STATES.CANCELLED) details=ur ? "آپ دوبارہ کوشش کر سکتے ہیں۔" : "You can retry this download.";
  if(payload.state===DOWNLOAD_STATES.PAUSED) details=payload.pauseReason===1
    ? (ur ? "کنکشن ٹوٹ گیا۔ جاری رکھنے کے لیے پلے دبائیں۔" : "Connection lost. Tap play to continue.")
    : (ur ? "جہاں رکا تھا وہیں سے جاری ہوگا۔" : "It will continue from where it stopped.");
  if(payload.state===DOWNLOAD_STATES.HANDED_OFF){
    details=ur ? "براؤزر اب فائل محفوظ کرے گا۔" : "Your browser is handling the file save.";
    console.info("Maktabah handoff", payload.nativeFallbackReason||"", nativeDiagnostics());
  }
  if(payload.state===DOWNLOAD_STATES.COMPLETED && payload.mode==="native") details=ur ? "فائل ڈاؤن لوڈز فولڈر میں محفوظ ہوگئی۔" : "Saved to your Downloads folder.";

  const canCancel=[DOWNLOAD_STATES.PREPARING,DOWNLOAD_STATES.DOWNLOADING,DOWNLOAD_STATES.COMPLETING,DOWNLOAD_STATES.PAUSED].includes(payload.state);
  const isPaused=payload.state===DOWNLOAD_STATES.PAUSED;
  const canPause=payload.state===DOWNLOAD_STATES.DOWNLOADING && payload.mode==="native";
  const pauseLabel=isPaused ? (ur ? "جاری رکھیں" : "Resume download") : (ur ? "ڈاؤن لوڈ روکیں" : "Pause download");
  const pauseMarkup=(canPause||isPaused) ? '<button type="button" class="download-status-pause" aria-label="'+escapeHTML(pauseLabel)+'"><i class="fa-solid '+(isPaused ? "fa-play" : "fa-pause")+'"></i></button>' : "";
  const isEnded=[DOWNLOAD_STATES.FAILED,DOWNLOAD_STATES.CANCELLED].includes(payload.state);
  const dismissMarkup=isEnded ? '<button type="button" class="download-status-dismiss" aria-label="'+escapeHTML(ur ? "بند کریں" : "Dismiss")+'"><i class="fa-solid fa-xmark"></i></button>' : "";
  const cancelLabel=ur ? "ڈاؤن لوڈ منسوخ کریں" : "Cancel download";
  const cancelMarkup=canCancel ? '<button type="button" class="download-status-cancel" aria-label="'+escapeHTML(cancelLabel)+'"><i class="fa-solid fa-xmark"></i></button>' : "";
  const canRetry=[DOWNLOAD_STATES.FAILED,DOWNLOAD_STATES.CANCELLED].includes(payload.state) && downloadManager.canRetry(payload.bookId);
  const retryMarkup=canRetry ? '<button type="button" class="download-status-retry">'+escapeHTML(ur ? "دوبارہ کوشش کریں" : "Retry")+'</button>' : "";
  let progressMarkup;
  if(percent!==null) progressMarkup='<div class="download-progress-track" role="progressbar" aria-valuemin="0" aria-valuemax="100" aria-valuenow="'+percent.toFixed(1)+'"><span style="width:'+percent+'%"></span></div>';
  else progressMarkup='<div class="download-progress-track indeterminate"><span></span></div>';
  const detailsMarkup=details ? '<div class="download-status-sub">'+escapeHTML(details)+'</div>' : "";
  const doneStates=[DOWNLOAD_STATES.COMPLETED,DOWNLOAD_STATES.HANDED_OFF];
  const badStates=[DOWNLOAD_STATES.FAILED,DOWNLOAD_STATES.CANCELLED];
  const cancellingClass=(payload.state===DOWNLOAD_STATES.CANCELLING ? " is-cancelling" : "")+(doneStates.includes(payload.state) ? " is-done" : "")+(badStates.includes(payload.state) ? " is-failed" : "")+(payload.state===DOWNLOAD_STATES.PAUSED ? " is-paused" : "");
  const iconName=doneStates.includes(payload.state) ? "fa-circle-check" : (badStates.includes(payload.state) ? "fa-triangle-exclamation" : (payload.state===DOWNLOAD_STATES.PAUSED ? "fa-pause" : "fa-download"));
  const busyAttr=[DOWNLOAD_STATES.PREPARING,DOWNLOAD_STATES.DOWNLOADING,DOWNLOAD_STATES.COMPLETING,DOWNLOAD_STATES.CANCELLING,DOWNLOAD_STATES.HANDING_OFF].includes(payload.state) ? ' aria-busy="true"' : "";
  card.className="download-status"+cancellingClass+(card.classList.contains("is-entering") ? " is-entering" : "");
  card.setAttribute("role","status");
  if(busyAttr) card.setAttribute("aria-busy","true"); else card.removeAttribute("aria-busy");
  card.innerHTML='<div class="download-status-head"><div class="download-status-title"><span class="ds-ico"><i class="fa-solid '+iconName+'"></i></span><span class="ds-text">'+escapeHTML(statusText)+'</span></div><div class="download-status-actions">'+pauseMarkup+cancelMarkup+dismissMarkup+'</div></div>'
    +'<div class="download-status-book" title="'+escapeHTML(title)+'">'+escapeHTML(title)+'</div>'
    +progressMarkup
    +'<div class="download-status-meta"><span>'+escapeHTML(bytesLine)+'</span><strong>'+escapeHTML(progressLabel)+'</strong></div>'
    +detailsMarkup+retryMarkup;

  card.querySelectorAll(".download-status-title,.download-status-book").forEach(el=>{
    el.style.cursor="pointer";
    el.onclick=()=>{ if(readRoute().route!=="transfers") navigate("transfers"); };
  });
  const cancel=card.querySelector(".download-status-cancel");
  if(cancel) cancel.onclick=()=>downloadManager.cancel(payload.bookId);
  const pauseBtn=card.querySelector(".download-status-pause");
  if(pauseBtn) pauseBtn.onclick=()=>{ pauseBtn.disabled=true; if(isPaused) downloadManager.resume(payload.bookId); else downloadManager.pause(payload.bookId); };
  const dismissBtn=card.querySelector(".download-status-dismiss");
  if(dismissBtn) dismissBtn.onclick=()=>{ clearTimeout(updateDownloadStatus["timer_"+key]); downloadManager.clearRetry(payload.bookId); card.classList.add("is-leaving"); setTimeout(()=>{ card.remove(); if(!region.children.length) region.remove(); },240); };
  const retry=card.querySelector(".download-status-retry");
  if(retry){ retry.onclick=async()=>{ retry.disabled=true; try{ await downloadManager.retry(payload.bookId); }catch(err){ console.error("Maktabah PDF retry failed",err); } }; }

  if([DOWNLOAD_STATES.COMPLETED,DOWNLOAD_STATES.HANDED_OFF,DOWNLOAD_STATES.FAILED,DOWNLOAD_STATES.CANCELLED].includes(payload.state)){
    const timerKey="timer_"+key;
    clearTimeout(updateDownloadStatus[timerKey]);
    updateDownloadStatus[timerKey]=setTimeout(()=>{
      const target=region.querySelector('[data-download-id="'+CSS.escape(String(payload.bookId))+'"]');
      const done=()=>{ if(target&&target.classList.contains("is-leaving")) target.remove(); if(!region.children.length) region.remove(); };
      if(target){ target.classList.add("is-leaving"); setTimeout(done,240); } else done();
    }, payload.state===DOWNLOAD_STATES.COMPLETED ? 3200 : (payload.state===DOWNLOAD_STATES.HANDED_OFF ? 20000 : 60000));
  }
}
downloadManager.subscribe(updateDownloadStatus);

function confirmDialog(title, message, confirmLabel, danger=false){
  return askConfirm(title, message, confirmLabel, danger, currentLang()==="ur"?"منسوخ":"Cancel");
}

function goBackInApp() {
  if (isAppHistoryEntry() && history.length > 1) history.back();
  else navigate("home", {}, { replace: true });
}

// ---- Android hardware Back ------------------------------------------------
// Only the four secondary bottom-nav tabs jump straight to Home; other screens
// (search, favorites, catalogue, class, category, book...) step back in history.
const TAB_ROOTS = new Set(["browse","downloads","more"]);
let lastExitTap = 0;
window.__krBack = function(){
  try{
    if(closeTopOverlay()) return "handled";   // sheet / dialog
    const menu = document.querySelector("#readerMoreMenu:not([hidden])");
    if(menu){ document.querySelector("#more")?.click(); if(!menu.hidden) menu.hidden = true; return "handled"; }
    if(document.querySelector(".class-search-panel.is-open")){ history.back(); return "handled"; }
    const { route } = readRoute();
    if(route !== "home"){
      if(TAB_ROOTS.has(route)) navigate("home", {}, { replace: true });
      else goBackInApp();
      return "handled";
    }
    const now = Date.now();
    if(now - lastExitTap < 2000) return "exit";
    lastExitTap = now;
    showToast(currentLang()==="ur" ? "باہر نکلنے کے لیے دوبارہ بیک دبائیں" : "Press back again to exit");
    return "handled";
  }catch(err){ console.error("back handler", err); return "exit"; }
};

let networkStatusTimer = null;
function updateNetworkStatus(mode = null) {
  const offline = mode === "offline" || (mode === null && typeof navigator !== "undefined" && navigator.onLine === false);
  const nodes = document.querySelectorAll(".network-status");
  nodes.forEach(node => {
    node.dataset.state = offline ? "offline" : "online";
    node.hidden = !offline;
    node.textContent = offline ? t[currentLang()].offline : "";
  });
}

function announceNetworkStatus(mode) {
  if (mode === "offline") {
    showToast(t[currentLang()].offline);
    updateNetworkStatus("offline");
    return;
  }
  updateNetworkStatus("online");
  if (networkStatusTimer) clearTimeout(networkStatusTimer);
  const message = t[currentLang()].online;
  showToast(message);
  networkStatusTimer = window.setTimeout(() => updateNetworkStatus(null), 2600);
}

function shell(title, content, active, opts = {}){
  const lang=currentLang();
  title = escapeHTML(title);
  app.innerHTML = "";
  const top = document.createElement("header"); top.className = `topbar ${state.route === "home" ? "topbar-home" : ""} ${(state.route === "reader" || state.route === "local") ? "topbar-reader" : ""}`;
  const hdrTitle = (active && active !== "home" && tabName(active, lang)) || title;
  top.innerHTML = `<span class="hdr-title">${hdrTitle}</span>
    <div class="topbar-actions"><span class="network-status" data-state="online" hidden role="status" aria-live="polite"></span>${opts.actions != null ? opts.actions : `${state.route !== "reader" && state.route !== "search" ? `<button class="icon-btn" id="searchBtn" type="button" aria-label="${escapeHTML(lang==="ur"?"تلاش":"Search")}" title="${escapeHTML(lang==="ur"?"تلاش":"Search")}"><i class="fa-solid fa-magnifying-glass"></i></button>` : ""}<button class="icon-btn" id="favoritesBtn" type="button" aria-label="${escapeHTML(lang==="ur"?"پسندیدہ":"Favorites")}" title="${escapeHTML(lang==="ur"?"پسندیدہ":"Favorites")}"><i class="fa-solid fa-heart"></i></button>`}</div>`;
  app.appendChild(top);
  updateNetworkStatus(null);
  const page = document.createElement("main"); page.className = "page"; page.innerHTML = content; app.appendChild(page);
  mountSyncBanner(page);
  if(state.route !== "reader") showBottomNav(active, lang); else hideBottomNav();
  const searchBtn = top.querySelector("#searchBtn");
  if(searchBtn) searchBtn.onclick = () => navigate("search",{q:""});
  const favoritesBtn = top.querySelector("#favoritesBtn");
  if(favoritesBtn) favoritesBtn.onclick = () => navigate("favorites");
  const refreshBtn = top.querySelector("#refreshBtn");
  if(refreshBtn) refreshBtn.onclick = () => refreshLibrary({ source: "button" });
  return page;
}

function detailShell(title, content, endHTML=""){
  const lang=currentLang();
  app.innerHTML="";
  const top=document.createElement("header"); top.className="detail-top";
  top.innerHTML=`<button class="icon-btn detail-back" id="bookBack" type="button" aria-label="${escapeHTML(t[lang].back)}"><svg viewBox="0 0 24 24" aria-hidden="true" focusable="false"><path d="M15 5l-7 7 7 7"/></svg></button><span class="detail-top-title" aria-hidden="true">${escapeHTML(title)}</span><span class="detail-top-end">${endHTML}<span class="network-status" data-state="online" hidden role="status" aria-live="polite"></span></span>`;
  app.appendChild(top);
  updateNetworkStatus(null);
  const page=document.createElement("main"); page.className="page"; page.innerHTML=content; app.appendChild(page);
  return page;
}

let refreshInFlight = null;

function showRefreshIndicator(stateName){
  let indicator = document.querySelector(".pull-refresh-indicator");
  if(!indicator){
    indicator = document.createElement("div");
    indicator.className = "pull-refresh-indicator";
    indicator.setAttribute("role", "status");
    indicator.setAttribute("aria-live", "polite");
    document.body.appendChild(indicator);
  }
  const lang=currentLang(), L=t[lang];
  const labels={pull:lang==="ur"?"تازہ کرنے کے لیے نیچے کھینچیں":"Pull to refresh",release:lang==="ur"?"تازہ کرنے کے لیے چھوڑ دیں":"Release to refresh",refreshing:L.refreshing,done:L.refreshed,error:L.refreshFailed};
  indicator.dataset.state=stateName;
  if(stateName!=="pull"&&stateName!=="release"){ indicator.style.transition=""; indicator.style.transform=""; indicator.style.opacity=""; }
  indicator.innerHTML = `<span class="pull-refresh-icon" aria-hidden="true"><i class="fa-solid fa-arrows-rotate"></i></span><span>${escapeHTML(labels[stateName] || labels.pull)}</span>`;
  if(stateName === "done" || stateName === "error"){
    window.setTimeout(()=>{ if(indicator.dataset.state===stateName) indicator.remove(); }, 1300);
  }
  return indicator;
}

function searchHasResults(){ return Boolean(document.querySelector(".sr-screen #libPanel")); }

async function refreshSearchScreen(){
  resetSearchState();
  searchSession={ ...searchSession, books:[], done:false };
  archiveSession={ ...archiveSession, books:[], page:0, done:false, started:false, meta:{} };
  lastRenderedRoute="";
  await renderRouteOnce();
  const pending=[searchLoadInFlight,searchIaInFlight].filter(Boolean).map(p=>Promise.resolve(p).catch(()=>{}));
  if(pending.length) await Promise.race([Promise.all(pending), new Promise(r=>setTimeout(r,15000))]);
}

async function refreshLibrary({source="pull"}={}){
  if(refreshInFlight) return refreshInFlight;
  if((state.route === "reader" || state.route === "local")) return;
  const startedAt=Date.now();
  if(state.route==="downloads") runScan();
  const button=document.querySelector("#refreshBtn");
  refreshInFlight=(async()=>{
    if(button){ button.disabled=true; button.classList.add("is-spinning"); button.setAttribute("aria-busy","true"); }
    const quiet = source === "native";
    if(!quiet) showRefreshIndicator("refreshing");
    try{
      if(state.route==="search"){
        await refreshSearchScreen();
      }else{
        const next=await loadLibraryData({force:true});
        data=next;
        state.dataReady=true;
        syncAttempts=0; setSyncState("ok");
        updateNetworkStatus(null);
        lastRenderedRoute="";
        await renderRouteOnce();
      }
      const elapsed=Date.now()-startedAt;
      if(elapsed<500) await new Promise(r=>setTimeout(r,500-elapsed));
      if(!quiet) showRefreshIndicator("done");
      return {ok:true};
    }catch(error){
      console.error("Maktabah refresh failed",error);
      if(!quiet) showRefreshIndicator("error");
      showToast(t[currentLang()].refreshFailed);
      return {ok:false,error};
    }finally{
      const currentButton=document.querySelector("#refreshBtn");
      if(currentButton){ currentButton.disabled=false; currentButton.classList.remove("is-spinning"); currentButton.removeAttribute("aria-busy"); }
      refreshInFlight=null;
    }
  })();
  return refreshInFlight;
}

const SYNC_ROUTES = ["home","browse","catalogue","class","category"];
let syncState = "idle";
let syncInFlight = null, syncTimer = 0, syncAttempts = 0;

function syncBannerKind(){
  const info = getLibraryCacheInfo();
  const placeholder = info.source === "local-fallback" || info.source === "empty";
  if(syncState === "loading" && (placeholder || info.stale)) return "loading";
  if(syncState === "failed" && placeholder) return "failed";
  if(syncState === "failed" && info.stale) return "stale";
  return "";
}
function buildSyncBanner(){
  const kind = syncBannerKind();
  if(!kind) return null;
  const L = t[currentLang()];
  const el = document.createElement("div");
  el.className = "sync-banner"; el.dataset.state = kind;
  el.setAttribute("role","status"); el.setAttribute("aria-live","polite");
  const msg = kind === "loading" ? L.syncLoading : kind === "stale" ? L.syncStale : L.syncFailed;
  el.innerHTML = `<i class="fa-solid ${kind === "loading" ? "fa-arrows-rotate sync-spin" : "fa-triangle-exclamation"}" aria-hidden="true"></i><span>${escapeHTML(msg)}</span>${kind === "loading" ? "" : `<button type="button" class="sync-retry">${escapeHTML(L.syncRetry || L.retry)}</button>`}`;
  const btn = el.querySelector(".sync-retry");
  if(btn) btn.onclick = () => backgroundSync();
  return el;
}
function mountSyncBanner(page){
  page = page || document.querySelector("main.page");
  if(!page) return;
  const old = page.querySelector(":scope > .sync-banner");
  const banner = SYNC_ROUTES.includes(state.route) ? buildSyncBanner() : null;
  if(old && !banner){      // sync finished: let the strip fold away instead of vanishing
    if(old.classList.contains("is-leaving")) return;
    old.classList.add("is-leaving");
    setTimeout(() => old.remove(), 240);
    return;
  }
  old?.remove();
  if(banner) page.prepend(banner);
}
function setSyncState(next){ syncState = next; mountSyncBanner(); }
function scheduleSyncRetry(){
  clearTimeout(syncTimer);
  const delays = [15000, 45000, 120000, 300000];
  const wait = delays[Math.min(Math.max(syncAttempts - 1, 0), delays.length - 1)];
  syncTimer = setTimeout(() => {
    if(syncState !== "failed") return;
    if(document.hidden || navigator.onLine === false) scheduleSyncRetry(); else backgroundSync();
  }, wait);
}
function rerenderAfterSync(){
  const route = readRoute().route;
  if(!SYNC_ROUTES.includes(route)) return;
  if(document.querySelector(".class-search-panel.is-open")) return;
  lastRenderedRoute = "";
  renderRouteOnce();
}
function backgroundSync(){
  if(syncInFlight) return syncInFlight;
  clearTimeout(syncTimer);
  setSyncState("loading");
  syncInFlight = (async () => {
    try{
      const next = await loadLibraryData({ force:true });
      data = next; state.dataReady = true; syncAttempts = 0;
      setSyncState("ok");
      rerenderAfterSync();
    }catch(error){
      syncAttempts += 1;
      console.warn("Maktabah catalogue sync failed", error);
      setSyncState("failed");
      scheduleSyncRetry();
    }finally{ syncInFlight = null; }
  })();
  return syncInFlight;
}
window.addEventListener("online", () => { if(syncState === "failed") backgroundSync(); });
document.addEventListener("visibilitychange", () => { if(!document.hidden && syncState === "failed" && !syncInFlight) backgroundSync(); });

function startBootWatchdog(){
  setTimeout(() => {
    if(!document.querySelector(".boot")) return;
    console.warn("Maktabah boot watchdog: forcing first render");
    try{ data = loadEmergencyLibrary(); state.dataReady = true; lastRenderedRoute = ""; renderRouteOnce(); }
    catch(error){ renderBootError(error); }
  }, 6000);
}

window.__krNativeRefresh = () => { haptic("confirm"); Promise.resolve(refreshLibrary({source:"native"})).finally(()=>{ try{ getNativePlugin()?.refreshDone?.(); }catch{} }); };

function installPullToRefresh(){
  if(window.__krPullRefreshInstalled) return;
  window.__krPullRefreshInstalled=true;
  const PTR_ROUTES = new Set(["home","catalogue","browse","class","category","favorites","search","more","downloads"]);
  const SLOP = 14;
  const RESIST = 0.5;
  const TRIGGER = 80;
  const MAX = 120;
  const COOLDOWN_MS = 4000;
  let t0 = 0, startY = 0, startX = 0, pull = 0, active = false, pulling = false, lastScrollAt = 0, lastRefreshAt = 0;
  window.addEventListener("scroll",()=>{ lastScrollAt = Date.now(); },{passive:true});

  const insideScroller = el => {
    for(let n = el; n && n !== document.body && n !== document.documentElement; n = n.parentElement){
      if(!(n instanceof HTMLElement)) continue;
      const cs = getComputedStyle(n);
      if((/(auto|scroll)/.test(cs.overflowY) && n.scrollHeight > n.clientHeight + 1) ||
         (/(auto|scroll)/.test(cs.overflowX) && n.scrollWidth > n.clientWidth + 1)) return true;
    }
    return false;
  };
  const blocked = () => !PTR_ROUTES.has(state.route) || (state.route === "search" && !searchHasResults()) || refreshInFlight || Date.now() - lastRefreshAt < COOLDOWN_MS ||
    document.querySelector("[data-kr-overlay], .class-search-panel.is-open, .lr-sheet-wrap.open");
  const reset = (keepIndicator=false) => {
    active = false; pulling = false; pull = 0;
    const ind = document.querySelector(".pull-refresh-indicator");
    if(ind && !keepIndicator && ind.dataset.state !== "refreshing") ind.remove();
  };

  document.addEventListener("touchstart",e=>{
    active = false; pulling = false; pull = 0;
    if(window.__krNativePtr || e.touches.length !== 1 || blocked()) return;
    if(window.scrollY > 0 || Date.now() - lastScrollAt < 160) return;
    if(insideScroller(e.target)) return;
    startY = e.touches[0].clientY; startX = e.touches[0].clientX; t0 = Date.now(); active = true;
  },{passive:true});

  document.addEventListener("touchmove",e=>{
    if(!active) return;
    if(e.touches.length !== 1 || window.scrollY > 0){ reset(); return; }
    const dy = e.touches[0].clientY - startY, dx = e.touches[0].clientX - startX;
    if(!pulling){
      if(dy < 0 || Math.abs(dx) > Math.abs(dy)){ if(Math.abs(dx) > SLOP || dy < -SLOP) reset(); return; }
      if(dy < SLOP || Math.abs(dx) > dy * 0.6) return;
      pulling = true;
    }
    if(dy <= 0){ reset(); return; }
    pull = Math.min(MAX, (dy - SLOP) * RESIST);
    const ind = showRefreshIndicator(pull >= TRIGGER ? "release" : "pull");
    ind.style.transition = "none";
    ind.style.transform = `translate(-50%, ${Math.min(58, pull * 0.75)}px)`;
    ind.style.opacity = String(Math.min(1, pull / 28));
    const icon = ind.querySelector(".pull-refresh-icon i");
    if(icon) icon.style.transform = `rotate(${Math.round(pull / TRIGGER * 270)}deg)`;
    if(e.cancelable) e.preventDefault();
  },{passive:false});

  const finish = () => {
    if(!active) return;
    const go = pulling && pull >= TRIGGER && Date.now() - t0 >= 280;
    reset(go);
    if(go){ lastRefreshAt = Date.now(); refreshLibrary({source:"pull"}); }
  };
  document.addEventListener("touchend",finish,{passive:true});
  document.addEventListener("touchcancel",()=>reset(),{passive:true});
}

let searchObserver = null;
let searchLoadInFlight = null;
let searchIaInFlight = null;
let searchSession = { q: "", books: [], done: false };
let searchRequestToken = 0;
let archiveSession = { q: "", books: [], page: 0, done: false, started: false, tab: "lib", filter: "all", meta: {} };
let iaObserver = null;

function leadCard(book, lang){
  const ur=lang==="ur", L=t[lang];
  const title=ur?book.title:(book.titleEn||book.title);
  const progress=getBookProgress(book.id);
  const percent=Math.max(0,Math.min(100,Math.round(readPercent(book.id)||Number(progress?.percent)||0)));
  const pageNo=Number(progress?.page)||0, total=Number(progress?.totalPages)||Number(book.pages)||0;
  const label=(pageNo&&total)?(ur?`صفحہ ${pageNo} از ${total}`:`Page ${pageNo} of ${total}`)
    :(percent?(ur?`${percent}% مکمل`:`${percent}% complete`):(ur?"مطالعہ شروع کریں":"Ready to start"));
  const el=document.createElement("article");
  el.className=`home-lead tc-${paletteIndex(book.id)}`; el.id="homeLead"; el.tabIndex=0; el.setAttribute("role","link");
  el.setAttribute("aria-label",(ur?"مطالعہ جاری رکھیں: ":"Continue reading: ")+title);
  el.innerHTML=`<div class="cover is-mini lead-cover">${typesetCover(title,book.author,book.id)}${book.cover?coverMarkup(escapeHTML(book.cover),escapeHTML(title)):""}</div>
    <div class="lead-copy"><span class="lead-kicker">${escapeHTML(L.continue)}</span><h2 class="lead-title">${escapeHTML(title)}</h2>${book.author?`<p class="lead-author">${escapeHTML(book.author)}</p>`:""}
    <div class="lead-progress" title="${escapeHTML(label)}"><div class="lead-bar" role="progressbar" aria-label="${escapeHTML(label)}" aria-valuemin="0" aria-valuemax="100" aria-valuenow="${percent}"><span style="width:${percent}%"></span></div><small class="lead-meta">${escapeHTML(percent&&pageNo&&total?`${label} · ${percent}%`:label)}</small></div></div>
    <span class="lead-resume" aria-hidden="true"><i class="fa-solid fa-arrow-${ur?"left":"right"}"></i></span>`;
  const coverBox=el.querySelector(".lead-cover");
  wireCover(coverBox);
  applyPdfCover(coverBox,pdfCoverSource(book));         // downloaded / offline PDF: its first page is the cover
  const img=coverBox.querySelector("img");
  if(img) img.addEventListener("load",()=>{
    const pal=coverPalette(img);
    if(pal) for(const [k,v] of Object.entries(pal)) el.style.setProperty(k,v);
  },{once:true});
  const open=()=>book._local?navigate("local",book._local):openReader(book.id);   // _local: not in the catalogue, only the offline reader can open it
  el.addEventListener("click",open);
  el.addEventListener("keydown",e=>{ if((e.key==="Enter"||e.key===" ")&&e.target===el){ e.preventDefault(); open(); } });
  return el;
}

function historyRow(book, lang){
  const ur=lang==="ur";
  const title=ur?book.title:(book.titleEn||book.title);
  const progress=getBookProgress(book.id);
  const percent=Math.max(0,Math.min(100,Math.round(readPercent(book.id)||Number(progress?.percent)||0)));
  const el=document.createElement("button"); el.type="button"; el.className="home-row";
  el.setAttribute("aria-label",(ur?"کتاب کھولیں: ":"Open book: ")+title);
  el.innerHTML=`<div class="cover is-mini row-cover">${typesetCover(title,book.author,book.id)}${book.cover?coverMarkup(escapeHTML(book.cover),escapeHTML(title)):""}</div>
    <span class="row-copy"><span class="row-title">${escapeHTML(title)}</span>${book.author?`<span class="row-author">${escapeHTML(book.author)}</span>`:""}${percent?`<span class="row-bar" role="progressbar" aria-valuemin="0" aria-valuemax="100" aria-valuenow="${percent}"><span style="width:${percent}%"></span></span>`:""}</span>
    <i class="fa-solid fa-chevron-${ur?"left":"right"} row-go" aria-hidden="true"></i>`;
  wireCover(el.querySelector(".row-cover"));
  applyPdfCover(el.querySelector(".row-cover"),pdfCoverSource(book));
  el.addEventListener("click",()=>book._local?navigate("local",book._local):navigate("book",{id:book.id}));
  return el;
}

function welcomeCard(lang){
  const ur=lang==="ur", L=t[lang];
  const el=document.createElement("section"); el.className="home-welcome"; el.id="homeLead";
  el.innerHTML=`<div class="welcome-copy"><h2 class="welcome-title">${escapeHTML(L.tagline)}</h2>
    <button class="cta-btn" id="welcomeBrowse" type="button">${ur?"جماعتیں دیکھیں":"Browse classes"}<i class="fa-solid fa-arrow-${ur?"left":"right"}"></i></button></div>
    <svg class="welcome-art" viewBox="0 0 120 120" aria-hidden="true" focusable="false"><g fill="none" stroke="currentColor" stroke-width="1.4"><rect x="22" y="22" width="76" height="76" rx="6"/><rect x="22" y="22" width="76" height="76" rx="6" transform="rotate(45 60 60)"/><circle cx="60" cy="60" r="25"/><circle cx="60" cy="60" r="10"/></g></svg>`;
  el.querySelector("#welcomeBrowse").onclick=()=>navigate("browse",{by:"class"});
  return el;
}

function renderHome(){
  const lang=currentLang(), L=t[lang], ur=lang==="ur";
  const recent=(data.recentBooks || data.books);
  const openedMeta=getOpenedMeta();
  const openedBook=id=>{ const m=openedMeta[id]; return m&&m.title?{id,title:m.title,titleEn:m.titleEn||m.title,author:m.author||"",authorEn:m.authorEn||"",cover:"",status:"available",_local:m.local||null}:null; };
  const findBook=id=>data.byId?.get(id) || data.books.find(b=>b.id===id) || getArchiveBook(id) || openedBook(id);
  const historyBooks=getHistory().map(findBook).filter(Boolean).slice(0,6);
  const earlier=historyBooks.slice(1);
  const shownAbove=new Set(historyBooks.slice(0,1+4).map(b=>b.id));             // hero + the 4 "recently opened" rows
  const recentShelfBooks=recent.filter(b=>!shownAbove.has(b.id));
  const seeAll=ur?"سب دیکھیں":"See all";
  const head=(id,title,sub,href)=>`<div class="section-head"><div><h2 class="section-title">${title}</h2>${sub?`<p class="section-subtitle">${sub}</p>`:""}</div>${href?`<a class="section-link" href="${href}">${seeAll}</a>`:""}</div>`;
  const page=shell(ur?"السلام علیکم":"Assalamu alaikum", `
    ${historyBooks.length?`<div id="homeLeadSlot"></div>`:`<section class="section home-shelf-section" id="continueSection">${head("continue",L.continue,"",null)}<div class="hp-empty hp-hint-slot">${icon("book")}<strong>${ur?"ابھی کوئی کتاب شروع نہیں کی":"No book started yet"}</strong><p>${ur?"جب آپ کوئی کتاب کھولیں گے تو یہاں سے آپ وہیں سے پڑھنا جاری رکھ سکیں گے جہاں چھوڑا تھا۔":"Open any book and it will appear here, so you can pick up right where you left off."}</p><button class="cta-btn" id="homeBrowse" type="button">${ur?"کتب دیکھیں":"Browse books"}</button></div></section>`}
    ${earlier.length?`<section class="section home-shelf-section" id="earlierSection">${head("earlier",ur?"حال ہی میں کھولی گئی":"Recently opened","",null)}<div class="home-list" id="earlierList"></div></section>`:`<section class="section home-shelf-section" id="earlierSection">${head("earlier",ur?"حال ہی میں کھولی گئی":"Recently opened","",null)}<div class="hp-empty hp-hint-slot">${icon("clock")}<strong>${ur?"ابھی کوئی ریکارڈ نہیں":"Nothing opened yet"}</strong><p>${ur?"آپ جو کتابیں کھولیں گے وہ یہاں فہرست میں نظر آئیں گی۔":"Books you open will be listed here for quick access."}</p></div></section>`}
    ${recentShelfBooks.length?`<section class="section home-shelf-section" id="recentSection">${head("recent",L.recent,"","#catalogue")}<div class="shelf" id="recentShelf"></div></section>`:recent.length?"":`<section class="section home-shelf-section" id="recentSection">${head("recent",L.recent,"",null)}<div class="hp-empty">${icon("book")}<strong>${ur?"کتابوں کی فہرست ابھی دستیاب نہیں":"The book list isn't available yet"}</strong><p>${ur?"انٹرنیٹ چیک کر کے فہرست دوبارہ لوڈ کریں۔":"Check your connection and load the list again."}</p><button class="cta-btn" id="homeRetry" type="button">${icon("refresh")}${ur?"دوبارہ لوڈ کریں":"Reload list"}</button></div></section>`}`,"home");
  page.classList.add("home-page");
  if(state.prevRoute!=="home") page.classList.add("hp-animate");

  if(historyBooks.length) page.querySelector("#homeLeadSlot")?.appendChild(leadCard(historyBooks[0],lang));

  const fillShelf=(selector,books,href)=>{
    const target=page.querySelector(selector); if(!target) return;
    books.forEach((b,i)=>{ const card=bookCard(b,lang,(a,id)=>a==="book"?navigate("book",{id}):null); card.style.setProperty("--ci",String(Math.min(i,7))); 
      const rl=card.querySelector(":scope > .read-line"), cv=card.querySelector(".card-cover");
      if(rl&&cv) cv.appendChild(rl);                       // progress sits on the cover, not floating under it
      target.appendChild(card); });
  };
  const earlierList=page.querySelector("#earlierList");
  if(earlierList) earlier.slice(0,4).forEach(b=>earlierList.appendChild(historyRow(b,lang)));
  fillShelf("#recentShelf",recentShelfBooks.slice(0,10),"#catalogue");
  hydrateMissingBooks(getHistory().slice(0,10),()=>{
    if(state.route==="home"){ lastRenderedRoute=""; renderRouteOnce(); }
  });

  loadClassStats().catch(error=>console.warn('Maktabah class stats unavailable.', error));

  page.querySelector("#homeBrowse")?.addEventListener("click",()=>navigate("browse",{by:"class"}));
  page.querySelector("#homeRetry")?.addEventListener("click",()=>refreshLibrary({source:"button"}));
}

function syncUrl(route, params, flag){
  const keep = flag && history.state?.[flag];
  replaceRoute(route, params);
  if(keep) history.replaceState({...history.state,[flag]:true},"");
  lastRenderedRoute = location.hash || "#home";
}

const missingBookIds = new Set();
function hydrateMissingBooks(ids, onFound){
  const all=[...new Set(ids)].filter(Boolean);
  const missingIa=all.filter(id=>isArchiveId(id) && !getArchiveBook(id) && !missingBookIds.has(id)).slice(0,12);
  if(missingIa.length){
    Promise.all(missingIa.map(id=>hydrateArchiveBook(id).then(b=>{ if(!b) missingBookIds.add(id); return b; }).catch(()=>null)))
      .then(found=>{ if(found.some(Boolean)) onFound?.(); });
  }
  const missing=all.filter(id=>!isArchiveId(id) && !id.startsWith("file:") && !data.byId?.get(id) && !missingBookIds.has(id));
  if(!missing.length) return;
  fetchBooksByIds(missing).then(found=>{
    const got=new Set(found.map(b=>b.id));
    missing.forEach(id=>{ if(!got.has(id)) missingBookIds.add(id); });
    if(found.length) onFound?.();
  }).catch(()=>{});
}

function renderClass(id, all=false){
  const lang=currentLang(), L=t[lang], c=all?null:data.classes.find(x=>x.id===id); if(!all && !c)return navigate("browse",{by:"class"},{replace:true});
  const title=all?L.catalogue:langName(c,lang), routeName=all?"catalogue":"class";
  const books=all?(data.books||[]):(data.byClass?.get(id) || data.books.filter(b=>(b.classIds||[b.classId]).includes(id)));
  const other=all?"":(lang==="ur"?(c.nameEn||""):(c.name||""));
  renderClassScreen({
    app, lang, L, all, id, title, subtitle:other&&other!==title?other:"", books, routeName, params:readRoute().params,
    navigate, syncUrl:(route,params)=>syncUrl(route,params), goBack:()=>goBackInApp(), backBtnHTML, searchBooks, wireCover
  });
}

function browseSegHTML(by,ur){
  const tabs=[["class",ur?"جماعت":"Class"],["category",ur?"زمرہ":"Category"]];
  return `<div class="br-seg" role="radiogroup" aria-label="${ur?"براؤز کا انداز":"Browse by"}" style="--k:${by==="category"?1:0}"><span class="br-seg-ind" aria-hidden="true"></span>${tabs.map(([k,n])=>`<button type="button" class="br-seg-btn" role="radio" aria-checked="${k===by}" data-by="${k}">${escapeHTML(n)}</button>`).join("")}</div>`;
}

function renderCardList({title,sub,route,pageClass,kind,items,allCard,getLocalTotal,loadStats,statsLabel,onOpen}){
  const lang=currentLang(), L=t[lang], ur=lang==="ur";
  const page=shell(title,`${route==="browse"?browseSegHTML(kind,ur):""}<header class="tab-head"><div><h1 class="tab-title">${title}</h1><p class="tab-sub">${sub}</p></div></header><div class="class-list" id="cardList"></div>`,route);
  page.querySelector(".br-seg")?.addEventListener("click",e=>{
    const b=e.target.closest("[data-by]"); if(!b||b.dataset.by===kind) return;
    haptic("tick");
    try{localStorage.setItem(BROWSE_KEY,b.dataset.by);}catch{}
    navigate("browse",{by:b.dataset.by},{replace:true});
  });
  page.classList.add("classes-page",pageClass);
  const list=page.querySelector("#cardList");
  const urDigits=n=>String(n).replace(/\d/g,d=>"۰۱۲۳۴۵۶۷۸۹"[d]);
  const countText=n=>ur?`${n===null?"—":urDigits(n)} کتب`:`${n===null?"—":n} ${n===1?"Book":"Books"}`;
  const fill=(row,stat)=>{
    const count=row.querySelector(".cc-pill-text")||row.querySelector(".class-count");
    if(!stat){ count.textContent=countText(null); row.classList.remove("is-empty"); return; }
    count.textContent=countText(stat.total||0);
    row.classList.toggle("is-empty",!stat.total);
  };
  const complete=getLibraryCacheInfo().complete;
  if(allCard){
    const allRow=document.createElement("a");
    allRow.className="class-row is-all"; allRow.href=allCard.href; allRow.style.setProperty("--i",0);
    allRow.innerHTML=`<span class="class-ico">${icon("library")}</span><span class="class-text"><span class="class-name">${escapeHTML(allCard.name)}</span><span class="class-count">${escapeHTML(allCard.sub)}</span></span><i class="fa-solid fa-chevron-${ur?"left":"right"} class-go" aria-hidden="true"></i>`;
    list.appendChild(allRow);
  }
  items.forEach((c,i)=>{
    const row=document.createElement("button");
    const idn=identityFor(kind,c);
    row.type="button"; row.className=`class-row tc-${idn.tone}`; row.dataset.itemId=c.id; row.style.setProperty("--i",Math.min(i+(allCard?1:0),10));
    const mainName=ur?(c.name||c.nameEn||""):(c.nameEn||c.name||""), subName=ur?(c.nameEn||""):(c.name||"");
    const subLang=ur?"en":"ur", mainLang=(ur||!c.nameEn)?"ur":"en";
    row.classList.add("cc");
    row.innerHTML=`<span class="cc-art" aria-hidden="true"></span><span class="cc-title class-name"><span class="cc-t" lang="${mainLang}">${escapeHTML(mainName)}</span></span>${subName?`<span class="cc-sub"><span class="cc-t" lang="${subLang}">${escapeHTML(subName)}</span></span>`:""}<span class="cc-pill" lang="${lang}"><span class="cc-pill-text"></span></span>`;
    row.onclick=()=>onOpen(c);
    fill(row, complete?{total:getLocalTotal(c)}:null);
    list.appendChild(row);
  });
  loadStats().then(stats=>{
    if(!stats || !page.isConnected) return;
    list.querySelectorAll(".class-row[data-item-id]").forEach(row=>{ const stat=stats[row.dataset.itemId]; if(stat) fill(row,stat); });
  }).catch(error=>console.warn(`Maktabah ${statsLabel} stats unavailable.`, error));
}

const BROWSE_KEY="krl_browse_by_v1";
function renderBrowse(by){
  if(by!=="class"&&by!=="category"){ try{ by=localStorage.getItem(BROWSE_KEY)==="category"?"category":"class"; }catch{ by="class"; } }
  else { try{localStorage.setItem(BROWSE_KEY,by);}catch{} }
  if(by==="category") renderCategories(); else renderClasses();
}

function renderClasses(){
  const lang=currentLang(), L=t[lang], ur=lang==="ur";
  renderCardList({
    title:L.classes,
    sub:ur?"اپنی جماعت منتخب کریں اور متعلقہ کتب دیکھیں":"Choose a class to browse its books",
    route:"browse", pageClass:"classes-screen", kind:"class",
    items:data.classes,
    allCard:{href:"#catalogue",name:L.allBooks,sub:ur?"پوری لائبریری ایک جگہ":"The whole library in one place"},
    getLocalTotal:c=>(data.byClass?.get(c.id)||[]).length,
    loadStats:loadClassStats, statsLabel:"class",
    onOpen:c=>navigate("class",{id:c.id})
  });
}

function renderCategories(){
  const lang=currentLang(), ur=lang==="ur";
  renderCardList({
    title:ur?"زمرے":"Categories",
    sub:ur?"موضوع کے لحاظ سے کتب دیکھیں":"Browse books by topic",
    route:"browse", pageClass:"categories-page", kind:"category",
    items:data.categories,
    getLocalTotal:c=>(data.byCategory?.get(c.id)||[]).length,
    loadStats:loadCategoryStats, statsLabel:"category",
    onOpen:c=>navigate("category",{id:c.id})
  });
}

function renderCategory(id){
  const lang=currentLang(), L=t[lang], c=data.categories.find(x=>x.id===id);
  if(!c)return navigate("browse",{by:"category"},{replace:true});
  const title=langName(c,lang);
  const books=data.byCategory?.get(id) || data.books.filter(b=>(b.categoryIds||[]).includes(id));
  const other=lang==="ur"?(c.nameEn||""):(c.name||"");
  renderClassScreen({
    app, lang, L, all:false, kind:"category", id, title, subtitle:other&&other!==title?other:"", books, routeName:"category", params:readRoute().params,
    navigate, syncUrl:(route,params)=>syncUrl(route,params), goBack:()=>goBackInApp(), backBtnHTML, searchBooks, wireCover
  });
}

const RECENT_SEARCH_KEY="krl_recent_searches_v1";
function getRecentSearches(){
  try{const v=JSON.parse(localStorage.getItem(RECENT_SEARCH_KEY)||"[]");return Array.isArray(v)?v.filter(x=>typeof x==="string"&&x.trim()).slice(0,8):[];}catch{return [];}
}
function addRecentSearch(q){
  q=String(q||"").trim(); if(!q) return;
  try{const list=[q,...getRecentSearches().filter(x=>x.toLowerCase()!==q.toLowerCase())].slice(0,8);localStorage.setItem(RECENT_SEARCH_KEY,JSON.stringify(list));}catch{}
}
function clearRecentSearches(){ try{localStorage.removeItem(RECENT_SEARCH_KEY);}catch{} }

function renderSearch(q){
  cleanupSearchScroll();
  const lang=currentLang(),L=t[lang],ur=lang==="ur";
  q=String(q||"").trim();
  const S=ur
    ?{label:"تلاش کے نتائج",searching:"نتائج تلاش کی جا رہی ہیں…",clear:"صاف کریں",clearInput:"تلاش صاف کریں",recent:"حالیہ تلاشیں",hint:"کتاب کا نام، مصنف یا کوئی لفظ لکھ کر تلاش کریں۔",browse:"تمام کتب دیکھیں",classes:"جماعتیں",categories:"زمرے",retry:"دوبارہ کوشش کریں",failed:"نتائج لوڈ نہیں ہو سکے۔",failedHint:"انٹرنیٹ چیک کر کے دوبارہ کوشش کریں۔",loading:"مزید نتائج لوڈ ہو رہے ہیں…",done:"تمام نتائج دکھا دیے گئے ہیں۔",moreErr:"نتائج لوڈ نہیں ہو سکے۔ دوبارہ کوشش کریں۔",none:"کوئی نتیجہ نہیں ملا"}
    :{label:"Search results",searching:"Searching…",clear:"Clear",clearInput:"Clear search",recent:"Recent searches",hint:"Type a title, author or any word to search.",browse:"Browse all books",classes:"Classes",categories:"Categories",retry:"Try again",failed:"Could not load results.",failedHint:"Check your connection and try again.",loading:"Loading more results…",done:"All matching results loaded.",moreErr:"Could not load more results.",none:"No results found"};
  const recents=q?[]:getRecentSearches();
  const chip=(txt,attr)=>`<button type="button" class="sr-chip" ${attr}>${escapeHTML(txt)}</button>`;
  const emptyQuery=`<section class="sr-start" id="srStart">
      ${recents.length?`<div class="sr-sec-head"><h2>${S.recent}</h2><button type="button" class="sr-link" id="srClearRecents">${S.clear}</button></div><div class="sr-chips">${recents.map(r=>chip(r,`data-q="${escapeHTML(r)}"`)).join("")}</div>`
        :`<div class="sr-hint"><span class="sr-hint-ico" aria-hidden="true">${icon("search")}</span><p>${S.hint}</p></div>`}
      <div class="sr-chips sr-browse"><button type="button" class="sr-chip is-soft" id="srClasses">${S.classes}</button><button type="button" class="sr-chip is-soft" id="srCategories">${S.categories}</button><button type="button" class="sr-chip is-soft" id="srAll">${S.browse}</button></div>
    </section>`;
  const skeletons=Array.from({length:6},()=>`<div class="sr-skel" aria-hidden="true"><div class="sr-skel-cover"></div><div class="sr-skel-line"></div><div class="sr-skel-line short"></div></div>`).join("");
  const A=ur
    ?{tabLib:"لائبریری",label:"Archive.org کے نتائج",intro:"یہ کتب Archive.org سے ہیں۔ آپ انہیں یہیں پڑھ اور ڈاؤنلوڈ کر سکتے ہیں۔",searching:"Archive.org سے تلاش ہو رہی ہے…",loading:"مزید نتائج لوڈ ہو رہے ہیں…",more:"مزید نتائج",done:"Archive.org کے تمام نتائج دکھا دیے گئے ہیں۔",none:"Archive.org پر بھی کوئی نتیجہ نہیں ملا",noneHint:"کوئی دوسرا لفظ، یا کتاب کا نام انگریزی/رومن میں آزما کر دیکھیں۔",fail:"Archive.org سے رابطہ نہیں ہو سکا۔",failHint:"انٹرنیٹ چیک کر کے دوبارہ کوشش کریں۔",retry:"دوبارہ کوشش کریں",nudgeText:"مطلوبہ کتاب نہیں ملی؟",nudgeBtn:"Archive.org میں تلاش کریں",emptyCta:"Archive.org میں تلاش کریں",tabs:"تلاش کے ذرائع",fLabel:"زبان",fAll:"سب",fUr:"اردو",fOther:"دیگر زبانیں",urduNote:"اردو لفظوں میں بھی تلاش کیا گیا:",noFilter:"اس فلٹر میں ابھی کوئی کتاب نہیں ملی۔",showAll:"سب کتب دکھائیں"}
    :{tabLib:"Library",label:"Archive.org results",intro:"These books come from Archive.org. You can read and download them right here.",searching:"Searching Archive.org…",loading:"Loading more results…",more:"Load more results",done:"All Archive.org results are shown.",none:"No results on Archive.org either",noneHint:"Try another word, or the title in English / Roman letters.",fail:"Archive.org could not be reached.",failHint:"Check your connection and try again.",retry:"Try again",nudgeText:"Can't find your book?",nudgeBtn:"Search Archive.org",emptyCta:"Search Archive.org",tabs:"Search sources",fLabel:"Language",fAll:"All",fUr:"Urdu",fOther:"Other languages",urduNote:"Also searched in Urdu script:",noFilter:"No books match this filter yet.",showAll:"Show all books"};
  const tabsMarkup=`<div class="sr-tabs" role="tablist" aria-label="${escapeHTML(A.tabs)}">
      <button type="button" role="tab" class="sr-tab is-active" id="tabLib" aria-selected="true" aria-controls="libPanel"><span>${A.tabLib}</span><em class="sr-tab-n" id="tabLibN"></em></button>
      <button type="button" role="tab" class="sr-tab" id="tabIa" aria-selected="false" aria-controls="iaPanel" tabindex="-1">${ARCHIVE_ICON}<span>Archive.org</span><em class="sr-tab-n" id="tabIaN"></em></button>
    </div>`;
  const iaPanelMarkup=`<div class="sr-panel" id="iaPanel" role="tabpanel" aria-labelledby="tabIa" hidden>
      <header class="sr-head"><p class="sr-label">${A.label}</p><h1 class="sr-query">“<bdi>${escapeHTML(q)}</bdi>”</h1><p class="sr-sub" id="iaSummary" aria-live="polite"></p></header>
      <p class="ia-intro">${ARCHIVE_ICON}<span>${A.intro}</span></p>
      <p class="ia-urdu-note" id="iaNote" hidden></p>
      <div class="ia-tools" id="iaTools" role="group" aria-label="${escapeHTML(A.fLabel)}" hidden>
        <button type="button" class="ia-chip" data-f="all" aria-pressed="true">${A.fAll}</button>
        <button type="button" class="ia-chip" data-f="ur" aria-pressed="false">${A.fUr}</button>
        <button type="button" class="ia-chip" data-f="other" aria-pressed="false">${A.fOther}</button>
      </div>
      <div class="grid book-grid" id="iaGrid"></div>
      <div class="ia-foot" id="iaFoot" aria-live="polite"></div>
    </div>`;
  const page=document.createElement("main");
  page.className="sr-screen sr-page"; page.setAttribute("aria-label",ur?"تلاش":"Search");
  page.innerHTML=`<header class="sr-top">
      ${backBtnHTML("searchBack",L.back)}
      <form class="search-pill sr-pill" id="searchForm" role="search"><span class="search-pill-icon" aria-hidden="true">${icon("search")}</span><input id="searchInput" type="search" value="${escapeHTML(q)}" autocomplete="off" enterkeyhint="search" aria-label="${escapeHTML(L.search)}" placeholder="${escapeHTML(L.search)}"><button class="search-pill-clear" id="searchClear" type="button" aria-label="${S.clearInput}" ${q?"":"hidden"}><i class="fa-solid fa-xmark"></i></button></form>${q?tabsMarkup:""}
    </header>
    <section class="page sr-body">${q?`<div class="sr-panel" id="libPanel" role="tabpanel" aria-labelledby="tabLib"><header class="sr-head"><p class="sr-label">${S.label}</p><h1 class="sr-query">“<bdi>${escapeHTML(q)}</bdi>”</h1><p class="sr-sub" id="searchSummary" aria-live="polite">${S.searching}</p></header>
    <div class="grid book-grid" id="books">${skeletons}</div>
    <div class="catalogue-loader" id="searchLoader" data-state="idle" aria-live="polite"><span class="catalogue-loader-spinner" aria-hidden="true"><i class="fa-solid fa-arrows-rotate"></i></span><span id="searchLoaderText"></span><button type="button" class="sr-link sr-loader-retry" id="searchLoaderRetry" hidden>${S.retry}</button></div></div>${iaPanelMarkup}`:emptyQuery}</section>`;
  app.innerHTML=""; app.appendChild(page);
  searchObserver?.disconnect(); searchObserver=null;
  iaObserver?.disconnect(); iaObserver=null;
  const $=s=>page.querySelector(s);
  const input=$("#searchInput"),clearBtn=$("#searchClear");
  const tabLib=$("#tabLib"),tabIa=$("#tabIa"),tabLibN=$("#tabLibN"),tabIaN=$("#tabIaN"),libPanel=$("#libPanel"),iaPanel=$("#iaPanel"),iaGrid=$("#iaGrid"),iaFoot=$("#iaFoot"),iaSummary=$("#iaSummary");

  $("#searchBack").onclick=()=>goBackInApp();
  let lastY=window.scrollY;
  activeSearchScrollHandler=()=>{
    if(!page.isConnected){cleanupSearchScroll();return;}
    if(Math.abs(window.scrollY-lastY)>12 && document.activeElement===input) input.blur();
    lastY=window.scrollY;
  };
  window.addEventListener("scroll",activeSearchScrollHandler,{passive:true});
  input.addEventListener("input",()=>{clearBtn.hidden=!input.value;});
  clearBtn.onclick=()=>{input.value="";clearBtn.hidden=true;input.focus();};
  const run=(text)=>{
    const next=String(text||"").trim();
    if(!next){input.focus();return;}
    if(next===q) return;
    navigate("search",{q:next},{replace:state.route==="search"});
  };
  $("#searchForm").onsubmit=e=>{e.preventDefault();input.blur();run(input.value);};

  if(!q){
    page.querySelectorAll(".sr-chip[data-q]").forEach(b=>b.onclick=()=>run(b.dataset.q));
    $("#srClearRecents")?.addEventListener("click",()=>{clearRecentSearches();renderSearch("");});
    $("#srClasses").onclick=()=>navigate("browse",{by:"class"});
    $("#srCategories").onclick=()=>navigate("browse",{by:"category"});
    $("#srAll").onclick=()=>navigate("catalogue");
    setTimeout(()=>{try{input.focus();}catch{}},60);
    return;
  }

  const token=++searchRequestToken;
  searchLoadInFlight=null;
  if(searchSession.q!==q) searchSession={q,books:[],done:false};
  const target=$("#books"),loader=$("#searchLoader"),loaderText=$("#searchLoaderText"),retryBtn=$("#searchLoaderRetry");
  const setLoader=(mode)=>{
    loader.dataset.state=mode;
    retryBtn.hidden=mode!=="error";
    loaderText.textContent=mode==="loading"?S.loading:mode==="done"?S.done:mode==="error"?S.moreErr:"";
  };
  const clearSkeleton=()=>target.querySelectorAll(".sr-skel").forEach(n=>n.remove());
  const updateSummary=(count,done)=>{
    tabLibN.textContent=`${count}${done?"":"+"}`;
    $("#searchSummary").textContent=ur?(count===1&&done?"1 کتاب":`${count}${done?"":"+"} کتب`):`${count}${done?"":"+"} ${count===1&&done?"book":"books"}`;
  };
  const showEmpty=()=>{
    target.innerHTML=`<div class="sr-empty"><span class="sr-empty-ico" aria-hidden="true">${icon("search")}</span><strong>${escapeHTML(L.noSearch)}</strong><p>${escapeHTML(ur?`“${q}” کے لیے کوئی نتیجہ نہیں ملا۔ ${L.noSearchHint}`:`No results for “${q}”. ${L.noSearchHint}`)}</p><div class="sr-empty-actions"><button type="button" class="sr-cta ia-cta" id="srEmptyIa">${ARCHIVE_ICON}<span>${A.emptyCta}</span></button><button type="button" class="sr-chip is-soft" id="srEmptyClear">${S.clearInput}</button><button type="button" class="sr-chip is-soft" id="srEmptyAll">${S.browse}</button></div></div>`;
    target.classList.add("is-empty");
    $("#srEmptyClear").onclick=()=>{input.value="";clearBtn.hidden=true;input.focus();};
    $("#srEmptyAll").onclick=()=>navigate("catalogue");
    $("#srEmptyIa").onclick=()=>setTab("ia");
    $("#searchSummary").textContent=S.none;
    tabLibN.textContent="0";
  };
  const showFailed=()=>{
    target.innerHTML=`<div class="sr-empty"><span class="sr-empty-ico is-warn" aria-hidden="true">${icon("alert")}</span><strong>${S.failed}</strong><p>${S.failedHint}</p><div class="sr-empty-actions"><button type="button" class="sr-cta" id="srRetry">${S.retry}</button><button type="button" class="sr-chip is-soft ia-chip-btn" id="srFailedIa">${ARCHIVE_ICON}<span>${A.emptyCta}</span></button></div></div>`;
    target.classList.add("is-empty");
    $("#searchSummary").textContent="";
    $("#srRetry").onclick=()=>{target.classList.remove("is-empty");target.innerHTML=skeletons;$("#searchSummary").textContent=S.searching;loadMore();};
    $("#srFailedIa").onclick=()=>setTab("ia");
    tabLibN.textContent="";
  };
  let savedRecent=false;
  const openBook=(a,id)=>a==="book"?navigate("book",{id}):null;

  let iaBusy=false,iaFailed=false;
  const iaState=()=>{ if(archiveSession.q!==q) archiveSession={q,books:[],page:0,done:false,started:false,tab:"lib",filter:"all",meta:{}}; return archiveSession; };
  const iaTools=$("#iaTools"),iaNote=$("#iaNote");
  const iaChips=[...iaPanel.querySelectorAll(".ia-chip")];
  const iaVisible=b=>{ const f=iaState().filter; return f==="all"||(f==="ur"?Boolean(b.isUrdu):!b.isUrdu); };
  const iaShown=()=>iaState().books.filter(iaVisible);
  const iaCount=()=>{
    const st=iaState(), n=st.books.length, shown=iaShown().length, plus=st.done?"":"+";
    tabIaN.textContent=n?`${n}${plus}`:"";
    iaSummary.textContent=st.filter!=="all"
      ?(ur?`${shown} کتب (کل ${n}${plus})`:`${shown} of ${n}${plus}`)
      :(ur?(n===1&&st.done?"1 کتاب":`${n}${plus} کتب`):`${n}${plus} ${n===1&&st.done?"book":"books"}`);
  };
  const iaChrome=()=>{
    const st=iaState();
    iaTools.hidden=!st.books.length;
    iaChips.forEach(c=>c.setAttribute("aria-pressed",String(c.dataset.f===st.filter)));
    const uq=st.meta?.urduQuery;
    iaNote.hidden=!uq;
    if(uq) iaNote.innerHTML=`${escapeHTML(A.urduNote)} <bdi dir="rtl" lang="ur">${escapeHTML(uq)}</bdi>`;
  };
  const iaFooter=mode=>{
    if(mode==="loading") iaFoot.innerHTML=`<p class="ia-note"><i class="fa-solid fa-arrows-rotate ia-spin" aria-hidden="true"></i> ${escapeHTML(A.loading)}</p>`;
    else if(mode==="more") iaFoot.innerHTML=`<button type="button" class="sr-chip is-soft ia-more">${escapeHTML(A.more)}</button>`;
    else if(mode==="done") iaFoot.innerHTML=`<p class="ia-note">${escapeHTML(A.done)}</p>`;
    else if(mode==="error") iaFoot.innerHTML=`<p class="ia-note is-warn">${escapeHTML(A.fail)}</p><button type="button" class="sr-chip is-soft ia-more">${escapeHTML(A.retry)}</button>`;
    else iaFoot.innerHTML="";
    iaFoot.querySelector(".ia-more")?.addEventListener("click",()=>{ iaFailed=false; iaLoad(); });
  };
  const iaEmptyState=(failed)=>{
    iaGrid.innerHTML=`<div class="sr-empty"><span class="sr-empty-ico${failed?" is-warn":""}" aria-hidden="true">${icon(failed?"alert":"search")}</span><strong>${escapeHTML(failed?A.fail:A.none)}</strong><p>${escapeHTML(failed?A.failHint:A.noneHint)}</p>${failed?`<div class="sr-empty-actions"><button type="button" class="sr-cta" id="iaRetry">${escapeHTML(A.retry)}</button></div>`:""}</div>`;
    iaGrid.classList.add("is-empty");
    iaGrid.querySelector("#iaRetry")?.addEventListener("click",()=>{ iaFailed=false; iaLoad(); });
    iaSummary.textContent=failed?"":(ur?"کوئی نتیجہ نہیں":"No results");
    tabIaN.textContent=failed?"":"0";
    iaTools.hidden=true;
    iaFoot.innerHTML="";
  };
  const iaRender=()=>{
    const st=iaState(), list=iaShown();
    iaGrid.querySelectorAll(".sr-skel,.sr-empty").forEach(n=>n.remove());
    iaGrid.classList.remove("is-empty");
    iaGrid.replaceChildren(...list.map(b=>bookCard(b,lang,openBook)));
    if(!list.length&&st.books.length){
      iaGrid.classList.add("is-empty");
      iaGrid.innerHTML=`<div class="sr-empty"><span class="sr-empty-ico" aria-hidden="true">${icon("search")}</span><strong>${escapeHTML(A.noFilter)}</strong><div class="sr-empty-actions"><button type="button" class="sr-cta" id="iaShowAll">${escapeHTML(A.showAll)}</button></div></div>`;
      iaGrid.querySelector("#iaShowAll").onclick=()=>iaSetFilter("all");
    }
    iaChrome(); iaCount();
  };
  const iaSetFilter=f=>{
    const st=iaState(); if(st.filter===f) return;
    st.filter=f; iaRender();
    if(!st.done&&iaShown().length<6) iaLoad();
  };
  iaChips.forEach(c=>c.onclick=()=>iaSetFilter(c.dataset.f));
  const iaAddCards=books=>books.filter(iaVisible).forEach(b=>iaGrid.appendChild(bookCard(b,lang,openBook)));
  const iaLoadRun=async()=>{
    const st=iaState();
    if(iaBusy||st.done)return;
    iaBusy=true; st.started=true;
    let again=false;
    if(!st.books.length){ iaGrid.classList.remove("is-empty"); iaGrid.innerHTML=skeletons; iaSummary.textContent=A.searching; iaFoot.innerHTML=""; }
    else iaFooter("loading");
    try{
      const res=await searchArchive(q,{page:st.page+1});
      if(!page.isConnected||token!==searchRequestToken)return;
      iaGrid.querySelectorAll(".sr-skel").forEach(n=>n.remove());
      st.page+=1; st.done=Boolean(res.done); st.meta=res.meta||st.meta;
      const have=new Set(st.books.map(b=>b.id));
      const fresh=res.books.filter(b=>!have.has(b.id));
      fresh.forEach(b=>st.books.push(b));
      if(!st.books.length){ iaEmptyState(false); return; }
      if(iaGrid.classList.contains("is-empty")||iaGrid.querySelector(".sr-empty")) iaRender(); else { iaAddCards(fresh); iaChrome(); iaCount(); }
      iaFooter(st.done?"done":"more");
      if(!st.done&&st.filter!=="all"&&iaShown().length<6&&st.page<6) again=true;
    }catch(error){
      console.warn("Archive.org search failed",error);
      if(!page.isConnected||token!==searchRequestToken)return;
      iaFailed=true;
      iaGrid.querySelectorAll(".sr-skel").forEach(n=>n.remove());
      if(!st.books.length) iaEmptyState(true); else iaFooter("error");
    }finally{ iaBusy=false; }
    if(again) iaLoad();
  };
  const iaLoad=()=>{
    const p=iaLoadRun();
    searchIaInFlight=p;
    const clear=()=>{ if(searchIaInFlight===p) searchIaInFlight=null; };
    p.then(clear,clear);
    return p;
  };
  const setTab=(name,{scroll=true}={})=>{
    const ia=name==="ia", st=iaState();
    st.tab=name;
    libPanel.hidden=ia; iaPanel.hidden=!ia;
    [[tabLib,!ia],[tabIa,ia]].forEach(([btn,on])=>{ btn.classList.toggle("is-active",on); btn.setAttribute("aria-selected",String(on)); btn.tabIndex=on?0:-1; });
    if(ia&&!st.started) iaLoad();
    if(scroll){ try{ window.scrollTo({top:0,left:0,behavior:"auto"}); }catch{} }
  };
  tabLib.onclick=()=>setTab("lib");
  tabIa.onclick=()=>setTab("ia");
  const offerArchive=()=>{
    if(target.classList.contains("is-empty")||libPanel.querySelector(".ia-nudge"))return;
    const el=document.createElement("div");
    el.className="ia-nudge";
    el.innerHTML=`<span class="ia-nudge-ico" aria-hidden="true">${ARCHIVE_ICON}</span><p>${escapeHTML(A.nudgeText)}</p><button type="button" class="sr-chip is-soft">${escapeHTML(A.nudgeBtn)}</button>`;
    el.querySelector("button").onclick=()=>setTab("ia");
    libPanel.appendChild(el);
  };
  iaObserver=new IntersectionObserver(entries=>{
    const st=iaState();
    if(entries.some(e=>e.isIntersecting)&&st.started&&st.books.length&&!iaFailed&&!iaPanel.hidden) iaLoad();
  },{root:null,rootMargin:"0px 0px 500px 0px",threshold:0.01});
  iaObserver.observe(iaFoot);
  {
    const st=iaState();
    if(st.started&&st.books.length){
      iaRender(); iaFooter(st.done?"done":"more");
    }else if(st.started&&st.done){ iaEmptyState(false); }
    if(st.tab==="ia") setTab("ia",{scroll:false});
  }
  const loadMore=async()=>{
    if(token!==searchRequestToken || searchLoadInFlight || state.route!=="search" || !page.isConnected)return;
    searchLoadInFlight=(async()=>{
      setLoader("loading");
      try{
        let result,remoteFailed=false;
        try{
          result=await searchBooksPage(q,{pageSize:20});
        }catch(remoteError){
          remoteFailed=true;
          console.warn("Maktabah server search unavailable; using cached catalogue.",remoteError);
          result={results:searchBooks(data.books,q).slice(0,20),done:true};
        }
        if(token!==searchRequestToken || !page.isConnected)return;
        clearSkeleton();
        if(result.results?.length){
          mergeBooksIntoLibrary(result.results);
          const have=new Set([...target.querySelectorAll(".book-card")].map(c=>c.dataset.bookId));
          searchBooks(result.results,q).forEach(b=>{
            if(have.has(b.id))return; have.add(b.id);
            searchSession.books.push(b);
            target.appendChild(bookCard(b,lang,openBook));
          });
        }
        if(token===searchRequestToken) searchSession.done=remoteFailed?false:Boolean(result.done);
        const count=target.querySelectorAll(".book-card").length;
        if(count&&!savedRecent){savedRecent=true;addRecentSearch(q);}
        const info=getLibraryCacheInfo();
        const unreliable=remoteFailed&&(!info.complete||info.source==="local-fallback"||info.source==="empty");
        if(!count&&result.done){ if(unreliable){showFailed();setLoader("idle");} else showEmpty(); }
        else updateSummary(count,Boolean(result.done));
        if(result.done){ setLoader(count?"done":"idle"); searchObserver?.disconnect(); searchObserver=null; offerArchive(); }
        else setLoader("idle");
      }catch(error){
        console.error("Maktabah search failed",error);
        if(token!==searchRequestToken || !page.isConnected)return;
        clearSkeleton();
        if(!target.querySelector(".book-card")){ showFailed(); setLoader("idle"); }
        else setLoader("error");
      }finally{ if(token===searchRequestToken) searchLoadInFlight=null; }
    })();
    return searchLoadInFlight;
  };
  retryBtn.onclick=()=>loadMore();
  if(searchSession.books.length){
    clearSkeleton();
    searchSession.books.forEach(b=>target.appendChild(bookCard(b,lang,openBook)));
    savedRecent=true;
    updateSummary(searchSession.books.length,searchSession.done);
    if(searchSession.done){ setLoader("done"); offerArchive(); return; }
  }else if(searchSession.done){
    clearSkeleton(); showEmpty(); offerArchive(); return;
  }
  searchObserver=new IntersectionObserver(entries=>{if(entries.some(entry=>entry.isIntersecting))loadMore();},{root:null,rootMargin:"0px 0px 500px 0px",threshold:0.01});
  searchObserver.observe(loader);
  loadMore();
}

const favUi={sort:"recent",filter:"all",query:""};
let favKeepUi=false, favShownIds=null;
const FAV_VIEW_KEY="krl_fav_view_v1";
const readFavView=()=>{ try{ return localStorage.getItem(FAV_VIEW_KEY)==="list"?"list":"grid"; }catch{ return "grid"; } };
const saveFavView=v=>{ try{ localStorage.setItem(FAV_VIEW_KEY,v); }catch{} };
const BACK_SVG='<svg viewBox="0 0 24 24" aria-hidden="true" focusable="false"><path d="M15 5l-7 7 7 7"/></svg>';
const backBtnHTML=(id,label,extra="")=>`<button class="icon-btn detail-back${extra?" "+extra:""}" id="${id}" type="button" aria-label="${escapeHTML(label)}" title="${escapeHTML(label)}">${BACK_SVG}</button>`;

function renderFavorites(){
  const lang=currentLang(),L=t[lang],ur=lang==="ur";
  const keep=favKeepUi; favKeepUi=false;
  if(!keep){ favUi.sort="recent"; favUi.filter="all"; favUi.query=""; favShownIds=null; }
  const byId=id=>data.byId?.get(id)||data.books.find(b=>b.id===id)||getArchiveBook(id);
  // Books un-favorited on this screen stay in the list (heart outlined) until the screen is opened again
  const ids=(keep&&favShownIds)?favShownIds:getFavorites().slice().reverse();
  favShownIds=ids;
  const books=ids.map(byId).filter(Boolean);
  hydrateMissingBooks(ids,()=>{
    if(state.route==="favorites"){ favKeepUi=true; lastRenderedRoute=""; renderRouteOnce(); }
  });
  const S=ur
    ?{find:"پسندیدہ میں تلاش کریں",clear:"صاف کریں",sortBy:"ترتیب",viewList:"فہرست کا انداز",viewGrid:"گرڈ کا انداز",filterBy:"فلٹر",
      sort:{recent:"حال ہی میں محفوظ کی گئی",opened:"حال ہی میں کھولی گئی",title:"عنوان"},sortShort:{recent:"محفوظ",opened:"کھولی گئی",title:"عنوان"},
      chip:{all:"تمام",reading:"زیرِ مطالعہ",unread:"شروع نہیں کی",done:"مکمل",lib:"لائبریری",ia:"آرکائیو"},
      count:n=>n===1?"1 کتاب":`${n} کتب`,showing:(n,m)=>`${n} از ${m}`,noMatchT:"کوئی کتاب نہیں ملی",noMatch:"کوئی اور لفظ یا فلٹر آزمائیں۔",clearAll:"فلٹر ہٹائیں",
      hint:"کسی بھی کتاب پر دل کے آئیکن کو دبائیں، وہ یہاں محفوظ ہو جائے گی۔",browse:"کتب دیکھیں"}
    :{find:"Search favorites",clear:"Clear",sortBy:"Sort by",viewList:"List view",viewGrid:"Grid view",filterBy:"Filter",
      sort:{recent:"Recently saved",opened:"Recently opened",title:"Title A–Z"},sortShort:{recent:"Saved",opened:"Opened",title:"Title"},
      chip:{all:"All",reading:"Reading",unread:"Not started",done:"Finished",lib:"Library",ia:"Archive"},
      count:n=>`${n} ${n===1?"book":"books"}`,showing:(n,m)=>`${n} of ${m}`,noMatchT:"No matching books",noMatch:"Try a different word or filter.",clearAll:"Clear filters",
      hint:"Tap the heart on any book to keep it here.",browse:"Browse books"};
  const page=document.createElement("main");
  page.className="fav-screen fv-page"; page.setAttribute("aria-label",L.fav);
  page.innerHTML=`<header class="fav-top">
      ${backBtnHTML("favBack",L.back)}
      <strong class="fav-title">${escapeHTML(L.fav)}</strong>
    </header>
    <section class="page"><div class="fv-wrap">
      <form class="search-pill lb-search fv-search" id="favSearchForm" role="search" hidden><span class="search-pill-icon" aria-hidden="true">${icon("search")}</span><input id="favSearch" type="search" placeholder="${escapeHTML(S.find)}" aria-label="${escapeHTML(S.find)}" autocomplete="off" enterkeyhint="search"><button class="search-pill-clear" id="favSearchClear" type="button" hidden aria-label="${escapeHTML(S.clear)}"><svg viewBox="0 0 24 24" aria-hidden="true" focusable="false"><path d="M6 6l12 12M18 6 6 18"/></svg></button></form>
      <div class="lb-chips" id="favChips" role="radiogroup" aria-label="${escapeHTML(S.filterBy)}" hidden></div>
      <div class="lb-bar fv-bar" id="favBar" hidden>
        <p class="lb-status" id="favStatus" role="status"></p>
        <div class="lb-sortwrap">
          <button type="button" class="lb-sortbtn" id="favSortBtn" aria-haspopup="menu" aria-expanded="false" aria-label="${escapeHTML(S.sortBy)}"><span id="favSortLabel"></span>${icon("chevdown")}</button>
          <div class="lb-menu" id="favMenu" role="menu" aria-label="${escapeHTML(S.sortBy)}" hidden>
            ${["recent","opened","title"].map(k=>`<button type="button" role="menuitemradio" aria-checked="false" data-sort="${k}"><span>${escapeHTML(S.sort[k])}</span>${icon("check")}</button>`).join("")}
          </div>
        </div>
        <button type="button" class="lb-viewbtn" id="favView"></button>
      </div>
      <div class="fv-list" id="favList"></div>
    </div></section>`;
  app.innerHTML=""; app.appendChild(page);
  page.querySelector("#favBack").onclick=()=>goBackInApp();

  const $=s=>page.querySelector(s);
  const searchForm=$("#favSearchForm"),search=$("#favSearch"),clearBtn=$("#favSearchClear"),chipsBox=$("#favChips"),bar=$("#favBar");
  const statusEl=$("#favStatus"),sortBtn=$("#favSortBtn"),menu=$("#favMenu"),viewBtn=$("#favView"),listBox=$("#favList");
  const pctCache=new Map();
  let view=readFavView();
  search.value=favUi.query; clearBtn.hidden=!favUi.query;

  const isFav=id=>getFavorites().includes(id);
  const pctOf=b=>{ if(!pctCache.has(b.id)) pctCache.set(b.id,readPercent(b.id)); return pctCache.get(b.id); };
  const FILTERS={
    all:()=>true,
    reading:b=>{ const p=pctOf(b); return p>0&&p<98; },
    unread:b=>pctOf(b)===0,
    done:b=>pctOf(b)>=98,
    lib:b=>!b.isArchive,
    ia:b=>Boolean(b.isArchive)
  };
  const titleOf=b=>bookTitle(b,ur);

  function paintView(){
    const next=view==="grid"?"list":"grid",label=next==="list"?S.viewList:S.viewGrid;
    viewBtn.innerHTML=icon(next);
    viewBtn.setAttribute("aria-label",label); viewBtn.title=label;
  }
  function paintSort(){
    $("#favSortLabel").textContent=S.sortShort[favUi.sort];
    menu.querySelectorAll("[data-sort]").forEach(b=>b.setAttribute("aria-checked",String(b.dataset.sort===favUi.sort)));
  }
  function paintStatus(shown,filtered){
    const saved=books.filter(b=>isFav(b.id)).length;
    statusEl.textContent=filtered?S.showing(shown,books.length):S.count(saved);
  }

  function emptyHTML(ico,title,text,cta,cls=""){
    return `<div class="lb-empty fv-empty${cls}"><span class="lb-empty-ico">${ico}</span><h2>${escapeHTML(title)}</h2><p>${escapeHTML(text)}</p>${cta}</div>`;
  }

  function paint(animate){
    pctCache.clear();
    const q=favUi.query.trim().toLowerCase();
    searchForm.hidden=!(books.length>=6||q);

    // filter chips: only the ones that have something in them
    const mixed=books.some(b=>b.isArchive)&&books.some(b=>!b.isArchive);
    const counts={};
    Object.keys(FILTERS).forEach(k=>{ counts[k]=books.filter(FILTERS[k]).length; });
    const keys=["all","reading","unread","done"].filter(k=>k==="all"||counts[k]>0);
    if(mixed) keys.push("lib","ia");
    if(!keys.includes(favUi.filter)) favUi.filter="all";
    const showChips=books.length>=2&&keys.length>2;
    chipsBox.hidden=!showChips;
    if(showChips){
      chipsBox.innerHTML=keys.map(k=>`<button type="button" class="lb-chip" role="radio" aria-checked="${k===favUi.filter}" data-filter="${k}">${escapeHTML(S.chip[k])}<span class="fv-n">${counts[k]}</span></button>`).join("");
    }else{
      chipsBox.innerHTML="";
      if(favUi.filter!=="all") favUi.filter="all";
    }

    let list=books.filter(FILTERS[favUi.filter]);
    if(q) list=list.filter(b=>`${b.title||""} ${b.titleEn||""} ${b.author||""}`.toLowerCase().includes(q));
    if(favUi.sort==="title") list.sort((a,b)=>String(titleOf(a)).localeCompare(String(titleOf(b)),ur?"ur":"en"));
    else if(favUi.sort==="opened"){
      const hist=getHistory(),rank=b=>{ const i=hist.indexOf(b.id); return i<0?1e9:i; };
      list.sort((a,b)=>rank(a)-rank(b));
    }

    bar.hidden=books.length<1;
    paintStatus(list.length,Boolean(q)||favUi.filter!=="all");
    paintSort();

    listBox.classList.remove("fv-in");
    if(animate){ void listBox.offsetWidth; listBox.classList.add("fv-in"); }
    if(!books.length){
      listBox.innerHTML=emptyHTML(icon("heart"),L.noFavorites,S.hint,`<button type="button" class="cta-btn" data-fvact="browse">${escapeHTML(S.browse)}</button>`);
      return;
    }
    if(!list.length){
      listBox.innerHTML=emptyHTML(icon("search"),S.noMatchT,S.noMatch,`<button type="button" class="cta-btn" data-fvact="clear">${escapeHTML(S.clearAll)}</button>`," is-nomatch");
      return;
    }
    const grid=view==="grid";
    listBox.innerHTML=`<div class="${grid?"file-grid":"file-list"}">${list.map(b=>bookItemHTML(b,{lang,grid,faved:isFav(b.id),pct:pctOf(b),dim:true})).join("")}</div>`;
    listBox.querySelectorAll(".file-thumb").forEach(wireCover);
  }

  listBox.addEventListener("click",e=>{
    const hb=e.target.closest("[data-heart]");
    if(hb){
      const id=hb.dataset.heart;
      toggleFavorite(id);
      paintHeart(hb,isFav(id),ur,true);
      hb.classList.remove("pop"); void hb.offsetWidth; hb.classList.add("pop");
      haptic("tick");
      paintStatus(listBox.querySelectorAll(".file-card,.file-row").length,favUi.query.trim()!==""||favUi.filter!=="all");
      return;
    }
    const op=e.target.closest("[data-open]");
    if(op){ navigate("book",{id:op.dataset.open}); return; }
    const act=e.target.closest("[data-fvact]");
    if(!act) return;
    if(act.dataset.fvact==="browse") navigate("catalogue");
    else{ favUi.filter="all"; favUi.query=""; search.value=""; clearBtn.hidden=true; paint(true); }
  });
  listBox.addEventListener("animationend",e=>{ if(e.target.classList?.contains("favorite-btn")) e.target.classList.remove("pop"); });
  chipsBox.addEventListener("click",e=>{
    const c=e.target.closest("[data-filter]");
    if(!c||c.dataset.filter===favUi.filter) return;
    favUi.filter=c.dataset.filter; haptic("tick"); paint(true);
  });
  attachScrubMenu({button:sortBtn,menu,onPick:key=>{
    if(key===favUi.sort) return;
    favUi.sort=key; paint(true);
  }});
  viewBtn.addEventListener("click",()=>{
    view=view==="grid"?"list":"grid"; saveFavView(view); haptic("tick");
    paintView(); paint(true);
  });
  searchForm.addEventListener("submit",e=>{ e.preventDefault(); search.blur(); });
  search.addEventListener("input",()=>{ favUi.query=search.value; clearBtn.hidden=!search.value; paint(); });
  clearBtn.addEventListener("click",()=>{ search.value=""; favUi.query=""; clearBtn.hidden=true; paint(); search.focus(); });

  paintView();
  paint();
}

function getRelatedBooks(book, limit = 4){
  const classIds = new Set(Array.isArray(book.classIds) ? book.classIds : (book.classId ? [book.classId] : []));
  const categoryIds = new Set(Array.isArray(book.categoryIds) ? book.categoryIds : []);
  return data.books
    .filter(candidate => candidate.id !== book.id && candidate.status === "available")
    .map(candidate => {
      const candidateClasses = Array.isArray(candidate.classIds) ? candidate.classIds : (candidate.classId ? [candidate.classId] : []);
      const candidateCategories = Array.isArray(candidate.categoryIds) ? candidate.categoryIds : [];
      let score = 0;
      if (candidateClasses.some(id => classIds.has(id))) score += 4;
      if (candidateCategories.some(id => categoryIds.has(id))) score += 3;
      if (candidate.bookType === book.bookType) score += 1;
      return { candidate, score };
    })
    .filter(item => item.score > 0)
    .sort((a,b) => b.score - a.score || String(b.candidate.addedAt || "").localeCompare(String(a.candidate.addedAt || "")))
    .slice(0, limit)
    .map(item => item.candidate);
}

function renderBook(id){
  const lang=currentLang(),L=t[lang],ur=lang==="ur",b=data.byId?.get(id) || data.books.find(x=>x.id===id) || getArchiveBook(id);if(!b)return navigate("home");
  const title=ur?b.title:(b.titleEn||b.title), fav=getFavorites().includes(b.id), progress=getBookProgress(b.id);
  const percent=Math.max(0,Math.min(100,Math.round(Number(progress?.percent)||0)));
  const hasPdf=b.status==="available" && (validExternalUrl(b.pdfUrl) || Boolean(b.driveFileId) || Boolean(b.isArchive)), hasSource=validExternalUrl(b.source?.pageUrl);
  const ok=b.status==="available";
  const savedDl=Boolean(getDownloadRecord(b.id));
  const started=Boolean(progress?.openedAt);
  const pages=b.pages?formatPages(b.pages,lang):"";
  const fact=(text,cls="")=>`<span class="bd-fact${cls?" "+cls:""}">${text}</span>`;
  const facts=[
    fact(escapeHTML(bookTypeLabel(b,ur))),
    pages?fact(escapeHTML(pages)):"",
    ok?fact("PDF"):fact(escapeHTML(ur?"دستیاب نہیں":"Unavailable"),"is-bad")
  ].filter(Boolean).join("");
  const progressCard=started?`<div class="bd-progress" role="group" aria-label="${ur?`${percent}% مطالعہ مکمل`:`${percent}% read`}"><div class="bd-progress-head"><span>${icon("clock")}${ur?"مطالعہ کی پیش رفت":"Reading progress"}</span><strong>${percent}%</strong></div><div class="bd-track"><span style="width:${percent}%"></span></div></div>`:"";
  const related=getRelatedBooks(b,6);
  const relatedMarkup=related.length?`<section class="bd-section"><div class="bd-head"><h2>${escapeHTML(L.related)}</h2><p>${escapeHTML(L.relatedHint)}</p></div><div class="bd-rail" id="relatedBooks">${related.map(r=>bookItemHTML(r,{lang,grid:true,faved:getFavorites().includes(r.id),pct:readPercent(r.id)})).join("")}</div></section>`:"";
  const T2=ur
    ?{type:"نوعیت",pages:"صفحات",format:"PDF",avail:"دستیاب",unavail:"دستیاب نہیں",more:"مزید",readMore:"مزید پڑھیں",less:"کم دکھائیں",noSrc:"اصل ماخذ دستیاب نہیں ہے۔",close:"بند کریں"}
    :{type:"Type",pages:"Pages",format:"PDF",avail:"Available",unavail:"Unavailable",more:"More options",readMore:"Read more",less:"Show less",noSrc:"Original source is not available.",close:"Close"};
  const aboutMarkup=String(b.description||"").trim()?`<section class="bd2-about"><div class="bd2-head"><h2>${escapeHTML(L.about)}</h2><button class="bd2-arrow" id="descToggle" type="button" aria-expanded="false" aria-label="${escapeHTML(T2.readMore)}" hidden>${icon("chevdown")}</button></div><p class="bd-desc" id="desc" dir="auto">${escapeHTML(b.description)}</p></section>`:"";
  const note=!hasPdf?`<p class="bd-note" role="status">${icon("info")}<span>${escapeHTML(L.sourceMissing)}</span></p>`:"";
  const cls=(data.classes||[]).find(c=>(b.classIds||[b.classId]).filter(Boolean).includes(c.id));
  const clsName=cls?langName(cls,lang):"";
  const typeTxt=bookTypeLabel(b,ur);
  const stat=(v,l,cls="")=>`<div class="bd2-stat${cls}" role="listitem"><span class="bd2-stat-v">${v}</span><span class="bd2-stat-l">${escapeHTML(l)}</span></div>`;
  const statsMarkup=[
    typeTxt?stat(escapeHTML(typeTxt),T2.type):"",
    Number(b.pages)>0?stat(escapeHTML(String(b.pages)),T2.pages):"",
    stat(icon("pdf"),T2.format),
    ok?stat(icon("check"),T2.avail):stat(icon("close"),T2.unavail," is-bad")
  ].join("");
  const dlLabel=savedDl?L.downloaded:L.download;
  const readLabel=started?(L.continueAction||L.read):L.read;
  const headEnd=`<button type="button" id="fav" class="icon-btn bd-hbtn${fav?" active":""}" aria-pressed="${fav}" aria-label="${escapeHTML(heartLabel(fav,ur))}" title="${escapeHTML(heartLabel(fav,ur))}">${HEART}</button><button type="button" id="bookMore" class="icon-btn bd-hbtn" aria-haspopup="dialog" aria-label="${escapeHTML(T2.more)}" title="${escapeHTML(T2.more)}">${icon("moreV")}</button>`;
  const page=detailShell(title,`<article class="book-detail bd bd2"><div class="detail-ambient tc-${paletteIndex(b.id)}" aria-hidden="true"></div>
    <div class="bd2-hero"><div class="cover detail-cover bd2-cover">${typesetCover(title,b.author,b.id)}${b.cover?coverMarkup(escapeHTML(b.cover),`${escapeHTML(title)} cover`):""}</div>
      <div class="bd2-info"><h1 class="detail-title bd2-title">${escapeHTML(title)}</h1>${b.author?`<p class="bd2-author">${escapeHTML(b.author)}</p>`:""}${clsName?`<p class="bd2-meta">${escapeHTML(clsName)}</p>`:""}</div></div>
    <div class="bd2-stats" role="list" aria-label="${ur?"کتاب کی معلومات":"Book information"}">${statsMarkup}</div>
    <div class="bd2-actions"><button class="bd2-btn bd2-dl${savedDl?" is-downloaded":""}" id="download" type="button" ${savedDl?'aria-disabled="true"':(hasPdf?"":"disabled")}>${icon(savedDl?"check":"download")}<span>${escapeHTML(dlLabel)}</span></button><button class="bd2-btn bd2-read" id="read" type="button" ${ok?"":"disabled"}>${icon("book")}<span>${escapeHTML(readLabel)}</span></button></div>
    ${progressCard}${note}${aboutMarkup}${relatedMarkup}</article>`,headEnd);
  page.classList.add("book-detail-page");
  const favBtn=app.querySelector("#fav");
  app.querySelector("#bookBack")?.addEventListener("click",()=>goBackInApp());
  const topBar=app.querySelector(".detail-top"), heroTitle=page.querySelector(".detail-title");
  topBar?.classList.add("bd2-top");
  if(topBar && heroTitle && "IntersectionObserver" in window){
    new IntersectionObserver(([en])=>topBar.classList.toggle("is-scrolled",!en.isIntersecting && en.boundingClientRect.top<200),{rootMargin:"-64px 0px 0px 0px",threshold:0}).observe(heroTitle);
  }
  wireCover(page.querySelector(".detail-cover"));
  page.querySelectorAll(".bd-rail .file-thumb").forEach(wireCover);
  const coverImg=page.querySelector(".detail-cover img"), ambient=page.querySelector(".detail-ambient");
  const showAmbient=()=>ambient?.classList.add("is-ready");
  if(coverImg){
    coverImg.addEventListener("load",()=>{
      const pal=ambient?coverPalette(coverImg):null;
      if(pal) for(const [k,v] of Object.entries(pal)) ambient.style.setProperty(k,v);
      showAmbient();
    },{once:true});
    setTimeout(showAmbient,2500);
  } else requestAnimationFrame(showAmbient);
  const desc=page.querySelector("#desc"), descToggle=page.querySelector("#descToggle");
  requestAnimationFrame(()=>{
    if(desc && descToggle && desc.scrollHeight>desc.clientHeight+2) descToggle.hidden=false; else desc?.classList.add("open");
  });
  descToggle?.addEventListener("click",()=>{
    const open=desc.classList.toggle("open");
    descToggle.setAttribute("aria-expanded",String(open));
    descToggle.setAttribute("aria-label",open?T2.less:T2.readMore);
  });
  requestAnimationFrame(() => window.scrollTo({ top: 0, left: 0, behavior: "auto" }));
  app.querySelector("#read").onclick=()=>{setProgress(id,{openedAt:new Date().toISOString(),source:"reader"});openReader(id);};
  const dlBtn=app.querySelector("#download");
  const markDownloaded=()=>{
    if(!dlBtn || dlBtn.classList.contains("is-downloaded")) return;
    dlBtn.classList.add("is-downloaded"); dlBtn.disabled=false; dlBtn.setAttribute("aria-disabled","true");
    dlBtn.setAttribute("aria-label",L.downloaded); dlBtn.title=L.downloaded;
    dlBtn.innerHTML=`${icon("check")}<span>${escapeHTML(L.downloaded)}</span>`;
  };
  dlBtn?.addEventListener("click",async()=>{
    if(dlBtn.classList.contains("is-downloaded")){ showToast(L.alreadyDownloaded); return; }
    await downloadBookPdf(b);
    if(getDownloadRecord(id)) markDownloaded();
  });
  if(dlBtn && !dlBtn.classList.contains("is-downloaded")){
    const watch=setInterval(()=>{
      if(!dlBtn.isConnected){ clearInterval(watch); return; }
      if(getDownloadRecord(id)){ markDownloaded(); clearInterval(watch); }
    },1500);
  }
  const paintFav=on=>{
    favBtn.classList.toggle("active",on);
    favBtn.setAttribute("aria-pressed",String(on));
    const label=heartLabel(on,ur);
    favBtn.setAttribute("aria-label",label); favBtn.title=label;
  };
  let favNow=fav;
  favBtn.onclick=()=>{
    const was=favNow;
    const result=toggleFavorite(id);
    const nowFavorite=Array.isArray(result) ? result.includes(id) : Boolean(result);
    paintFav(nowFavorite);
    if(nowFavorite){ favBtn.classList.remove("pop"); void favBtn.offsetWidth; favBtn.classList.add("pop"); setTimeout(()=>favBtn.classList.remove("pop"),650); haptic("confirm"); }
    favNow=nowFavorite;
    showToast(was?L.favoriteRemoved:L.favoriteAdded);
  };
  app.querySelector("#bookMore")?.addEventListener("click",()=>{       // ⋮ : original source, report a problem
    const body=document.createElement("div");
    body.innerHTML=`<div class="bd2-menu"><button type="button" class="bd2-menu-row" data-act="source" ${hasSource?"":"disabled"}><span class="bd2-menu-ico">${icon("globe")}</span><span class="bd2-menu-txt"><strong>${escapeHTML(L.openSource)}</strong><small>${escapeHTML(hasSource?(b.source?.name||""):T2.noSrc)}</small></span></button><button type="button" class="bd2-menu-row" data-act="report"><span class="bd2-menu-ico is-danger">${icon("alert")}</span><span class="bd2-menu-txt"><strong>${escapeHTML(L.report)}</strong></span></button></div>`;
    const sh=openSheet({title,node:body,closeLabel:T2.close});
    body.addEventListener("click",e=>{
      const row=e.target.closest("[data-act]"); if(!row||row.disabled) return;
      sh.close();
      if(row.dataset.act==="source") openExternal(b.source.pageUrl); else showToast(L.reportSoon);
    });
  });
  page.querySelector("#relatedBooks")?.addEventListener("click",e=>{
    const hb=e.target.closest("[data-heart]");
    if(hb){
      const bid=hb.dataset.heart;
      toggleFavorite(bid);
      paintHeart(hb,getFavorites().includes(bid),ur);
      hb.classList.remove("pop"); void hb.offsetWidth; hb.classList.add("pop");
      haptic("tick");
      return;
    }
    const op=e.target.closest("[data-open]");
    if(op) navigate("book",{id:op.dataset.open});
  });
}

function moreCtx(){
  const lang=currentLang();
  return {lang,L:t[lang],shell,detailShell,state,render,navigate,goBack:()=>goBackInApp(),showToast,confirmDialog,changeTheme,setLanguage,BUILD_TAG};
}
function renderMore(){ renderMoreScreen(moreCtx()); }
function renderSettings(section){
  if(!SETTINGS_SECTIONS.includes(section)){ navigate("more",{}, {replace:true}); return; }
  renderSettingsScreen(moreCtx(),section);
}

function renderTransfers(){
  renderDownloadsScreen({
    lang:currentLang(), detailShell, books:()=>data.books, navigate, showToast, confirmDialog,
    downloadBookPdf, coverMarkup, wireCover, escapeHTML, goBack:()=>goBackInApp()
  });
}

function renderDownloads(){
  renderLibrary({
    lang:currentLang(), shell, books:()=>data.books, navigate, showToast, confirmDialog,
    downloadBookPdf, coverMarkup, wireCover, escapeHTML
  });
}

async function openReader(id){
  try{
    const rec=getDownloadRecord(id), plugin=getNativePlugin();
    if(rec && plugin){
      const info=await plugin.fileInfo({id:rec.downloadId});
      if(info?.exists){navigate("local",{book:id});return;}
    }
  }catch{}
  navigate("reader",{id});
}

function renderLocal(params){
  const lang=currentLang();
  let opts=null;
  if(params.book){
    const rec=getDownloadRecord(params.book);
    if(!rec)return navigate("downloads",{},{replace:true});
    const b=data.books.find(x=>x.id===rec.bookId);
    const title=lang==="ur"?(b?.title||rec.title):(b?.titleEn||rec.titleEn||b?.title||rec.title);
    rememberOpened(rec.bookId,{title:b?.title||rec.title,titleEn:b?.titleEn||rec.titleEn,author:b?.author||rec.author,authorEn:b?.authorEn||rec.authorEn,local:{book:rec.bookId}});
    opts={lang,title,subtitle:(lang==="ur"?(b?.author||rec.author):(b?.authorEn||rec.authorEn||b?.author||rec.author))||"",source:{id:rec.downloadId},progressKey:rec.bookId};
  }else if(params.path){
    const name=(params.name||"PDF").replace(/\.pdf$/i,"");
    rememberOpened(`file:${params.path}`,{title:name,local:{path:params.path,name:params.name||""}});
    opts={lang,title:name,source:{path:params.path},progressKey:`file:${params.path}`,legacyKey:`file:${name}`};
  }else if(params.uri){
    const name=(params.name||"PDF").replace(/\.pdf$/i,"");
    rememberOpened(`file:${params.uri}`,{title:name,local:{uri:params.uri,name:params.name||""}});
    opts={lang,title:name,source:{uri:params.uri},progressKey:`file:${params.uri}`,legacyKey:`file:${name}`};
  }
  if(!opts)return navigate("downloads",{},{replace:true});
  if(!nativeReaderWanted()){
    showToast(lang==="ur"?"یہ فیچر صرف اینڈرائیڈ ایپ میں دستیاب ہے۔":"This feature is only available in the Android app.");
    goBackInApp();
    return;
  }
  app.innerHTML=`<main class="boot"><div class="boot-bar"></div></main>`;
  openInNativeReader({...opts,onFallback:m=>showToast((lang==="ur"?"ریڈر نہیں کھل سکا: ":"Reader could not open the file: ")+String(m).slice(0,110))})
    .catch(()=>{})
    .then(()=>{ if(readRoute().route==="local") goBackInApp(); });
}

async function checkPendingOpen(){
  const plugin=getNativePlugin();
  if(!plugin)return;
  try{
    const res=await plugin.getPendingOpen();
    if(res?.uri)navigate("local",{uri:res.uri,name:res.name||"PDF"});
  }catch{}
}
document.addEventListener("visibilitychange",()=>{if(document.visibilityState==="visible")checkPendingOpen();});

let readerCleanup = null;

async function downloadBookPdf(book){
  const L=t[currentLang()];
  if(book?.isArchive && !book.pdfUrl){
    if(typeof navigator!=="undefined" && navigator.onLine===false){ showToast(L.offline); return; }
    const ur=currentLang()==="ur";
    showToast(ur?"ڈاؤنلوڈ لنک تیار ہو رہا ہے…":"Preparing download…");
    try{ await resolveArchivePdf(book); }
    catch(err){ console.warn("Archive PDF lookup failed",err); showToast(ur?"Archive.org سے رابطہ نہیں ہو سکا۔":"Could not reach Archive.org."); return; }
    if(!book.pdfUrl){ showToast(ur?"اس کتاب کی PDF فائل Archive.org پر دستیاب نہیں۔ آپ اسے پڑھ سکتے ہیں۔":"No PDF file is available for this item on Archive.org. You can still read it here."); return; }
  }
  const url=downloadUrlForBook(book);
  if(!url){ showToast(L.sourceMissing); return; }
  if(typeof navigator !== "undefined" && navigator.onLine === false){
    showToast(L.offline);
    return;
  }
  try{
    return await downloadManager.download(book,url,{ nativeDownload:true });
  }catch(err){
    console.error("Maktabah PDF download failed",{bookId:book?.id,error:err});
  }
}

function renderReader(id){
  if(readerCleanup){ readerCleanup(); readerCleanup=null; }
  const lang=currentLang(), L=t[lang], ur=lang==="ur", b=data.books.find(x=>x.id===id) || getArchiveBook(id);
  if(!b || b.status!=="available") return navigate("book",{id});
  addHistory(id);

  const title=ur?b.title:(b.titleEn||b.title);
  const labels = ur ? {
    more:"مزید", download:"ڈاؤنلوڈ", source:"اصل ماخذ کھولیں", details:"کتاب کی تفصیل", loading:"کتاب لوڈ ہو رہی ہے…",
    hint:"اگر کتاب نظر نہ آئے تو مینو سے «اصل ماخذ کھولیں» استعمال کریں۔", noSource:"اس کتاب کا ریڈر ماخذ دستیاب نہیں ہے۔",
    srcArchive:"Archive.org", srcDrive:"Google Drive", srcOther:"آن لائن", showBar:"اوپر کی پٹی دکھائیں"
  } : {
    more:"More", download:"Download", source:"Open source", details:"Book details", loading:"Loading book…",
    hint:"If the book does not appear, use “Open source” from the menu.", noSource:"No reader source is available for this book.",
    srcArchive:"Archive.org", srcDrive:"Google Drive", srcOther:"Online", showBar:"Show top bar"
  };
  const readerSource=readerSourceForBook(b);
  const sourceLabel=readerSource?.kind==="archive"?labels.srcArchive:readerSource?.kind==="drive"?labels.srcDrive:labels.srcOther;

  app.innerHTML=`<main class="reader-shell reader-immersive" aria-label="${escapeHTML(title)}">
    <header class="reader-top">
      ${backBtnHTML("back",L.back)}
      <div class="reader-heading"><strong class="reader-title" title="${escapeHTML(title)}">${escapeHTML(title)}</strong><small class="reader-sub" id="readerSub">${escapeHTML(readerSource?sourceLabel:"")}</small></div>
      <div class="reader-more-wrap">
        <button class="icon-btn" id="more" aria-label="${labels.more}" aria-haspopup="menu" aria-expanded="false">
          <i class="fa-solid fa-ellipsis-vertical"></i>
        </button>
        <div class="reader-more-menu" id="readerMoreMenu" role="menu" hidden>
          <button type="button" role="menuitem" data-action="download"><i class="fa-solid ${getDownloadRecord(id)?"fa-circle-check":"fa-download"}"></i><span>${getDownloadRecord(id)?L.downloaded:labels.download}</span></button>
          <button type="button" role="menuitem" data-action="source"><i class="fa-solid fa-arrow-up-right-from-square"></i><span>${labels.source}</span></button>
          <button type="button" role="menuitem" data-action="details"><i class="fa-solid fa-circle-info"></i><span>${labels.details}</span></button>
        </div>
      </div>
    </header>

    <section class="reader-body external-mode" id="readerBody" tabindex="0" aria-label="${escapeHTML(title)}">
      <div class="reader-loading" id="readerLoading">
        <div class="rl-ring" aria-hidden="true"></div><span class="rl-title">${labels.loading}</span>
        <small id="readerViewerHint" class="rl-hint"></small>
        <div class="detail-actions rl-late">
          <button class="btn" id="readerOpenSource"><i class="fa-solid fa-arrow-up-right-from-square"></i>${labels.source}</button>
        </div>
      </div>
      <iframe id="readerExternalFrame" class="reader-external-frame" title="${escapeHTML(title)}" sandbox="allow-scripts allow-same-origin allow-popups allow-forms allow-presentation" referrerpolicy="no-referrer" allow="fullscreen" allowfullscreen></iframe>
      <button type="button" class="reader-peek" id="readerPeek" aria-label="${labels.showBar}"><span></span></button>
    </section>
  </main>`;

  const $r=s=>app.querySelector(s), shellEl=$r(".reader-shell"), body=$r("#readerBody"), loading=$r("#readerLoading"),
    frame=$r("#readerExternalFrame"), moreBtn=$r("#more"), moreMenu=$r("#readerMoreMenu");
  let destroyed=false, loaded=false, hintTimer=null, barTimer=null;

  const openSource=()=>{
    const url=b.source?.pageUrl || b.pdfUrl || readerSource?.url;
    if(url) openExternal(url);
  };
  const closeMore=()=>{ moreMenu.hidden=true; moreBtn.setAttribute("aria-expanded","false"); };
  const toggleMore=()=>{
    const open=moreMenu.hidden;
    moreMenu.hidden=!open;
    moreBtn.setAttribute("aria-expanded",String(open));
    if(open) moreMenu.querySelector("button")?.focus();
  };

  const hideBar=()=>{ clearTimeout(barTimer); if(!moreMenu.hidden){ barTimer=setTimeout(hideBar,2500); return; } shellEl.classList.remove("rt-show"); };
  const showBar=(ms=4000)=>{ shellEl.classList.add("rt-show"); clearTimeout(barTimer); barTimer=setTimeout(hideBar,ms); };
  $r("#readerPeek").addEventListener("click",()=>{ shellEl.classList.contains("rt-show")?hideBar():showBar(); });

  $r("#back").onclick=()=>{ closeMore(); goBackInApp(); };
  $r("#readerOpenSource").onclick=openSource;
  moreBtn.onclick=e=>{ e.stopPropagation(); toggleMore(); };
  moreMenu.addEventListener("click",async e=>{
    const item=e.target.closest("[data-action]");
    if(!item) return;
    const action=item.dataset.action;
    closeMore();
    if(action==="download"){ if(getDownloadRecord(id)) showToast(L.alreadyDownloaded); else await downloadBookPdf(b); }
    else if(action==="source") openSource();
    else if(action==="details") goBackInApp();
  });
  const onOutside=e=>{ if(!e.target.closest(".reader-more-wrap")) closeMore(); };
  document.addEventListener("click",onOutside);

  readerCleanup=()=>{
    destroyed=true;
    clearTimeout(hintTimer); clearTimeout(barTimer);
    document.removeEventListener("click",onOutside);
    try{ frame.src="about:blank"; }catch{}
  };

  if(!readerSource){
    loading.innerHTML=`<i class="fa-solid fa-triangle-exclamation"></i><strong>${escapeHTML(labels.noSource)}</strong>
      <div class="detail-actions"><button class="btn" id="readerOpenSource2"><i class="fa-solid fa-arrow-up-right-from-square"></i>${labels.source}</button></div>`;
    $r("#readerOpenSource2").onclick=openSource;
    frame.hidden=true;
    showBar(60000);
    return;
  }

  frame.addEventListener("load",()=>{
    if(destroyed) return;
    loaded=true;
    clearTimeout(hintTimer);
    loading.hidden=true;
    body.classList.add("reader-ready");
    showBar(1200);
  });
  showBar(60000);
  const hint=$r("#readerViewerHint");
  if(hint) hint.textContent=sourceLabel;
  hintTimer=setTimeout(()=>{ if(!destroyed && !loaded && hint) hint.textContent=labels.hint; },5000);
  frame.src=readerSource.url;
}

function scheduleCoverPrefetch(){
  const run=()=>{
    try{
      const urls=[];
      const bookOf=id=>data.byId?.get(id)||getArchiveBook(id);
      getFavorites().forEach(id=>urls.push(bookOf(id)?.cover));
      getDownloads().forEach(r=>urls.push(bookOf(r.bookId)?.cover||r.cover));
      getHistory().slice(0,12).forEach(id=>urls.push(bookOf(id)?.cover));
      prefetchCovers(urls.filter(Boolean));
    }catch(err){ console.warn("Cover prefetch skipped",err); }
  };
  setTimeout(()=>{ (window.requestIdleCallback||(f=>setTimeout(f,0)))(run,{timeout:6000}); },3000);
}

function render(){
  clearActionToast();
  cleanupSearchScroll();
  if(readerCleanup){ readerCleanup(); readerCleanup=null; }
  cleanupLibrary();
  cleanupDownloadsScreen();
  document.body.classList.toggle("on-transfers",location.hash.startsWith("#transfers"));
  setDirection();
  applyTheme(state.theme);
  const r=readRoute();
  state.prevRoute=state.shownRoute;
  state.shownRoute=r.route;
  state.route=r.route;
  state.params=r.params;
  switch(r.route){
    case"home":renderHome();break;
    case"catalogue":renderClass(null,true);break;
    case"browse":renderBrowse(r.params.by);break;
    case"class":renderClass(r.params.id);break;
    case"category":renderCategory(r.params.id);break;
    case"favorites":renderFavorites();break;
    case"search":renderSearch(r.params.q||"");break;
    case"book":renderBook(r.params.id);break;
    case"reader":renderReader(r.params.id);break;
    case"downloads":renderDownloads();break;
    case"transfers":renderTransfers();break;
    case"local":renderLocal(r.params);break;
    case"more":renderMore();break;
    case"settings":renderSettings(r.params.s);break;
    default:navigate("home",{}, {replace:true});
  }
  if(!BOTTOM_NAV_TABS.includes(r.route)) hideBottomNav();
}

let lastRenderedRoute = "";
async function renderRouteOnce(){
  const raw = location.hash || "#home";
  if(raw === lastRenderedRoute) return;
  lastRenderedRoute = raw;
  const routeName = raw.slice(1).split('?')[0];
  const needsCompleteCatalogue = ['catalogue','browse','classes','class','categories','category'].includes(routeName);
  if(routeName === "book" || routeName === "reader"){
    const bookId = readRoute().params.id;
    if(bookId && isArchiveId(bookId)){
      if(!getArchiveBook(bookId)){
        await Promise.race([
          hydrateArchiveBook(bookId).catch(() => null),
          new Promise(resolve => setTimeout(resolve, 8000))
        ]);
      }
    } else if(bookId && !data.byId?.get(bookId)){
      await Promise.race([
        fetchBooksByIds([bookId]).catch(() => []),
        new Promise(resolve => setTimeout(resolve, 8000))
      ]);
    }
    ensureAllBooksLoaded().catch(() => {});
  }
  if(needsCompleteCatalogue) {
    const all = ensureAllBooksLoaded();
    const deadline = 2500;
    const finished = await Promise.race([
      all.then(() => true, error => { console.error('Maktabah catalogue load failed', error); return true; }),
      new Promise(resolve => setTimeout(() => resolve(false), deadline))
    ]);
    if(!finished && routeName !== "reader"){
      all.then(() => {
        if(location.hash !== raw || document.querySelector(".class-search-panel.is-open")) return;
        lastRenderedRoute = ""; renderRouteOnce();
      }, () => {});
    }
  }
  const savedY = Math.max(0, Number(history.state?.scrollY) || 0);
  if(routeName !== "reader" && savedY > 0) lockScrollSave(true);
  const enterDir = navDirection();
  const tx = beginTransition(app, { from: state.shownRoute, to: routeName, dir: enterDir });
  try { render(); } finally { endTransition(tx); }
  if(routeName !== "reader") restoreScroll(savedY); else lockScrollSave(false);
}

/* Screen transitions live in js/features/transitions.js; this only tells it which way the history moved. */
let lastNavIdx = null;
function navDirection(){
  const idx = Number(history.state?.idx) || 0;
  const dir = lastNavIdx === null ? 0 : Math.sign(idx - lastNavIdx);
  lastNavIdx = idx;
  return dir;
}
let scrollRestoreToken = 0;
function restoreScroll(y){
  const token = ++scrollRestoreToken;
  if(!(y > 0)){ lockScrollSave(false); window.scrollTo({ top: 0, left: 0, behavior: "auto" }); return; }
  let stop = false;
  const halt = () => { stop = true; };
  ["touchstart","wheel","keydown","mousedown"].forEach(ev => window.addEventListener(ev, halt, { once: true, passive: true }));
  const delays = [0, 60, 150, 300, 500, 800, 1200, 1800, 2600];
  const step = i => {
    if(token !== scrollRestoreToken) return;
    if(stop || i >= delays.length){ lockScrollSave(false); return; }
    setTimeout(() => {
      if(token !== scrollRestoreToken) return;
      if(stop){ lockScrollSave(false); return; }
      const max = Math.max(0, document.documentElement.scrollHeight - window.innerHeight);
      window.scrollTo({ top: Math.min(y, max), left: 0, behavior: "auto" });
      if(max >= y - 1 && Math.abs(window.scrollY - y) <= 2){ lockScrollSave(false); history.replaceState({ ...history.state, scrollY: Math.round(window.scrollY) }, ""); return; }
      step(i + 1);
    }, delays[i]);
  };
  requestAnimationFrame(() => step(0));
}

window.addEventListener("popstate",e=>{
  const route=readRoute().route;
  const openPanel=document.querySelector(".class-search-panel.is-open");
  if((route==="class"||route==="catalogue") && openPanel && !e.state?.classSearchOpen){
    window.__krClassSearchClose?.();
    return;
  }
  const openCategoryPanel=document.querySelector(".category-topbar .class-search-panel.is-open");
  if(route==="category" && openCategoryPanel && !e.state?.categorySearchOpen){
    window.__krCategorySearchClose?.();
    return;
  }
  window.__krClassSearchClose=null;
  window.__krCategorySearchClose=null;
  renderRouteOnce();
});
window.addEventListener("hashchange",()=>{ syncHashNavigation(); renderRouteOnce(); });
window.addEventListener("DOMContentLoaded",watchSystemTheme);

let lastRuntimeToast=0;
function runtimeFailure(reason){
  console.warn("Maktabah runtime error",reason);
  if(reason&&(reason.name==="AbortError"||/ResizeObserver|AbortError|Load failed|Failed to fetch/i.test(String(reason.message||reason)))) return;
  if(navigator.onLine===false) return;
  const now=Date.now(); if(now-lastRuntimeToast<8000) return; lastRuntimeToast=now;
  showToast(currentLang()==="ur"?"کچھ گڑبڑ ہو گئی۔ دوبارہ کوشش کریں۔":"Something went wrong. Please try again.");
}
window.addEventListener("error",e=>{
  if(document.querySelector(".boot")) renderBootError(e.error||e.message);
  else if(e.error) runtimeFailure(e.error);
});
window.addEventListener("unhandledrejection",e=>runtimeFailure(e.reason));
window.addEventListener("offline",()=>announceNetworkStatus("offline"));
window.addEventListener("krul:storage-full",()=>showToast(currentLang()==="ur"?"فون کی اسٹوریج بھر گئی ہے، کچھ ڈیٹا محفوظ نہیں ہو سکا۔ جگہ خالی کریں۔":"Storage is full, so some data could not be saved. Free up space."));
window.addEventListener("online",()=>announceNetworkStatus("online"));

function renderBootError(err){
  hideBottomNav();
  const ur=currentLang()==="ur";
  app.innerHTML=`<main class="load-error" role="alert"><div class="le-ico"><i class="fa-solid fa-triangle-exclamation"></i></div>
    <h1>${ur?"لائبریری لوڈ نہیں ہو سکی":"Couldn't load the library"}</h1>
    <p>${ur?"انٹرنیٹ کنکشن چیک کریں اور دوبارہ کوشش کریں۔ پہلے سے محفوظ شدہ کتب آف لائن بھی کھل جاتی ہیں۔":"Check your connection and try again. Books you saved for offline reading still open without internet."}</p>
    <div class="le-actions"><button class="primary" id="bootRetry" type="button">${ur?"دوبارہ کوشش کریں":"Try again"}</button><button id="bootDownloads" type="button">${ur?"محفوظ شدہ کتب":"Saved books"}</button></div>
    <details><summary>Details</summary>${escapeHTML(String(err&&err.message||err||""))}</details></main>`;
  app.querySelector("#bootRetry").onclick=()=>location.reload();
  app.querySelector("#bootDownloads").onclick=()=>{ location.hash="#downloads"; location.reload(); };
}

(async function init(){try{watchInsets();initPerf();initTouchFeel();initHeaderBehavior();ensureUrduFont(m=>console.warn("Maktabah: Urdu font not loaded:",m));ensureAppHistory();installPullToRefresh();watchNativePtr(()=>readRoute().route);startBootWatchdog();data=await loadLibraryData();state.dataReady=true;updateNetworkStatus(null);lastRenderedRoute = "";renderRouteOnce();scheduleCoverPrefetch();checkPendingOpen();initMultiWindow({lang:currentLang,books:()=>data?.books||[]});recoverPendingDownloads().catch(()=>{});if(libraryNeedsSync()) backgroundSync();}catch(err){console.error("Maktabah failed to start",err);renderBootError(err);}})();