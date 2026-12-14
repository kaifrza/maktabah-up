/* v1.16 Step 4 - one title, not two.
   Screens that show a big title in the page (Classes, Categories, Library, More, a class, a category) used to repeat it
   under the app name in the header. Now the header shows only the app name while the big title is on screen, and the
   small screen name fades in under it once the big title has scrolled away (like a collapsing top bar).
   Home (greeting), Search and Book detail have no big title, so their header text is unchanged. */
let io = null;

export function bindHeaderContext(top, page) {
  if (io) { io.disconnect(); io = null; }
  const big = page.querySelector("h1.tab-title, h1.section-title");
  if (!big || !top) return;
  top.setAttribute("data-big-title", "");
  if (!("IntersectionObserver" in window)) { top.classList.add("has-ctx"); return; }
  const barH = Math.round(top.getBoundingClientRect().height || 62) + 14;
  io = new IntersectionObserver(entries => {
    const e = entries[entries.length - 1];
    top.classList.toggle("has-ctx", !e.isIntersecting && e.boundingClientRect.bottom < barH + 40);
  }, { rootMargin: `-${barH}px 0px 0px 0px`, threshold: 0 });
  io.observe(big);
}
