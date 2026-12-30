package com.jarvis.meshchat.ui;

import com.jarvis.meshchat.MeshApp;

/* JADX INFO: loaded from: classes.dex */
public class Lang {
    public static boolean isHindi() {
        MeshApp meshApp = MeshApp.get();
        return (meshApp == null || meshApp.prefs == null || !"hi".equals(meshApp.prefs.getAppLanguage())) ? false : true;
    }

    public static String tr(String str, String str2) {
        return isHindi() ? str2 : str;
    }
}
