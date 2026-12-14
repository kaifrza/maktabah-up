# Maktabah v1.16-step6m: UI clean-up audit (sirf audit, code ko haath nahi lagaya)

## Ek line mein
App ki functionality aur navigation theek hain. "Bhara hua / unprofessional" lagne ki wajah **koi ek screen nahi, poora visual system hai**: har cheez (header, dock, banner, button, card) apni alag glass/gradient/shadow styling ke saath hai, aur kisi ek scale (spacing, radius, font size, shadow) ko follow nahi karti.

## Kaise dekha
- App ko phone viewport (390x844, dark + light) mein chala ke 10 screens ke screenshot liye: Home, Classes, Categories, Library/Downloads, More, Favorites, Search, Book detail, Class, Catalogue.
- CSS/JS padha aur numbers gin-e.
- Seemayein: yeh desktop Chromium ka phone-emulation hai, asli phone nahi. Supabase band tha, isliye local sample data chala aur offline banner dikha. Google Fonts band the, isliye English text serif mein dikha. Dono ko main **defect nahi ginta** (APK mein fonts bundled hain). Native screens (reader, multi-window, picker, widget) Java hain, unhe chala ke nahi dekha.

## Scorecard (1 = kharab, 5 = native-grade; code + screenshots se)
| Dimension | Score | Wajah |
|---|---|---|
| Visual cleanliness | 2 | Har container ka alag treatment, 5-6 effects ek saath |
| Consistency | 2 | Ek component 5-7 CSS files mein restyle hota hai |
| Spacing / density | 2.5 | Gutter sirf 14px, section gaps 22/24/28/30 mix |
| Hierarchy | 3 | Ek screen par 3-4 cheezein barabar zor se chillati hain |
| Colour restraint | 3 | Header ka laal dil + orange banner + hara CTA + 6 card colours |
| Typography | 3 | 57 alag font-size values, kuch .5-.69rem tak chhote |
| Navigation / back | 4 | Mazboot (pehle ke steps ka kaam) |
| Touch feel | 4 | Ripple, haptics, 48px targets maujood |
| States (empty/error) | 3 | Hain, par bade aur shor wale |

## Asal wajhein (systemic)

### R1. Do bhaari glass capsules screen ko dabaa rahe hain (P1)
- Header: `navigation.css` mein height 62px + upar 12px + neeche 8px margin = ~82px (status bar ke alawa). Dock: height 70px + neeche 12px = ~82px (gesture bar ke alawa).
- Yaani **~164px / 844px, lagbhag 20% screen** hamesha chrome ke paas hai. Asli phone par safe-areas jodein to aur zyada.
- Dono capsules par 5-5 layers: border + outline + inset highlight + do drop shadows + blur + gradient. "Subtle glass" nahi, bhaari bevel hai.
- Floating dock content ke upar tairta hai, isliye cards aadhe kat ke dikhte hain (Home par favorites ka box dock ke neeche kata hua; Book detail par Read bar ke peeche agla card aadha jhankta hai). Yeh sabse bada "bhara hua" ehsaas hai.
- Files: `css/navigation.css`, `css/nav-fix.css`.

### R2. Design system sirf kaagaz par hai, enforce nahi (P1)
| Cheez | Ginti |
|---|---|
| CSS files / lines | 38 / 6,049 |
| `!important` | 49 |
| `:root:root` specificity hacks | 41 |
| Alag border-radius (px) values | 30 |
| Alag font-size values | 57 |
| `box-shadow` declarations | 126 |
| Gradients | 61 |
| `backdrop-filter` | 36 |

- Ek hi component kai files mein dobara likha gaya: `.cta-btn` 7 files, `.search-pill` 7 files, `.section-title` 7 files, `.topbar` 8 files, `.class-row` 5 files. Jo file aakhir mein load hoti hai wahi jeetti hai, isliye ek screen ka button doosri screen se thoda alag dikhta hai.
- Yahi wajah hai ki har step ke baad naya "-fix" layer bana aur UI jama hua lagne laga.

### R3. Ek screen par bahut zyada alag-alag "surface" (P1)
Home (dark) par ek saath: glass header capsule, tinted banner pill, bordered search pill, gradient hero card (decorative art + shadow wala gradient button), book card (andar frame), dashed-border empty box, glass dock. Yaani **7 alag container styles, 4-5 alag radius** (31, 27, 28, 24, 999), har ek ki apni border/shadow. Aankh ko koi aaram ki jagah nahi milti.

### R4. Same jaankari teen baar (P2)
Classes screen: dock mein "جماعت" highlighted, header mein "مکتبہ" (brand mark + naam), page mein bada title "جماعت کے لحاظ سے", uske neeche subtitle. Step 4 ne header ka dohra title hata diya, par brand-naam har screen par ab bhi hai aur header 2-line ke liye bana hai.

