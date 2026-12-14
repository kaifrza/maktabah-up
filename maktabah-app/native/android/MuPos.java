package com.maktabah.kaif;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONObject;

/** Reading position of the book being read, written every time the reader pauses (not only when it is closed with Back). */
final class MuPos {
    private static final String PREFS = "kr_pos";

    private MuPos() { }

    private static SharedPreferences sp(Context c) { return c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE); }

    static void put(Context c, String key, int page, float frac, int total) {
        if (key == null || key.isEmpty() || page <= 0) return;
        try {
            JSONObject all = new JSONObject(sp(c).getString("pending", "{}"));
            JSONObject o = new JSONObject();
            o.put("page", page); o.put("frac", frac); o.put("total", total);
            all.put(key, o);
            sp(c).edit().putString("pending", all.toString()).apply();
        } catch (Throwable ignored) { }
    }

    /** Positions not yet handed to the web layer: {key: {page, frac, total}}. Clears the list. */
    static JSONObject take(Context c) {
        JSONObject all;
        try { all = new JSONObject(sp(c).getString("pending", "{}")); } catch (Throwable e) { all = new JSONObject(); }
        try { sp(c).edit().remove("pending").apply(); } catch (Throwable ignored) { }
        return all;
    }
}
