package com.jarvis.meshchat.share;

import android.R;
import android.app.Activity;
import android.content.ClipData;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import com.jarvis.meshchat.MeshApp;
import com.jarvis.meshchat.mesh.MeshRouter;
import com.jarvis.meshchat.mesh.MeshService;
import com.jarvis.meshchat.model.AppTheme;
import com.jarvis.meshchat.model.ChatMessage;
import com.jarvis.meshchat.model.Peer;
import com.jarvis.meshchat.ui.Lang;
import com.jarvis.meshchat.ui.ModernSheet;
import com.jarvis.meshchat.ui.RadarView;
import com.jarvis.meshchat.ui.UiUtils;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;

/* JADX INFO: loaded from: classes.dex */
public class ShareActivity extends Activity implements ShareEngine.ShareListener, MeshRouter.MeshListener {
    private static final int REQ_PICK_FILES = 5001;
    private MeshApp app;
    private LinearLayout body;
    private ShareEngine engine;
    private ProgressBar progBar;
    private TextView progMeta;
    private TextView progTitle;
    private LinearLayout progressCard;
    private TextView receiverStatus;
    private AppTheme theme;
    private final List<ShareEngine.FileItem> selectedFiles = new ArrayList();
    private final List<String> recentLog = new ArrayList();

    @Override // android.app.Activity
    protected void onCreate(Bundle bundle) {
        super.onCreate(bundle);
        this.app = MeshApp.get();
        this.theme = AppTheme.byId(this.app.prefs.getThemeId());
        this.engine = new ShareEngine(this);
        buildUi();
    }

    @Override // android.app.Activity
    protected void onResume() {
        super.onResume();
        this.engine.addListener(this);
        this.app.router.addListener(this);
        this.engine.startServer();
        this.app.router.sendHelloBeacon();
        refreshContent();
    }

    @Override // android.app.Activity
    protected void onPause() {
        this.refreshHandler.removeCallbacksAndMessages(null);
        this.refreshPending = false;
        this.engine.removeListener(this);
        this.app.router.removeListener(this);
        super.onPause();
    }

    @Override // android.app.Activity
    protected void onDestroy() {
        this.engine.stopServer();
        super.onDestroy();
    }

