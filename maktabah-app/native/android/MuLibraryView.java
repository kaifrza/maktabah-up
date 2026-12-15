package ak.maktabah.com;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.DownloadManager;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.pdf.PdfRenderer;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Full native Android Library screen for Maktabah (v1.36).
 *
 * Replaces WebView DOM rendering on Android with hardware-accelerated RecyclerView,
 * responsive GridLayoutManager (2-Col Editorial / 3-Col Shelf / Scholarly Hairline Index List),
 * physical hardcover spine lighting, synchronized diagonal shimmer skeletons, Telegram-inspired
 * source chips, touch-scrubbable 4-mode sort menu, collapsible native search, interactive
 * drag-to-dismiss sheets, native SwipeRefreshLayout, and a spring-animated floating bottom dock.
 */
final class MuLibraryView extends FrameLayout {

    interface EventBridge {
        void emit(String event, JSONObject payload);
    }

    static final class LibItem {
        boolean isKr;
        String id = "";
        long downloadId = -1L;
        String path = "";
        String name = "";
        String title = "";
        String author = "";
        String cover = "";
        long size = 0L;
        long date = 0L;
        String src = "other";
        String pagesKey = "";
        int pages = 0;
        String hay = "";
        boolean prStarted = false;
        boolean prDone = false;
        int prPage = 0;
        int prTotal = 0;
        float prPct = 0f;
        long prUpdatedAt = 0L;
        int histRank = Integer.MAX_VALUE;

        String stableKey() {
            return isKr ? ("kr:" + id) : ("dev:" + path);
        }
    }

    private static final String[] SRC_ORDER = {"maktabah", "whatsapp", "documents", "download", "telegram", "other"};

    // RecyclerView item types
    private static final int TYPE_ACCESS = 1;
    private static final int TYPE_CONTROLS = 2;
    private static final int TYPE_SKEL_EDITORIAL = 3;
    private static final int TYPE_SKEL_GRID = 4;
    private static final int TYPE_SKEL_LIST = 5;
    private static final int TYPE_EMPTY = 6;
    private static final int TYPE_BOOK_EDITORIAL = 7;
    private static final int TYPE_BOOK_GRID = 8;
    private static final int TYPE_BOOK_LIST = 9;
    private static final int TYPE_SPACER = 10;

    // ------------------------------------------------------------------
    // Dependencies & State
    // ------------------------------------------------------------------
    private final Activity activity;
    private final EventBridge bridge;
    private final float density;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService verifyPool = Executors.newSingleThreadExecutor();
    private final Set<String> verifiedIds = Collections.newSetFromMap(new ConcurrentHashMap<>());
    private final Set<String> missingIds = Collections.newSetFromMap(new ConcurrentHashMap<>());
    private final Map<String, Integer> discoveredPages = new ConcurrentHashMap<>();

    private boolean showing = false;
    private boolean dark = false;
    private boolean ur = true;
    private String viewMode = "editorial"; // editorial | grid | list
    private String sortMode = "date";      // date | recent | name | size
    private String srcFilter = "all";
    private String query = "";
    private boolean searchOpen = false;
    private boolean granted = false;
    private boolean known = false;
    private boolean scanning = false;
    private boolean scanError = false;
    private boolean hasScanned = false;
    private int activeDownloads = 0;
    private int failedDownloads = 0;
    private boolean multiSupported = true;
    private final List<String> mwTitles = new ArrayList<>();
    private boolean hapticsOn = true;
    private float hapticDur = 2.0f;
    private float hapticAmp = 1.2f;
    private long lastHapticAt = 0L;

    private int topInset = 0;
    private int bottomInset = 0;
    private boolean kbOpen = false;
    private int currentSpan = 2;
    private int animGeneration = 0;
    private boolean animateNextBind = false;
    private boolean ignoreSearchWatcher = false;

    private final List<LibItem> allItems = new ArrayList<>();
    private final List<LibItem> filteredItems = new ArrayList<>();
    private final List<String> activeSources = new ArrayList<>();
    private final List<RowEntry> rows = new ArrayList<>();

    // ------------------------------------------------------------------
    // Views
    // ------------------------------------------------------------------
    private final HSwipeRefreshLayout ptr;
    private final RecyclerView recycler;
    private final GridLayoutManager glm;
    private final LibAdapter adapter;

    // Top floating glass bar
    private final FrameLayout topBarWrap;
    private final LinearLayout topBar;
    private final TextView titleTv;
    private final FrameLayout searchActBtn;
    private final MuLibIcons.IconView searchActIco;
    private final FrameLayout mwActBtn;
    private final MuLibIcons.IconView mwActIco;
    private final View mwDot;
    private final FrameLayout dlActBtn;
    private final MuLibIcons.IconView dlActIco;
    private final TextView dlBadge;

    // Pinned collapsible search bar
    private final LinearLayout searchBarWrap;
    private final LinearLayout searchPill;
    private final MuLibIcons.IconView searchPillIco;
    private final EditText searchInput;
    private final FrameLayout searchClearBtn;
    private final MuLibIcons.IconView searchClearIco;
    private final TextView searchCancelBtn;

    // Floating bottom dock & overlays
    private final MuLibDock dock;
    private final FrameLayout overlayHost;
    private final TextView toastView;

    private MuLibSheets.SortPopup activeSortPopup;
    private MuLibSheets.BottomSheetOverlay activeSheet;
    private MuLibSheets.ConfirmOverlay activeDialog;

    private final Runnable searchDebounceRun = this::applySearchDebounce;
    private final Runnable hideToastRun = this::hideToast;

    private void applySearchDebounce() {
        String next = searchInput.getText() == null ? "" : searchInput.getText().toString().trim().toLowerCase(Locale.ROOT);
        if (!next.equals(query)) {
            query = next;
            syncHeaderSearchActive();
            emitStateChanged();
            rebuildList(true);
        }
    }

    // ------------------------------------------------------------------
    // SwipeRefreshLayout ignoring horizontal drags (chips) and sort scrubs
    // ------------------------------------------------------------------
    private static final class HSwipeRefreshLayout extends SwipeRefreshLayout {
        private float dx0, dy0;
        boolean holdDisabled = false;

        HSwipeRefreshLayout(Context c) {
            super(c);
        }

