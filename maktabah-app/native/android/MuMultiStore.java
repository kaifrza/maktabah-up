package com.maktabah.kaif;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;

/** Disk state of the multi-window reader: the book catalogue (written by the web layer), the open session, and reading progress. */
final class MuMultiStore {
    private static final String PREFS = "kr_multi";
    private static final String CAT_FILE = "multi_catalog.json";

    private MuMultiStore() { }

    private static SharedPreferences sp(Context c) { return c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE); }

    static void writeCatalog(Context c, String json) {
        try (FileOutputStream o = new FileOutputStream(new File(c.getFilesDir(), CAT_FILE))) {
            o.write(json.getBytes(StandardCharsets.UTF_8));
        } catch (Throwable ignored) { }
    }

    /** {lang, theme, dim, keepAwake, items:[{t, a, k, id | p}]} - never null. */
    static JSONObject catalog(Context c) {
        try (FileInputStream in = new FileInputStream(new File(c.getFilesDir(), CAT_FILE))) {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            return new JSONObject(new String(bo.toByteArray(), StandardCharsets.UTF_8));
        } catch (Throwable e) {
            return new JSONObject();
        }
    }

    /** {panes:[{path,title,key,page,frac,total}], mode:-1|0|1, r1, r2, focus} - never null. */
    static JSONObject session(Context c) {
        try { return new JSONObject(sp(c).getString("session", "{}")); } catch (Throwable e) { return new JSONObject(); }
    }

    static void saveSession(Context c, JSONObject s) {
        try { sp(c).edit().putString("session", s.toString()).apply(); } catch (Throwable ignored) { }
    }

    static int sessionCount(Context c) {
        JSONArray a = session(c).optJSONArray("panes");
        return a == null ? 0 : a.length();
    }

    /** Remember the pages read (key -> page/frac/total); the web layer collects them the next time it is shown. */
    static void putProgress(Context c, String key, int page, float frac, int total) {
        if (key == null || key.isEmpty() || page <= 0) return;
        try {
            JSONObject all = new JSONObject(sp(c).getString("progress", "{}"));
            JSONObject o = new JSONObject();
            o.put("page", page); o.put("frac", frac); o.put("total", total);
            all.put(key, o);
            sp(c).edit().putString("progress", all.toString()).apply();
        } catch (Throwable ignored) { }
    }

    static JSONObject takeProgress(Context c) {
        JSONObject all;
        try { all = new JSONObject(sp(c).getString("progress", "{}")); } catch (Throwable e) { all = new JSONObject(); }
        try { sp(c).edit().remove("progress").apply(); } catch (Throwable ignored) { }
        return all;
    }

    // ------------------------------------------------------------------ bookmarks + drawings of the books read here
    private static File annDir(Context c) {
        File d = new File(c.getFilesDir(), "multi_ann");
        if (!d.isDirectory()) d.mkdirs();
        return d;
    }

    private static String hash(String key) {
        try {
            byte[] d = java.security.MessageDigest.getInstance("MD5").digest(key.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : d) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Throwable e) { return Integer.toHexString(key.hashCode()); }
    }

    private static File annFile(Context c, String key) { return new File(annDir(c), hash(key) + ".json"); }

    private static java.util.Set<String> dirtyKeys(Context c) {
        try {
            JSONArray a = new JSONArray(sp(c).getString("annDirty", "[]"));
            java.util.LinkedHashSet<String> out = new java.util.LinkedHashSet<>();
            for (int i = 0; i < a.length(); i++) out.add(a.optString(i));
            return out;
        } catch (Throwable e) { return new java.util.LinkedHashSet<>(); }
    }

    private static void saveDirty(Context c, java.util.Set<String> k) {
        try { sp(c).edit().putString("annDirty", new JSONArray(k).toString()).apply(); } catch (Throwable ignored) { }
    }

    static boolean isDirty(Context c, String key) { return dirtyKeys(c).contains(key); }

    /** {m:[pages], h:"json array"} or null when nothing is stored for the book. */
    static JSONObject getAnnots(Context c, String key) {
        if (key == null || key.isEmpty()) return null;
        File f = annFile(c, key);
        if (!f.isFile()) return null;
        try (FileInputStream in = new FileInputStream(f)) {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            return new JSONObject(new String(bo.toByteArray(), StandardCharsets.UTF_8));
        } catch (Throwable e) { return null; }
    }

    /** Stores marks + highlights of a book. fromWeb = a copy of what the web layer holds (not a pending change). */
    static void putAnnots(Context c, String key, JSONArray marks, String hl, boolean fromWeb) {
        if (key == null || key.isEmpty()) return;
        File f = annFile(c, key);
        boolean empty = (marks == null || marks.length() == 0) && (hl == null || hl.isEmpty() || "[]".equals(hl));
        try {
            if (fromWeb && isDirty(c, key)) return;          // an unread change made here is newer than the web copy
            if (empty && fromWeb) { if (f.isFile()) f.delete(); return; }
            JSONObject o = new JSONObject();
            o.put("m", marks == null ? new JSONArray() : marks);
            o.put("h", hl == null || hl.isEmpty() ? "[]" : hl);
            File tmp = new File(f.getPath() + ".tmp");
            try (FileOutputStream out = new FileOutputStream(tmp)) { out.write(o.toString().getBytes(StandardCharsets.UTF_8)); }
            if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f); }
            if (!fromWeb) {
                java.util.Set<String> d = dirtyKeys(c);
                d.add(key);
                saveDirty(c, d);
            }
        } catch (Throwable ignored) { }
    }

    /** The books changed here since the web layer last collected: {key: {m:[...], h:"json"}}. Clears the pending list. */
    static JSONObject takeAnnots(Context c) {
        JSONObject out = new JSONObject();
        java.util.Set<String> d = dirtyKeys(c);
        for (String k : d) {
            JSONObject a = getAnnots(c, k);
            if (a != null) { try { out.put(k, a); } catch (Throwable ignored) { } }
        }
        saveDirty(c, new java.util.LinkedHashSet<String>());
        return out;
    }

    // ------------------------------------------------------------------ reader look chosen in the multi window
    static void putUi(Context c, String theme, float dim, boolean keepAwake) {
        try {
            JSONObject o = new JSONObject();
            o.put("theme", theme); o.put("dim", dim); o.put("keepAwake", keepAwake);
            sp(c).edit().putString("ui", o.toString()).putBoolean("uiDirty", true).apply();
        } catch (Throwable ignored) { }
    }

    /** The look set here and not yet collected by the web layer, or null. */
    static JSONObject pendingUi(Context c) {
        try {
            if (!sp(c).getBoolean("uiDirty", false)) return null;
            return new JSONObject(sp(c).getString("ui", "{}"));
        } catch (Throwable e) { return null; }
    }

    static JSONObject takeUi(Context c) {
        JSONObject o = pendingUi(c);
        try { sp(c).edit().putBoolean("uiDirty", false).apply(); } catch (Throwable ignored) { }
        return o;
    }

    /** The multi window was left with the back arrow: the web layer should show the Library screen. */
    static void setGoLibrary(Context c, boolean v) {
        try { sp(c).edit().putBoolean("goLibrary", v).apply(); } catch (Throwable ignored) { }
    }

    static boolean takeGoLibrary(Context c) {
        boolean v = false;
        try { v = sp(c).getBoolean("goLibrary", false); sp(c).edit().putBoolean("goLibrary", false).apply(); } catch (Throwable ignored) { }
        return v;
    }
}
