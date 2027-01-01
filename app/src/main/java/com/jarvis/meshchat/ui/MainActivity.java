package com.jarvis.meshchat.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.MotionEvent;
import android.view.View;
import android.view.Window;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import com.jarvis.meshchat.MeshApp;
import com.jarvis.meshchat.call.WalkieTalkieEngine;
import com.jarvis.meshchat.data.MeshDatabase;
import com.jarvis.meshchat.mesh.MeshRouter;
import com.jarvis.meshchat.mesh.MeshService;
import com.jarvis.meshchat.mesh.TorMeshTransport;
import com.jarvis.meshchat.model.AppTheme;
import com.jarvis.meshchat.model.Channel;
import com.jarvis.meshchat.model.ChatMessage;
import com.jarvis.meshchat.model.Peer;
import com.jarvis.meshchat.share.ShareActivity;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/* JADX INFO: loaded from: classes.dex */
public class MainActivity extends Activity implements MeshRouter.MeshListener {
    private static final int REQ_PERMS = 2001;
    private static final int REQ_PTT_AUDIO = 2003;
    private static final int REQ_RINGTONE = 2002;
    private static final int TAB_CHANNELS = 1;
    private static final int TAB_CHATS = 0;
    private static final int TAB_PEERS = 2;
    private static final int TAB_SETTINGS = 3;
    private MeshApp app;
    private LinearLayout bottomBar;
    private FrameLayout contentFrame;
    private TextView pttSpeakerStatus;
    private LinearLayout rootLayout;
    private TextView statusPill;
    private TextView peersModeText;
    private AppTheme theme;
    private TextView titleView;
    private WalkieTalkieEngine walkieEngine;
    private int currentTab = 0;
    private TextView[] tabButtons = new TextView[4];

    private interface BoolCb {
        void onChange(boolean z);
    }

    @Override // android.app.Activity
    protected void onCreate(Bundle bundle) {
        super.onCreate(bundle);
        this.app = MeshApp.get();
        this.theme = AppTheme.byId(this.app.prefs.getThemeId());
        this.walkieEngine = new WalkieTalkieEngine(this, new WalkieTalkieEngine.StatusListener() { // from class: com.jarvis.meshchat.ui.MainActivity.62
            @Override // com.jarvis.meshchat.call.WalkieTalkieEngine.StatusListener
            public final void onSpeakerChanged(String str) {
                MainActivity.this.m214lambda$onCreate$0$comjarvismeshchatuiMainActivity(str);
            }
        });
        buildShell();
        if (!this.app.prefs.hasAcceptedTerms()) {
            SafetyHelper.showTermsDialog(this, true, () -> {
                requestMeshPermissions();
                renderTab(this.currentTab);
            });
        } else {
            requestMeshPermissions();
        }
        renderTab(this.currentTab);
    }

    /* JADX INFO: renamed from: lambda$onCreate$0$com-jarvis-meshchat-ui-MainActivity, reason: not valid java name */
    /* synthetic */ void m214lambda$onCreate$0$comjarvismeshchatuiMainActivity(String str) {
        if (this.pttSpeakerStatus != null) {
            if (str == null || str.isEmpty()) {
                this.pttSpeakerStatus.setText(this.walkieEngine.isListening() ? "🟢 Listening on Hotspot Radio (UDP 45682)" : "Radio OFF — turn ON to hear live voice");
                this.pttSpeakerStatus.setTextColor(this.theme.textSecondary);
            } else {
                this.pttSpeakerStatus.setText("🔊 Speaking LIVE: " + str);
                this.pttSpeakerStatus.setTextColor(this.theme.online);
            }
        }
    }

    @Override // android.app.Activity
    protected void onDestroy() {
        if (this.walkieEngine != null) {
            this.walkieEngine.stopListening();
        }
        super.onDestroy();
    }

    @Override // android.app.Activity
    protected void onResume() {
        super.onResume();
        this.app.router.addListener(this);
        this.theme = AppTheme.byId(this.app.prefs.getThemeId());
        updateChromeColors();
        renderTab(this.currentTab);
        updateStatusPill(this.app.router.getStatusSummary());
        if (this.app.prefs.hasAcceptedTerms() && this.app.prefs.isMeshRunning() && !MeshService.isRunning()) {
            if (Build.VERSION.SDK_INT < 34 || checkSelfPermission("android.permission.BLUETOOTH_CONNECT") == 0 || checkSelfPermission("android.permission.BLUETOOTH_SCAN") == 0 || checkSelfPermission("android.permission.BLUETOOTH_ADVERTISE") == 0) {
                MeshService.startService(this);
            }
        }
    }

    private boolean pttPressed = false;
    private final android.os.Handler uiRefreshHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private boolean refreshScheduled = false;

    private void scheduleTabRefresh() {
        if (this.pttPressed || this.refreshScheduled) {
            return;
        }
        this.refreshScheduled = true;
        this.uiRefreshHandler.postDelayed(() -> {
            this.refreshScheduled = false;
            if (!this.pttPressed) {
                renderTab(this.currentTab);
            }
        }, 350L);
    }

    @Override // android.app.Activity
    protected void onPause() {
        this.pttPressed = false;
        if (this.walkieEngine != null) {
            this.walkieEngine.stopTransmit();
        }
        this.uiRefreshHandler.removeCallbacksAndMessages(null);
        this.refreshScheduled = false;
        this.app.router.removeListener(this);
        super.onPause();
    }

    private void requestMeshPermissions() {
        ArrayList arrayList = new ArrayList();
        if (Build.VERSION.SDK_INT >= 31) {
            addIfMissing(arrayList, "android.permission.BLUETOOTH_SCAN");
            addIfMissing(arrayList, "android.permission.BLUETOOTH_ADVERTISE");
            addIfMissing(arrayList, "android.permission.BLUETOOTH_CONNECT");
        } else {
            addIfMissing(arrayList, "android.permission.ACCESS_FINE_LOCATION");
        }
        if (Build.VERSION.SDK_INT >= 33) {
            addIfMissing(arrayList, "android.permission.POST_NOTIFICATIONS");
        }
        if (!arrayList.isEmpty()) {
            requestPermissions((String[]) arrayList.toArray(new String[0]), REQ_PERMS);
        } else {
            MeshService.startService(this);
        }
    }

    private void addIfMissing(List<String> list, String str) {
        if (checkSelfPermission(str) != 0) {
            list.add(str);
        }
    }

    @Override // android.app.Activity
    public void onRequestPermissionsResult(int i, String[] strArr, int[] iArr) {
        super.onRequestPermissionsResult(i, strArr, iArr);
        if (i == REQ_PERMS) {
            MeshService.startService(this);
            updateStatusPill(this.app.router.getStatusSummary());
        } else if (i == REQ_PTT_AUDIO && iArr.length > 0 && iArr[0] == 0) {
            if (this.walkieEngine != null && !this.walkieEngine.isListening()) {
                this.walkieEngine.startListening();
            }
            Toast.makeText(this, Lang.tr("Mic enabled — hold button to talk!", "माइक चालू हो गया — बोलने के लिए बटन दबाए रखें!"), 0).show();
        }
    }

