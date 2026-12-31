package com.jarvis.meshchat.call;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Vibrator;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import com.jarvis.meshchat.MeshApp;
import com.jarvis.meshchat.model.AppTheme;
import com.jarvis.meshchat.ui.UiUtils;
import java.util.Locale;

/* JADX INFO: loaded from: classes.dex */
public class CallActivity extends Activity implements CallEngine.RemoteVideoListener {
    public static final String EXTRA_CALL_ID = "call_id";
    public static final String EXTRA_IS_INCOMING = "is_incoming";
    public static final String EXTRA_IS_VIDEO = "is_video";
    public static final String EXTRA_PEER_ID = "peer_id";
    public static final String EXTRA_PEER_IP = "peer_ip";
    public static final String EXTRA_PEER_NAME = "peer_name";
    private static final int REQ_CALL_PERMS = 4001;
    private static volatile CallActivity activeInstance = null;
    private LinearLayout activeControls;
    private MeshApp app;
    private String callId;
    private TextView camToggleBtn;
    private LinearLayout centerInfo;
    private CallEngine engine;
    private TextView flipBtn;
    private LinearLayout incomingButtons;
    private boolean isIncoming;
    private boolean isVideo;
    private TextView muteBtn;
    private String peerId;
    private String peerIp;
    private String peerName;
    private ImageView remoteVideoView;
    private Ringtone ringtone;
    private SurfaceView selfPreview;
    private TextView speakerBtn;
    private TextView statusText;
    private AppTheme theme;
    private TextView timerText;
    private Vibrator vibrator;
    private boolean connected = false;
    private long callStartMs = 0;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable timerTick = new Runnable() { // from class: com.jarvis.meshchat.call.CallActivity.1
        @Override // java.lang.Runnable
        public void run() {
            if (CallActivity.this.connected) {
                int iCurrentTimeMillis = (int) ((System.currentTimeMillis() - CallActivity.this.callStartMs) / 1000);
                CallActivity.this.timerText.setText(String.format(Locale.US, "%02d:%02d", Integer.valueOf(iCurrentTimeMillis / 60), Integer.valueOf(iCurrentTimeMillis % 60)));
                CallActivity.this.handler.postDelayed(this, 500L);
            }
        }
    };
    private final Runnable ringTimeout = new Runnable() { // from class: com.jarvis.meshchat.call.CallActivity.10
        @Override // java.lang.Runnable
        public final void run() {
            CallActivity.this.m12lambda$new$0$comjarvismeshchatcallCallActivity();
        }
    };

    /* JADX INFO: renamed from: lambda$new$0$com-jarvis-meshchat-call-CallActivity, reason: not valid java name */
    /* synthetic */ void m12lambda$new$0$comjarvismeshchatcallCallActivity() {
        if (!this.connected) {
            Toast.makeText(this, "No answer", 0).show();
            endAndClose(true);
        }
    }

    public static void launchOutgoing(Context context, String str, String str2, String str3, String str4, boolean z) {
        Intent intent = new Intent(context, (Class<?>) CallActivity.class);
        intent.putExtra(EXTRA_PEER_ID, str);
        intent.putExtra(EXTRA_PEER_NAME, str2);
        intent.putExtra(EXTRA_PEER_IP, str3);
        intent.putExtra(EXTRA_CALL_ID, str4);
        intent.putExtra(EXTRA_IS_VIDEO, z);
        intent.putExtra(EXTRA_IS_INCOMING, false);
        intent.addFlags(805306368);
        context.startActivity(intent);
    }

    public static void launchIncoming(Context context, String str, String str2, String str3, String str4, boolean z) {
        Intent intent = new Intent(context, (Class<?>) CallActivity.class);
        intent.putExtra(EXTRA_PEER_ID, str);
        intent.putExtra(EXTRA_PEER_NAME, str2);
        intent.putExtra(EXTRA_PEER_IP, str3);
        intent.putExtra(EXTRA_CALL_ID, str4);
        intent.putExtra(EXTRA_IS_VIDEO, z);
        intent.putExtra(EXTRA_IS_INCOMING, true);
        intent.addFlags(805306368);
        context.startActivity(intent);
    }

