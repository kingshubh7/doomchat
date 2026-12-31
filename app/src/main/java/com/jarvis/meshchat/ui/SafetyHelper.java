package com.jarvis.meshchat.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.widget.Toast;
import com.jarvis.meshchat.MeshApp;
import java.util.List;
import java.util.Locale;

/**
 * Google Play UGC Safety & Legal helper:
 * - First-launch Terms of Use / Community Rules upfront consent dialog
 * - In-app reporting for abusive peers or specific messages (saved locally + optional share/email)
 * - Viewer / export / clear for local safety reports
 */
public class SafetyHelper {
    public static final String PRIVACY_POLICY_URL = "https://github.com/kingshubh7/doomchat/blob/main/PRIVACY_POLICY.md";
    public static final String REPORT_ISSUES_URL = "https://github.com/kingshubh7/doomchat/issues";

    private static final String[] REPORT_REASONS_EN = {
            "Harassment or Bullying",
            "Spam or Scam",
            "Hate Speech or Threats",
            "Inappropriate / Explicit Content",
            "Impersonation",
            "Other"
    };

    private static final String[] REPORT_REASONS_HI = {
            "परेशान करना / धमकी",
            "स्पैम या स्कैम",
            "नफ़रत फैलाने वाली भाषा",
            "अनुचित / आपत्तिजनक सामग्री",
            "फ़र्ज़ी पहचान (Impersonation)",
            "अन्य"
    };

    public static void showTermsDialog(Activity activity, boolean requireDecision, Runnable onAccepted) {
        final MeshApp app = MeshApp.get();
        String title = Lang.tr("Terms of Use & Community Rules", "उपयोग की शर्तें और समुदाय के नियम");
        String body = Lang.tr(
                "Before chatting on DoomChat, please agree to these rules:\n\n"
                        + "• No harassment, bullying, threats, hate speech, spam, scams, or illegal/explicit abuse.\n"
                        + "• You can Block or Report any peer or message anytime from the chat 3-dot menu, message long-press, or Peers tab.\n"
                        + "• Manage or unblock peers in Settings → Blocked Peers.\n"
                        + "• Privacy: No central server. Chats and keys stay strictly on your phone.\n"
                        + "• Encryption: Private DMs & locked channels are E2EE (AES-256-GCM). Local LAN calls, Walkie-Talkie & LAN file share are currently unencrypted.\n\n"
                        + "By tapping 'Agree & Continue', you accept the Terms of Use and Privacy Policy.",
                "DoomChat इस्तेमाल करने से पहले कृपया इन नियमों से सहमत हों:\n\n"
                        + "• किसी को परेशान करना, धमकी देना, नफ़रत फैलाना, स्पैम, स्कैम या गैर-कानूनी/आपत्तिजनक सामग्री भेजना सख़्त मना है।\n"
                        + "• आप किसी भी पीयर या मैसेज को चैट के 3-डॉट मेनू, मैसेज लॉन्ग-प्रेस या Peers टैब से कभी भी ब्लॉक या रिपोर्ट कर सकते हैं।\n"
                        + "• ब्लॉक किए गए पीयर्स Settings → Blocked Peers में दिखेंगे।\n"
                        + "• प्राइवेसी: कोई सेंट्रल सर्वर नहीं है; डेटा सिर्फ़ आपके फ़ोन में रहता है।\n"
                        + "• एन्क्रिप्शन: DM और लॉक्ड चैनल E2EE (AES-256-GCM) हैं; लोकल LAN कॉल, वॉकी-टॉकी व LAN शेयर अभी अनएन्क्रिप्टेड हैं।");
        AlertDialog.Builder b = new AlertDialog.Builder(activity)
                .setTitle(title)
                .setMessage(body)
                .setCancelable(!requireDecision)
                .setNeutralButton(Lang.tr("Privacy Policy", "प्राइवेसी पॉलिसी"), (d, w) -> {
                    openUrl(activity, PRIVACY_POLICY_URL);
                    if (requireDecision) {
                        showTermsDialog(activity, true, onAccepted);
                    }
                });
        if (requireDecision) {
            b.setPositiveButton(Lang.tr("Agree & Continue", "सहमत हूँ और आगे बढ़ें"), (d, w) -> {
                app.prefs.setAcceptedTerms(true);
                if (onAccepted != null) {
                    onAccepted.run();
                }
            });
            b.setNegativeButton(Lang.tr("Decline", "अस्वीकार करें"), (d, w) -> activity.finish());
        } else {
            b.setPositiveButton(Lang.tr("Close", "बंद करें"), null);
        }
        b.show();
    }