### R5. Rang ka shor (P2)
- Header ka dil hamesha laal (`#ee4a5c`, `navigation.css`): har screen ka sabse tez rang, jabki wo sirf Favorites ka button hai.
- Orange warning banner, gradient hara CTA, hara gradient brand-mark, tint wali chips: sab accent ke alag-alag shade.
- Classes/Categories ke 6 card rang **tumhara tay kiya hua template hai, use rakhna hai**. Isliye aas-paas ki UI itni shaant honi chahiye ki sirf cards rangeen dikhein. Abhi aas-paas bhi rang aur gradient hain, to cards ki khoobsurti dab jaati hai.

### R6. Spacing ki lay nahi (P1)
- Page ke dono taraf sirf 14px (`layout.css`: `100% - 28px`), 380px se chhoti screen par 10px. Content kinaron se chipka hua.
- Section ke beech gap: 22 / 24 / 28 / 30 (alag-alag files mein). Tab title ke neeche 18, banner ke upar 2 ya 10, cards ke beech 12 ya 14.
- Kai jagah `-14px` hard-coded hai (Library chips, Book detail strip, Home shelves): gutter badlenge to yeh sab saath mein badalna padega. Redesign mein dhyan rakhna hoga.

### R7. Banner aur empty states bade aur shor wale (P1)
- Sync banner Classes/Categories par `failed/stale` state mein 2 row ban jaata hai: text upar, bada solid "دوبارہ کوشش کریں" button neeche. ~100px ka orange dabba. (Home par `home-clean.css` ne usse slim kiya hai, baaki screens par nahi.) Asli app mein yeh sirf failure par dikhta hai, par jab dikhta hai to poori screen par chhaa jaata hai.
- Home ka favorites hint: dashed border wala bada box, heart + text + button, pehli screen par dock ke neeche kata hua.

### R8. Home ka hero marketing banner jaisa hai (P2)
"اردو و اسلامی کتب کا ڈیجیٹل کتب خانہ" + "جماعتیں دیکھیں" wahi kaam karta hai jo dock ka "جماعت" tab karta hai. Pehli screen ka sabse bada hissa ek aisi cheez ko mil raha hai jo content nahi hai. (Jis user ki reading history hai use "continue reading" card dikhta hai, yeh sirf naye user ka case hai.)

### R9. Dock ka indicator zyada saja hua (P2)
Active tab par ring + glow + inset highlight + scale(1.06) + gradient; label .74rem. Kaam karta hai par "busy" hai. M3 style ek saaf tonal pill kaafi hai.

### R10. Book detail (P2)
Cover par andar ka frame + glass dil + ambient glow, neeche capsule chip, bordered description card, phir bottom action bar. Alag-alag achhe hain, par sath mein bhaari. Bottom bar translucent hai, peeche ka card jhankta hai (R1 jaisa).

### R11. Performance se judi design bhi (P2)
36 `backdrop-filter`. Header + dock dono blur karte hain. `perf-lite` mode (kamzor phones) in sab ko hata deta hai, yaani kamzor phone par app ka **doosra, flat look** dikhta hai. Behtar yeh hai ki **default look hi flat aur saaf** ho, blur sirf ek jagah (ya kahin nahi).

## Jo theek hai, chhedna nahi
- Navigation, back handling, transitions, sheets/toasts, haptics, ripple (Steps 1-5).
- Classes/Categories ke card template aur dark-mode art (tumhara decision).
- More screen aur Library ka structure (tum ne pasand kiya tha).
- Urdu fonts (Amiri) aur offline bundling.

## Seedhe sach: yeh sab kisi ek screen ka bug nahi
Isliye "Home theek kar do, Classes theek kar do" se kaam nahi banega. Pehle **neeche ki buniyaad** (header, dock, spacing, radius, shadow, button/banner) ek jagah saaf karni hogi, phir screens us par khud saaf dikhengi.

## Redesign ka plan (tumhari manzoori ke baad, ek ek batch)
| Batch | Kya | Asar |
|---|---|---|
| A | **Foundation**: ek hi spacing/radius/shadow scale, flat slim header (bina capsule), saaf dock, gutter 14 → 20px, banner slim har screen par, CTA flat | Sabse bada farq; ~60-70px screen wapas |
| B | **Home**: hero halka, empty states quiet, sections ki lay | Pehli screen saaf |
| C | **Classes/Categories** ka aas-paas (title, "All books" bar, banner); card template as-is | Cards ubhar ke aayenge |
| D | **Book detail, Library, Search, Favorites, More** ko A ke saath match | Poori app ek jaisi |
| E | **CSS consolidation**: purane "-fix" blocks hatana, `!important` kam karna | Aage ka kaam sasta |

Meri recommendation: A se shuru. Teen faislay jo main apne hisaab se lunga (tum badalna chaho to batao): header flat bar (capsule nahi), dock neeche chipka hua full-width bar (floating nahi), Home ka welcome hero chhota ya hata dena.

## Risks / limits
- Asli phone par test nahi kiya; scroll/jank/Urdu rendering tumhare APK build par hi pakda jayega.
- Gutter badalne se Library chips, Home shelves, Book detail strip ke `-14px` bleed ko saath mein theek karna hoga (Batch A mein shamil).
- Dock chipkane se `--nav-height` badlega; toast/download-status overlay jo us par tike hain (`download-status.css`) unhe saath mein check karna hoga.