        @Override
        public boolean onInterceptTouchEvent(MotionEvent e) {
            if (holdDisabled) return false;
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    dx0 = e.getX();
                    dy0 = e.getY();
                    break;
                case MotionEvent.ACTION_MOVE:
                    float dx = Math.abs(e.getX() - dx0);
                    float dy = e.getY() - dy0;
                    if (dx > Math.abs(dy) * 0.75f || dy < 0f) return false;
                    break;
                default:
                    break;
            }
            return super.onInterceptTouchEvent(e);
        }
    }

    private static final class RowEntry {
        final int type;
        final LibItem item;

        RowEntry(int type, LibItem item) {
            this.type = type;
            this.item = item;
        }
    }

    MuLibraryView(Activity activity, EventBridge bridge) {
        super(activity);
        this.activity = activity;
        this.bridge = bridge;
        this.density = activity.getResources().getDisplayMetrics().density;

        setClickable(true);
        setFocusable(true);
        setVisibility(GONE);

        // 1. Pull-to-refresh + RecyclerView (full bleed behind top bar and bottom dock)
        ptr = new HSwipeRefreshLayout(activity);
        ptr.setDistanceToTriggerSync(dp(105));
        ptr.setOnRefreshListener(() -> {
            fireHaptic("confirm");
            emit("refresh", new JSONObject());
            main.postDelayed(() -> ptr.setRefreshing(false), 12000L);
        });

        recycler = new RecyclerView(activity);
        recycler.setClipToPadding(false);
        recycler.setOverScrollMode(OVER_SCROLL_NEVER);
        recycler.setVerticalScrollBarEnabled(false);
        recycler.setItemViewCacheSize(18);
        recycler.setHasFixedSize(false);

        currentSpan = computeSpanCount();
        glm = new GridLayoutManager(activity, currentSpan);
        glm.setSpanSizeLookup(new GridLayoutManager.SpanSizeLookup() {
            @Override
            public int getSpanSize(int position) {
                if (position < 0 || position >= rows.size()) return currentSpan;
                int t = rows.get(position).type;
                if (t == TYPE_BOOK_EDITORIAL || t == TYPE_BOOK_GRID || t == TYPE_SKEL_EDITORIAL || t == TYPE_SKEL_GRID) {
                    return 1;
                }
                return currentSpan;
            }
        });
        recycler.setLayoutManager(glm);
        recycler.addItemDecoration(new LibraryItemDecoration());

        adapter = new LibAdapter();
        adapter.setHasStableIds(true);
        recycler.setAdapter(adapter);
        recycler.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrollStateChanged(@NonNull RecyclerView rv, int newState) {
                if (newState == RecyclerView.SCROLL_STATE_DRAGGING) {
                    animateNextBind = false;
                    if (activeSortPopup != null) activeSortPopup.dismiss();
                }
            }

            @Override
            public void onScrolled(@NonNull RecyclerView rv, int dx, int dy) {
                if (Math.abs(dy) > dp(4)) animateNextBind = false;
            }
        });

        ptr.addView(recycler, new ViewGroup.LayoutParams(-1, -1));
        addView(ptr, new LayoutParams(-1, -1));

        // 2. Floating Top Glass Bar + Collapsible Search Bar container
        topBarWrap = new FrameLayout(activity);
        topBarWrap.setClipChildren(false);
        topBarWrap.setClipToPadding(false);

        LinearLayout topStack = new LinearLayout(activity);
        topStack.setOrientation(LinearLayout.VERTICAL);
        topStack.setClipChildren(false);
        topStack.setClipToPadding(false);

        topBar = new LinearLayout(activity);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(dp(18), 0, dp(10), 0);
        topBar.setElevation(dp(8));

        titleTv = new TextView(activity);
        titleTv.setTextSize(18.5f);
        titleTv.setSingleLine(true);
        titleTv.setEllipsize(TextUtils.TruncateAt.END);
        topBar.addView(titleTv, new LinearLayout.LayoutParams(0, -2, 1f));

        // Search action button
        searchActBtn = new FrameLayout(activity);
        searchActBtn.setClickable(true);
        searchActIco = new MuLibIcons.IconView(activity, MuLibIcons.SEARCH);
        searchActBtn.addView(searchActIco, new LayoutParams(dp(21), dp(21), Gravity.CENTER));
        MuFx.pressable(searchActBtn, 0.88f);
        searchActBtn.setOnClickListener(v -> {
            fireHaptic("tick");
            setSearchOpen(!searchOpen, true, searchOpen);
        });
        topBar.addView(searchActBtn, new LinearLayout.LayoutParams(dp(40), dp(40)));

        // Multi-window action button
        mwActBtn = new FrameLayout(activity);
        mwActBtn.setClickable(true);
        mwActIco = new MuLibIcons.IconView(activity, MuLibIcons.LAYERS);
        mwActBtn.addView(mwActIco, new LayoutParams(dp(21), dp(21), Gravity.CENTER));
        mwDot = new View(activity);
        mwDot.setVisibility(GONE);
        LayoutParams mwdLp = new LayoutParams(dp(9), dp(9), Gravity.TOP | Gravity.END);
        mwdLp.setMargins(0, dp(7), dp(7), 0);
        mwActBtn.addView(mwDot, mwdLp);
        MuFx.pressable(mwActBtn, 0.88f);
        mwActBtn.setOnClickListener(v -> {
            fireHaptic("tick");
            openMultiSheet();
        });
        LinearLayout.LayoutParams mwLp = new LinearLayout.LayoutParams(dp(40), dp(40));
        mwLp.setMarginStart(dp(2));
        topBar.addView(mwActBtn, mwLp);

        // Downloads action button
        dlActBtn = new FrameLayout(activity);
        dlActBtn.setClickable(true);
        dlActIco = new MuLibIcons.IconView(activity, MuLibIcons.DOWNLOAD);
        dlActBtn.addView(dlActIco, new LayoutParams(dp(21), dp(21), Gravity.CENTER));
        dlBadge = new TextView(activity);
        dlBadge.setTextSize(10f);
        dlBadge.setTypeface(Typeface.DEFAULT_BOLD);
        dlBadge.setGravity(Gravity.CENTER);
        dlBadge.setVisibility(GONE);
        LayoutParams dlbLp = new LayoutParams(-2, dp(18), Gravity.TOP | Gravity.END);
        dlbLp.setMargins(0, dp(3), dp(2), 0);
        dlActBtn.addView(dlBadge, dlbLp);
        MuFx.pressable(dlActBtn, 0.88f);
        dlActBtn.setOnClickListener(v -> {
            fireHaptic("tick");
            emitNavigate("transfers");
        });
        LinearLayout.LayoutParams dlLp = new LinearLayout.LayoutParams(dp(40), dp(40));
        dlLp.setMarginStart(dp(2));
        topBar.addView(dlActBtn, dlLp);

        LinearLayout.LayoutParams tbLp = new LinearLayout.LayoutParams(-1, dp(54));
        tbLp.setMargins(dp(12), dp(8), dp(12), 0);
        topStack.addView(topBar, tbLp);

        // Collapsible Search Bar (directly under top bar)
        searchBarWrap = new LinearLayout(activity);
        searchBarWrap.setOrientation(LinearLayout.HORIZONTAL);
        searchBarWrap.setGravity(Gravity.CENTER_VERTICAL);
        searchBarWrap.setVisibility(GONE);

        searchPill = new LinearLayout(activity);
        searchPill.setOrientation(LinearLayout.HORIZONTAL);
        searchPill.setGravity(Gravity.CENTER_VERTICAL);
        searchPill.setPadding(dp(13), 0, dp(8), 0);
        searchPill.setElevation(dp(4));

        searchPillIco = new MuLibIcons.IconView(activity, MuLibIcons.SEARCH);
        searchPill.addView(searchPillIco, new LinearLayout.LayoutParams(dp(18), dp(18)));

        searchInput = new EditText(activity);
        searchInput.setBackground(null);
        searchInput.setSingleLine(true);
        searchInput.setTextSize(14.5f);
        searchInput.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        searchInput.setPadding(dp(10), 0, dp(6), 0);
        searchInput.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                hideKeyboard();
                return true;
            }
            return false;
        });
        searchInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { }
            @Override
            public void afterTextChanged(Editable s) {
                if (ignoreSearchWatcher) return;
                boolean hasText = s != null && s.length() > 0;
                searchClearBtn.setVisibility(hasText ? VISIBLE : GONE);
                main.removeCallbacks(searchDebounceRun);
                main.postDelayed(searchDebounceRun, 90L);
            }
        });
        searchPill.addView(searchInput, new LinearLayout.LayoutParams(0, -1, 1f));

        searchClearBtn = new FrameLayout(activity);
        searchClearBtn.setClickable(true);
        searchClearBtn.setVisibility(GONE);
        searchClearIco = new MuLibIcons.IconView(activity, MuLibIcons.CLOSE);
        searchClearBtn.addView(searchClearIco, new LayoutParams(dp(16), dp(16), Gravity.CENTER));
        MuFx.pressable(searchClearBtn, 0.85f);
        searchClearBtn.setOnClickListener(v -> {
            fireHaptic("tick");
            main.removeCallbacks(searchDebounceRun);
            ignoreSearchWatcher = true;
            searchInput.setText("");
            ignoreSearchWatcher = false;
            searchClearBtn.setVisibility(GONE);
            if (!query.isEmpty()) {
                query = "";
                syncHeaderSearchActive();
                emitStateChanged();
                rebuildList(true);
            }
            searchInput.requestFocus();
        });
        searchPill.addView(searchClearBtn, new LinearLayout.LayoutParams(dp(32), dp(32)));

        searchBarWrap.addView(searchPill, new LinearLayout.LayoutParams(0, dp(44), 1f));

        searchCancelBtn = new TextView(activity);
        searchCancelBtn.setTextSize(14f);
        searchCancelBtn.setTypeface(Typeface.DEFAULT_BOLD);
        searchCancelBtn.setGravity(Gravity.CENTER);
        searchCancelBtn.setPadding(dp(10), 0, dp(4), 0);
        searchCancelBtn.setClickable(true);
        MuFx.pressable(searchCancelBtn, 0.92f);
        searchCancelBtn.setOnClickListener(v -> {
            fireHaptic("tick");
            setSearchOpen(false, false, true);
        });
        LinearLayout.LayoutParams sclp = new LinearLayout.LayoutParams(-2, dp(44));
        sclp.setMarginStart(dp(6));
        searchBarWrap.addView(searchCancelBtn, sclp);

        LinearLayout.LayoutParams sbwLp = new LinearLayout.LayoutParams(-1, -2);
        sbwLp.setMargins(dp(14), dp(8), dp(14), 0);
        topStack.addView(searchBarWrap, sbwLp);

        topBarWrap.addView(topStack, new LayoutParams(-1, -2));
        addView(topBarWrap, new LayoutParams(-1, -2, Gravity.TOP));

        // 3. Native Floating Glass Bottom Navigation Dock
        dock = new MuLibDock(activity, (route, alreadyActive) -> {
            fireHaptic("tick");
            if (alreadyActive) {
                recycler.smoothScrollToPosition(0);
            } else {
                emitNavigate(route);
            }
        });
        addView(dock, new LayoutParams(-1, -2, Gravity.BOTTOM));

        // 4. Native Floating Toast Pill
        toastView = new TextView(activity);
        toastView.setTextSize(13.5f);
        toastView.setTypeface(Typeface.DEFAULT_BOLD);
        toastView.setGravity(Gravity.CENTER);
        toastView.setPadding(dp(18), dp(10), dp(18), dp(10));
        toastView.setElevation(dp(14));
        toastView.setVisibility(GONE);
        LayoutParams toastLp = new LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        toastLp.bottomMargin = dp(92);
        addView(toastView, toastLp);

        // 5. Overlays host (Sort scrub popup, Bottom Sheets, Confirm Dialogs)
        overlayHost = new FrameLayout(activity);
        overlayHost.setElevation(dp(30));
        addView(overlayHost, new LayoutParams(-1, -1));

        applyThemeAndLang();
    }

    // ------------------------------------------------------------------
    // Public Lifecycle & Bridge API (called from MainActivity on UI thread)
    // ------------------------------------------------------------------
    void show(JSONObject data) {
        boolean wasShowing = showing;
        showing = true;
        MuLibCover.setShimmerPaused(false);
        dock.resetToLibrary();
        applyPayload(data, !wasShowing);

        if (!wasShowing) {
            animate().cancel();
            animate().setListener(null);
            setVisibility(VISIBLE);
            setAlpha(0f);
            setTranslationY(dp(8));
            animate().alpha(1f).translationY(0f).setDuration(190L)
                    .setInterpolator(new DecelerateInterpolator(1.6f)).start();
        } else {
            animate().cancel();
            animate().setListener(null);
            setVisibility(VISIBLE);
            setAlpha(1f);
            setTranslationY(0f);
        }
    }

    void updateData(JSONObject data) {
        if (data == null) return;
        applyPayload(data, false);
    }

    void hide(boolean animated) {
        if (!showing && getVisibility() != VISIBLE) return;
        showing = false;
        MuLibCover.setShimmerPaused(true);
        hideKeyboard();
        closeOverlaysImmediate();
        ptr.setRefreshing(false);
        animate().cancel();
        if (animated && getVisibility() == VISIBLE) {
            animate().alpha(0f).setDuration(135L)
                    .setInterpolator(new AccelerateInterpolator())
                    .setListener(new AnimatorListenerAdapter() {
                        @Override
                        public void onAnimationEnd(Animator animation) {
                            if (!showing) {
                                setVisibility(GONE);
                                setAlpha(1f);
                            }
                        }
                    }).start();
        } else {
            setVisibility(GONE);
            setAlpha(1f);
        }
    }

    boolean isShowing() {
        return showing && getVisibility() == VISIBLE;
    }

    void setPausedForReader(boolean paused) {
        MuLibCover.setShimmerPaused(paused || !showing);
    }

    void setInsets(int top, int bottom) {
        int t = Math.max(0, top);
        int b = Math.max(0, bottom);
        if (t == topInset && b == bottomInset) return;
        topInset = t;
        bottomInset = b;
        updateLayoutMetrics();
    }

    void setKeyboardOpen(boolean open) {
        if (kbOpen == open) return;
        kbOpen = open;
        dock.setKeyboardOpen(open);
    }

    void onConfigChanged() {
        updateLayoutMetrics();
        int nextSpan = computeSpanCount();
        if (nextSpan != currentSpan) {
            currentSpan = nextSpan;
            glm.setSpanCount(currentSpan);
            recycler.invalidateItemDecorations();
            adapter.notifyDataSetChanged();
        }
    }

    boolean handleBack() {
        if (!isShowing()) return false;
        int n = overlayHost.getChildCount();
        if (n > 0) {
            View top = overlayHost.getChildAt(n - 1);
            if (top instanceof MuLibSheets.ConfirmOverlay) {
                ((MuLibSheets.ConfirmOverlay) top).dismiss();
                if (top == activeDialog) activeDialog = null;
                return true;
            }
            if (top instanceof MuLibSheets.BottomSheetOverlay) {
                ((MuLibSheets.BottomSheetOverlay) top).dismiss();
                if (top == activeSheet) activeSheet = null;
                return true;
            }
            if (top instanceof MuLibSheets.SortPopup) {
                ((MuLibSheets.SortPopup) top).dismiss();
                if (top == activeSortPopup) activeSortPopup = null;
                return true;
            }
        }
        if (searchOpen) {
            setSearchOpen(false, false, true);
            return true;
        }
        emit("back", new JSONObject());
        return true;
    }

    void showToast(String msg) {
        if (msg == null || msg.isEmpty()) return;
        main.removeCallbacks(hideToastRun);
        toastView.setText(msg);
        MuFonts.apply(toastView, msg, true);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(dark ? 0xF0EEF3F8 : 0xF02C2823);
        bg.setCornerRadius(dp(22));
        toastView.setBackground(bg);
        toastView.setTextColor(dark ? 0xFF1B222C : 0xFFF4EFE5);
        LayoutParams lp = (LayoutParams) toastView.getLayoutParams();
        lp.bottomMargin = dock.getReservedBottomHeight() + dp(12);
        toastView.setLayoutParams(lp);
        toastView.animate().cancel();
        toastView.animate().setListener(null);
        toastView.setVisibility(VISIBLE);
        toastView.setAlpha(0f);
        toastView.setTranslationY(dp(12));
        toastView.animate().alpha(1f).translationY(0f).setDuration(200L)
                .setInterpolator(new DecelerateInterpolator(1.6f)).start();
        main.postDelayed(hideToastRun, 2400L);
    }

    private void hideToast() {
        if (toastView.getVisibility() != VISIBLE) return;
        toastView.animate().cancel();
        toastView.animate().alpha(0f).translationY(dp(8)).setDuration(160L)
                .setListener(new AnimatorListenerAdapter() {
                    @Override
                    public void onAnimationEnd(Animator animation) {
                        toastView.setVisibility(GONE);
                    }
                }).start();
    }

    void destroy() {
        main.removeCallbacksAndMessages(null);
        MuLibCover.setShimmerPaused(true);
        try { verifyPool.shutdownNow(); } catch (Throwable ignored) { }
    }

    // ------------------------------------------------------------------
    // Payload Parsing & State Sync
    // ------------------------------------------------------------------
    private void applyPayload(JSONObject data, boolean initialShow) {
        if (data == null) return;

        boolean nextDark = "dark".equals(data.optString("theme", dark ? "dark" : "light"));
        boolean nextUr = !"en".equals(data.optString("lang", ur ? "ur" : "en"));
        boolean themeOrLangChanged = (nextDark != dark) || (nextUr != ur);
        dark = nextDark;
        ur = nextUr;

        String v = data.optString("view", viewMode);
        if ("editorial".equals(v) || "grid".equals(v) || "list".equals(v)) viewMode = v;

        String s = data.optString("sort", sortMode);
        if ("date".equals(s) || "recent".equals(s) || "name".equals(s) || "size".equals(s)) sortMode = s;

        srcFilter = data.optString("src", srcFilter);
        if (srcFilter == null || srcFilter.isEmpty()) srcFilter = "all";

        if (data.has("query") && !searchInput.hasFocus()) {
            String q = data.optString("query", "").trim().toLowerCase(Locale.ROOT);
            if (!q.equals(query)) {
                query = q;
                ignoreSearchWatcher = true;
                searchInput.setText(query);
                ignoreSearchWatcher = false;
                searchClearBtn.setVisibility(query.isEmpty() ? GONE : VISIBLE);
                if (!query.isEmpty() && !searchOpen) setSearchOpen(true, false, false);
            }
        }

        granted = data.optBoolean("granted", granted);
        known = data.optBoolean("known", known);
        boolean wasScanning = scanning;
        scanning = data.optBoolean("scanning", scanning);
        scanError = data.optBoolean("scanError", scanError);
        hasScanned = data.optBoolean("hasScanned", hasScanned);
        if (wasScanning && !scanning) ptr.setRefreshing(false);
        if (data.optBoolean("finishRefresh", false)) ptr.setRefreshing(false);

        activeDownloads = data.optInt("activeDownloads", activeDownloads);
        failedDownloads = data.optInt("failedDownloads", failedDownloads);
        multiSupported = data.optBoolean("multiSupported", multiSupported);

        if (data.has("hapticsEnabled")) hapticsOn = data.optBoolean("hapticsEnabled", true);
        if (data.has("hapticDur")) hapticDur = (float) data.optDouble("hapticDur", 2.0);
        if (data.has("hapticAmp")) hapticAmp = (float) data.optDouble("hapticAmp", 1.2);

        JSONArray mwArr = data.optJSONArray("mwTitles");
        if (mwArr != null) {
            mwTitles.clear();
            for (int i = 0; i < mwArr.length(); i++) {
                String t = mwArr.optString(i, "");
                if (!t.isEmpty()) mwTitles.add(t);
            }
        }

        JSONArray arr = data.optJSONArray("items");
        if (arr != null) {
            allItems.clear();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                LibItem it = new LibItem();
                it.isKr = "kr".equals(o.optString("kind", "dev"));
                it.id = o.optString("id", "");
                it.downloadId = o.optLong("downloadId", -1L);
                it.path = o.optString("path", "");
                it.name = o.optString("name", "");
                it.title = o.optString("title", "");
                it.author = o.optString("author", "");
                it.cover = o.optString("cover", "");
                it.size = o.optLong("size", 0L);
                it.date = o.optLong("date", 0L);
                it.src = o.optString("src", "other");
                it.pagesKey = o.optString("pagesKey", "");
                it.pages = o.optInt("pages", 0);
                Integer disc = discoveredPages.get(it.pagesKey);
                if (disc != null && disc > it.pages) it.pages = disc;
                it.hay = (it.title + " " + it.author).toLowerCase(Locale.ROOT);
                it.prStarted = o.optBoolean("prStarted", false);
                it.prDone = o.optBoolean("prDone", false);
                it.prPage = o.optInt("prPage", 0);
                it.prTotal = o.optInt("prTotal", 0);
                it.prPct = (float) o.optDouble("prPct", 0.0);
                it.prUpdatedAt = o.optLong("prUpdatedAt", 0L);
                it.histRank = o.optInt("histRank", Integer.MAX_VALUE);
                allItems.add(it);
            }
            verifyDownloadedFilesAsync();
        }

        if (themeOrLangChanged || initialShow) {
            applyThemeAndLang();
        } else {
            syncHeaderBadges();
            syncHeaderSearchActive();
        }

        int nextSpan = computeSpanCount();
        if (nextSpan != currentSpan) {
            currentSpan = nextSpan;
            glm.setSpanCount(currentSpan);
        }

        rebuildList(initialShow);
    }

    private void verifyDownloadedFilesAsync() {
        final List<LibItem> toCheck = new ArrayList<>();
        for (LibItem it : allItems) {
            String vKey = it.id + "|" + it.downloadId;
            if (it.isKr && it.downloadId >= 0 && !verifiedIds.contains(vKey)) {
                toCheck.add(it);
            }
        }
        if (toCheck.isEmpty()) return;
        final Context appCtx = activity.getApplicationContext();
        verifyPool.execute(() -> {
            boolean anyChanged = false;
            for (LibItem it : toCheck) {
                verifiedIds.add(it.id + "|" + it.downloadId);
                ParcelFileDescriptor pfd = null;
                PdfRenderer pr = null;
                try {
                    if (KRDownloadEngine.isOwn(it.downloadId)) {
                        pfd = KRDownloadEngine.open(appCtx, it.downloadId);
                    } else {
                        DownloadManager dm = (DownloadManager) appCtx.getSystemService(Context.DOWNLOAD_SERVICE);
                        if (dm != null) pfd = dm.openDownloadedFile(it.downloadId);
                    }
                    if (pfd != null) {
                        if (missingIds.remove(it.id)) anyChanged = true;
                        if (it.pages <= 0) {
                            pr = new PdfRenderer(pfd);
                            int cnt = pr.getPageCount();
                            if (cnt > 0) {
                                onPagesDiscovered(it.pagesKey, cnt);
                            }
                        }
                    } else {
                        if (missingIds.add(it.id)) anyChanged = true;
                    }
                } catch (Throwable ignored) {
                    if (missingIds.add(it.id)) anyChanged = true;
                } finally {
                    try { if (pr != null) pr.close(); } catch (Throwable ignored) { }
                    try { if (pfd != null) pfd.close(); } catch (Throwable ignored) { }
                }
            }
            if (anyChanged) {
                main.post(() -> adapter.notifyDataSetChanged());
            }
        });
    }

    private void onPagesDiscovered(String key, int pages) {
        if (key == null || key.isEmpty() || pages <= 0) return;
        Integer prev = discoveredPages.put(key, pages);
        if (prev != null && prev == pages) return;
        main.post(() -> {
            boolean updated = false;
            for (LibItem it : allItems) {
                if (key.equals(it.pagesKey) && it.pages != pages) {
                    it.pages = pages;
                    updated = true;
                }
            }
            if (updated) adapter.notifyDataSetChanged();
            try {
                JSONObject o = new JSONObject();
                o.put("key", key);
                o.put("pages", pages);
                emit("pagesDiscovered", o);
            } catch (Throwable ignored) { }
        });
    }

    // ------------------------------------------------------------------
    // Filtering, Sorting & Row Building (exact parity with library-model.js)
    // ------------------------------------------------------------------
    private void rebuildList(boolean animateEntrance) {
        // Build source chips when >= 2 distinct sources exist
        Map<String, Integer> counts = new HashMap<>();
        for (LibItem x : allItems) {
            String s = (x.src == null || x.src.isEmpty()) ? "other" : x.src;
            Integer cur = counts.get(s);
            counts.put(s, cur == null ? 1 : cur + 1);
        }
        List<String> present = new ArrayList<>();
        for (String k : SRC_ORDER) {
            Integer c = counts.get(k);
            if (c != null && c > 0) present.add(k);
        }
        activeSources.clear();
        if (present.size() >= 2) {
            activeSources.add("all");
            activeSources.addAll(present);
        }
        if (!activeSources.isEmpty() && !activeSources.contains(srcFilter)) {
            srcFilter = "all";
            emitStateChanged();
        } else if (activeSources.isEmpty() && !"all".equals(srcFilter)) {
            srcFilter = "all";
            emitStateChanged();
        }

        // Filter
        filteredItems.clear();
        for (LibItem x : allItems) {
            if (!"all".equals(srcFilter) && !srcFilter.equals(x.src)) continue;
            if (!query.isEmpty() && !x.hay.contains(query)) continue;
            filteredItems.add(x);
        }

        // Sort
        final Collator collator = Collator.getInstance(ur ? new Locale("ur", "PK") : Locale.US);
        collator.setStrength(Collator.PRIMARY);
        Collections.sort(filteredItems, (a, b) -> {
            if ("name".equals(sortMode)) {
                return collator.compare(a.title, b.title);
            }
            if ("size".equals(sortMode)) {
                int c = Long.compare(b.size, a.size);
                if (c != 0) return c;
            }
            if ("recent".equals(sortMode)) {
                if (a.prStarted != b.prStarted) return b.prStarted ? 1 : -1;
                int c = Long.compare(b.prUpdatedAt, a.prUpdatedAt);
                if (c != 0) return c;
                c = Integer.compare(a.histRank, b.histRank);
                if (c != 0) return c;
            }
            return Long.compare(b.date, a.date);
        });

        // Header search visibility (hidden when completely empty & no active query)
        searchActBtn.setVisibility((allItems.isEmpty() && query.isEmpty()) ? GONE : VISIBLE);

        // Assemble RecyclerView row list
        rows.clear();
        if (known && !granted) {
            rows.add(new RowEntry(TYPE_ACCESS, null));
        }
        rows.add(new RowEntry(TYPE_CONTROLS, null));

        if (filteredItems.isEmpty()) {
            if (allItems.isEmpty() && granted && scanning && query.isEmpty()) {
                int skType = "list".equals(viewMode) ? TYPE_SKEL_LIST
                        : "editorial".equals(viewMode) ? TYPE_SKEL_EDITORIAL : TYPE_SKEL_GRID;
                int skCount = "list".equals(viewMode) ? 5 : ("editorial".equals(viewMode) ? 4 : 6);
                for (int i = 0; i < skCount; i++) rows.add(new RowEntry(skType, null));
            } else if (!known) {
                // Waiting for first permission check: keep canvas clean
            } else {
                rows.add(new RowEntry(TYPE_EMPTY, null));
            }
        } else {
            int bookType = "list".equals(viewMode) ? TYPE_BOOK_LIST
                    : "editorial".equals(viewMode) ? TYPE_BOOK_EDITORIAL : TYPE_BOOK_GRID;
            for (LibItem x : filteredItems) {
                rows.add(new RowEntry(bookType, x));
            }
        }
        rows.add(new RowEntry(TYPE_SPACER, null));

        if (animateEntrance) {
            animGeneration++;
            animateNextBind = true;
        } else {
            animateNextBind = false;
        }
        recycler.invalidateItemDecorations();
        adapter.notifyDataSetChanged();
    }

    // ------------------------------------------------------------------
    // Appearance, Theme & Responsive Layout
    // ------------------------------------------------------------------
    private void applyThemeAndLang() {
        int bg = dark ? 0xFF0D1117 : 0xFFFAF7F1;
        int shellBg = dark ? 0xE6151B23 : 0xEBFFFDF8;
        int shellBorder = dark ? 0x1AEEF3F8 : 0x161C1915;
        int ink = dark ? 0xFFEEF3F8 : 0xFF1C1915;
        int muted = dark ? 0xFF94A1B0 : 0xFF575148;
        int accent = dark ? 0xFF7CC4FA : 0xFF0D4F45;
        int accent2 = dark ? 0xFF7CC4FA : 0xFF083830;

        setBackgroundColor(bg);
        int dir = ur ? LAYOUT_DIRECTION_RTL : LAYOUT_DIRECTION_LTR;
        topBar.setLayoutDirection(dir);
        searchBarWrap.setLayoutDirection(dir);
        searchPill.setLayoutDirection(dir);
        recycler.setLayoutDirection(dir);

        // PTR colors
        ptr.setProgressBackgroundColorSchemeColor(dark ? 0xFF151B23 : 0xFFFFFFFF);
        ptr.setColorSchemeColors(accent);

        // Floating glass top bar
        GradientDrawable tbBg = new GradientDrawable();
        tbBg.setColor(shellBg);
        tbBg.setCornerRadius(dp(27));
        tbBg.setStroke(Math.max(1, dp(1)), shellBorder);
        topBar.setBackground(tbBg);

        titleTv.setText(strTitle());
        titleTv.setTextColor(ink);
        titleTv.setTypeface(ur ? Typeface.DEFAULT_BOLD : Typeface.create(Typeface.SERIF, Typeface.BOLD));
        MuFonts.apply(titleTv, strTitle(), true);

        mwActIco.setColor(ink);
        dlActIco.setColor(ink);
        mwActBtn.setBackground(MuFx.ovalRipple(accent));
        dlActBtn.setBackground(MuFx.ovalRipple(accent));
        mwActBtn.setVisibility(multiSupported ? VISIBLE : GONE);

        // Search pill
        GradientDrawable spBg = new GradientDrawable();
        spBg.setColor(dark ? 0xFF151B23 : 0xFFFFFFFF);
        spBg.setCornerRadius(dp(22));
        spBg.setStroke(Math.max(1, dp(1)), dark ? 0x1CEEF3F8 : 0xFFE5DED2);
        searchPill.setBackground(spBg);
        searchPillIco.setColor(muted);
        searchInput.setTextColor(ink);
        searchInput.setHintTextColor(muted);
        searchInput.setHint(ur ? "آف لائن کتابیں، مصنف یا PDF تلاش کریں…" : "Search books, authors, PDFs…");
        searchInput.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        MuFonts.apply(searchInput, searchInput.getHint(), false);
        searchClearIco.setColor(muted);
        searchCancelBtn.setText(ur ? "بند" : "Cancel");
        searchCancelBtn.setTextColor(accent2);
        MuFonts.apply(searchCancelBtn, searchCancelBtn.getText(), true);

        syncHeaderSearchActive();
        syncHeaderBadges();
        updateLayoutMetrics();
    }

    private void syncHeaderSearchActive() {
        boolean active = searchOpen || !query.isEmpty();
        int ink = dark ? 0xFFEEF3F8 : 0xFF1C1915;
        int accent = dark ? 0xFF7CC4FA : 0xFF0D4F45;
        int accent2 = dark ? 0xFF7CC4FA : 0xFF083830;
        searchActIco.setColor(active ? accent2 : ink);
        if (active) {
            GradientDrawable bg = new GradientDrawable();
            bg.setShape(GradientDrawable.OVAL);
            bg.setColor(dark ? 0x297CC4FA : 0x210D4F45);
            searchActBtn.setBackground(bg);
        } else {
            searchActBtn.setBackground(MuFx.ovalRipple(accent));
        }
    }

    private void syncHeaderBadges() {
        int bg = dark ? 0xFF0D1117 : 0xFFFAF7F1;
        int accent = dark ? 0xFF7CC4FA : 0xFF0D4F45;
        int onAccent = dark ? 0xFF07243A : 0xFFFFFFFF;
        int danger = dark ? 0xFFFFB4AB : 0xFFB42318;

        // Multi-window session dot
        if (!mwTitles.isEmpty()) {
            GradientDrawable d = new GradientDrawable();
            d.setShape(GradientDrawable.OVAL);
            d.setColor(accent);
            d.setStroke(dp(1.5f), bg);
            mwDot.setBackground(d);
            mwDot.setVisibility(VISIBLE);
        } else {
            mwDot.setVisibility(GONE);
        }

        // Downloads badge + bobbing icon
        dlActIco.setBobbing(activeDownloads > 0);
        if (activeDownloads > 0) {
            GradientDrawable b = new GradientDrawable();
            b.setColor(accent);
            b.setCornerRadius(dp(9));
            b.setStroke(dp(1.5f), bg);
            dlBadge.setBackground(b);
            dlBadge.setTextColor(onAccent);
            dlBadge.setText(String.valueOf(activeDownloads));
            dlBadge.setPadding(dp(5), 0, dp(5), 0);
            LayoutParams lp = (LayoutParams) dlBadge.getLayoutParams();
            lp.width = ViewGroup.LayoutParams.WRAP_CONTENT;
            lp.height = dp(18);
            lp.topMargin = dp(3);
            lp.setMarginEnd(dp(2));
            dlBadge.setLayoutParams(lp);
            dlBadge.setVisibility(VISIBLE);
        } else if (failedDownloads > 0) {
            GradientDrawable b = new GradientDrawable();
            b.setShape(GradientDrawable.OVAL);
            b.setColor(danger);
            b.setStroke(dp(1.5f), bg);
            dlBadge.setBackground(b);
            dlBadge.setText("");
            dlBadge.setPadding(0, 0, 0, 0);
            LayoutParams lp = (LayoutParams) dlBadge.getLayoutParams();
            lp.width = dp(10);
            lp.height = dp(10);
            lp.topMargin = dp(7);
            lp.setMarginEnd(dp(7));
            dlBadge.setLayoutParams(lp);
            dlBadge.setVisibility(VISIBLE);
        } else {
            dlBadge.setVisibility(GONE);
        }
    }

    private void updateLayoutMetrics() {
        DisplayMetrics dm = activity.getResources().getDisplayMetrics();
        boolean compactLand = dm.widthPixels > dm.heightPixels && (dm.heightPixels / density) < 520f;
        dock.configure(dark, ur, bottomInset, compactLand);

        topBarWrap.setPadding(0, topInset, 0, 0);
        int topContentPad = topInset + dp(68) + (searchOpen ? dp(52) : 0);
        int sidePad = dp(16);
        recycler.setPadding(sidePad, topContentPad, sidePad, 0);
        ptr.setProgressViewOffset(false, topInset + dp(54), topInset + dp(108));
    }

    private int computeSpanCount() {
        if ("list".equals(viewMode)) return 1;
        DisplayMetrics dm = activity.getResources().getDisplayMetrics();
        float widthDp = dm.widthPixels / density;
        if ("editorial".equals(viewMode)) {
            if (widthDp >= 820f) return 4;
            if (widthDp >= 560f) return 3;
            return 2;
        }
        // "grid" (3-col shelf)
        if (widthDp >= 820f) return 5;
        if (widthDp >= 560f) return 4;
        return 3;
    }

    // ------------------------------------------------------------------
    // Search Bar & View Mode Animations
    // ------------------------------------------------------------------
    private void setSearchOpen(boolean open, boolean focusInput, boolean clearQuery) {
        searchOpen = open;
        syncHeaderSearchActive();
        updateLayoutMetrics();

        if (open) {
            searchBarWrap.animate().cancel();
            searchBarWrap.setVisibility(VISIBLE);
            searchBarWrap.setAlpha(0f);
            searchBarWrap.setTranslationY(-dp(8));
            searchBarWrap.animate().alpha(1f).translationY(0f).setDuration(200L)
                    .setInterpolator(new DecelerateInterpolator(1.6f)).start();
            if (focusInput) {
                searchInput.requestFocus();
                main.postDelayed(() -> {
                    try {
                        InputMethodManager imm = (InputMethodManager) activity.getSystemService(Context.INPUT_METHOD_SERVICE);
                        if (imm != null) imm.showSoftInput(searchInput, InputMethodManager.SHOW_IMPLICIT);
                    } catch (Throwable ignored) { }
                }, 40L);
            }
        } else {
            hideKeyboard();
            searchBarWrap.animate().cancel();
            searchBarWrap.animate().alpha(0f).translationY(-dp(6)).setDuration(140L)
                    .setListener(new AnimatorListenerAdapter() {
                        @Override
                        public void onAnimationEnd(Animator animation) {
                            if (!searchOpen) searchBarWrap.setVisibility(GONE);
                        }
                    }).start();
            if (clearQuery && !query.isEmpty()) {
                main.removeCallbacks(searchDebounceRun);
                ignoreSearchWatcher = true;
                searchInput.setText("");
                ignoreSearchWatcher = false;
                searchClearBtn.setVisibility(GONE);
                query = "";
                syncHeaderSearchActive();
                emitStateChanged();
                rebuildList(true);
            }
        }
    }

    private void hideKeyboard() {
        try {
            searchInput.clearFocus();
            InputMethodManager imm = (InputMethodManager) activity.getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) imm.hideSoftInputFromWindow(getWindowToken(), 0);
        } catch (Throwable ignored) { }
    }

    private void cycleViewMode(View iconHolder) {
        if ("editorial".equals(viewMode)) viewMode = "grid";
        else if ("grid".equals(viewMode)) viewMode = "list";
        else viewMode = "editorial";

        fireHaptic("tick");
        if (iconHolder != null) {
            iconHolder.animate().cancel();
            iconHolder.setScaleX(0.72f);
            iconHolder.setScaleY(0.72f);
            iconHolder.setRotation(-12f);
            iconHolder.animate().scaleX(1f).scaleY(1f).rotation(0f)
                    .setDuration(250L).setInterpolator(new OvershootInterpolator(1.5f)).start();
        }
        currentSpan = computeSpanCount();
        glm.setSpanCount(currentSpan);
        emitStateChanged();
        rebuildList(true);
    }

    // ------------------------------------------------------------------
    // Sheets & Dialogs
    // ------------------------------------------------------------------
    private void openBook(LibItem it) {
        if (it == null) return;
        fireHaptic("light");
        if (it.isKr && missingIds.contains(it.id)) {
            closeOverlaysImmediate();
            activeDialog = MuLibSheets.createConfirmDialog(
                    activity, dark, ur,
                    ur ? "فائل نہیں ملی" : "File not found",
                    ur ? "یہ فائل فون میں موجود نہیں۔ کیا دوبارہ ڈاؤنلوڈ کریں؟"
                            : "This file is no longer on your phone. Download it again?",
                    ur ? "دوبارہ ڈاؤنلوڈ کریں" : "Download again",
                    ur ? "بند" : "Cancel",
                    false, this::fireHaptic,
                    new MuLibSheets.ConfirmCallback() {
                        @Override
                        public void onConfirm() {
                            activeDialog = null;
                            try {
                                JSONObject o = new JSONObject();
                                o.put("id", it.id);
                                emit("redownload", o);
                            } catch (Throwable ignored) { }
                        }
                        @Override public void onCancel() { activeDialog = null; }
                    });
            overlayHost.addView(activeDialog, new LayoutParams(-1, -1));
            return;
        }
        try {
            JSONObject o = new JSONObject();
            o.put("kind", it.isKr ? "kr" : "dev");
            if (it.isKr) o.put("id", it.id);
            else {
                o.put("path", it.path);
                o.put("name", it.name);
            }
            emit("openBook", o);
        } catch (Throwable ignored) { }
    }

    private void openDetailsSheet(LibItem it) {
        if (it == null || !it.isKr) return;
        fireHaptic("tick");
        closeOverlaysImmediate();
        activeSheet = MuLibSheets.createBookDetailsSheet(
                activity, dark, ur, bottomInset, it, missingIds.contains(it.id),
                ur ? "تفصیل" : "Details",
                ur ? "سائز" : "Size",
                ur ? "صفحات" : "Pages",
                ur ? "ڈاؤنلوڈ کی تاریخ" : "Downloaded",
                ur ? "کتاب کھولیں" : "Open book",
                ur ? "فون سے حذف کریں" : "Delete from phone",
                ur ? "فائل حذف کریں؟" : "Delete this file?",
                ur ? "یہ کتاب آپ کے فون کے ڈاؤنلوڈز فولڈر سے بھی حذف ہو جائے گی۔"
                        : "The book will also be removed from your phone's Downloads folder.",
                ur ? "حذف کریں" : "Delete",
                ur ? "بند" : "Cancel",
                overlayHost, this::fireHaptic,
                new MuLibSheets.DetailCallback() {
                    @Override public void onOpen(LibItem x) { openBook(x); }
                    @Override
                    public void onDeleteConfirmed(LibItem x) {
                        try {
                            JSONObject o = new JSONObject();
                            o.put("id", x.id);
                            emit("deleteBook", o);
                        } catch (Throwable ignored) { }
                        showToast(ur ? "کتاب حذف ہوگئی۔" : "Book deleted.");
                    }
                    @Override public void onClosed() { activeSheet = null; }
                });
        overlayHost.addView(activeSheet, new LayoutParams(-1, -1));
    }

    private void openMultiSheet() {
        closeOverlaysImmediate();
        activeSheet = MuLibSheets.createMultiWindowSheet(
                activity, dark, ur, bottomInset,
                ur ? "ملٹی ونڈو" : "Multi window",
                ur ? "ایک ساتھ 4 کتابیں، اسپلٹ اسکرین میں" : "Read up to 4 books together, split screen",
                ur ? "پچھلی بار" : "Last time",
                mwTitles,
                ur ? "نئی ونڈو" : "New window",
                ur ? "جاری رکھیں" : "Resume",
                this::fireHaptic,
                new MuLibSheets.MultiCallback() {
                    @Override
                    public void onChoose(String mode) {
                        try {
                            JSONObject o = new JSONObject();
                            o.put("mode", mode);
                            emit("openMulti", o);
                        } catch (Throwable ignored) { }
                    }
                    @Override public void onClosed() { activeSheet = null; }
                });
        overlayHost.addView(activeSheet, new LayoutParams(-1, -1));
    }

    private void closeOverlaysImmediate() {
        if (activeSortPopup != null) {
            overlayHost.removeView(activeSortPopup);
            activeSortPopup = null;
        }
        if (activeSheet != null) {
            overlayHost.removeView(activeSheet);
            activeSheet = null;
        }
        if (activeDialog != null) {
            overlayHost.removeView(activeDialog);
            activeDialog = null;
        }
    }

    // ------------------------------------------------------------------
    // RecyclerView Grid Decoration (exact equal column widths in RTL & LTR)
    // ------------------------------------------------------------------
    private final class LibraryItemDecoration extends RecyclerView.ItemDecoration {
        @Override
        public void getItemOffsets(@NonNull Rect outRect, @NonNull View view,
                                   @NonNull RecyclerView parent, @NonNull RecyclerView.State state) {
            int pos = parent.getChildAdapterPosition(view);
            if (pos < 0 || pos >= rows.size()) return;
            int type = rows.get(pos).type;
            if (type == TYPE_BOOK_EDITORIAL || type == TYPE_SKEL_EDITORIAL
                    || type == TYPE_BOOK_GRID || type == TYPE_SKEL_GRID) {
                ViewGroup.LayoutParams rawLp = view.getLayoutParams();
                if (!(rawLp instanceof GridLayoutManager.LayoutParams)) return;
                GridLayoutManager.LayoutParams lp = (GridLayoutManager.LayoutParams) rawLp;
                int span = Math.max(1, currentSpan);
                int col = lp.getSpanIndex();
                int gapX = dp((type == TYPE_BOOK_EDITORIAL || type == TYPE_SKEL_EDITORIAL) ? 16 : 12);
                int gapY = dp((type == TYPE_BOOK_EDITORIAL || type == TYPE_SKEL_EDITORIAL) ? 24 : 20);
                int start = (col * gapX) / span;
                int end = gapX - ((col + 1) * gapX) / span;
                if (ur) {
                    outRect.right = start;
                    outRect.left = end;
                } else {
                    outRect.left = start;
                    outRect.right = end;
                }
                outRect.bottom = gapY;
            }
        }
    }

    // ------------------------------------------------------------------
    // RecyclerView Adapter & ViewHolders
    // ------------------------------------------------------------------
    private final class LibAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {

        @Override
        public int getItemCount() {
            return rows.size();
        }

        @Override
        public int getItemViewType(int position) {
            return rows.get(position).type;
        }

        @Override
        public long getItemId(int position) {
            RowEntry r = rows.get(position);
            if (r.item != null) {
                return (((long) r.type) << 33) | (r.item.stableKey().hashCode() & 0xFFFFFFFFL);
            }
            return -((r.type * 100003L) + position + 1L);
        }

        @NonNull
        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            switch (viewType) {
                case TYPE_ACCESS:
                    return new AccessVH(activity);
                case TYPE_CONTROLS:
                    return new ControlsVH(activity);
                case TYPE_SKEL_EDITORIAL:
                case TYPE_SKEL_GRID:
                    return new SkelCardVH(activity);
                case TYPE_SKEL_LIST:
                    return new SkelListVH(activity);
                case TYPE_EMPTY:
                    return new EmptyVH(activity);
                case TYPE_BOOK_EDITORIAL:
                    return new BookCardVH(activity, true);
                case TYPE_BOOK_GRID:
                    return new BookCardVH(activity, false);
                case TYPE_BOOK_LIST:
                    return new BookListVH(activity);
                case TYPE_SPACER:
                default:
                    View sp = new View(activity);
                    return new SimpleVH(sp);
            }
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
            RowEntry r = rows.get(position);
            if (holder instanceof AccessVH) {
                ((AccessVH) holder).bind();
            } else if (holder instanceof ControlsVH) {
                ((ControlsVH) holder).bind();
            } else if (holder instanceof SkelCardVH) {
                ((SkelCardVH) holder).bind(r.type == TYPE_SKEL_EDITORIAL);
            } else if (holder instanceof SkelListVH) {
                ((SkelListVH) holder).bind();
            } else if (holder instanceof EmptyVH) {
                ((EmptyVH) holder).bind();
            } else if (holder instanceof BookCardVH) {
                ((BookCardVH) holder).bind(r.item, position);
            } else if (holder instanceof BookListVH) {
                boolean showDivider = position > 0 && rows.get(position - 1).type == TYPE_BOOK_LIST;
                ((BookListVH) holder).bind(r.item, showDivider, position);
            } else if (r.type == TYPE_SPACER) {
                ViewGroup.LayoutParams lp = holder.itemView.getLayoutParams();
                int h = dock.getReservedBottomHeight() + dp(20);
                if (lp == null) {
                    holder.itemView.setLayoutParams(new RecyclerView.LayoutParams(-1, h));
                } else if (lp.height != h) {
                    lp.height = h;
                    holder.itemView.setLayoutParams(lp);
                }
            }
        }

        @Override
        public void onViewRecycled(@NonNull RecyclerView.ViewHolder holder) {
            super.onViewRecycled(holder);
            if (holder instanceof BookCardVH) ((BookCardVH) holder).cover.cancelLoad();
            else if (holder instanceof BookListVH) ((BookListVH) holder).cover.cancelLoad();
        }
    }

    private static final class SimpleVH extends RecyclerView.ViewHolder {
        SimpleVH(View v) { super(v); }
    }

    // ---- Permission Card ViewHolder ----
    private final class AccessVH extends RecyclerView.ViewHolder {
        final LinearLayout card;
        final FrameLayout medal;
        final MuLibIcons.IconView medalIco;
        final TextView titleTv;
        final TextView bodyTv;
        final LinearLayout ctaBtn;
        final TextView ctaTv;
        final MuLibIcons.IconView ctaArrow;

        AccessVH(Context ctx) {
            super(new FrameLayout(ctx));
            FrameLayout root = (FrameLayout) itemView;
            root.setLayoutParams(new RecyclerView.LayoutParams(-1, -2));
            root.setPadding(0, 0, 0, dp(12));

            card = new LinearLayout(ctx);
            card.setOrientation(LinearLayout.HORIZONTAL);
            card.setPadding(dp(16), dp(16), dp(16), dp(16));

            medal = new FrameLayout(ctx);
            medalIco = new MuLibIcons.IconView(ctx, MuLibIcons.FOLDER);
            medalIco.setColor(0xFFFFFFFF);
            medal.addView(medalIco, new LayoutParams(dp(26), dp(26), Gravity.CENTER));
            card.addView(medal, new LinearLayout.LayoutParams(dp(50), dp(50)));

            LinearLayout col = new LinearLayout(ctx);
            col.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, -2, 1f);
            clp.setMarginStart(dp(14));

            titleTv = new TextView(ctx);
            titleTv.setTextSize(15.5f);
            titleTv.setTypeface(Typeface.DEFAULT_BOLD);
            col.addView(titleTv, new LinearLayout.LayoutParams(-1, -2));

            bodyTv = new TextView(ctx);
            bodyTv.setTextSize(13.2f);
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-1, -2);
            blp.topMargin = dp(4);
            blp.bottomMargin = dp(12);
            col.addView(bodyTv, blp);

            ctaBtn = new LinearLayout(ctx);
            ctaBtn.setOrientation(LinearLayout.HORIZONTAL);
            ctaBtn.setGravity(Gravity.CENTER_VERTICAL);
            ctaBtn.setPadding(dp(16), dp(10), dp(16), dp(10));
            ctaBtn.setClickable(true);
            ctaTv = new TextView(ctx);
            ctaTv.setTextSize(13.5f);
            ctaTv.setTypeface(Typeface.DEFAULT_BOLD);
            ctaBtn.addView(ctaTv, new LinearLayout.LayoutParams(-2, -2));
            ctaArrow = new MuLibIcons.IconView(ctx, MuLibIcons.ARROW);
            LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(dp(16), dp(16));
            alp.setMarginStart(dp(6));
            ctaBtn.addView(ctaArrow, alp);
            MuFx.pressable(ctaBtn, 0.95f);
            ctaBtn.setOnClickListener(v -> {
                fireHaptic("light");
                emit("requestAccess", new JSONObject());
            });
            col.addView(ctaBtn, new LinearLayout.LayoutParams(-2, -2));

            card.addView(col, clp);
            root.addView(card, new LayoutParams(-1, -2));
        }

        void bind() {
            int ink = dark ? 0xFFEEF3F8 : 0xFF1C1915;
            int muted = dark ? 0xFF94A1B0 : 0xFF575148;
            int accent = dark ? 0xFF7CC4FA : 0xFF0D4F45;
            int onAccent = dark ? 0xFF07243A : 0xFFFFFFFF;
            int border = dark ? 0x1AEEF3F8 : 0xFFE5DED2;

            card.setLayoutDirection(ur ? LAYOUT_DIRECTION_RTL : LAYOUT_DIRECTION_LTR);
            GradientDrawable cbg = new GradientDrawable(
                    GradientDrawable.Orientation.TL_BR,
                    dark ? new int[]{0xFF1A2532, 0xFF151B23} : new int[]{0xFFEDF5F2, 0xFFFFFFFF});
            cbg.setCornerRadius(dp(20));
            cbg.setStroke(Math.max(1, dp(1)), border);
            card.setBackground(cbg);

            GradientDrawable mbg = new GradientDrawable(
                    GradientDrawable.Orientation.TL_BR,
                    dark ? new int[]{0xFF276E96, 0xFF143D57} : new int[]{0xFF156B5E, 0xFF083830});
            mbg.setCornerRadius(dp(16));
            medal.setBackground(mbg);

            String t = ur ? "فون کی PDF فائلیں دیکھنے کی اجازت دیں" : "Allow access to PDFs on your phone";
            String b = ur ? "اجازت دینے کے بعد ایپ آپ کے فون کی تمام PDF فائلیں یہاں دکھا سکے گی۔ فائلیں کہیں کاپی یا اپلوڈ نہیں ہوتیں۔"
                    : "Once allowed, the app can list every PDF on your phone here. Files are never copied or uploaded.";
            String btn = ur ? "اجازت دیں" : "Allow access";

            titleTv.setText(t);
            titleTv.setTextColor(ink);
            MuFonts.apply(titleTv, t, true);
            bodyTv.setText(b);
            bodyTv.setTextColor(muted);
            bodyTv.setLineSpacing(0f, ur ? 1.35f : 1.2f);
            MuFonts.apply(bodyTv, b, false);

            GradientDrawable bbg = new GradientDrawable();
            bbg.setColor(accent);
            bbg.setCornerRadius(dp(20));
            ctaBtn.setBackground(bbg);
            ctaTv.setText(btn);
            ctaTv.setTextColor(onAccent);
            MuFonts.apply(ctaTv, btn, true);
            ctaArrow.setColor(onAccent);
            ctaArrow.setRtlMirror(ur);
        }
    }

    // ---- Telegram Source Filter Chips + Utility Row ViewHolder ----
    private final class ControlsVH extends RecyclerView.ViewHolder {
        final LinearLayout root;
        final HorizontalScrollView chipScroller;
        final LinearLayout chipRow;
        final LinearLayout barRow;
        final LinearLayout statusBox;
        final ProgressBar spin;
        final TextView statusTv;
        final TextView retryBtn;
        final LinearLayout controlsRight;
        final LinearLayout sortBtn;
        final TextView sortLabel;
        final MuLibIcons.IconView sortChev;
        final FrameLayout viewBtn;
        final MuLibIcons.IconView viewIco;
        final View divider;

        // Touch-scrub state for Sort button
        private float downX, downY;
        private boolean scrubbing = false;
        private boolean wasPopupOpen = false;
        private final int slop;
        private final Runnable holdRun = this::beginScrub;

        @SuppressLint("ClickableViewAccessibility")
        ControlsVH(Context ctx) {
            super(new LinearLayout(ctx));
            root = (LinearLayout) itemView;
            root.setOrientation(LinearLayout.VERTICAL);
            root.setLayoutParams(new RecyclerView.LayoutParams(-1, -2));
            root.setPadding(0, 0, 0, dp(14));
            slop = ViewConfiguration.get(ctx).getScaledTouchSlop();

            // Source chips strip (bleeds nicely horizontally)
            chipScroller = new HorizontalScrollView(ctx);
            chipScroller.setHorizontalScrollBarEnabled(false);
            chipScroller.setOverScrollMode(OVER_SCROLL_NEVER);
            chipRow = new LinearLayout(ctx);
            chipRow.setOrientation(LinearLayout.HORIZONTAL);
            chipRow.setGravity(Gravity.CENTER_VERTICAL);
            chipRow.setPadding(0, dp(2), 0, dp(8));
            chipScroller.addView(chipRow, new LayoutParams(-2, -2));
            root.addView(chipScroller, new LinearLayout.LayoutParams(-1, -2));

            // Utility bar (status | sort + view switcher)
            barRow = new LinearLayout(ctx);
            barRow.setOrientation(LinearLayout.HORIZONTAL);
            barRow.setGravity(Gravity.CENTER_VERTICAL);
            barRow.setMinimumHeight(dp(42));
            barRow.setPadding(0, dp(2), 0, dp(8));

            statusBox = new LinearLayout(ctx);
            statusBox.setOrientation(LinearLayout.HORIZONTAL);
            statusBox.setGravity(Gravity.CENTER_VERTICAL);

            spin = new ProgressBar(ctx);
            spin.setIndeterminate(true);
            spin.setVisibility(GONE);
            LinearLayout.LayoutParams splp = new LinearLayout.LayoutParams(dp(15), dp(15));
            splp.setMarginEnd(dp(7));
            statusBox.addView(spin, splp);

            statusTv = new TextView(ctx);
            statusTv.setTextSize(13f);
            statusTv.setSingleLine(true);
            statusTv.setEllipsize(TextUtils.TruncateAt.END);
            statusBox.addView(statusTv, new LinearLayout.LayoutParams(-2, -2));

            retryBtn = new TextView(ctx);
            retryBtn.setTextSize(12.5f);
            retryBtn.setTypeface(Typeface.DEFAULT_BOLD);
            retryBtn.setPadding(dp(10), dp(4), dp(10), dp(4));
            retryBtn.setVisibility(GONE);
            retryBtn.setClickable(true);
            MuFx.pressable(retryBtn, 0.94f);
            retryBtn.setOnClickListener(v -> {
                fireHaptic("tick");
                emit("scan", new JSONObject());
            });
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-2, -2);
            rlp.setMarginStart(dp(8));
            statusBox.addView(retryBtn, rlp);

            barRow.addView(statusBox, new LinearLayout.LayoutParams(0, -2, 1f));

            controlsRight = new LinearLayout(ctx);
            controlsRight.setOrientation(LinearLayout.HORIZONTAL);
            controlsRight.setGravity(Gravity.CENTER_VERTICAL);

            // Sort button (tap OR press-and-hold/drag-down scrub!)
            sortBtn = new LinearLayout(ctx);
            sortBtn.setOrientation(LinearLayout.HORIZONTAL);
            sortBtn.setGravity(Gravity.CENTER_VERTICAL);
            sortBtn.setPadding(dp(8), 0, dp(6), 0);
            sortBtn.setClickable(true);

            sortLabel = new TextView(ctx);
            sortLabel.setTextSize(13.5f);
            sortLabel.setTypeface(Typeface.DEFAULT_BOLD);
            sortLabel.setSingleLine(true);
            sortBtn.addView(sortLabel, new LinearLayout.LayoutParams(-2, -2));

            sortChev = new MuLibIcons.IconView(ctx, MuLibIcons.CHEV_DOWN);
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(dp(16), dp(16));
            clp.setMarginStart(dp(3));
            sortBtn.addView(sortChev, clp);

            sortBtn.setOnTouchListener((v, e) -> {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downX = e.getRawX();
                        downY = e.getRawY();
                        scrubbing = false;
                        wasPopupOpen = (activeSortPopup != null);
                        ptr.holdDisabled = true;
                        v.getParent().requestDisallowInterceptTouchEvent(true);
                        MuFx.pressScale(v, true, 0.94f);
                        if (!wasPopupOpen) main.postDelayed(holdRun, 130L);
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        if (!wasPopupOpen) {
                            if (!scrubbing && Math.abs(e.getRawY() - downY) > slop) {
                                main.removeCallbacks(holdRun);
                                beginScrub();
                            }
                            if (scrubbing && activeSortPopup != null) {
                                activeSortPopup.updateScrub(e.getRawX(), e.getRawY());
                            }
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                        main.removeCallbacks(holdRun);
                        MuFx.pressScale(v, false, 0.94f);
                        ptr.holdDisabled = false;
                        v.getParent().requestDisallowInterceptTouchEvent(false);
                        if (wasPopupOpen) {
                            if (activeSortPopup != null) activeSortPopup.dismiss();
                        } else if (scrubbing) {
                            if (activeSortPopup != null) {
                                activeSortPopup.updateScrub(e.getRawX(), e.getRawY());
                                activeSortPopup.finishScrub();
                            }
                        } else {
                            openSortPopup(false);
                        }
                        scrubbing = false;
                        return true;
                    case MotionEvent.ACTION_CANCEL:
                        main.removeCallbacks(holdRun);
                        MuFx.pressScale(v, false, 0.94f);
                        ptr.holdDisabled = false;
                        v.getParent().requestDisallowInterceptTouchEvent(false);
                        if (scrubbing && activeSortPopup != null) activeSortPopup.dismiss();
                        scrubbing = false;
                        return true;
                    default:
                        return false;
                }
            });
            controlsRight.addView(sortBtn, new LinearLayout.LayoutParams(-2, dp(36)));

            // Single-tap cycling view button
            viewBtn = new FrameLayout(ctx);
            viewBtn.setClickable(true);
            viewIco = new MuLibIcons.IconView(ctx, MuLibIcons.GRID_2);
            viewBtn.addView(viewIco, new LayoutParams(dp(19), dp(19), Gravity.CENTER));
            MuFx.pressable(viewBtn, 0.90f);
            viewBtn.setOnClickListener(v -> cycleViewMode(viewIco));
            LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(dp(36), dp(36));
            vlp.setMarginStart(dp(6));
            controlsRight.addView(viewBtn, vlp);

            barRow.addView(controlsRight, new LinearLayout.LayoutParams(-2, -2));
            root.addView(barRow, new LinearLayout.LayoutParams(-1, -2));

            divider = new View(ctx);
            root.addView(divider, new LinearLayout.LayoutParams(-1, Math.max(1, dp(0.9f))));
        }

        private void beginScrub() {
            if (scrubbing || wasPopupOpen) return;
            scrubbing = true;
            openSortPopup(true);
            if (activeSortPopup != null) activeSortPopup.updateScrub(downX, downY);
        }

        private void openSortPopup(boolean isScrub) {
            closeOverlaysImmediate();
            fireHaptic("tick");
            sortChev.animate().rotation(180f).setDuration(180L).start();
            String[] labels = ur
                    ? new String[]{"تازہ ترین", "حال ہی میں پڑھی گئی", "نام", "سائز"}
                    : new String[]{"Newest", "Recently Read", "Name", "Size"};
            activeSortPopup = new MuLibSheets.SortPopup(
                    activity, dark, ur, sortMode, labels, sortBtn, overlayHost,
                    MuLibraryView.this::fireHaptic,
                    new MuLibSheets.SortCallback() {
                        @Override
                        public void onSortSelected(String key) {
                            if (key != null && !key.equals(sortMode)) {
                                sortMode = key;
                                emitStateChanged();
                                rebuildList(true);
                            }
                        }
                        @Override
                        public void onDismissed() {
                            activeSortPopup = null;
                            sortChev.animate().rotation(0f).setDuration(160L).start();
                        }
                    });
            overlayHost.addView(activeSortPopup, new LayoutParams(-1, -1));
        }

        void bind() {
            int ink = dark ? 0xFFEEF3F8 : 0xFF1C1915;
            int muted = dark ? 0xFF94A1B0 : 0xFF575148;
            int accent = dark ? 0xFF7CC4FA : 0xFF0D4F45;
            int accent2 = dark ? 0xFF7CC4FA : 0xFF083830;
            int danger = dark ? 0xFFFFB4AB : 0xFFB42318;
            int border = dark ? 0x17EEF3F8 : 0xFFE5DED2;

            root.setLayoutDirection(ur ? LAYOUT_DIRECTION_RTL : LAYOUT_DIRECTION_LTR);
            barRow.setLayoutDirection(ur ? LAYOUT_DIRECTION_RTL : LAYOUT_DIRECTION_LTR);
            chipScroller.setLayoutDirection(ur ? LAYOUT_DIRECTION_RTL : LAYOUT_DIRECTION_LTR);
            chipRow.setLayoutDirection(ur ? LAYOUT_DIRECTION_RTL : LAYOUT_DIRECTION_LTR);

            // Chips
            if (activeSources.isEmpty()) {
                chipScroller.setVisibility(GONE);
            } else {
                chipScroller.setVisibility(VISIBLE);
                chipRow.removeAllViews();
                View activeChipView = null;
                for (int i = 0; i < activeSources.size(); i++) {
                    final String key = activeSources.get(i);
                    boolean on = key.equals(srcFilter);

                    LinearLayout chip = new LinearLayout(activity);
                    chip.setOrientation(LinearLayout.HORIZONTAL);
                    chip.setGravity(Gravity.CENTER_VERTICAL);
                    chip.setPadding(dp(14), 0, dp(15), 0);
                    chip.setClickable(true);

                    if (on) {
                        GradientDrawable abg = new GradientDrawable(
                                GradientDrawable.Orientation.TL_BR,
                                dark ? new int[]{0xFF7CC4FA, 0xFF4E9FE3} : new int[]{0xFF106053, 0xFF0A463D});
                        abg.setCornerRadius(dp(18));
                        chip.setBackground(abg);
                        chip.setElevation(dp(3));
                    } else {
                        GradientDrawable ibg = new GradientDrawable();
                        ibg.setColor(dark ? 0x14FFFFFF : 0x0F1C1915);
                        ibg.setCornerRadius(dp(18));
                        chip.setBackground(ibg);
                        chip.setElevation(0f);
                    }

                    int chipFg = on ? (dark ? 0xFF071E30 : 0xFFFFFFFF) : (dark ? 0xC7EBF1F8 : 0xC41C1915);
                    if (!"all".equals(key)) {
                        MuLibIcons.IconView ico = new MuLibIcons.IconView(activity, MuLibIcons.chipIconFor(key));
                        ico.setColor(chipFg);
                        ico.setAlpha(on ? 1f : 0.78f);
                        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(15), dp(15));
                        ilp.setMarginEnd(dp(6));
                        chip.addView(ico, ilp);
                    }
                    TextView tv = new TextView(activity);
                    String lbl = srcLabel(key);
                    tv.setText(lbl);
                    tv.setTextSize(13.2f);
                    tv.setTextColor(chipFg);
                    tv.setTypeface(Typeface.DEFAULT, on ? Typeface.BOLD : Typeface.NORMAL);
                    tv.setSingleLine(true);
                    MuFonts.apply(tv, lbl, on);
                    chip.addView(tv, new LinearLayout.LayoutParams(-2, -2));

                    MuFx.pressable(chip, 0.94f);
                    chip.setOnClickListener(v -> {
                        if (key.equals(srcFilter)) return;
                        fireHaptic("tick");
                        srcFilter = key;
                        emitStateChanged();
                        rebuildList(true);
                    });

                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, dp(36));
                    if (i > 0) lp.setMarginStart(dp(8));
                    chipRow.addView(chip, lp);
                    if (on) activeChipView = chip;
                }

                if (activeChipView != null) {
                    final View target = activeChipView;
                    chipScroller.post(() -> {
                        int sx = target.getLeft() - (chipScroller.getWidth() - target.getWidth()) / 2;
                        chipScroller.smoothScrollTo(Math.max(0, sx), 0);
                    });
                }
            }

            // Status & Utility Row
            boolean bare = allItems.isEmpty();
            controlsRight.setVisibility(bare ? GONE : VISIBLE);
            divider.setBackgroundColor(border);
            divider.setVisibility(bare ? GONE : VISIBLE);

            boolean busy = granted && scanning;
            boolean err = granted && scanError && !busy;
            spin.setVisibility(busy ? VISIBLE : GONE);
            if (busy) {
                spin.setIndeterminateTintList(ColorStateList.valueOf(accent));
                statusTv.setText(ur ? "PDF فائلیں تلاش کی جا رہی ہیں…" : "Looking for PDFs…");
                statusTv.setTextColor(accent);
                MuFonts.apply(statusTv, statusTv.getText(), true);
                retryBtn.setVisibility(GONE);
            } else if (err) {
                statusTv.setText(ur ? "تلاش مکمل نہیں ہو سکی۔" : "The scan could not finish.");
                statusTv.setTextColor(danger);
                MuFonts.apply(statusTv, statusTv.getText(), true);
                retryBtn.setText(ur ? "دوبارہ تلاش کریں" : "Scan again");
                retryBtn.setTextColor(accent);
                GradientDrawable rbg = new GradientDrawable();
                rbg.setColor(dark ? 0x1E7CC4FA : 0x1A0D4F45);
                rbg.setCornerRadius(dp(16));
                retryBtn.setBackground(rbg);
                MuFonts.apply(retryBtn, retryBtn.getText(), true);
                retryBtn.setVisibility(VISIBLE);
            } else if (!filteredItems.isEmpty()) {
                long bytes = 0L;
                for (LibItem x : filteredItems) bytes += Math.max(0L, x.size);
                String countTxt = ur ? (filteredItems.size() + " کتب")
                        : (filteredItems.size() == 1 ? "1 book" : (filteredItems.size() + " books"));
                String full = bytes > 0 ? (countTxt + " · \u2066" + formatBytes(bytes) + "\u2069") : countTxt;
                statusTv.setText(full);
                statusTv.setTextColor(muted);
                MuFonts.apply(statusTv, full, false);
                retryBtn.setVisibility(GONE);
            } else {
                statusTv.setText("");
                retryBtn.setVisibility(GONE);
            }

            // Sort button & View cycle button
            String sLbl = sortLabel(sortMode);
            sortLabel.setText(sLbl);
            sortLabel.setTextColor(ink);
            MuFonts.apply(sortLabel, sLbl, true);
            sortChev.setColor(muted);

            GradientDrawable vbg = new GradientDrawable();
            vbg.setColor(dark ? 0x14FFFFFF : 0x0F1C1915);
            vbg.setCornerRadius(dp(12));
            viewBtn.setBackground(vbg);
            viewIco.setColor(accent2);
            viewIco.setKind("editorial".equals(viewMode) ? MuLibIcons.GRID_2
                    : "grid".equals(viewMode) ? MuLibIcons.GRID_3 : MuLibIcons.LIST);
        }
    }

    // ---- 2-Col Showcase & 3-Col Shelf Book Card ViewHolder ----
    private final class BookCardVH extends RecyclerView.ViewHolder {
        final boolean editorial;
        final LinearLayout root;
        final FrameLayout coverHost;
        final MuLibCover.CoverView cover;
        final FrameLayout moreBtn;
        final MuLibIcons.IconView moreIco;
        final FrameLayout underTrack;
        final View underFill;
        final TextView titleTv;
        final TextView subTv;
        final TextView metaTv;
        int lastAnimGen = -1;

        BookCardVH(Context ctx, boolean editorial) {
            super(new LinearLayout(ctx));
            this.editorial = editorial;
            root = (LinearLayout) itemView;
            root.setOrientation(LinearLayout.VERTICAL);
            root.setLayoutParams(new RecyclerView.LayoutParams(-1, -2));
            root.setClickable(true);

            coverHost = new FrameLayout(ctx);
            coverHost.setClipChildren(false);
            coverHost.setClipToPadding(false);

            cover = new MuLibCover.CoverView(ctx);
            coverHost.addView(cover, new LayoutParams(-1, -2));

            moreBtn = new FrameLayout(ctx);
            moreBtn.setClickable(true);
            GradientDrawable mbg = new GradientDrawable();
            mbg.setShape(GradientDrawable.OVAL);
            mbg.setColor(0x8F0C1016);
            moreBtn.setBackground(mbg);
            moreIco = new MuLibIcons.IconView(ctx, MuLibIcons.MORE_VERT);
            moreIco.setColor(0xFFFFFFFF);
            int btnSz = dp(editorial ? 28 : 24);
            int icoSz = dp(editorial ? 16 : 14);
            moreBtn.addView(moreIco, new LayoutParams(icoSz, icoSz, Gravity.CENTER));
            LayoutParams mlp = new LayoutParams(btnSz, btnSz, Gravity.TOP | Gravity.END);
            int m = dp(editorial ? 7 : 5);
            mlp.setMargins(m, m, m, m);
            moreBtn.setElevation(dp(8));
            MuFx.pressable(moreBtn, 0.86f);
            coverHost.addView(moreBtn, mlp);

            root.addView(coverHost, new LinearLayout.LayoutParams(-1, -2));

            // 3-col under-cover whisper-thin gold progress bar
            underTrack = new FrameLayout(ctx);
            underFill = new View(ctx);
            underTrack.addView(underFill, new LayoutParams(0, -1));
            LinearLayout.LayoutParams ulp = new LinearLayout.LayoutParams(-1, dp(2.5f));
            ulp.topMargin = dp(7);
            underTrack.setVisibility(GONE);
            root.addView(underTrack, ulp);

            titleTv = new TextView(ctx);
            titleTv.setTextSize(editorial ? 14.5f : 12.6f);
            titleTv.setTypeface(Typeface.DEFAULT_BOLD);
            titleTv.setMaxLines(2);
            titleTv.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-1, -2);
            tlp.topMargin = dp(editorial ? 10 : 7);
            root.addView(titleTv, tlp);

            subTv = new TextView(ctx);
            subTv.setTextSize(editorial ? 12.2f : 11f);
            subTv.setSingleLine(true);
            subTv.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, -2);
            slp.topMargin = dp(2);
            root.addView(subTv, slp);

            metaTv = new TextView(ctx);
            metaTv.setTextSize(11.4f);
            metaTv.setSingleLine(true);
            metaTv.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams metalp = new LinearLayout.LayoutParams(-1, -2);
            metalp.topMargin = dp(2);
            root.addView(metaTv, metalp);

            MuFx.pressable(root, 0.965f);
        }

        void bind(final LibItem it, int position) {
            int ink = dark ? 0xFFEEF3F8 : 0xFF1C1915;
            int muted = dark ? 0xFF94A1B0 : 0xFF575148;
            boolean missing = it.isKr && missingIds.contains(it.id);

            root.setLayoutDirection(ur ? LAYOUT_DIRECTION_RTL : LAYOUT_DIRECTION_LTR);
            coverHost.setLayoutDirection(ur ? LAYOUT_DIRECTION_RTL : LAYOUT_DIRECTION_LTR);
            root.setAlpha(missing ? 0.65f : 1f);

            int reqW = Math.max(160, Math.round(activity.getResources().getDisplayMetrics().widthPixels / (float) Math.max(2, currentSpan)));
            cover.configureMode(editorial ? MuLibCover.CoverView.MODE_EDITORIAL : MuLibCover.CoverView.MODE_GRID, dark, ur);
            cover.bindItem(it, missing, reqW, MuLibraryView.this::onPagesDiscovered);

            if (it.isKr) {
                moreBtn.setVisibility(VISIBLE);
                moreBtn.setOnClickListener(v -> openDetailsSheet(it));
            } else {
                moreBtn.setVisibility(GONE);
                moreBtn.setOnClickListener(null);
            }

            // 3-col under-cover progress bar
            if (!editorial && it.prStarted) {
                underTrack.setVisibility(VISIBLE);
                GradientDrawable tb = new GradientDrawable();
                tb.setColor(dark ? 0x2BFFFFFF : 0x241C1915);
                tb.setCornerRadius(dp(2));
                underTrack.setBackground(tb);
                GradientDrawable fb = new GradientDrawable();
                fb.setCornerRadius(dp(2));
                fb.setColor(it.prDone
                        ? (dark ? 0xFF6AD2A0 : 0xFF1F8A5B)
                        : (dark ? 0xFFDFC487 : 0xFFB58D46));
                underFill.setBackground(fb);
                final float frac = Math.max(0.03f, Math.min(1f, it.prPct / 100f));
                underTrack.post(() -> {
                    int w = underTrack.getWidth();
                    if (w > 0) {
                        ViewGroup.LayoutParams lp = underFill.getLayoutParams();
                        lp.width = Math.max(dp(3), Math.round(w * frac));
                        underFill.setLayoutParams(lp);
                    }
                });
            } else {
                underTrack.setVisibility(GONE);
            }

            titleTv.setText(it.title);
            titleTv.setTextColor(ink);
            titleTv.setLineSpacing(0f, ur ? 1.24f : 1.12f);
            MuFonts.apply(titleTv, it.title, true);

            String srcName = srcLabel(it.src);
            String sub = (it.author != null && !it.author.isEmpty()) ? it.author : srcName;
            if (editorial) {
                if (!sub.isEmpty()) {
                    subTv.setVisibility(VISIBLE);
                    subTv.setText(sub);
                    subTv.setTextColor(muted);
                    MuFonts.apply(subTv, sub, false);
                } else {
                    subTv.setVisibility(GONE);
                }
                String meta = formatMeta(it, true, "");
                metaTv.setVisibility(meta.isEmpty() ? GONE : VISIBLE);
                metaTv.setText(meta);
                metaTv.setTextColor(muted);
                metaTv.setAlpha(0.84f);
                MuFonts.apply(metaTv, meta, false);
            } else {
                // 3-col shelf: clean 2 lines max (title + author or meta)
                String line2 = !sub.isEmpty() ? sub : formatMeta(it, false, "");
                subTv.setVisibility(line2.isEmpty() ? GONE : VISIBLE);
                subTv.setText(line2);
                subTv.setTextColor(muted);
                MuFonts.apply(subTv, line2, false);
                metaTv.setVisibility(GONE);
            }

            root.setOnClickListener(v -> openBook(it));
            applyEntranceStagger(root, position, lastAnimGen);
            lastAnimGen = animGeneration;
        }
    }

    // ---- Scholarly Hairline Index List Row ViewHolder ----
    private final class BookListVH extends RecyclerView.ViewHolder {
        final LinearLayout wrap;
        final View divider;
        final LinearLayout row;
        final MuLibCover.CoverView cover;
        final TextView titleTv;
        final TextView subTv;
        final TextView metaTv;
        final TextView missingTv;
        final LinearLayout progRow;
        final FrameLayout progTrack;
        final View progFill;
        final TextView progPageTv;
        final FrameLayout moreBtn;
        final MuLibIcons.IconView moreIco;
        int lastAnimGen = -1;

        BookListVH(Context ctx) {
            super(new LinearLayout(ctx));
            wrap = (LinearLayout) itemView;
            wrap.setOrientation(LinearLayout.VERTICAL);
            wrap.setLayoutParams(new RecyclerView.LayoutParams(-1, -2));

            divider = new View(ctx);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(-1, Math.max(1, dp(0.9f)));
            dlp.setMarginStart(dp(68));
            wrap.addView(divider, dlp);

            row = new LinearLayout(ctx);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, dp(13), 0, dp(13));
            row.setClickable(true);

            cover = new MuLibCover.CoverView(ctx);
            cover.setFixedAspect(false);
            row.addView(cover, new LinearLayout.LayoutParams(dp(54), dp(80)));

            LinearLayout info = new LinearLayout(ctx);
            info.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(0, -2, 1f);
            ilp.setMarginStart(dp(14));

            titleTv = new TextView(ctx);
            titleTv.setTextSize(15f);
            titleTv.setTypeface(Typeface.DEFAULT_BOLD);
            titleTv.setMaxLines(2);
            titleTv.setEllipsize(TextUtils.TruncateAt.END);
            info.addView(titleTv, new LinearLayout.LayoutParams(-1, -2));

            subTv = new TextView(ctx);
            subTv.setTextSize(12.5f);
            subTv.setSingleLine(true);
            subTv.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, -2);
            slp.topMargin = dp(2);
            info.addView(subTv, slp);

            metaTv = new TextView(ctx);
            metaTv.setTextSize(11.8f);
            metaTv.setSingleLine(true);
            metaTv.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(-1, -2);
            mlp.topMargin = dp(2);
            info.addView(metaTv, mlp);

            missingTv = new TextView(ctx);
            missingTv.setTextSize(11.5f);
            missingTv.setTypeface(Typeface.DEFAULT_BOLD);
            missingTv.setVisibility(GONE);
            LinearLayout.LayoutParams mslp = new LinearLayout.LayoutParams(-1, -2);
            mslp.topMargin = dp(3);
            info.addView(missingTv, mslp);

            // Brushed-gold progress track + tabular page marker
            progRow = new LinearLayout(ctx);
            progRow.setOrientation(LinearLayout.HORIZONTAL);
            progRow.setGravity(Gravity.CENTER_VERTICAL);
            progRow.setVisibility(GONE);

            progTrack = new FrameLayout(ctx);
            progFill = new View(ctx);
            progTrack.addView(progFill, new LayoutParams(0, -1));
            progRow.addView(progTrack, new LinearLayout.LayoutParams(0, dp(2.5f), 1f));

            progPageTv = new TextView(ctx);
            progPageTv.setTextSize(11.5f);
            progPageTv.setTypeface(Typeface.DEFAULT_BOLD);
            progPageTv.setSingleLine(true);
            LinearLayout.LayoutParams pplp = new LinearLayout.LayoutParams(-2, -2);
            pplp.setMarginStart(dp(10));
            progRow.addView(progPageTv, pplp);

            LinearLayout.LayoutParams prlp = new LinearLayout.LayoutParams(-1, -2);
            prlp.topMargin = dp(7);
            info.addView(progRow, prlp);

            row.addView(info, ilp);

            moreBtn = new FrameLayout(ctx);
            moreBtn.setClickable(true);
            moreIco = new MuLibIcons.IconView(ctx, MuLibIcons.MORE_VERT);
            moreBtn.addView(moreIco, new LayoutParams(dp(19), dp(19), Gravity.CENTER));
            MuFx.pressable(moreBtn, 0.88f);
            LinearLayout.LayoutParams mblp = new LinearLayout.LayoutParams(dp(36), dp(36));
            mblp.setMarginStart(dp(4));
            row.addView(moreBtn, mblp);

            MuFx.pressable(row, 0.98f);
            wrap.addView(row, new LinearLayout.LayoutParams(-1, -2));
        }

        void bind(final LibItem it, boolean showDivider, int position) {
            int ink = dark ? 0xFFEEF3F8 : 0xFF1C1915;
            int muted = dark ? 0xFF94A1B0 : 0xFF575148;
            int accent = dark ? 0xFF7CC4FA : 0xFF0D4F45;
            int danger = dark ? 0xFFFFB4AB : 0xFFB42318;
            int border = dark ? 0x17EEF3F8 : 0xFFE5DED2;
            boolean missing = it.isKr && missingIds.contains(it.id);

            wrap.setLayoutDirection(ur ? LAYOUT_DIRECTION_RTL : LAYOUT_DIRECTION_LTR);
            row.setLayoutDirection(ur ? LAYOUT_DIRECTION_RTL : LAYOUT_DIRECTION_LTR);
            divider.setBackgroundColor(border);
            divider.setVisibility(showDivider ? VISIBLE : GONE);
            row.setAlpha(missing ? 0.68f : 1f);

            cover.configureMode(MuLibCover.CoverView.MODE_MINI, dark, ur);
            cover.bindItem(it, missing, dp(54) * 2, MuLibraryView.this::onPagesDiscovered);

            titleTv.setText(it.title);
            titleTv.setTextColor(ink);
            titleTv.setLineSpacing(0f, ur ? 1.24f : 1.12f);
            MuFonts.apply(titleTv, it.title, true);

            String srcName = srcLabel(it.src);
            String sub = (it.author != null && !it.author.isEmpty()) ? it.author : srcName;
            if (!sub.isEmpty()) {
                subTv.setVisibility(VISIBLE);
                subTv.setText(sub);
                subTv.setTextColor(muted);
                MuFonts.apply(subTv, sub, false);
            } else {
                subTv.setVisibility(GONE);
            }

            String listSrcTail = ("all".equals(srcFilter) && !srcName.isEmpty() && it.author != null && !it.author.isEmpty())
                    ? srcName : "";
            String meta = formatMeta(it, true, listSrcTail);
            metaTv.setVisibility(meta.isEmpty() ? GONE : VISIBLE);
            metaTv.setText(meta);
            metaTv.setTextColor(muted);
            metaTv.setAlpha(0.84f);
            MuFonts.apply(metaTv, meta, false);

            if (missing) {
                missingTv.setVisibility(VISIBLE);
                missingTv.setText(ur ? "فائل نہیں ملی" : "File not found");
                missingTv.setTextColor(danger);
                MuFonts.apply(missingTv, missingTv.getText(), true);
            } else {
                missingTv.setVisibility(GONE);
            }

            if (it.prStarted) {
                progRow.setVisibility(VISIBLE);
                GradientDrawable tb = new GradientDrawable();
                tb.setColor(dark ? 0x2BFFFFFF : 0x241C1915);
                tb.setCornerRadius(dp(2));
                progTrack.setBackground(tb);
                GradientDrawable fb = new GradientDrawable();
                fb.setCornerRadius(dp(2));
                fb.setColor(it.prDone
                        ? (dark ? 0xFF6AD2A0 : 0xFF1F8A5B)
                        : (dark ? 0xFFDFC487 : 0xFFB58D46));
                progFill.setBackground(fb);
                final float frac = Math.max(0.03f, Math.min(1f, it.prPct / 100f));
                progTrack.post(() -> {
                    int w = progTrack.getWidth();
                    if (w > 0) {
                        ViewGroup.LayoutParams lp = progFill.getLayoutParams();
                        lp.width = Math.max(dp(3), Math.round(w * frac));
                        progFill.setLayoutParams(lp);
                    }
                });
                String pgTxt = it.prPage > 0
                        ? (ur ? (it.prTotal > 0 ? "صفحہ " + it.prPage + " / " + it.prTotal : "صفحہ " + it.prPage)
                              : (it.prTotal > 0 ? "p. " + it.prPage + " / " + it.prTotal : "p. " + it.prPage))
                        : (Math.round(it.prPct) + "%");
                progPageTv.setText("\u2066" + pgTxt + "\u2069");
                progPageTv.setTextColor(it.prDone ? (dark ? 0xFF6AD2A0 : 0xFF083830) : muted);
                MuFonts.apply(progPageTv, pgTxt, true);
            } else {
                progRow.setVisibility(GONE);
            }

            if (it.isKr) {
                moreBtn.setVisibility(VISIBLE);
                moreIco.setColor(muted);
                moreBtn.setBackground(MuFx.ovalRipple(accent));
                moreBtn.setOnClickListener(v -> openDetailsSheet(it));
            } else {
                moreBtn.setVisibility(GONE);
                moreBtn.setOnClickListener(null);
            }

            row.setOnClickListener(v -> openBook(it));
            applyEntranceStagger(wrap, position, lastAnimGen);
            lastAnimGen = animGeneration;
        }
    }

    // ---- Scanning Shimmer Skeleton ViewHolders ----
    private final class SkelCardVH extends RecyclerView.ViewHolder {
        final MuLibCover.ShimmerOverlay covSk;
        final View line1, line2;

        SkelCardVH(Context ctx) {
            super(new LinearLayout(ctx));
            LinearLayout col = (LinearLayout) itemView;
            col.setOrientation(LinearLayout.VERTICAL);
            col.setLayoutParams(new RecyclerView.LayoutParams(-1, -2));

            FrameLayout box = new FrameLayout(ctx) {
                @Override
                protected void onMeasure(int ws, int hs) {
                    int w = MeasureSpec.getSize(ws);
                    super.onMeasure(ws, MeasureSpec.makeMeasureSpec(Math.round(w * 1.5f), MeasureSpec.EXACTLY));
                }
            };
            covSk = new MuLibCover.ShimmerOverlay(ctx);
            box.addView(covSk, new LayoutParams(-1, -1));
            box.setClipToOutline(true);
            box.setOutlineProvider(new android.view.ViewOutlineProvider() {
                @Override public void getOutline(View v, android.graphics.Outline o) {
                    o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), dp(10));
                }
            });
            col.addView(box, new LinearLayout.LayoutParams(-1, -2));

            line1 = new View(ctx);
            LinearLayout.LayoutParams l1 = new LinearLayout.LayoutParams(-1, dp(11));
            l1.topMargin = dp(9);
            l1.setMarginEnd(dp(24));
            col.addView(line1, l1);

            line2 = new View(ctx);
            LinearLayout.LayoutParams l2 = new LinearLayout.LayoutParams(-1, dp(9));
            l2.topMargin = dp(6);
            l2.setMarginEnd(dp(56));
            col.addView(line2, l2);
        }

        void bind(boolean editorial) {
            covSk.configure(dark, false, ur);
            GradientDrawable d1 = new GradientDrawable();
            d1.setColor(dark ? 0xFF1A222E : 0xFFE6DFD1);
            d1.setCornerRadius(dp(6));
            line1.setBackground(d1);
            GradientDrawable d2 = new GradientDrawable();
            d2.setColor(dark ? 0xFF1A222E : 0xFFE6DFD1);
            d2.setCornerRadius(dp(6));
            line2.setBackground(d2);
        }
    }

    private final class SkelListVH extends RecyclerView.ViewHolder {
        final MuLibCover.ShimmerOverlay covSk;
        final View l1, l2;

        SkelListVH(Context ctx) {
            super(new LinearLayout(ctx));
            LinearLayout row = (LinearLayout) itemView;
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, dp(12), 0, dp(12));
            row.setLayoutParams(new RecyclerView.LayoutParams(-1, -2));

            FrameLayout box = new FrameLayout(ctx);
            covSk = new MuLibCover.ShimmerOverlay(ctx);
            box.addView(covSk, new LayoutParams(-1, -1));
            box.setClipToOutline(true);
            box.setOutlineProvider(new android.view.ViewOutlineProvider() {
                @Override public void getOutline(View v, android.graphics.Outline o) {
                    o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), dp(7));
                }
            });
            row.addView(box, new LinearLayout.LayoutParams(dp(54), dp(80)));

            LinearLayout col = new LinearLayout(ctx);
            col.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, -2, 1f);
            clp.setMarginStart(dp(14));
            l1 = new View(ctx);
            col.addView(l1, new LinearLayout.LayoutParams(dp(180), dp(12)));
            l2 = new View(ctx);
            LinearLayout.LayoutParams l2p = new LinearLayout.LayoutParams(dp(110), dp(10));
            l2p.topMargin = dp(8);
            col.addView(l2, l2p);
            row.addView(col, clp);
        }

        void bind() {
            itemView.setLayoutDirection(ur ? LAYOUT_DIRECTION_RTL : LAYOUT_DIRECTION_LTR);
            covSk.configure(dark, true, ur);
            GradientDrawable d1 = new GradientDrawable();
            d1.setColor(dark ? 0xFF1A222E : 0xFFE6DFD1);
            d1.setCornerRadius(dp(6));
            l1.setBackground(d1);
            GradientDrawable d2 = new GradientDrawable();
            d2.setColor(dark ? 0xFF1A222E : 0xFFE6DFD1);
            d2.setCornerRadius(dp(6));
            l2.setBackground(d2);
        }
    }

    // ---- Empty State ViewHolder ----
    private final class EmptyVH extends RecyclerView.ViewHolder {
        final FrameLayout icoBox;
        final MuLibIcons.IconView ico;
        final TextView titleTv;
        final TextView descTv;
        final LinearLayout ctaBtn;
        final MuLibIcons.IconView ctaLeadIco;
        final TextView ctaTv;
        final MuLibIcons.IconView ctaTrailIco;

        EmptyVH(Context ctx) {
            super(new LinearLayout(ctx));
            LinearLayout col = (LinearLayout) itemView;
            col.setOrientation(LinearLayout.VERTICAL);
            col.setGravity(Gravity.CENTER_HORIZONTAL);
            col.setPadding(dp(20), dp(52), dp(20), dp(40));
            col.setLayoutParams(new RecyclerView.LayoutParams(-1, -2));

            icoBox = new FrameLayout(ctx);
            ico = new MuLibIcons.IconView(ctx, MuLibIcons.BOOK_OPEN);
            icoBox.addView(ico, new LayoutParams(dp(30), dp(30), Gravity.CENTER));
            col.addView(icoBox, new LinearLayout.LayoutParams(dp(66), dp(66)));

            titleTv = new TextView(ctx);
            titleTv.setTextSize(17.5f);
            titleTv.setTypeface(Typeface.DEFAULT_BOLD);
            titleTv.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-2, -2);
            tlp.topMargin = dp(16);
            col.addView(titleTv, tlp);

            descTv = new TextView(ctx);
            descTv.setTextSize(13.8f);
            descTv.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(-2, -2);
            dlp.topMargin = dp(6);
            dlp.bottomMargin = dp(18);
            col.addView(descTv, dlp);

            ctaBtn = new LinearLayout(ctx);
            ctaBtn.setOrientation(LinearLayout.HORIZONTAL);
            ctaBtn.setGravity(Gravity.CENTER_VERTICAL);
            ctaBtn.setPadding(dp(20), dp(12), dp(20), dp(12));
            ctaBtn.setClickable(true);

            ctaLeadIco = new MuLibIcons.IconView(ctx, MuLibIcons.REFRESH);
            LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(dp(16), dp(16));
            llp.setMarginEnd(dp(7));
            ctaBtn.addView(ctaLeadIco, llp);

            ctaTv = new TextView(ctx);
            ctaTv.setTextSize(14f);
            ctaTv.setTypeface(Typeface.DEFAULT_BOLD);
            ctaBtn.addView(ctaTv, new LinearLayout.LayoutParams(-2, -2));

            ctaTrailIco = new MuLibIcons.IconView(ctx, MuLibIcons.ARROW);
            LinearLayout.LayoutParams tlp2 = new LinearLayout.LayoutParams(dp(16), dp(16));
            tlp2.setMarginStart(dp(7));
            ctaBtn.addView(ctaTrailIco, tlp2);

            MuFx.pressable(ctaBtn, 0.95f);
            col.addView(ctaBtn, new LinearLayout.LayoutParams(-2, -2));
        }

        void bind() {
            int ink = dark ? 0xFFEEF3F8 : 0xFF1C1915;
            int muted = dark ? 0xFF94A1B0 : 0xFF575148;
            int accent = dark ? 0xFF7CC4FA : 0xFF0D4F45;
            int onAccent = dark ? 0xFF07243A : 0xFFFFFFFF;

            itemView.setLayoutDirection(ur ? LAYOUT_DIRECTION_RTL : LAYOUT_DIRECTION_LTR);
            GradientDrawable ibg = new GradientDrawable();
            ibg.setColor(dark ? 0xFF1B2430 : 0xFFEAE5D9);
            ibg.setCornerRadius(dp(22));
            icoBox.setBackground(ibg);
            ico.setColor(accent);

            GradientDrawable cbg = new GradientDrawable();
            cbg.setColor(accent);
            cbg.setCornerRadius(dp(24));
            ctaBtn.setBackground(cbg);
            ctaTv.setTextColor(onAccent);
            ctaLeadIco.setColor(onAccent);
            ctaTrailIco.setColor(onAccent);
            ctaTrailIco.setRtlMirror(ur);

            String t, d, btn;
            if (!allItems.isEmpty()) {
                ico.setKind(MuLibIcons.SEARCH);
                t = ur ? "کوئی نتیجہ نہیں ملا" : "No results found";
                d = ur ? "کوئی اور لفظ یا ذریعہ آزما کر دیکھیں۔" : "Try another word or source.";
                btn = ur ? "فلٹر ہٹائیں" : "Clear filters";
                ctaLeadIco.setVisibility(GONE);
                ctaTrailIco.setVisibility(GONE);
                ctaBtn.setOnClickListener(v -> {
                    fireHaptic("tick");
                    srcFilter = "all";
                    setSearchOpen(false, false, true);
                    emitStateChanged();
                    rebuildList(true);
                });
            } else if (granted && !hasScanned && !scanning) {
                ico.setKind(MuLibIcons.PDF_DOC);
                t = ur ? "فون کی PDF فائلیں" : "PDFs on this phone";
                d = ur ? "ابھی تلاش نہیں ہوئیں۔" : "Not scanned yet.";
                btn = ur ? "ابھی تلاش کریں" : "Scan now";
                ctaLeadIco.setVisibility(VISIBLE);
                ctaTrailIco.setVisibility(GONE);
                ctaBtn.setOnClickListener(v -> {
                    fireHaptic("light");
                    emit("scan", new JSONObject());
                });
            } else if (granted && hasScanned) {
                ico.setKind(MuLibIcons.PDF_DOC);
                t = ur ? "کوئی PDF نہیں ملی" : "No PDFs found";
                d = ur ? "فون میں PDF فائلیں نہیں ملیں۔" : "There are no PDF files on this phone.";
                btn = ur ? "دوبارہ تلاش کریں" : "Scan again";
                ctaLeadIco.setVisibility(VISIBLE);
                ctaTrailIco.setVisibility(GONE);
                ctaBtn.setOnClickListener(v -> {
                    fireHaptic("light");
                    emit("scan", new JSONObject());
                });
            } else {
                ico.setKind(MuLibIcons.BOOK_OPEN);
                t = ur ? "ابھی کوئی کتاب نہیں" : "No books yet";
                d = ur ? "کسی بھی کتاب کا ڈاؤنلوڈ بٹن دبائیں، وہ یہاں آف لائن مل جائے گی۔"
                        : "Tap Download on any book and it will be here to read offline.";
                btn = ur ? "کتابیں دیکھیں" : "Browse books";
                ctaLeadIco.setVisibility(GONE);
                ctaTrailIco.setVisibility(VISIBLE);
                ctaBtn.setOnClickListener(v -> {
                    fireHaptic("light");
                    emitNavigate("catalogue");
                });
            }

            titleTv.setText(t);
            titleTv.setTextColor(ink);
            MuFonts.apply(titleTv, t, true);
            descTv.setText(d);
            descTv.setTextColor(muted);
            descTv.setLineSpacing(0f, ur ? 1.35f : 1.2f);
            MuFonts.apply(descTv, d, false);
            ctaTv.setText(btn);
            MuFonts.apply(ctaTv, btn, true);
        }
    }

    // ------------------------------------------------------------------
    // Micro-Animations, Haptics, Strings & Bridge Helpers
    // ------------------------------------------------------------------
    private void applyEntranceStagger(View v, int position, int prevGen) {
        if (!animateNextBind || prevGen == animGeneration || position > 10) {
            v.animate().cancel();
            v.setAlpha(1f);
            v.setTranslationY(0f);
            return;
        }
        v.animate().cancel();
        v.setAlpha(0f);
        v.setTranslationY(dp(14));
        long delay = Math.min(150L, Math.max(0, position - 1) * 22L);
        v.animate().alpha(1f).translationY(0f).setStartDelay(delay).setDuration(230L)
                .setInterpolator(new DecelerateInterpolator(1.6f)).start();
    }

    private void fireHaptic(String kind) {
        if (!hapticsOn) return;
        long now = System.currentTimeMillis();
        if (now - lastHapticAt < 40L) return;
        lastHapticAt = now;
        try {
            Context ctx = activity.getApplicationContext();
            boolean perm = ctx.checkSelfPermission("android.permission.VIBRATE") == PackageManager.PERMISSION_GRANTED;
            Vibrator vib = (Vibrator) ctx.getSystemService(Context.VIBRATOR_SERVICE);
            if (perm && vib != null && vib.hasVibrator()) {
                int ms = "confirm".equals(kind) ? 42 : ("light".equals(kind) ? 32 : 22);
                int amp = "confirm".equals(kind) ? 210 : ("light".equals(kind) ? 180 : 145);
                ms = Math.min(130, Math.round(ms * hapticDur));
                amp = Math.max(1, Math.min(255, Math.round(amp * hapticAmp)));
                if (Build.VERSION.SDK_INT >= 26) {
                    vib.vibrate(VibrationEffect.createOneShot(ms,
                            vib.hasAmplitudeControl() ? amp : VibrationEffect.DEFAULT_AMPLITUDE));
                } else {
                    //noinspection deprecation
                    vib.vibrate(ms);
                }
                return;
            }
            int code = "confirm".equals(kind) && Build.VERSION.SDK_INT >= 30
                    ? HapticFeedbackConstants.CONFIRM
                    : ("light".equals(kind) ? HapticFeedbackConstants.VIRTUAL_KEY : HapticFeedbackConstants.CLOCK_TICK);
            performHapticFeedback(code);
        } catch (Throwable ignored) { }
    }

    private void emit(String event, JSONObject payload) {
        if (bridge != null) bridge.emit(event, payload == null ? new JSONObject() : payload);
    }

    private void emitNavigate(String route) {
        try {
            JSONObject o = new JSONObject();
            o.put("route", route);
            emit("navigate", o);
        } catch (Throwable ignored) { }
    }

    private void emitStateChanged() {
        try {
            JSONObject o = new JSONObject();
            o.put("view", viewMode);
            o.put("sort", sortMode);
            o.put("src", srcFilter);
            o.put("query", query);
            emit("stateChanged", o);
        } catch (Throwable ignored) { }
    }

    private String strTitle() {
        return ur ? "لائبریری" : "Library";
    }

    private String srcLabel(String key) {
        if ("all".equals(key)) return ur ? "سب" : "All";
        if ("maktabah".equals(key)) return ur ? "مکتبہ" : "Maktabah";
        if ("whatsapp".equals(key)) return ur ? "واٹس ایپ" : "WhatsApp";
        if ("documents".equals(key)) return ur ? "دستاویزات" : "Documents";
        if ("download".equals(key)) return ur ? "ڈاؤنلوڈ" : "Downloads";
        if ("telegram".equals(key)) return ur ? "ٹیلیگرام" : "Telegram";
        return ur ? "دیگر" : "Other";
    }

    private String sortLabel(String key) {
        if ("recent".equals(key)) return ur ? "حال ہی میں پڑھی گئی" : "Recently Read";
        if ("name".equals(key)) return ur ? "نام" : "Name";
        if ("size".equals(key)) return ur ? "سائز" : "Size";
        return ur ? "تازہ ترین" : "Newest";
    }

    private String formatMeta(LibItem x, boolean withSize, String extraTail) {
        String sz = "\u2066" + formatBytes(x.size) + "\u2069";
        StringBuilder tail = new StringBuilder();
        if (withSize && x.size > 0) tail.append(sz);
        if (extraTail != null && !extraTail.isEmpty()) {
            if (tail.length() > 0) tail.append(" · ");
            tail.append(extraTail);
        }
        if (x.pages > 0) {
            String pg = ur ? (x.pages + " صفحات") : (x.pages == 1 ? "1 page" : (x.pages + " pages"));
            return tail.length() > 0 ? (pg + " · " + tail) : pg;
        }
        if (x.size > 0) {
            return (extraTail != null && !extraTail.isEmpty()) ? (sz + " · " + extraTail) : sz;
        }
        return extraTail == null ? "" : extraTail;
    }

    static String formatBytes(long n) {
        if (n <= 0L) return "0 B";
        if (n >= 1073741824L) return String.format(Locale.US, "%.1f GB", n / 1073741824.0);
        if (n >= 1048576L) return String.format(Locale.US, "%.1f MB", n / 1048576.0);
        if (n >= 1024L) return Math.round(n / 1024.0) + " KB";
        return n + " B";
    }

    private int dp(float v) {
        return Math.round(v * density);
    }
}
