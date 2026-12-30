package com.jarvis.meshchat.ui;

import android.app.Activity;
import android.hardware.biometrics.BiometricPrompt;
import android.os.Build;
import android.os.CancellationSignal;
import android.text.InputFilter;
import android.text.InputType;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import com.jarvis.meshchat.MeshApp;
import com.jarvis.meshchat.model.AppTheme;

/**
 * Individual chat lock helper with biometric prompt, PBKDF2 PIN verification,
 * and brute-force lockout cooldown feedback.
 */
public class ChatLockHelper {

    public static void ensurePinAndLock(Activity activity, String convId, Runnable onDone) {
        MeshApp app = MeshApp.get();
        if (!app.prefs.hasChatLockPin()) {
            showSetPinDialog(activity, () -> {
                app.prefs.setChatLocked(convId, true);
                Toast.makeText(activity, Lang.tr("Chat locked!", "चैट लॉक हो गई!"), Toast.LENGTH_SHORT).show();
                if (onDone != null) {
                    onDone.run();
                }
            });
            return;
        }
        app.prefs.setChatLocked(convId, true);
        Toast.makeText(activity, Lang.tr("Chat moved to Locked Chats!", "चैट लॉक की गई चैट्स में चली गई!"), Toast.LENGTH_SHORT).show();
        if (onDone != null) {
            onDone.run();
        }
    }

    public static void showSetPinDialog(Activity activity, Runnable onSaved) {
        AppTheme theme = AppTheme.byId(MeshApp.get().prefs.getThemeId());
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);

        TextView desc = new TextView(activity);
        desc.setText(Lang.tr(
                "This PIN is used only to open locked chats (the whole app stays unlocked).",
                "यह पिन केवल लॉक की गई चैट खोलने के लिए है (पूरी ऐप लॉक नहीं होगी)।"));
        desc.setTextColor(theme.textSecondary);
        desc.setTextSize(12.5f);
        desc.setPadding(0, 0, 0, UiUtils.dp(activity, 10));
        box.addView(desc);

        EditText pin1 = makePinInput(activity, theme, Lang.tr("Enter 4–6 digit PIN", "4–6 अंकों का पिन डालें"));
        EditText pin2 = makePinInput(activity, theme, Lang.tr("Confirm PIN", "पिन दोबारा डालें"));
        box.addView(pin1);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = UiUtils.dp(activity, 8);
        box.addView(pin2, lp);