    public static void handleRemoteSignal(String str, final String str2, final String str3) {
        String str4;
        final CallActivity callActivity = activeInstance;
        if (callActivity == null || (str4 = callActivity.callId) == null || !str4.equals(str)) {
            return;
        }
        callActivity.runOnUiThread(new Runnable() { // from class: com.jarvis.meshchat.call.CallActivity.9
            @Override // java.lang.Runnable
            public final void run() {
                CallActivity.lambda$handleRemoteSignal$1(str2, str3, callActivity);
            }
        });
    }

    static /* synthetic */ void lambda$handleRemoteSignal$1(String str, String str2, CallActivity callActivity) {
        if ("ACCEPT".equals(str)) {
            if (str2 != null && !str2.isEmpty()) {
                callActivity.peerIp = str2;
            }
            callActivity.startConnectedCall();
            return;
        }
        if ("REJECT".equals(str)) {
            Toast.makeText(callActivity, callActivity.peerName + " declined the call", 0).show();
            callActivity.endAndClose(false);
        } else if ("END".equals(str)) {
            Toast.makeText(callActivity, "Call ended", 0).show();
            callActivity.endAndClose(false);
        }
    }

    @Override // android.app.Activity
    protected void onCreate(Bundle bundle) {
        super.onCreate(bundle);
        this.app = MeshApp.get();
        this.theme = AppTheme.byId(this.app.prefs.getThemeId());
        getWindow().addFlags(2621568);
        this.peerId = getIntent().getStringExtra(EXTRA_PEER_ID);
        this.peerName = getIntent().getStringExtra(EXTRA_PEER_NAME);
        this.peerIp = getIntent().getStringExtra(EXTRA_PEER_IP);
        this.callId = getIntent().getStringExtra(EXTRA_CALL_ID);
        this.isVideo = getIntent().getBooleanExtra(EXTRA_IS_VIDEO, false);
        this.isIncoming = getIntent().getBooleanExtra(EXTRA_IS_INCOMING, false);
        if (this.peerName == null) {
            this.peerName = "Peer";
        }
        if (this.callId == null) {
            this.callId = String.valueOf(System.currentTimeMillis());
        }
        activeInstance = this;
        this.engine = new CallEngine(this, this);
        buildUi();
        requestNeededPerms();
        boolean z = this.isIncoming;
        TextView textView = this.statusText;
        if (z) {
            textView.setText(this.isVideo ? "Incoming Offline Video Call..." : "Incoming Offline Voice Call...");
            this.incomingButtons.setVisibility(0);
            this.activeControls.setVisibility(8);
            startRinging();
        } else {
            textView.setText(this.isVideo ? "Calling (Video over Hotspot)..." : "Calling (Voice over Hotspot)...");
            this.incomingButtons.setVisibility(8);
            this.activeControls.setVisibility(0);
            this.app.router.sendCallSignal(this.peerId, "INVITE", this.callId, this.isVideo);
        }
        this.handler.postDelayed(this.ringTimeout, 32000L);
    }

    private void requestNeededPerms() {
        boolean z = checkSelfPermission("android.permission.RECORD_AUDIO") != 0;
        boolean z2 = this.isVideo && checkSelfPermission("android.permission.CAMERA") != 0;
        if (z && z2) {
            requestPermissions(new String[]{"android.permission.RECORD_AUDIO", "android.permission.CAMERA"}, REQ_CALL_PERMS);
        } else if (z) {
            requestPermissions(new String[]{"android.permission.RECORD_AUDIO"}, REQ_CALL_PERMS);
        } else if (z2) {
            requestPermissions(new String[]{"android.permission.CAMERA"}, REQ_CALL_PERMS);
        }
    }

