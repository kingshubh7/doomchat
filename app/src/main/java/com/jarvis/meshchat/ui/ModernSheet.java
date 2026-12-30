package com.jarvis.meshchat.ui;

import android.app.Activity;
import android.app.Dialog;
import android.content.DialogInterface;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.view.Window;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import com.jarvis.meshchat.model.AppTheme;
import java.util.List;

/* JADX INFO: loaded from: classes.dex */
public class ModernSheet {

    public static class Option {
        public final int accentColor;
        public final String badge;
        public final String icon;
        public final Runnable onClick;
        public final boolean selected;
        public final String subtitle;
        public final String title;

        public Option(String str, String str2, String str3, String str4, int i, boolean z, Runnable runnable) {
            this.icon = str;
            this.title = str2;
            this.subtitle = str3;
            this.badge = str4;
            this.accentColor = i;
            this.selected = z;
            this.onClick = runnable;
        }
    }

    public static void showOptions(Activity activity, AppTheme appTheme, String str, String str2, List<Option> list) {
        final Dialog dialog = new Dialog(activity);
        dialog.requestWindowFeature(1);
        LinearLayout linearLayoutMakeSheetContainer = makeSheetContainer(activity, appTheme);
        addHandle(activity, appTheme, linearLayoutMakeSheetContainer);
        TextView textView = new TextView(activity);
        textView.setText(str);
        textView.setTextColor(appTheme.textPrimary);
        textView.setTextSize(18.0f);
        textView.setTypeface(null, 1);
        linearLayoutMakeSheetContainer.addView(textView);
        int i = 0;
        if (str2 == null || str2.isEmpty()) {
            linearLayoutMakeSheetContainer.addView(spacer(activity, 12));
        } else {
            TextView textView2 = new TextView(activity);
            textView2.setText(str2);
            textView2.setTextColor(appTheme.textSecondary);
            textView2.setTextSize(12.5f);
            textView2.setPadding(0, UiUtils.dp(activity, 3.0f), 0, UiUtils.dp(activity, 12.0f));
            linearLayoutMakeSheetContainer.addView(textView2);
        }
        ScrollView scrollView = new ScrollView(activity);
        LinearLayout linearLayout = new LinearLayout(activity);
        linearLayout.setOrientation(1);
        scrollView.addView(linearLayout);
        for (final Option option : list) {
            LinearLayout linearLayout2 = new LinearLayout(activity);
            linearLayout2.setOrientation(i);
            linearLayout2.setGravity(16);
            linearLayout2.setPadding(UiUtils.dp(activity, 12.0f), UiUtils.dp(activity, 12.0f), UiUtils.dp(activity, 12.0f), UiUtils.dp(activity, 12.0f));
            linearLayout2.setBackground(UiUtils.roundRectStroke(option.selected ? alpha(option.accentColor, 0.16f) : appTheme.card, option.selected ? option.accentColor : alpha(option.accentColor, 0.25f), option.selected ? 1.6f : 1.0f, 16.0f, activity));
            TextView textView3 = new TextView(activity);
            textView3.setText(option.icon);
            textView3.setTextSize(18.0f);
            textView3.setGravity(17);
            textView3.setBackground(UiUtils.roundRect(alpha(option.accentColor, 0.2f), 12.0f, activity));
            LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(UiUtils.dp(activity, 42.0f), UiUtils.dp(activity, 42.0f));
            layoutParams.rightMargin = UiUtils.dp(activity, 12.0f);
            linearLayout2.addView(textView3, layoutParams);
            LinearLayout linearLayout3 = new LinearLayout(activity);
            linearLayout3.setOrientation(1);
            linearLayout3.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1.0f));
            TextView textView4 = new TextView(activity);
            textView4.setText(option.title + (option.selected ? "  ✓" : ""));
            textView4.setTextColor(appTheme.textPrimary);
            textView4.setTextSize(14.5f);
            textView4.setTypeface(null, 1);
            linearLayout3.addView(textView4);
            if (option.subtitle != null && !option.subtitle.isEmpty()) {
                TextView textView5 = new TextView(activity);
                textView5.setText(option.subtitle);
                textView5.setTextColor(appTheme.textSecondary);
                textView5.setTextSize(11.8f);
                textView5.setPadding(0, UiUtils.dp(activity, 2.0f), 0, 0);
                linearLayout3.addView(textView5);
            }
            linearLayout2.addView(linearLayout3);
            if (option.badge != null && !option.badge.isEmpty()) {
                TextView textView6 = new TextView(activity);
                textView6.setText(option.badge);
                textView6.setTextColor(option.accentColor);
                textView6.setTextSize(10.5f);
                textView6.setTypeface(null, 1);
                textView6.setPadding(UiUtils.dp(activity, 8.0f), UiUtils.dp(activity, 4.0f), UiUtils.dp(activity, 8.0f), UiUtils.dp(activity, 4.0f));
                textView6.setBackground(UiUtils.roundRect(alpha(option.accentColor, 0.16f), 10.0f, activity));
                LinearLayout.LayoutParams layoutParams2 = new LinearLayout.LayoutParams(-2, -2);
                layoutParams2.leftMargin = UiUtils.dp(activity, 6.0f);
                linearLayout2.addView(textView6, layoutParams2);
            }
            linearLayout2.setOnClickListener(new View.OnClickListener() { // from class: com.jarvis.meshchat.ui.ModernSheet.0
                @Override // android.view.View.OnClickListener
                public final void onClick(View view) {
                    ModernSheet.lambda$showOptions$0(dialog, option, view);
                }
            });
            LinearLayout.LayoutParams layoutParams3 = new LinearLayout.LayoutParams(-1, -2);
            layoutParams3.bottomMargin = UiUtils.dp(activity, 9.0f);
            linearLayout.addView(linearLayout2, layoutParams3);
            i = 0;
        }
        linearLayoutMakeSheetContainer.addView(scrollView, new LinearLayout.LayoutParams(-1, -2, 1.0f));
        TextView textView7 = new TextView(activity);
        textView7.setText(Lang.tr("Cancel", "रद्द करें"));
        textView7.setTextColor(appTheme.textSecondary);
        textView7.setTextSize(13.5f);
        textView7.setTypeface(null, 1);
        textView7.setGravity(17);
        textView7.setPadding(0, UiUtils.dp(activity, 12.0f), 0, UiUtils.dp(activity, 12.0f));
        textView7.setBackground(UiUtils.roundRectStroke(appTheme.card, appTheme.divider, 1.0f, 14.0f, activity));
        LinearLayout.LayoutParams layoutParams4 = new LinearLayout.LayoutParams(-1, -2);
        layoutParams4.topMargin = UiUtils.dp(activity, 6.0f);
        textView7.setOnClickListener(new View.OnClickListener() { // from class: com.jarvis.meshchat.ui.ModernSheet.1
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                dialog.dismiss();
            }
        });
        linearLayoutMakeSheetContainer.addView(textView7, layoutParams4);
        presentBottom(dialog, linearLayoutMakeSheetContainer);
    }

    static /* synthetic */ void lambda$showOptions$0(Dialog dialog, Option option, View view) {
        dialog.dismiss();
        if (option.onClick != null) {
            option.onClick.run();
        }
    }

    public static void showCustomSheet(Activity activity, AppTheme appTheme, String str, View view, String str2, int i, int i2, Runnable runnable) {
        showCustomSheet(activity, appTheme, str, view, str2, i, i2, runnable, null);
    }

    public static void showCustomSheet(Activity activity, AppTheme appTheme, String str, View view, String str2, int i, int i2, final Runnable runnable, final Runnable runnable2) {
        final Dialog dialog = new Dialog(activity);
        dialog.requestWindowFeature(1);
        final boolean[] zArr = {false};
        LinearLayout linearLayoutMakeSheetContainer = makeSheetContainer(activity, appTheme);
        addHandle(activity, appTheme, linearLayoutMakeSheetContainer);
        TextView textView = new TextView(activity);
        textView.setText(str);
        textView.setTextColor(appTheme.textPrimary);
        textView.setTextSize(18.0f);
        textView.setTypeface(null, 1);
        textView.setPadding(0, 0, 0, UiUtils.dp(activity, 10.0f));
        linearLayoutMakeSheetContainer.addView(textView);
        linearLayoutMakeSheetContainer.addView(view);
        LinearLayout linearLayout = new LinearLayout(activity);
        linearLayout.setOrientation(0);
        LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(-1, -2);
        layoutParams.topMargin = UiUtils.dp(activity, 14.0f);
        TextView textView2 = new TextView(activity);
        textView2.setText(Lang.tr("Cancel", "रद्द करें"));
        textView2.setTextColor(appTheme.textSecondary);
        textView2.setTextSize(14.0f);
        textView2.setTypeface(null, 1);
        textView2.setGravity(17);
        textView2.setPadding(0, UiUtils.dp(activity, 12.0f), 0, UiUtils.dp(activity, 12.0f));
        textView2.setBackground(UiUtils.roundRectStroke(appTheme.card, appTheme.divider, 1.0f, 14.0f, activity));
        textView2.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1.0f));
        textView2.setOnClickListener(new View.OnClickListener() { // from class: com.jarvis.meshchat.ui.ModernSheet.2
            @Override // android.view.View.OnClickListener
            public final void onClick(View view2) {
                ModernSheet.lambda$showCustomSheet$2(dialog, runnable2, view2);
            }
        });
        linearLayout.addView(textView2);
        linearLayout.addView(new View(activity), new LinearLayout.LayoutParams(UiUtils.dp(activity, 10.0f), 1));
        TextView textView3 = new TextView(activity);
        textView3.setText(str2);
        textView3.setTextColor(i2);
        textView3.setTextSize(14.0f);
        textView3.setTypeface(null, 1);
        textView3.setGravity(17);
        textView3.setPadding(0, UiUtils.dp(activity, 12.0f), 0, UiUtils.dp(activity, 12.0f));
        textView3.setBackground(UiUtils.roundRect(i, 14.0f, activity));
        textView3.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1.3f));
        textView3.setOnClickListener(new View.OnClickListener() { // from class: com.jarvis.meshchat.ui.ModernSheet.3
            @Override // android.view.View.OnClickListener
            public final void onClick(View view2) {
                ModernSheet.lambda$showCustomSheet$3(zArr, dialog, runnable, view2);
            }
        });
        linearLayout.addView(textView3);
        dialog.setOnCancelListener(new DialogInterface.OnCancelListener() { // from class: com.jarvis.meshchat.ui.ModernSheet.4
            @Override // android.content.DialogInterface.OnCancelListener
            public final void onCancel(DialogInterface dialogInterface) {
                ModernSheet.lambda$showCustomSheet$4(zArr, runnable2, dialogInterface);
            }
        });
        linearLayoutMakeSheetContainer.addView(linearLayout, layoutParams);
        presentBottom(dialog, linearLayoutMakeSheetContainer);
    }

    static /* synthetic */ void lambda$showCustomSheet$2(Dialog dialog, Runnable runnable, View view) {
        dialog.dismiss();
        if (runnable != null) {
            runnable.run();
        }
    }

    static /* synthetic */ void lambda$showCustomSheet$3(boolean[] zArr, Dialog dialog, Runnable runnable, View view) {
        zArr[0] = true;
        dialog.dismiss();
        if (runnable != null) {
            runnable.run();
        }
    }

    static /* synthetic */ void lambda$showCustomSheet$4(boolean[] zArr, Runnable runnable, DialogInterface dialogInterface) {
        if (zArr[0] || runnable == null) {
            return;
        }
        runnable.run();
    }

    private static LinearLayout makeSheetContainer(Activity activity, AppTheme appTheme) {
        LinearLayout linearLayout = new LinearLayout(activity);
        linearLayout.setOrientation(1);
        linearLayout.setPadding(UiUtils.dp(activity, 18.0f), UiUtils.dp(activity, 12.0f), UiUtils.dp(activity, 18.0f), UiUtils.dp(activity, 22.0f));
        GradientDrawable gradientDrawable = new GradientDrawable();
        gradientDrawable.setColor(appTheme.surface);
        float fDp = UiUtils.dp(activity, 24.0f);
        gradientDrawable.setCornerRadii(new float[]{fDp, fDp, fDp, fDp, 0.0f, 0.0f, 0.0f, 0.0f});
        linearLayout.setBackground(gradientDrawable);
        return linearLayout;
    }

    private static void addHandle(Activity activity, AppTheme appTheme, LinearLayout linearLayout) {
        View view = new View(activity);
        view.setBackground(UiUtils.roundRect(appTheme.divider, 4.0f, activity));
        LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(UiUtils.dp(activity, 42.0f), UiUtils.dp(activity, 4.0f));
        layoutParams.gravity = 1;
        layoutParams.bottomMargin = UiUtils.dp(activity, 14.0f);
        linearLayout.addView(view, layoutParams);
    }

    private static void presentBottom(Dialog dialog, View view) {
        dialog.setContentView(view);
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(0));
            window.setGravity(80);
            window.setLayout(-1, -2);
            window.setSoftInputMode(16);
        }
        dialog.show();
    }

    private static View spacer(Activity activity, int i) {
        View view = new View(activity);
        view.setLayoutParams(new LinearLayout.LayoutParams(1, UiUtils.dp(activity, i)));
        return view;
    }

    public static int alpha(int i, float f) {
        return Color.argb(Math.round(f * 255.0f), Color.red(i), Color.green(i), Color.blue(i));
    }
}