        ModernSheet.showCustomSheet(
                activity, theme,
                Lang.tr("🔒 Set Chat Lock PIN", "🔒 चैट लॉक पिन सेट करें"),
                box,
                Lang.tr("Save PIN", "पिन सेव करें"),
                theme.accent, theme.accentText,
                () -> {
                    String a = pin1.getText().toString().trim();
                    String b = pin2.getText().toString().trim();
                    if (a.length() < 4) {
                        Toast.makeText(activity, Lang.tr("PIN must be at least 4 digits", "पिन कम से कम 4 अंकों का होना चाहिए"), Toast.LENGTH_SHORT).show();
                        return;
                    }
                    if (!a.equals(b)) {
                        Toast.makeText(activity, Lang.tr("PINs do not match", "दोनों पिन मेल नहीं खाते"), Toast.LENGTH_SHORT).show();
                        return;
                    }
                    MeshApp.get().prefs.setChatLockPin(a);
                    Toast.makeText(activity, Lang.tr("Chat Lock PIN saved!", "चैट लॉक पिन सेव हो गया!"), Toast.LENGTH_SHORT).show();
                    if (onSaved != null) {
                        onSaved.run();
                    }
                });
    }

    public static void verifyToUnlock(Activity activity, String title, Runnable onUnlocked) {
        MeshApp app = MeshApp.get();
        if (!app.prefs.hasChatLockPin()) {
            if (onUnlocked != null) {
                onUnlocked.run();
            }
            return;
        }
        long waitMs = app.prefs.getPinLockoutRemainingMs();
        if (waitMs > 0L) {
            long sec = (waitMs + 999L) / 1000L;
            Toast.makeText(activity,
                    Lang.tr("Too many wrong PINs. Wait " + sec + "s.", "कई गलत पिन। " + sec + " सेकंड प्रतीक्षा करें।"),
                    Toast.LENGTH_LONG).show();
            return;
        }
        if (Build.VERSION.SDK_INT >= 28 && app.prefs.isUseBiometricForChatLock()) {
            try {
                new BiometricPrompt.Builder(activity)
                        .setTitle(title)
                        .setSubtitle(Lang.tr("Unlock locked chat", "लॉक की गई चैट अनलॉक करें"))
                        .setNegativeButton(
                                Lang.tr("Use PIN", "पिन इस्तेमाल करें"),
                                activity.getMainExecutor(),
                                (d, w) -> showPinPrompt(activity, title, onUnlocked))
                        .build()
                        .authenticate(
                                new CancellationSignal(),
                                activity.getMainExecutor(),
                                new BiometricPrompt.AuthenticationCallback() {
                                    @Override
                                    public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult result) {
                                        activity.runOnUiThread(() -> {
                                            MeshApp.get().prefs.resetPinFailures();
                                            if (onUnlocked != null) {
                                                onUnlocked.run();
                                            }
                                        });
                                    }

                                    @Override
                                    public void onAuthenticationError(int errorCode, CharSequence errString) {
                                        if (errorCode != BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED
                                                && errorCode != BiometricPrompt.BIOMETRIC_ERROR_CANCELED) {
                                            activity.runOnUiThread(() -> showPinPrompt(activity, title, onUnlocked));
                                        }
                                    }
                                });
                return;
            } catch (Exception ignored) {
            }
        }
        showPinPrompt(activity, title, onUnlocked);
    }

    private static void showPinPrompt(Activity activity, String title, Runnable onUnlocked) {
        MeshApp app = MeshApp.get();
        long waitMs = app.prefs.getPinLockoutRemainingMs();
        if (waitMs > 0L) {
            long sec = (waitMs + 999L) / 1000L;
            Toast.makeText(activity,
                    Lang.tr("Locked out. Wait " + sec + "s.", "लॉक हो गया। " + sec + " सेकंड प्रतीक्षा करें।"),
                    Toast.LENGTH_LONG).show();
            return;
        }
        AppTheme theme = AppTheme.byId(app.prefs.getThemeId());
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        EditText input = makePinInput(activity, theme, Lang.tr("Enter Chat Lock PIN", "चैट लॉक पिन डालें"));
        box.addView(input);

        ModernSheet.showCustomSheet(
                activity, theme,
                "🔒 " + title,
                box,
                Lang.tr("Unlock", "अनलॉक करें"),
                theme.accent, theme.accentText,
                () -> {
                    String entered = input.getText().toString().trim();
                    if (app.prefs.verifyChatLockPin(entered)) {
                        if (onUnlocked != null) {
                            onUnlocked.run();
                        }
                    } else {
                        long rem = app.prefs.getPinLockoutRemainingMs();
                        if (rem > 0L) {
                            long sec = (rem + 999L) / 1000L;
                            Toast.makeText(activity,
                                    Lang.tr("Incorrect PIN. Locked for " + sec + "s.", "गलत पिन! " + sec + " सेकंड के लिए लॉक।"),
                                    Toast.LENGTH_LONG).show();
                        } else {
                            Toast.makeText(activity, Lang.tr("Incorrect PIN", "गलत पिन!"), Toast.LENGTH_SHORT).show();
                        }
                    }
                });
    }

    private static EditText makePinInput(Activity activity, AppTheme theme, String hint) {
        EditText et = new EditText(activity);
        et.setHint(hint);
        et.setTextColor(theme.textPrimary);
        et.setHintTextColor(theme.textSecondary);
        et.setBackground(UiUtils.roundRectStroke(theme.card, theme.divider, 1.0f, 14.0f, activity));
        et.setPadding(UiUtils.dp(activity, 14), UiUtils.dp(activity, 12),
                UiUtils.dp(activity, 14), UiUtils.dp(activity, 12));
        et.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        et.setFilters(new InputFilter[]{new InputFilter.LengthFilter(6)});
        return et;
    }
}
