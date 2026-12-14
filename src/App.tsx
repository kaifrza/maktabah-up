import { useState, useRef } from 'react';
import { Sun, Moon, RotateCw, Smartphone, Monitor } from 'lucide-react';

export default function App() {
  const iframeRef = useRef<HTMLIFrameElement>(null);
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

  return (
    <div
      className={`flex min-h-screen flex-col transition-colors duration-300 ${
        theme === 'dark' ? 'bg-[#090C10] text-[#EEF3F8]' : 'bg-[#EFECE4] text-[#1C1915]'
      }`}
    >
      {/* Preview Toolbar */}
      <header
        className={`flex flex-wrap items-center justify-between gap-3 border-b px-4 py-2.5 backdrop-blur-md ${
          theme === 'dark'
            ? 'border-white/10 bg-[#0D1117]/90'
            : 'border-[#D6CEC0] bg-[#FAF7F1]/90'
        }`}
      >
        <div className="flex items-center gap-2.5">
          <span
            className={`inline-flex h-7 w-7 items-center justify-center rounded-lg text-xs font-bold text-white ${
              theme === 'dark' ? 'bg-[#103C54]' : 'bg-[#0D4F45]'
            }`}
          >
            م
          </span>
          <div>
            <p
              className={`text-[10px] font-bold uppercase tracking-[0.14em] ${
                theme === 'dark' ? 'text-[#DFC487]' : 'text-[#9E7B3B]'
              }`}
            >
              Live Preview · v1.34
            </p>
            <h1 className="text-sm font-bold leading-tight">
              Maktabah — {theme === 'light' ? 'Warm Scholarly Paper' : 'Midnight Study Slate'}
            </h1>
          </div>
        </div>

        <div className="flex items-center gap-2">
          <button
            type="button"
            onClick={toggleTheme}
            className={`inline-flex items-center gap-1.5 rounded-xl border px-3 py-1.5 text-xs font-semibold transition ${
              theme === 'dark'
                ? 'border-white/15 bg-[#151B23] text-[#EEF3F8] hover:bg-[#1E2632]'
                : 'border-[#D6CEC0] bg-white text-[#1C1915] hover:bg-[#F4EFE5]'
            }`}
          >
            {theme === 'light' ? <Moon className="h-3.5 w-3.5 text-[#0D4F45]" /> : <Sun className="h-3.5 w-3.5 text-[#DFC487]" />}
            {theme === 'light' ? 'Midnight Dark' : 'Warm Paper'}
          </button>

          <button
            type="button"
            onClick={toggleLang}
            className={`inline-flex items-center gap-1.5 rounded-xl border px-3 py-1.5 text-xs font-semibold transition ${
              theme === 'dark'
                ? 'border-white/15 bg-[#151B23] text-[#EEF3F8] hover:bg-[#1E2632]'
                : 'border-[#D6CEC0] bg-white text-[#1C1915] hover:bg-[#F4EFE5]'
            }`}
          >
            {lang === 'ur' ? 'Switch to English' : 'اردو (RTL)'}
          </button>

          <div
            className={`hidden items-center rounded-xl border p-0.5 sm:inline-flex ${
              theme === 'dark' ? 'border-white/12 bg-[#151B23]' : 'border-[#D6CEC0] bg-[#F4EFE5]'
            }`}
          >
            <button
              type="button"
              onClick={() => setViewport('mobile')}
              className={`rounded-lg p-1.5 transition ${
                viewport === 'mobile'
                  ? theme === 'dark'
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
                  ? theme === 'dark'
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
              theme === 'dark'
                ? 'border-white/15 bg-[#151B23] text-[#EEF3F8] hover:bg-[#1E2632]'
                : 'border-[#D6CEC0] bg-white text-[#1C1915] hover:bg-[#F4EFE5]'
            }`}
            aria-label="Reload preview"
          >
            <RotateCw className="h-3.5 w-3.5" />
          </button>
        </div>
      </header>

      {/* Live Maktabah App Frame */}
      <main className="flex flex-1 items-center justify-center p-2 sm:p-5">
        <div
          className={`overflow-hidden transition-all duration-300 ${
            viewport === 'mobile'
              ? `h-[820px] max-h-[calc(100vh-84px)] w-full max-w-[400px] rounded-[30px] border shadow-2xl ${
                  theme === 'dark' ? 'border-white/12 bg-[#0D1117]' : 'border-[#D6CEC0] bg-[#FAF7F1]'
                }`
              : 'h-[calc(100vh-84px)] w-full rounded-2xl border border-black/10 shadow-xl'
          }`}
        >
          <iframe
            key={frameKey}
            ref={iframeRef}
            src="/maktabah-app/index.html#home"
            title="Maktabah v1.32 Live App Preview"
            className="h-full w-full border-0"
          />
        </div>
      </main>
    </div>
  );
}