    private void buildUi() {
        LinearLayout linearLayout = new LinearLayout(this);
        linearLayout.setOrientation(1);
        linearLayout.setBackgroundColor(this.theme.bg);
        LinearLayout linearLayout2 = new LinearLayout(this);
        linearLayout2.setOrientation(0);
        linearLayout2.setGravity(16);
        linearLayout2.setBackgroundColor(this.theme.surface);
        linearLayout2.setPadding(UiUtils.dp(this, 8.0f), UiUtils.dp(this, 12.0f), UiUtils.dp(this, 14.0f), UiUtils.dp(this, 12.0f));
        TextView textView = new TextView(this);
        textView.setText("←");
        textView.setTextColor(this.theme.textPrimary);
        textView.setTextSize(22.0f);
        textView.setPadding(UiUtils.dp(this, 10.0f), UiUtils.dp(this, 4.0f), UiUtils.dp(this, 12.0f), UiUtils.dp(this, 4.0f));
        textView.setOnClickListener(new View.OnClickListener() { // from class: com.jarvis.meshchat.share.ShareActivity.3
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                ShareActivity.this.m63lambda$buildUi$0$comjarvismeshchatshareShareActivity(view);
            }
        });
        linearLayout2.addView(textView);
        ImageView brandLogo = new ImageView(this);
        brandLogo.setImageResource(com.jarvis.meshchat.R.drawable.ic_launcher);
        brandLogo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        LinearLayout.LayoutParams logoLp = new LinearLayout.LayoutParams(UiUtils.dp(this, 30.0f), UiUtils.dp(this, 30.0f));
        logoLp.rightMargin = UiUtils.dp(this, 9.0f);
        linearLayout2.addView(brandLogo, logoLp);
        LinearLayout linearLayout3 = new LinearLayout(this);
        linearLayout3.setOrientation(1);
        linearLayout3.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1.0f));
        TextView textView2 = new TextView(this);
        textView2.setText(Lang.tr("DoomChat Share", "DoomChat शेयर"));
        textView2.setTextColor(this.theme.textPrimary);
        textView2.setTextSize(19.0f);
        textView2.setTypeface(null, 1);
        linearLayout3.addView(textView2);
        this.receiverStatus = new TextView(this);
        this.receiverStatus.setTextColor(this.theme.online);
        this.receiverStatus.setTextSize(11.5f);
        linearLayout3.addView(this.receiverStatus);
        linearLayout2.addView(linearLayout3);
        TextView textView3 = new TextView(this);
        textView3.setText(Lang.tr("Refresh", "रिफ्रेश"));
        textView3.setTextColor(this.theme.accent);
        textView3.setTextSize(12.0f);
        textView3.setTypeface(null, 1);
        textView3.setPadding(UiUtils.dp(this, 10.0f), UiUtils.dp(this, 6.0f), UiUtils.dp(this, 10.0f), UiUtils.dp(this, 6.0f));
        textView3.setBackground(UiUtils.roundRect(ModernSheet.alpha(this.theme.accent, 0.14f), 12.0f, this));
        textView3.setOnClickListener(new View.OnClickListener() { // from class: com.jarvis.meshchat.share.ShareActivity.4
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                ShareActivity.this.m64lambda$buildUi$1$comjarvismeshchatshareShareActivity(view);
            }
        });
        linearLayout2.addView(textView3);
        linearLayout.addView(linearLayout2);
        View view = new View(this);
        view.setBackgroundColor(this.theme.divider);
        linearLayout.addView(view, new LinearLayout.LayoutParams(-1, 1));
        ScrollView scrollView = new ScrollView(this);
        this.body = new LinearLayout(this);
        this.body.setOrientation(1);
        this.body.setPadding(UiUtils.dp(this, 14.0f), UiUtils.dp(this, 14.0f), UiUtils.dp(this, 14.0f), UiUtils.dp(this, 24.0f));
        scrollView.addView(this.body);
        linearLayout.addView(scrollView, new LinearLayout.LayoutParams(-1, 0, 1.0f));
        this.progressCard = new LinearLayout(this);
        this.progressCard.setOrientation(1);
        this.progressCard.setPadding(UiUtils.dp(this, 14.0f), UiUtils.dp(this, 14.0f), UiUtils.dp(this, 14.0f), UiUtils.dp(this, 14.0f));
        this.progressCard.setBackground(UiUtils.roundRectStroke(this.theme.card, this.theme.accent, 1.4f, 16.0f, this));
        this.progressCard.setVisibility(8);
        this.progTitle = new TextView(this);
        this.progTitle.setTextColor(this.theme.textPrimary);
        this.progTitle.setTextSize(14.0f);
        this.progTitle.setTypeface(null, 1);
        this.progressCard.addView(this.progTitle);
        this.progBar = new ProgressBar(this, null, R.attr.progressBarStyleHorizontal);
        this.progBar.setMax(1000);
        LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(-1, UiUtils.dp(this, 12.0f));
        layoutParams.topMargin = UiUtils.dp(this, 8.0f);
        layoutParams.bottomMargin = UiUtils.dp(this, 6.0f);
        this.progressCard.addView(this.progBar, layoutParams);
        this.progMeta = new TextView(this);
        this.progMeta.setTextColor(this.theme.textSecondary);
        this.progMeta.setTextSize(12.0f);
        this.progressCard.addView(this.progMeta);
        Button button = new Button(this);
        button.setText(Lang.tr("Cancel Transfer", "ट्रांसफ़र रद्द करें"));
        button.setAllCaps(false);
        button.setTextColor(-1);
        button.setBackground(UiUtils.roundRect(this.theme.sos, 12.0f, this));
        LinearLayout.LayoutParams layoutParams2 = new LinearLayout.LayoutParams(-1, -2);
        layoutParams2.topMargin = UiUtils.dp(this, 8.0f);
        button.setOnClickListener(new View.OnClickListener() { // from class: com.jarvis.meshchat.share.ShareActivity.5
            @Override // android.view.View.OnClickListener
            public final void onClick(View view2) {
                ShareActivity.this.m65lambda$buildUi$2$comjarvismeshchatshareShareActivity(view2);
            }
        });
        this.progressCard.addView(button, layoutParams2);
        setContentView(linearLayout);
        UiUtils.applyEdgeToEdge(this, linearLayout, this.theme.isDark);
    }

    /* JADX INFO: renamed from: lambda$buildUi$0$com-jarvis-meshchat-share-ShareActivity, reason: not valid java name */
    /* synthetic */ void m63lambda$buildUi$0$comjarvismeshchatshareShareActivity(View view) {
        finish();
    }

    /* JADX INFO: renamed from: lambda$buildUi$1$com-jarvis-meshchat-share-ShareActivity, reason: not valid java name */
    /* synthetic */ void m64lambda$buildUi$1$comjarvismeshchatshareShareActivity(View view) {
        this.app.router.sendHelloBeacon();
        refreshContent();
    }

    /* JADX INFO: renamed from: lambda$buildUi$2$com-jarvis-meshchat-share-ShareActivity, reason: not valid java name */
    /* synthetic */ void m65lambda$buildUi$2$comjarvismeshchatshareShareActivity(View view) {
        this.engine.cancelActive();
    }

    private void refreshContent() {
        String strTr;
        List<ShareEngine.FileItem> list;
        String localIpAddress = ShareEngine.getLocalIpAddress();
        this.receiverStatus.setText("● " + Lang.tr("Ready to receive • IP: ", "प्राप्त करने के लिए तैयार • IP: ") + localIpAddress);
        if (this.progressCard.getParent() != null) {
            ((ViewGroup) this.progressCard.getParent()).removeView(this.progressCard);
        }
        this.body.removeAllViews();
        LinearLayout linearLayout = new LinearLayout(this);
        linearLayout.setOrientation(0);
        linearLayout.addView(makeHeroTile("📤", Lang.tr("SEND", "भेजें"), Lang.tr("Videos, APKs, ZIPs,\nany large size", "वीडियो, APK, ZIP,\nकोई भी बड़ी फ़ाइल"), Color.parseColor("#0284C7"), new Runnable() { // from class: com.jarvis.meshchat.share.ShareActivity.8
            @Override // java.lang.Runnable
            public final void run() {
                ShareActivity.this.m72lambda$refreshContent$3$comjarvismeshchatshareShareActivity();
            }
        }));
        linearLayout.addView(new View(this), new LinearLayout.LayoutParams(UiUtils.dp(this, 10.0f), 1));
        linearLayout.addView(makeHeroTile("📥", Lang.tr("RECEIVE", "प्राप्त करें"), Lang.tr("Listening on\n", "सुन रहा है\n") + localIpAddress, Color.parseColor("#10B981"), new Runnable() { // from class: com.jarvis.meshchat.share.ShareActivity.10
            @Override // java.lang.Runnable
            public final void run() {
                ShareActivity.this.m73lambda$refreshContent$4$comjarvismeshchatshareShareActivity();
            }
        }));
        this.body.addView(linearLayout);
        spacer(12);
        LinearLayout linearLayout2 = new LinearLayout(this);
        linearLayout2.setOrientation(0);
        linearLayout2.addView(makeCatChip("🎬 " + Lang.tr("Video", "वीडियो"), new Runnable() { // from class: com.jarvis.meshchat.share.ShareActivity.11
            @Override // java.lang.Runnable
            public final void run() {
                ShareActivity.this.m74lambda$refreshContent$5$comjarvismeshchatshareShareActivity();
            }
        }));
        linearLayout2.addView(makeCatChip("📷 " + Lang.tr("Photos", "फोटो"), new Runnable() { // from class: com.jarvis.meshchat.share.ShareActivity.12
            @Override // java.lang.Runnable
            public final void run() {
                ShareActivity.this.m75lambda$refreshContent$6$comjarvismeshchatshareShareActivity();
            }
        }));
        linearLayout2.addView(makeCatChip("🎵 " + Lang.tr("Audio", "ऑडियो"), new Runnable() { // from class: com.jarvis.meshchat.share.ShareActivity.13
            @Override // java.lang.Runnable
            public final void run() {
                ShareActivity.this.m76lambda$refreshContent$7$comjarvismeshchatshareShareActivity();
            }
        }));
        linearLayout2.addView(makeCatChip("📁 " + Lang.tr("Files", "फ़ाइलें"), new Runnable() { // from class: com.jarvis.meshchat.share.ShareActivity.14
            @Override // java.lang.Runnable
            public final void run() {
                ShareActivity.this.m77lambda$refreshContent$8$comjarvismeshchatshareShareActivity();
            }
        }));
        this.body.addView(linearLayout2);
        spacer(12);
        this.body.addView(this.progressCard);
        if (this.progressCard.getVisibility() == 0) {
            spacer(12);
        }
        int i = -2;
        float f = 12.0f;
        if (!this.selectedFiles.isEmpty()) {
            Iterator<ShareEngine.FileItem> it = this.selectedFiles.iterator();
            long j = 0;
            while (it.hasNext()) {
                j += it.next().size;
            }
            LinearLayout linearLayoutMakeCard = makeCard();
            TextView textView = new TextView(this);
            textView.setText(Lang.tr("Selected Files (", "चुनी गई फ़ाइलें (") + this.selectedFiles.size() + ") • " + UiUtils.formatBytes(j));
            textView.setTextColor(this.theme.textPrimary);
            textView.setTextSize(14.0f);
            textView.setTypeface(null, 1);
            linearLayoutMakeCard.addView(textView);
            int i2 = 0;
            while (true) {
                int iMin = Math.min(4, this.selectedFiles.size());
                list = this.selectedFiles;
                if (i2 >= iMin) {
                    break;
                }
                ShareEngine.FileItem fileItem = list.get(i2);
                TextView textView2 = new TextView(this);
                textView2.setText("• " + fileItem.name + "  (" + UiUtils.formatBytes(fileItem.size) + ")");
                textView2.setTextColor(this.theme.textSecondary);
                textView2.setTextSize(12.0f);
                linearLayoutMakeCard.addView(textView2);
                i2++;
            }
            if (list.size() > 4) {
                TextView textView3 = new TextView(this);
                textView3.setText("+" + (this.selectedFiles.size() - 4) + " more...");
                textView3.setTextColor(this.theme.accent);
                textView3.setTextSize(12.0f);
                linearLayoutMakeCard.addView(textView3);
            }
            LinearLayout linearLayout3 = new LinearLayout(this);
            linearLayout3.setOrientation(0);
            LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(-1, -2);
            layoutParams.topMargin = UiUtils.dp(this, 10.0f);
            Button button = new Button(this);
            button.setText(Lang.tr("Clear", "हटाएं"));
            button.setAllCaps(false);
            button.setTextColor(this.theme.textSecondary);
            button.setBackground(UiUtils.roundRectStroke(this.theme.surface, this.theme.divider, 1.0f, 12.0f, this));
            button.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1.0f));
            button.setOnClickListener(new View.OnClickListener() { // from class: com.jarvis.meshchat.share.ShareActivity.15
                @Override // android.view.View.OnClickListener
                public final void onClick(View view) {
                    ShareActivity.this.m78lambda$refreshContent$9$comjarvismeshchatshareShareActivity(view);
                }
            });
            linearLayout3.addView(button);
            linearLayout3.addView(new View(this), new LinearLayout.LayoutParams(UiUtils.dp(this, 8.0f), 1));
            Button button2 = new Button(this);
            button2.setText(Lang.tr("Send by IP", "IP से भेजें"));
            button2.setAllCaps(false);
            button2.setTextColor(this.theme.accentText);
            button2.setTypeface(null, 1);
            button2.setBackground(UiUtils.roundRect(this.theme.accent, 12.0f, this));
            button2.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1.3f));
            button2.setOnClickListener(new View.OnClickListener() { // from class: com.jarvis.meshchat.share.ShareActivity.16
                @Override // android.view.View.OnClickListener
                public final void onClick(View view) {
                    ShareActivity.this.m68lambda$refreshContent$10$comjarvismeshchatshareShareActivity(view);
                }
            });
            linearLayout3.addView(button2);
            linearLayoutMakeCard.addView(linearLayout3, layoutParams);
            this.body.addView(linearLayoutMakeCard);
            spacer(12);
        }
        List<Peer> peersList = this.app.router.getPeersList();
        ArrayList<Peer> arrayList = new ArrayList();
        for (Peer peer : peersList) {
            String lanIpForPeer = this.app.router.getLanIpForPeer(peer.nodeId);
            if (lanIpForPeer != null && !lanIpForPeer.isEmpty()) {
                arrayList.add(peer);
            }
        }
        LinearLayout linearLayout4 = new LinearLayout(this);
        linearLayout4.setOrientation(1);
        int i3 = 17;
        linearLayout4.setGravity(17);
        linearLayout4.setPadding(UiUtils.dp(this, 14.0f), UiUtils.dp(this, 14.0f), UiUtils.dp(this, 14.0f), UiUtils.dp(this, 16.0f));
        linearLayout4.setBackground(UiUtils.roundRectStroke(this.theme.card, ModernSheet.alpha(this.theme.online, 0.4f), 1.2f, 18.0f, this));
        TextView textView4 = new TextView(this);
        if (arrayList.isEmpty()) {
            strTr = Lang.tr("📡 Scanning Nearby Receivers...", "📡 आस-पास के फ़ोन खोजे जा रहे हैं...");
        } else {
            strTr = "🟢 " + arrayList.size() + " " + Lang.tr("Ready Receiver(s) Nearby", "फ़ोन प्राप्त करने के लिए तैयार");
        }
        textView4.setText(strTr);
        textView4.setTextColor(this.theme.textPrimary);
        float f2 = 15.0f;
        textView4.setTextSize(15.0f);
        textView4.setTypeface(null, 1);
        linearLayout4.addView(textView4);
        RadarView radarView = new RadarView(this, this.theme);
        radarView.setPeers(arrayList);
        radarView.setOnPeerTapListener(new RadarView.OnPeerTapListener() { // from class: com.jarvis.meshchat.share.ShareActivity.17
            @Override // com.jarvis.meshchat.ui.RadarView.OnPeerTapListener
            public final void onPeerTap(Peer peer2) {
                ShareActivity.this.m69lambda$refreshContent$11$comjarvismeshchatshareShareActivity(peer2);
            }
        });
        LinearLayout.LayoutParams layoutParams2 = new LinearLayout.LayoutParams(UiUtils.dp(this, 210.0f), UiUtils.dp(this, 210.0f));
        layoutParams2.topMargin = UiUtils.dp(this, 6.0f);
        layoutParams2.bottomMargin = UiUtils.dp(this, 6.0f);
        linearLayout4.addView(radarView, layoutParams2);
        TextView textView5 = new TextView(this);
        textView5.setText(Lang.tr("Tap any radar dot to send files • Hotspot / Wi-Fi Direct", "फ़ाइल भेजने के लिए किसी भी रडार डॉट पर टैप करें"));
        textView5.setTextColor(this.theme.textSecondary);
        textView5.setTextSize(11.5f);
        textView5.setGravity(17);
        textView5.setPadding(0, 0, 0, UiUtils.dp(this, 10.0f));
        linearLayout4.addView(textView5);
        TextView textView6 = new TextView(this);
        textView6.setText(Lang.tr("Scan Nearby Phones", "आस-पास के फ़ोन स्कैन करें"));
        textView6.setTextColor(this.theme.accentText);
        textView6.setTypeface(null, 1);
        textView6.setTextSize(13.0f);
        textView6.setGravity(17);
        textView6.setPadding(UiUtils.dp(this, 20.0f), UiUtils.dp(this, 9.0f), UiUtils.dp(this, 20.0f), UiUtils.dp(this, 9.0f));
        textView6.setBackground(UiUtils.roundRect(this.theme.accent, 20.0f, this));
        textView6.setOnClickListener(new View.OnClickListener() { // from class: com.jarvis.meshchat.share.ShareActivity.18
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                ShareActivity.this.m70lambda$refreshContent$12$comjarvismeshchatshareShareActivity(view);
            }
        });
        linearLayout4.addView(textView6, new LinearLayout.LayoutParams(-1, -2));
        this.body.addView(linearLayout4);
        spacer(14);
        addSection(Lang.tr("NEARBY HOTSPOT PHONES (TAP TO SEND)", "पास के हॉटस्पॉट फोन (भेजने के लिए टैप करें)"));
        int i4 = 0;
        for (final Peer peer2 : arrayList) {
            final String lanIpForPeer2 = this.app.router.getLanIpForPeer(peer2.nodeId);
            if (lanIpForPeer2 == null || lanIpForPeer2.isEmpty()) {
                i3 = 17;
                i = -2;
                f = 12.0f;
                f2 = 15.0f;
            } else {
                i4++;
                LinearLayout linearLayoutMakeCard2 = makeCard();
                linearLayoutMakeCard2.setOrientation(0);
                linearLayoutMakeCard2.setGravity(16);
                TextView textView7 = new TextView(this);
                textView7.setText(UiUtils.initials(peer2.nickname));
                textView7.setTextColor(-1);
                textView7.setTypeface(null, 1);
                textView7.setGravity(i3);
                textView7.setBackground(UiUtils.circle(UiUtils.avatarColor(peer2.nodeId)));
                LinearLayout.LayoutParams layoutParams3 = new LinearLayout.LayoutParams(UiUtils.dp(this, 42.0f), UiUtils.dp(this, 42.0f));
                layoutParams3.rightMargin = UiUtils.dp(this, f);
                linearLayoutMakeCard2.addView(textView7, layoutParams3);
                LinearLayout linearLayout5 = new LinearLayout(this);
                linearLayout5.setOrientation(1);
                linearLayout5.setLayoutParams(new LinearLayout.LayoutParams(0, i, 1.0f));
                TextView textView8 = new TextView(this);
                textView8.setText(peer2.nickname);
                textView8.setTextColor(this.theme.textPrimary);
                textView8.setTextSize(f2);
                textView8.setTypeface(null, 1);
                TextView textView9 = new TextView(this);
                textView9.setText("IP: " + lanIpForPeer2 + " • " + Lang.tr("High-Speed Direct", "हाई-स्पीड डायरेक्ट"));
                textView9.setTextColor(this.theme.online);
                textView9.setTextSize(11.5f);
                linearLayout5.addView(textView8);
                linearLayout5.addView(textView9);
                linearLayoutMakeCard2.addView(linearLayout5);
                TextView textView10 = new TextView(this);
                textView10.setText(Lang.tr("SEND", "भेजें"));
                textView10.setTextColor(this.theme.accentText);
                textView10.setTextSize(11.0f);
                textView10.setTypeface(null, 1);
                textView10.setPadding(UiUtils.dp(this, f), UiUtils.dp(this, 6.0f), UiUtils.dp(this, f), UiUtils.dp(this, 6.0f));
                textView10.setBackground(UiUtils.roundRect(this.theme.accent, 14.0f, this));
                linearLayoutMakeCard2.addView(textView10);
                linearLayoutMakeCard2.setOnClickListener(new View.OnClickListener() { // from class: com.jarvis.meshchat.share.ShareActivity.9
                    @Override // android.view.View.OnClickListener
                    public final void onClick(View view) {
                        ShareActivity.this.m71lambda$refreshContent$13$comjarvismeshchatshareShareActivity(peer2, lanIpForPeer2, view);
                    }
                });
                this.body.addView(linearLayoutMakeCard2);
                spacer(8);
                i3 = 17;
                i = -2;
                f = 12.0f;
                f2 = 15.0f;
            }
        }
        if (i4 == 0) {
            TextView textView11 = new TextView(this);
            textView11.setText(Lang.tr("Connect both phones to the same offline Hotspot or Wi-Fi router for high-speed large file transfer (zero internet needed!).\n\nAll received files save straight to Downloads/DoomChat/.", "बड़ी फ़ाइल तेज़ी से भेजने के लिए दोनों फोन एक ही ऑफ़लाइन हॉटस्पॉट या वाई-फाई से जोड़ें (इंटरनेट की ज़रूरत नहीं)।\n\nसभी प्राप्त फ़ाइलें Downloads/DoomChat/ में सेव होंगी।"));
            textView11.setTextColor(this.theme.textSecondary);
            textView11.setTextSize(12.8f);
            textView11.setGravity(17);
            textView11.setLineSpacing(0.0f, 1.3f);
            textView11.setPadding(UiUtils.dp(this, 16.0f), UiUtils.dp(this, 22.0f), UiUtils.dp(this, 16.0f), UiUtils.dp(this, 22.0f));
            textView11.setBackground(UiUtils.roundRectStroke(this.theme.card, this.theme.divider, 1.0f, 14.0f, this));
            this.body.addView(textView11);
        }
        if (!this.recentLog.isEmpty()) {
            spacer(14);
            addSection(Lang.tr("RECENT TRANSFERS", "हाल के ट्रांसफ़र"));
            LinearLayout linearLayoutMakeCard3 = makeCard();
            for (String str : this.recentLog) {
                TextView textView12 = new TextView(this);
                textView12.setText(str);
                textView12.setTextColor(this.theme.textPrimary);
                textView12.setTextSize(12.5f);
                textView12.setPadding(0, UiUtils.dp(this, 3.0f), 0, UiUtils.dp(this, 3.0f));
                linearLayoutMakeCard3.addView(textView12);
            }
            this.body.addView(linearLayoutMakeCard3);
        }
    }

    /* JADX INFO: renamed from: lambda$refreshContent$3$com-jarvis-meshchat-share-ShareActivity, reason: not valid java name */
    /* synthetic */ void m72lambda$refreshContent$3$comjarvismeshchatshareShareActivity() {
        openFilePicker("*/*");
    }

    /* JADX INFO: renamed from: lambda$refreshContent$4$com-jarvis-meshchat-share-ShareActivity, reason: not valid java name */
    /* synthetic */ void m73lambda$refreshContent$4$comjarvismeshchatshareShareActivity() {
        Toast.makeText(this, Lang.tr("Receiver active! Saved straight to Downloads/DoomChat/", "रिसीवर चालू है! फ़ाइलें सीधे Downloads/DoomChat/ में सेव होंगी"), 1).show();
    }

    /* JADX INFO: renamed from: lambda$refreshContent$5$com-jarvis-meshchat-share-ShareActivity, reason: not valid java name */
    /* synthetic */ void m74lambda$refreshContent$5$comjarvismeshchatshareShareActivity() {
        openFilePicker("video/*");
    }

    /* JADX INFO: renamed from: lambda$refreshContent$6$com-jarvis-meshchat-share-ShareActivity, reason: not valid java name */
    /* synthetic */ void m75lambda$refreshContent$6$comjarvismeshchatshareShareActivity() {
        openFilePicker("image/*");
    }

    /* JADX INFO: renamed from: lambda$refreshContent$7$com-jarvis-meshchat-share-ShareActivity, reason: not valid java name */
    /* synthetic */ void m76lambda$refreshContent$7$comjarvismeshchatshareShareActivity() {
        openFilePicker("audio/*");
    }

    /* JADX INFO: renamed from: lambda$refreshContent$8$com-jarvis-meshchat-share-ShareActivity, reason: not valid java name */
    /* synthetic */ void m77lambda$refreshContent$8$comjarvismeshchatshareShareActivity() {
        openFilePicker("*/*");
    }

    /* JADX INFO: renamed from: lambda$refreshContent$9$com-jarvis-meshchat-share-ShareActivity, reason: not valid java name */
    /* synthetic */ void m78lambda$refreshContent$9$comjarvismeshchatshareShareActivity(View view) {
        this.selectedFiles.clear();
        refreshContent();
    }

    /* JADX INFO: renamed from: lambda$refreshContent$10$com-jarvis-meshchat-share-ShareActivity, reason: not valid java name */
    /* synthetic */ void m68lambda$refreshContent$10$comjarvismeshchatshareShareActivity(View view) {
        showManualIpDialog();
    }

    /* JADX INFO: renamed from: lambda$refreshContent$11$com-jarvis-meshchat-share-ShareActivity, reason: not valid java name */
    /* synthetic */ void m69lambda$refreshContent$11$comjarvismeshchatshareShareActivity(Peer peer) {
        String lanIpForPeer = this.app.router.getLanIpForPeer(peer.nodeId);
        if (lanIpForPeer == null || lanIpForPeer.isEmpty()) {
            return;
        }
        if (this.selectedFiles.isEmpty()) {
            openFilePicker("*/*");
            Toast.makeText(this, Lang.tr("Pick file(s) first, then tap ", "पहले फ़ाइल चुनें, फिर टैप करें ") + peer.nickname, 0).show();
            return;
        }
        this.engine.sendFiles(lanIpForPeer, new ArrayList(this.selectedFiles));
    }

    /* JADX INFO: renamed from: lambda$refreshContent$12$com-jarvis-meshchat-share-ShareActivity, reason: not valid java name */
    /* synthetic */ void m70lambda$refreshContent$12$comjarvismeshchatshareShareActivity(View view) {
        this.app.router.sendHelloBeacon();
        MeshService.refreshTransports(this);
        Toast.makeText(this, Lang.tr("Scanning Hotspot / Wi-Fi LAN...", "हॉटस्पॉट / वाई-फाई स्कैन हो रहा है..."), 0).show();
        refreshContent();
    }

    /* JADX INFO: renamed from: lambda$refreshContent$13$com-jarvis-meshchat-share-ShareActivity, reason: not valid java name */
    /* synthetic */ void m71lambda$refreshContent$13$comjarvismeshchatshareShareActivity(Peer peer, String str, View view) {
        if (this.selectedFiles.isEmpty()) {
            openFilePicker("*/*");
            Toast.makeText(this, Lang.tr("Pick file(s) first, then tap ", "पहले फ़ाइल चुनें, फिर टैप करें ") + peer.nickname, 0).show();
            return;
        }
        this.engine.sendFiles(str, new ArrayList(this.selectedFiles));
    }

    private View makeHeroTile(String str, String str2, String str3, int i, final Runnable runnable) {
        LinearLayout linearLayout = new LinearLayout(this);
        linearLayout.setOrientation(1);
        linearLayout.setGravity(17);
        linearLayout.setPadding(UiUtils.dp(this, 14.0f), UiUtils.dp(this, 20.0f), UiUtils.dp(this, 14.0f), UiUtils.dp(this, 18.0f));
        linearLayout.setBackground(UiUtils.roundRect(i, 20.0f, this));
        linearLayout.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1.0f));
        TextView textView = new TextView(this);
        textView.setText(str);
        textView.setTextSize(32.0f);
        linearLayout.addView(textView);
        TextView textView2 = new TextView(this);
        textView2.setText(str2);
        textView2.setTextColor(-1);
        textView2.setTextSize(17.0f);
        textView2.setTypeface(null, 1);
        textView2.setPadding(0, UiUtils.dp(this, 6.0f), 0, UiUtils.dp(this, 3.0f));
        linearLayout.addView(textView2);
        TextView textView3 = new TextView(this);
        textView3.setText(str3);
        textView3.setTextColor(Color.parseColor("#E2E8F0"));
        textView3.setTextSize(11.5f);
        textView3.setGravity(17);
        linearLayout.addView(textView3);
        linearLayout.setOnClickListener(new View.OnClickListener() { // from class: com.jarvis.meshchat.share.ShareActivity.7
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                runnable.run();
            }
        });
        return linearLayout;
    }

    private View makeCatChip(String str, final Runnable runnable) {
        TextView textView = new TextView(this);
        textView.setText(str);
        textView.setTextColor(this.theme.textPrimary);
        textView.setTextSize(11.5f);
        textView.setTypeface(null, 1);
        textView.setGravity(17);
        textView.setPadding(UiUtils.dp(this, 8.0f), UiUtils.dp(this, 8.0f), UiUtils.dp(this, 8.0f), UiUtils.dp(this, 8.0f));
        textView.setBackground(UiUtils.roundRectStroke(this.theme.card, this.theme.divider, 1.0f, 14.0f, this));
        LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(0, -2, 1.0f);
        layoutParams.rightMargin = UiUtils.dp(this, 6.0f);
        textView.setLayoutParams(layoutParams);
        textView.setOnClickListener(new View.OnClickListener() { // from class: com.jarvis.meshchat.share.ShareActivity.6
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                runnable.run();
            }
        });
        return textView;
    }

    private LinearLayout makeCard() {
        LinearLayout linearLayout = new LinearLayout(this);
        linearLayout.setOrientation(1);
        linearLayout.setPadding(UiUtils.dp(this, 14.0f), UiUtils.dp(this, 12.0f), UiUtils.dp(this, 14.0f), UiUtils.dp(this, 12.0f));
        linearLayout.setBackground(UiUtils.roundRect(this.theme.card, 14.0f, this));
        return linearLayout;
    }

    private void addSection(String str) {
        TextView textView = new TextView(this);
        textView.setText(str);
        textView.setTextColor(this.theme.textSecondary);
        textView.setTextSize(11.5f);
        textView.setTypeface(null, 1);
        textView.setPadding(UiUtils.dp(this, 4.0f), 0, 0, UiUtils.dp(this, 8.0f));
        this.body.addView(textView);
    }

    private void spacer(int i) {
        this.body.addView(new View(this), new LinearLayout.LayoutParams(1, UiUtils.dp(this, i)));
    }

    private void openFilePicker(String str) {
        Intent intent = new Intent("android.intent.action.OPEN_DOCUMENT");
        intent.addCategory("android.intent.category.OPENABLE");
        intent.setType(str);
        intent.putExtra("android.intent.extra.ALLOW_MULTIPLE", true);
        startActivityForResult(intent, REQ_PICK_FILES);
    }

    private void showManualIpDialog() {
        LinearLayout linearLayout = new LinearLayout(this);
        linearLayout.setOrientation(1);
        final EditText editText = new EditText(this);
        editText.setHint(Lang.tr("Receiver IP (e.g. 192.168.43.1)", "रिसीवर का IP (जैसे 192.168.43.1)"));
        editText.setTextColor(this.theme.textPrimary);
        editText.setHintTextColor(this.theme.textSecondary);
        editText.setBackground(UiUtils.roundRectStroke(this.theme.card, this.theme.divider, 1.0f, 14.0f, this));
        editText.setPadding(UiUtils.dp(this, 14.0f), UiUtils.dp(this, 12.0f), UiUtils.dp(this, 14.0f), UiUtils.dp(this, 12.0f));
        linearLayout.addView(editText);
        ModernSheet.showCustomSheet(this, this.theme, Lang.tr("Send by Direct IP", "सीधे IP से भेजें"), linearLayout, Lang.tr("Start Transfer", "भेजना शुरू करें"), this.theme.accent, this.theme.accentText, new Runnable() { // from class: com.jarvis.meshchat.share.ShareActivity.19
            @Override // java.lang.Runnable
            public final void run() {
                ShareActivity.this.m79xab1bce8a(editText);
            }
        });
    }

    /* JADX INFO: renamed from: lambda$showManualIpDialog$16$com-jarvis-meshchat-share-ShareActivity, reason: not valid java name */
    /* synthetic */ void m79xab1bce8a(EditText editText) {
        String strTrim = editText.getText().toString().trim();
        if (!strTrim.isEmpty()) {
            this.engine.sendFiles(strTrim, new ArrayList(this.selectedFiles));
        }
    }

    @Override // android.app.Activity
    protected void onActivityResult(int i, int i2, Intent intent) {
        super.onActivityResult(i, i2, intent);
        if (i != REQ_PICK_FILES || i2 != -1 || intent == null) {
            return;
        }
        this.selectedFiles.clear();
        ClipData clipData = intent.getClipData();
        if (clipData != null) {
            for (int i3 = 0; i3 < clipData.getItemCount(); i3++) {
                addUriItem(clipData.getItemAt(i3).getUri());
            }
        } else if (intent.getData() != null) {
            addUriItem(intent.getData());
        }
        refreshContent();
    }

    /* JADX WARN: Code duplicated, block: B:31:0x0065 A[Catch: Exception -> 0x0069, TRY_ENTER, TRY_LEAVE, TryCatch #3 {Exception -> 0x0069, blocks: (B:7:0x0026, B:31:0x0065), top: B:45:0x0026 }] */
    private void addUriItem(Uri uri) {
        Uri uri2;
        if (uri == null) {
            return;
        }
        String string = "file_" + System.currentTimeMillis();
        long j = 0;
        try {
            uri2 = uri;
            try {
                Cursor cursorQuery = getContentResolver().query(uri2, null, null, null, null);
                if (cursorQuery != null) {
                    try {
                        if (cursorQuery.moveToFirst()) {
                            int columnIndex = cursorQuery.getColumnIndex("_display_name");
                            int columnIndex2 = cursorQuery.getColumnIndex("_size");
                            if (columnIndex >= 0 && cursorQuery.getString(columnIndex) != null) {
                                string = cursorQuery.getString(columnIndex);
                            }
                            if (columnIndex2 >= 0) {
                                j = cursorQuery.getLong(columnIndex2);
                            }
                        }
                        if (cursorQuery != null) {
                            cursorQuery.close();
                        }
                    } catch (Throwable th) {
                        String str = string;
                        try {
                            if (cursorQuery == null) {
                                throw th;
                            }
                            try {
                                cursorQuery.close();
                                throw th;
                            } catch (Throwable th2) {
                                th.addSuppressed(th2);
                                throw th;
                            }
                        } catch (Exception e) {
                            string = str;
                        }
                    }
                } else if (cursorQuery != null) {
                    cursorQuery.close();
                }
            } catch (Exception e2) {
            }
        } catch (Exception e3) {
            uri2 = uri;
        }
        this.selectedFiles.add(new ShareEngine.FileItem(uri2, string, j));
    }

    @Override // com.jarvis.meshchat.share.ShareEngine.ShareListener
    public void onIncomingRequest(final ShareEngine.IncomingRequest incomingRequest) {
        LinearLayout linearLayout = new LinearLayout(this);
        linearLayout.setOrientation(1);
        TextView textView = new TextView(this);
        textView.setText(incomingRequest.senderName + " (" + incomingRequest.senderIp + ") " + Lang.tr("wants to send ", "भेजना चाहता है ") + incomingRequest.fileNames.size() + " " + Lang.tr("file(s)", "फ़ाइल(ें)") + " • " + UiUtils.formatBytes(incomingRequest.totalBytes) + "\n\n" + android.text.TextUtils.join("\n", incomingRequest.fileNames.subList(0, Math.min(5, incomingRequest.fileNames.size()))));
        textView.setTextColor(this.theme.textPrimary);
        textView.setTextSize(13.5f);
        linearLayout.addView(textView);
        ModernSheet.showCustomSheet(this, this.theme, Lang.tr("📥 Incoming Fast Transfer", "📥 नया फ़ाइल ट्रांसफ़र"), linearLayout, Lang.tr("Accept & Save", "स्वीकार करें"), this.theme.online, -1, new Runnable() { // from class: com.jarvis.meshchat.share.ShareActivity.1
            @Override // java.lang.Runnable
            public final void run() {
                ShareActivity.this.m66x30ba2a4d(incomingRequest);
            }
        }, new Runnable() { // from class: com.jarvis.meshchat.share.ShareActivity.2
            @Override // java.lang.Runnable
            public final void run() {
                ShareActivity.this.m67xbd5a554e(incomingRequest);
            }
        });
    }

    /* JADX INFO: renamed from: lambda$onIncomingRequest$17$com-jarvis-meshchat-share-ShareActivity, reason: not valid java name */
    /* synthetic */ void m66x30ba2a4d(ShareEngine.IncomingRequest incomingRequest) {
        this.engine.acceptIncoming(incomingRequest);
    }

    /* JADX INFO: renamed from: lambda$onIncomingRequest$18$com-jarvis-meshchat-share-ShareActivity, reason: not valid java name */
    /* synthetic */ void m67xbd5a554e(ShareEngine.IncomingRequest incomingRequest) {
        this.engine.rejectIncoming(incomingRequest);
    }

    @Override // com.jarvis.meshchat.share.ShareEngine.ShareListener
    public void onProgress(boolean z, String str, int i, int i2, long j, long j2, double d) {
        String strTr;
        StringBuilder sb;
        String str2;
        this.progressCard.setVisibility(0);
        this.progBar.setProgress(j2 > 0 ? (int) Math.min(1000L, (j * 1000) / j2) : 0);
        TextView textView = this.progTitle;
        if (z) {
            strTr = Lang.tr("Sending", "भेजा जा रहा है");
            sb = new StringBuilder();
            str2 = "📤 ";
        } else {
            strTr = Lang.tr("Receiving", "प्राप्त हो रहा है");
            sb = new StringBuilder();
            str2 = "📥 ";
        }
        textView.setText(sb.append(str2).append(strTr).toString() + " (" + i + "/" + i2 + "): " + str);
        this.progMeta.setText(String.format(Locale.US, "%s / %s  •  %.1f MB/s  •  %ds left", UiUtils.formatBytes(j), UiUtils.formatBytes(j2), Double.valueOf(d), Long.valueOf(Math.round(d > 0.01d ? ((j2 - j) / 1048576.0d) / d : 0.0d))));
    }

    @Override // com.jarvis.meshchat.share.ShareEngine.ShareListener
    public void onComplete(boolean z, int i, long j) {
        String strTr;
        this.progressCard.setVisibility(8);
        this.recentLog.add(0, (z ? "📤 Sent " : "📥 Saved ") + i + " file(s) • " + UiUtils.formatBytes(j));
        if (z) {
            this.selectedFiles.clear();
        }
        if (z) {
            strTr = Lang.tr("Transfer complete!", "ट्रांसफ़र पूरा हुआ!");
        } else {
            strTr = Lang.tr("Saved to Downloads/DoomChat/!", "Downloads/DoomChat/ में सेव हो गया!");
        }
        Toast.makeText(this, strTr, 1).show();
        refreshContent();
    }

    @Override // com.jarvis.meshchat.share.ShareEngine.ShareListener
    public void onError(String str) {
        this.progressCard.setVisibility(8);
        Toast.makeText(this, str, 1).show();
        refreshContent();
    }

    private final android.os.Handler refreshHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private boolean refreshPending = false;

    @Override // com.jarvis.meshchat.mesh.MeshRouter.MeshListener
    public void onPeersChanged() {
        if (this.refreshPending) {
            return;
        }
        this.refreshPending = true;
        this.refreshHandler.postDelayed(() -> {
            this.refreshPending = false;
            refreshContent();
        }, 400L);
    }

    @Override // com.jarvis.meshchat.mesh.MeshRouter.MeshListener
    public void onMessageReceived(ChatMessage chatMessage) {
    }

    @Override // com.jarvis.meshchat.mesh.MeshRouter.MeshListener
    public void onMessageUpdated(String str, String str2) {
    }

    @Override // com.jarvis.meshchat.mesh.MeshRouter.MeshListener
    public void onTyping(String str, String str2) {
    }

    @Override // com.jarvis.meshchat.mesh.MeshRouter.MeshListener
    public void onStatusChanged(String str) {
    }

    @Override // com.jarvis.meshchat.mesh.MeshRouter.MeshListener
    public void onFileProgress(String str, String str2, int i, int i2) {
    }
}
