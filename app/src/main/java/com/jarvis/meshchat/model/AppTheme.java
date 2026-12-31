package com.jarvis.meshchat.model;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Color;
import com.jarvis.meshchat.MeshApp;

/**
 * Simplified app theme system with exactly 3 user-selectable modes:
 * - "system": follows the phone's Dark / Light mode automatically
 * - "dark": always Dark
 * - "light": always Light
 */
public class AppTheme {
    public static final String MODE_SYSTEM = "system";
    public static final String MODE_DARK = "dark";
    public static final String MODE_LIGHT = "light";
    public static final String[] MODES = {MODE_SYSTEM, MODE_DARK, MODE_LIGHT};

    public static final AppTheme DARK = new AppTheme(
            MODE_DARK, "Dark", true,
            "#0B1220", "#111B2E", "#17233B",
            "#38BDF8", "#082032", "#0C4A6E", "#1E293B",
            "#F8FAFC", "#94A3B8", "#23314A");

    public static final AppTheme LIGHT = new AppTheme(
            MODE_LIGHT, "Light", false,
            "#F1F5F9", "#FFFFFF", "#FFFFFF",
            "#0284C7", "#FFFFFF", "#0284C7", "#E2E8F0",
            "#0F172A", "#475569", "#CBD5E1");

    public static final AppTheme[] ALL = {DARK, LIGHT};

    public final int accent;
    public final int accentText;
    public final int bg;
    public final int bubbleIn;
    public final int bubbleOut;
    public final int card;
    public final int divider;
    public final String id;
    public final boolean isDark;
    public final String label;
    public final int online = Color.parseColor("#22C55E");
    public final int sos = Color.parseColor("#EF4444");
    public final int surface;
    public final int textPrimary;
    public final int textSecondary;

    private AppTheme(String id, String label, boolean isDark, String bg, String surface, String card,
                     String accent, String accentText, String bubbleOut, String bubbleIn,
                     String textPrimary, String textSecondary, String divider) {
        this.id = id;
        this.label = label;
        this.isDark = isDark;
        this.bg = Color.parseColor(bg);
        this.surface = Color.parseColor(surface);
        this.card = Color.parseColor(card);
        this.accent = Color.parseColor(accent);
        this.accentText = Color.parseColor(accentText);
        this.bubbleOut = Color.parseColor(bubbleOut);
        this.bubbleIn = Color.parseColor(bubbleIn);
        this.textPrimary = Color.parseColor(textPrimary);
        this.textSecondary = Color.parseColor(textSecondary);
        this.divider = Color.parseColor(divider);
    }

    public static boolean isSystemDark(Context ctx) {
        if (ctx == null) {
            return true;
        }
        int uiMode = ctx.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return uiMode == Configuration.UI_MODE_NIGHT_YES;
    }

    public static String normalizeMode(String raw) {
        if (MODE_LIGHT.equals(raw)) {
            return MODE_LIGHT;
        }
        if (MODE_DARK.equals(raw) || "midnight".equals(raw) || "terminal".equals(raw)
                || "amoled".equals(raw) || "sunset".equals(raw)) {
            return MODE_DARK;
        }
        return MODE_SYSTEM;
    }

    public static AppTheme byId(String modeOrId) {
        String mode = normalizeMode(modeOrId);
        if (MODE_LIGHT.equals(mode)) {
            return LIGHT;
        }
        if (MODE_DARK.equals(mode)) {
            return DARK;
        }
        return isSystemDark(MeshApp.get()) ? DARK : LIGHT;
    }
}
