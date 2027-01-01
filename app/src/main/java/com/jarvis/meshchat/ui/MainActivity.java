package com.jarvis.meshchat.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.DialogInterface;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.ContactsContract;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.Window;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import com.jarvis.meshchat.MeshApp;
import com.jarvis.meshchat.R;
import com.jarvis.meshchat.call.WalkieTalkieEngine;
import com.jarvis.meshchat.data.MeshDatabase;
import com.jarvis.meshchat.data.PrefsManager;
import com.jarvis.meshchat.mesh.MeshRouter;
import com.jarvis.meshchat.mesh.MeshService;
import com.jarvis.meshchat.mesh.TorMeshTransport;
import com.jarvis.meshchat.model.AppTheme;
import com.jarvis.meshchat.model.Channel;
import com.jarvis.meshchat.model.ChatMessage;
import com.jarvis.meshchat.model.Peer;
import com.jarvis.meshchat.share.ShareActivity;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/* JADX INFO: loaded from: classes.dex */
public class MainActivity extends Activity implements MeshRouter.MeshListener {
    private static final int REQ_PERMS = 2001;
    private static final int REQ_PICK_CONTACT = 2004;
    private static final int REQ_PICK_SOS_CONTACT = 2005;
    private static final int REQ_SOS_LOCATION = 2006;
    private static final int REQ_PTT_AUDIO = 2003;
    private static final int REQ_RINGTONE = 2002;
    private static final String RELEASE_URL = "https://github.com/kingshubh7/doomchat/releases/latest";
    private static final int TAB_CHANNELS = 1;
    private static final int TAB_CHATS = 0;
    private static final int TAB_PEERS = 2;
    private static final int TAB_SETTINGS = 3;
    private MeshApp app;
    private LinearLayout bottomBar;
    private FrameLayout contentFrame;
    private TextView fabBtn;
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
        ImageView brandLogo = new ImageView(this);
        brandLogo.setImageResource(R.drawable.ic_launcher);
        brandLogo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        LinearLayout.LayoutParams logoLp = new LinearLayout.LayoutParams(UiUtils.dp(this, 36.0f), UiUtils.dp(this, 36.0f));
        logoLp.rightMargin = UiUtils.dp(this, 10.0f);
        linearLayout.addView(brandLogo, logoLp);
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
        TextView textView2 = new TextView(this);
        textView2.setText("SOS");
        textView2.setTextColor(-1);
        textView2.setTextSize(11.5f);
        textView2.setTypeface(null, 1);
        textView2.setGravity(17);
        textView2.setPadding(UiUtils.dp(this, 12.0f), UiUtils.dp(this, 7.0f), UiUtils.dp(this, 12.0f), UiUtils.dp(this, 7.0f));
        textView2.setBackground(UiUtils.roundRect(this.theme.sos, 18.0f, this));
        textView2.setOnClickListener(new View.OnClickListener() { // from class: com.jarvis.meshchat.ui.MainActivity.73
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                MainActivity.this.m206lambda$buildShell$3$comjarvismeshchatuiMainActivity(view);
            }
        });
        LinearLayout.LayoutParams sosLp = new LinearLayout.LayoutParams(-2, -2);
        sosLp.rightMargin = UiUtils.dp(this, 6.0f);
        linearLayout.addView(textView2, sosLp);
        TextView moreBtn = new TextView(this);
        moreBtn.setTag("moreBtn");
        moreBtn.setText("⋮");
        moreBtn.setTextSize(22.0f);
        moreBtn.setTypeface(null, 1);
        moreBtn.setGravity(17);
        moreBtn.setPadding(UiUtils.dp(this, 10.0f), UiUtils.dp(this, 2.0f), UiUtils.dp(this, 6.0f), UiUtils.dp(this, 2.0f));
        moreBtn.setOnClickListener(v -> showTopOverflowMenu());
        linearLayout.addView(moreBtn);
        this.rootLayout.addView(linearLayout, new LinearLayout.LayoutParams(-1, -2));
        View view = new View(this);
        view.setTag("divider");
        this.rootLayout.addView(view, new LinearLayout.LayoutParams(-1, 1));
        FrameLayout bodyOverlay = new FrameLayout(this);
        this.contentFrame = new FrameLayout(this);
        bodyOverlay.addView(this.contentFrame, new FrameLayout.LayoutParams(-1, -1));
        this.fabBtn = new TextView(this);
        this.fabBtn.setText("+");
        this.fabBtn.setTextSize(28.0f);
        this.fabBtn.setTypeface(null, 0);
        this.fabBtn.setGravity(17);
        if (Build.VERSION.SDK_INT >= 21) {
            this.fabBtn.setElevation(UiUtils.dp(this, 6.0f));
        }
        this.fabBtn.setOnClickListener(v -> showNewChatSheet());
        FrameLayout.LayoutParams fabLp = new FrameLayout.LayoutParams(UiUtils.dp(this, 56.0f), UiUtils.dp(this, 56.0f));
        fabLp.gravity = Gravity.BOTTOM | Gravity.END;
        fabLp.rightMargin = UiUtils.dp(this, 18.0f);
        fabLp.bottomMargin = UiUtils.dp(this, 18.0f);
        bodyOverlay.addView(this.fabBtn, fabLp);
        this.rootLayout.addView(bodyOverlay, new LinearLayout.LayoutParams(-1, 0, 1.0f));
        View view2 = new View(this);
        view2.setTag("divider");
        this.rootLayout.addView(view2, new LinearLayout.LayoutParams(-1, 1));
        this.bottomBar = new LinearLayout(this);
        this.bottomBar.setOrientation(0);
        this.bottomBar.setPadding(UiUtils.dp(this, 4.0f), UiUtils.dp(this, 8.0f), UiUtils.dp(this, 4.0f), UiUtils.dp(this, 10.0f));
        String[] strArr = {"💬\nChats", "#\nChannels", "📡\nPeers", "⚡\nShare"};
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
        if (this.app.router.isSosActive()) {
            showActiveSosSheet();
            return;
        }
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
        if (i == 3) {
            startActivity(new Intent(this, (Class<?>) ShareActivity.class));
            return;
        }
        this.currentTab = i;
        renderTab(i);
    }

    @Override // android.app.Activity
    public void onBackPressed() {
        if (this.currentTab == TAB_SETTINGS) {
            this.currentTab = TAB_CHATS;
            renderTab(TAB_CHATS);
            return;
        }
        super.onBackPressed();
    }

    private void updateChromeColors() {
        UiUtils.applyEdgeToEdge(this, this.rootLayout, this.theme.isDark);
        this.rootLayout.setBackgroundColor(this.theme.bg);
        View viewFindViewWithTag = this.rootLayout.findViewWithTag("topBar");
        if (viewFindViewWithTag != null) {
            viewFindViewWithTag.setBackgroundColor(this.theme.surface);
        }
        this.titleView.setTextColor(this.theme.textPrimary);
        View moreView = this.rootLayout.findViewWithTag("moreBtn");
        if (moreView instanceof TextView) {
            ((TextView) moreView).setTextColor(this.theme.textPrimary);
        }
        if (this.fabBtn != null) {
            this.fabBtn.setTextColor(this.theme.accentText);
            this.fabBtn.setBackground(UiUtils.circle(this.theme.accent));
        }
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
        String[] strArr = {"💬\n" + Lang.tr("Chats", "चैट्स"), "#\n" + Lang.tr("Channels", "चैनल"), "📡\n" + Lang.tr("Peers", "पीयर"), "⚡\n" + Lang.tr("Share", "शेयर")};
        for (int i = 0; i < 4; i++) {
            this.tabButtons[i].setText(strArr[i]);
            int i2 = this.currentTab;
            TextView[] textViewArr = this.tabButtons;
            if (i < 3 && i == i2) {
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
        if (this.fabBtn != null) {
            this.fabBtn.setVisibility(i == TAB_SETTINGS ? View.GONE : View.VISIBLE);
        }
        this.contentFrame.removeAllViews();
        ScrollView scrollView = new ScrollView(this);
        scrollView.setFillViewport(true);
        LinearLayout linearLayout = new LinearLayout(this);
        linearLayout.setOrientation(1);
        if (i == TAB_CHATS || i == TAB_CHANNELS) {
            linearLayout.setPadding(0, UiUtils.dp(this, 4.0f), 0, UiUtils.dp(this, 88.0f));
        } else {
            linearLayout.setPadding(UiUtils.dp(this, 14.0f), UiUtils.dp(this, 12.0f), UiUtils.dp(this, 14.0f), UiUtils.dp(this, i == TAB_SETTINGS ? 28.0f : 88.0f));
        }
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
        int lockedChatCount = this.app.prefs.getLockedChatCount();
        if (lockedChatCount > 0) {
            linearLayout.addView(makeConversationCard("__locked__", Lang.tr("Locked Chats", "लॉक की गई चैट्स"), lockedChatCount + " chat" + (lockedChatCount > 1 ? "s" : "") + " hidden • Tap to unlock", "", "🔒", Color.parseColor("#475569"), getLockedUnreadTotal(), "", new Runnable() { // from class: com.jarvis.meshchat.ui.MainActivity.4
                @Override // java.lang.Runnable
                public final void run() {
                    MainActivity.this.m169lambda$buildChatsTab$5$comjarvismeshchatuiMainActivity();
                }
            }));
            addListDivider(linearLayout, 78);
        }
        if (!this.app.prefs.isChatLocked("nearby")) {
            ChatMessage lastMessage = this.app.db.getLastMessage("nearby");
            int unread = this.app.db.getUnread("nearby");
            View viewMakeConversationCard = makeConversationCard("nearby", Lang.tr("Nearby Broadcast", "आस-पास ब्रॉडकास्ट"), lastMessage != null ? lastMessage.senderName + ": " + lastMessage.text : Lang.tr("Talk to everyone in offline mesh range", "ऑफ़लाइन मेश रेंज में सभी से बात करें"), lastMessage != null ? UiUtils.formatRelative(lastMessage.timestamp) : "", "NB", this.theme.accent, unread, "MESH", new Runnable() { // from class: com.jarvis.meshchat.ui.MainActivity.5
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
            addListDivider(linearLayout, 78);
        }
        TextView dmHdr = new TextView(this);
        dmHdr.setText(Lang.tr("CHATS", "चैट्स"));
        dmHdr.setTextColor(this.theme.textSecondary);
        dmHdr.setTextSize(11.0f);
        dmHdr.setTypeface(null, 1);
        dmHdr.setLetterSpacing(0.08f);
        dmHdr.setPadding(UiUtils.dp(this, 16.0f), UiUtils.dp(this, 14.0f), UiUtils.dp(this, 16.0f), UiUtils.dp(this, 6.0f));
        linearLayout.addView(dmHdr);
        int i = 0;
        for (final String str : this.app.db.getDmConversationIds()) {
            if (!this.app.prefs.isChatLocked(str)) {
                int i2 = i + 1;
                String strSubstring = str.substring(3);
                Peer peer = this.app.router.getPeer(strSubstring);
                final String str2 = peer != null ? peer.nickname : "Node-" + strSubstring.substring(0, Math.min(4, strSubstring.length()));
                ChatMessage lastMessage2 = this.app.db.getLastMessage(str);
                int unread2 = this.app.db.getUnread(str);
                String str3 = lastMessage2 != null ? lastMessage2.text : Lang.tr("Encrypted chat", "एन्क्रिप्टेड चैट");
                String relative = lastMessage2 != null ? UiUtils.formatRelative(lastMessage2.timestamp) : "";
                String strInitials = UiUtils.initials(str2);
                int iAvatarColor = UiUtils.avatarColor(strSubstring);
                String str4 = (peer != null && peer.isOnline()) ? "ONLINE" : "";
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
                addListDivider(linearLayout, 78);
                i = i2;
            }
        }
        if (i == 0) {
            LinearLayout emptyWrap = new LinearLayout(this);
            emptyWrap.setOrientation(1);
            emptyWrap.setPadding(UiUtils.dp(this, 24.0f), UiUtils.dp(this, 28.0f), UiUtils.dp(this, 24.0f), UiUtils.dp(this, 16.0f));
            if (lockedChatCount > 0) {
                strTr = Lang.tr("All other chats are inside Locked Chats.", "बाकी सभी चैट लॉक की गई चैट्स में हैं।");
            } else {
                strTr = Lang.tr("No private chats yet.\nTap + to message a peer or invite a friend from Contacts.", "अभी कोई निजी चैट नहीं है।\nपीयर से जुड़ने या कॉन्टैक्ट से इनवाइट भेजने के लिए + दबाएँ।");
            }
            emptyWrap.addView(makeEmptyState(strTr));
            addSpacer(emptyWrap, 14);
            Button inviteQuick = styledButton(Lang.tr("Invite Friends to DoomChat", "दोस्तों को DoomChat पर बुलाएँ"), this.theme.accent, this.theme.accentText);
            inviteQuick.setOnClickListener(view -> showInviteShareSheet());
            emptyWrap.addView(inviteQuick);
            linearLayout.addView(emptyWrap);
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
        linearLayout2.setPadding(UiUtils.dp(this, 16.0f), UiUtils.dp(this, 12.0f), UiUtils.dp(this, 16.0f), UiUtils.dp(this, 8.0f));
        TextView textView = new TextView(this);
        textView.setText(Lang.tr("CHANNELS", "चैनल"));
        textView.setTextSize(11.0f);
        textView.setTypeface(null, 1);
        textView.setLetterSpacing(0.08f);
        textView.setTextColor(this.theme.textSecondary);
        textView.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1.0f));
        linearLayout2.addView(textView);
        TextView textView2 = new TextView(this);
        textView2.setText(Lang.tr("+ New", "+ नया"));
        textView2.setTextSize(12.0f);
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
                addListDivider(linearLayout, 78);
            }
        }
        addSpacer(linearLayout, 8);
        TextView textView3 = new TextView(this);
        textView3.setText(Lang.tr("Tip: Long-press any channel to set an encryption passphrase or lock it with PIN.", "सुझाव: किसी भी चैनल को देर तक दबाकर पासफ़्रेज़ या चैट लॉक लगाएँ।"));
        textView3.setTextColor(this.theme.textSecondary);
        textView3.setTextSize(12.0f);
        textView3.setPadding(UiUtils.dp(this, 16.0f), UiUtils.dp(this, 8.0f), UiUtils.dp(this, 16.0f), 0);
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
        // Compact back header when Settings is opened from top ⋮ menu
        LinearLayout sHdr = new LinearLayout(this);
        sHdr.setOrientation(0);
        sHdr.setGravity(16);
        sHdr.setPadding(UiUtils.dp(this, 2.0f), 0, 0, UiUtils.dp(this, 10.0f));
        TextView backBtn = new TextView(this);
        backBtn.setText(Lang.tr("←  Settings", "←  सेटिंग्स"));
        backBtn.setTextColor(this.theme.textPrimary);
        backBtn.setTextSize(17.5f);
        backBtn.setTypeface(null, 1);
        backBtn.setPadding(0, UiUtils.dp(this, 4.0f), UiUtils.dp(this, 12.0f), UiUtils.dp(this, 4.0f));
        backBtn.setOnClickListener(v -> { this.currentTab = TAB_CHATS; renderTab(TAB_CHATS); });
        sHdr.addView(backBtn);
        linearLayout.addView(sHdr);

        // 1. Sleek WhatsApp-style Profile Header Card
        String nick = this.app.prefs.getNickname();
        String statusTag = this.app.prefs.getStatusTag();
        String nodeId = this.app.prefs.getNodeId();
        String fp = this.app.crypto.getMyFingerprint();

        LinearLayout profileCard = new LinearLayout(this);
        profileCard.setOrientation(0);
        profileCard.setGravity(16);
        profileCard.setPadding(UiUtils.dp(this, 14.0f), UiUtils.dp(this, 14.0f), UiUtils.dp(this, 14.0f), UiUtils.dp(this, 14.0f));
        profileCard.setBackground(UiUtils.roundRect(this.theme.card, 16.0f, this));
        TextView avatar = new TextView(this);
        avatar.setText(UiUtils.initials(nick));
        avatar.setTextColor(-1);
        avatar.setTextSize(19.0f);
        avatar.setTypeface(null, 1);
        avatar.setGravity(17);
        avatar.setBackground(UiUtils.circle(UiUtils.avatarColor(nodeId)));
        LinearLayout.LayoutParams avLp = new LinearLayout.LayoutParams(UiUtils.dp(this, 56.0f), UiUtils.dp(this, 56.0f));
        avLp.rightMargin = UiUtils.dp(this, 14.0f);
        profileCard.addView(avatar, avLp);
        LinearLayout pText = new LinearLayout(this);
        pText.setOrientation(1);
        pText.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1.0f));
        TextView pName = new TextView(this);
        pName.setText(nick);
        pName.setTextColor(this.theme.textPrimary);
        pName.setTextSize(17.5f);
        pName.setTypeface(null, 1);
        TextView pSub = new TextView(this);
        pSub.setText((statusTag == null || statusTag.isEmpty() ? "DoomChat Mesh User" : statusTag) + "\nID: " + nodeId + " • FP: " + fp);
        pSub.setTextColor(this.theme.textSecondary);
        pSub.setTextSize(12.0f);
        pSub.setLineSpacing(0.0f, 1.25f);
        pText.addView(pName);
        pText.addView(pSub);
        profileCard.addView(pText);
        TextView pChev = new TextView(this);
        pChev.setText("›");
        pChev.setTextColor(this.theme.textSecondary);
        pChev.setTextSize(22.0f);
        profileCard.addView(pChev);
        profileCard.setOnClickListener(v -> showAccountSettingsSheet());
        linearLayout.addView(profileCard);
        addSpacer(linearLayout, 14);

        // 2. Compact Grouped Settings Card (7 clean rows)
        LinearLayout group = new LinearLayout(this);
        group.setOrientation(1);
        group.setBackground(UiUtils.roundRect(this.theme.card, 16.0f, this));

        String langLabel = Lang.isHindi() ? "हिन्दी" : "English";
        String themeMode = this.app.prefs.getThemeId();
        String themeLabel = AppTheme.MODE_LIGHT.equals(themeMode)
                ? Lang.tr("Light", "लाइट")
                : (AppTheme.MODE_DARK.equals(themeMode) ? Lang.tr("Dark", "डार्क") : Lang.tr("System Default", "सिस्टम डिफ़ॉल्ट"));
        String privMode = this.app.prefs.getNetworkPrivacyMode();
        int blockedCount = this.app.router.getBlockedPeers().size();
        int reportCount = this.app.db.getSafetyReportCount();
        String hybridMode = this.app.prefs.getHybridMode();
        int activeInv = this.app.db.getActiveInviteTokens().size();
        String torBrief = "OFFLINE".equals(hybridMode)
                ? Lang.tr("Offline Only", "सिर्फ़ ऑफ़लाइन")
                : (this.app.router.isTorActive() ? Lang.tr("Online (Tor Active)", "ऑनलाइन (Tor चालू)") : Lang.tr("Offline (Auto Standby)", "ऑफ़लाइन (ऑटो स्टैंडबाय)"));

        group.addView(makeSettingsRow("👤", Color.parseColor("#0EA5E9"),
                Lang.tr("Account & Identity", "अकाउंट और पहचान"),
                nick + " • " + langLabel + " • ID " + nodeId,
                this::showAccountSettingsSheet));
        addListDivider(group, 66);

        group.addView(makeSettingsRow("🎨", Color.parseColor("#8B5CF6"),
                Lang.tr("Chats & Theme", "चैट्स और थीम"),
                themeLabel + " • " + Math.round(this.app.prefs.getFontScale() * 100.0f) + "% • " + Lang.tr("Chat Lock", "चैट लॉक"),
                this::showChatsThemeSettingsSheet));
        addListDivider(group, 66);

        group.addView(makeSettingsRow("🔒", Color.parseColor("#10B981"),
                Lang.tr("Privacy & Security", "प्राइवेसी और सुरक्षा"),
                privMode + " • " + blockedCount + Lang.tr(" Blocked", " ब्लॉक") + " • " + reportCount + Lang.tr(" Reports", " रिपोर्ट्स"),
                this::showPrivacySettingsSheet));
        addListDivider(group, 66);

        group.addView(makeSettingsRow("🌐", Color.parseColor("#22C55E"),
                Lang.tr("Online P2P (Tor)", "ऑनलाइन P2P (Tor)"),
                torBrief + " • " + activeInv + Lang.tr(" Invites", " इनवाइट"),
                this::showOnlineP2pSettingsSheet));
        addListDivider(group, 66);

        int tpCount = this.app.prefs.getTrustedSosPeers().size();
        int phCount = this.app.prefs.getTrustedSosPhones().size();
        String helpNum = this.app.prefs.getSosEmergencyNumber();
        group.addView(makeSettingsRow("🆘", this.theme.sos,
                Lang.tr("Emergency SOS Circle", "आपातकालीन SOS सर्कल"),
                tpCount + Lang.tr(" peers", " पीयर्स") + " • " + phCount + Lang.tr(" SMS", " SMS")
                        + " • " + (this.app.prefs.isSosShareLocationEnabled() ? "GPS ON" : "GPS OFF")
                        + " • " + helpNum,
                this::showSosCircleSettingsSheet));
        addListDivider(group, 66);

        group.addView(makeSettingsRow("📡", Color.parseColor("#F59E0B"),
                Lang.tr("Mesh & Notifications", "मेश और नोटिफ़िकेशन"),
                (this.app.prefs.isBleEnabled() ? "BLE" : "BLE off") + " • " + (this.app.prefs.isLanEnabled() ? "LAN" : "LAN off") + " • TTL " + this.app.prefs.getDefaultTtl(),
                this::showMeshSettingsSheet));
        addListDivider(group, 66);

        group.addView(makeSettingsRow("👥", Color.parseColor("#14B8A6"),
                Lang.tr("Invite Friends & Share", "दोस्तों को बुलाएँ और शेयर करें"),
                Lang.tr("Contacts picker, WhatsApp, SMS & Tor link", "कॉन्टैक्ट पिकर, WhatsApp, SMS और Tor लिंक"),
                this::showInviteShareSheet));
        addListDivider(group, 66);

        group.addView(makeSettingsRow("🛡", Color.parseColor("#EF4444"),
                Lang.tr("Help, Legal & Reset", "मदद, नियम और रीसेट"),
                Lang.tr("Privacy Policy, Terms & Panic Wipe", "प्राइवेसी पॉलिसी, नियम और पैनिक वाइप"),
                this::showLegalAndResetSheet));

        linearLayout.addView(group);
        addSpacer(linearLayout, 18);

        TextView ver = new TextView(this);
        ver.setText("DoomChat v2.20.0  •  Zero Central Servers");
        ver.setTextColor(this.theme.textSecondary);
        ver.setTextSize(11.5f);
        ver.setGravity(17);
        linearLayout.addView(ver);
    }

    private View makeSettingsRow(String icon, int badgeColor, String title, String subtitle, Runnable onClick) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(0);
        row.setGravity(16);
        row.setPadding(UiUtils.dp(this, 14.0f), UiUtils.dp(this, 13.0f), UiUtils.dp(this, 14.0f), UiUtils.dp(this, 13.0f));
        TextView ic = new TextView(this);
        ic.setText(icon);
        ic.setTextColor(-1);
        ic.setTextSize(16.0f);
        ic.setGravity(17);
        ic.setBackground(UiUtils.circle(adjustAlpha(badgeColor, 0.22f)));
        ic.setTextColor(badgeColor);
        LinearLayout.LayoutParams icLp = new LinearLayout.LayoutParams(UiUtils.dp(this, 38.0f), UiUtils.dp(this, 38.0f));
        icLp.rightMargin = UiUtils.dp(this, 14.0f);
        row.addView(ic, icLp);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(1);
        col.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1.0f));
        TextView tvT = new TextView(this);
        tvT.setText(title);
        tvT.setTextColor(this.theme.textPrimary);
        tvT.setTextSize(15.0f);
        tvT.setTypeface(null, 1);
        TextView tvS = new TextView(this);
        tvS.setText(subtitle);
        tvS.setTextColor(this.theme.textSecondary);
        tvS.setTextSize(12.0f);
        tvS.setSingleLine(true);
        tvS.setEllipsize(TextUtils.TruncateAt.END);
        col.addView(tvT);
        col.addView(tvS);
        row.addView(col);
        TextView chev = new TextView(this);
        chev.setText("›");
        chev.setTextColor(this.theme.textSecondary);
        chev.setTextSize(20.0f);
        chev.setPadding(UiUtils.dp(this, 8.0f), 0, 0, 0);
        row.addView(chev);
        row.setOnClickListener(v -> onClick.run());
        return row;
    }

    private android.app.Dialog showSettingsSheet(String title, LinearLayout body) {
        final android.app.Dialog dialog = new android.app.Dialog(this);
        dialog.requestWindowFeature(1);
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(1);
        wrap.setPadding(UiUtils.dp(this, 18.0f), UiUtils.dp(this, 12.0f), UiUtils.dp(this, 18.0f), UiUtils.dp(this, 20.0f));
        android.graphics.drawable.GradientDrawable gd = new android.graphics.drawable.GradientDrawable();
        gd.setColor(this.theme.surface);
        float r = UiUtils.dp(this, 22.0f);
        gd.setCornerRadii(new float[]{r, r, r, r, 0.0f, 0.0f, 0.0f, 0.0f});
        wrap.setBackground(gd);
        View handle = new View(this);
        handle.setBackground(UiUtils.roundRect(this.theme.divider, 4.0f, this));
        LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(UiUtils.dp(this, 42.0f), UiUtils.dp(this, 4.0f));
        hLp.gravity = 1;
        hLp.bottomMargin = UiUtils.dp(this, 14.0f);
        wrap.addView(handle, hLp);
        TextView tvTitle = new TextView(this);
        tvTitle.setText(title);
        tvTitle.setTextColor(this.theme.textPrimary);
        tvTitle.setTextSize(18.0f);
        tvTitle.setTypeface(null, 1);
        tvTitle.setPadding(0, 0, 0, UiUtils.dp(this, 12.0f));
        wrap.addView(tvTitle);
        ScrollView sv = new ScrollView(this);
        sv.addView(body);
        wrap.addView(sv, new LinearLayout.LayoutParams(-1, -2, 1.0f));
        addSpacer(wrap, 10);
        Button closeBtn = styledButton(Lang.tr("Done", "हो गया"), this.theme.card, this.theme.textPrimary);
        closeBtn.setOnClickListener(v -> dialog.dismiss());
        wrap.addView(closeBtn);
        dialog.setContentView(wrap);
        Window w = dialog.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0));
            w.setGravity(80);
            w.setLayout(-1, -2);
        }
        dialog.show();
        return dialog;
    }

    private void showAccountSettingsSheet() {
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(1);
        TextView info = new TextView(this);
        info.setText(Lang.tr("Nickname: ", "नाम: ") + this.app.prefs.getNickname()
                + "\n" + Lang.tr("Status: ", "स्टेटस: ") + this.app.prefs.getStatusTag()
                + "\n" + Lang.tr("Node ID: ", "नोड आईडी: ") + this.app.prefs.getNodeId()
                + "\n" + Lang.tr("Safety Fingerprint: ", "सुरक्षा फ़िंगरप्रिंट: ") + this.app.crypto.getMyFingerprint()
                + "\n" + Lang.tr("Packets Relayed: ", "रिले किए गए पैकेट: ") + this.app.router.getTotalRelayedCount());
        info.setTextColor(this.theme.textPrimary);
        info.setTextSize(13.5f);
        info.setLineSpacing(0.0f, 1.35f);
        info.setPadding(UiUtils.dp(this, 14.0f), UiUtils.dp(this, 12.0f), UiUtils.dp(this, 14.0f), UiUtils.dp(this, 12.0f));
        info.setBackground(UiUtils.roundRect(this.theme.card, 14.0f, this));
        body.addView(info);
        addSpacer(body, 12);
        final android.app.Dialog[] ref = new android.app.Dialog[1];
        Button nickBtn = styledButton(Lang.tr("Change Display Name", "नाम बदलें"), this.theme.accent, this.theme.accentText);
        nickBtn.setOnClickListener(v -> { ref[0].dismiss(); showNicknameDialog(); });
        body.addView(nickBtn);
        addSpacer(body, 8);
        Button stBtn = styledButton(Lang.tr("Set Offline Status Tag", "ऑफ़लाइन स्टेटस बदलें"), this.theme.card, this.theme.textPrimary);
        stBtn.setOnClickListener(v -> { ref[0].dismiss(); showStatusTagDialog(); });
        body.addView(stBtn);
        addSpacer(body, 12);
        LinearLayout langRow = new LinearLayout(this);
        langRow.setOrientation(0);
        boolean hi = Lang.isHindi();
        Button enBtn = styledButton("English" + (!hi ? "  ✓" : ""), !hi ? this.theme.accent : this.theme.card, !hi ? this.theme.accentText : this.theme.textPrimary);
        enBtn.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1.0f));
        enBtn.setOnClickListener(v -> { ref[0].dismiss(); m180lambda$buildSettingsTab$26$comjarvismeshchatuiMainActivity(v); });
        langRow.addView(enBtn);
        langRow.addView(new View(this), new LinearLayout.LayoutParams(UiUtils.dp(this, 10.0f), 1));
        Button hiBtn = styledButton("हिन्दी" + (hi ? "  ✓" : ""), hi ? this.theme.accent : this.theme.card, hi ? this.theme.accentText : this.theme.textPrimary);
        hiBtn.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1.0f));
        hiBtn.setOnClickListener(v -> { ref[0].dismiss(); m181lambda$buildSettingsTab$27$comjarvismeshchatuiMainActivity(v); });
        langRow.addView(hiBtn);
        body.addView(langRow);
        ref[0] = showSettingsSheet(Lang.tr("Account & Identity", "अकाउंट और पहचान"), body);
    }

    private void showChatsThemeSettingsSheet() {
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(1);
        final android.app.Dialog[] ref = new android.app.Dialog[1];
        String currentMode = this.app.prefs.getThemeId();
        String[][] themeOptions = {
                {AppTheme.MODE_SYSTEM, Lang.tr("System Default", "फ़ोन डिफ़ॉल्ट (System)"), Lang.tr("Follows phone Dark / Light mode", "फ़ोन मोड के साथ अपने-आप बदलती है")},
                {AppTheme.MODE_DARK, Lang.tr("Dark", "डार्क"), Lang.tr("Always use dark theme", "हमेशा डार्क थीम रखें")},
                {AppTheme.MODE_LIGHT, Lang.tr("Light", "लाइट"), Lang.tr("Always use light theme", "हमेशा लाइट थीम रखें")}
        };
        LinearLayout tCard = makeCard();
        for (int ti = 0; ti < themeOptions.length; ti++) {
            final String modeId = themeOptions[ti][0];
            boolean selected = modeId.equals(currentMode);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(0);
            row.setGravity(16);
            row.setPadding(UiUtils.dp(this, 8.0f), UiUtils.dp(this, 10.0f), UiUtils.dp(this, 8.0f), UiUtils.dp(this, 10.0f));
            if (selected) {
                row.setBackground(UiUtils.roundRect(adjustAlpha(this.theme.accent, 0.16f), 10.0f, this));
            }
            LinearLayout tc = new LinearLayout(this);
            tc.setOrientation(1);
            TextView tvT = new TextView(this);
            tvT.setText(themeOptions[ti][1] + (selected ? "  ✓" : ""));
            tvT.setTextColor(this.theme.textPrimary);
            tvT.setTextSize(14.5f);
            tvT.setTypeface(null, selected ? 1 : 0);
            TextView tvD = new TextView(this);
            tvD.setText(themeOptions[ti][2]);
            tvD.setTextColor(this.theme.textSecondary);
            tvD.setTextSize(11.5f);
            tc.addView(tvT);
            tc.addView(tvD);
            row.addView(tc);
            row.setOnClickListener(v -> { ref[0].dismiss(); applyThemeMode(modeId); });
            tCard.addView(row);
        }
        body.addView(tCard);
        addSpacer(body, 10);
        LinearLayout cCard = makeCard();
        addToggleRow(cCard, Lang.tr("Read Receipts", "रीड रिसीप्ट"), Lang.tr("Show blue ✓✓ when reading DMs", "मैसेज पढ़ने पर नीला ✓✓ दिखाएं"), this.app.prefs.isReadReceiptsEnabled(), z -> m187lambda$buildSettingsTab$33$comjarvismeshchatuiMainActivity(z));
        addToggleRow(cCard, Lang.tr("Biometric Chat Lock", "बायोमेट्रिक चैट लॉक"), Lang.tr("Unlock locked chats with fingerprint", "फ़िंगरप्रिंट से लॉक चैट खोलें"), this.app.prefs.isUseBiometricForChatLock(), z -> m195lambda$buildSettingsTab$41$comjarvismeshchatuiMainActivity(z));
        body.addView(cCard);
        addSpacer(body, 10);
        Button fontBtn = styledButton(Lang.tr("Chat Font Size: ", "फ़ॉन्ट साइज़: ") + Math.round(this.app.prefs.getFontScale() * 100.0f) + "%", this.theme.card, this.theme.textPrimary);
        fontBtn.setOnClickListener(v -> { ref[0].dismiss(); m194lambda$buildSettingsTab$40$comjarvismeshchatuiMainActivity(v); });
        body.addView(fontBtn);
        addSpacer(body, 8);
        Button pinBtn = styledButton(this.app.prefs.hasChatLockPin() ? Lang.tr("Change Chat Lock PIN", "चैट लॉक PIN बदलें") : Lang.tr("Set Chat Lock PIN", "चैट लॉक PIN सेट करें"), this.theme.card, this.theme.textPrimary);
        pinBtn.setOnClickListener(v -> { ref[0].dismiss(); m199lambda$buildSettingsTab$45$comjarvismeshchatuiMainActivity(v); });
        body.addView(pinBtn);
        ref[0] = showSettingsSheet(Lang.tr("Chats & Theme", "चैट्स और थीम"), body);
    }

    private void showPrivacySettingsSheet() {
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(1);
        final android.app.Dialog[] ref = new android.app.Dialog[1];
        String pm = this.app.prefs.getNetworkPrivacyMode();
        String pmLabel = "LOCKED".equals(pm) ? "🔒 LOCKED (Passcode)" : ("REQUEST".equals(pm) ? "✋ REQUEST (Approval Needed)" : "🌍 OPEN (Anyone Nearby)");
        TextView pInfo = new TextView(this);
        pInfo.setText(Lang.tr("Network Shield: ", "नेटवर्क शील्ड: ") + pmLabel
                + "\n" + Lang.tr("SOS alerts always bypass locks to reach nearby peers.", "SOS अलर्ट हमेशा प्राइवेसी लॉक पार करके पहुँचते हैं।"));
        pInfo.setTextColor(this.theme.textSecondary);
        pInfo.setTextSize(12.5f);
        pInfo.setLineSpacing(0.0f, 1.3f);
        pInfo.setPadding(UiUtils.dp(this, 14.0f), UiUtils.dp(this, 12.0f), UiUtils.dp(this, 14.0f), UiUtils.dp(this, 12.0f));
        pInfo.setBackground(UiUtils.roundRect(this.theme.card, 14.0f, this));
        body.addView(pInfo);
        addSpacer(body, 10);
        Button modeBtn = styledButton(Lang.tr("Change Network Privacy Mode", "नेटवर्क प्राइवेसी मोड बदलें"), this.theme.accent, this.theme.accentText);
        modeBtn.setOnClickListener(v -> { ref[0].dismiss(); m200lambda$buildSettingsTab$46$comjarvismeshchatuiMainActivity(v); });
        body.addView(modeBtn);
        addSpacer(body, 8);
        Button passBtn = styledButton(this.app.prefs.hasNetworkPasscode() ? Lang.tr("Change Join Passcode", "जॉइन पासकोड बदलें") : Lang.tr("Set Join Passcode", "जॉइन पासकोड सेट करें"), this.theme.card, this.theme.textPrimary);
        passBtn.setOnClickListener(v -> { ref[0].dismiss(); m201lambda$buildSettingsTab$47$comjarvismeshchatuiMainActivity(v); });
        body.addView(passBtn);
        addSpacer(body, 8);
        final List<Peer> blockedPeers = this.app.router.getBlockedPeers();
        Button blockBtn = styledButton(Lang.tr("Blocked Peers (" + blockedPeers.size() + ")", "ब्लॉक किए गए पीयर्स (" + blockedPeers.size() + ")"), this.theme.card, this.theme.textPrimary);
        blockBtn.setOnClickListener(v -> { ref[0].dismiss(); showBlockedPeersDialog(blockedPeers); });
        body.addView(blockBtn);
        addSpacer(body, 8);
        int reportCount = this.app.db.getSafetyReportCount();
        Button repBtn = styledButton(Lang.tr("Local Safety Reports (" + reportCount + ")", "लोकल सेफ़्टी रिपोर्ट्स (" + reportCount + ")"), this.theme.card, this.theme.textPrimary);
        repBtn.setOnClickListener(v -> { ref[0].dismiss(); SafetyHelper.showLocalReportsDialog(this, () -> renderTab(3)); });
        body.addView(repBtn);
        ref[0] = showSettingsSheet(Lang.tr("Privacy & Security", "प्राइवेसी और सुरक्षा"), body);
    }

    private void showOnlineP2pSettingsSheet() {
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(1);
        final android.app.Dialog[] ref = new android.app.Dialog[1];
        String hybridMode = this.app.prefs.getHybridMode();
        String myOnion = this.app.prefs.getMyOnionAddress();
        int onionPeerCount = this.app.router.getOnlineOnionPeerCount();
        String torStatusLine = "OFFLINE".equals(hybridMode)
                ? Lang.tr("⚪ Mode: OFFLINE ONLY (BLE/LAN mesh)", "⚪ मोड: सिर्फ़ ऑफ़लाइन (BLE/LAN मेश)")
                : (this.app.router.isTorActive()
                        ? Lang.tr("🟢 Online • Tor P2P Active (SOCKS " + this.app.prefs.getTorSocksPort() + ")", "🟢 ऑनलाइन • Tor P2P चालू (SOCKS " + this.app.prefs.getTorSocksPort() + ")")
                        : Lang.tr("⚪ Offline • Auto fallback to BLE/LAN mesh", "⚪ ऑफ़लाइन • अपने-आप BLE/LAN मेश चालू"));
        TextView info = new TextView(this);
        info.setText(torStatusLine + "\n" + Lang.tr("Mode: ", "मोड: ") + hybridMode + " • " + Lang.tr("Online peers: ", "ऑनलाइन पीयर्स: ") + onionPeerCount
                + "\n" + Lang.tr("My .onion: ", "मेरा .onion: ") + (myOnion.isEmpty() ? Lang.tr("Not set", "सेट नहीं") : myOnion));
        info.setTextColor(this.theme.textSecondary);
        info.setTextSize(12.0f);
        info.setLineSpacing(0.0f, 1.3f);
        info.setPadding(UiUtils.dp(this, 14.0f), UiUtils.dp(this, 12.0f), UiUtils.dp(this, 14.0f), UiUtils.dp(this, 12.0f));
        info.setBackground(UiUtils.roundRect(this.theme.card, 14.0f, this));
        body.addView(info);
        addSpacer(body, 10);
        Button modeBtn = styledButton(Lang.tr("Switch Mode: " + hybridMode, "मोड बदलें: " + hybridMode), this.theme.accent, this.theme.accentText);
        modeBtn.setOnClickListener(v -> { ref[0].dismiss(); showHybridModeDialog(); });
        body.addView(modeBtn);
        addSpacer(body, 8);
        Button onionBtn = styledButton(myOnion.isEmpty() ? Lang.tr("Set My .onion Address", "अपना .onion पता सेट करें") : Lang.tr("Update My .onion Address", "अपना .onion पता बदलें"), this.theme.card, this.theme.textPrimary);
        onionBtn.setOnClickListener(v -> { ref[0].dismiss(); showSetMyOnionDialog(); });
        body.addView(onionBtn);
        addSpacer(body, 8);
        Button createInvBtn = styledButton(Lang.tr("Create Invite Link (1-Time / Expiring)", "इनवाइट लिंक बनाएँ (वन-टाइम / एक्सपायरिंग)"), this.theme.card, this.theme.textPrimary);
        createInvBtn.setOnClickListener(v -> { ref[0].dismiss(); showCreateInviteDialog(); });
        body.addView(createInvBtn);
        addSpacer(body, 8);
        int activeInv = this.app.db.getActiveInviteTokens().size();
        Button manageInvBtn = styledButton(Lang.tr("Manage Active Invites (" + activeInv + ")", "सक्रिय इनवाइट प्रबंधित करें (" + activeInv + ")"), this.theme.card, this.theme.textPrimary);
        manageInvBtn.setOnClickListener(v -> { ref[0].dismiss(); showManageInvitesDialog(); });
        body.addView(manageInvBtn);
        addSpacer(body, 8);
        Button addPeerBtn = styledButton(Lang.tr("Add Online Peer (.onion Invite)", "ऑनलाइन पीयर जोड़ें (.onion इनवाइट)"), this.theme.card, this.theme.textPrimary);
        addPeerBtn.setOnClickListener(v -> { ref[0].dismiss(); showAddOnlinePeerDialog(); });
        body.addView(addPeerBtn);
        addSpacer(body, 8);
        Button pingBtn = styledButton(Lang.tr("Check Tor & Ping Peers", "Tor जाँचें और पीयर्स को पिंग करें"), this.theme.card, this.theme.textPrimary);
        pingBtn.setOnClickListener(v -> {
            ref[0].dismiss();
            this.app.router.triggerTorProbe();
            if (this.app.router.isTorActive()) {
                this.app.router.onTorBecameActive();
                Toast.makeText(this, Lang.tr("Tor active — pinged online peers!", "Tor चालू है — ऑनलाइन पीयर्स को पिंग भेजा गया!"), 0).show();
            } else {
                Toast.makeText(this, Lang.tr("Tor not detected. Start doomchat in Termux.", "Tor नहीं मिला। Termux में doomchat चलाएँ।"), 1).show();
            }
            renderTab(3);
        });
        body.addView(pingBtn);
        ref[0] = showSettingsSheet(Lang.tr("Online P2P (Tor)", "ऑनलाइन P2P (Tor)"), body);
    }

    private void showMeshSettingsSheet() {
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(1);
        final android.app.Dialog[] ref = new android.app.Dialog[1];
        LinearLayout card = makeCard();
        addToggleRow(card, Lang.tr("Mesh Service Active", "मेश सर्विस सक्रिय"), Lang.tr("Keep background relay running", "बैकग्राउंड रिले चालू रखें"), this.app.prefs.isMeshRunning(), z -> m185lambda$buildSettingsTab$31$comjarvismeshchatuiMainActivity(z));
        addToggleRow(card, Lang.tr("Multi-Hop Relay", "मल्टी-हॉप रिले"), Lang.tr("Forward encrypted packets (A → B → C)", "एन्क्रिप्टेड पैकेट आगे भेजें"), this.app.prefs.isRelayEnabled(), z -> m186lambda$buildSettingsTab$32$comjarvismeshchatuiMainActivity(z));
        addToggleRow(card, Lang.tr("Bluetooth LE Transport", "ब्लूटूथ LE कनेक्शन"), Lang.tr("Direct phone-to-phone mesh", "सीधा फ़ोन-टू-फ़ोन मेश"), this.app.prefs.isBleEnabled(), z -> m188lambda$buildSettingsTab$34$comjarvismeshchatuiMainActivity(z));
        addToggleRow(card, Lang.tr("Hotspot / Wi-Fi LAN", "हॉटस्पॉट / वाई-फाई LAN"), Lang.tr("Fast local chat, files & calls", "तेज़ लोकल चैट, फ़ाइल और कॉल"), this.app.prefs.isLanEnabled(), z -> m189lambda$buildSettingsTab$35$comjarvismeshchatuiMainActivity(z));
        addToggleRow(card, Lang.tr("Message Notifications", "मैसेज नोटिफ़िकेशन"), Lang.tr("Alert on incoming messages", "नए मैसेज का अलर्ट"), this.app.prefs.isNotificationsEnabled(), z -> m190lambda$buildSettingsTab$36$comjarvismeshchatuiMainActivity(z));
        addToggleRow(card, Lang.tr("Battery-Saver Scan", "बैटरी सेवर स्कैन"), Lang.tr("30 min silent background sync", "30 मिनट साइलेंट बैकग्राउंड स्कैन"), this.app.prefs.isBatterySaver(), z -> m191lambda$buildSettingsTab$37$comjarvismeshchatuiMainActivity(z));
        body.addView(card);
        addSpacer(body, 10);
        Button toneBtn = styledButton(Lang.tr("Notification Sound Tone", "नोटिफ़िकेशन टोन बदलें"), this.theme.card, this.theme.textPrimary);
        toneBtn.setOnClickListener(v -> { ref[0].dismiss(); m192lambda$buildSettingsTab$38$comjarvismeshchatuiMainActivity(v); });
        body.addView(toneBtn);
        addSpacer(body, 8);
        Button ttlBtn = styledButton(Lang.tr("Max Relay Hops (TTL): ", "अधिकतम रिले हॉप्स (TTL): ") + this.app.prefs.getDefaultTtl(), this.theme.card, this.theme.textPrimary);
        ttlBtn.setOnClickListener(v -> { ref[0].dismiss(); m193lambda$buildSettingsTab$39$comjarvismeshchatuiMainActivity(v); });
        body.addView(ttlBtn);
        ref[0] = showSettingsSheet(Lang.tr("Mesh & Notifications", "मेश और नोटिफ़िकेशन"), body);
    }

    private void showInviteShareSheet() {
        List<ModernSheet.Option> opts = new ArrayList<>();
        opts.add(new ModernSheet.Option("👥", Lang.tr("Invite from Contacts", "कॉन्टैक्ट से इनवाइट करें"),
                Lang.tr("Pick a contact (no permission needed) & send via WhatsApp / SMS", "कॉन्टैक्ट चुनें (बिना परमिशन) और WhatsApp / SMS भेजें"),
                "PRIVATE", this.theme.accent, false, this::launchContactPicker));
        opts.add(new ModernSheet.Option("📲", Lang.tr("Share App & Setup Guide", "ऐप व सेटअप गाइड शेयर करें"),
                Lang.tr("Send latest GitHub APK link + install & Tor guide", "लेटेस्ट GitHub APK लिंक + इंस्टॉल व Tor गाइड भेजें"),
                "GITHUB", Color.parseColor("#0EA5E9"), false, () -> showContactInviteDialog(null, null)));
        opts.add(new ModernSheet.Option("🔗", Lang.tr("Create 1-Time Tor Invite", "वन-टाइम Tor इनवाइट बनाएँ"),
                Lang.tr("Expiring direct P2P invite link for friends far away", "दूर बैठे दोस्तों के लिए एक्सपायरिंग P2P लिंक"),
                "P2P", Color.parseColor("#10B981"), false, this::showCreateInviteDialog));
        opts.add(new ModernSheet.Option("⚡", Lang.tr("Share Files on LAN", "LAN पर फ़ाइल शेयर करें"),
                Lang.tr("Send APK or media directly over Wi-Fi / Hotspot", "Wi-Fi / हॉटस्पॉट पर सीधे APK या फ़ाइल भेजें"),
                "LAN", Color.parseColor("#F59E0B"), false, () -> startActivity(new Intent(this, (Class<?>) ShareActivity.class))));
        ModernSheet.showOptions(this, this.theme,
                Lang.tr("Invite Friends & Share", "दोस्तों को बुलाएँ और शेयर करें"),
                Lang.tr("Zero servers — DoomChat never uploads your contacts.", "ज़ीरो सर्वर — आपके कॉन्टैक्ट्स कहीं अपलोड नहीं होते।"),
                opts);
    }

    private void showLegalAndResetSheet() {
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(1);
        final android.app.Dialog[] ref = new android.app.Dialog[1];
        Button privacyBtn = styledButton(Lang.tr("Privacy Policy", "प्राइवेसी पॉलिसी"), this.theme.card, this.theme.textPrimary);
        privacyBtn.setOnClickListener(v -> { ref[0].dismiss(); SafetyHelper.openUrl(this, SafetyHelper.PRIVACY_POLICY_URL); });
        body.addView(privacyBtn);
        addSpacer(body, 8);
        Button termsBtn = styledButton(Lang.tr("Terms of Use & Rules", "उपयोग की शर्तें और नियम"), this.theme.card, this.theme.textPrimary);
        termsBtn.setOnClickListener(v -> { ref[0].dismiss(); SafetyHelper.showTermsDialog(this, false, null); });
        body.addView(termsBtn);
        addSpacer(body, 14);
        TextView warn = new TextView(this);
        warn.setText(Lang.tr("Emergency Panic Wipe instantly erases all chats, peers, invites, and resets your encryption identity.", "पैनिक वाइप तुरंत सभी चैट्स, पीयर्स, इनवाइट्स हटाकर नई एन्क्रिप्शन आईडी बना देगा।"));
        warn.setTextColor(this.theme.textSecondary);
        warn.setTextSize(12.0f);
        body.addView(warn);
        addSpacer(body, 10);
        Button wipeBtn = styledButton(Lang.tr("Panic Wipe All Data & Reset ID", "सभी डेटा हटाएँ और नई आईडी बनाएँ"), this.theme.sos, -1);
        wipeBtn.setOnClickListener(v -> { ref[0].dismiss(); m203lambda$buildSettingsTab$49$comjarvismeshchatuiMainActivity(v); });
        body.addView(wipeBtn);
        ref[0] = showSettingsSheet(Lang.tr("Help, Legal & Reset", "मदद, नियम और रीसेट"), body);
    }

    private void showTopOverflowMenu() {
        List<ModernSheet.Option> opts = new ArrayList<>();
        opts.add(new ModernSheet.Option("👥", Lang.tr("Invite from Contacts", "कॉन्टैक्ट से इनवाइट करें"),
                Lang.tr("WhatsApp / SMS with latest release link", "लेटेस्ट रिलीज़ लिंक के साथ WhatsApp / SMS"),
                "", this.theme.accent, false, this::launchContactPicker));
        opts.add(new ModernSheet.Option("#", Lang.tr("New Group Channel", "नया ग्रुप चैनल"),
                Lang.tr("Create or join an encrypted mesh channel", "एन्क्रिप्टेड मेश चैनल बनाएँ या जुड़ें"),
                "", Color.parseColor("#8B5CF6"), false, this::showCreateChannelDialog));
        opts.add(new ModernSheet.Option("🔗", Lang.tr("Add Online Peer (.onion)", "ऑनलाइन पीयर जोड़ें (.onion)"),
                Lang.tr("Paste a friend's invite link", "दोस्त का इनवाइट लिंक पेस्ट करें"),
                "", Color.parseColor("#10B981"), false, this::showAddOnlinePeerDialog));
        opts.add(new ModernSheet.Option("⚡", Lang.tr("Share Files (LAN)", "फ़ाइल शेयर (LAN)"),
                Lang.tr("Direct Wi-Fi transfer nearby", "पास के फ़ोन को सीधा ट्रांसफ़र"),
                "", Color.parseColor("#F59E0B"), false, () -> startActivity(new Intent(this, (Class<?>) ShareActivity.class))));
        opts.add(new ModernSheet.Option("⚙", Lang.tr("Settings", "सेटिंग्स"),
                Lang.tr("Theme, Tor P2P, Privacy & Blocked Peers", "थीम, Tor P2P, प्राइवेसी और ब्लॉक लिस्ट"),
                "", Color.parseColor("#64748B"), false, () -> { this.currentTab = TAB_SETTINGS; renderTab(TAB_SETTINGS); }));
        ModernSheet.showOptions(this, this.theme, "DoomChat", Lang.tr("Quick Actions", "त्वरित विकल्प"), opts);
    }

    private void showNewChatSheet() {
        List<ModernSheet.Option> opts = new ArrayList<>();
        final List<Peer> known = new ArrayList<>();
        for (Peer p : this.app.router.getPeersList()) {
            if (!p.blocked) {
                known.add(p);
            }
        }
        if (!known.isEmpty()) {
            opts.add(new ModernSheet.Option("💬", Lang.tr("Start Chat with Peer (" + known.size() + ")", "सेव किए गए पीयर से चैट (" + known.size() + ")"),
                    Lang.tr("Message nearby or online DoomChat friends", "पास या ऑनलाइन DoomChat दोस्तों से बात करें"),
                    "READY", this.theme.online, false, () -> showPeerPickerForChat(known)));
        }
        opts.add(new ModernSheet.Option("👥", Lang.tr("Invite from Contacts", "कॉन्टैक्ट से इनवाइट करें"),
                Lang.tr("Pick a friend & send download link via WhatsApp / SMS", "दोस्त चुनें और WhatsApp / SMS पर लिंक भेजें"),
                "INVITE", this.theme.accent, false, this::launchContactPicker));
        opts.add(new ModernSheet.Option("🔗", Lang.tr("Add Online Peer (.onion)", "ऑनलाइन पीयर जोड़ें (.onion)"),
                Lang.tr("Connect across cities using an invite link", "इनवाइट लिंक से दूर बैठे दोस्त से जुड़ें"),
                "P2P", Color.parseColor("#10B981"), false, this::showAddOnlinePeerDialog));
        opts.add(new ModernSheet.Option("🔑", Lang.tr("Create 1-Time Invite Link", "वन-टाइम इनवाइट लिंक बनाएँ"),
                Lang.tr("Generate a single-use or expiring Tor link", "एक बार चलने वाला या एक्सपायरिंग लिंक बनाएँ"),
                "TOR", Color.parseColor("#0EA5E9"), false, this::showCreateInviteDialog));
        opts.add(new ModernSheet.Option("#", Lang.tr("New Group Channel", "नया ग्रुप चैनल"),
                Lang.tr("Create or join an offline mesh group", "ऑफ़लाइन मेश ग्रुप बनाएँ या जुड़ें"),
                "", Color.parseColor("#8B5CF6"), false, this::showCreateChannelDialog));
        opts.add(new ModernSheet.Option("📢", Lang.tr("Nearby Broadcast", "आस-पास ब्रॉडकास्ट"),
                Lang.tr("Talk to everyone in offline range", "ऑफ़लाइन रेंज में सभी से बात करें"),
                "MESH", Color.parseColor("#F59E0B"), false, () -> m172lambda$buildChatsTab$8$comjarvismeshchatuiMainActivity("nearby", Lang.tr("Nearby Broadcast", "आस-पास ब्रॉडकास्ट"))));
        ModernSheet.showOptions(this, this.theme,
                Lang.tr("New Chat & Invite", "नई चैट और इनवाइट"),
                Lang.tr("Zero-server contacts: only picks the contact you tap.", "ज़ीरो सर्वर: सिर्फ़ वही कॉन्टैक्ट पढ़ता है जिसे आप चुनते हैं।"),
                opts);
    }

    private void showPeerPickerForChat(final List<Peer> peers) {
        String[] labels = new String[peers.size()];
        for (int i = 0; i < peers.size(); i++) {
            Peer p = peers.get(i);
            String name = (p.nickname == null || p.nickname.isEmpty()) ? p.nodeId : p.nickname;
            labels[i] = (p.isOnline() ? "🟢 " : "⚪ ") + name + " (" + p.nodeId + ")";
        }
        new AlertDialog.Builder(this)
                .setTitle(Lang.tr("DoomChat Peers", "DoomChat पीयर्स"))
                .setItems(labels, (d, idx) -> {
                    Peer sel = peers.get(idx);
                    String name = (sel.nickname == null || sel.nickname.isEmpty()) ? sel.nodeId : sel.nickname;
                    m172lambda$buildChatsTab$8$comjarvismeshchatuiMainActivity("dm:" + sel.nodeId, name);
                })
                .setNegativeButton(Lang.tr("Cancel", "रद्द करें"), null)
                .show();
    }

    private void launchContactPicker() {
        try {
            Intent pick = new Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI);
            startActivityForResult(pick, REQ_PICK_CONTACT);
        } catch (Exception e) {
            showContactInviteDialog(null, null);
        }
    }

    private void handlePickedContact(Uri contactUri) {
        String name = null;
        String phone = null;
        try (Cursor c = getContentResolver().query(
                contactUri,
                new String[]{ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER},
                null, null, null)) {
            if (c != null && c.moveToFirst()) {
                name = c.getString(0);
                phone = c.getString(1);
            }
        } catch (Exception ignored) {
        }
        showContactInviteDialog(name, phone);
    }

    private String buildAppInviteMessage(String contactName, boolean includeOneTimeTor) {
        String greeting = (contactName != null && !contactName.trim().isEmpty())
                ? "Hi " + contactName.trim() + "!\n\n"
                : "Hey!\n\n";
        StringBuilder sb = new StringBuilder();
        sb.append(greeting);
        sb.append("Join me on DoomChat — private chat with zero servers, zero ads, and offline mesh + online P2P!\n\n");
        sb.append("1. Download latest APK & Tor Kit:\n").append(RELEASE_URL).append("\n\n");
        sb.append("2. Quick Setup:\n");
        sb.append("• Install DoomChat-v2.20.0.apk (works offline instantly via Bluetooth & Wi-Fi LAN).\n");
        sb.append("• For long-range online P2P: install Termux + unzip DoomChat-Termux-Tor-Kit.zip and run 'doomchat'.\n");
        if (includeOneTimeTor) {
            String oneTime = this.app.router.buildMyOnionInvite(86_400_000L, true, "Contact invite (24h)");
            if (oneTime != null) {
                sb.append("\n3. My private 1-time invite link (expires in 24h):\n").append(oneTime).append("\n");
            }
        }
        return sb.toString();
    }

    private void showContactInviteDialog(final String contactName, final String rawPhone) {
        final boolean hasOnion = TorMeshTransport.normalizeOnionAddress(this.app.prefs.getMyOnionAddress()) != null;
        final String digits = normalizePhoneDigits(rawPhone);
        String who = (contactName != null && !contactName.trim().isEmpty()) ? contactName.trim() : Lang.tr("Friends", "दोस्तों को");
        List<ModernSheet.Option> opts = new ArrayList<>();
        opts.add(new ModernSheet.Option("💬", Lang.tr("Invite via WhatsApp", "WhatsApp पर इनवाइट भेजें"),
                digits.isEmpty() ? Lang.tr("Opens WhatsApp share picker", "WhatsApp चैट चुनें") : Lang.tr("Send directly to " + rawPhone, "सीधे " + rawPhone + " को भेजें"),
                "WA", Color.parseColor("#25D366"), false, () -> sendWhatsAppInvite(digits, buildAppInviteMessage(contactName, false))));
        if (hasOnion) {
            opts.add(new ModernSheet.Option("🔐", Lang.tr("WhatsApp + 1-Time Tor Link", "WhatsApp + वन-टाइम Tor लिंक"),
                    Lang.tr("Includes APK link, setup guide & a 24h single-use P2P invite", "APK लिंक, गाइड और 24h सिंगल-यूज़ P2P लिंक सहित"),
                    "24H", this.theme.online, false, () -> sendWhatsAppInvite(digits, buildAppInviteMessage(contactName, true))));
        }
        opts.add(new ModernSheet.Option("✉", Lang.tr("Invite via SMS", "SMS से इनवाइट भेजें"),
                digits.isEmpty() ? Lang.tr("Opens your SMS app", "SMS ऐप खोलें") : Lang.tr("Text " + rawPhone, rawPhone + " को SMS करें"),
                "SMS", Color.parseColor("#38BDF8"), false, () -> sendSmsInvite(digits, buildAppInviteMessage(contactName, hasOnion))));
        opts.add(new ModernSheet.Option("📤", Lang.tr("Share via Any App", "किसी भी ऐप से शेयर करें"),
                Lang.tr("Telegram, Email, Signal or Copy link", "Telegram, Email या कॉपी करें"),
                "", Color.parseColor("#8B5CF6"), false, () -> shareTextGeneric(buildAppInviteMessage(contactName, hasOnion))));
        ModernSheet.showOptions(this, this.theme,
                Lang.tr("Invite " + who, who + " को इनवाइट करें"),
                Lang.tr("Sends latest GitHub release link + quick setup guide.", "लेटेस्ट GitHub रिलीज़ लिंक और आसान सेटअप गाइड भेजेगा।"),
                opts);
    }

    private String normalizePhoneDigits(String raw) {
        if (raw == null) {
            return "";
        }
        String d = raw.replaceAll("[^0-9]", "");
        if (d.length() == 10) {
            return "91" + d;
        }
        return d;
    }

    private void sendWhatsAppInvite(String digits, String text) {
        try {
            if (!digits.isEmpty()) {
                Uri uri = Uri.parse("https://wa.me/" + digits + "?text=" + URLEncoder.encode(text, "UTF-8"));
                startActivity(new Intent(Intent.ACTION_VIEW, uri));
                return;
            }
            Intent wa = new Intent(Intent.ACTION_SEND);
            wa.setType("text/plain");
            wa.setPackage("com.whatsapp");
            wa.putExtra(Intent.EXTRA_TEXT, text);
            startActivity(wa);
        } catch (Exception e) {
            shareTextGeneric(text);
        }
    }

    private void sendSmsInvite(String digits, String text) {
        try {
            Intent sms = new Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + digits));
            sms.putExtra("sms_body", text);
            startActivity(sms);
        } catch (Exception e) {
            shareTextGeneric(text);
        }
    }

    private void shareTextGeneric(String text) {
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("text/plain");
        send.putExtra(Intent.EXTRA_TEXT, text);
        startActivity(Intent.createChooser(send, Lang.tr("Invite to DoomChat", "DoomChat पर इनवाइट करें")));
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
        if (this.app.router.isSosActive()) {
            showActiveSosSheet();
            return;
        }
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(1);

        int tpCount = this.app.prefs.getTrustedSosPeers().size();
        int phCount = this.app.prefs.getTrustedSosPhones().size();
        boolean gpsPref = this.app.prefs.isSosShareLocationEnabled();
        boolean hasLocPerm = checkSelfPermission("android.permission.ACCESS_FINE_LOCATION") == 0
                || checkSelfPermission("android.permission.ACCESS_COARSE_LOCATION") == 0;
        String helpNum = this.app.prefs.getSosEmergencyNumber();

        TextView summary = new TextView(this);
        summary.setText(Lang.tr(
                "Step 1 of 2 — Review Alert Details:\n"
                        + "• Nearby Mesh: 15+ phones (TTL 10 • BLE + LAN + Tor)\n"
                        + "• Trusted DoomChat Peers: " + tpCount + " (priority direct + online Tor)\n"
                        + "• Trusted SMS Numbers: " + phCount + " (quick SMS after send)\n"
                        + "• Live GPS Location: " + (gpsPref ? (hasLocPerm ? "ON (auto-tracks up to 15 min)" : "Permission needed") : "OFF") + "\n"
                        + "• Helpline Dialer Ready: " + helpNum + " & 1091",
                "चरण 1/2 — अलर्ट विवरण जाँचें:\n"
                        + "• नज़दीकी मेश: 15+ फोन (TTL 10 • BLE + LAN + Tor)\n"
                        + "• ट्रस्टेड DoomChat पीयर्स: " + tpCount + " (सीधा + ऑनलाइन Tor अलर्ट)\n"
                        + "• ट्रस्टेड SMS नंबर: " + phCount + " (भेजने के बाद वन-टैप SMS)\n"
                        + "• लाइव GPS लोकेशन: " + (gpsPref ? (hasLocPerm ? "चालू (15 मिनट तक ट्रैक)" : "परमिशन ज़रूरी है") : "बंद") + "\n"
                        + "• हेल्पलाइन डायलर: " + helpNum + " और 1091"));
        summary.setTextColor(this.theme.textSecondary);
        summary.setTextSize(12.5f);
        summary.setLineSpacing(0.0f, 1.32f);
        summary.setPadding(UiUtils.dp(this, 12.0f), UiUtils.dp(this, 10.0f), UiUtils.dp(this, 12.0f), UiUtils.dp(this, 10.0f));
        summary.setBackground(UiUtils.roundRect(this.theme.card, 12.0f, this));
        body.addView(summary);
        addSpacer(body, 10);

        final EditText noteField = makeThemedField(Lang.tr("Optional message (e.g. Need help near Gate 2)", "वैकल्पिक संदेश (जैसे गेट 2 पर मदद चाहिए)"), null);
        body.addView(noteField);
        addSpacer(body, 8);

        Button manageBtn = styledButton(
                Lang.tr("Manage Trusted SOS Circle (" + (tpCount + phCount) + ")", "ट्रस्टेड SOS सर्कल सेट करें (" + (tpCount + phCount) + ")"),
                this.theme.card, this.theme.textPrimary);
        manageBtn.setOnClickListener(v -> showSosCircleSettingsSheet());
        body.addView(manageBtn);

        ModernSheet.showCustomSheet(this, this.theme,
                Lang.tr("🆘 Emergency SOS (Step 1/2)", "🆘 आपातकालीन SOS (चरण 1/2)"),
                body,
                Lang.tr("REVIEW & CONFIRM  →", "कन्फ़र्म करने के लिए आगे बढ़ें  →"),
                this.theme.sos, -1,
                () -> showSosConfirmSheet(noteField.getText().toString()));
    }

    private void showSosConfirmSheet(final String noteText) {
        int tpCount = this.app.prefs.getTrustedSosPeers().size();
        boolean gpsOn = this.app.prefs.isSosShareLocationEnabled();
        String msgPreview = (noteText == null || noteText.trim().isEmpty())
                ? Lang.tr("EMERGENCY SOS! Need help right now.", "आपातकालीन SOS! अभी मदद चाहिए।")
                : noteText.trim();

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(1);
        TextView warn = new TextView(this);
        warn.setText(Lang.tr(
                "Please confirm this is a real emergency.\n\n"
                        + "Message: \"" + msgPreview + "\"\n"
                        + "Will immediately alert:\n"
                        + "• 15+ nearby DoomChat phones (loud alarm, bypasses locks & blocks)\n"
                        + "• " + tpCount + " trusted DoomChat peer(s) (direct + Tor online)"
                        + (gpsOn ? "\n• Live GPS coordinates & tracking updates (15 min)" : ""),
                "कृपया पुष्टि करें कि यह वास्तविक आपात स्थिति है।\n\n"
                        + "संदेश: \"" + msgPreview + "\"\n"
                        + "तुरंत अलर्ट भेजा जाएगा:\n"
                        + "• 15+ नज़दीकी DoomChat फोन (अलार्म के साथ, लॉक/ब्लॉक पार)\n"
                        + "• " + tpCount + " ट्रस्टेड DoomChat पीयर्स (डायरेक्ट + Tor ऑनलाइन)"
                        + (gpsOn ? "\n• लाइव GPS लोकेशन और ट्रैकिंग अपडेट्स (15 मिनट)" : "")));
        warn.setTextColor(this.theme.textPrimary);
        warn.setTextSize(13.5f);
        warn.setLineSpacing(0.0f, 1.35f);
        warn.setPadding(UiUtils.dp(this, 14.0f), UiUtils.dp(this, 12.0f), UiUtils.dp(this, 14.0f), UiUtils.dp(this, 12.0f));
        warn.setBackground(UiUtils.roundRectStroke(adjustAlpha(this.theme.sos, 0.14f), this.theme.sos, 1.5f, 12.0f, this));
        body.addView(warn);

        ModernSheet.showCustomSheet(this, this.theme,
                Lang.tr("⚠ Confirm Emergency SOS?", "⚠ SOS भेजने की पुष्टि करें?"),
                body,
                Lang.tr("CONFIRM & SEND SOS", "पुष्टि करें और SOS भेजें"),
                this.theme.sos, -1,
                () -> {
                    this.app.router.sendSos(noteText);
                    Toast.makeText(this, Lang.tr("Emergency SOS sent! Live tracking active.", "SOS भेजा गया! लाइव ट्रैकिंग चालू है।"), 1).show();
                    showActiveSosSheet();
                });
    }

    private void showActiveSosSheet() {
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(1);
        final android.app.Dialog[] ref = new android.app.Dialog[1];

        int reach = this.app.router.getActiveSosReachCount();
        int trustedSent = this.app.router.getActiveSosTrustedSentCount();
        String coords = this.app.router.getActiveSosCoords();
        String helpNum = this.app.prefs.getSosEmergencyNumber();
        List<PrefsManager.TrustedSosPhone> phones = this.app.prefs.getTrustedSosPhones();

        TextView statusCard = new TextView(this);
        statusCard.setText(Lang.tr(
                "SOS Broadcast Active\n"
                        + "• Nearby mesh reach (ACKs): " + reach + " / 15+ peers\n"
                        + "• Trusted DoomChat peers alerted: " + trustedSent + "\n"
                        + "• Live GPS: " + (coords.isEmpty() ? "Waiting for GPS / disabled" : coords) + "\n"
                        + "• Live tracking auto-updates trusted peers for 15 min",
                "SOS अलर्ट सक्रिय है\n"
                        + "• नज़दीकी मेश रीच (ACKs): " + reach + " / 15+ फोन\n"
                        + "• ट्रस्टेड DoomChat पीयर्स को भेजा गया: " + trustedSent + "\n"
                        + "• लाइव GPS: " + (coords.isEmpty() ? "GPS की प्रतीक्षा / बंद" : coords) + "\n"
                        + "• लाइव ट्रैकिंग 15 मिनट तक ट्रस्टेड पीयर्स को अपडेट भेजती है"));
        statusCard.setTextColor(this.theme.textPrimary);
        statusCard.setTextSize(13.0f);
        statusCard.setLineSpacing(0.0f, 1.35f);
        statusCard.setPadding(UiUtils.dp(this, 14.0f), UiUtils.dp(this, 12.0f), UiUtils.dp(this, 14.0f), UiUtils.dp(this, 12.0f));
        statusCard.setBackground(UiUtils.roundRectStroke(adjustAlpha(this.theme.sos, 0.14f), this.theme.sos, 1.5f, 12.0f, this));
        body.addView(statusCard);
        addSpacer(body, 10);

        Button callMainBtn = styledButton(
                Lang.tr("🚓 Call " + helpNum + " (Police / Emergency)", "🚓 कॉल करें " + helpNum + " (पुलिस / इमरजेंसी)"),
                this.theme.sos, -1);
        callMainBtn.setOnClickListener(v -> dialEmergencyNumber(helpNum));
        body.addView(callMainBtn);
        addSpacer(body, 8);

        if (!"1091".equals(helpNum)) {
            Button callWomenBtn = styledButton(
                    Lang.tr("👩 Call 1091 (Women's Helpline)", "👩 कॉल करें 1091 (महिला हेल्पलाइन)"),
                    Color.parseColor("#EC4899"), -1);
            callWomenBtn.setOnClickListener(v -> dialEmergencyNumber("1091"));
            body.addView(callWomenBtn);
            addSpacer(body, 8);
        }

        Button smsBtn = styledButton(
                Lang.tr("💬 SMS Trusted Circle (" + phones.size() + ") with GPS", "💬 ट्रस्टेड सर्कल को SMS (" + phones.size() + ") + GPS"),
                Color.parseColor("#0D9488"), -1);
        smsBtn.setOnClickListener(v -> launchTrustedSosSms(phones));
        body.addView(smsBtn);
        addSpacer(body, 8);

        Button shareBtn = styledButton(
                Lang.tr("📤 Share SOS + Location Link", "📤 SOS + लोकेशन लिंक शेयर करें"),
                Color.parseColor("#2563EB"), -1);
        shareBtn.setOnClickListener(v -> {
            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType("text/plain");
            send.putExtra(Intent.EXTRA_TEXT, this.app.router.getActiveSosShareText());
            try {
                startActivity(Intent.createChooser(send, Lang.tr("Share SOS Alert", "SOS अलर्ट शेयर करें")));
            } catch (Exception ignored) {
            }
        });
        body.addView(shareBtn);
        addSpacer(body, 8);

        Button openNearbyBtn = styledButton(
                Lang.tr("Open Nearby Broadcast Chat", "आस-पास ब्रॉडकास्ट चैट खोलें"),
                this.theme.card, this.theme.textPrimary);
        openNearbyBtn.setOnClickListener(v -> {
            if (ref[0] != null) ref[0].dismiss();
            m172lambda$buildChatsTab$8$comjarvismeshchatuiMainActivity("nearby", Lang.tr("Nearby Broadcast", "आस-पास ब्रॉडकास्ट"));
        });
        body.addView(openNearbyBtn);
        addSpacer(body, 8);

        Button stopBtn = styledButton(
                Lang.tr("✅ I'm Safe — Stop SOS & Tracking", "✅ मैं सुरक्षित हूँ — SOS बंद करें"),
                this.theme.online, -1);
        stopBtn.setOnClickListener(v -> {
            this.app.router.stopActiveSos();
            Toast.makeText(this, Lang.tr("SOS ended. Safe message sent to trusted peers.", "SOS बंद हो गया। सुरक्षित होने का संदेश भेजा गया।"), 1).show();
            if (ref[0] != null) ref[0].dismiss();
        });
        body.addView(stopBtn);
        addSpacer(body, 8);

        TextView note = new TextView(this);
        note.setText(Lang.tr(
                "Note: Helpline opens your phone dialer & SMS opens pre-filled Messages — no silent background call or restricted SMS permissions.",
                "नोट: हेल्पलाइन सीधे फ़ोन डायलर और SMS पहले से भरे मैसेज ऐप को खोलता है (बिना छिपी कॉल या प्रतिबंधित SMS परमिशन के)।"));
        note.setTextColor(this.theme.textSecondary);
        note.setTextSize(11.0f);
        note.setLineSpacing(0.0f, 1.25f);
        body.addView(note);

        ref[0] = showSettingsSheet(Lang.tr("🆘 Active Emergency SOS", "🆘 सक्रिय आपातकालीन SOS"), body);
    }

    private void dialEmergencyNumber(String num) {
        try {
            Intent dial = new Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + num));
            startActivity(dial);
        } catch (Exception e) {
            Toast.makeText(this, "Cannot open dialer for " + num, 0).show();
        }
    }

    private void launchTrustedSosSms(List<PrefsManager.TrustedSosPhone> phones) {
        String text = this.app.router.getActiveSosShareText();
        if (phones == null || phones.isEmpty()) {
            Intent sms = new Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:"));
            sms.putExtra("sms_body", text);
            try {
                startActivity(sms);
            } catch (Exception e) {
                Toast.makeText(this, Lang.tr("No SMS app found", "SMS ऐप नहीं मिला"), 0).show();
            }
            return;
        }
        StringBuilder nums = new StringBuilder();
        for (int i = 0; i < phones.size(); i++) {
            if (i > 0) nums.append(";");
            nums.append(phones.get(i).phone);
        }
        try {
            Intent sms = new Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + nums.toString()));
            sms.putExtra("sms_body", text);
            startActivity(sms);
        } catch (Exception e) {
            Toast.makeText(this, Lang.tr("Cannot open SMS app", "SMS ऐप नहीं खुला"), 0).show();
        }
    }

    private void showSosCircleSettingsSheet() {
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(1);
        final android.app.Dialog[] ref = new android.app.Dialog[1];

        LinearLayout optCard = makeCard();
        addToggleRow(optCard,
                Lang.tr("Attach & Track Live GPS", "लाइव GPS लोकेशन जोड़ें"),
                Lang.tr("Send live map link during SOS (up to 15 min)", "SOS के दौरान लाइव मैप लिंक भेजें (15 मिनट)"),
                this.app.prefs.isSosShareLocationEnabled(),
                enabled -> {
                    this.app.prefs.setSosShareLocationEnabled(enabled);
                    if (enabled && checkSelfPermission("android.permission.ACCESS_FINE_LOCATION") != 0) {
                        requestPermissions(new String[]{"android.permission.ACCESS_FINE_LOCATION", "android.permission.ACCESS_COARSE_LOCATION"}, REQ_SOS_LOCATION);
                    }
                    if (this.currentTab == TAB_SETTINGS) renderTab(TAB_SETTINGS);
                });
        body.addView(optCard);
        addSpacer(body, 10);

        // Trusted DoomChat Peers
        List<PrefsManager.TrustedSosPeer> peers = this.app.prefs.getTrustedSosPeers();
        TextView pHdr = new TextView(this);
        pHdr.setText(Lang.tr("TRUSTED DOOMCHAT PEERS (" + peers.size() + "/" + PrefsManager.MAX_TRUSTED_SOS_ITEMS + ")",
                "ट्रस्टेड DoomChat पीयर्स (" + peers.size() + "/" + PrefsManager.MAX_TRUSTED_SOS_ITEMS + ")"));
        pHdr.setTextColor(this.theme.textSecondary);
        pHdr.setTextSize(11.5f);
        pHdr.setTypeface(null, 1);
        body.addView(pHdr);
        addSpacer(body, 4);

        LinearLayout pCard = makeCard();
        if (peers.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText(Lang.tr("No trusted peers yet. Add up to 5 friends (recommended: 3) to receive direct online + offline SOS alerts.",
                    "अभी कोई ट्रस्टेड पीयर नहीं जुड़ा है। डायरेक्ट ऑनलाइन + ऑफ़लाइन SOS के लिए 3–5 दोस्त जोड़ें।"));
            empty.setTextColor(this.theme.textSecondary);
            empty.setTextSize(12.0f);
            empty.setPadding(UiUtils.dp(this, 6.0f), UiUtils.dp(this, 6.0f), UiUtils.dp(this, 6.0f), UiUtils.dp(this, 6.0f));
            pCard.addView(empty);
        } else {
            for (PrefsManager.TrustedSosPeer tp : peers) {
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(0);
                row.setGravity(16);
                row.setPadding(UiUtils.dp(this, 6.0f), UiUtils.dp(this, 8.0f), UiUtils.dp(this, 4.0f), UiUtils.dp(this, 8.0f));
                TextView tv = new TextView(this);
                tv.setText("⭐ " + tp.name + "  (" + tp.nodeId + ")");
                tv.setTextColor(this.theme.textPrimary);
                tv.setTextSize(13.5f);
                tv.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1.0f));
                row.addView(tv);
                Button rm = styledButton(Lang.tr("Remove", "हटाएं"), adjustAlpha(this.theme.sos, 0.18f), this.theme.sos);
                rm.setPadding(UiUtils.dp(this, 10.0f), UiUtils.dp(this, 4.0f), UiUtils.dp(this, 10.0f), UiUtils.dp(this, 4.0f));
                rm.setOnClickListener(v -> {
                    this.app.prefs.removeTrustedSosPeer(tp.nodeId);
                    if (ref[0] != null) ref[0].dismiss();
                    if (this.currentTab == TAB_SETTINGS) renderTab(TAB_SETTINGS);
                    showSosCircleSettingsSheet();
                });
                row.addView(rm);
                pCard.addView(row);
            }
        }
        body.addView(pCard);
        addSpacer(body, 6);
        Button addPeerBtn = styledButton(Lang.tr("+ Add Trusted DoomChat Peer", "+ ट्रस्टेड DoomChat पीयर जोड़ें"), this.theme.accent, this.theme.accentText);
        addPeerBtn.setOnClickListener(v -> {
            if (ref[0] != null) ref[0].dismiss();
            showPickTrustedSosPeerDialog();
        });
        body.addView(addPeerBtn);
        addSpacer(body, 14);

        // Trusted Phone Numbers (for zero-permission SMS fallback)
        List<PrefsManager.TrustedSosPhone> phones = this.app.prefs.getTrustedSosPhones();
        TextView phHdr = new TextView(this);
        phHdr.setText(Lang.tr("TRUSTED SMS NUMBERS (" + phones.size() + "/" + PrefsManager.MAX_TRUSTED_SOS_ITEMS + ")",
                "ट्रस्टेड SMS नंबर (" + phones.size() + "/" + PrefsManager.MAX_TRUSTED_SOS_ITEMS + ")"));
        phHdr.setTextColor(this.theme.textSecondary);
        phHdr.setTextSize(11.5f);
        phHdr.setTypeface(null, 1);
        body.addView(phHdr);
        addSpacer(body, 4);

        LinearLayout phCard = makeCard();
        if (phones.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText(Lang.tr("No phone numbers added. Pick contacts without granting Contacts permission for instant SOS SMS with GPS link.",
                    "कोई फ़ोन नंबर नहीं जुड़ा है। बिना Contacts परमिशन के सुरक्षित SMS अलर्ट के लिए नंबर जोड़ें।"));
            empty.setTextColor(this.theme.textSecondary);
            empty.setTextSize(12.0f);
            empty.setPadding(UiUtils.dp(this, 6.0f), UiUtils.dp(this, 6.0f), UiUtils.dp(this, 6.0f), UiUtils.dp(this, 6.0f));
            phCard.addView(empty);
        } else {
            for (PrefsManager.TrustedSosPhone tp : phones) {
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(0);
                row.setGravity(16);
                row.setPadding(UiUtils.dp(this, 6.0f), UiUtils.dp(this, 8.0f), UiUtils.dp(this, 4.0f), UiUtils.dp(this, 8.0f));
                TextView tv = new TextView(this);
                tv.setText("📱 " + tp.name + "  •  " + tp.phone);
                tv.setTextColor(this.theme.textPrimary);
                tv.setTextSize(13.0f);
                tv.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1.0f));
                row.addView(tv);
                Button rm = styledButton(Lang.tr("Remove", "हटाएं"), adjustAlpha(this.theme.sos, 0.18f), this.theme.sos);
                rm.setPadding(UiUtils.dp(this, 10.0f), UiUtils.dp(this, 4.0f), UiUtils.dp(this, 10.0f), UiUtils.dp(this, 4.0f));
                rm.setOnClickListener(v -> {
                    this.app.prefs.removeTrustedSosPhone(tp.phone);
                    if (ref[0] != null) ref[0].dismiss();
                    if (this.currentTab == TAB_SETTINGS) renderTab(TAB_SETTINGS);
                    showSosCircleSettingsSheet();
                });
                row.addView(rm);
                phCard.addView(row);
            }
        }
        body.addView(phCard);
        addSpacer(body, 6);
        LinearLayout phBtns = new LinearLayout(this);
        phBtns.setOrientation(0);
        Button pickPhBtn = styledButton(Lang.tr("Pick Contact", "कॉन्टैक्ट चुनें"), this.theme.card, this.theme.textPrimary);
        pickPhBtn.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1.0f));
        pickPhBtn.setOnClickListener(v -> {
            if (ref[0] != null) ref[0].dismiss();
            try {
                startActivityForResult(new Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI), REQ_PICK_SOS_CONTACT);
            } catch (Exception e) {
                showAddSosPhoneDialog(null, null);
            }
        });
        phBtns.addView(pickPhBtn);
        phBtns.addView(new View(this), new LinearLayout.LayoutParams(UiUtils.dp(this, 8.0f), 1));
        Button manPhBtn = styledButton(Lang.tr("+ Add Number", "+ नंबर लिखें"), this.theme.card, this.theme.textPrimary);
        manPhBtn.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1.0f));
        manPhBtn.setOnClickListener(v -> {
            if (ref[0] != null) ref[0].dismiss();
            showAddSosPhoneDialog(null, null);
        });
        phBtns.addView(manPhBtn);
        body.addView(phBtns);
        addSpacer(body, 14);

        String helpNum = this.app.prefs.getSosEmergencyNumber();
        Button helpBtn = styledButton(
                Lang.tr("Emergency Helpline: " + helpNum + " (Tap to change)", "इमरजेंसी हेल्पलाइन: " + helpNum + " (बदलने के लिए दबाएं)"),
                this.theme.card, this.theme.textPrimary);
        helpBtn.setOnClickListener(v -> {
            if (ref[0] != null) ref[0].dismiss();
            showHelplinePickerDialog();
        });
        body.addView(helpBtn);
        addSpacer(body, 10);

        TextView disc = new TextView(this);
        disc.setText(Lang.tr(
                "Safety Note: Third-party apps cannot auto-dispatch directly to police servers without official govt integration. Calling 112/1091 opens your dialer directly, and SMS opens pre-filled Messages with your GPS link (no restricted permissions).",
                "सुरक्षा नोट: कोई भी थर्ड-पार्टी ऐप सरकारी API के बिना सीधे पुलिस सर्वर पर ऑटो-अलर्ट नहीं भेज सकता। 112/1091 बटन आपका डायलर खोलता है और SMS पहले से भरा मैसेज ऐप (बिना प्रतिबंधित परमिशन के)।"));
        disc.setTextColor(this.theme.textSecondary);
        disc.setTextSize(11.0f);
        disc.setLineSpacing(0.0f, 1.25f);
        body.addView(disc);

        ref[0] = showSettingsSheet(Lang.tr("🆘 Emergency SOS Circle", "🆘 आपातकालीन SOS सर्कल"), body);
    }

    private void showPickTrustedSosPeerDialog() {
        List<Peer> peers = this.app.router.getPeersList();
        if (peers.isEmpty()) {
            Toast.makeText(this, Lang.tr("No DoomChat peers found yet — add a peer via Mesh or Tor invite first.", "अभी कोई DoomChat पीयर नहीं मिला — पहले मेश या Tor इनवाइट से जोड़ें।"), 1).show();
            showSosCircleSettingsSheet();
            return;
        }
        String[] labels = new String[peers.size()];
        for (int i = 0; i < peers.size(); i++) {
            Peer p = peers.get(i);
            String nm = (p.nickname == null || p.nickname.isEmpty()) ? p.nodeId : p.nickname;
            String tag = this.app.prefs.isTrustedSosPeer(p.nodeId) ? "  ✓" : "";
            labels[i] = nm + " (" + p.nodeId + ")" + tag;
        }
        new AlertDialog.Builder(this)
                .setTitle(Lang.tr("Select Trusted SOS Peer", "ट्रस्टेड SOS पीयर चुनें"))
                .setItems(labels, (d, idx) -> {
                    Peer sel = peers.get(idx);
                    String nm = (sel.nickname == null || sel.nickname.isEmpty()) ? sel.nodeId : sel.nickname;
                    boolean ok = this.app.prefs.addTrustedSosPeer(sel.nodeId, nm);
                    Toast.makeText(this, ok
                            ? Lang.tr(nm + " added to SOS Circle!", nm + " को SOS सर्कल में जोड़ा गया!")
                            : Lang.tr("Max 5 trusted peers allowed.", "अधिकतम 5 ट्रस्टेड पीयर्स ही जुड़ सकते हैं।"), 0).show();
                    if (this.currentTab == TAB_SETTINGS) renderTab(TAB_SETTINGS);
                    showSosCircleSettingsSheet();
                })
                .setNegativeButton(Lang.tr("Cancel", "रद्द करें"), (d, w) -> showSosCircleSettingsSheet())
                .show();
    }

    private void showAddSosPhoneDialog(String prefillName, String prefillPhone) {
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(1);
        final EditText nameF = makeThemedField(Lang.tr("Name (e.g. Mom, Sister)", "नाम (जैसे माँ, बहन)"), prefillName);
        final EditText phoneF = makeThemedField(Lang.tr("Phone number", "फ़ोन नंबर"), prefillPhone);
        phoneF.setInputType(3); // PHONE
        body.addView(nameF);
        addSpacer(body, 8);
        body.addView(phoneF);
        ModernSheet.showCustomSheet(this, this.theme,
                Lang.tr("Add Trusted SMS Number", "ट्रस्टेड SMS नंबर जोड़ें"),
                body,
                Lang.tr("Save", "सेव करें"),
                this.theme.accent, this.theme.accentText,
                () -> {
                    boolean ok = this.app.prefs.addTrustedSosPhone(nameF.getText().toString(), phoneF.getText().toString());
                    Toast.makeText(this, ok
                            ? Lang.tr("Trusted number saved!", "ट्रस्टेड नंबर सेव हो गया!")
                            : Lang.tr("Enter valid phone number (max 5).", "सही फ़ोन नंबर डालें (अधिकतम 5)।"), 0).show();
                    if (this.currentTab == TAB_SETTINGS) renderTab(TAB_SETTINGS);
                    showSosCircleSettingsSheet();
                });
    }

    private void showHelplinePickerDialog() {
        final String[] opts = {"112 — India Emergency (Police/All-in-One)", "1091 — Women's Helpline", "100 — Police"};
        final String[] vals = {"112", "1091", "100"};
        new AlertDialog.Builder(this)
                .setTitle(Lang.tr("Select Emergency Helpline", "इमरजेंसी हेल्पलाइन चुनें"))
                .setItems(opts, (d, idx) -> {
                    this.app.prefs.setSosEmergencyNumber(vals[idx]);
                    if (this.currentTab == TAB_SETTINGS) renderTab(TAB_SETTINGS);
                    showSosCircleSettingsSheet();
                })
                .setNegativeButton(Lang.tr("Cancel", "रद्द करें"), (d, w) -> showSosCircleSettingsSheet())
                .show();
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
        } else if (i == REQ_PICK_CONTACT && i2 == -1 && intent != null && intent.getData() != null) {
            handlePickedContact(intent.getData());
        } else if (i == REQ_PICK_SOS_CONTACT && i2 == -1 && intent != null && intent.getData() != null) {
            handlePickedSosContact(intent.getData());
        }
    }

    private void handlePickedSosContact(Uri contactUri) {
        String name = null;
        String phone = null;
        try (Cursor c = getContentResolver().query(
                contactUri,
                new String[]{ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER},
                null, null, null)) {
            if (c != null && c.moveToFirst()) {
                name = c.getString(0);
                phone = c.getString(1);
            }
        } catch (Exception ignored) {
        }
        showAddSosPhoneDialog(name, phone);
    }

    private void addListDivider(LinearLayout parent, int leftIndentDp) {
        View d = new View(this);
        d.setBackgroundColor(this.theme.divider);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, 1);
        lp.leftMargin = UiUtils.dp(this, leftIndentDp);
        parent.addView(d, lp);
    }

    private View makeConversationCard(String str, String str2, String str3, String str4, String str5, int i, int i2, String str6, final Runnable runnable) {
        LinearLayout linearLayout = new LinearLayout(this);
        linearLayout.setOrientation(0);
        linearLayout.setGravity(16);
        linearLayout.setPadding(UiUtils.dp(this, 16.0f), UiUtils.dp(this, 11.0f), UiUtils.dp(this, 16.0f), UiUtils.dp(this, 11.0f));
        linearLayout.setBackgroundColor(Color.TRANSPARENT);
        TextView textView = new TextView(this);
        textView.setText(str5);
        textView.setTextColor(-1);
        textView.setTextSize(16.0f);
        textView.setTypeface(null, 1);
        textView.setGravity(17);
        textView.setBackground(UiUtils.circle(i));
        LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(UiUtils.dp(this, 50.0f), UiUtils.dp(this, 50.0f));
        layoutParams.rightMargin = UiUtils.dp(this, 13.0f);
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
        textView2.setTextSize(15.5f);
        textView2.setTypeface(null, 1);
        textView2.setSingleLine(true);
        textView2.setEllipsize(TextUtils.TruncateAt.END);
        textView2.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1.0f));
        linearLayout3.addView(textView2);
        TextView textView3 = new TextView(this);
        textView3.setText(str4);
        textView3.setTextColor(i2 > 0 ? this.theme.accent : this.theme.textSecondary);
        textView3.setTextSize(11.5f);
        linearLayout3.addView(textView3);
        linearLayout2.addView(linearLayout3);
        LinearLayout linearLayout4 = new LinearLayout(this);
        linearLayout4.setOrientation(0);
        linearLayout4.setGravity(16);
        linearLayout4.setPadding(0, UiUtils.dp(this, 3.0f), 0, 0);
        TextView textView4 = new TextView(this);
        textView4.setText(str3);
        textView4.setTextColor(this.theme.textSecondary);
        textView4.setTextSize(13.2f);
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
            textView5.setMinWidth(UiUtils.dp(this, 22.0f));
            textView5.setPadding(UiUtils.dp(this, 6.0f), UiUtils.dp(this, 2.0f), UiUtils.dp(this, 6.0f), UiUtils.dp(this, 2.0f));
            textView5.setBackground(UiUtils.roundRect(this.theme.accent, 12.0f, this));
            LinearLayout.LayoutParams badgeLp = new LinearLayout.LayoutParams(-2, -2);
            badgeLp.leftMargin = UiUtils.dp(this, 8.0f);
            linearLayout4.addView(textView5, badgeLp);
        } else if ("ONLINE".equals(str6)) {
            View dot = new View(this);
            dot.setBackground(UiUtils.circle(this.theme.online));
            LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(UiUtils.dp(this, 9.0f), UiUtils.dp(this, 9.0f));
            dotLp.leftMargin = UiUtils.dp(this, 8.0f);
            linearLayout4.addView(dot, dotLp);
        } else if (str6 != null && !str6.isEmpty() && !"E2EE".equals(str6) && !"OPEN".equals(str6)) {
            TextView textView6 = new TextView(this);
            textView6.setText(str6);
            textView6.setTextColor(this.theme.accent);
            textView6.setTextSize(9.5f);
            textView6.setTypeface(null, 1);
            textView6.setPadding(UiUtils.dp(this, 6.0f), UiUtils.dp(this, 2.0f), UiUtils.dp(this, 6.0f), UiUtils.dp(this, 2.0f));
            textView6.setBackground(UiUtils.roundRect(adjustAlpha(this.theme.accent, 0.14f), 8.0f, this));
            LinearLayout.LayoutParams tagLp = new LinearLayout.LayoutParams(-2, -2);
            tagLp.leftMargin = UiUtils.dp(this, 8.0f);
            linearLayout4.addView(textView6, tagLp);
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
        if (this.app.router.isSosActive()) {
            int reach = this.app.router.getActiveSosReachCount();
            this.statusPill.setText("🆘 SOS Active (" + reach + "/15+) • Tap for controls");
            this.statusPill.setTextColor(this.theme.sos);
            return;
        }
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