    private void buildUi() {
        FrameLayout frameLayout = new FrameLayout(this);
        frameLayout.setBackgroundColor(Color.parseColor("#070D14"));
        this.remoteVideoView = new ImageView(this);
        this.remoteVideoView.setScaleType(ImageView.ScaleType.CENTER_CROP);
        frameLayout.addView(this.remoteVideoView, new FrameLayout.LayoutParams(-1, -1));
        View view = new View(this);
        view.setBackgroundColor(Color.argb(115, 0, 0, 0));
        frameLayout.addView(view, new FrameLayout.LayoutParams(-1, -1));
        this.selfPreview = new SurfaceView(this);
        this.selfPreview.setVisibility(this.isVideo ? 0 : 8);
        this.selfPreview.getHolder().addCallback(new SurfaceHolder.Callback() { // from class: com.jarvis.meshchat.call.CallActivity.2
            @Override // android.view.SurfaceHolder.Callback
            public void surfaceCreated(SurfaceHolder surfaceHolder) {
                CallActivity.this.engine.attachPreview(surfaceHolder);
            }

            @Override // android.view.SurfaceHolder.Callback
            public void surfaceChanged(SurfaceHolder surfaceHolder, int i, int i2, int i3) {
            }

            @Override // android.view.SurfaceHolder.Callback
            public void surfaceDestroyed(SurfaceHolder surfaceHolder) {
                CallActivity.this.engine.detachPreview();
            }
        });
        FrameLayout.LayoutParams layoutParams = new FrameLayout.LayoutParams(UiUtils.dp(this, 108.0f), UiUtils.dp(this, 148.0f));
        layoutParams.gravity = 8388661;
        layoutParams.topMargin = UiUtils.dp(this, 42.0f);
        layoutParams.rightMargin = UiUtils.dp(this, 16.0f);
        frameLayout.addView(this.selfPreview, layoutParams);
        this.centerInfo = new LinearLayout(this);
        this.centerInfo.setOrientation(1);
        this.centerInfo.setGravity(17);
        FrameLayout.LayoutParams layoutParams2 = new FrameLayout.LayoutParams(-1, -2);
        layoutParams2.gravity = 49;
        layoutParams2.topMargin = UiUtils.dp(this, 110.0f);
        TextView textView = new TextView(this);
        textView.setText(UiUtils.initials(this.peerName));
        textView.setTextColor(-1);
        textView.setTextSize(34.0f);
        textView.setTypeface(null, 1);
        textView.setGravity(17);
        textView.setBackground(UiUtils.circle(UiUtils.avatarColor(this.peerId)));
        this.centerInfo.addView(textView, new LinearLayout.LayoutParams(UiUtils.dp(this, 96.0f), UiUtils.dp(this, 96.0f)));
        TextView textView2 = new TextView(this);
        textView2.setText(this.peerName);
        textView2.setTextColor(-1);
        textView2.setTextSize(26.0f);
        textView2.setTypeface(null, 1);
        textView2.setPadding(0, UiUtils.dp(this, 16.0f), 0, UiUtils.dp(this, 4.0f));
        this.centerInfo.addView(textView2);
        this.statusText = new TextView(this);
        this.statusText.setTextColor(Color.parseColor("#CBD5E1"));
        this.statusText.setTextSize(14.0f);
        this.centerInfo.addView(this.statusText);
        this.timerText = new TextView(this);
        this.timerText.setText("");
        this.timerText.setTextColor(this.theme.online);
        this.timerText.setTextSize(18.0f);
        this.timerText.setTypeface(null, 1);
        this.timerText.setPadding(0, UiUtils.dp(this, 6.0f), 0, 0);
        this.centerInfo.addView(this.timerText);
        TextView textView3 = new TextView(this);
        textView3.setText("Direct Offline Hotspot LAN");
        textView3.setTextColor(Color.parseColor("#93C5FD"));
        textView3.setTextSize(11.5f);
        textView3.setPadding(UiUtils.dp(this, 12.0f), UiUtils.dp(this, 5.0f), UiUtils.dp(this, 12.0f), UiUtils.dp(this, 5.0f));
        textView3.setBackground(UiUtils.roundRect(Color.argb(90, 30, 58, 138), 14.0f, this));
        LinearLayout.LayoutParams layoutParams3 = new LinearLayout.LayoutParams(-2, -2);
        layoutParams3.topMargin = UiUtils.dp(this, 10.0f);
        this.centerInfo.addView(textView3, layoutParams3);
        frameLayout.addView(this.centerInfo, layoutParams2);
        this.incomingButtons = new LinearLayout(this);
        this.incomingButtons.setOrientation(0);
        this.incomingButtons.setGravity(17);
        FrameLayout.LayoutParams layoutParams4 = new FrameLayout.LayoutParams(-1, -2);
        layoutParams4.gravity = 80;
        layoutParams4.bottomMargin = UiUtils.dp(this, 56.0f);
        TextView textViewMakeRoundButton = makeRoundButton("✕", Color.parseColor("#EF4444"), 68);
        textViewMakeRoundButton.setOnClickListener(new View.OnClickListener() { // from class: com.jarvis.meshchat.call.CallActivity.0
            @Override // android.view.View.OnClickListener
            public final void onClick(View view2) {
                CallActivity.this.m5lambda$buildUi$2$comjarvismeshchatcallCallActivity(view2);
            }
        });
        LinearLayout.LayoutParams layoutParams5 = new LinearLayout.LayoutParams(UiUtils.dp(this, 68.0f), UiUtils.dp(this, 68.0f));
        layoutParams5.rightMargin = UiUtils.dp(this, 64.0f);
        this.incomingButtons.addView(textViewMakeRoundButton, layoutParams5);
        TextView textViewMakeRoundButton2 = makeRoundButton(this.isVideo ? "📹" : "📞", Color.parseColor("#22C55E"), 68);
        textViewMakeRoundButton2.setOnClickListener(new View.OnClickListener() { // from class: com.jarvis.meshchat.call.CallActivity.3
            @Override // android.view.View.OnClickListener
            public final void onClick(View view2) {
                CallActivity.this.m6lambda$buildUi$3$comjarvismeshchatcallCallActivity(view2);
            }
        });
        this.incomingButtons.addView(textViewMakeRoundButton2, new LinearLayout.LayoutParams(UiUtils.dp(this, 68.0f), UiUtils.dp(this, 68.0f)));
        frameLayout.addView(this.incomingButtons, layoutParams4);
        this.activeControls = new LinearLayout(this);
        this.activeControls.setOrientation(0);
        this.activeControls.setGravity(17);
        this.activeControls.setPadding(UiUtils.dp(this, 12.0f), UiUtils.dp(this, 14.0f), UiUtils.dp(this, 12.0f), UiUtils.dp(this, 14.0f));
        this.activeControls.setBackground(UiUtils.roundRect(Color.argb(180, 15, 23, 42), 32.0f, this));
        FrameLayout.LayoutParams layoutParams6 = new FrameLayout.LayoutParams(-2, -2);
        layoutParams6.gravity = 81;
        layoutParams6.bottomMargin = UiUtils.dp(this, 36.0f);
        this.muteBtn = makeRoundButton("🎙", Color.parseColor("#334155"), 52);
        this.muteBtn.setOnClickListener(new View.OnClickListener() { // from class: com.jarvis.meshchat.call.CallActivity.4
            @Override // android.view.View.OnClickListener
            public final void onClick(View view2) {
                CallActivity.this.m7lambda$buildUi$4$comjarvismeshchatcallCallActivity(view2);
            }
        });
        addDockBtn(this.activeControls, this.muteBtn);
        this.speakerBtn = makeRoundButton("🔊", this.isVideo ? this.theme.accent : Color.parseColor("#334155"), 52);
        this.speakerBtn.setOnClickListener(new View.OnClickListener() { // from class: com.jarvis.meshchat.call.CallActivity.5
            @Override // android.view.View.OnClickListener
            public final void onClick(View view2) {
                CallActivity.this.m8lambda$buildUi$5$comjarvismeshchatcallCallActivity(view2);
            }
        });
        addDockBtn(this.activeControls, this.speakerBtn);
        this.camToggleBtn = makeRoundButton(this.isVideo ? "📹" : "🚫", this.isVideo ? this.theme.accent : Color.parseColor("#334155"), 52);
        this.camToggleBtn.setOnClickListener(new View.OnClickListener() { // from class: com.jarvis.meshchat.call.CallActivity.6
            @Override // android.view.View.OnClickListener
            public final void onClick(View view2) {
                CallActivity.this.m9lambda$buildUi$6$comjarvismeshchatcallCallActivity(view2);
            }
        });
        addDockBtn(this.activeControls, this.camToggleBtn);
        this.flipBtn = makeRoundButton("🔄", Color.parseColor("#334155"), 52);
        this.flipBtn.setOnClickListener(new View.OnClickListener() { // from class: com.jarvis.meshchat.call.CallActivity.7
            @Override // android.view.View.OnClickListener
            public final void onClick(View view2) {
                CallActivity.this.m10lambda$buildUi$7$comjarvismeshchatcallCallActivity(view2);
            }
        });
        addDockBtn(this.activeControls, this.flipBtn);
        TextView textViewMakeRoundButton3 = makeRoundButton("✕", Color.parseColor("#EF4444"), 56);
        textViewMakeRoundButton3.setOnClickListener(new View.OnClickListener() { // from class: com.jarvis.meshchat.call.CallActivity.8
            @Override // android.view.View.OnClickListener
            public final void onClick(View view2) {
                CallActivity.this.m11lambda$buildUi$8$comjarvismeshchatcallCallActivity(view2);
            }
        });
        this.activeControls.addView(textViewMakeRoundButton3, new LinearLayout.LayoutParams(UiUtils.dp(this, 56.0f), UiUtils.dp(this, 56.0f)));
        frameLayout.addView(this.activeControls, layoutParams6);
        setContentView(frameLayout);
        UiUtils.applyEdgeToEdge(this, frameLayout, true);
    }

