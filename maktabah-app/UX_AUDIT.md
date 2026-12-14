# UX Audit: Maktabah v1.16 (updated at step 6e)

## Summary
Maktabah is already far from a "website in a box": native back handling, native pull-to-refresh, a persistent glass dock, inset sync, splash, haptics, M3 tokens (Step 2) and 48px touch targets (Step 1) are in place. What still reads as web is **motion and feedback**: screens swap instantly (only 6 list routes slide in), taps change colour but have no ripple, dialogs/toasts are basic, and the header repeats the brand block on every screen. The plan below keeps your architecture (hash router, `shell()`, `__krBack`) and fixes these one step at a time; no rewrite.

## Shell and stack
- Shell: **Capacitor 7** (generated in `ci/build-apk.yml`; `MainActivity extends BridgeActivity`) plus a custom plugin `KRDownloaderPlugin` and native Java screens (reader, multi-window, book picker, widget).
- Native today: PDF reader (`MuReaderActivity`), multi-window reader, book picker, downloads engine, widget, pull-to-refresh (`SwipeRefreshLayout`), status/nav bar colouring, safe-insets.
- HTML today: Home, Classes, Categories, Library/Downloads, More, Search, Favorites, Book detail.
- Navigation model: single document, hash router with `history.state.idx`; each screen rebuilt with `app.innerHTML = ""` in `shell()`; page-level (window) scroll with scroll restore via 9 timed retries.

## Scorecard (1 = poor, 5 = native-grade; judged from code and desktop screenshots, not a device)
| Dimension | Before | After (target) | Main reason |
|---|---|---|---|
| Navigation and back | 4 | 4.5 | `__krBack` is solid (modal, info, menu, search panel, tab to Home, double-back exit). Missing: transitions for tabs/home/book, exit animation |
| Touch feel and gestures | 3 | 4.5 | 67 `:active` colour changes, no ripple, no swipe gestures, no sheet drag |
| Visual design and consistency | 4 | 4.5 | M3 palette and cards are good; header duplicates titles; small caption text on cards |
| System integration | 4 | 4.5 | Bars, insets, splash done; native reader palette not yet aligned |
| Motion and responsiveness | 2.5 | 4 | Instant screen swaps, `innerHTML` rebuild, toast pops with no exit |
| States and feedback | 3 | 4 | Empty states exist; toast has no queue/action/undo; dialogs not sheet-like |

## Findings

### P0 Broken
None found in code.

### P1 Clearly non-native
| # | Where | What happens | Why it feels non-native | Fix (step) |
|---|---|---|---|---|
| 1 (done in Step 4) | `js/app.js` `playPageEnter`, `ENTER_ROUTES` | Slide-in only for class, catalogue, category, search, favorites, transfers. Tabs, Home, Book detail swap instantly; leaving a screen has no exit | Native apps animate every navigation, in and out | Step 4: one transition system: tab = fade-through, push/pop = shared-axis (RTL-aware), outgoing screen dims |
| 2 | all `css/*.css` (67 `:active` rules) | Most tappables already shrink slightly on press (corrected after Step 3 review), but none has a ripple/state layer and the state-layer tokens were unused | No ripple = web-like button | Step 3 (done): one ripple overlay for all tappables via delegation |
| 3 (done in Step 5) | `js/app.js` `confirmDialog`, `showInfoSheet`, `css/components.css` `.modal` | Dialogs sit at the bottom as a card; no slide, no drag-to-dismiss, no handle; Esc is the only non-tap close | Not a real bottom sheet / dialog | Step 5: bottom sheet (drag, scrim, back-integrated) and a centred dialog for confirms |
| 4 (done in Step 5) | `js/app.js` `showToast` | One toast region, replaced each time, removed after 2.6s with no exit animation, no action | No snackbar behaviour; messages overwrite each other | Step 5: queued snackbar above the dock, exit animation, optional Undo |
| 5 (done in Step 4) | `shell()` header (all screens) | Every screen shows brand mark + "مکتبہ" + screen name in the glass header and a large title again in the page (Classes, Categories, Library, More) | Native top bars show the title once; repeated branding looks like a website header | Step 4: top app bar = back/brand + one title; large title only where it adds value |
| 6 | `css/navigation.css`, `css/nav-fix.css` | Header and dock both use `backdrop-filter: blur(20px) saturate(1.9)` (20 blur rules overall) | Heaviest effect on mid-range phones; jank shows as non-native | Step 6: keep glass on dock only or lower radius; `perf-lite` already exists, extend it |
| 7 | `js/app.js` `render` / `shell()` | Whole page is rebuilt on every route (`innerHTML = ""`) and scroll position is restored by 9 retry timers | Flash/jump on return; the retries are a symptom | Step 4: keep tab screens alive or cache their DOM (only if measured as an issue on a device) |
| 8 | `css/*.css` | 56 fixed sizes under 40px; reader toolbars (`.lr-*`, `.reader-shell`) not covered by Step 1 | Tiny targets inside the reader chrome | Step 6 (with the reader screens) |

