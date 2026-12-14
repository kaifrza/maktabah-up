package com.maktabah.kaif;

import android.content.Context;
import android.graphics.Typeface;
import android.widget.TextView;

/** Bundled Urdu fonts for the native screens: Amiri for interface text (Noto Nastaliq is used for sticky notes). */
final class MuFonts {
    private static Typeface amiri;
    private static boolean tried;

    private MuFonts() { }

    static boolean hasArabic(CharSequence t) {
        if (t == null) return false;
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if ((c >= 0x0600 && c <= 0x06FF) || (c >= 0x0750 && c <= 0x077F) || (c >= 0xFB50 && c <= 0xFDFF) || (c >= 0xFE70 && c <= 0xFEFF)) return true;
        }
        return false;
    }

    static synchronized Typeface amiri(Context c) {
        if (tried) return amiri;
        tried = true;
        try { amiri = Typeface.createFromAsset(c.getApplicationContext().getAssets(), "fonts/Amiri-Regular.ttf"); } catch (Throwable ignored) { amiri = null; }
        return amiri;
    }

    /** Arabic-script text gets Amiri (bold when asked); Latin text keeps whatever the view already has. */
    static void apply(TextView v, CharSequence t, boolean bold) {
        try {
            if (!hasArabic(t)) return;
            Typeface f = amiri(v.getContext());
            if (f != null) v.setTypeface(bold ? Typeface.create(f, Typeface.BOLD) : f);
        } catch (Throwable ignored) { }
    }

    private static Typeface noteFace;
    private static boolean noteTried;

    /** Face for sticky-note text: bundled Noto Nastaliq Urdu, else the phone's own Naskh, else null. */
    static synchronized Typeface noteFace(Context c) {
        if (noteTried) return noteFace;
        noteTried = true;
        String[] bundled = {"fonts/NotoNastaliqUrdu-Regular.ttf", "public/assets/fonts/NotoNastaliqUrdu-Regular.ttf", "public/assets/fonts/urdu-note.ttf", "public/fonts/urdu-note.ttf",
                "assets/fonts/urdu-note.ttf", "fonts/urdu-note.ttf", "public/assets/fonts/urdu-note.otf", "public/fonts/urdu-note.otf", "fonts/urdu-note.otf"};
        for (String a : bundled) {
            try { noteFace = Typeface.createFromAsset(c.getApplicationContext().getAssets(), a); return noteFace; } catch (Throwable ignored) { }
        }
        String[] sys = {"/system/fonts/NotoNaskhArabic-Regular.ttf", "/system/fonts/NotoNaskhArabicUI-Regular.ttf", "/system/fonts/NotoNastaliqUrdu-Regular.ttf"};
        for (String path : sys) {
            try {
                java.io.File f = new java.io.File(path);
                if (f.exists()) { noteFace = Typeface.createFromFile(f); return noteFace; }
            } catch (Throwable ignored) { }
        }
        return null;
    }

    /** Urdu note text gets the Urdu face and roomier lines (tall letters never overlap or clip); Latin text stays as it was. */
    static void applyNote(TextView t, CharSequence txt) {
        Typeface f = hasArabic(txt) ? noteFace(t.getContext()) : null;
        Typeface want = f != null ? f : Typeface.DEFAULT;
        Typeface cur = t.getTypeface();
        if (cur != want && !(f == null && cur == null)) t.setTypeface(want);
        t.setIncludeFontPadding(true);
        float mult = hasArabic(txt) ? 1.3f : 1.12f;
        if (Math.abs(t.getLineSpacingMultiplier() - mult) > 0.001f) t.setLineSpacing(0f, mult);
    }
}