    /* JADX INFO: renamed from: lambda$buildUi$2$com-jarvis-meshchat-call-CallActivity, reason: not valid java name */
    /* synthetic */ void m5lambda$buildUi$2$comjarvismeshchatcallCallActivity(View view) {
        stopRinging();
        this.app.router.sendCallSignal(this.peerId, "REJECT", this.callId, this.isVideo);
        endAndClose(false);
    }

    /* JADX INFO: renamed from: lambda$buildUi$3$com-jarvis-meshchat-call-CallActivity, reason: not valid java name */
    /* synthetic */ void m6lambda$buildUi$3$comjarvismeshchatcallCallActivity(View view) {
        stopRinging();
        this.app.router.sendCallSignal(this.peerId, "ACCEPT", this.callId, this.isVideo);
        startConnectedCall();
    }

    /* JADX INFO: renamed from: lambda$buildUi$4$com-jarvis-meshchat-call-CallActivity, reason: not valid java name */
    /* synthetic */ void m7lambda$buildUi$4$comjarvismeshchatcallCallActivity(View view) {
        boolean zIsMuted = this.engine.isMuted();
        this.engine.setMuted(!zIsMuted);
        this.muteBtn.setText(!zIsMuted ? "🔇" : "🎙");
        this.muteBtn.setBackground(UiUtils.circle(Color.parseColor(!zIsMuted ? "#F59E0B" : "#334155")));
    }