### P2 Polish
| # | Where | Note |
|---|---|---|
| 9 | `index.html` viewport | `user-scalable=no` blocks pinch zoom (kept on purpose in Step 1). System font size still works. Your call; accessibility trade-off |
| 10 | `css/*.css` | 42 `cursor: pointer` (harmless), 8 `outline: none` (keep a `:focus-visible` style), 8 transitions on `width`/`max-height` (progress bars are fine; the accordion should use transform) |
| 11 | Cards | Caption text ("کتب ۰") is small; check against 14sp minimum for Urdu |
| 12 | CSS structure | 36 files, 6,109 lines, 51 `!important`, "-fix" files layered on top. Not a UX bug, but each later step costs more. Consolidate last, once the look is settled |

### Already good (keep)
`window.__krBack` order of operations; native pull-to-refresh with horizontal-drag guard; persistent dock with a GPU-only indicator; `perf-lite` and `prefers-reduced-motion` respected; bundled fonts (CDN link is only for browser preview, swapped in CI); haptics util; Step 1 targets; Step 2 tokens.

## Native-side changes needed
None for Steps 3-6. Step 7 (native reader, multi-window, picker, widget colours) is Java/XML and needs a build to test.

## Redesign plan (one step per zip, version bump each time, `ci/build-apk.yml` stays inside)
- **Step 3: Touch feel.** Ripple + state layers everywhere, press scale on buttons/cards, haptic review, cleanup of `cursor`/outline leftovers.
- **Step 4: Navigation and transitions.** Done. Tab = fade-in (no ghost, after a stutter test), push/pop shared-axis (RTL-aware), single title in header.
- **Step 5 (done): Sheets, dialogs, toast.** Real bottom sheet with drag, centred confirm dialog, queued snackbar with Undo; all closed by `__krBack`.
- **Step 6: Screen polish.** 6a More (done: clean menu + detail screens). 6b Library (done: title + 2 round buttons, search, chips only when useful, one count/sort/view bar with a hold-and-slide sort menu, grouped list rows, details in a sheet). 6d2 (done, after device test): the pinned row was removed; sort hold-and-slide fixed (native pull-to-refresh was cancelling the slide; now switched off while the finger is on the button) with tick + ripple on the option under the finger, selection by finger height even outside the menu. Still to do: Home, Classes/Categories, Book detail, Downloads screen; reader chrome sizes; glass/blur budget.
6e Home (done, needs your phone test): slim sync strip, Continue card without CTA (whole card + round arrow), one "See all" per shelf, no green title bar, no spinning art, empty favorites with an Explore books button. Sort menu now closes when the finger is lifted on no option.
6f Home redesign (done, needs your phone test): compact Continue card (cover, title, page X of Y, round arrow), smaller shelf cards with title only, no hearts on Recently added/opened, quiet See all, calm welcome and empty states. CSS only.
- **Step 7: Native screens.** Align reader/multi-window/picker/widget palettes with `kr_md_*` colours.

## Not verified here
Everything below needs your phone (also: the sort hold-and-slide on a real finger with the native pull-to-refresh): real scroll smoothness, blur cost on your device, ripple feel, insets on notch/gesture phones, predictive back. Screenshots were taken in desktop Chromium with Google Fonts and Supabase blocked (that is why the offline banner shows); they are not device captures.