    public static void showReportDialog(Activity activity, String peerId, String peerName,
                                        String convId, String messageId, String snippet,
                                        Runnable onAfterBlock) {
        final String safeName = (peerName == null || peerName.isEmpty()) ? peerId : peerName;
        final String[] reasons = Lang.isHindi() ? REPORT_REASONS_HI : REPORT_REASONS_EN;
        new AlertDialog.Builder(activity)
                .setTitle(Lang.tr("Report " + safeName, safeName + " की रिपोर्ट करें"))
                .setItems(reasons, (d, idx) -> {
                    String reason = REPORT_REASONS_EN[idx];
                    String cleanSnippet = snippet == null ? "" : snippet.trim();
                    if (cleanSnippet.length() > 220) {
                        cleanSnippet = cleanSnippet.substring(0, 220) + "...";
                    }
                    final MeshApp app = MeshApp.get();
                    String reportId = app.db.saveSafetyReport(
                            peerId, safeName, convId, messageId, reason, cleanSnippet);
                    final String summaryText = "DoomChat Safety Report #" + reportId + "\n"
                            + "Peer: " + safeName + " (" + (peerId == null ? "" : peerId) + ")\n"
                            + "Conversation: " + (convId == null ? "" : convId) + "\n"
                            + "Reason: " + reason + "\n"
                            + (cleanSnippet.isEmpty() ? "" : "Snippet: " + cleanSnippet + "\n");
                    AlertDialog.Builder done = new AlertDialog.Builder(activity)
                            .setTitle(Lang.tr("Report Saved Locally", "रिपोर्ट सेव हो गई"))
                            .setMessage(Lang.tr(
                                    "Saved on your device (Settings → Safety & Legal → Local Safety Reports). "
                                            + "Because DoomChat has no central server, you can also block this peer now or share the report.",
                                    "रिपोर्ट आपके फ़ोन में सेव हो गई है (Settings → Safety & Legal)। "
                                            + "चूँकि DoomChat में कोई सेंट्रल सर्वर नहीं है, आप इस पीयर को अभी ब्लॉक कर सकते हैं या रिपोर्ट शेयर कर सकते हैं।"))
                            .setNeutralButton(Lang.tr("Share Report", "रिपोर्ट शेयर करें"), (d2, w2) -> shareText(activity, "DoomChat Safety Report", summaryText))
                            .setNegativeButton(Lang.tr("Done", "ठीक है"), null);
                    if (peerId != null && !peerId.isEmpty() && !peerId.equals(app.prefs.getNodeId())) {
                        done.setPositiveButton(Lang.tr("Report & Block", "ब्लॉक भी करें"), (d2, w2) -> {
                            app.router.setPeerBlocked(peerId, safeName, true);
                            Toast.makeText(activity, Lang.tr(safeName + " blocked", safeName + " ब्लॉक हो गया"), Toast.LENGTH_SHORT).show();
                            if (onAfterBlock != null) {
                                onAfterBlock.run();
                            }
                        });
                    }
                    done.show();
                })
                .setNegativeButton(Lang.tr("Cancel", "रद्द करें"), null)
                .show();
    }

    public static void showLocalReportsDialog(Activity activity, Runnable onChanged) {
        final MeshApp app = MeshApp.get();
        List<String> reports = app.db.getSafetyReports(50);
        if (reports.isEmpty()) {
            new AlertDialog.Builder(activity)
                    .setTitle(Lang.tr("Local Safety Reports", "लोकल सेफ़्टी रिपोर्ट्स"))
                    .setMessage(Lang.tr(
                            "No safety reports saved yet. You can report any peer or message from a chat or the Peers tab.",
                            "अभी कोई सेफ़्टी रिपोर्ट नहीं है। आप किसी भी चैट या Peers टैब से रिपोर्ट कर सकते हैं।"))
                    .setPositiveButton(Lang.tr("OK", "ठीक है"), null)
                    .show();
            return;
        }
        StringBuilder sb = new StringBuilder();
        for (String r : reports) {
            sb.append(r).append("\n\n");
        }
        final String fullText = sb.toString().trim();
        new AlertDialog.Builder(activity)
                .setTitle(Lang.tr("Local Safety Reports (" + reports.size() + ")", "लोकल सेफ़्टी रिपोर्ट्स (" + reports.size() + ")"))
                .setMessage(fullText)
                .setPositiveButton(Lang.tr("Share All", "शेयर करें"), (d, w) -> shareText(activity, "DoomChat Safety Reports", fullText))
                .setNeutralButton(Lang.tr("Clear All", "सभी हटाएँ"), (d, w) -> {
                    app.db.clearSafetyReports();
                    Toast.makeText(activity, Lang.tr("Reports cleared", "रिपोर्ट्स हटाई गईं"), Toast.LENGTH_SHORT).show();
                    if (onChanged != null) {
                        onChanged.run();
                    }
                })
                .setNegativeButton(Lang.tr("Close", "बंद करें"), null)
                .show();
    }

    public static void openUrl(Activity activity, String url) {
        try {
            activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Exception e) {
            Toast.makeText(activity, String.format(Locale.US, "Open in browser: %s", url), Toast.LENGTH_LONG).show();
        }
    }

    private static void shareText(Activity activity, String subject, String text) {
        try {
            Intent i = new Intent(Intent.ACTION_SEND);
            i.setType("text/plain");
            i.putExtra(Intent.EXTRA_SUBJECT, subject);
            i.putExtra(Intent.EXTRA_TEXT, text);
            activity.startActivity(Intent.createChooser(i, subject));
        } catch (Exception e) {
            Toast.makeText(activity, Lang.tr("No app available to share", "शेयर करने के लिए ऐप नहीं मिला"), Toast.LENGTH_SHORT).show();
        }
    }
}
