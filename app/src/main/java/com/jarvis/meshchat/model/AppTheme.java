package com.jarvis.meshchat.model;

import android.graphics.Color;

/* JADX INFO: loaded from: classes.dex */
public class AppTheme {
    public static final AppTheme[] ALL = {new AppTheme("midnight", "Midnight Blue", true, "#0B1220", "#111B2E", "#17233B", "#38BDF8", "#082032", "#0C4A6E", "#1E293B", "#F8FAFC", "#94A3B8", "#23314A"), new AppTheme("terminal", "Emerald Terminal (Bitchat)", true, "#050B08", "#0A1610", "#0F2218", "#22C55E", "#041A0C", "#14532D", "#12261B", "#DCFCE7", "#86EFAC", "#1B3B28"), new AppTheme("amoled", "AMOLED Pitch Black", true, "#000000", "#0E0E10", "#18181B", "#60A5FA", "#08182E", "#1E3A8A", "#1F2937", "#FFFFFF", "#A1A1AA", "#27272A"), new AppTheme("sunset", "Sunset Purple", true, "#140B24", "#1E1236", "#281847", "#F472B6", "#2A081A", "#701A75", "#2E1A4A", "#FDF4FF", "#D8B4FE", "#3B2361"), new AppTheme("light", "Clean Light", false, "#F1F5F9", "#FFFFFF", "#FFFFFF", "#0284C7", "#FFFFFF", "#0284C7", "#E2E8F0", "#0F172A", "#475569", "#CBD5E1")};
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

    private AppTheme(String str, String str2, boolean z, String str3, String str4, String str5, String str6, String str7, String str8, String str9, String str10, String str11, String str12) {
        this.id = str;
        this.label = str2;
        this.isDark = z;
        this.bg = Color.parseColor(str3);
        this.surface = Color.parseColor(str4);
        this.card = Color.parseColor(str5);
        this.accent = Color.parseColor(str6);
        this.accentText = Color.parseColor(str7);
        this.bubbleOut = Color.parseColor(str8);
        this.bubbleIn = Color.parseColor(str9);
        this.textPrimary = Color.parseColor(str10);
        this.textSecondary = Color.parseColor(str11);
        this.divider = Color.parseColor(str12);
    }

    public static AppTheme byId(String str) {
        if (str != null) {
            for (AppTheme appTheme : ALL) {
                if (appTheme.id.equals(str)) {
                    return appTheme;
                }
            }
        }
        return ALL[0];
    }
}
