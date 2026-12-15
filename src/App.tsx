import { useState, useRef } from 'react';
import { Sun, Moon, RotateCw, Smartphone, Monitor, LayoutGrid, X, Sparkles } from 'lucide-react';
import designMonograph from './assets/images/library_quiet_monograph_1797274089194.jpg';
import designObsidian from './assets/images/library_obsidian_atelier_1797274093118.jpg';
import designSunlit from './assets/images/library_bento_gallery_1797274094353.jpg';

interface DesignConcept {
  id: string;
  tag: string;
  title: string;
  subtitle: string;
  image: string;
  points: string[];
  recommended?: boolean;
}

const LIBRARY_CONCEPTS: DesignConcept[] = [
  {
    id: '1',
    tag: 'Option 1 · Editorial Minimalism',
    title: 'Quiet Monograph',
    subtitle: 'Apple Books craft · Zero pill clutter · Collapsible search',
    image: designMonograph,
    recommended: true,
    points: [
      'Search icon in header (expands on tap) — 6 books visible immediately above the fold',
      'Clean underline source tabs (All 24, Maktabah 12, WhatsApp 7) with zero boxed pills',
      'Physical hardcover spine creases, soft contact shadows, and fine gold progress hairline',
    ],
  },
  {
    id: '2',
    tag: 'Option 2 · Architectural Dark',
    title: 'Obsidian Atelier',
    subtitle: 'Linear × Readwise precision · Built for 100+ PDFs',
    image: designObsidian,
    points: [
      'Unified glass Command Search bar with Sort & Filter tucked neatly inside',
      'Low-profile segmented source rail (All, Maktabah, WhatsApp, Device)',
      'Scholarly horizontal index rows with full titles, metadata & exact p. 102 / 420 progress',
    ],
  },
  {
    id: '3',
    tag: 'Option 3 · Tactile Modern',
    title: 'Sunlit Studio Gallery',
    subtitle: 'Things 3 × iOS 18 · Sculptural daylight showcase',
    image: designSunlit,
    points: [
      'Bold Library header + volume/storage subtitle with circular floating action buttons',
      'Featherweight elevated white source chips + 3-way view switcher (2-Col / 3-Col / List)',
      'Large 2-column hardcover gallery with binding grooves & inline gold scrim progress',
    ],
  },
];