    /* JADX INFO: renamed from: lambda$buildUi$5$com-jarvis-meshchat-call-CallActivity, reason: not valid java name */
    /* synthetic */ void m8lambda$buildUi$5$comjarvismeshchatcallCallActivity(View view) {
        boolean zIsSpeakerOn = this.engine.isSpeakerOn();
        this.engine.setSpeakerOn(!zIsSpeakerOn);
        this.speakerBtn.setBackground(UiUtils.circle(!zIsSpeakerOn ? this.theme.accent : Color.parseColor("#334155")));
    }

    /* JADX INFO: renamed from: lambda$buildUi$6$com-jarvis-meshchat-call-CallActivity, reason: not valid java name */
    /* synthetic */ void m9lambda$buildUi$6$comjarvismeshchatcallCallActivity(View view) {
        this.isVideo = !this.engine.isVideoEnabled();
        this.engine.setVideoEnabled(this.isVideo);
        this.selfPreview.setVisibility(this.isVideo ? 0 : 8);
        this.camToggleBtn.setText(this.isVideo ? "📹" : "🚫");
        this.camToggleBtn.setBackground(UiUtils.circle(this.isVideo ? this.theme.accent : Color.parseColor("#334155")));
    }

    /* JADX INFO: renamed from: lambda$buildUi$7$com-jarvis-meshchat-call-CallActivity, reason: not valid java name */
    /* synthetic */ void m10lambda$buildUi$7$comjarvismeshchatcallCallActivity(View view) {
        this.engine.switchCamera();
    }

    /* JADX INFO: renamed from: lambda$buildUi$8$com-jarvis-meshchat-call-CallActivity, reason: not valid java name */
    /* synthetic */ void m11lambda$buildUi$8$comjarvismeshchatcallCallActivity(View view) {
        endAndClose(true);
    }