    private void buildShell() {
        this.rootLayout = new LinearLayout(this);
        this.rootLayout.setOrientation(1);
        LinearLayout linearLayout = new LinearLayout(this);
        linearLayout.setOrientation(0);
        linearLayout.setGravity(16);
        linearLayout.setPadding(UiUtils.dp(this, 16.0f), UiUtils.dp(this, 14.0f), UiUtils.dp(this, 14.0f), UiUtils.dp(this, 12.0f));
        linearLayout.setTag("topBar");
        LinearLayout linearLayout2 = new LinearLayout(this);
        linearLayout2.setOrientation(1);
        linearLayout2.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1.0f));
        this.titleView = new TextView(this);
        this.titleView.setText("DoomChat");
        this.titleView.setTextSize(22.0f);
        this.titleView.setTypeface(null, 1);
        linearLayout2.addView(this.titleView);
        this.statusPill = new TextView(this);
        this.statusPill.setText("● Scanning offline mesh...");
        this.statusPill.setTextSize(12.0f);
        this.statusPill.setPadding(0, UiUtils.dp(this, 2.0f), 0, 0);
        this.statusPill.setOnClickListener(new View.OnClickListener() { // from class: com.jarvis.meshchat.ui.MainActivity.71
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                MainActivity.this.m204lambda$buildShell$1$comjarvismeshchatuiMainActivity(view);
            }
        });
        linearLayout2.addView(this.statusPill);
        linearLayout.addView(linearLayout2);
        TextView textView = new TextView(this);
        textView.setText("⚡ Share");
        textView.setTextColor(this.theme.accentText);
        textView.setTextSize(12.0f);
        textView.setTypeface(null, 1);
        textView.setGravity(17);
        textView.setPadding(UiUtils.dp(this, 12.0f), UiUtils.dp(this, 8.0f), UiUtils.dp(this, 12.0f), UiUtils.dp(this, 8.0f));
        textView.setBackground(UiUtils.roundRect(this.theme.accent, 20.0f, this));
        textView.setOnClickListener(new View.OnClickListener() { // from class: com.jarvis.meshchat.ui.MainActivity.72
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                MainActivity.this.m205lambda$buildShell$2$comjarvismeshchatuiMainActivity(view);
            }
        });
        LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(-2, -2);
        layoutParams.rightMargin = UiUtils.dp(this, 8.0f);
        linearLayout.addView(textView, layoutParams);
        TextView textView2 = new TextView(this);
        textView2.setText("SOS");
        textView2.setTextColor(-1);
        textView2.setTextSize(12.0f);
        textView2.setTypeface(null, 1);
        textView2.setGravity(17);
        textView2.setPadding(UiUtils.dp(this, 14.0f), UiUtils.dp(this, 8.0f), UiUtils.dp(this, 14.0f), UiUtils.dp(this, 8.0f));
        textView2.setBackground(UiUtils.roundRect(this.theme.sos, 20.0f, this));
        textView2.setOnClickListener(new View.OnClickListener() { // from class: com.jarvis.meshchat.ui.MainActivity.73
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                MainActivity.this.m206lambda$buildShell$3$comjarvismeshchatuiMainActivity(view);
            }
        });
        linearLayout.addView(textView2);
        this.rootLayout.addView(linearLayout, new LinearLayout.LayoutParams(-1, -2));
        View view = new View(this);
        view.setTag("divider");
        this.rootLayout.addView(view, new LinearLayout.LayoutParams(-1, 1));
        this.contentFrame = new FrameLayout(this);
        this.rootLayout.addView(this.contentFrame, new LinearLayout.LayoutParams(-1, 0, 1.0f));
        View view2 = new View(this);
        view2.setTag("divider");
        this.rootLayout.addView(view2, new LinearLayout.LayoutParams(-1, 1));
        this.bottomBar = new LinearLayout(this);
        this.bottomBar.setOrientation(0);
        this.bottomBar.setPadding(UiUtils.dp(this, 4.0f), UiUtils.dp(this, 8.0f), UiUtils.dp(this, 4.0f), UiUtils.dp(this, 10.0f));
        String[] strArr = {"💬\nChats", "#\nChannels", "📡\nPeers", "⚙\nSettings"};
        for (int i = 0; i < 4; i++) {
            final int tabIdx = i;
            TextView textView3 = new TextView(this);
            textView3.setText(strArr[i]);
            textView3.setTextSize(12.0f);
            textView3.setGravity(17);
            textView3.setPadding(0, UiUtils.dp(this, 6.0f), 0, UiUtils.dp(this, 6.0f));
            textView3.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1.0f));
            textView3.setOnClickListener(new View.OnClickListener() { // from class: com.jarvis.meshchat.ui.MainActivity.74
                @Override // android.view.View.OnClickListener
                public final void onClick(View view3) {
                    MainActivity.this.m207lambda$buildShell$4$comjarvismeshchatuiMainActivity(tabIdx, view3);
                }
            });
            this.tabButtons[i] = textView3;
            this.bottomBar.addView(textView3);
        }
        this.rootLayout.addView(this.bottomBar, new LinearLayout.LayoutParams(-1, -2));
        setContentView(this.rootLayout);
        updateChromeColors();
    }

    /* JADX INFO: renamed from: lambda$buildShell$1$com-jarvis-meshchat-ui-MainActivity, reason: not valid java name */
    /* synthetic */ void m204lambda$buildShell$1$comjarvismeshchatuiMainActivity(View view) {
        this.app.router.sendHelloBeacon();
        MeshService.refreshTransports(this);
        Toast.makeText(this, "Mesh beacon sent & scanning refreshed!", 0).show();
    }

    /* JADX INFO: renamed from: lambda$buildShell$2$com-jarvis-meshchat-ui-MainActivity, reason: not valid java name */
    /* synthetic */ void m205lambda$buildShell$2$comjarvismeshchatuiMainActivity(View view) {
        startActivity(new Intent(this, (Class<?>) ShareActivity.class));
    }

    /* JADX INFO: renamed from: lambda$buildShell$3$com-jarvis-meshchat-ui-MainActivity, reason: not valid java name */
    /* synthetic */ void m206lambda$buildShell$3$comjarvismeshchatuiMainActivity(View view) {
        showSosDialog();
    }

    /* JADX INFO: renamed from: lambda$buildShell$4$com-jarvis-meshchat-ui-MainActivity, reason: not valid java name */
    /* synthetic */ void m207lambda$buildShell$4$comjarvismeshchatuiMainActivity(int i, View view) {
        this.currentTab = i;
        renderTab(i);
    }

    private void updateChromeColors() {
        UiUtils.applyEdgeToEdge(this, this.rootLayout, this.theme.isDark);
        this.rootLayout.setBackgroundColor(this.theme.bg);
        View viewFindViewWithTag = this.rootLayout.findViewWithTag("topBar");
        if (viewFindViewWithTag != null) {
            viewFindViewWithTag.setBackgroundColor(this.theme.surface);
        }
        this.titleView.setTextColor(this.theme.textPrimary);
        this.bottomBar.setBackgroundColor(this.theme.surface);
        for (int i = 0; i < this.rootLayout.getChildCount(); i++) {
            View childAt = this.rootLayout.getChildAt(i);
            if ("divider".equals(childAt.getTag())) {
                childAt.setBackgroundColor(this.theme.divider);
            }
        }
        updateTabHighlights();
    }

    private void updateTabHighlights() {
        String[] strArr = {"💬\n" + Lang.tr("Chats", "चैट्स"), "#\n" + Lang.tr("Channels", "चैनल"), "📡\n" + Lang.tr("Peers", "पीयर"), "⚙\n" + Lang.tr("Settings", "सेटिंग्स")};
        for (int i = 0; i < 4; i++) {
            this.tabButtons[i].setText(strArr[i]);
            int i2 = this.currentTab;
            TextView[] textViewArr = this.tabButtons;
            if (i == i2) {
                textViewArr[i].setTextColor(this.theme.accent);
                this.tabButtons[i].setTypeface(null, 1);
                this.tabButtons[i].setBackground(UiUtils.roundRect(adjustAlpha(this.theme.accent, 0.14f), 14.0f, this));
            } else {
                textViewArr[i].setTextColor(this.theme.textSecondary);
                this.tabButtons[i].setTypeface(null, 0);
                this.tabButtons[i].setBackground(null);
            }
        }
    }

    private int adjustAlpha(int i, float f) {
        return Color.argb(Math.round(f * 255.0f), Color.red(i), Color.green(i), Color.blue(i));
    }

    private void updateStatusPill(String str) {
        boolean torOn = this.app.router.isTorActive();
        this.statusPill.setText((torOn ? "🟢 " : "⚪ ") + str);
        this.statusPill.setTextColor(torOn ? this.theme.online : this.theme.textSecondary);
        updatePeersModeLabel();
    }

    private void updatePeersModeLabel() {
        if (this.peersModeText == null) {
            return;
        }
        boolean torOn = this.app.router.isTorActive();
        String badge = torOn ? "🟢 Online" : "⚪ Offline";
        this.peersModeText.setText(badge + " • Tap any radar dot to chat • " + (torOn ? "Tor + " : "") + "BLE + LAN • TTL: " + this.app.prefs.getDefaultTtl());
        this.peersModeText.setTextColor(torOn ? this.theme.online : this.theme.textSecondary);
    }

    private void renderTab(int i) {
        this.peersModeText = null;
        updateTabHighlights();
        this.contentFrame.removeAllViews();
        ScrollView scrollView = new ScrollView(this);
        scrollView.setFillViewport(true);
        LinearLayout linearLayout = new LinearLayout(this);
        linearLayout.setOrientation(1);
        linearLayout.setPadding(UiUtils.dp(this, 14.0f), UiUtils.dp(this, 12.0f), UiUtils.dp(this, 14.0f), UiUtils.dp(this, 24.0f));
        scrollView.addView(linearLayout);
        this.contentFrame.addView(scrollView, new FrameLayout.LayoutParams(-1, -1));
        switch (i) {
            case 0:
                buildChatsTab(linearLayout);
                break;
            case 1:
                buildChannelsTab(linearLayout);
                break;
            case 2:
                buildPeersTab(linearLayout);
                break;
            case 3:
                buildSettingsTab(linearLayout);
                break;
        }
    }

    private void buildChatsTab(LinearLayout linearLayout) {
        String strTr;
        LinearLayout linearLayout2 = new LinearLayout(this);
        linearLayout2.setOrientation(0);
        linearLayout2.setGravity(16);
        linearLayout2.setPadding(UiUtils.dp(this, 14.0f), UiUtils.dp(this, 12.0f), UiUtils.dp(this, 14.0f), UiUtils.dp(this, 12.0f));
        linearLayout2.setBackground(UiUtils.roundRectStroke(this.theme.card, adjustAlpha(this.theme.accent, 0.35f), 1.0f, 16.0f, this));
        TextView textView = new TextView(this);
        textView.setText("📡");
        textView.setTextSize(24.0f);
        textView.setPadding(0, 0, UiUtils.dp(this, 12.0f), 0);
        linearLayout2.addView(textView);
        LinearLayout linearLayout3 = new LinearLayout(this);
        linearLayout3.setOrientation(1);
        linearLayout3.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1.0f));
        TextView textView2 = new TextView(this);
        textView2.setText("Offline Mesh Ready • ID " + this.app.prefs.getNodeId());
        textView2.setTextColor(this.theme.textPrimary);
        textView2.setTextSize(13.5f);
        textView2.setTypeface(null, 1);
        TextView textView3 = new TextView(this);
        textView3.setText("BLE + Hotspot LAN • Relayed: " + this.app.router.getTotalRelayedCount() + " pkts • Key: " + this.app.crypto.getMyFingerprint());
        textView3.setTextColor(this.theme.textSecondary);
        textView3.setTextSize(11.5f);
        linearLayout3.addView(textView2);
        linearLayout3.addView(textView3);
        linearLayout2.addView(linearLayout3);
        linearLayout.addView(linearLayout2);
        addSpacer(linearLayout, 12);
        int lockedChatCount = this.app.prefs.getLockedChatCount();
        if (lockedChatCount > 0) {
            linearLayout.addView(makeConversationCard("__locked__", "Locked Chats", lockedChatCount + " chat" + (lockedChatCount > 1 ? "s" : "") + " hidden • Tap to unlock", "", "🔒", Color.parseColor("#475569"), getLockedUnreadTotal(), "LOCKED", new Runnable() { // from class: com.jarvis.meshchat.ui.MainActivity.4
                @Override // java.lang.Runnable
                public final void run() {
                    MainActivity.this.m169lambda$buildChatsTab$5$comjarvismeshchatuiMainActivity();
                }
            }));
            addSpacer(linearLayout, 12);
        }
        if (!this.app.prefs.isChatLocked("nearby")) {
            addSectionLabel(linearLayout, "PUBLIC MESH");
            ChatMessage lastMessage = this.app.db.getLastMessage("nearby");
            int unread = this.app.db.getUnread("nearby");
            View viewMakeConversationCard = makeConversationCard("nearby", "Nearby Broadcast", lastMessage != null ? lastMessage.senderName + ": " + lastMessage.text : "Talk to everyone in offline mesh range", lastMessage != null ? UiUtils.formatRelative(lastMessage.timestamp) : "", "NB", this.theme.accent, unread, "MESH", new Runnable() { // from class: com.jarvis.meshchat.ui.MainActivity.5
                @Override // java.lang.Runnable
                public final void run() {
                    MainActivity.this.m170lambda$buildChatsTab$6$comjarvismeshchatuiMainActivity();
                }
            });
            viewMakeConversationCard.setOnLongClickListener(new View.OnLongClickListener() { // from class: com.jarvis.meshchat.ui.MainActivity.6
                @Override // android.view.View.OnLongClickListener
                public final boolean onLongClick(View view) {
                    return MainActivity.this.m171lambda$buildChatsTab$7$comjarvismeshchatuiMainActivity(view);
                }
            });
            linearLayout.addView(viewMakeConversationCard);
            addSpacer(linearLayout, 14);
        }
        addSectionLabel(linearLayout, "PRIVATE ENCRYPTED DMs");
        int i = 0;
        for (final String str : this.app.db.getDmConversationIds()) {
            if (!this.app.prefs.isChatLocked(str)) {
                int i2 = i + 1;
                String strSubstring = str.substring(3);
                Peer peer = this.app.router.getPeer(strSubstring);
                final String str2 = peer != null ? peer.nickname : "Node-" + strSubstring.substring(0, Math.min(4, strSubstring.length()));
                ChatMessage lastMessage2 = this.app.db.getLastMessage(str);
                int unread2 = this.app.db.getUnread(str);
                String str3 = lastMessage2 != null ? lastMessage2.text : "Encrypted chat";
                String relative = lastMessage2 != null ? UiUtils.formatRelative(lastMessage2.timestamp) : "";
                String strInitials = UiUtils.initials(str2);
                int iAvatarColor = UiUtils.avatarColor(strSubstring);
                String str4 = (peer == null || !peer.isOnline()) ? "E2EE" : "ONLINE";
                Runnable runnable = new Runnable() { // from class: com.jarvis.meshchat.ui.MainActivity.7
                    @Override // java.lang.Runnable
                    public final void run() {
                        MainActivity.this.m172lambda$buildChatsTab$8$comjarvismeshchatuiMainActivity(str, str2);
                    }
                };
                final String str5 = str2;
                View viewMakeConversationCard2 = makeConversationCard(str, str5, str3, relative, strInitials, iAvatarColor, unread2, str4, runnable);
                viewMakeConversationCard2.setOnLongClickListener(new View.OnLongClickListener() { // from class: com.jarvis.meshchat.ui.MainActivity.8
                    @Override // android.view.View.OnLongClickListener
                    public final boolean onLongClick(View view) {
                        return MainActivity.this.m173lambda$buildChatsTab$9$comjarvismeshchatuiMainActivity(str, str5, view);
                    }
                });
                linearLayout.addView(viewMakeConversationCard2);
                addSpacer(linearLayout, 8);
                i = i2;
            }
        }
        if (i == 0) {
            if (lockedChatCount > 0) {
                strTr = Lang.tr("All other chats are hidden inside the Locked Chats folder.", "बाकी सभी चैट 🔒 लॉक की गई चैट्स फ़ोल्डर में छिपी हैं।");
            } else {
                strTr = Lang.tr("No private chats yet.\nOpen the Peers tab and tap any nearby phone to start an encrypted DM.", "अभी कोई निजी चैट नहीं है।\nपीयर टैब खोलें और एन्क्रिप्टेड चैट शुरू करने के लिए पास के फोन पर टैप करें।");
            }
            linearLayout.addView(makeEmptyState(strTr));
        }
    }

    /* JADX INFO: renamed from: lambda$buildChatsTab$5$com-jarvis-meshchat-ui-MainActivity, reason: not valid java name */
    /* synthetic */ void m169lambda$buildChatsTab$5$comjarvismeshchatuiMainActivity() {
        ChatLockHelper.verifyToUnlock(this, "Locked Chats", new Runnable() { // from class: com.jarvis.meshchat.ui.MainActivity.41
            @Override // java.lang.Runnable
            public final void run() {
                MainActivity.this.showLockedChatsDialog();
            }
        });
    }

    /* JADX INFO: renamed from: lambda$buildChatsTab$6$com-jarvis-meshchat-ui-MainActivity, reason: not valid java name */
    /* synthetic */ void m170lambda$buildChatsTab$6$comjarvismeshchatuiMainActivity() {
        m172lambda$buildChatsTab$8$comjarvismeshchatuiMainActivity("nearby", "Nearby Broadcast");
    }

    /* JADX INFO: renamed from: lambda$buildChatsTab$7$com-jarvis-meshchat-ui-MainActivity, reason: not valid java name */
    /* synthetic */ boolean m171lambda$buildChatsTab$7$comjarvismeshchatuiMainActivity(View view) {
        showChatQuickMenu("nearby", "Nearby Broadcast");
        return true;
    }

    /* JADX INFO: renamed from: lambda$buildChatsTab$9$com-jarvis-meshchat-ui-MainActivity, reason: not valid java name */
    /* synthetic */ boolean m173lambda$buildChatsTab$9$comjarvismeshchatuiMainActivity(String str, String str2, View view) {
        showChatQuickMenu(str, str2);
        return true;
    }

    private void buildChannelsTab(LinearLayout linearLayout) {
        String str;
        LinearLayout linearLayout2 = new LinearLayout(this);
        linearLayout2.setOrientation(0);
        linearLayout2.setGravity(16);
        TextView textView = new TextView(this);
        textView.setText("OFFLINE GROUP CHANNELS");
        textView.setTextSize(11.5f);
        textView.setTypeface(null, 1);
        textView.setTextColor(this.theme.textSecondary);
        textView.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1.0f));
        linearLayout2.addView(textView);
        TextView textView2 = new TextView(this);
        textView2.setText("+ Create / Join");
        textView2.setTextSize(12.5f);
        textView2.setTypeface(null, 1);
        textView2.setTextColor(this.theme.accentText);
        textView2.setPadding(UiUtils.dp(this, 12.0f), UiUtils.dp(this, 6.0f), UiUtils.dp(this, 12.0f), UiUtils.dp(this, 6.0f));
        textView2.setBackground(UiUtils.roundRect(this.theme.accent, 16.0f, this));
        textView2.setOnClickListener(new View.OnClickListener() { // from class: com.jarvis.meshchat.ui.MainActivity.0
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                MainActivity.this.m164lambda$buildChannelsTab$10$comjarvismeshchatuiMainActivity(view);
            }
        });
        linearLayout2.addView(textView2);
        linearLayout.addView(linearLayout2);
        addSpacer(linearLayout, 12);
        for (final Channel channel : this.app.db.getAllChannels()) {
            final String conversationId = channel.getConversationId();
            if (!this.app.prefs.isChatLocked(conversationId)) {
                ChatMessage lastMessage = this.app.db.getLastMessage(conversationId);
                String str2 = (channel.isLocked() ? "🔒 #" : "#") + channel.name;
                if (lastMessage != null) {
                    str = lastMessage.senderName + ": " + lastMessage.text;
                } else if (channel.description.isEmpty()) {
                    str = channel.isLocked() ? "Passphrase encrypted group" : "Open mesh channel";
                } else {
                    str = channel.description;
                }
                View viewMakeConversationCard = makeConversationCard(conversationId, str2, str, lastMessage != null ? UiUtils.formatRelative(lastMessage.timestamp) : "", "#", channel.isLocked() ? Color.parseColor("#8B5CF6") : UiUtils.avatarColor(channel.name), channel.unreadCount, channel.isLocked() ? "ENCRYPTED" : "OPEN", new Runnable() { // from class: com.jarvis.meshchat.ui.MainActivity.1
                    @Override // java.lang.Runnable
                    public final void run() {
                        MainActivity.this.m165lambda$buildChannelsTab$11$comjarvismeshchatuiMainActivity(conversationId, channel);
                    }
                });
                viewMakeConversationCard.setOnLongClickListener(new View.OnLongClickListener() { // from class: com.jarvis.meshchat.ui.MainActivity.2
                    @Override // android.view.View.OnLongClickListener
                    public final boolean onLongClick(View view) {
                        return MainActivity.this.m168lambda$buildChannelsTab$14$comjarvismeshchatuiMainActivity(channel, conversationId, view);
                    }
                });
                linearLayout.addView(viewMakeConversationCard);
                addSpacer(linearLayout, 8);
            }
        }
        addSpacer(linearLayout, 8);
        TextView textView3 = new TextView(this);
        textView3.setText(Lang.tr("Tip: Long-press any channel to set an encryption passphrase (AES-256-GCM) or lock it with PIN.", "सुझाव: किसी भी चैनल को देर तक दबाकर एन्क्रिप्शन पासफ़्रेज़ (AES-256-GCM) या चैट लॉक लगाएं।"));
        textView3.setTextColor(this.theme.textSecondary);
        textView3.setTextSize(12.0f);
        textView3.setPadding(UiUtils.dp(this, 6.0f), UiUtils.dp(this, 4.0f), UiUtils.dp(this, 6.0f), 0);
        linearLayout.addView(textView3);
    }

    /* JADX INFO: renamed from: lambda$buildChannelsTab$10$com-jarvis-meshchat-ui-MainActivity, reason: not valid java name */
    /* synthetic */ void m164lambda$buildChannelsTab$10$comjarvismeshchatuiMainActivity(View view) {
        showCreateChannelDialog();
    }

    /* JADX INFO: renamed from: lambda$buildChannelsTab$11$com-jarvis-meshchat-ui-MainActivity, reason: not valid java name */
    /* synthetic */ void m165lambda$buildChannelsTab$11$comjarvismeshchatuiMainActivity(String str, Channel channel) {
        m172lambda$buildChatsTab$8$comjarvismeshchatuiMainActivity(str, "#" + channel.name);
    }

    /* JADX INFO: renamed from: lambda$buildChannelsTab$14$com-jarvis-meshchat-ui-MainActivity, reason: not valid java name */
    /* synthetic */ boolean m168lambda$buildChannelsTab$14$comjarvismeshchatuiMainActivity(final Channel channel, final String str, View view) {
        new AlertDialog.Builder(this).setTitle("#" + channel.name).setItems(new String[]{"🔒 Lock Chat (PIN / Fingerprint)", "Set / Change Passphrase", "Clear Messages", "Delete Channel"}, new DialogInterface.OnClickListener() { // from class: com.jarvis.meshchat.ui.MainActivity.10
            @Override // android.content.DialogInterface.OnClickListener
            public final void onClick(DialogInterface dialogInterface, int i) {
                MainActivity.this.m167lambda$buildChannelsTab$13$comjarvismeshchatuiMainActivity(str, channel, dialogInterface, i);
            }
        }).show();
        return true;
    }

    /* JADX INFO: renamed from: lambda$buildChannelsTab$13$com-jarvis-meshchat-ui-MainActivity, reason: not valid java name */
    /* synthetic */ void m167lambda$buildChannelsTab$13$comjarvismeshchatuiMainActivity(String str, Channel channel, DialogInterface dialogInterface, int i) {
        if (i == 0) {
            ChatLockHelper.ensurePinAndLock(this, str, new Runnable() { // from class: com.jarvis.meshchat.ui.MainActivity.9
                @Override // java.lang.Runnable
                public final void run() {
                    MainActivity.this.m166lambda$buildChannelsTab$12$comjarvismeshchatuiMainActivity();
                }
            });
            return;
        }
        if (i != 1) {
            MeshApp meshApp = this.app;
            if (i == 2) {
                meshApp.db.clearConversation(str);
                renderTab(1);
                return;
            } else {
                meshApp.db.deleteChannel(channel.name);
                renderTab(1);
                return;
            }
        }
        showChannelPasswordDialog(channel);
    }

    /* JADX INFO: renamed from: lambda$buildChannelsTab$12$com-jarvis-meshchat-ui-MainActivity, reason: not valid java name */
    /* synthetic */ void m166lambda$buildChannelsTab$12$comjarvismeshchatuiMainActivity() {
        renderTab(1);
    }

    private void buildPeersTab(LinearLayout linearLayout) {
        String str;
        int color;
        LinearLayout linearLayout2 = new LinearLayout(this);
        linearLayout2.setOrientation(1);
        linearLayout2.setGravity(17);
        linearLayout2.setPadding(UiUtils.dp(this, 14.0f), UiUtils.dp(this, 14.0f), UiUtils.dp(this, 14.0f), UiUtils.dp(this, 16.0f));
        linearLayout2.setBackground(UiUtils.roundRectStroke(this.theme.card, adjustAlpha(this.theme.online, 0.4f), 1.2f, 18.0f, this));
        int onlinePeerCount = this.app.router.getOnlinePeerCount();
        TextView textView = new TextView(this);
        textView.setText(onlinePeerCount > 0 ? "🟢 " + onlinePeerCount + " Nearby Phone" + (onlinePeerCount > 1 ? "s" : "") : "📡 Scanning Offline Radar...");
        textView.setTextColor(this.theme.textPrimary);
        textView.setTextSize(15.5f);
        textView.setTypeface(null, 1);
        linearLayout2.addView(textView);
        String networkPrivacyMode = this.app.prefs.getNetworkPrivacyMode();
        TextView textView2 = new TextView(this);
        if ("LOCKED".equals(networkPrivacyMode)) {
            str = "🔒 My Network: LOCKED (Passcode)  ▾";
        } else {
            str = "REQUEST".equals(networkPrivacyMode) ? "✋ My Network: APPROVAL NEEDED  ▾" : "🌍 My Network: OPEN  ▾";
        }
        if ("LOCKED".equals(networkPrivacyMode)) {
            color = Color.parseColor("#F59E0B");
        } else {
            boolean zEquals = "REQUEST".equals(networkPrivacyMode);
            AppTheme appTheme = this.theme;
            color = zEquals ? appTheme.accent : appTheme.online;
        }
        textView2.setText(str);
        textView2.setTextColor(color);
        textView2.setTextSize(11.5f);
        textView2.setTypeface(null, 1);
        textView2.setPadding(UiUtils.dp(this, 12.0f), UiUtils.dp(this, 5.0f), UiUtils.dp(this, 12.0f), UiUtils.dp(this, 5.0f));
        textView2.setBackground(UiUtils.roundRectStroke(adjustAlpha(color, 0.14f), adjustAlpha(color, 0.4f), 1.0f, 16.0f, this));
        LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(-2, -2);
        layoutParams.topMargin = UiUtils.dp(this, 6.0f);
        textView2.setOnClickListener(new View.OnClickListener() { // from class: com.jarvis.meshchat.ui.MainActivity.34
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                MainActivity.this.m174lambda$buildPeersTab$15$comjarvismeshchatuiMainActivity(view);
            }
        });
        linearLayout2.addView(textView2, layoutParams);
        List<Peer> peersList = this.app.router.getPeersList();
        RadarView radarView = new RadarView(this, this.theme);
        radarView.setPeers(peersList);
        radarView.setOnPeerTapListener(new RadarView.OnPeerTapListener() { // from class: com.jarvis.meshchat.ui.MainActivity.35
            @Override // com.jarvis.meshchat.ui.RadarView.OnPeerTapListener
            public final void onPeerTap(Peer peer) {
                MainActivity.this.handlePeerTap(peer);
            }
        });
        LinearLayout.LayoutParams layoutParams2 = new LinearLayout.LayoutParams(UiUtils.dp(this, 230.0f), UiUtils.dp(this, 230.0f));
        layoutParams2.topMargin = UiUtils.dp(this, 6.0f);
        layoutParams2.bottomMargin = UiUtils.dp(this, 6.0f);
        linearLayout2.addView(radarView, layoutParams2);
        this.peersModeText = new TextView(this);
        this.peersModeText.setTextSize(11.5f);
        this.peersModeText.setPadding(0, 0, 0, UiUtils.dp(this, 10.0f));
        updatePeersModeLabel();
        linearLayout2.addView(this.peersModeText);
        TextView textView4 = new TextView(this);
        textView4.setText(Lang.tr("Ping Mesh Now", "मेश पिंग करें"));
        textView4.setTextColor(this.theme.accentText);
        textView4.setTypeface(null, 1);
        textView4.setTextSize(13.0f);
        textView4.setGravity(17);
        textView4.setPadding(UiUtils.dp(this, 18.0f), UiUtils.dp(this, 9.0f), UiUtils.dp(this, 18.0f), UiUtils.dp(this, 9.0f));
        textView4.setBackground(UiUtils.roundRect(this.theme.accent, 20.0f, this));
        textView4.setOnClickListener(new View.OnClickListener() { // from class: com.jarvis.meshchat.ui.MainActivity.36
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                MainActivity.this.m175lambda$buildPeersTab$16$comjarvismeshchatuiMainActivity(view);
            }
        });
        linearLayout2.addView(textView4);
        linearLayout.addView(linearLayout2);
        addSpacer(linearLayout, 14);
        LinearLayout linearLayoutMakeCard = makeCard();
        LinearLayout linearLayout3 = new LinearLayout(this);
        linearLayout3.setOrientation(0);
        linearLayout3.setGravity(16);
        LinearLayout linearLayout4 = new LinearLayout(this);
        linearLayout4.setOrientation(1);
        linearLayout4.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1.0f));
        TextView textView5 = new TextView(this);
        textView5.setText("📻 Live Walkie-Talkie (Hotspot)");
        textView5.setTextColor(this.theme.textPrimary);
        textView5.setTextSize(14.5f);
        textView5.setTypeface(null, 1);
        this.pttSpeakerStatus = new TextView(this);
        this.pttSpeakerStatus.setText(this.walkieEngine.isListening() ? "🟢 Listening on Hotspot Radio (UDP 45682)" : "Radio OFF — turn ON to hear live voice");
        this.pttSpeakerStatus.setTextColor(this.theme.textSecondary);
        this.pttSpeakerStatus.setTextSize(11.5f);
        linearLayout4.addView(textView5);
        linearLayout4.addView(this.pttSpeakerStatus);
        linearLayout3.addView(linearLayout4);
        final Switch r7 = new Switch(this);
        r7.setChecked(this.walkieEngine.isListening());
        r7.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() { // from class: com.jarvis.meshchat.ui.MainActivity.37
            @Override // android.widget.CompoundButton.OnCheckedChangeListener
            public final void onCheckedChanged(CompoundButton compoundButton, boolean z) {
                MainActivity.this.m176lambda$buildPeersTab$17$comjarvismeshchatuiMainActivity(compoundButton, z);
            }
        });
        linearLayout3.addView(r7);
        linearLayoutMakeCard.addView(linearLayout3);
        addSpacer(linearLayoutMakeCard, 10);
        final TextView textView6 = new TextView(this);
        textView6.setText("🎙 HOLD TO TALK (LIVE)");
        textView6.setTextColor(-1);
        textView6.setTypeface(null, 1);
        textView6.setTextSize(13.5f);
        textView6.setGravity(17);
        textView6.setPadding(0, UiUtils.dp(this, 13.0f), 0, UiUtils.dp(this, 13.0f));
        textView6.setBackground(UiUtils.roundRect(Color.parseColor("#0284C7"), 14.0f, this));
        textView6.setOnTouchListener(new View.OnTouchListener() { // from class: com.jarvis.meshchat.ui.MainActivity.38
            @Override // android.view.View.OnTouchListener
            public final boolean onTouch(View view, MotionEvent motionEvent) {
                return MainActivity.this.m177lambda$buildPeersTab$18$comjarvismeshchatuiMainActivity(r7, textView6, view, motionEvent);
            }
        });
        linearLayoutMakeCard.addView(textView6);
        linearLayout.addView(linearLayoutMakeCard);
        addSpacer(linearLayout, 14);
        List<Peer> pendingRequestPeers = this.app.router.getPendingRequestPeers();
        if (!pendingRequestPeers.isEmpty()) {
            addSectionLabel(linearLayout, "✋ MESSAGE REQUESTS (" + pendingRequestPeers.size() + ")");
            for (final Peer peer : pendingRequestPeers) {
                LinearLayout linearLayoutMakeCard2 = makeCard();
                TextView textView7 = new TextView(this);
                textView7.setText(peer.nickname + " (" + peer.nodeId + ") wants to connect & message you.");
                textView7.setTextColor(this.theme.textPrimary);
                textView7.setTextSize(13.5f);
                textView7.setTypeface(null, 1);
                linearLayoutMakeCard2.addView(textView7);
                addSpacer(linearLayoutMakeCard2, 8);
                LinearLayout linearLayout5 = new LinearLayout(this);
                linearLayout5.setOrientation(0);
                Button buttonStyledButton = styledButton("Accept", this.theme.online, -1);
                buttonStyledButton.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1.0f));
                buttonStyledButton.setOnClickListener(new View.OnClickListener() { // from class: com.jarvis.meshchat.ui.MainActivity.39
                    @Override // android.view.View.OnClickListener
                    public final void onClick(View view) {
                        MainActivity.this.m178lambda$buildPeersTab$19$comjarvismeshchatuiMainActivity(peer, view);
                    }
                });
                linearLayout5.addView(buttonStyledButton);
                linearLayout5.addView(new View(this), new LinearLayout.LayoutParams(UiUtils.dp(this, 8.0f), 1));
                Button buttonStyledButton2 = styledButton("Decline", this.theme.sos, -1);
                buttonStyledButton2.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1.0f));
                buttonStyledButton2.setOnClickListener(new View.OnClickListener() { // from class: com.jarvis.meshchat.ui.MainActivity.40
                    @Override // android.view.View.OnClickListener
                    public final void onClick(View view) {
                        MainActivity.this.m179lambda$buildPeersTab$20$comjarvismeshchatuiMainActivity(peer, view);
                    }
                });
                linearLayout5.addView(buttonStyledButton2);
                linearLayoutMakeCard2.addView(linearLayout5);
                linearLayout.addView(linearLayoutMakeCard2);
                addSpacer(linearLayout, 8);
            }
            addSpacer(linearLayout, 6);
        }
        addSectionLabel(linearLayout, "DISCOVERED PEERS");
        if (peersList.isEmpty()) {
            linearLayout.addView(makeEmptyState(Lang.tr("No nearby phones detected yet.\n\n1. Install DoomChat on the other phone\n2. Turn ON Bluetooth (or connect to the same offline Hotspot)\n3. Tap 'Ping Mesh Now'", "अभी कोई पास का फोन नहीं मिला।\n\n1. दूसरे फोन में भी DoomChat इंस्टॉल करें\n2. दोनों फोन में ब्लूटूथ ऑन करें (या एक ही हॉटस्पॉट से जुड़ें)\n3. 'Ping Mesh Now' पर टैप करें")));
            return;
        }
        Iterator<Peer> it = peersList.iterator();
        while (it.hasNext()) {
            linearLayout.addView(makePeerCard(it.next()));
            addSpacer(linearLayout, 8);
        }
    }

    /* JADX INFO: renamed from: lambda$buildPeersTab$15$com-jarvis-meshchat-ui-MainActivity, reason: not valid java name */
    /* synthetic */ void m174lambda$buildPeersTab$15$comjarvismeshchatuiMainActivity(View view) {
        showNetworkPrivacyDialog();
    }

    /* JADX INFO: renamed from: lambda$buildPeersTab$16$com-jarvis-meshchat-ui-MainActivity, reason: not valid java name */
    /* synthetic */ void m175lambda$buildPeersTab$16$comjarvismeshchatuiMainActivity(View view) {
        this.app.router.sendHelloBeacon();
        MeshService.refreshTransports(this);
        Toast.makeText(this, "Pinging nearby BLE & Wi-Fi phones...", 0).show();
    }

    /* JADX INFO: renamed from: lambda$buildPeersTab$17$com-jarvis-meshchat-ui-MainActivity, reason: not valid java name */
    /* synthetic */ void m176lambda$buildPeersTab$17$comjarvismeshchatuiMainActivity(CompoundButton compoundButton, boolean z) {
        WalkieTalkieEngine walkieTalkieEngine = this.walkieEngine;
        if (z) {
            walkieTalkieEngine.startListening();
            this.pttSpeakerStatus.setText("🟢 Listening on Hotspot Radio (UDP 45682)");
        } else {
            walkieTalkieEngine.stopListening();
            this.pttSpeakerStatus.setText("Radio OFF — turn ON to hear live voice");
        }
    }

    /* JADX INFO: renamed from: lambda$buildPeersTab$18$com-jarvis-meshchat-ui-MainActivity, reason: not valid java name */
    /* synthetic */ boolean m177lambda$buildPeersTab$18$comjarvismeshchatuiMainActivity(Switch r4, TextView textView, View view, MotionEvent motionEvent) {
        if (motionEvent.getAction() == 0) {
            if (view.getParent() != null) {
                view.getParent().requestDisallowInterceptTouchEvent(true);
            }
            if (checkSelfPermission("android.permission.RECORD_AUDIO") != 0) {
                requestPermissions(new String[]{"android.permission.RECORD_AUDIO"}, REQ_PTT_AUDIO);
                return true;
            }
            if (!this.walkieEngine.isListening()) {
                this.walkieEngine.startListening();
                r4.setChecked(true);
            }
            this.pttPressed = true;
            this.walkieEngine.startTransmit();
            textView.setText("🔴 TRANSMITTING LIVE...");
            textView.setBackground(UiUtils.roundRect(this.theme.sos, 14.0f, this));
            return true;
        }
        if (motionEvent.getAction() == 1 || motionEvent.getAction() == 3) {
            this.pttPressed = false;
            this.walkieEngine.stopTransmit();
            textView.setText("🎙 HOLD TO TALK (LIVE)");
            textView.setBackground(UiUtils.roundRect(Color.parseColor("#0284C7"), 14.0f, this));
            return true;
        }
        return false;
    }

    /* JADX INFO: renamed from: lambda$buildPeersTab$19$com-jarvis-meshchat-ui-MainActivity, reason: not valid java name */
    /* synthetic */ void m178lambda$buildPeersTab$19$comjarvismeshchatuiMainActivity(Peer peer, View view) {
        this.app.router.approvePeerRequest(peer.nodeId);
        Toast.makeText(this, peer.nickname + " approved!", 0).show();
        renderTab(2);
    }

    /* JADX INFO: renamed from: lambda$buildPeersTab$20$com-jarvis-meshchat-ui-MainActivity, reason: not valid java name */
    /* synthetic */ void m179lambda$buildPeersTab$20$comjarvismeshchatuiMainActivity(Peer peer, View view) {
        this.app.router.denyPeerRequest(peer.nodeId);
        renderTab(2);
    }

    private View makePeerCard(final Peer peer) {
        String str;
        int color;
        LinearLayout linearLayout = new LinearLayout(this);
        boolean z = false;
        linearLayout.setOrientation(0);
        linearLayout.setGravity(16);
        linearLayout.setPadding(UiUtils.dp(this, 12.0f), UiUtils.dp(this, 12.0f), UiUtils.dp(this, 12.0f), UiUtils.dp(this, 12.0f));
        linearLayout.setBackground(UiUtils.roundRect(this.theme.card, 14.0f, this));
        TextView textView = new TextView(this);
        textView.setText(UiUtils.initials(peer.nickname));
        textView.setTextColor(-1);
        textView.setTypeface(null, 1);
        textView.setGravity(17);
        textView.setBackground(UiUtils.circle(UiUtils.avatarColor(peer.nodeId)));
        LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(UiUtils.dp(this, 44.0f), UiUtils.dp(this, 44.0f));
        layoutParams.rightMargin = UiUtils.dp(this, 12.0f);
        linearLayout.addView(textView, layoutParams);
        LinearLayout linearLayout2 = new LinearLayout(this);
        linearLayout2.setOrientation(1);
        linearLayout2.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1.0f));
        TextView textView2 = new TextView(this);
        String str2 = "";
        textView2.setText((peer.isOnline() ? "● " : "○ ") + peer.nickname + (peer.trusted ? " ✓" : "") + (peer.blocked ? " [Blocked]" : ""));
        boolean zIsOnline = peer.isOnline();
        AppTheme appTheme = this.theme;
        textView2.setTextColor(zIsOnline ? appTheme.textPrimary : appTheme.textSecondary);
        textView2.setTypeface(null, 1);
        textView2.setTextSize(15.0f);
        linearLayout2.addView(textView2);
        TextView textView3 = new TextView(this);
        if (peer.statusTag != null && !peer.statusTag.isEmpty()) {
            str2 = peer.statusTag + " • ";
        }
        if (peer.authorized) {
            str = "APPROVED ✓";
        } else if ("LOCKED".equals(peer.privacyMode)) {
            str = "🔒 LOCKED";
        } else {
            str = "REQUEST".equals(peer.privacyMode) ? "✋ REQUEST" : "OPEN";
        }
        textView3.setText(str2 + str + " • " + peer.getDistanceHint());
        textView3.setTextColor(this.theme.textSecondary);
        textView3.setTextSize(11.5f);
        linearLayout2.addView(textView3);
        linearLayout.addView(linearLayout2);
        TextView textView4 = new TextView(this);
        if ("LOCKED".equals(peer.privacyMode) && !peer.authorized) {
            z = true;
        }
        textView4.setText(z ? "LOCKED" : peer.getSignalLabel());
        textView4.setTextSize(11.0f);
        textView4.setTypeface(null, 1);
        if (z) {
            color = Color.parseColor("#F59E0B");
        } else {
            boolean zIsOnline2 = peer.isOnline();
            AppTheme appTheme2 = this.theme;
            color = zIsOnline2 ? appTheme2.online : appTheme2.textSecondary;
        }
        textView4.setTextColor(color);
        textView4.setPadding(UiUtils.dp(this, 8.0f), UiUtils.dp(this, 4.0f), UiUtils.dp(this, 8.0f), UiUtils.dp(this, 4.0f));
        textView4.setBackground(UiUtils.roundRect(adjustAlpha(color, 0.15f), 10.0f, this));
        linearLayout.addView(textView4);
        linearLayout.setOnClickListener(new View.OnClickListener() { // from class: com.jarvis.meshchat.ui.MainActivity.53
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                MainActivity.this.m209lambda$makePeerCard$21$comjarvismeshchatuiMainActivity(peer, view);
            }
        });
        linearLayout.setOnLongClickListener(new View.OnLongClickListener() { // from class: com.jarvis.meshchat.ui.MainActivity.54
            @Override // android.view.View.OnLongClickListener
            public final boolean onLongClick(View view) {
                return MainActivity.this.m213lambda$makePeerCard$25$comjarvismeshchatuiMainActivity(peer, view);
            }
        });
        return linearLayout;
    }

    /* JADX INFO: renamed from: lambda$makePeerCard$21$com-jarvis-meshchat-ui-MainActivity, reason: not valid java name */
    /* synthetic */ void m209lambda$makePeerCard$21$comjarvismeshchatuiMainActivity(Peer peer, View view) {
        handlePeerTap(peer);
    }

    /* JADX INFO: renamed from: lambda$makePeerCard$25$com-jarvis-meshchat-ui-MainActivity, reason: not valid java name */
    /* synthetic */ boolean m213lambda$makePeerCard$25$comjarvismeshchatuiMainActivity(final Peer peer, View view) {
        String[] actions = {
                Lang.tr("Open Private Chat", "प्राइवेट चैट खोलें"),
                peer.trusted ? Lang.tr("Remove Trust", "वेरिफ़िकेशन हटाएँ") : Lang.tr("Mark Verified", "वेरिफ़ाइड चिह्नित करें"),
                peer.blocked ? Lang.tr("Unblock Peer", "पीयर अनब्लॉक करें") : Lang.tr("Block Peer", "पीयर ब्लॉक करें"),
                Lang.tr("Report Peer", "पीयर की रिपोर्ट करें")
        };
        new AlertDialog.Builder(this)
                .setTitle(peer.nickname + " • " + peer.nodeId)
                .setItems(actions, (d, idx) -> {
                    if (idx == 0) {
                        MainActivity.this.m210lambda$makePeerCard$22$comjarvismeshchatuiMainActivity(peer, d, idx);
                    } else if (idx == 1) {
                        MainActivity.this.m211lambda$makePeerCard$23$comjarvismeshchatuiMainActivity(peer, d, idx);
                    } else if (idx == 2) {
                        MainActivity.this.m212lambda$makePeerCard$24$comjarvismeshchatuiMainActivity(peer, d, idx);
                    } else if (idx == 3) {
                        SafetyHelper.showReportDialog(
                                MainActivity.this, peer.nodeId, peer.nickname,
                                "dm:" + peer.nodeId, "", "", () -> renderTab(2));
                    }
                })
                .setNegativeButton(Lang.tr("Close", "बंद करें"), null)
                .show();
        return true;
    }

    /* JADX INFO: renamed from: lambda$makePeerCard$22$com-jarvis-meshchat-ui-MainActivity, reason: not valid java name */
    /* synthetic */ void m210lambda$makePeerCard$22$comjarvismeshchatuiMainActivity(Peer peer, DialogInterface dialogInterface, int i) {
        m172lambda$buildChatsTab$8$comjarvismeshchatuiMainActivity("dm:" + peer.nodeId, peer.nickname);
    }

    /* JADX INFO: renamed from: lambda$makePeerCard$23$com-jarvis-meshchat-ui-MainActivity, reason: not valid java name */
    /* synthetic */ void m211lambda$makePeerCard$23$comjarvismeshchatuiMainActivity(Peer peer, DialogInterface dialogInterface, int i) {
        peer.trusted = !peer.trusted;
        this.app.db.upsertPeer(peer);
        renderTab(2);
    }

    /* JADX INFO: renamed from: lambda$makePeerCard$24$com-jarvis-meshchat-ui-MainActivity, reason: not valid java name */
    /* synthetic */ void m212lambda$makePeerCard$24$comjarvismeshchatuiMainActivity(Peer peer, DialogInterface dialogInterface, int i) {
        this.app.router.setPeerBlocked(peer.nodeId, peer.nickname, !peer.blocked);
        renderTab(2);
    }

    private void buildSettingsTab(LinearLayout linearLayout) {
        String str;
        addSectionLabel(linearLayout, Lang.tr("APP LANGUAGE", "ऐप की भाषा"));
        LinearLayout linearLayoutMakeCard = makeCard();
        LinearLayout linearLayout2 = new LinearLayout(this);
        linearLayout2.setOrientation(0);
        boolean zIsHindi = Lang.isHindi();
        String str2 = "English" + (!zIsHindi ? "  ✓" : "");
        AppTheme appTheme = this.theme;
        int i = !zIsHindi ? appTheme.accent : appTheme.surface;
        AppTheme appTheme2 = this.theme;
        Button buttonStyledButton = styledButton(str2, i, !zIsHindi ? appTheme2.accentText : appTheme2.textPrimary);
        buttonStyledButton.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1.0f));
        buttonStyledButton.setOnClickListener(new View.OnClickListener() { // from class: com.jarvis.meshchat.ui.MainActivity.13
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                MainActivity.this.m180lambda$buildSettingsTab$26$comjarvismeshchatuiMainActivity(view);
            }
        });
        linearLayout2.addView(buttonStyledButton);
        linearLayout2.addView(new View(this), new LinearLayout.LayoutParams(UiUtils.dp(this, 10.0f), 1));
        String str3 = "हिन्दी" + (zIsHindi ? "  ✓" : "");
        AppTheme appTheme3 = this.theme;
        int i2 = zIsHindi ? appTheme3.accent : appTheme3.surface;
        AppTheme appTheme4 = this.theme;
        Button buttonStyledButton2 = styledButton(str3, i2, zIsHindi ? appTheme4.accentText : appTheme4.textPrimary);
        buttonStyledButton2.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1.0f));
        buttonStyledButton2.setOnClickListener(new View.OnClickListener() { // from class: com.jarvis.meshchat.ui.MainActivity.24
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                MainActivity.this.m181lambda$buildSettingsTab$27$comjarvismeshchatuiMainActivity(view);
            }
        });
        linearLayout2.addView(buttonStyledButton2);
        linearLayoutMakeCard.addView(linearLayout2);
        linearLayout.addView(linearLayoutMakeCard);
        addSpacer(linearLayout, 14);
        addSectionLabel(linearLayout, Lang.tr("IDENTITY", "पहचान"));
        LinearLayout linearLayoutMakeCard2 = makeCard();
        TextView textView = new TextView(this);
        textView.setText(Lang.tr("Nickname: ", "नाम: ") + this.app.prefs.getNickname() + "\n" + Lang.tr("Status: ", "स्टेटस: ") + this.app.prefs.getStatusTag() + "\n" + Lang.tr("Node ID: ", "नोड आईडी: ") + this.app.prefs.getNodeId() + "\n" + Lang.tr("Safety Fingerprint: ", "सुरक्षा फ़िंगरप्रिंट: ") + this.app.crypto.getMyFingerprint());
        textView.setTextColor(this.theme.textPrimary);
        textView.setTextSize(13.5f);
        textView.setLineSpacing(0.0f, 1.35f);
        linearLayoutMakeCard2.addView(textView);
        addSpacer(linearLayoutMakeCard2, 10);
        Button buttonStyledButton3 = styledButton(Lang.tr("Change Nickname", "नाम बदलें"), this.theme.accent, this.theme.accentText);
        buttonStyledButton3.setOnClickListener(new View.OnClickListener() { // from class: com.jarvis.meshchat.ui.MainActivity.25
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                MainActivity.this.m182lambda$buildSettingsTab$28$comjarvismeshchatuiMainActivity(view);
            }
        });
        linearLayoutMakeCard2.addView(buttonStyledButton3);
        addSpacer(linearLayoutMakeCard2, 8);
        Button buttonStyledButton4 = styledButton(Lang.tr("Set Offline Status Tag", "ऑफ़लाइन स्टेटस बदलें"), this.theme.surface, this.theme.textPrimary);
        buttonStyledButton4.setOnClickListener(new View.OnClickListener() { // from class: com.jarvis.meshchat.ui.MainActivity.26
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                MainActivity.this.m183lambda$buildSettingsTab$29$comjarvismeshchatuiMainActivity(view);
            }
        });
        linearLayoutMakeCard2.addView(buttonStyledButton4);
        linearLayout.addView(linearLayoutMakeCard2);
        addSpacer(linearLayout, 14);
        addSectionLabel(linearLayout, Lang.tr("APPEARANCE (THEME)", "थीम"));
        LinearLayout linearLayoutMakeCard3 = makeCard();
        String currentMode = this.app.prefs.getThemeId();
        String[][] themeOptions = {
                {AppTheme.MODE_SYSTEM, Lang.tr("System Default", "फ़ोन डिफ़ॉल्ट (System)"), Lang.tr("Auto switches with phone Dark / Light mode", "फ़ोन के डार्क/लाइट मोड के साथ अपने-आप बदलती है")},
                {AppTheme.MODE_DARK, Lang.tr("Dark", "डार्क"), Lang.tr("Always use dark theme", "हमेशा डार्क थीम रखें")},
                {AppTheme.MODE_LIGHT, Lang.tr("Light", "लाइट"), Lang.tr("Always use light theme", "हमेशा लाइट थीम रखें")}
        };
        int[] themeDots = {
                AppTheme.isSystemDark(this) ? AppTheme.DARK.accent : AppTheme.LIGHT.accent,
                AppTheme.DARK.accent,
                AppTheme.LIGHT.accent
        };
        for (int ti = 0; ti < themeOptions.length; ti++) {
            final String modeId = themeOptions[ti][0];
            String modeTitle = themeOptions[ti][1];
            String modeDesc = themeOptions[ti][2];
            boolean selected = modeId.equals(currentMode);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(0);
            row.setGravity(16);
            row.setPadding(UiUtils.dp(this, 8.0f), UiUtils.dp(this, 10.0f), UiUtils.dp(this, 8.0f), UiUtils.dp(this, 10.0f));
            if (selected) {
                row.setBackground(UiUtils.roundRect(adjustAlpha(this.theme.accent, 0.16f), 10.0f, this));
            }
            View dot = new View(this);
            dot.setBackground(UiUtils.circle(themeDots[ti]));
            LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(UiUtils.dp(this, 20.0f), UiUtils.dp(this, 20.0f));
            dotLp.rightMargin = UiUtils.dp(this, 12.0f);
            row.addView(dot, dotLp);
            LinearLayout textCol = new LinearLayout(this);
            textCol.setOrientation(1);
            TextView tvTitle = new TextView(this);
            tvTitle.setText(modeTitle + (selected ? "  ✓" : ""));
            tvTitle.setTextColor(this.theme.textPrimary);
            tvTitle.setTextSize(14.0f);
            tvTitle.setTypeface(null, selected ? 1 : 0);
            TextView tvDesc = new TextView(this);
            tvDesc.setText(modeDesc);
            tvDesc.setTextColor(this.theme.textSecondary);
            tvDesc.setTextSize(11.5f);
            textCol.addView(tvTitle);
            textCol.addView(tvDesc);
            row.addView(textCol);
            row.setOnClickListener(view2 -> applyThemeMode(modeId));
            linearLayoutMakeCard3.addView(row);
        }
        linearLayout.addView(linearLayoutMakeCard3);
        addSpacer(linearLayout, 14);
        addSectionLabel(linearLayout, Lang.tr("PRIVACY & MESH ENGINE", "प्राइवेसी और मेश इंजन"));
        LinearLayout linearLayoutMakeCard4 = makeCard();
        addToggleRow(linearLayoutMakeCard4, Lang.tr("Mesh Service Active", "मेश सर्विस सक्रिय"), Lang.tr("Keep background BLE + LAN relay running", "बैकग्राउंड में BLE और LAN रिले चालू रखें"), this.app.prefs.isMeshRunning(), new BoolCb() { // from class: com.jarvis.meshchat.ui.MainActivity.28
            @Override // com.jarvis.meshchat.ui.MainActivity.BoolCb
            public final void onChange(boolean z) {
                MainActivity.this.m185lambda$buildSettingsTab$31$comjarvismeshchatuiMainActivity(z);
            }
        });
        addToggleRow(linearLayoutMakeCard4, Lang.tr("Multi-Hop Relay (A → B → C)", "मल्टी-हॉप रिले (A → B → C)"), Lang.tr("Forward encrypted packets for nearby phones", "पास के फोन के एन्क्रिप्टेड पैकेट आगे भेजें"), this.app.prefs.isRelayEnabled(), new BoolCb() { // from class: com.jarvis.meshchat.ui.MainActivity.29
            @Override // com.jarvis.meshchat.ui.MainActivity.BoolCb
            public final void onChange(boolean z) {
                MainActivity.this.m186lambda$buildSettingsTab$32$comjarvismeshchatuiMainActivity(z);
            }
        });
        addToggleRow(linearLayoutMakeCard4, Lang.tr("Read Receipts", "रीड रिसीप्ट"), Lang.tr("Show blue ✓✓ when you read private DMs", "मैसेज पढ़ने पर नीला ✓✓ दिखाएं"), this.app.prefs.isReadReceiptsEnabled(), new BoolCb() { // from class: com.jarvis.meshchat.ui.MainActivity.30
            @Override // com.jarvis.meshchat.ui.MainActivity.BoolCb
            public final void onChange(boolean z) {
                MainActivity.this.m187lambda$buildSettingsTab$33$comjarvismeshchatuiMainActivity(z);
            }
        });
        addToggleRow(linearLayoutMakeCard4, Lang.tr("Bluetooth LE Transport", "ब्लूटूथ LE कनेक्शन"), Lang.tr("Direct phone-to-phone without Wi-Fi/SIM", "बिना वाई-फाई/सिम के सीधा फोन-टू-फोन"), this.app.prefs.isBleEnabled(), new BoolCb() { // from class: com.jarvis.meshchat.ui.MainActivity.31
            @Override // com.jarvis.meshchat.ui.MainActivity.BoolCb
            public final void onChange(boolean z) {
                MainActivity.this.m188lambda$buildSettingsTab$34$comjarvismeshchatuiMainActivity(z);
            }
        });
        addToggleRow(linearLayoutMakeCard4, Lang.tr("Hotspot / Wi-Fi LAN Bridge", "हॉटस्पॉट / वाई-फाई ब्रिज"), Lang.tr("Fast local chat, photos & live calls on same hotspot", "एक ही हॉटस्पॉट पर तेज़ चैट, फोटो और लाइव कॉल"), this.app.prefs.isLanEnabled(), new BoolCb() { // from class: com.jarvis.meshchat.ui.MainActivity.32
            @Override // com.jarvis.meshchat.ui.MainActivity.BoolCb
            public final void onChange(boolean z) {
                MainActivity.this.m189lambda$buildSettingsTab$35$comjarvismeshchatuiMainActivity(z);
            }
        });
        addToggleRow(linearLayoutMakeCard4, Lang.tr("Message Notifications", "मैसेज नोटिफिकेशन"), Lang.tr("Alert for incoming offline DMs & channels", "ऑफ़लाइन मैसेज और चैनल अलर्ट दिखाएं"), this.app.prefs.isNotificationsEnabled(), new BoolCb() { // from class: com.jarvis.meshchat.ui.MainActivity.14
            @Override // com.jarvis.meshchat.ui.MainActivity.BoolCb
            public final void onChange(boolean z) {
                MainActivity.this.m190lambda$buildSettingsTab$36$comjarvismeshchatuiMainActivity(z);
            }
        });
        addToggleRow(linearLayoutMakeCard4, Lang.tr("Battery-Saver Scan Mode", "बैटरी सेवर स्कैन मोड"), Lang.tr("Slower BLE scan intervals for long trips", "लंबे समय तक बैटरी बचाने के लिए धीमा स्कैन"), this.app.prefs.isBatterySaver(), new BoolCb() { // from class: com.jarvis.meshchat.ui.MainActivity.15
            @Override // com.jarvis.meshchat.ui.MainActivity.BoolCb
            public final void onChange(boolean z) {
                MainActivity.this.m191lambda$buildSettingsTab$37$comjarvismeshchatuiMainActivity(z);
            }
        });
        addSpacer(linearLayoutMakeCard4, 8);
        Button buttonStyledButton5 = styledButton(Lang.tr("Notification Sound Tone", "नोटिफिकेशन टोन बदलें"), this.theme.surface, this.theme.textPrimary);
        buttonStyledButton5.setOnClickListener(new View.OnClickListener() { // from class: com.jarvis.meshchat.ui.MainActivity.16
            @Override // android.view.View.OnClickListener
            public final void onClick(View view2) {
                MainActivity.this.m192lambda$buildSettingsTab$38$comjarvismeshchatuiMainActivity(view2);
            }
        });
        linearLayoutMakeCard4.addView(buttonStyledButton5);
        addSpacer(linearLayoutMakeCard4, 8);
        Button buttonStyledButton6 = styledButton(Lang.tr("Max Relay Hops (TTL): ", "अधिकतम रिले हॉप्स (TTL): ") + this.app.prefs.getDefaultTtl(), this.theme.surface, this.theme.textPrimary);
        buttonStyledButton6.setOnClickListener(new View.OnClickListener() { // from class: com.jarvis.meshchat.ui.MainActivity.17
            @Override // android.view.View.OnClickListener
            public final void onClick(View view2) {
                MainActivity.this.m193lambda$buildSettingsTab$39$comjarvismeshchatuiMainActivity(view2);
            }
        });
        linearLayoutMakeCard4.addView(buttonStyledButton6);
        addSpacer(linearLayoutMakeCard4, 8);
        Button buttonStyledButton7 = styledButton("Chat Font Size: " + Math.round(this.app.prefs.getFontScale() * 100.0f) + "%", this.theme.surface, this.theme.textPrimary);
        buttonStyledButton7.setOnClickListener(new View.OnClickListener() { // from class: com.jarvis.meshchat.ui.MainActivity.18
            @Override // android.view.View.OnClickListener
            public final void onClick(View view2) {
                MainActivity.this.m194lambda$buildSettingsTab$40$comjarvismeshchatuiMainActivity(view2);
            }
        });
        linearLayoutMakeCard4.addView(buttonStyledButton7);
        linearLayout.addView(linearLayoutMakeCard4);
        addSpacer(linearLayout, 14);
        addSectionLabel(linearLayout, "CHAT LOCK (INDIVIDUAL CHATS)");
        LinearLayout linearLayoutMakeCard5 = makeCard();
        addToggleRow(linearLayoutMakeCard5, "Use Fingerprint / Device Lock", "Unlock locked chats with biometric when available", this.app.prefs.isUseBiometricForChatLock(), new BoolCb() { // from class: com.jarvis.meshchat.ui.MainActivity.19
            @Override // com.jarvis.meshchat.ui.MainActivity.BoolCb
            public final void onChange(boolean z) {
                MainActivity.this.m195lambda$buildSettingsTab$41$comjarvismeshchatuiMainActivity(z);
            }
        });
        addSpacer(linearLayoutMakeCard5, 6);
        Button buttonStyledButton8 = styledButton(this.app.prefs.hasChatLockPin() ? "Change Chat Lock PIN" : "Set Chat Lock PIN", this.theme.surface, this.theme.textPrimary);
        buttonStyledButton8.setOnClickListener(new View.OnClickListener() { // from class: com.jarvis.meshchat.ui.MainActivity.20
            @Override // android.view.View.OnClickListener
            public final void onClick(View view2) {
                MainActivity.this.m199lambda$buildSettingsTab$45$comjarvismeshchatuiMainActivity(view2);
            }
        });
        linearLayoutMakeCard5.addView(buttonStyledButton8);
        linearLayout.addView(linearLayoutMakeCard5);
        addSpacer(linearLayout, 14);
        addSectionLabel(linearLayout, "NETWORK PRIVACY SHIELD (NEARBY PEERS)");
        LinearLayout linearLayoutMakeCard6 = makeCard();
        String networkPrivacyMode = this.app.prefs.getNetworkPrivacyMode();
        TextView textView3 = new TextView(this);
        if ("LOCKED".equals(networkPrivacyMode)) {
            str = "🔒 LOCKED (Join Passcode Required)";
        } else {
            str = "REQUEST".equals(networkPrivacyMode) ? "✋ REQUEST (Approval Needed)" : "🌍 OPEN (Anyone Nearby Can DM)";
        }
        textView3.setText("Current Mode: " + str + "\n🆘 SOS alerts ALWAYS bypass locks & relay up to 10 hops (target: 15+ nearest peers!).");
        textView3.setTextColor(this.theme.textSecondary);
        textView3.setTextSize(12.0f);
        textView3.setLineSpacing(0.0f, 1.3f);
        linearLayoutMakeCard6.addView(textView3);
        addSpacer(linearLayoutMakeCard6, 10);
        Button buttonStyledButton9 = styledButton("Change Network Privacy Mode", this.theme.accent, this.theme.accentText);
        buttonStyledButton9.setOnClickListener(new View.OnClickListener() { // from class: com.jarvis.meshchat.ui.MainActivity.21
            @Override // android.view.View.OnClickListener
            public final void onClick(View view2) {
                MainActivity.this.m200lambda$buildSettingsTab$46$comjarvismeshchatuiMainActivity(view2);
            }
        });
        linearLayoutMakeCard6.addView(buttonStyledButton9);
        addSpacer(linearLayoutMakeCard6, 8);
        Button buttonStyledButton10 = styledButton(this.app.prefs.hasNetworkPasscode() ? "Change Network Join Passcode" : "Set Network Join Passcode", this.theme.surface, this.theme.textPrimary);
        buttonStyledButton10.setOnClickListener(new View.OnClickListener() { // from class: com.jarvis.meshchat.ui.MainActivity.22
            @Override // android.view.View.OnClickListener
            public final void onClick(View view2) {
                MainActivity.this.m201lambda$buildSettingsTab$47$comjarvismeshchatuiMainActivity(view2);
            }
        });
        linearLayoutMakeCard6.addView(buttonStyledButton10);
        linearLayout.addView(linearLayoutMakeCard6);
        addSpacer(linearLayout, 14);
        addSectionLabel(linearLayout, Lang.tr("BLOCKED PEERS", "ब्लॉक किए गए पीयर्स"));
        LinearLayout blockedCard = makeCard();
        final List<Peer> blockedPeers = this.app.router.getBlockedPeers();
        TextView blockedInfo = new TextView(this);
        if (blockedPeers.isEmpty()) {
            blockedInfo.setText(Lang.tr(
                    "No blocked peers. Peers you block stay listed here even after deleting their chat.",
                    "कोई पीयर ब्लॉक नहीं है। चैट डिलीट करने के बाद भी ब्लॉक किए गए पीयर्स यहाँ दिखते रहेंगे।"));
        } else {
            blockedInfo.setText(Lang.tr(
                    blockedPeers.size() + " blocked peer(s). They can't message or call you (SOS still passes through).",
                    blockedPeers.size() + " पीयर ब्लॉक हैं। ये आपको मैसेज या कॉल नहीं कर सकते (SOS फिर भी आएगा)।"));
        }
        blockedInfo.setTextColor(this.theme.textSecondary);
        blockedInfo.setTextSize(12.0f);
        blockedInfo.setLineSpacing(0.0f, 1.3f);
        blockedCard.addView(blockedInfo);
        addSpacer(blockedCard, 10);
        Button manageBlockedBtn = styledButton(
                Lang.tr("Manage Blocked Peers (" + blockedPeers.size() + ")", "ब्लॉक किए गए पीयर्स देखें (" + blockedPeers.size() + ")"),
                this.theme.surface,
                blockedPeers.isEmpty() ? this.theme.textSecondary : this.theme.textPrimary);
        manageBlockedBtn.setOnClickListener(view2 -> showBlockedPeersDialog(blockedPeers));
        blockedCard.addView(manageBlockedBtn);
        linearLayout.addView(blockedCard);
        addSpacer(linearLayout, 14);
        addSectionLabel(linearLayout, Lang.tr("HYBRID / ONLINE P2P (TOR)", "हाइब्रिड / ऑनलाइन P2P (Tor)"));
        LinearLayout hybridCard = makeCard();
        String hybridMode = this.app.prefs.getHybridMode();
        String myOnion = this.app.prefs.getMyOnionAddress();
        int onionPeerCount = this.app.router.getOnlineOnionPeerCount();
        String torStatusLine;
        if ("OFFLINE".equals(hybridMode)) {
            torStatusLine = Lang.tr("⚪ Mode: OFFLINE ONLY (BLE/LAN mesh)", "⚪ मोड: सिर्फ़ ऑफ़लाइन (BLE/LAN मेश)");
        } else if (this.app.router.isTorActive()) {
            torStatusLine = Lang.tr("🟢 Tor P2P Active (SOCKS " + this.app.prefs.getTorSocksPort() + ")", "🟢 Tor P2P चालू है (SOCKS " + this.app.prefs.getTorSocksPort() + ")");
        } else if (this.app.router.isTorInternetAvailable()) {
            torStatusLine = Lang.tr("🟡 Internet OK — Tor not running in Termux", "🟡 इंटरनेट चालू — Termux में Tor बंद है");
        } else {
            torStatusLine = Lang.tr("⚪ Offline — Auto fallback to BLE/LAN mesh", "⚪ ऑफ़लाइन — अपने-आप BLE/LAN मेश चालू");
        }
        TextView hybridInfo = new TextView(this);
        hybridInfo.setText(torStatusLine
                + "\n" + Lang.tr("Mode: ", "मोड: ") + hybridMode
                + " • " + Lang.tr("Online peers: ", "ऑनलाइन पीयर्स: ") + onionPeerCount
                + "\n" + Lang.tr("My .onion: ", "मेरा .onion: ") + (myOnion.isEmpty() ? Lang.tr("Not set yet", "अभी सेट नहीं") : myOnion)
                + "\n" + Lang.tr("Zero central server. Data stays only on your phone.", "कोई सेंट्रल सर्वर नहीं। पूरा डेटा सिर्फ़ फ़ोन में रहता है।"));
        hybridInfo.setTextColor(this.theme.textSecondary);
        hybridInfo.setTextSize(12.0f);
        hybridInfo.setLineSpacing(0.0f, 1.3f);
        hybridCard.addView(hybridInfo);
        addSpacer(hybridCard, 10);
        Button hybridModeBtn = styledButton(Lang.tr("Switch Mode: " + hybridMode, "मोड बदलें: " + hybridMode), this.theme.accent, this.theme.accentText);
        hybridModeBtn.setOnClickListener(view2 -> showHybridModeDialog());
        hybridCard.addView(hybridModeBtn);
        addSpacer(hybridCard, 8);
        Button setOnionBtn = styledButton(myOnion.isEmpty() ? Lang.tr("Set My .onion Address", "अपना .onion पता सेट करें") : Lang.tr("Update My .onion Address", "अपना .onion पता बदलें"), this.theme.surface, this.theme.textPrimary);
        setOnionBtn.setOnClickListener(view2 -> showSetMyOnionDialog());
        hybridCard.addView(setOnionBtn);
        addSpacer(hybridCard, 8);
        Button copyInviteBtn = styledButton(Lang.tr("Create Invite Link (One-Time / Expiring)", "इनवाइट लिंक बनाएँ (वन-टाइम / एक्सपायरिंग)"), this.theme.surface, this.theme.textPrimary);
        copyInviteBtn.setOnClickListener(view2 -> showCreateInviteDialog());
        hybridCard.addView(copyInviteBtn);
        addSpacer(hybridCard, 8);
        int activeInvCount = this.app.db.getActiveInviteTokens().size();
        Button manageInvBtn = styledButton(Lang.tr("Manage Active Invites (" + activeInvCount + ")", "सक्रिय इनवाइट प्रबंधित करें (" + activeInvCount + ")"), this.theme.surface, this.theme.textPrimary);
        manageInvBtn.setOnClickListener(view2 -> showManageInvitesDialog());
        hybridCard.addView(manageInvBtn);
        addSpacer(hybridCard, 8);
        Button addPeerBtn = styledButton(Lang.tr("Add Online Peer (.onion Invite)", "ऑनलाइन पीयर जोड़ें (.onion इनवाइट)"), this.theme.surface, this.theme.textPrimary);
        addPeerBtn.setOnClickListener(view2 -> showAddOnlinePeerDialog());
        hybridCard.addView(addPeerBtn);
        addSpacer(hybridCard, 8);
        Button pingTorBtn = styledButton(Lang.tr("Check Tor & Ping Online Peers", "Tor जाँचें और ऑनलाइन पीयर्स को पिंग करें"), this.theme.surface, this.theme.textPrimary);
        pingTorBtn.setOnClickListener(view2 -> {
            this.app.router.triggerTorProbe();
            if (this.app.router.isTorActive()) {
                this.app.router.onTorBecameActive();
                Toast.makeText(this, Lang.tr("Tor active — pinged online peers!", "Tor चालू है — ऑनलाइन पीयर्स को पिंग भेजा गया!"), 0).show();
            } else {
                Toast.makeText(this, Lang.tr("Tor proxy not detected on 127.0.0.1:" + this.app.prefs.getTorSocksPort() + ". Start scripts/doomchat-tor.sh in Termux.", "127.0.0.1:" + this.app.prefs.getTorSocksPort() + " पर Tor नहीं मिला। Termux में scripts/doomchat-tor.sh चलाएँ।"), 1).show();
            }
            renderTab(3);
        });
        hybridCard.addView(pingTorBtn);
        linearLayout.addView(hybridCard);
        addSpacer(linearLayout, 14);
        addSectionLabel(linearLayout, Lang.tr("SAFETY, PRIVACY & LEGAL", "सुरक्षा, प्राइवेसी और नियम"));
        LinearLayout legalCard = makeCard();
        int reportCount = this.app.db.getSafetyReportCount();
        Button privacyBtn = styledButton(Lang.tr("Privacy Policy", "प्राइवेसी पॉलिसी"), this.theme.surface, this.theme.textPrimary);
        privacyBtn.setOnClickListener(view2 -> SafetyHelper.openUrl(this, SafetyHelper.PRIVACY_POLICY_URL));
        legalCard.addView(privacyBtn);
        addSpacer(legalCard, 8);
        Button termsBtn = styledButton(Lang.tr("Terms of Use & Community Rules", "उपयोग की शर्तें और नियम"), this.theme.surface, this.theme.textPrimary);
        termsBtn.setOnClickListener(view2 -> SafetyHelper.showTermsDialog(this, false, null));
        legalCard.addView(termsBtn);
        addSpacer(legalCard, 8);
        Button reportsBtn = styledButton(
                Lang.tr("Local Safety Reports (" + reportCount + ")", "लोकल सेफ़्टी रिपोर्ट्स (" + reportCount + ")"),
                this.theme.surface,
                reportCount == 0 ? this.theme.textSecondary : this.theme.textPrimary);
        reportsBtn.setOnClickListener(view2 -> SafetyHelper.showLocalReportsDialog(this, () -> renderTab(3)));
        legalCard.addView(reportsBtn);
        linearLayout.addView(legalCard);
        addSpacer(linearLayout, 14);
        addSectionLabel(linearLayout, "EMERGENCY / PANIC WIPE");
        LinearLayout linearLayoutMakeCard7 = makeCard();
        TextView textView4 = new TextView(this);
        textView4.setText("Instantly delete all offline chats, peers, and generate a fresh encryption keypair.");
        textView4.setTextColor(this.theme.textSecondary);
        textView4.setTextSize(12.5f);
        linearLayoutMakeCard7.addView(textView4);
        addSpacer(linearLayoutMakeCard7, 10);
        Button buttonStyledButton11 = styledButton(Lang.tr("Panic Wipe All Data & Reset ID", "सभी डेटा हटाएं और नई आईडी बनाएं"), this.theme.sos, -1);
        buttonStyledButton11.setOnClickListener(new View.OnClickListener() { // from class: com.jarvis.meshchat.ui.MainActivity.23
            @Override // android.view.View.OnClickListener
            public final void onClick(View view2) {
                MainActivity.this.m203lambda$buildSettingsTab$49$comjarvismeshchatuiMainActivity(view2);
            }
        });
        linearLayoutMakeCard7.addView(buttonStyledButton11);
        linearLayout.addView(linearLayoutMakeCard7);
    }

    /* JADX INFO: renamed from: lambda$buildSettingsTab$26$com-jarvis-meshchat-ui-MainActivity, reason: not valid java name */
    /* synthetic */ void m180lambda$buildSettingsTab$26$comjarvismeshchatuiMainActivity(View view) {
        this.app.prefs.setAppLanguage("en");
        updateTabHighlights();
        renderTab(3);
    }

    /* JADX INFO: renamed from: lambda$buildSettingsTab$27$com-jarvis-meshchat-ui-MainActivity, reason: not valid java name */
    /* synthetic */ void m181lambda$buildSettingsTab$27$comjarvismeshchatuiMainActivity(View view) {
        this.app.prefs.setAppLanguage("hi");
        updateTabHighlights();
        renderTab(3);
    }

    /* JADX INFO: renamed from: lambda$buildSettingsTab$28$com-jarvis-meshchat-ui-MainActivity, reason: not valid java name */
    /* synthetic */ void m182lambda$buildSettingsTab$28$comjarvismeshchatuiMainActivity(View view) {
        showNicknameDialog();
    }

    /* JADX INFO: renamed from: lambda$buildSettingsTab$29$com-jarvis-meshchat-ui-MainActivity, reason: not valid java name */
    /* synthetic */ void m183lambda$buildSettingsTab$29$comjarvismeshchatuiMainActivity(View view) {
        showStatusTagDialog();
    }

    private void applyThemeMode(String modeId) {
        this.app.prefs.setThemeId(modeId);
        this.theme = AppTheme.byId(modeId);
        updateChromeColors();
        updateStatusPill(this.app.router.getStatusSummary());
        renderTab(3);
    }

    /* JADX INFO: renamed from: lambda$buildSettingsTab$30$com-jarvis-meshchat-ui-MainActivity, reason: not valid java name */
    /* synthetic */ void m184lambda$buildSettingsTab$30$comjarvismeshchatuiMainActivity(AppTheme appTheme, View view) {
        applyThemeMode(appTheme.id);
    }

    /* JADX INFO: renamed from: lambda$buildSettingsTab$31$com-jarvis-meshchat-ui-MainActivity, reason: not valid java name */
    /* synthetic */ void m185lambda$buildSettingsTab$31$comjarvismeshchatuiMainActivity(boolean z) {
        this.app.prefs.setMeshRunning(z);
        if (!z) {
            MeshService.stopService(this);
        } else {
            MeshService.startService(this);
        }
    }

    /* JADX INFO: renamed from: lambda$buildSettingsTab$32$com-jarvis-meshchat-ui-MainActivity, reason: not valid java name */
    /* synthetic */ void m186lambda$buildSettingsTab$32$comjarvismeshchatuiMainActivity(boolean z) {
        this.app.prefs.setRelayEnabled(z);
    }

    /* JADX INFO: renamed from: lambda$buildSettingsTab$33$com-jarvis-meshchat-ui-MainActivity, reason: not valid java name */
    /* synthetic */ void m187lambda$buildSettingsTab$33$comjarvismeshchatuiMainActivity(boolean z) {
        this.app.prefs.setReadReceiptsEnabled(z);
    }

    /* JADX INFO: renamed from: lambda$buildSettingsTab$34$com-jarvis-meshchat-ui-MainActivity, reason: not valid java name */
    /* synthetic */ void m188lambda$buildSettingsTab$34$comjarvismeshchatuiMainActivity(boolean z) {
        this.app.prefs.setBleEnabled(z);
        MeshService.refreshTransports(this);
    }

    /* JADX INFO: renamed from: lambda$buildSettingsTab$35$com-jarvis-meshchat-ui-MainActivity, reason: not valid java name */
    /* synthetic */ void m189lambda$buildSettingsTab$35$comjarvismeshchatuiMainActivity(boolean z) {
        this.app.prefs.setLanEnabled(z);
        MeshService.refreshTransports(this);
    }

    /* JADX INFO: renamed from: lambda$buildSettingsTab$36$com-jarvis-meshchat-ui-MainActivity, reason: not valid java name */
    /* synthetic */ void m190lambda$buildSettingsTab$36$comjarvismeshchatuiMainActivity(boolean z) {
        this.app.prefs.setNotificationsEnabled(z);
    }

    /* JADX INFO: renamed from: lambda$buildSettingsTab$37$com-jarvis-meshchat-ui-MainActivity, reason: not valid java name */
    /* synthetic */ void m191lambda$buildSettingsTab$37$comjarvismeshchatuiMainActivity(boolean z) {
        this.app.prefs.setBatterySaver(z);
        MeshService.refreshTransports(this);
    }

    /* JADX INFO: renamed from: lambda$buildSettingsTab$38$com-jarvis-meshchat-ui-MainActivity, reason: not valid java name */
    /* synthetic */ void m192lambda$buildSettingsTab$38$comjarvismeshchatuiMainActivity(View view) {
        showTonePicker();
    }

    /* JADX INFO: renamed from: lambda$buildSettingsTab$39$com-jarvis-meshchat-ui-MainActivity, reason: not valid java name */
    /* synthetic */ void m193lambda$buildSettingsTab$39$comjarvismeshchatuiMainActivity(View view) {
        showTtlDialog();
    }

    /* JADX INFO: renamed from: lambda$buildSettingsTab$40$com-jarvis-meshchat-ui-MainActivity, reason: not valid java name */
    /* synthetic */ void m194lambda$buildSettingsTab$40$comjarvismeshchatuiMainActivity(View view) {
        showFontDialog();
    }

    /* JADX INFO: renamed from: lambda$buildSettingsTab$41$com-jarvis-meshchat-ui-MainActivity, reason: not valid java name */
    /* synthetic */ void m195lambda$buildSettingsTab$41$comjarvismeshchatuiMainActivity(boolean z) {
        this.app.prefs.setUseBiometricForChatLock(z);
    }

    /* JADX INFO: renamed from: lambda$buildSettingsTab$45$com-jarvis-meshchat-ui-MainActivity, reason: not valid java name */
    /* synthetic */ void m199lambda$buildSettingsTab$45$comjarvismeshchatuiMainActivity(View view) {
        if (this.app.prefs.hasChatLockPin()) {
            ChatLockHelper.verifyToUnlock(this, "Verify Current PIN", new Runnable() { // from class: com.jarvis.meshchat.ui.MainActivity.63
                @Override // java.lang.Runnable
                public final void run() {
                    MainActivity.this.m197lambda$buildSettingsTab$43$comjarvismeshchatuiMainActivity();
                }
            });
        } else {
            ChatLockHelper.showSetPinDialog(this, new Runnable() { // from class: com.jarvis.meshchat.ui.MainActivity.64
                @Override // java.lang.Runnable
                public final void run() {
                    MainActivity.this.m198lambda$buildSettingsTab$44$comjarvismeshchatuiMainActivity();
                }
            });
        }
    }

    /* JADX INFO: renamed from: lambda$buildSettingsTab$42$com-jarvis-meshchat-ui-MainActivity, reason: not valid java name */
    /* synthetic */ void m196lambda$buildSettingsTab$42$comjarvismeshchatuiMainActivity() {
        renderTab(3);
    }

    /* JADX INFO: renamed from: lambda$buildSettingsTab$43$com-jarvis-meshchat-ui-MainActivity, reason: not valid java name */
    /* synthetic */ void m197lambda$buildSettingsTab$43$comjarvismeshchatuiMainActivity() {
        ChatLockHelper.showSetPinDialog(this, new Runnable() { // from class: com.jarvis.meshchat.ui.MainActivity.45
            @Override // java.lang.Runnable
            public final void run() {
                MainActivity.this.m196lambda$buildSettingsTab$42$comjarvismeshchatuiMainActivity();
            }
        });
    }

    /* JADX INFO: renamed from: lambda$buildSettingsTab$44$com-jarvis-meshchat-ui-MainActivity, reason: not valid java name */
    /* synthetic */ void m198lambda$buildSettingsTab$44$comjarvismeshchatuiMainActivity() {
        renderTab(3);
    }

    /* JADX INFO: renamed from: lambda$buildSettingsTab$46$com-jarvis-meshchat-ui-MainActivity, reason: not valid java name */
    /* synthetic */ void m200lambda$buildSettingsTab$46$comjarvismeshchatuiMainActivity(View view) {
        showNetworkPrivacyDialog();
    }

    /* JADX INFO: renamed from: lambda$buildSettingsTab$47$com-jarvis-meshchat-ui-MainActivity, reason: not valid java name */
    /* synthetic */ void m201lambda$buildSettingsTab$47$comjarvismeshchatuiMainActivity(View view) {
        showSetNetworkPasscodeDialog(null);
    }

    /* JADX INFO: renamed from: lambda$buildSettingsTab$49$com-jarvis-meshchat-ui-MainActivity, reason: not valid java name */
    /* synthetic */ void m203lambda$buildSettingsTab$49$comjarvismeshchatuiMainActivity(View view) {
        TextView textView = new TextView(this);
        textView.setText(Lang.tr("All offline messages, channels, peers, chat locks, and your current EC encryption keypair will be permanently deleted.", "सभी ऑफ़लाइन संदेश, चैनल, पीयर, चैट लॉक और आपकी पुरानी एन्क्रिप्शन कुंजी स्थायी रूप से मिटा दी जाएगी।"));
        textView.setTextColor(this.theme.textSecondary);
        textView.setTextSize(13.0f);
        ModernSheet.showCustomSheet(this, this.theme, Lang.tr("⚠ Panic Wipe All Data?", "⚠ सभी डेटा मिटाएं?"), textView, Lang.tr("WIPE NOW", "अभी मिटाएं"), this.theme.sos, -1, new Runnable() { // from class: com.jarvis.meshchat.ui.MainActivity.70
            @Override // java.lang.Runnable
            public final void run() {
                MainActivity.this.m202lambda$buildSettingsTab$48$comjarvismeshchatuiMainActivity();
            }
        });
    }

    /* JADX INFO: renamed from: lambda$buildSettingsTab$48$com-jarvis-meshchat-ui-MainActivity, reason: not valid java name */
    /* synthetic */ void m202lambda$buildSettingsTab$48$comjarvismeshchatuiMainActivity() {
        this.app.panicWipeIdentityAndData();
        Toast.makeText(this, Lang.tr("All local data wiped & new identity created!", "सभी डेटा मिट गया और नई आईडी बन गई!"), 0).show();
        renderTab(3);
    }

    private EditText makeThemedField(String str, String str2) {
        EditText editText = new EditText(this);
        editText.setHint(str);
        if (str2 != null) {
            editText.setText(str2);
        }
        editText.setTextColor(this.theme.textPrimary);
        editText.setHintTextColor(this.theme.textSecondary);
        editText.setBackground(UiUtils.roundRectStroke(this.theme.card, this.theme.divider, 1.0f, 14.0f, this));
        editText.setPadding(UiUtils.dp(this, 14.0f), UiUtils.dp(this, 12.0f), UiUtils.dp(this, 14.0f), UiUtils.dp(this, 12.0f));
        return editText;
    }

    private void showSosDialog() {
        LinearLayout linearLayout = new LinearLayout(this);
        linearLayout.setOrientation(1);
        TextView textView = new TextView(this);
        textView.setText(Lang.tr("This high-priority emergency alert bypasses all privacy locks and relays up to 10 hops (target: 15+ nearest DoomChat phones) with an alarm notification.", "यह आपातकालीन अलर्ट सभी प्राइवेसी लॉक को पार करके अधिकतम 10 हॉप्स तक (लक्ष्य: 15+ नज़दीकी DoomChat फोन) अलार्म के साथ भेजा जाएगा।"));
        textView.setTextColor(this.theme.textSecondary);
        textView.setTextSize(13.0f);
        textView.setLineSpacing(0.0f, 1.3f);
        textView.setPadding(0, 0, 0, UiUtils.dp(this, 12.0f));
        linearLayout.addView(textView);
        final EditText editTextMakeThemedField = makeThemedField(Lang.tr("Optional message (e.g. Need help near Gate 2)", "वैकल्पिक संदेश (जैसे गेट 2 पर मदद चाहिए)"), null);
        linearLayout.addView(editTextMakeThemedField);
        ModernSheet.showCustomSheet(this, this.theme, Lang.tr("🆘 Broadcast Emergency SOS", "🆘 आपातकालीन SOS भेजें"), linearLayout, Lang.tr("SEND SOS", "SOS भेजें"), this.theme.sos, -1, new Runnable() { // from class: com.jarvis.meshchat.ui.MainActivity.33
            @Override // java.lang.Runnable
            public final void run() {
                MainActivity.this.m230lambda$showSosDialog$50$comjarvismeshchatuiMainActivity(editTextMakeThemedField);
            }
        });
    }

    /* JADX INFO: renamed from: lambda$showSosDialog$50$com-jarvis-meshchat-ui-MainActivity, reason: not valid java name */
    /* synthetic */ void m230lambda$showSosDialog$50$comjarvismeshchatuiMainActivity(EditText editText) {
        this.app.router.sendSos(editText.getText().toString());
        Toast.makeText(this, Lang.tr("Emergency SOS broadcasted! (TTL 10 • targeting 15+ peers)", "आपातकालीन SOS भेजा गया! (TTL 10 • लक्ष्य 15+ फोन)"), 1).show();
        m172lambda$buildChatsTab$8$comjarvismeshchatuiMainActivity("nearby", Lang.tr("Nearby Broadcast", "आस-पास ब्रॉडकास्ट"));
    }

    private void showNicknameDialog() {
        LinearLayout linearLayout = new LinearLayout(this);
        linearLayout.setOrientation(1);
        final EditText editTextMakeThemedField = makeThemedField(Lang.tr("Display name", "आपका नाम"), this.app.prefs.getNickname());
        editTextMakeThemedField.setSelection(editTextMakeThemedField.getText().length());
        linearLayout.addView(editTextMakeThemedField);
        ModernSheet.showCustomSheet(this, this.theme, Lang.tr("Change Display Name", "नाम बदलें"), linearLayout, Lang.tr("Save", "सेव करें"), this.theme.accent, this.theme.accentText, new Runnable() { // from class: com.jarvis.meshchat.ui.MainActivity.67
            @Override // java.lang.Runnable
            public final void run() {
                MainActivity.this.m228lambda$showNicknameDialog$51$comjarvismeshchatuiMainActivity(editTextMakeThemedField);
            }
        });
    }

    /* JADX INFO: renamed from: lambda$showNicknameDialog$51$com-jarvis-meshchat-ui-MainActivity, reason: not valid java name */
    /* synthetic */ void m228lambda$showNicknameDialog$51$comjarvismeshchatuiMainActivity(EditText editText) {
        String strTrim = editText.getText().toString().trim();
        if (!strTrim.isEmpty()) {
            this.app.prefs.setNickname(strTrim);
            this.app.router.sendHelloBeacon();
            renderTab(3);
        }
    }

    private void showCreateChannelDialog() {
        LinearLayout linearLayout = new LinearLayout(this);
        linearLayout.setOrientation(1);
        final EditText editTextMakeThemedField = makeThemedField(Lang.tr("Channel name (e.g. campus, squad)", "चैनल का नाम (जैसे team, squad)"), null);
        final EditText editTextMakeThemedField2 = makeThemedField(Lang.tr("Description (optional)", "विवरण (वैकल्पिक)"), null);
        final EditText editTextMakeThemedField3 = makeThemedField(Lang.tr("Encryption passphrase (optional)", "एन्क्रिप्शन पासफ़्रेज़ (वैकल्पिक)"), null);
        editTextMakeThemedField3.setInputType(129);
        LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(-1, -2);
        layoutParams.bottomMargin = UiUtils.dp(this, 8.0f);
        linearLayout.addView(editTextMakeThemedField, layoutParams);
        linearLayout.addView(editTextMakeThemedField2, new LinearLayout.LayoutParams(layoutParams));
        linearLayout.addView(editTextMakeThemedField3, new LinearLayout.LayoutParams(layoutParams));
        ModernSheet.showCustomSheet(this, this.theme, Lang.tr("# Create or Join Channel", "# चैनल बनाएं या जुड़ें"), linearLayout, Lang.tr("Save & Open", "सेव और खोलें"), this.theme.accent, this.theme.accentText, new Runnable() { // from class: com.jarvis.meshchat.ui.MainActivity.65
            @Override // java.lang.Runnable
            public final void run() {
                MainActivity.this.m219x3470b47d(editTextMakeThemedField, editTextMakeThemedField2, editTextMakeThemedField3);
            }
        });
    }

    /* JADX INFO: renamed from: lambda$showCreateChannelDialog$52$com-jarvis-meshchat-ui-MainActivity, reason: not valid java name */
    /* synthetic */ void m219x3470b47d(EditText editText, EditText editText2, EditText editText3) {
        String strReplaceAll = editText.getText().toString().trim().toLowerCase().replaceAll("[^a-z0-9_-]", "");
        if (strReplaceAll.isEmpty()) {
            Toast.makeText(this, Lang.tr("Please enter a valid channel name", "कृपया सही चैनल नाम डालें"), 0).show();
            return;
        }
        Channel channel = new Channel(strReplaceAll, editText2.getText().toString().trim(), editText3.getText().toString());
        this.app.db.saveChannel(channel);
        renderTab(1);
        m172lambda$buildChatsTab$8$comjarvismeshchatuiMainActivity(channel.getConversationId(), "#" + channel.name);
    }

    private void showChannelPasswordDialog(final Channel channel) {
        LinearLayout linearLayout = new LinearLayout(this);
        linearLayout.setOrientation(1);
        final EditText editTextMakeThemedField = makeThemedField(Lang.tr("Leave blank to remove encryption", "लॉक हटाने के लिए खाली छोड़ें"), "");
        editTextMakeThemedField.setInputType(129);
        linearLayout.addView(editTextMakeThemedField);
        ModernSheet.showCustomSheet(this, this.theme, Lang.tr("Passphrase for #" + channel.name, "#" + channel.name + " के लिए पासफ़्रेज़"), linearLayout, Lang.tr("Save", "सेव करें"), this.theme.accent, this.theme.accentText, new Runnable() { // from class: com.jarvis.meshchat.ui.MainActivity.44
            @Override // java.lang.Runnable
            public final void run() {
                MainActivity.this.m216xaf687287(channel, editTextMakeThemedField);
            }
        });
    }

    /* JADX INFO: renamed from: lambda$showChannelPasswordDialog$53$com-jarvis-meshchat-ui-MainActivity, reason: not valid java name */
    /* synthetic */ void m216xaf687287(Channel channel, EditText editText) {
        channel.passphrase = editText.getText().toString();
        this.app.db.saveChannel(channel);
        renderTab(1);
    }

    private void showTtlDialog() {
        int defaultTtl = this.app.prefs.getDefaultTtl();
        ArrayList arrayList = new ArrayList();
        int[] iArr = {2, 3, 5, 7};
        String[] strArr = {Lang.tr("2 Hops (Short Range)", "2 हॉप्स (छोटी रेंज)"), Lang.tr("3 Hops (Medium)", "3 हॉप्स (मध्यम रेंज)"), Lang.tr("5 Hops (Recommended)", "5 हॉप्स (अनुशंसित)"), Lang.tr("7 Hops (Maximum)", "7 हॉप्स (अधिकतम)")};
        String[] strArr2 = {"LOW", "MED", "DEF", "MAX"};
        for (int i = 0; i < 4; i++) {
            final int i2 = iArr[i];
            arrayList.add(new ModernSheet.Option("📡", strArr[i], Lang.tr("Forwards packets through up to " + i2 + " nearby phones", "पैकेट को अधिकतम " + i2 + " नज़दीकी फोन तक आगे भेजेगा"), strArr2[i], this.theme.accent, defaultTtl == i2, new Runnable() { // from class: com.jarvis.meshchat.ui.MainActivity.66
                @Override // java.lang.Runnable
                public final void run() {
                    MainActivity.this.m234lambda$showTtlDialog$54$comjarvismeshchatuiMainActivity(i2);
                }
            }));
        }
        ModernSheet.showOptions(this, this.theme, Lang.tr("Max Relay Hops (TTL)", "अधिकतम रिले हॉप्स (TTL)"), Lang.tr("Controls how far messages travel across mesh phones", "तय करें संदेश मेश में कितनी दूर तक जाएं"), arrayList);
    }

    /* JADX INFO: renamed from: lambda$showTtlDialog$54$com-jarvis-meshchat-ui-MainActivity, reason: not valid java name */
    /* synthetic */ void m234lambda$showTtlDialog$54$comjarvismeshchatuiMainActivity(int i) {
        this.app.prefs.setDefaultTtl(i);
        renderTab(3);
    }

    private void showFontDialog() {
        float fontScale = this.app.prefs.getFontScale();
        ArrayList arrayList = new ArrayList();
        float[] fArr = {0.9f, 1.0f, 1.15f, 1.3f};
        String[] strArr = {Lang.tr("Small", "छोटा"), Lang.tr("Normal", "सामान्य"), Lang.tr("Large", "बड़ा"), Lang.tr("Extra Large", "अतिरिक्त बड़ा")};
        for (int i = 0; i < 4; i++) {
            final float f = fArr[i];
            arrayList.add(new ModernSheet.Option("Aa", strArr[i], Math.round(100.0f * f) + "%", "", this.theme.accent, Math.abs(fontScale - f) < 0.02f, new Runnable() { // from class: com.jarvis.meshchat.ui.MainActivity.47
                @Override // java.lang.Runnable
                public final void run() {
                    MainActivity.this.m220lambda$showFontDialog$55$comjarvismeshchatuiMainActivity(f);
                }
            }));
        }
        ModernSheet.showOptions(this, this.theme, Lang.tr("Chat Font Size", "चैट फ़ॉन्ट साइज़"), "", arrayList);
    }

    /* JADX INFO: renamed from: lambda$showFontDialog$55$com-jarvis-meshchat-ui-MainActivity, reason: not valid java name */
    /* synthetic */ void m220lambda$showFontDialog$55$comjarvismeshchatuiMainActivity(float f) {
        this.app.prefs.setFontScale(f);
        renderTab(3);
    }

    private void showStatusTagDialog() {
        final String statusTag = this.app.prefs.getStatusTag();
        String[][] strArr = {new String[]{"🟢", Lang.tr("Available", "उपलब्ध"), "🟢 Available"}, new String[]{"🔋", Lang.tr("Low Battery", "बैटरी कम"), "🔋 Low Battery"}, new String[]{"🚗", Lang.tr("On the Move", "रास्ते में"), "🚗 On the Move"}, new String[]{"🏕", Lang.tr("Camping / Trek", "कैंपिंग / ट्रैक"), "🏕 Camping / Trek"}, new String[]{"🔕", Lang.tr("Busy", "व्यस्त"), "🔕 Busy"}, new String[]{"🆘", Lang.tr("Need Supplies", "मदद / सामान चाहिए"), "🆘 Need Supplies"}};
        ArrayList arrayList = new ArrayList();
        for (int i = 0; i < 6; i++) {
            String[] strArr2 = strArr[i];
            final String str = strArr2[2];
            arrayList.add(new ModernSheet.Option(strArr2[0], strArr2[1], "", "", this.theme.accent, str.equals(statusTag), new Runnable() { // from class: com.jarvis.meshchat.ui.MainActivity.11
                @Override // java.lang.Runnable
                public final void run() {
                    MainActivity.this.m231x24225f40(str);
                }
            }));
        }
        arrayList.add(new ModernSheet.Option("✏️", Lang.tr("Custom Status...", "कस्टम स्टेटस..."), Lang.tr("Type your own short status message", "अपना छोटा स्टेटस लिखें"), "", this.theme.online, false, new Runnable() { // from class: com.jarvis.meshchat.ui.MainActivity.12
            @Override // java.lang.Runnable
            public final void run() {
                MainActivity.this.m233x4b720642(statusTag);
            }
        }));
        ModernSheet.showOptions(this, this.theme, Lang.tr("Broadcast Offline Status", "ऑफ़लाइन स्टेटस चुनें"), Lang.tr("Shown next to your name on nearby phones", "आस-पास के फोन पर आपके नाम के साथ दिखेगा"), arrayList);
    }

    /* JADX INFO: renamed from: lambda$showStatusTagDialog$56$com-jarvis-meshchat-ui-MainActivity, reason: not valid java name */
    /* synthetic */ void m231x24225f40(String str) {
        this.app.prefs.setStatusTag(str);
        this.app.router.sendHelloBeacon();
        renderTab(3);
    }

    /* JADX INFO: renamed from: lambda$showStatusTagDialog$58$com-jarvis-meshchat-ui-MainActivity, reason: not valid java name */
    /* synthetic */ void m233x4b720642(String str) {
        LinearLayout linearLayout = new LinearLayout(this);
        linearLayout.setOrientation(1);
        final EditText editTextMakeThemedField = makeThemedField(Lang.tr("Your status...", "आपका स्टेटस..."), str);
        linearLayout.addView(editTextMakeThemedField);
        ModernSheet.showCustomSheet(this, this.theme, Lang.tr("Custom Status", "कस्टम स्टेटस"), linearLayout, Lang.tr("Save", "सेव करें"), this.theme.accent, this.theme.accentText, new Runnable() { // from class: com.jarvis.meshchat.ui.MainActivity.51
            @Override // java.lang.Runnable
            public final void run() {
                MainActivity.this.m232x37ca32c1(editTextMakeThemedField);
            }
        });
    }

    /* JADX INFO: renamed from: lambda$showStatusTagDialog$57$com-jarvis-meshchat-ui-MainActivity, reason: not valid java name */
    /* synthetic */ void m232x37ca32c1(EditText editText) {
        this.app.prefs.setStatusTag(editText.getText().toString());
        this.app.router.sendHelloBeacon();
        renderTab(3);
    }

    private void showTonePicker() {
        Intent intent = new Intent("android.intent.action.RINGTONE_PICKER");
        intent.putExtra("android.intent.extra.ringtone.TYPE", 2);
        intent.putExtra("android.intent.extra.ringtone.SHOW_DEFAULT", true);
        intent.putExtra("android.intent.extra.ringtone.SHOW_SILENT", true);
        String notifToneUri = this.app.prefs.getNotifToneUri();
        if (!notifToneUri.isEmpty() && !"default".equals(notifToneUri)) {
            intent.putExtra("android.intent.extra.ringtone.EXISTING_URI", Uri.parse(notifToneUri));
        }
        try {
            startActivityForResult(intent, REQ_RINGTONE);
        } catch (Exception e) {
            Toast.makeText(this, "Ringtone picker unavailable on this device", 0).show();
        }
    }

    @Override // android.app.Activity
    protected void onActivityResult(int i, int i2, Intent intent) {
        super.onActivityResult(i, i2, intent);
        if (i == REQ_RINGTONE && i2 == -1 && intent != null) {
            Uri uri = (Uri) intent.getParcelableExtra("android.intent.extra.ringtone.PICKED_URI");
            this.app.prefs.setNotifToneUri(uri == null ? "" : uri.toString());
            this.app.notifications.recreateMessageChannelWithTone();
            Toast.makeText(this, uri == null ? "Notifications set to Silent" : "Custom notification tone updated!", 0).show();
        }
    }

    private View makeConversationCard(String str, String str2, String str3, String str4, String str5, int i, int i2, String str6, final Runnable runnable) {
        LinearLayout linearLayout = new LinearLayout(this);
        linearLayout.setOrientation(0);
        linearLayout.setGravity(16);
        linearLayout.setPadding(UiUtils.dp(this, 12.0f), UiUtils.dp(this, 12.0f), UiUtils.dp(this, 12.0f), UiUtils.dp(this, 12.0f));
        linearLayout.setBackground(UiUtils.roundRect(this.theme.card, 14.0f, this));
        TextView textView = new TextView(this);
        textView.setText(str5);
        textView.setTextColor(-1);
        textView.setTextSize(15.0f);
        textView.setTypeface(null, 1);
        textView.setGravity(17);
        textView.setBackground(UiUtils.circle(i));
        LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(UiUtils.dp(this, 46.0f), UiUtils.dp(this, 46.0f));
        layoutParams.rightMargin = UiUtils.dp(this, 12.0f);
        linearLayout.addView(textView, layoutParams);
        LinearLayout linearLayout2 = new LinearLayout(this);
        linearLayout2.setOrientation(1);
        linearLayout2.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1.0f));
        LinearLayout linearLayout3 = new LinearLayout(this);
        linearLayout3.setOrientation(0);
        linearLayout3.setGravity(16);
        TextView textView2 = new TextView(this);
        textView2.setText(str2);
        textView2.setTextColor(this.theme.textPrimary);
        textView2.setTextSize(15.0f);
        textView2.setTypeface(null, 1);
        textView2.setSingleLine(true);
        textView2.setEllipsize(TextUtils.TruncateAt.END);
        textView2.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1.0f));
        linearLayout3.addView(textView2);
        TextView textView3 = new TextView(this);
        textView3.setText(str4);
        textView3.setTextColor(this.theme.textSecondary);
        textView3.setTextSize(11.0f);
        linearLayout3.addView(textView3);
        linearLayout2.addView(linearLayout3);
        LinearLayout linearLayout4 = new LinearLayout(this);
        linearLayout4.setOrientation(0);
        linearLayout4.setGravity(16);
        linearLayout4.setPadding(0, UiUtils.dp(this, 3.0f), 0, 0);
        TextView textView4 = new TextView(this);
        textView4.setText(str3);
        textView4.setTextColor(this.theme.textSecondary);
        textView4.setTextSize(12.5f);
        textView4.setSingleLine(true);
        textView4.setEllipsize(TextUtils.TruncateAt.END);
        textView4.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1.0f));
        linearLayout4.addView(textView4);
        if (i2 > 0) {
            TextView textView5 = new TextView(this);
            textView5.setText(String.valueOf(i2));
            textView5.setTextColor(this.theme.accentText);
            textView5.setTextSize(11.0f);
            textView5.setTypeface(null, 1);
            textView5.setGravity(17);
            textView5.setPadding(UiUtils.dp(this, 7.0f), UiUtils.dp(this, 2.0f), UiUtils.dp(this, 7.0f), UiUtils.dp(this, 2.0f));
            textView5.setBackground(UiUtils.roundRect(this.theme.accent, 12.0f, this));
            linearLayout4.addView(textView5);
        } else if (str6 != null && !str6.isEmpty()) {
            TextView textView6 = new TextView(this);
            textView6.setText(str6);
            boolean zEquals = "ONLINE".equals(str6);
            AppTheme appTheme = this.theme;
            textView6.setTextColor(zEquals ? appTheme.online : appTheme.accent);
            textView6.setTextSize(10.0f);
            textView6.setTypeface(null, 1);
            textView6.setPadding(UiUtils.dp(this, 6.0f), UiUtils.dp(this, 2.0f), UiUtils.dp(this, 6.0f), UiUtils.dp(this, 2.0f));
            boolean zEquals2 = "ONLINE".equals(str6);
            AppTheme appTheme2 = this.theme;
            textView6.setBackground(UiUtils.roundRect(adjustAlpha(zEquals2 ? appTheme2.online : appTheme2.accent, 0.14f), 8.0f, this));
            linearLayout4.addView(textView6);
        }
        linearLayout2.addView(linearLayout4);
        linearLayout.addView(linearLayout2);
        linearLayout.setOnClickListener(new View.OnClickListener() { // from class: com.jarvis.meshchat.ui.MainActivity.46
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                runnable.run();
            }
        });
        return linearLayout;
    }

    private LinearLayout makeCard() {
        LinearLayout linearLayout = new LinearLayout(this);
        linearLayout.setOrientation(1);
        linearLayout.setPadding(UiUtils.dp(this, 14.0f), UiUtils.dp(this, 12.0f), UiUtils.dp(this, 14.0f), UiUtils.dp(this, 12.0f));
        linearLayout.setBackground(UiUtils.roundRect(this.theme.card, 14.0f, this));
        return linearLayout;
    }

    private Button styledButton(String str, int i, int i2) {
        Button button = new Button(this);
        button.setText(str);
        button.setAllCaps(false);
        button.setTextColor(i2);
        button.setTypeface(null, 1);
        button.setBackground(UiUtils.roundRect(i, 12.0f, this));
        return button;
    }

    private void addToggleRow(LinearLayout linearLayout, String str, String str2, boolean z, final BoolCb boolCb) {
        LinearLayout linearLayout2 = new LinearLayout(this);
        linearLayout2.setOrientation(0);
        linearLayout2.setGravity(16);
        linearLayout2.setPadding(0, UiUtils.dp(this, 8.0f), 0, UiUtils.dp(this, 8.0f));
        LinearLayout linearLayout3 = new LinearLayout(this);
        linearLayout3.setOrientation(1);
        linearLayout3.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1.0f));
        TextView textView = new TextView(this);
        textView.setText(str);
        textView.setTextColor(this.theme.textPrimary);
        textView.setTextSize(14.0f);
        textView.setTypeface(null, 1);
        TextView textView2 = new TextView(this);
        textView2.setText(str2);
        textView2.setTextColor(this.theme.textSecondary);
        textView2.setTextSize(11.5f);
        linearLayout3.addView(textView);
        linearLayout3.addView(textView2);
        linearLayout2.addView(linearLayout3);
        Switch r9 = new Switch(this);
        r9.setChecked(z);
        r9.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() { // from class: com.jarvis.meshchat.ui.MainActivity.3
            @Override // android.widget.CompoundButton.OnCheckedChangeListener
            public final void onCheckedChanged(CompoundButton compoundButton, boolean z2) {
                boolCb.onChange(z2);
            }
        });
        linearLayout2.addView(r9);
        linearLayout.addView(linearLayout2);
    }

    private void addSectionLabel(LinearLayout linearLayout, String str) {
        TextView textView = new TextView(this);
        textView.setText(str);
        textView.setTextColor(this.theme.textSecondary);
        textView.setTextSize(11.5f);
        textView.setTypeface(null, 1);
        textView.setPadding(UiUtils.dp(this, 4.0f), 0, 0, UiUtils.dp(this, 8.0f));
        linearLayout.addView(textView);
    }

    private View makeEmptyState(String str) {
        TextView textView = new TextView(this);
        textView.setText(str);
        textView.setTextColor(this.theme.textSecondary);
        textView.setTextSize(13.5f);
        textView.setGravity(17);
        textView.setLineSpacing(0.0f, 1.3f);
        textView.setPadding(UiUtils.dp(this, 20.0f), UiUtils.dp(this, 28.0f), UiUtils.dp(this, 20.0f), UiUtils.dp(this, 28.0f));
        textView.setBackground(UiUtils.roundRectStroke(this.theme.card, this.theme.divider, 1.0f, 14.0f, this));
        return textView;
    }

    private void addSpacer(LinearLayout linearLayout, int i) {
        linearLayout.addView(new View(this), new LinearLayout.LayoutParams(1, UiUtils.dp(this, i)));
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void handlePeerTap(final Peer peer) {
        if ("LOCKED".equals(peer.privacyMode) && !peer.authorized) {
            LinearLayout linearLayout = new LinearLayout(this);
            linearLayout.setOrientation(1);
            TextView textView = new TextView(this);
            textView.setText(Lang.tr(peer.nickname + "'s network is protected. Enter their Network Join Passcode to chat or call. Emergency SOS alerts always bypass this lock.", peer.nickname + " का नेटवर्क लॉक है। चैट या कॉल करने के लिए उनका नेटवर्क पासकोड डालें। आपातकालीन SOS अलर्ट हमेशा इस लॉक को पार करते हैं।"));
            textView.setTextColor(this.theme.textSecondary);
            textView.setTextSize(12.5f);
            textView.setPadding(0, 0, 0, UiUtils.dp(this, 10.0f));
            linearLayout.addView(textView);
            final EditText editTextMakeThemedField = makeThemedField(Lang.tr("Enter Network Passcode", "नेटवर्क पासकोड डालें"), null);
            editTextMakeThemedField.setInputType(129);
            linearLayout.addView(editTextMakeThemedField);
            ModernSheet.showCustomSheet(this, this.theme, Lang.tr("🔒 Protected Network", "🔒 सुरक्षित नेटवर्क"), linearLayout, Lang.tr("Send Request", "अनुरोध भेजें"), Color.parseColor("#F59E0B"), -1, new Runnable() { // from class: com.jarvis.meshchat.ui.MainActivity.49
                @Override // java.lang.Runnable
                public final void run() {
                    MainActivity.this.m208lambda$handlePeerTap$61$comjarvismeshchatuiMainActivity(editTextMakeThemedField, peer);
                }
            });
            return;
        }
        m172lambda$buildChatsTab$8$comjarvismeshchatuiMainActivity("dm:" + peer.nodeId, peer.nickname);
    }

    /* JADX INFO: renamed from: lambda$handlePeerTap$61$com-jarvis-meshchat-ui-MainActivity, reason: not valid java name */
    /* synthetic */ void m208lambda$handlePeerTap$61$comjarvismeshchatuiMainActivity(EditText editText, Peer peer) {
        String strTrim = editText.getText().toString().trim();
        if (!strTrim.isEmpty()) {
            this.app.router.sendAuthRequest(peer.nodeId, strTrim);
            Toast.makeText(this, Lang.tr("Passcode sent — waiting for unlock!", "पासकोड भेजा गया — अनलॉक का इंतज़ार है!"), 0).show();
        }
    }

    private void showNetworkPrivacyDialog() {
        String networkPrivacyMode = this.app.prefs.getNetworkPrivacyMode();
        ArrayList arrayList = new ArrayList();
        arrayList.add(new ModernSheet.Option("🌍", Lang.tr("Open Network", "ओपन नेटवर्क"), Lang.tr("Any nearby DoomChat phone can message or call directly", "कोई भी नज़दीकी DoomChat फोन सीधे मैसेज या कॉल कर सकता है"), "OPEN", this.theme.online, "OPEN".equals(networkPrivacyMode), new Runnable() { // from class: com.jarvis.meshchat.ui.MainActivity.55
            @Override // java.lang.Runnable
            public final void run() {
                MainActivity.this.m224xd6b19b75();
            }
        }));
        arrayList.add(new ModernSheet.Option("✋", Lang.tr("Approval Required", "स्वीकृति आवश्यक"), Lang.tr("New peers appear in Message Requests until you Accept", "नए पीयर पहले मैसेज अनुरोध में आएंगे जब तक आप स्वीकार न करें"), "REQ", this.theme.accent, "REQUEST".equals(networkPrivacyMode), new Runnable() { // from class: com.jarvis.meshchat.ui.MainActivity.56
            @Override // java.lang.Runnable
            public final void run() {
                MainActivity.this.m225xea596ef6();
            }
        }));
        arrayList.add(new ModernSheet.Option("🔒", Lang.tr("Locked Network", "लॉक्ड नेटवर्क"), Lang.tr("Requires Network Join Passcode to message or call (SOS always allowed)", "चैट/कॉल के लिए पासकोड आवश्यक (SOS हमेशा अनुमत)"), "LOCK", Color.parseColor("#F59E0B"), "LOCKED".equals(networkPrivacyMode), new Runnable() { // from class: com.jarvis.meshchat.ui.MainActivity.57
            @Override // java.lang.Runnable
            public final void run() {
                MainActivity.this.m227x11a915f8();
            }
        }));
        ModernSheet.showOptions(this, this.theme, Lang.tr("Network Privacy Shield", "नेटवर्क प्राइवेसी शील्ड"), Lang.tr("Control who can message you nearby • SOS always bypasses", "तय करें कौन आपको मैसेज कर सकता है • SOS हमेशा पास होगा"), arrayList);
    }

    /* JADX INFO: renamed from: lambda$showNetworkPrivacyDialog$62$com-jarvis-meshchat-ui-MainActivity, reason: not valid java name */
    /* synthetic */ void m224xd6b19b75() {
        this.app.prefs.setNetworkPrivacyMode("OPEN");
        this.app.router.sendHelloBeacon();
        renderTab(this.currentTab);
    }

    /* JADX INFO: renamed from: lambda$showNetworkPrivacyDialog$63$com-jarvis-meshchat-ui-MainActivity, reason: not valid java name */
    /* synthetic */ void m225xea596ef6() {
        this.app.prefs.setNetworkPrivacyMode("REQUEST");
        this.app.router.sendHelloBeacon();
        renderTab(this.currentTab);
    }

    /* JADX INFO: renamed from: lambda$showNetworkPrivacyDialog$65$com-jarvis-meshchat-ui-MainActivity, reason: not valid java name */
    /* synthetic */ void m227x11a915f8() {
        if (!this.app.prefs.hasNetworkPasscode()) {
            showSetNetworkPasscodeDialog(new Runnable() { // from class: com.jarvis.meshchat.ui.MainActivity.52
                @Override // java.lang.Runnable
                public final void run() {
                    MainActivity.this.m226xfe014277();
                }
            });
            return;
        }
        this.app.prefs.setNetworkPrivacyMode("LOCKED");
        this.app.router.sendHelloBeacon();
        renderTab(this.currentTab);
    }

    /* JADX INFO: renamed from: lambda$showNetworkPrivacyDialog$64$com-jarvis-meshchat-ui-MainActivity, reason: not valid java name */
    /* synthetic */ void m226xfe014277() {
        this.app.prefs.setNetworkPrivacyMode("LOCKED");
        this.app.router.sendHelloBeacon();
        renderTab(this.currentTab);
    }

    private void showSetNetworkPasscodeDialog(final Runnable runnable) {
        LinearLayout linearLayout = new LinearLayout(this);
        linearLayout.setOrientation(1);
        TextView textView = new TextView(this);
        textView.setText(Lang.tr("Only people who know this passcode can message or call you while your network is set to Locked.", "केवल वही लोग जिन्हें यह पासकोड पता है आपके लॉक्ड नेटवर्क पर मैसेज या कॉल कर पाएंगे।"));
        textView.setTextColor(this.theme.textSecondary);
        textView.setTextSize(12.5f);
        textView.setPadding(0, 0, 0, UiUtils.dp(this, 10.0f));
        linearLayout.addView(textView);
        final EditText editTextMakeThemedField = makeThemedField(Lang.tr("e.g. 2468 or secretword", "जैसे 2468 या गुप्त शब्द"), null);
        editTextMakeThemedField.setInputType(129);
        linearLayout.addView(editTextMakeThemedField);
        ModernSheet.showCustomSheet(this, this.theme, Lang.tr("🔑 Network Join Passcode", "🔑 नेटवर्क जॉइन पासकोड"), linearLayout, Lang.tr("Save", "सेव करें"), this.theme.accent, this.theme.accentText, new Runnable() { // from class: com.jarvis.meshchat.ui.MainActivity.50
            @Override // java.lang.Runnable
            public final void run() {
                MainActivity.this.m229xb30d84e9(editTextMakeThemedField, runnable);
            }
        });
    }

    /* JADX INFO: renamed from: lambda$showSetNetworkPasscodeDialog$66$com-jarvis-meshchat-ui-MainActivity, reason: not valid java name */
    /* synthetic */ void m229xb30d84e9(EditText editText, Runnable runnable) {
        String strTrim = editText.getText().toString().trim();
        if (strTrim.length() < 3) {
            Toast.makeText(this, Lang.tr("Enter at least 3 characters", "कम से कम 3 अक्षर डालें"), 0).show();
            return;
        }
        this.app.prefs.setNetworkPasscode(strTrim);
        Toast.makeText(this, Lang.tr("Network passcode saved!", "नेटवर्क पासकोड सेव हो गया!"), 0).show();
        if (runnable == null) {
            renderTab(3);
        } else {
            runnable.run();
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    /* JADX INFO: renamed from: openChat, reason: merged with bridge method [inline-methods] */
    public void m172lambda$buildChatsTab$8$comjarvismeshchatuiMainActivity(final String str, final String str2) {
        if (this.app.prefs.isChatLocked(str)) {
            ChatLockHelper.verifyToUnlock(this, str2, new Runnable() { // from class: com.jarvis.meshchat.ui.MainActivity.48
                @Override // java.lang.Runnable
                public final void run() {
                    MainActivity.this.m215lambda$openChat$67$comjarvismeshchatuiMainActivity(str, str2);
                }
            });
        } else {
            m215lambda$openChat$67$comjarvismeshchatuiMainActivity(str, str2);
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    /* JADX INFO: renamed from: openChatUnlocked, reason: merged with bridge method [inline-methods] */
    public void m215lambda$openChat$67$comjarvismeshchatuiMainActivity(String str, String str2) {
        Intent intent = new Intent(this, (Class<?>) ChatActivity.class);
        intent.putExtra(ChatActivity.EXTRA_CONV_ID, str);
        intent.putExtra(ChatActivity.EXTRA_TITLE, str2);
        intent.putExtra(ChatActivity.EXTRA_ALREADY_UNLOCKED, true);
        startActivity(intent);
    }

    private void showChatQuickMenu(final String str, String str2) {
        final boolean zIsChatLocked = this.app.prefs.isChatLocked(str);
        new AlertDialog.Builder(this).setTitle(str2).setItems(new String[]{zIsChatLocked ? "🔓 Unlock Chat" : "🔒 Lock Chat (Hide & PIN)", "Clear Messages"}, new DialogInterface.OnClickListener() { // from class: com.jarvis.meshchat.ui.MainActivity.58
            @Override // android.content.DialogInterface.OnClickListener
            public final void onClick(DialogInterface dialogInterface, int i) {
                MainActivity.this.m218lambda$showChatQuickMenu$69$comjarvismeshchatuiMainActivity(zIsChatLocked, str, dialogInterface, i);
            }
        }).show();
    }

    /* JADX INFO: renamed from: lambda$showChatQuickMenu$69$com-jarvis-meshchat-ui-MainActivity, reason: not valid java name */
    /* synthetic */ void m218lambda$showChatQuickMenu$69$comjarvismeshchatuiMainActivity(boolean z, String str, DialogInterface dialogInterface, int i) {
        if (i == 0) {
            if (z) {
                this.app.prefs.setChatLocked(str, false);
                Toast.makeText(this, "Chat unlocked", 0).show();
                renderTab(this.currentTab);
                return;
            }
            ChatLockHelper.ensurePinAndLock(this, str, new Runnable() { // from class: com.jarvis.meshchat.ui.MainActivity.43
                @Override // java.lang.Runnable
                public final void run() {
                    MainActivity.this.m217lambda$showChatQuickMenu$68$comjarvismeshchatuiMainActivity();
                }
            });
            return;
        }
        this.app.db.clearConversation(str);
        renderTab(this.currentTab);
    }

    /* JADX INFO: renamed from: lambda$showChatQuickMenu$68$com-jarvis-meshchat-ui-MainActivity, reason: not valid java name */
    /* synthetic */ void m217lambda$showChatQuickMenu$68$comjarvismeshchatuiMainActivity() {
        renderTab(this.currentTab);
    }

    private int getLockedUnreadTotal() {
        Iterator<String> it = this.app.prefs.getLockedChats().iterator();
        int unread = 0;
        while (it.hasNext()) {
            unread += this.app.db.getUnread(it.next());
        }
        return unread;
    }

    private String labelForConvId(String str) {
        if ("nearby".equals(str)) {
            return "Nearby Broadcast";
        }
        if (str.startsWith("ch:")) {
            return "#" + str.substring(3);
        }
        if (str.startsWith("dm:")) {
            Peer peer = this.app.router.getPeer(str.substring(3));
            if (peer != null) {
                return peer.nickname;
            }
            return "Node-" + str.substring(3, Math.min(7, str.length()));
        }
        return str;
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void showLockedChatsDialog() {
        final ArrayList arrayList = new ArrayList(this.app.prefs.getLockedChats());
        if (arrayList.isEmpty()) {
            renderTab(0);
            return;
        }
        String[] strArr = new String[arrayList.size()];
        for (int i = 0; i < arrayList.size(); i++) {
            String str = (String) arrayList.get(i);
            int unread = this.app.db.getUnread(str);
            strArr[i] = "🔒 " + labelForConvId(str) + (unread > 0 ? "  (" + unread + " new)" : "");
        }
        new AlertDialog.Builder(this).setTitle("🔒 Locked Chats").setItems(strArr, new DialogInterface.OnClickListener() { // from class: com.jarvis.meshchat.ui.MainActivity.68
            @Override // android.content.DialogInterface.OnClickListener
            public final void onClick(DialogInterface dialogInterface, int i2) {
                MainActivity.this.m221x28a26aaf(arrayList, dialogInterface, i2);
            }
        }).setNeutralButton("Manage / Unlock", new DialogInterface.OnClickListener() { // from class: com.jarvis.meshchat.ui.MainActivity.69
            @Override // android.content.DialogInterface.OnClickListener
            public final void onClick(DialogInterface dialogInterface, int i2) {
                MainActivity.this.m222x3c4a3e30(arrayList, dialogInterface, i2);
            }
        }).setNegativeButton("Close", (DialogInterface.OnClickListener) null).show();
    }

    /* JADX INFO: renamed from: lambda$showLockedChatsDialog$70$com-jarvis-meshchat-ui-MainActivity, reason: not valid java name */
    /* synthetic */ void m221x28a26aaf(List list, DialogInterface dialogInterface, int i) {
        String str = (String) list.get(i);
        m215lambda$openChat$67$comjarvismeshchatuiMainActivity(str, labelForConvId(str));
    }

    /* JADX INFO: renamed from: lambda$showLockedChatsDialog$71$com-jarvis-meshchat-ui-MainActivity, reason: not valid java name */
    /* synthetic */ void m222x3c4a3e30(List list, DialogInterface dialogInterface, int i) {
        showManageLockedDialog(list);
    }

    private void showManageLockedDialog(final List<String> list) {
        String[] strArr = new String[list.size()];
        for (int i = 0; i < list.size(); i++) {
            strArr[i] = "🔓 Unlock " + labelForConvId(list.get(i));
        }
        new AlertDialog.Builder(this).setTitle("Select Chat to Unlock").setItems(strArr, new DialogInterface.OnClickListener() { // from class: com.jarvis.meshchat.ui.MainActivity.42
            @Override // android.content.DialogInterface.OnClickListener
            public final void onClick(DialogInterface dialogInterface, int i2) {
                MainActivity.this.m223x88a3345f(list, dialogInterface, i2);
            }
        }).setNegativeButton("Done", (DialogInterface.OnClickListener) null).show();
    }

    /* JADX INFO: renamed from: lambda$showManageLockedDialog$72$com-jarvis-meshchat-ui-MainActivity, reason: not valid java name */
    /* synthetic */ void m223x88a3345f(List list, DialogInterface dialogInterface, int i) {
        this.app.prefs.setChatLocked((String) list.get(i), false);
        Toast.makeText(this, "Unlocked!", 0).show();
        renderTab(this.currentTab);
    }

    private void showBlockedPeersDialog(final List<Peer> blockedPeers) {
        if (blockedPeers == null || blockedPeers.isEmpty()) {
            Toast.makeText(this, Lang.tr("No blocked peers", "कोई पीयर ब्लॉक नहीं है"), 0).show();
            return;
        }
        String[] labels = new String[blockedPeers.size()];
        for (int i = 0; i < blockedPeers.size(); i++) {
            Peer p = blockedPeers.get(i);
            String name = (p.nickname == null || p.nickname.isEmpty()) ? p.nodeId : p.nickname;
            labels[i] = "🚫 " + name + " (" + p.nodeId + ")";
        }
        new AlertDialog.Builder(this)
                .setTitle(Lang.tr("Blocked Peers", "ब्लॉक किए गए पीयर्स"))
                .setItems(labels, (d, idx) -> {
                    final Peer selected = blockedPeers.get(idx);
                    final String name = (selected.nickname == null || selected.nickname.isEmpty()) ? selected.nodeId : selected.nickname;
                    new AlertDialog.Builder(this)
                            .setTitle(Lang.tr("Unblock " + name + "?", name + " को अनब्लॉक करें?"))
                            .setMessage(Lang.tr(
                                    "Node ID: " + selected.nodeId + "\nThey will be able to message and call you again (under your Network Privacy Mode).",
                                    "Node ID: " + selected.nodeId + "\nवे आपके नेटवर्क प्राइवेसी मोड के अनुसार फिर से मैसेज और कॉल कर पाएंगे।"))
                            .setPositiveButton(Lang.tr("Unblock", "अनब्लॉक करें"), (d2, w2) -> {
                                this.app.router.setPeerBlocked(selected.nodeId, name, false);
                                Toast.makeText(this, Lang.tr(name + " unblocked", name + " अनब्लॉक हो गया"), 0).show();
                                renderTab(3);
                            })
                            .setNegativeButton(Lang.tr("Cancel", "रद्द करें"), null)
                            .show();
                })
                .setNegativeButton(Lang.tr("Close", "बंद करें"), null)
                .show();
    }

    private void showHybridModeDialog() {
        final String[] modes = {"AUTO", "OFFLINE", "ONLINE"};
        String[] labels = {
                Lang.tr("AUTO (Hybrid) — Tor online, auto fallback to BLE/LAN", "AUTO (हाइब्रिड) — ऑनलाइन Tor, वरना अपने-आप BLE/LAN"),
                Lang.tr("OFFLINE ONLY — BLE + Wi-Fi/LAN mesh only", "सिर्फ़ ऑफ़लाइन — केवल BLE + Wi-Fi/LAN मेश"),
                Lang.tr("ONLINE ONLY — Tor P2P over internet only", "सिर्फ़ ऑनलाइन — केवल इंटरनेट Tor P2P")
        };
        String current = this.app.prefs.getHybridMode();
        int checked = 0;
        for (int i = 0; i < modes.length; i++) {
            if (modes[i].equals(current)) {
                checked = i;
            }
        }
        new AlertDialog.Builder(this)
                .setTitle(Lang.tr("Hybrid Network Mode", "हाइब्रिड नेटवर्क मोड"))
                .setSingleChoiceItems(labels, checked, (d, idx) -> {
                    this.app.prefs.setHybridMode(modes[idx]);
                    MeshService.refreshTransports(this);
                    Toast.makeText(this, Lang.tr("Mode set to " + modes[idx], "मोड सेट हुआ: " + modes[idx]), 0).show();
                    d.dismiss();
                    renderTab(3);
                })
                .setNegativeButton(Lang.tr("Cancel", "रद्द करें"), null)
                .show();
    }

    private void showSetMyOnionDialog() {
        final EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setHint("xxxx.onion:45690");
        input.setText(this.app.prefs.getMyOnionAddress());
        new AlertDialog.Builder(this)
                .setTitle(Lang.tr("My Termux Tor .onion Address", "मेरा Termux Tor .onion पता"))
                .setMessage(Lang.tr(
                        "Run scripts/doomchat-tor.sh in Termux, then paste the printed .onion:45690 address here.",
                        "Termux में scripts/doomchat-tor.sh चलाएँ और मिला हुआ .onion:45690 पता यहाँ पेस्ट करें।"))
                .setView(input)
                .setPositiveButton(Lang.tr("Save", "सेव करें"), (d, w) -> {
                    String raw = input.getText().toString().trim();
                    if (raw.isEmpty()) {
                        this.app.prefs.setMyOnionAddress("");
                        Toast.makeText(this, Lang.tr(".onion address cleared", ".onion पता हटाया गया"), 0).show();
                        renderTab(3);
                        return;
                    }
                    String norm = TorMeshTransport.normalizeOnionAddress(raw);
                    if (norm == null) {
                        Toast.makeText(this, Lang.tr("Invalid .onion address", "गलत .onion पता"), 1).show();
                        return;
                    }
                    this.app.prefs.setMyOnionAddress(norm);
                    Toast.makeText(this, Lang.tr("Saved: " + norm, "सेव हो गया: " + norm), 0).show();
                    renderTab(3);
                })
                .setNegativeButton(Lang.tr("Cancel", "रद्द करें"), null)
                .show();
    }

    private void showCreateInviteDialog() {
        String myOnion = TorMeshTransport.normalizeOnionAddress(this.app.prefs.getMyOnionAddress());
        if (myOnion == null) {
            Toast.makeText(this, Lang.tr("Set your .onion address first!", "पहले अपना .onion पता सेट करें!"), 1).show();
            return;
        }
        String[] options = new String[]{
                Lang.tr("One-Time • Expires in 1 hour", "वन-टाइम • 1 घंटे में एक्सपायर"),
                Lang.tr("One-Time • Expires in 24 hours (Recommended)", "वन-टाइम • 24 घंटे में एक्सपायर (सुझाया गया)"),
                Lang.tr("One-Time • Expires in 7 days", "वन-टाइम • 7 दिन में एक्सपायर"),
                Lang.tr("Reusable • Expires in 24 hours", "दोबारा उपयोग • 24 घंटे में एक्सपायर"),
                Lang.tr("Reusable • Permanent (Never expires)", "दोबारा उपयोग • स्थायी (कभी एक्सपायर नहीं)")
        };
        long[] ttls = new long[]{3_600_000L, 86_400_000L, 604_800_000L, 86_400_000L, 0L};
        boolean[] oneTimes = new boolean[]{true, true, true, false, false};
        String[] labels = new String[]{"1-time (1h)", "1-time (24h)", "1-time (7d)", "Reusable (24h)", "Permanent"};
        new AlertDialog.Builder(this)
                .setTitle(Lang.tr("Create Online Invite Link", "ऑनलाइन इनवाइट लिंक बनाएँ"))
                .setItems(options, (d, which) -> {
                    String invite = this.app.router.buildMyOnionInvite(ttls[which], oneTimes[which], labels[which]);
                    if (invite == null) {
                        Toast.makeText(this, Lang.tr("Set your .onion address first!", "पहले अपना .onion पता सेट करें!"), 1).show();
                        return;
                    }
                    ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                    if (cm != null) {
                        cm.setPrimaryClip(ClipData.newPlainText("DoomChat Online Invite", invite));
                    }
                    new AlertDialog.Builder(this)
                            .setTitle(Lang.tr("Invite Ready & Copied", "इनवाइट तैयार और कॉपी हो गया"))
                            .setMessage(labels[which]
                                    + (oneTimes[which]
                                            ? Lang.tr("\n\nBurns automatically after the first peer joins. Revoke anytime in Manage Active Invites.",
                                                      "\n\nपहले पीयर के जुड़ते ही अपने-आप बंद हो जाएगा। कभी भी Manage Active Invites से रद्द कर सकते हैं।")
                                            : Lang.tr("\n\nCan be used by multiple peers until it expires or is revoked.",
                                                      "\n\nएक्सपायर या रद्द होने तक कई पीयर्स जुड़ सकते हैं।"))
                                    + "\n\n" + invite)
                            .setPositiveButton(Lang.tr("Share", "शेयर करें"), (d2, w2) -> {
                                Intent send = new Intent(Intent.ACTION_SEND);
                                send.setType("text/plain");
                                send.putExtra(Intent.EXTRA_TEXT, invite);
                                startActivity(Intent.createChooser(send, Lang.tr("Share DoomChat Invite", "DoomChat इनवाइट शेयर करें")));
                            })
                            .setNegativeButton(Lang.tr("Done", "हो गया"), null)
                            .show();
                    renderTab(3);
                })
                .setNegativeButton(Lang.tr("Cancel", "रद्द करें"), null)
                .show();
    }

    private void showManageInvitesDialog() {
        List<MeshDatabase.InviteToken> active = this.app.db.getActiveInviteTokens();
        if (active.isEmpty()) {
            new AlertDialog.Builder(this)
                    .setTitle(Lang.tr("Active Invites", "सक्रिय इनवाइट"))
                    .setMessage(Lang.tr("No active one-time or expiring invite links.", "कोई सक्रिय वन-टाइम या एक्सपायरिंग इनवाइट लिंक नहीं है।"))
                    .setPositiveButton("OK", null)
                    .show();
            return;
        }
        String[] rows = new String[active.size()];
        long now = System.currentTimeMillis();
        for (int i = 0; i < active.size(); i++) {
            MeshDatabase.InviteToken it = active.get(i);
            String expTxt;
            if (it.expiresAt <= 0L) {
                expTxt = Lang.tr("No expiry", "कोई एक्सपायरी नहीं");
            } else {
                long mins = Math.max(1L, (it.expiresAt - now) / 60_000L);
                expTxt = mins >= 60L ? ((mins / 60L) + "h left") : (mins + "m left");
            }
            rows[i] = (it.oneTime ? "1-Time" : "Reusable")
                    + " • " + expTxt
                    + " • " + (it.tokenHash.length() >= 8 ? it.tokenHash.substring(0, 8) : it.tokenHash)
                    + (it.usedCount > 0 ? " (used " + it.usedCount + "x)" : "");
        }
        new AlertDialog.Builder(this)
                .setTitle(Lang.tr("Active Invites (tap to revoke)", "सक्रिय इनवाइट (रद्द करने हेतु टैप करें)"))
                .setItems(rows, (d, which) -> {
                    this.app.db.revokeInviteToken(active.get(which).tokenHash);
                    Toast.makeText(this, Lang.tr("Invite revoked!", "इनवाइट रद्द कर दिया गया!"), 0).show();
                    renderTab(3);
                })
                .setNeutralButton(Lang.tr("Revoke All", "सभी रद्द करें"), (d, w) -> {
                    this.app.db.revokeAllInviteTokens();
                    Toast.makeText(this, Lang.tr("All invites revoked!", "सभी इनवाइट रद्द हो गए!"), 0).show();
                    renderTab(3);
                })
                .setNegativeButton(Lang.tr("Close", "बंद करें"), null)
                .show();
    }

    private void showAddOnlinePeerDialog() {
        final EditText input = new EditText(this);
        input.setHint("doomchat://onion?id=...");
        new AlertDialog.Builder(this)
                .setTitle(Lang.tr("Add Online Peer (.onion)", "ऑनलाइन पीयर जोड़ें (.onion)"))
                .setMessage(Lang.tr(
                        "Paste your friend's DoomChat online invite link (supports one-time & expiring links). Verify their safety fingerprint before sharing sensitive info.",
                        "अपने दोस्त का DoomChat ऑनलाइन इनवाइट लिंक पेस्ट करें (वन-टाइम व एक्सपायरिंग सपोर्टेड)। संवेदनशील जानकारी से पहले फ़िंगरप्रिंट ज़रूर मिलाएँ।"))
                .setView(input)
                .setPositiveButton(Lang.tr("Add Peer", "पीयर जोड़ें"), (d, w) -> {
                    MeshRouter.InviteResult res = this.app.router.addOrUpdateOnlinePeerFromInviteDetailed(input.getText().toString());
                    if (res.peer == null) {
                        String err = "EXPIRED".equals(res.error)
                                ? Lang.tr("This invite link has expired!", "यह इनवाइट लिंक एक्सपायर हो गया है!")
                                : ("KEY_MISMATCH".equals(res.error)
                                        ? Lang.tr("Key mismatch — invite blocked for security!", "की मैच नहीं हुई — सुरक्षा हेतु रोका गया!")
                                        : Lang.tr("Invalid invite link!", "गलत इनवाइट लिंक!"));
                        Toast.makeText(this, err, 1).show();
                        return;
                    }
                    String msg = res.claimQueued
                            ? Lang.tr("Added " + res.peer.nickname + " — invite verification sent! (FP: " + res.peer.fingerprint + ")",
                                      res.peer.nickname + " जुड़ गया — इनवाइट वेरिफ़िकेशन भेजा गया! (FP: " + res.peer.fingerprint + ")")
                            : Lang.tr("Added " + res.peer.nickname + " (FP: " + res.peer.fingerprint + ")",
                                      res.peer.nickname + " जुड़ गया (FP: " + res.peer.fingerprint + ")");
                    Toast.makeText(this, msg, 1).show();
                    renderTab(3);
                })
                .setNegativeButton(Lang.tr("Cancel", "रद्द करें"), null)
                .show();
    }

    @Override // com.jarvis.meshchat.mesh.MeshRouter.MeshListener
    public void onPeersChanged() {
        if (this.currentTab == 2 || this.currentTab == 0) {
            scheduleTabRefresh();
        }
    }

    @Override // com.jarvis.meshchat.mesh.MeshRouter.MeshListener
    public void onMessageReceived(ChatMessage chatMessage) {
        if (this.currentTab == 0 || this.currentTab == 1) {
            scheduleTabRefresh();
        }
    }

    @Override // com.jarvis.meshchat.mesh.MeshRouter.MeshListener
    public void onMessageUpdated(String str, String str2) {
    }

    @Override // com.jarvis.meshchat.mesh.MeshRouter.MeshListener
    public void onTyping(String str, String str2) {
    }

    @Override // com.jarvis.meshchat.mesh.MeshRouter.MeshListener
    public void onStatusChanged(String str) {
        int activeSosReachCount = this.app.router.getActiveSosReachCount();
        if (activeSosReachCount > 0) {
            this.statusPill.setText("🆘 SOS reached " + activeSosReachCount + "/15+ peers • " + str);
            this.statusPill.setTextColor(this.theme.sos);
        } else {
            updateStatusPill(str);
        }
    }

    @Override // com.jarvis.meshchat.mesh.MeshRouter.MeshListener
    public void onFileProgress(String str, String str2, int i, int i2) {
    }
}