export default function App() {
  const iframeRef = useRef<HTMLIFrameElement>(null);
  const [mode, setMode] = useState<'designs' | 'app'>('app');
  const [zoomed, setZoomed] = useState<DesignConcept | null>(null);
  const [theme, setTheme] = useState<'light' | 'dark'>('light');
  const [lang, setLang] = useState<'ur' | 'en'>('ur');
  const [viewport, setViewport] = useState<'mobile' | 'full'>('mobile');
  const [frameKey, setFrameKey] = useState(0);

  const syncIframe = (nextTheme: 'light' | 'dark', nextLang: 'ur' | 'en') => {
    try {
      window.localStorage.setItem('krul:v1:theme', nextTheme);
      window.localStorage.setItem('krul:v1:language', nextLang);
      const win = iframeRef.current?.contentWindow;
      if (win) {
        win.localStorage.setItem('krul:v1:theme', nextTheme);
        win.localStorage.setItem('krul:v1:language', nextLang);
        win.document.documentElement.dataset.theme = nextTheme;
        win.document.documentElement.lang = nextLang;
        win.document.documentElement.dir = nextLang === 'ur' ? 'rtl' : 'ltr';
      }
    } catch {
      // ignore cross-origin issues if any
    }
    setFrameKey((k) => k + 1);
  };

  const toggleTheme = () => {
    const next = theme === 'light' ? 'dark' : 'light';
    setTheme(next);
    syncIframe(next, lang);
  };

  const toggleLang = () => {
    const next = lang === 'ur' ? 'en' : 'ur';
    setLang(next);
    syncIframe(theme, next);
  };

  const isDark = theme === 'dark';

  return (
    <div
      className={`flex min-h-screen flex-col transition-colors duration-300 ${
        isDark ? 'bg-[#090C10] text-[#EEF3F8]' : 'bg-[#EFECE4] text-[#1C1915]'
      }`}
    >
      {/* Preview Toolbar */}
      <header
        className={`sticky top-0 z-30 flex flex-wrap items-center justify-between gap-3 border-b px-4 py-2.5 backdrop-blur-md ${
          isDark
            ? 'border-white/10 bg-[#0D1117]/95'
            : 'border-[#D6CEC0] bg-[#FAF7F1]/95'
        }`}
      >
        <div className="flex items-center gap-2.5">
          <span
            className={`inline-flex h-7 w-7 items-center justify-center rounded-lg text-xs font-bold text-white ${
              isDark ? 'bg-[#103C54]' : 'bg-[#0D4F45]'
            }`}
          >
            م
          </span>
          <div>
            <p
              className={`text-[10px] font-bold uppercase tracking-[0.14em] ${
                isDark ? 'text-[#DFC487]' : 'text-[#9E7B3B]'
              }`}
            >
              {mode === 'designs' ? 'Library Redesign Showcase' : 'Live Preview · v1.36'}
            </p>
            <h1 className="text-sm font-bold leading-tight">
              {mode === 'designs'
                ? 'Maktabah — 3 Flagship Library Concepts'
                : `Maktabah — ${theme === 'light' ? 'Warm Scholarly Paper' : 'Midnight Study Slate'}`}
            </h1>
          </div>
        </div>

        <div className="flex flex-wrap items-center gap-2">
          {/* Mode Switcher: Designs Gallery vs Live App */}
          <div
            className={`inline-flex items-center rounded-xl border p-0.5 ${
              isDark ? 'border-white/12 bg-[#151B23]' : 'border-[#D6CEC0] bg-[#F4EFE5]'
            }`}
          >
            <button
              type="button"
              onClick={() => setMode('designs')}
              className={`inline-flex items-center gap-1.5 rounded-lg px-2.5 py-1 text-xs font-semibold transition ${
                mode === 'designs'
                  ? isDark
                    ? 'bg-[#7CC4FA] text-[#07243A]'
                    : 'bg-[#0D4F45] text-white'
                  : 'opacity-70 hover:opacity-100'
              }`}
            >
              <LayoutGrid className="h-3.5 w-3.5" />
              3 Redesigns
            </button>
            <button
              type="button"
              onClick={() => setMode('app')}
              className={`inline-flex items-center gap-1.5 rounded-lg px-2.5 py-1 text-xs font-semibold transition ${
                mode === 'app'
                  ? isDark
                    ? 'bg-[#7CC4FA] text-[#07243A]'
                    : 'bg-[#0D4F45] text-white'
                  : 'opacity-70 hover:opacity-100'
              }`}
            >
              <Smartphone className="h-3.5 w-3.5" />
              Live App
            </button>
          </div>

          {mode === 'app' && (
            <>
              <button
                type="button"
                onClick={toggleTheme}
                className={`inline-flex items-center gap-1.5 rounded-xl border px-3 py-1.5 text-xs font-semibold transition ${
                  isDark
                    ? 'border-white/15 bg-[#151B23] text-[#EEF3F8] hover:bg-[#1E2632]'
                    : 'border-[#D6CEC0] bg-white text-[#1C1915] hover:bg-[#F4EFE5]'
                }`}
              >
                {theme === 'light' ? (
                  <Moon className="h-3.5 w-3.5 text-[#0D4F45]" />
                ) : (
                  <Sun className="h-3.5 w-3.5 text-[#DFC487]" />
                )}
                {theme === 'light' ? 'Midnight Dark' : 'Warm Paper'}
              </button>

              <button
                type="button"
                onClick={toggleLang}
                className={`inline-flex items-center gap-1.5 rounded-xl border px-3 py-1.5 text-xs font-semibold transition ${
                  isDark
                    ? 'border-white/15 bg-[#151B23] text-[#EEF3F8] hover:bg-[#1E2632]'
                    : 'border-[#D6CEC0] bg-white text-[#1C1915] hover:bg-[#F4EFE5]'
                }`}
              >
                {lang === 'ur' ? 'Switch to English' : 'اردو (RTL)'}
              </button>

              <div
                className={`hidden items-center rounded-xl border p-0.5 sm:inline-flex ${
                  isDark ? 'border-white/12 bg-[#151B23]' : 'border-[#D6CEC0] bg-[#F4EFE5]'
                }`}
              >
                <button
                  type="button"
                  onClick={() => setViewport('mobile')}
                  className={`rounded-lg p-1.5 transition ${
                    viewport === 'mobile'
                      ? isDark
                        ? 'bg-[#7CC4FA] text-[#07243A]'
                        : 'bg-[#0D4F45] text-white'
                      : 'opacity-60 hover:opacity-100'
                  }`}
                  aria-label="Mobile preview size"
                >
                  <Smartphone className="h-3.5 w-3.5" />
                </button>
                <button
                  type="button"
                  onClick={() => setViewport('full')}
                  className={`rounded-lg p-1.5 transition ${
                    viewport === 'full'
                      ? isDark
                        ? 'bg-[#7CC4FA] text-[#07243A]'
                        : 'bg-[#0D4F45] text-white'
                      : 'opacity-60 hover:opacity-100'
                  }`}
                  aria-label="Full width preview"
                >
                  <Monitor className="h-3.5 w-3.5" />
                </button>
              </div>

              <button
                type="button"
                onClick={() => setFrameKey((k) => k + 1)}
                className={`inline-flex h-8 w-8 items-center justify-center rounded-xl border transition ${
                  isDark
                    ? 'border-white/15 bg-[#151B23] text-[#EEF3F8] hover:bg-[#1E2632]'
                    : 'border-[#D6CEC0] bg-white text-[#1C1915] hover:bg-[#F4EFE5]'
                }`}
                aria-label="Reload preview"
              >
                <RotateCw className="h-3.5 w-3.5" />
              </button>
            </>
          )}
        </div>
      </header>

      {/* Main Workspace */}
      {mode === 'designs' ? (
        <main className="mx-auto w-full max-w-6xl flex-1 px-4 py-6 sm:px-6">
          <div className="mb-6 flex flex-wrap items-end justify-between gap-3">
            <div>
              <h2 className="text-xl font-bold tracking-tight sm:text-2xl">
                Library Screen — 3 Fresh Redesign Concepts
              </h2>
              <p className="mt-1 text-sm opacity-75">
                Tap any mockup to zoom full-screen. Tell me in chat: Option 1, Option 2, Option 3, or Hybrid.
              </p>
            </div>
          </div>

          <div className="grid grid-cols-1 gap-6 md:grid-cols-3">
            {LIBRARY_CONCEPTS.map((c) => (
              <article
                key={c.id}
                className={`flex flex-col overflow-hidden rounded-2xl border transition ${
                  isDark
                    ? 'border-white/10 bg-[#121720]'
                    : 'border-[#D9D1C3] bg-[#FAF7F1] shadow-sm'
                }`}
              >
                <button
                  type="button"
                  onClick={() => setZoomed(c)}
                  className="group relative block w-full cursor-zoom-in overflow-hidden bg-black/5 p-3"
                  aria-label={`Zoom ${c.title}`}
                >
                  <img
                    src={c.image}
                    alt={`${c.title} Library Redesign Mockup`}
                    referrerPolicy="no-referrer"
                    className="mx-auto aspect-[9/16] w-full max-w-[300px] rounded-2xl object-cover shadow-lg transition duration-300 group-hover:scale-[1.015]"
                  />
                </button>

                <div className="flex flex-1 flex-col gap-2.5 p-4 pt-3">
                  <div className="flex items-center justify-between gap-2">
                    <span className="text-[11px] font-semibold tracking-wide text-[#0D4F45] dark:text-[#7CC4FA]">
                      {c.tag}
                    </span>
                    {c.recommended && (
                      <span className="inline-flex items-center gap-1 text-[11px] font-bold text-[#9E7B3B]">
                        <Sparkles className="h-3 w-3" /> Designer Pick
                      </span>
                    )}
                  </div>
                  <div>
                    <h3 className="text-base font-bold leading-snug">{c.title}</h3>
                    <p className="text-xs opacity-70">{c.subtitle}</p>
                  </div>
                  <ul className="mt-1 space-y-1.5 text-xs leading-relaxed opacity-85">
                    {c.points.map((pt, i) => (
                      <li key={i} className="flex gap-2">
                        <span className="mt-1.5 h-1 w-1 shrink-0 rounded-full bg-[#0D4F45]" />
                        <span>{pt}</span>
                      </li>
                    ))}
                  </ul>
                </div>
              </article>
            ))}
          </div>
        </main>
      ) : (
        <main className="flex flex-1 items-center justify-center p-2 sm:p-5">
          <div
            className={`overflow-hidden transition-all duration-300 ${
              viewport === 'mobile'
                ? `h-[820px] max-h-[calc(100vh-84px)] w-full max-w-[400px] rounded-[30px] border shadow-2xl ${
                    isDark ? 'border-white/12 bg-[#0D1117]' : 'border-[#D6CEC0] bg-[#FAF7F1]'
                  }`
                : 'h-[calc(100vh-84px)] w-full rounded-2xl border border-black/10 shadow-xl'
            }`}
          >
            <iframe
              key={frameKey}
              ref={iframeRef}
              src="/maktabah-app/index.html#home"
              title="Maktabah v1.36 Live App Preview"
              className="h-full w-full border-0"
            />
          </div>
        </main>
      )}

      {/* Fullscreen Zoom Lightbox */}
      {zoomed && (
        <div
          className="fixed inset-0 z-50 flex items-center justify-center bg-black/80 p-4 backdrop-blur-sm"
          onClick={() => setZoomed(null)}
          role="dialog"
          aria-modal="true"
          aria-label={zoomed.title}
        >
          <div
            className="relative flex max-h-[94vh] flex-col items-center gap-3"
            onClick={(e) => e.stopPropagation()}
          >
            <button
              type="button"
              onClick={() => setZoomed(null)}
              className="absolute -right-2 -top-2 inline-flex h-9 w-9 items-center justify-center rounded-full bg-white text-black shadow-lg hover:bg-neutral-200"
              aria-label="Close preview"
            >
              <X className="h-4 w-4" />
            </button>
            <img
              src={zoomed.image}
              alt={zoomed.title}
              referrerPolicy="no-referrer"
              className="max-h-[84vh] w-auto rounded-2xl shadow-2xl"
            />
            <p className="text-sm font-semibold text-white">
              {zoomed.tag} — {zoomed.title}
            </p>
          </div>
        </div>
      )}
    </div>
  );
}