    private TextView makeRoundButton(String str, int i, int i2) {
        TextView textView = new TextView(this);
        textView.setText(str);
        textView.setTextColor(-1);
        textView.setTextSize(i2 >= 60 ? 26.0f : 20.0f);
        textView.setGravity(17);
        textView.setBackground(UiUtils.circle(i));
        return textView;
    }

    private void addDockBtn(LinearLayout linearLayout, TextView textView) {
        LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(UiUtils.dp(this, 52.0f), UiUtils.dp(this, 52.0f));
        layoutParams.rightMargin = UiUtils.dp(this, 12.0f);
        linearLayout.addView(textView, layoutParams);
    }

    private void startConnectedCall() {
        if (this.connected) {
            return;
        }
        if (checkSelfPermission("android.permission.RECORD_AUDIO") != 0
                || (this.isVideo && checkSelfPermission("android.permission.CAMERA") != 0)) {
            requestNeededPerms();
            return;
        }
        this.connected = true;
        this.handler.removeCallbacks(this.ringTimeout);
        stopRinging();
        this.incomingButtons.setVisibility(8);
        this.activeControls.setVisibility(0);
        this.statusText.setText(this.isVideo ? "Connected • Live Video" : "Connected • Live Voice");
        this.callStartMs = System.currentTimeMillis();
        this.handler.post(this.timerTick);
        if (this.peerIp == null || this.peerIp.isEmpty()) {
            this.peerIp = this.app.router.getLanIpForPeer(this.peerId);
        }
        if (this.peerIp == null || this.peerIp.isEmpty()) {
            Toast.makeText(this, "Peer LAN IP not found — stay on same Hotspot!", 1).show();
        } else {
            this.engine.start(this.peerIp, this.isVideo);
        }
    }

    @Override // android.app.Activity
    public void onRequestPermissionsResult(int reqCode, String[] perms, int[] results) {
        super.onRequestPermissionsResult(reqCode, perms, results);
        if (reqCode == REQ_CALL_PERMS && !this.connected && this.isIncoming) {
            boolean allOk = results.length > 0;
            for (int r : results) {
                if (r != 0) {
                    allOk = false;
                }
            }
            if (allOk && this.incomingButtons.getVisibility() == 8) {
                startConnectedCall();
            }
        }
    }

    @Override // com.jarvis.meshchat.call.CallEngine.RemoteVideoListener
    public void onRemoteFrame(Bitmap bitmap) {
        if (bitmap != null && this.remoteVideoView != null) {
            this.centerInfo.setVisibility(8);
            this.remoteVideoView.setImageBitmap(bitmap);
        }
    }

    private void startRinging() {
        try {
            this.ringtone = RingtoneManager.getRingtone(this, RingtoneManager.getDefaultUri(1));
            if (this.ringtone != null) {
                this.ringtone.play();
            }
        } catch (Exception e) {
        }
        try {
            this.vibrator = (Vibrator) getSystemService("vibrator");
            if (this.vibrator != null) {
                this.vibrator.vibrate(new long[]{0, 600, 400, 600}, 0);
            }
        } catch (Exception e2) {
        }
    }

    private void stopRinging() {
        try {
            if (this.ringtone != null && this.ringtone.isPlaying()) {
                this.ringtone.stop();
            }
        } catch (Exception e) {
        }
        try {
            if (this.vibrator != null) {
                this.vibrator.cancel();
            }
        } catch (Exception e2) {
        }
    }

    private void endAndClose(boolean z) {
        this.handler.removeCallbacks(this.ringTimeout);
        this.handler.removeCallbacks(this.timerTick);
        stopRinging();
        if (z) {
            this.app.router.sendCallSignal(this.peerId, "END", this.callId, this.isVideo);
        }
        this.engine.stop();
        if (activeInstance == this) {
            activeInstance = null;
        }
        finish();
    }

    @Override // android.app.Activity
    protected void onDestroy() {
        stopRinging();
        this.engine.stop();
        this.handler.removeCallbacks(this.ringTimeout);
        this.handler.removeCallbacks(this.timerTick);
        if (activeInstance == this) {
            activeInstance = null;
        }
        super.onDestroy();
    }
}
