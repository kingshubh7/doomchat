package com.jarvis.meshchat.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContentValues;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.location.Location;
import android.location.LocationManager;
import android.media.MediaPlayer;
import android.media.MediaRecorder;
import android.media.PlaybackParams;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.View;
import android.view.Window;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;
import com.jarvis.meshchat.MeshApp;
import com.jarvis.meshchat.R;
import com.jarvis.meshchat.call.CallActivity;
import com.jarvis.meshchat.mesh.MeshRouter;
import com.jarvis.meshchat.model.AppTheme;
import com.jarvis.meshchat.model.Channel;
import com.jarvis.meshchat.model.ChatMessage;
import com.jarvis.meshchat.model.MeshPacket;
import com.jarvis.meshchat.model.Peer;
import com.jarvis.meshchat.share.ShareActivity;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.zip.GZIPOutputStream;
import org.json.JSONArray;
import org.json.JSONObject;

/* JADX INFO: loaded from: classes.dex */
public class ChatActivity extends Activity implements MeshRouter.MeshListener {
    public static final String EXTRA_ALREADY_UNLOCKED = "already_unlocked";
    public static final String EXTRA_CONV_ID = "conv_id";
    public static final String EXTRA_TITLE = "title";
    private static final int MAX_RAW_FILE_BYTES = 10485760;
    private static final int MAX_VOICE_MS = 300000;
    private static final int REQ_CAPTURE_PHOTO = 3005;
    private static final int REQ_PERM_AUDIO = 3003;
    private static final int REQ_PERM_CAMERA = 3006;
    private static final int REQ_PERM_LOC = 3004;
    private static final int REQ_PICK_FILE = 3002;
    private static final int REQ_PICK_IMAGE = 3001;
    private MediaPlayer activePlayer;
    private MeshApp app;
    private String chatTitle;
    private String convId;
    private File currentVoiceFile;
    private TextView fileProgressBar;
    private float fontScale;
    private EditText inputBox;
    private LinearLayout msgContainer;
    private TextView pinnedBanner;
    private MediaRecorder recorder;
    private AlertDialog recorderDialog;
    private TextView replyPreview;
    private ScrollView scrollView;
    private TextView subHeader;
    private AppTheme theme;
    private TextView typingView;
    private Uri pendingCameraUri = null;
    private String pendingReply = "";
    private String activeSearchQuery = "";
    private long lastTypingSent = 0;
    private String playingMsgId = null;
    private boolean isPlayerPaused = false;
    private float playbackSpeed = 1.0f;
    private SeekBar activeSeekBar = null;
    private TextView activeTimeView = null;
    private TextView activePlayBtn = null;
    private long recordStartMs = 0;
    private long recordPausedAccumMs = 0;
    private long recordPauseStartedMs = 0;
    private boolean isRecordingPaused = false;
    private int selectedVoiceBitrate = 4750;
    private final Handler uiHandler = new Handler(Looper.getMainLooper());
    private final Runnable clearTyping = new Runnable() { // from class: com.jarvis.meshchat.ui.ChatActivity.38
        @Override // java.lang.Runnable
        public final void run() {
            ChatActivity.this.m137lambda$new$0$comjarvismeshchatuiChatActivity();
        }
    };
    private final Runnable playbackTicker = new Runnable() { // from class: com.jarvis.meshchat.ui.ChatActivity.1
        @Override // java.lang.Runnable
        public void run() {
            if (ChatActivity.this.activePlayer != null && !ChatActivity.this.isPlayerPaused) {
                try {
                    int currentPosition = ChatActivity.this.activePlayer.getCurrentPosition();
                    int iMax = Math.max(1, ChatActivity.this.activePlayer.getDuration());
                    if (ChatActivity.this.activeSeekBar != null) {
                        ChatActivity.this.activeSeekBar.setProgress(Math.min(1000, Math.round((currentPosition * 1000.0f) / iMax)));
                    }
                    if (ChatActivity.this.activeTimeView != null) {
                        ChatActivity.this.activeTimeView.setText(ChatActivity.formatDuration(currentPosition / 1000) + " / " + ChatActivity.formatDuration(iMax / 1000));
                    }
                } catch (Exception e) {
                }
                ChatActivity.this.uiHandler.postDelayed(this, 250L);
            }
        }
    };

    @Override // android.app.Activity
    protected void onDestroy() {
        stopPlayback();
        if (this.recorder != null) {
            cancelVoice();
        }
        try {
            AlertDialog alertDialog = this.recorderDialog;
            if (alertDialog != null && alertDialog.isShowing()) {
                this.recorderDialog.dismiss();
            }
        } catch (Exception e) {
        }
        this.mediaExecutor.shutdownNow();
        super.onDestroy();
    }

    /* JADX INFO: renamed from: lambda$new$0$com-jarvis-meshchat-ui-ChatActivity, reason: not valid java name */
    /* synthetic */ void m137lambda$new$0$comjarvismeshchatuiChatActivity() {
        this.typingView.setVisibility(8);
    }

    @Override // android.app.Activity
    protected void onCreate(Bundle bundle) {
        super.onCreate(bundle);
        this.app = MeshApp.get();
        this.theme = AppTheme.byId(this.app.prefs.getThemeId());
        this.fontScale = this.app.prefs.getFontScale();
        this.convId = getIntent().getStringExtra(EXTRA_CONV_ID);
        if (this.convId == null) {
            this.convId = "nearby";
        }
        this.chatTitle = getIntent().getStringExtra(EXTRA_TITLE);
        if (this.chatTitle == null) {
            this.chatTitle = "DoomChat";
        }
        buildUi();
        boolean booleanExtra = getIntent().getBooleanExtra(EXTRA_ALREADY_UNLOCKED, false);
        if (this.app.prefs.isChatLocked(this.convId) && !booleanExtra) {
            this.msgContainer.setVisibility(4);
            ChatLockHelper.verifyToUnlock(this, this.chatTitle, new Runnable() { // from class: com.jarvis.meshchat.ui.ChatActivity.19
                @Override // java.lang.Runnable
                public final void run() {
                    ChatActivity.this.m139lambda$onCreate$1$comjarvismeshchatuiChatActivity();
                }
            });
        } else {
            reloadMessages();
        }
    }

    /* JADX INFO: renamed from: lambda$onCreate$1$com-jarvis-meshchat-ui-ChatActivity, reason: not valid java name */
    /* synthetic */ void m139lambda$onCreate$1$comjarvismeshchatuiChatActivity() {
        this.msgContainer.setVisibility(0);
        reloadMessages();
    }

    @Override // android.app.Activity
    protected void onResume() {
        super.onResume();
        this.app.activeConversationId = this.convId;
        this.app.db.setUnread(this.convId, 0);
        this.app.router.addListener(this);
        updateHeaderSubtitle();
        sendReadReceiptsIfDm();
    }

    @Override // android.app.Activity
    protected void onPause() {
        stopPlayback();
        if (this.convId.equals(this.app.activeConversationId)) {
            this.app.activeConversationId = null;
        }
        this.app.router.removeListener(this);
        super.onPause();
    }

    private void buildUi() {
        LinearLayout linearLayout = new LinearLayout(this);
        linearLayout.setOrientation(1);
        linearLayout.setBackgroundColor(this.theme.bg);
        LinearLayout linearLayout2 = new LinearLayout(this);
        linearLayout2.setOrientation(0);
        linearLayout2.setGravity(16);
        linearLayout2.setBackgroundColor(this.theme.surface);
        linearLayout2.setPadding(UiUtils.dp(this, 8.0f), UiUtils.dp(this, 10.0f), UiUtils.dp(this, 12.0f), UiUtils.dp(this, 10.0f));
        TextView textView = new TextView(this);
        textView.setText("←");
        textView.setTextColor(this.theme.textPrimary);
        textView.setTextSize(22.0f);
        textView.setPadding(UiUtils.dp(this, 10.0f), UiUtils.dp(this, 4.0f), UiUtils.dp(this, 12.0f), UiUtils.dp(this, 4.0f));
        textView.setOnClickListener(new View.OnClickListener() { // from class: com.jarvis.meshchat.ui.ChatActivity.0
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                ChatActivity.this.m129lambda$buildUi$2$comjarvismeshchatuiChatActivity(view);
            }
        });
        linearLayout2.addView(textView);
        TextView hdrAvatar = new TextView(this);
        hdrAvatar.setText(UiUtils.initials(this.chatTitle));
        hdrAvatar.setTextColor(-1);
        hdrAvatar.setTextSize(13.5f);
        hdrAvatar.setTypeface(null, 1);
        hdrAvatar.setGravity(17);
        String avSeed = this.convId.startsWith("dm:") ? this.convId.substring(3) : this.chatTitle;
        hdrAvatar.setBackground(UiUtils.circle(UiUtils.avatarColor(avSeed)));
        LinearLayout.LayoutParams avLp = new LinearLayout.LayoutParams(UiUtils.dp(this, 36.0f), UiUtils.dp(this, 36.0f));
        avLp.rightMargin = UiUtils.dp(this, 10.0f);
        linearLayout2.addView(hdrAvatar, avLp);
        LinearLayout linearLayout3 = new LinearLayout(this);
        linearLayout3.setOrientation(1);
        linearLayout3.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1.0f));
        TextView textView2 = new TextView(this);
        textView2.setText(this.chatTitle);
        textView2.setTextColor(this.theme.textPrimary);
        textView2.setTextSize(16.5f);
        textView2.setSingleLine(true);
        textView2.setEllipsize(TextUtils.TruncateAt.END);
        textView2.setTypeface(null, 1);
        linearLayout3.addView(textView2);
        this.subHeader = new TextView(this);
        this.subHeader.setTextColor(this.theme.textSecondary);
        this.subHeader.setTextSize(11.5f);
        linearLayout3.addView(this.subHeader);
        linearLayout2.addView(linearLayout3);
        if (this.convId.startsWith("dm:")) {
            ImageView imageView = new ImageView(this);
            imageView.setImageResource(R.drawable.ic_call);
            imageView.setColorFilter(this.theme.textPrimary);
            imageView.setPadding(UiUtils.dp(this, 8.0f), UiUtils.dp(this, 8.0f), UiUtils.dp(this, 8.0f), UiUtils.dp(this, 8.0f));
            imageView.setBackground(UiUtils.circle(adjustAlpha(this.theme.accent, 0.16f)));
            imageView.setOnClickListener(new View.OnClickListener() { // from class: com.jarvis.meshchat.ui.ChatActivity.7
                @Override // android.view.View.OnClickListener
                public final void onClick(View view) {
                    ChatActivity.this.m130lambda$buildUi$3$comjarvismeshchatuiChatActivity(view);
                }
            });
            LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(UiUtils.dp(this, 36.0f), UiUtils.dp(this, 36.0f));
            layoutParams.rightMargin = UiUtils.dp(this, 8.0f);
            linearLayout2.addView(imageView, layoutParams);
            ImageView imageView2 = new ImageView(this);
            imageView2.setImageResource(R.drawable.ic_video);
            imageView2.setColorFilter(this.theme.textPrimary);
            imageView2.setPadding(UiUtils.dp(this, 8.0f), UiUtils.dp(this, 8.0f), UiUtils.dp(this, 8.0f), UiUtils.dp(this, 8.0f));
            imageView2.setBackground(UiUtils.circle(adjustAlpha(this.theme.accent, 0.16f)));
            imageView2.setOnClickListener(new View.OnClickListener() { // from class: com.jarvis.meshchat.ui.ChatActivity.8
                @Override // android.view.View.OnClickListener
                public final void onClick(View view) {
                    ChatActivity.this.m131lambda$buildUi$4$comjarvismeshchatuiChatActivity(view);
                }
            });
            linearLayout2.addView(imageView2, new LinearLayout.LayoutParams(UiUtils.dp(this, 36.0f), UiUtils.dp(this, 36.0f)));
        }
        TextView textView3 = new TextView(this);
        textView3.setText("⋮");
        textView3.setTextColor(this.theme.textPrimary);
        textView3.setTextSize(22.0f);
        textView3.setPadding(UiUtils.dp(this, 10.0f), UiUtils.dp(this, 4.0f), UiUtils.dp(this, 8.0f), UiUtils.dp(this, 4.0f));
        textView3.setOnClickListener(new View.OnClickListener() { // from class: com.jarvis.meshchat.ui.ChatActivity.9
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                ChatActivity.this.m132lambda$buildUi$5$comjarvismeshchatuiChatActivity(view);
            }
        });
        linearLayout2.addView(textView3);
        linearLayout.addView(linearLayout2);
        View view = new View(this);
        view.setBackgroundColor(this.theme.divider);
        linearLayout.addView(view, new LinearLayout.LayoutParams(-1, 1));
        this.pinnedBanner = new TextView(this);
        this.pinnedBanner.setVisibility(8);
        this.pinnedBanner.setBackgroundColor(this.theme.card);
        this.pinnedBanner.setTextColor(this.theme.accent);
        this.pinnedBanner.setTextSize(12.0f);
        this.pinnedBanner.setPadding(UiUtils.dp(this, 14.0f), UiUtils.dp(this, 7.0f), UiUtils.dp(this, 14.0f), UiUtils.dp(this, 7.0f));
        this.pinnedBanner.setSingleLine(true);
        this.pinnedBanner.setOnClickListener(new View.OnClickListener() { // from class: com.jarvis.meshchat.ui.ChatActivity.10
            @Override // android.view.View.OnClickListener
            public final void onClick(View view2) {
                ChatActivity.this.m134lambda$buildUi$7$comjarvismeshchatuiChatActivity(view2);
            }
        });
        linearLayout.addView(this.pinnedBanner);
        this.fileProgressBar = new TextView(this);
        this.fileProgressBar.setVisibility(8);
        this.fileProgressBar.setBackgroundColor(adjustAlpha(this.theme.accent, 0.2f));
        this.fileProgressBar.setTextColor(this.theme.textPrimary);
        this.fileProgressBar.setTextSize(12.0f);
        this.fileProgressBar.setPadding(UiUtils.dp(this, 14.0f), UiUtils.dp(this, 6.0f), UiUtils.dp(this, 14.0f), UiUtils.dp(this, 6.0f));
        linearLayout.addView(this.fileProgressBar);
        this.scrollView = new ScrollView(this);
        this.scrollView.setFillViewport(false);
        this.msgContainer = new LinearLayout(this);
        this.msgContainer.setOrientation(1);
        this.msgContainer.setPadding(UiUtils.dp(this, 12.0f), UiUtils.dp(this, 10.0f), UiUtils.dp(this, 12.0f), UiUtils.dp(this, 12.0f));
        this.scrollView.addView(this.msgContainer);
        linearLayout.addView(this.scrollView, new LinearLayout.LayoutParams(-1, 0, 1.0f));
        this.typingView = new TextView(this);
        this.typingView.setVisibility(8);
        this.typingView.setTextColor(this.theme.accent);
        this.typingView.setTextSize(12.0f);
        this.typingView.setPadding(UiUtils.dp(this, 16.0f), UiUtils.dp(this, 2.0f), UiUtils.dp(this, 16.0f), UiUtils.dp(this, 4.0f));
        linearLayout.addView(this.typingView);
        this.replyPreview = new TextView(this);
        this.replyPreview.setVisibility(8);
        this.replyPreview.setBackgroundColor(this.theme.card);
        this.replyPreview.setTextColor(this.theme.textSecondary);
        this.replyPreview.setTextSize(12.0f);
        this.replyPreview.setPadding(UiUtils.dp(this, 14.0f), UiUtils.dp(this, 7.0f), UiUtils.dp(this, 14.0f), UiUtils.dp(this, 7.0f));
        this.replyPreview.setOnClickListener(new View.OnClickListener() { // from class: com.jarvis.meshchat.ui.ChatActivity.11
            @Override // android.view.View.OnClickListener
            public final void onClick(View view2) {
                ChatActivity.this.m135lambda$buildUi$8$comjarvismeshchatuiChatActivity(view2);
            }
        });
        linearLayout.addView(this.replyPreview);
        View view2 = new View(this);
        view2.setBackgroundColor(this.theme.divider);
        linearLayout.addView(view2, new LinearLayout.LayoutParams(-1, 1));
        LinearLayout linearLayout4 = new LinearLayout(this);
        linearLayout4.setOrientation(0);
        linearLayout4.setGravity(16);
        linearLayout4.setBackgroundColor(this.theme.surface);
        linearLayout4.setPadding(UiUtils.dp(this, 8.0f), UiUtils.dp(this, 8.0f), UiUtils.dp(this, 8.0f), UiUtils.dp(this, 10.0f));
        LinearLayout linearLayout5 = new LinearLayout(this);
        linearLayout5.setOrientation(0);
        linearLayout5.setGravity(16);
        linearLayout5.setBackground(UiUtils.roundRect(this.theme.card, 24.0f, this));
        linearLayout5.setPadding(UiUtils.dp(this, 10.0f), UiUtils.dp(this, 2.0f), UiUtils.dp(this, 6.0f), UiUtils.dp(this, 2.0f));
        LinearLayout.LayoutParams layoutParams2 = new LinearLayout.LayoutParams(0, -2, 1.0f);
        layoutParams2.rightMargin = UiUtils.dp(this, 8.0f);
        this.inputBox = new EditText(this);
        this.inputBox.setHint("Message...");
        this.inputBox.setTextColor(this.theme.textPrimary);
        this.inputBox.setHintTextColor(this.theme.textSecondary);
        this.inputBox.setTextSize(this.fontScale * 15.0f);
        this.inputBox.setBackgroundColor(0);
        this.inputBox.setPadding(UiUtils.dp(this, 6.0f), UiUtils.dp(this, 10.0f), UiUtils.dp(this, 6.0f), UiUtils.dp(this, 10.0f));
        this.inputBox.setMaxLines(4);
        linearLayout5.addView(this.inputBox, new LinearLayout.LayoutParams(0, -2, 1.0f));
        ImageView imageView3 = new ImageView(this);
        imageView3.setImageResource(R.drawable.ic_attach);
        imageView3.setColorFilter(this.theme.textSecondary);
        imageView3.setPadding(UiUtils.dp(this, 7.0f), UiUtils.dp(this, 7.0f), UiUtils.dp(this, 7.0f), UiUtils.dp(this, 7.0f));
        imageView3.setOnClickListener(new View.OnClickListener() { // from class: com.jarvis.meshchat.ui.ChatActivity.12
            @Override // android.view.View.OnClickListener
            public final void onClick(View view3) {
                ChatActivity.this.m136lambda$buildUi$9$comjarvismeshchatuiChatActivity(view3);
            }
        });
        linearLayout5.addView(imageView3, new LinearLayout.LayoutParams(UiUtils.dp(this, 36.0f), UiUtils.dp(this, 36.0f)));
        final ImageView imageView4 = new ImageView(this);
        imageView4.setImageResource(R.drawable.ic_camera);
        imageView4.setColorFilter(this.theme.textSecondary);
        imageView4.setPadding(UiUtils.dp(this, 7.0f), UiUtils.dp(this, 7.0f), UiUtils.dp(this, 7.0f), UiUtils.dp(this, 7.0f));
        imageView4.setOnClickListener(new View.OnClickListener() { // from class: com.jarvis.meshchat.ui.ChatActivity.13
            @Override // android.view.View.OnClickListener
            public final void onClick(View view3) {
                ChatActivity.this.m126lambda$buildUi$10$comjarvismeshchatuiChatActivity(view3);
            }
        });
        linearLayout5.addView(imageView4, new LinearLayout.LayoutParams(UiUtils.dp(this, 36.0f), UiUtils.dp(this, 36.0f)));
        linearLayout4.addView(linearLayout5, layoutParams2);
        final ImageView imageView5 = new ImageView(this);
        imageView5.setImageResource(R.drawable.ic_mic);
        imageView5.setColorFilter(this.theme.accentText);
        imageView5.setPadding(UiUtils.dp(this, 10.0f), UiUtils.dp(this, 10.0f), UiUtils.dp(this, 10.0f), UiUtils.dp(this, 10.0f));
        imageView5.setBackground(UiUtils.circle(this.theme.accent));
        imageView5.setOnClickListener(new View.OnClickListener() { // from class: com.jarvis.meshchat.ui.ChatActivity.14
            @Override // android.view.View.OnClickListener
            public final void onClick(View view3) {
                ChatActivity.this.m127lambda$buildUi$11$comjarvismeshchatuiChatActivity(view3);
            }
        });
        linearLayout4.addView(imageView5, new LinearLayout.LayoutParams(UiUtils.dp(this, 44.0f), UiUtils.dp(this, 44.0f)));
        this.inputBox.addTextChangedListener(new TextWatcher() { // from class: com.jarvis.meshchat.ui.ChatActivity.2
            @Override // android.text.TextWatcher
            public void beforeTextChanged(CharSequence charSequence, int i, int i2, int i3) {
            }

            @Override // android.text.TextWatcher
            public void onTextChanged(CharSequence charSequence, int i, int i2, int i3) {
                boolean z = charSequence.toString().trim().length() > 0;
                imageView4.setVisibility(z ? 8 : 0);
                imageView5.setVisibility(z ? 8 : 0);
                long jCurrentTimeMillis = System.currentTimeMillis();
                if (charSequence.length() > 0 && jCurrentTimeMillis - ChatActivity.this.lastTypingSent > 3500) {
                    ChatActivity.this.lastTypingSent = jCurrentTimeMillis;
                    ChatActivity.this.app.router.sendTyping(ChatActivity.this.convId);
                }
            }

            @Override // android.text.TextWatcher
            public void afterTextChanged(Editable editable) {
            }
        });
        final TextView textView4 = new TextView(this);
        textView4.setText("➤");
        textView4.setTextColor(this.theme.accentText);
        textView4.setTextSize(18.0f);
        textView4.setGravity(17);
        textView4.setBackground(UiUtils.circle(this.theme.accent));
        textView4.setVisibility(8);
        textView4.setOnClickListener(new View.OnClickListener() { // from class: com.jarvis.meshchat.ui.ChatActivity.15
            @Override // android.view.View.OnClickListener
            public final void onClick(View view3) {
                ChatActivity.this.m128lambda$buildUi$12$comjarvismeshchatuiChatActivity(view3);
            }
        });
        linearLayout4.addView(textView4, new LinearLayout.LayoutParams(UiUtils.dp(this, 44.0f), UiUtils.dp(this, 44.0f)));
        this.inputBox.addTextChangedListener(new TextWatcher() { // from class: com.jarvis.meshchat.ui.ChatActivity.3
            @Override // android.text.TextWatcher
            public void beforeTextChanged(CharSequence charSequence, int i, int i2, int i3) {
            }

            @Override // android.text.TextWatcher
            public void onTextChanged(CharSequence charSequence, int i, int i2, int i3) {
                textView4.setVisibility(charSequence.toString().trim().length() > 0 ? 0 : 8);
            }

            @Override // android.text.TextWatcher
            public void afterTextChanged(Editable editable) {
            }
        });
        linearLayout.addView(linearLayout4);
        setContentView(linearLayout);
        UiUtils.applyEdgeToEdge(this, linearLayout, this.theme.isDark);
        updateHeaderSubtitle();
    }

    /* JADX INFO: renamed from: lambda$buildUi$2$com-jarvis-meshchat-ui-ChatActivity, reason: not valid java name */
    /* synthetic */ void m129lambda$buildUi$2$comjarvismeshchatuiChatActivity(View view) {
        finish();
    }

    /* JADX INFO: renamed from: lambda$buildUi$3$com-jarvis-meshchat-ui-ChatActivity, reason: not valid java name */
    /* synthetic */ void m130lambda$buildUi$3$comjarvismeshchatuiChatActivity(View view) {
        startDirectCall(false);
    }

    /* JADX INFO: renamed from: lambda$buildUi$4$com-jarvis-meshchat-ui-ChatActivity, reason: not valid java name */
    /* synthetic */ void m131lambda$buildUi$4$comjarvismeshchatuiChatActivity(View view) {
        startDirectCall(true);
    }

    /* JADX INFO: renamed from: lambda$buildUi$5$com-jarvis-meshchat-ui-ChatActivity, reason: not valid java name */
    /* synthetic */ void m132lambda$buildUi$5$comjarvismeshchatuiChatActivity(View view) {
        showChatMenu();
    }

    /* JADX INFO: renamed from: lambda$buildUi$7$com-jarvis-meshchat-ui-ChatActivity, reason: not valid java name */
    /* synthetic */ void m134lambda$buildUi$7$comjarvismeshchatuiChatActivity(View view) {
        final ChatMessage pinnedMessage = this.app.db.getPinnedMessage(this.convId);
        if (pinnedMessage != null) {
            new AlertDialog.Builder(this).setTitle("⭐ Pinned Message").setMessage(pinnedMessage.senderName + ": " + pinnedMessage.text).setPositiveButton("Unpin", new DialogInterface.OnClickListener() { // from class: com.jarvis.meshchat.ui.ChatActivity.16
                @Override // android.content.DialogInterface.OnClickListener
                public final void onClick(DialogInterface dialogInterface, int i) {
                    ChatActivity.this.m133lambda$buildUi$6$comjarvismeshchatuiChatActivity(pinnedMessage, dialogInterface, i);
                }
            }).setNegativeButton("Close", (DialogInterface.OnClickListener) null).show();
        }
    }

    /* JADX INFO: renamed from: lambda$buildUi$6$com-jarvis-meshchat-ui-ChatActivity, reason: not valid java name */
    /* synthetic */ void m133lambda$buildUi$6$comjarvismeshchatuiChatActivity(ChatMessage chatMessage, DialogInterface dialogInterface, int i) {
        this.app.db.togglePinMessage(chatMessage.id);
        refreshPinnedBanner();
    }

    /* JADX INFO: renamed from: lambda$buildUi$8$com-jarvis-meshchat-ui-ChatActivity, reason: not valid java name */
    /* synthetic */ void m135lambda$buildUi$8$comjarvismeshchatuiChatActivity(View view) {
        this.pendingReply = "";
        this.replyPreview.setVisibility(8);
    }

    /* JADX INFO: renamed from: lambda$buildUi$9$com-jarvis-meshchat-ui-ChatActivity, reason: not valid java name */
    /* synthetic */ void m136lambda$buildUi$9$comjarvismeshchatuiChatActivity(View view) {
        showAttachMenu();
    }

    /* JADX INFO: renamed from: lambda$buildUi$10$com-jarvis-meshchat-ui-ChatActivity, reason: not valid java name */
    /* synthetic */ void m126lambda$buildUi$10$comjarvismeshchatuiChatActivity(View view) {
        openCameraCapture();
    }

    /* JADX INFO: renamed from: lambda$buildUi$11$com-jarvis-meshchat-ui-ChatActivity, reason: not valid java name */
    /* synthetic */ void m127lambda$buildUi$11$comjarvismeshchatuiChatActivity(View view) {
        if (this.inputBox.getText().toString().trim().isEmpty()) {
            startVoiceNoteFlow();
        } else {
            sendText();
        }
    }

    /* JADX INFO: renamed from: lambda$buildUi$12$com-jarvis-meshchat-ui-ChatActivity, reason: not valid java name */
    /* synthetic */ void m128lambda$buildUi$12$comjarvismeshchatuiChatActivity(View view) {
        sendText();
    }

    private void updateHeaderSubtitle() {
        boolean torOn = this.app.router.isTorActive();
        String modeBadge = torOn ? "🟢 Online" : "⚪ Offline";
        if ("nearby".equals(this.convId)) {
            int onlinePeerCount = this.app.router.getOnlinePeerCount();
            this.subHeader.setText(modeBadge + " • " + onlinePeerCount + " peer" + (onlinePeerCount == 1 ? "" : "s") + " in range • Multi-hop mesh");
            return;
        }
        if (this.convId.startsWith("ch:")) {
            Channel channel = this.app.db.getChannel(this.convId.substring(3));
            this.subHeader.setText(modeBadge + " • " + ((channel == null || !channel.isLocked()) ? "Group channel" : "🔒 AES-256-GCM channel"));
        } else if (this.convId.startsWith("dm:")) {
            Peer peer = this.app.router.getPeer(this.convId.substring(3));
            if (peer != null && peer.blocked) {
                this.subHeader.setText(modeBadge + " • " + Lang.tr("🚫 Blocked • Unblock from menu (⋮)", "🚫 ब्लॉक है • अनब्लॉक के लिए मेनू (⋮) खोलें"));
            } else if (peer != null) {
                this.subHeader.setText(modeBadge + " • " + (peer.isOnline() ? "Peer online" : "Store & forward") + " • 🔒 " + (peer.fingerprint.isEmpty() ? "no key yet" : peer.fingerprint));
            } else {
                this.subHeader.setText(modeBadge + " • Private encrypted DM");
            }
        }
    }

    private void sendText() {
        String strTrim = this.inputBox.getText().toString().trim();
        if (strTrim.isEmpty()) {
            return;
        }
        this.inputBox.setText("");
        String str = this.pendingReply;
        this.pendingReply = "";
        this.replyPreview.setVisibility(8);
        this.app.router.sendTextMessage(this.convId, strTrim, str);
    }

    private void refreshPinnedBanner() {
        ChatMessage pinnedMessage = this.app.db.getPinnedMessage(this.convId);
        TextView textView = this.pinnedBanner;
        if (pinnedMessage != null) {
            textView.setText("⭐ Pinned: " + pinnedMessage.senderName + ": " + pinnedMessage.text.replace('\n', ' '));
            this.pinnedBanner.setVisibility(0);
            return;
        }
        textView.setVisibility(8);
    }

    private void reloadMessages() {
        List<ChatMessage> listSearchMessages;
        String str;
        refreshPinnedBanner();
        this.msgContainer.removeAllViews();
        boolean zIsEmpty = this.activeSearchQuery.isEmpty();
        MeshApp meshApp = this.app;
        if (zIsEmpty) {
            listSearchMessages = meshApp.db.getMessages(this.convId, 200);
        } else {
            listSearchMessages = meshApp.db.searchMessages(this.convId, this.activeSearchQuery);
        }
        if (listSearchMessages.isEmpty()) {
            TextView textView = new TextView(this);
            if (this.activeSearchQuery.isEmpty()) {
                str = "No messages yet.\nSend a message, photo, voice note, or offline GPS pin!";
            } else {
                str = "No messages match \"" + this.activeSearchQuery + "\"";
            }
            textView.setText(str);
            textView.setTextColor(this.theme.textSecondary);
            textView.setGravity(17);
            textView.setTextSize(13.0f);
            textView.setPadding(UiUtils.dp(this, 24.0f), UiUtils.dp(this, 48.0f), UiUtils.dp(this, 24.0f), UiUtils.dp(this, 48.0f));
            this.msgContainer.addView(textView);
        } else {
            Iterator<ChatMessage> it = listSearchMessages.iterator();
            while (it.hasNext()) {
                this.msgContainer.addView(buildBubble(it.next()));
            }
        }
        scrollToBottom();
    }

    private void scrollToBottom() {
        this.scrollView.post(new Runnable() { // from class: com.jarvis.meshchat.ui.ChatActivity.42
            @Override // java.lang.Runnable
            public final void run() {
                ChatActivity.this.m140lambda$scrollToBottom$13$comjarvismeshchatuiChatActivity();
            }
        });
    }

    /* JADX INFO: renamed from: lambda$scrollToBottom$13$com-jarvis-meshchat-ui-ChatActivity, reason: not valid java name */
    /* synthetic */ void m140lambda$scrollToBottom$13$comjarvismeshchatuiChatActivity() {
        this.scrollView.fullScroll(130);
    }

    private View buildBubble(final ChatMessage chatMessage) {
        int i;
        LinearLayout linearLayout;
        String str;
        int i2;
        float f;
        int i3;
        Bitmap bitmapDecodeFile;
        LinearLayout linearLayout2 = new LinearLayout(this);
        linearLayout2.setOrientation(0);
        linearLayout2.setGravity(chatMessage.outgoing ? 8388613 : 8388611);
        linearLayout2.setPadding(0, UiUtils.dp(this, 3.0f), 0, UiUtils.dp(this, 5.0f));
        LinearLayout linearLayout3 = new LinearLayout(this);
        linearLayout3.setOrientation(1);
        linearLayout3.setPadding(UiUtils.dp(this, 12.0f), UiUtils.dp(this, 8.0f), UiUtils.dp(this, 12.0f), UiUtils.dp(this, 7.0f));
        if ("SOS".equals(chatMessage.kind)) {
            i = this.theme.sos;
        } else {
            boolean z = chatMessage.outgoing;
            AppTheme appTheme = this.theme;
            i = z ? appTheme.bubbleOut : appTheme.bubbleIn;
        }
        linearLayout3.setBackground(UiUtils.roundRect(i, 14.0f, this));
        LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(-2, -2);
        int iRound = Math.round(getResources().getDisplayMetrics().widthPixels * 0.78f);
        linearLayout3.setMinimumWidth(UiUtils.dp(this, 68.0f));
        if (chatMessage.outgoing) {
            layoutParams.leftMargin = UiUtils.dp(this, 44.0f);
        } else {
            layoutParams.rightMargin = UiUtils.dp(this, 44.0f);
        }
        if (!chatMessage.outgoing && !this.convId.startsWith("dm:")) {
            TextView textView = new TextView(this);
            textView.setText(chatMessage.senderName + (chatMessage.hopCount > 0 ? "  • " + chatMessage.hopCount + " hop" : ""));
            textView.setTextColor("SOS".equals(chatMessage.kind) ? -1 : UiUtils.avatarColor(chatMessage.senderId));
            textView.setTextSize(this.fontScale * 11.5f);
            textView.setTypeface(null, 1);
            linearLayout3.addView(textView);
        }
        if (chatMessage.replyToText != null && !chatMessage.replyToText.isEmpty()) {
            TextView textView2 = new TextView(this);
            textView2.setText("↩ " + chatMessage.replyToText);
            textView2.setTextColor(this.theme.isDark ? Color.parseColor("#CBD5E1") : Color.parseColor("#334155"));
            textView2.setTextSize(this.fontScale * 11.5f);
            textView2.setPadding(UiUtils.dp(this, 8.0f), UiUtils.dp(this, 4.0f), UiUtils.dp(this, 8.0f), UiUtils.dp(this, 4.0f));
            textView2.setBackground(UiUtils.roundRect(adjustAlpha(-16777216, 0.18f), 8.0f, this));
            LinearLayout.LayoutParams layoutParams2 = new LinearLayout.LayoutParams(-2, -2);
            layoutParams2.bottomMargin = UiUtils.dp(this, 4.0f);
            linearLayout3.addView(textView2, layoutParams2);
        }
        if (ChatMessage.KIND_IMAGE.equals(chatMessage.kind) && chatMessage.mediaPath != null && !chatMessage.mediaPath.isEmpty()) {
            final File file = new File(chatMessage.mediaPath);
            if (file.exists() && (bitmapDecodeFile = UiUtils.decodeSampledFile(file, 720)) != null) {
                ImageView imageView = new ImageView(this);
                imageView.setImageBitmap(bitmapDecodeFile);
                imageView.setAdjustViewBounds(true);
                imageView.setMaxWidth(iRound - UiUtils.dp(this, 24.0f));
                imageView.setMaxHeight(UiUtils.dp(this, 260.0f));
                imageView.setOnClickListener(new View.OnClickListener() { // from class: com.jarvis.meshchat.ui.ChatActivity.52
                    @Override // android.view.View.OnClickListener
                    public final void onClick(View view) {
                        ChatActivity.this.m115lambda$buildBubble$14$comjarvismeshchatuiChatActivity(file, chatMessage, view);
                    }
                });
                linearLayout3.addView(imageView);
            }
        }
        if (ChatMessage.KIND_VOICE.equals(chatMessage.kind)) {
            boolean zEquals = chatMessage.id.equals(this.playingMsgId);
            LinearLayout linearLayout4 = new LinearLayout(this);
            linearLayout4.setOrientation(1);
            f = 13.0f;
            linearLayout4.setPadding(UiUtils.dp(this, 10.0f), UiUtils.dp(this, 8.0f), UiUtils.dp(this, 10.0f), UiUtils.dp(this, 8.0f));
            linearLayout4.setBackground(UiUtils.roundRect(adjustAlpha(-16777216, 0.24f), 12.0f, this));
            linearLayout4.setMinimumWidth(UiUtils.dp(this, 220.0f));
            LinearLayout linearLayout5 = new LinearLayout(this);
            linearLayout5.setOrientation(0);
            linearLayout5.setGravity(16);
            final TextView textView3 = new TextView(this);
            textView3.setText((!zEquals || this.isPlayerPaused) ? "▶" : "⏸");
            textView3.setTextColor(-1);
            textView3.setTextSize(16.0f);
            textView3.setGravity(17);
            textView3.setBackground(UiUtils.circle(this.theme.accent));
            LinearLayout.LayoutParams layoutParams3 = new LinearLayout.LayoutParams(UiUtils.dp(this, 36.0f), UiUtils.dp(this, 36.0f));
            layoutParams3.rightMargin = UiUtils.dp(this, 8.0f);
            linearLayout5.addView(textView3, layoutParams3);
            final SeekBar seekBar = new SeekBar(this);
            seekBar.setMax(1000);
            seekBar.setProgress(0);
            str = "#CBD5E1";
            seekBar.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1.0f));
            seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() { // from class: com.jarvis.meshchat.ui.ChatActivity.4
                @Override // android.widget.SeekBar.OnSeekBarChangeListener
                public void onProgressChanged(SeekBar seekBar2, int i4, boolean z2) {
                    if (z2 && chatMessage.id.equals(ChatActivity.this.playingMsgId) && ChatActivity.this.activePlayer != null) {
                        try {
                            ChatActivity.this.activePlayer.seekTo(Math.round(ChatActivity.this.activePlayer.getDuration() * (i4 / 1000.0f)));
                        } catch (Exception e) {
                        }
                    }
                }

                @Override // android.widget.SeekBar.OnSeekBarChangeListener
                public void onStartTrackingTouch(SeekBar seekBar2) {
                }

                @Override // android.widget.SeekBar.OnSeekBarChangeListener
                public void onStopTrackingTouch(SeekBar seekBar2) {
                }
            });
            linearLayout5.addView(seekBar);
            final TextView textView4 = new TextView(this);
            textView4.setText(formatSpeed(zEquals ? this.playbackSpeed : 1.0f));
            textView4.setTextColor(-1);
            textView4.setTextSize(11.0f);
            textView4.setTypeface(null, 1);
            linearLayout = linearLayout2;
            textView4.setPadding(UiUtils.dp(this, 7.0f), UiUtils.dp(this, 3.0f), UiUtils.dp(this, 7.0f), UiUtils.dp(this, 3.0f));
            textView4.setBackground(UiUtils.roundRect(adjustAlpha(-1, 0.16f), 10.0f, this));
            textView4.setOnClickListener(new View.OnClickListener() { // from class: com.jarvis.meshchat.ui.ChatActivity.53
                @Override // android.view.View.OnClickListener
                public final void onClick(View view) {
                    ChatActivity.this.m116lambda$buildBubble$15$comjarvismeshchatuiChatActivity(chatMessage, textView4, view);
                }
            });
            linearLayout5.addView(textView4);
            linearLayout4.addView(linearLayout5);
            final TextView textView5 = new TextView(this);
            textView5.setText("00:00 / " + formatDuration(Math.max(1, chatMessage.durationSec)) + "  •  " + UiUtils.formatBytes(chatMessage.mediaSize) + " compressed");
            textView5.setTextColor(Color.parseColor("#E2E8F0"));
            textView5.setTextSize(this.fontScale * 11.0f);
            textView5.setPadding(UiUtils.dp(this, 44.0f), UiUtils.dp(this, 3.0f), 0, 0);
            linearLayout4.addView(textView5);
            if (zEquals) {
                this.activeSeekBar = seekBar;
                this.activeTimeView = textView5;
                this.activePlayBtn = textView3;
                if (this.activePlayer != null) {
                    try {
                        int currentPosition = this.activePlayer.getCurrentPosition();
                        int iMax = Math.max(1, this.activePlayer.getDuration());
                        seekBar.setProgress(Math.min(1000, Math.round((currentPosition * 1000.0f) / iMax)));
                        textView5.setText(formatDuration(currentPosition / 1000) + " / " + formatDuration(iMax / 1000) + "  •  " + UiUtils.formatBytes(chatMessage.mediaSize));
                    } catch (Exception e) {
                    }
                }
            }
            i2 = -2;
            textView3.setOnClickListener(new View.OnClickListener() { // from class: com.jarvis.meshchat.ui.ChatActivity.54
                @Override // android.view.View.OnClickListener
                public final void onClick(View view) {
                    ChatActivity.this.m117lambda$buildBubble$16$comjarvismeshchatuiChatActivity(chatMessage, seekBar, textView5, textView3, textView4, view);
                }
            });
            linearLayout3.addView(linearLayout4);
        } else {
            linearLayout = linearLayout2;
            str = "#CBD5E1";
            i2 = -2;
            f = 13.0f;
            if (ChatMessage.KIND_LOCATION.equals(chatMessage.kind)) {
                TextView textView6 = new TextView(this);
                textView6.setText(chatMessage.text + "\nTap to open map / copy coords");
                textView6.setTextColor(-1);
                textView6.setTextSize(this.fontScale * 13.0f);
                textView6.setPadding(UiUtils.dp(this, 10.0f), UiUtils.dp(this, 8.0f), UiUtils.dp(this, 10.0f), UiUtils.dp(this, 8.0f));
                textView6.setBackground(UiUtils.roundRect(adjustAlpha(-16777216, 0.22f), 10.0f, this));
                textView6.setOnClickListener(new View.OnClickListener() { // from class: com.jarvis.meshchat.ui.ChatActivity.55
                    @Override // android.view.View.OnClickListener
                    public final void onClick(View view) {
                        ChatActivity.this.m120lambda$buildBubble$19$comjarvismeshchatuiChatActivity(chatMessage, view);
                    }
                });
                linearLayout3.addView(textView6);
            } else if (ChatMessage.KIND_CONTACT.equals(chatMessage.kind)) {
                buildContactCard(linearLayout3, chatMessage);
            } else if (ChatMessage.KIND_POLL.equals(chatMessage.kind)) {
                buildPollCard(linearLayout3, chatMessage);
            } else if (ChatMessage.KIND_EVENT.equals(chatMessage.kind)) {
                buildEventCard(linearLayout3, chatMessage);
            } else if (ChatMessage.KIND_FILE.equals(chatMessage.kind)) {
                TextView textView7 = new TextView(this);
                textView7.setText("📄 " + chatMessage.mediaName + "\n" + UiUtils.formatBytes(chatMessage.mediaSize) + "  •  Tap to save");
                textView7.setTextColor(-1);
                textView7.setTextSize(this.fontScale * 13.0f);
                textView7.setPadding(UiUtils.dp(this, 10.0f), UiUtils.dp(this, 8.0f), UiUtils.dp(this, 10.0f), UiUtils.dp(this, 8.0f));
                textView7.setBackground(UiUtils.roundRect(adjustAlpha(-16777216, 0.2f), 10.0f, this));
                textView7.setOnClickListener(new View.OnClickListener() { // from class: com.jarvis.meshchat.ui.ChatActivity.56
                    @Override // android.view.View.OnClickListener
                    public final void onClick(View view) {
                        ChatActivity.this.m121lambda$buildBubble$20$comjarvismeshchatuiChatActivity(chatMessage, view);
                    }
                });
                linearLayout3.addView(textView7);
            } else if (!ChatMessage.KIND_IMAGE.equals(chatMessage.kind)) {
                TextView textView8 = new TextView(this);
                textView8.setText(chatMessage.text);
                textView8.setMaxWidth(iRound - UiUtils.dp(this, 24.0f));
                if ((!chatMessage.outgoing || this.theme.isDark) && !this.theme.isDark && !"SOS".equals(chatMessage.kind)) {
                    i3 = this.theme.textPrimary;
                } else {
                    i3 = -1;
                }
                textView8.setTextColor(i3);
                textView8.setTextSize(this.fontScale * 14.5f);
                linearLayout3.addView(textView8);
            }
        }
        StringBuilder sb = new StringBuilder();
        if (chatMessage.encrypted) {
            sb.append("🔒 ");
        }
        if (!chatMessage.outgoing && chatMessage.hopCount > 0 && this.convId.startsWith("dm:")) {
            sb.append(chatMessage.hopCount).append("h ");
        }
        sb.append(UiUtils.formatTime(chatMessage.timestamp));
        if (chatMessage.outgoing) {
            if (chatMessage.status == 0) {
                sb.append(" ⏳");
            } else if (chatMessage.status == 1) {
                sb.append(" ✓");
            } else if (chatMessage.status == 2 || chatMessage.status == 3) {
                sb.append(" ✓✓");
            }
        }
        TextView textView9 = new TextView(this);
        textView9.setText(sb.toString());
        textView9.setGravity(8388613);
        textView9.setTextSize(10.5f);
        if (chatMessage.outgoing && chatMessage.status == 3) {
            textView9.setTextColor(Color.parseColor("#38BDF8"));
        } else {
            textView9.setTextColor(((chatMessage.outgoing && !this.theme.isDark) || this.theme.isDark || "SOS".equals(chatMessage.kind)) ? Color.parseColor(str) : this.theme.textSecondary);
        }
        textView9.setPadding(0, UiUtils.dp(this, 3.0f), 0, 0);
        linearLayout3.addView(textView9);
        if (chatMessage.reaction != null && !chatMessage.reaction.isEmpty()) {
            TextView textView10 = new TextView(this);
            textView10.setText(chatMessage.reaction);
            textView10.setTextSize(f);
            textView10.setPadding(UiUtils.dp(this, 6.0f), UiUtils.dp(this, 2.0f), UiUtils.dp(this, 6.0f), UiUtils.dp(this, 2.0f));
            textView10.setBackground(UiUtils.roundRect(adjustAlpha(-16777216, 0.25f), 10.0f, this));
            LinearLayout.LayoutParams layoutParams4 = new LinearLayout.LayoutParams(i2, i2);
            layoutParams4.topMargin = UiUtils.dp(this, 3.0f);
            linearLayout3.addView(textView10, layoutParams4);
        }
        linearLayout3.setOnLongClickListener(new View.OnLongClickListener() { // from class: com.jarvis.meshchat.ui.ChatActivity.57
            @Override // android.view.View.OnLongClickListener
            public final boolean onLongClick(View view) {
                return ChatActivity.this.m122lambda$buildBubble$21$comjarvismeshchatuiChatActivity(chatMessage, view);
            }
        });
        LinearLayout linearLayout6 = linearLayout;
        linearLayout6.addView(linearLayout3, layoutParams);
        return linearLayout6;
    }

    /* JADX INFO: renamed from: lambda$buildBubble$14$com-jarvis-meshchat-ui-ChatActivity, reason: not valid java name */
    /* synthetic */ void m115lambda$buildBubble$14$comjarvismeshchatuiChatActivity(File file, ChatMessage chatMessage, View view) {
        showImageDialog(file, chatMessage.mediaName);
    }

    /* JADX INFO: renamed from: lambda$buildBubble$15$com-jarvis-meshchat-ui-ChatActivity, reason: not valid java name */
    /* synthetic */ void m116lambda$buildBubble$15$comjarvismeshchatuiChatActivity(ChatMessage chatMessage, TextView textView, View view) {
        cyclePlaybackSpeed(chatMessage, textView);
    }

    /* JADX INFO: renamed from: lambda$buildBubble$16$com-jarvis-meshchat-ui-ChatActivity, reason: not valid java name */
    /* synthetic */ void m117lambda$buildBubble$16$comjarvismeshchatuiChatActivity(ChatMessage chatMessage, SeekBar seekBar, TextView textView, TextView textView2, TextView textView3, View view) {
        toggleVoicePlayback(chatMessage, seekBar, textView, textView2, textView3);
    }

    /* JADX INFO: renamed from: lambda$buildBubble$19$com-jarvis-meshchat-ui-ChatActivity, reason: not valid java name */
    /* synthetic */ void m120lambda$buildBubble$19$comjarvismeshchatuiChatActivity(ChatMessage chatMessage, View view) {
        final String str = chatMessage.mediaName;
        new AlertDialog.Builder(this).setTitle("📍 Offline Location").setMessage(str).setPositiveButton("Open in Maps", new DialogInterface.OnClickListener() { // from class: com.jarvis.meshchat.ui.ChatActivity.58
            @Override // android.content.DialogInterface.OnClickListener
            public final void onClick(DialogInterface dialogInterface, int i) {
                ChatActivity.this.m118lambda$buildBubble$17$comjarvismeshchatuiChatActivity(str, dialogInterface, i);
            }
        }).setNeutralButton("Copy Coords", new DialogInterface.OnClickListener() { // from class: com.jarvis.meshchat.ui.ChatActivity.59
            @Override // android.content.DialogInterface.OnClickListener
            public final void onClick(DialogInterface dialogInterface, int i) {
                ChatActivity.this.m119lambda$buildBubble$18$comjarvismeshchatuiChatActivity(str, dialogInterface, i);
            }
        }).setNegativeButton("Close", (DialogInterface.OnClickListener) null).show();
    }

    /* JADX INFO: renamed from: lambda$buildBubble$17$com-jarvis-meshchat-ui-ChatActivity, reason: not valid java name */
    /* synthetic */ void m118lambda$buildBubble$17$comjarvismeshchatuiChatActivity(String str, DialogInterface dialogInterface, int i) {
        try {
            startActivity(new Intent("android.intent.action.VIEW", Uri.parse("geo:" + str + "?q=" + str)));
        } catch (Exception e) {
            Toast.makeText(this, "No map app installed", 0).show();
        }
    }

    /* JADX INFO: renamed from: lambda$buildBubble$18$com-jarvis-meshchat-ui-ChatActivity, reason: not valid java name */
    /* synthetic */ void m119lambda$buildBubble$18$comjarvismeshchatuiChatActivity(String str, DialogInterface dialogInterface, int i) {
        ClipboardManager clipboardManager = (ClipboardManager) getSystemService("clipboard");
        if (clipboardManager != null) {
            clipboardManager.setPrimaryClip(ClipData.newPlainText("gps", str));
        }
        Toast.makeText(this, "Coordinates copied!", 0).show();
    }

    /* JADX INFO: renamed from: lambda$buildBubble$20$com-jarvis-meshchat-ui-ChatActivity, reason: not valid java name */
    /* synthetic */ void m121lambda$buildBubble$20$comjarvismeshchatuiChatActivity(ChatMessage chatMessage, View view) {
        String str;
        File file = new File(chatMessage.mediaPath);
        if (file.exists() && UiUtils.saveToDownloads(this, file, chatMessage.mediaName)) {
            str = "Saved to Downloads/DoomChat/" + chatMessage.mediaName;
        } else {
            str = "Could not save file";
        }
        Toast.makeText(this, str, 1).show();
    }

    /* JADX INFO: renamed from: lambda$buildBubble$21$com-jarvis-meshchat-ui-ChatActivity, reason: not valid java name */
    /* synthetic */ boolean m122lambda$buildBubble$21$comjarvismeshchatuiChatActivity(ChatMessage chatMessage, View view) {
        showMessageActions(chatMessage);
        return true;
    }

    private void showMessageActions(final ChatMessage chatMessage) {
        String[] strArr;
        final boolean z = ((!ChatMessage.KIND_VOICE.equals(chatMessage.kind) && !ChatMessage.KIND_IMAGE.equals(chatMessage.kind) && !ChatMessage.KIND_FILE.equals(chatMessage.kind)) || chatMessage.mediaPath == null || chatMessage.mediaPath.isEmpty()) ? false : true;
        if (z) {
            strArr = chatMessage.outgoing
                    ? new String[]{"👍 React", "❤️ React", "🔥 React", "😂 React", chatMessage.pinned ? "Unpin Message" : "⭐ Pin Message", "↩ Reply", "💾 Save to Downloads", "Delete Locally"}
                    : new String[]{"👍 React", "❤️ React", "🔥 React", "😂 React", chatMessage.pinned ? "Unpin Message" : "⭐ Pin Message", "↩ Reply", "💾 Save to Downloads", "Delete Locally", "🚩 Report Message"};
        } else {
            strArr = chatMessage.outgoing
                    ? new String[]{"👍 React", "❤️ React", "🔥 React", "😂 React", chatMessage.pinned ? "Unpin Message" : "⭐ Pin Message", "↩ Reply", "Copy Text", "Delete Locally"}
                    : new String[]{"👍 React", "❤️ React", "🔥 React", "😂 React", chatMessage.pinned ? "Unpin Message" : "⭐ Pin Message", "↩ Reply", "Copy Text", "Delete Locally", "🚩 Report Message"};
        }
        new AlertDialog.Builder(this).setItems(strArr, new DialogInterface.OnClickListener() { // from class: com.jarvis.meshchat.ui.ChatActivity.41
            @Override // android.content.DialogInterface.OnClickListener
            public final void onClick(DialogInterface dialogInterface, int i) {
                ChatActivity.this.m157lambda$showMessageActions$22$comjarvismeshchatuiChatActivity(chatMessage, z, dialogInterface, i);
            }
        }).show();
    }

    /* JADX INFO: renamed from: lambda$showMessageActions$22$com-jarvis-meshchat-ui-ChatActivity, reason: not valid java name */
    /* synthetic */ void m157lambda$showMessageActions$22$comjarvismeshchatuiChatActivity(ChatMessage chatMessage, boolean z, DialogInterface dialogInterface, int i) {
        boolean z2 = false;
        switch (i) {
            case ChatMessage.STATUS_PENDING /* 0 */:
                this.app.router.sendReaction(this.convId, chatMessage.id, "👍");
                break;
            case ChatMessage.STATUS_SENT /* 1 */:
                this.app.router.sendReaction(this.convId, chatMessage.id, "❤️");
                break;
            case ChatMessage.STATUS_DELIVERED /* 2 */:
                this.app.router.sendReaction(this.convId, chatMessage.id, "🔥");
                break;
            case ChatMessage.STATUS_READ /* 3 */:
                this.app.router.sendReaction(this.convId, chatMessage.id, "😂");
                break;
            case 4:
                Toast.makeText(this, this.app.db.togglePinMessage(chatMessage.id) ? "Pinned!" : "Unpinned", 0).show();
                reloadMessages();
                break;
            case MeshPacket.DEFAULT_TTL /* 5 */:
                this.pendingReply = chatMessage.senderName + ": " + chatMessage.text;
                this.replyPreview.setText("↩ Replying to: " + this.pendingReply + "  (tap to cancel)");
                this.replyPreview.setVisibility(0);
                break;
            case 6:
                if (z) {
                    File file = new File(chatMessage.mediaPath);
                    if (file.exists() && UiUtils.saveToDownloads(this, file, chatMessage.mediaName)) {
                        z2 = true;
                    }
                    Toast.makeText(this, z2 ? "Saved to Downloads/DoomChat/" + chatMessage.mediaName : "Save failed", 1).show();
                } else {
                    ClipboardManager clipboardManager = (ClipboardManager) getSystemService("clipboard");
                    if (clipboardManager != null) {
                        clipboardManager.setPrimaryClip(ClipData.newPlainText("msg", chatMessage.text));
                    }
                    Toast.makeText(this, "Copied!", 0).show();
                }
                break;
            case 7:
                this.app.db.deleteMessage(chatMessage.id);
                reloadMessages();
                break;
            case 8:
                SafetyHelper.showReportDialog(
                        this, chatMessage.senderId, chatMessage.senderName,
                        this.convId, chatMessage.id, chatMessage.text, this::updateHeaderSubtitle);
                break;
        }
    }

    private void showImageDialog(final File file, final String str) {
        ImageView imageView = new ImageView(this);
        imageView.setImageBitmap(UiUtils.decodeSampledFile(file, 1440));
        imageView.setAdjustViewBounds(true);
        new AlertDialog.Builder(this).setTitle(str).setView(imageView).setPositiveButton("Save to Downloads", new DialogInterface.OnClickListener() { // from class: com.jarvis.meshchat.ui.ChatActivity.47
            @Override // android.content.DialogInterface.OnClickListener
            public final void onClick(DialogInterface dialogInterface, int i) {
                ChatActivity.this.m156lambda$showImageDialog$23$comjarvismeshchatuiChatActivity(file, str, dialogInterface, i);
            }
        }).setNegativeButton("Close", (DialogInterface.OnClickListener) null).show();
    }

    /* JADX INFO: renamed from: lambda$showImageDialog$23$com-jarvis-meshchat-ui-ChatActivity, reason: not valid java name */
    /* synthetic */ void m156lambda$showImageDialog$23$comjarvismeshchatuiChatActivity(File file, String str, DialogInterface dialogInterface, int i) {
        Toast.makeText(this, UiUtils.saveToDownloads(this, file, str) ? "Saved to Downloads/DoomChat/" + str : "Save failed", 0).show();
    }

    private void showAttachMenu() {
        final Dialog dialog = new Dialog(this);
        dialog.requestWindowFeature(1);
        LinearLayout linearLayout = new LinearLayout(this);
        linearLayout.setOrientation(1);
        linearLayout.setPadding(UiUtils.dp(this, 16.0f), UiUtils.dp(this, 12.0f), UiUtils.dp(this, 16.0f), UiUtils.dp(this, 22.0f));
        GradientDrawable gradientDrawable = new GradientDrawable();
        gradientDrawable.setColor(this.theme.surface);
        float fDp = UiUtils.dp(this, 22.0f);
        gradientDrawable.setCornerRadii(new float[]{fDp, fDp, fDp, fDp, 0.0f, 0.0f, 0.0f, 0.0f});
        linearLayout.setBackground(gradientDrawable);
        View view = new View(this);
        view.setBackground(UiUtils.roundRect(this.theme.divider, 4.0f, this));
        LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(UiUtils.dp(this, 40.0f), UiUtils.dp(this, 4.0f));
        layoutParams.gravity = 1;
        layoutParams.bottomMargin = UiUtils.dp(this, 16.0f);
        linearLayout.addView(view, layoutParams);
        LinearLayout linearLayout2 = new LinearLayout(this);
        linearLayout2.setOrientation(0);
        linearLayout2.addView(makeSheetBtn(R.drawable.ic_gallery, "#2563EB", "Gallery", new Runnable() { // from class: com.jarvis.meshchat.ui.ChatActivity.29
            @Override // java.lang.Runnable
            public final void run() {
                ChatActivity.this.m141lambda$showAttachMenu$24$comjarvismeshchatuiChatActivity(dialog);
            }
        }));
        linearLayout2.addView(makeSheetBtn(R.drawable.ic_camera, "#EC4899", "Camera", new Runnable() { // from class: com.jarvis.meshchat.ui.ChatActivity.30
            @Override // java.lang.Runnable
            public final void run() {
                ChatActivity.this.m142lambda$showAttachMenu$25$comjarvismeshchatuiChatActivity(dialog);
            }
        }));
        linearLayout2.addView(makeSheetBtn(R.drawable.ic_location, "#10B981", "Location", new Runnable() { // from class: com.jarvis.meshchat.ui.ChatActivity.31
            @Override // java.lang.Runnable
            public final void run() {
                ChatActivity.this.m143lambda$showAttachMenu$26$comjarvismeshchatuiChatActivity(dialog);
            }
        }));
        linearLayout2.addView(makeSheetBtn(R.drawable.ic_contact, "#06B6D4", "Contact", new Runnable() { // from class: com.jarvis.meshchat.ui.ChatActivity.32
            @Override // java.lang.Runnable
            public final void run() {
                ChatActivity.this.m144lambda$showAttachMenu$27$comjarvismeshchatuiChatActivity(dialog);
            }
        }));
        linearLayout.addView(linearLayout2);
        linearLayout.addView(new View(this), new LinearLayout.LayoutParams(1, UiUtils.dp(this, 14.0f)));
        LinearLayout linearLayout3 = new LinearLayout(this);
        linearLayout3.setOrientation(0);
        linearLayout3.addView(makeSheetBtn(R.drawable.ic_doc, "#7C3AED", "Document", new Runnable() { // from class: com.jarvis.meshchat.ui.ChatActivity.33
            @Override // java.lang.Runnable
            public final void run() {
                ChatActivity.this.m145lambda$showAttachMenu$28$comjarvismeshchatuiChatActivity(dialog);
            }
        }));
        linearLayout3.addView(makeSheetBtn(R.drawable.ic_poll, "#F59E0B", "Poll", new Runnable() { // from class: com.jarvis.meshchat.ui.ChatActivity.34
            @Override // java.lang.Runnable
            public final void run() {
                ChatActivity.this.m146lambda$showAttachMenu$29$comjarvismeshchatuiChatActivity(dialog);
            }
        }));
        linearLayout3.addView(makeSheetBtn(R.drawable.ic_event, "#EF4444", "Event", new Runnable() { // from class: com.jarvis.meshchat.ui.ChatActivity.35
            @Override // java.lang.Runnable
            public final void run() {
                ChatActivity.this.m147lambda$showAttachMenu$30$comjarvismeshchatuiChatActivity(dialog);
            }
        }));
        linearLayout3.addView(makeSheetBtn(R.drawable.ic_mic, "#14B8A6", "Voice", new Runnable() { // from class: com.jarvis.meshchat.ui.ChatActivity.36
            @Override // java.lang.Runnable
            public final void run() {
                ChatActivity.this.m148lambda$showAttachMenu$31$comjarvismeshchatuiChatActivity(dialog);
            }
        }));
        linearLayout.addView(linearLayout3);
        dialog.setContentView(linearLayout);
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(0));
            window.setGravity(80);
            window.setLayout(-1, -2);
        }
        dialog.show();
    }

    /* JADX INFO: renamed from: lambda$showAttachMenu$24$com-jarvis-meshchat-ui-ChatActivity, reason: not valid java name */
    /* synthetic */ void m141lambda$showAttachMenu$24$comjarvismeshchatuiChatActivity(Dialog dialog) {
        dialog.dismiss();
        Intent intent = new Intent("android.intent.action.OPEN_DOCUMENT");
        intent.addCategory("android.intent.category.OPENABLE");
        intent.setType("image/*");
        startActivityForResult(intent, REQ_PICK_IMAGE);
    }

    /* JADX INFO: renamed from: lambda$showAttachMenu$25$com-jarvis-meshchat-ui-ChatActivity, reason: not valid java name */
    /* synthetic */ void m142lambda$showAttachMenu$25$comjarvismeshchatuiChatActivity(Dialog dialog) {
        dialog.dismiss();
        openCameraCapture();
    }

    /* JADX INFO: renamed from: lambda$showAttachMenu$26$com-jarvis-meshchat-ui-ChatActivity, reason: not valid java name */
    /* synthetic */ void m143lambda$showAttachMenu$26$comjarvismeshchatuiChatActivity(Dialog dialog) {
        dialog.dismiss();
        shareOfflineLocation();
    }

    /* JADX INFO: renamed from: lambda$showAttachMenu$27$com-jarvis-meshchat-ui-ChatActivity, reason: not valid java name */
    /* synthetic */ void m144lambda$showAttachMenu$27$comjarvismeshchatuiChatActivity(Dialog dialog) {
        dialog.dismiss();
        showShareContactDialog();
    }

    /* JADX INFO: renamed from: lambda$showAttachMenu$28$com-jarvis-meshchat-ui-ChatActivity, reason: not valid java name */
    /* synthetic */ void m145lambda$showAttachMenu$28$comjarvismeshchatuiChatActivity(Dialog dialog) {
        dialog.dismiss();
        Intent intent = new Intent("android.intent.action.OPEN_DOCUMENT");
        intent.addCategory("android.intent.category.OPENABLE");
        intent.setType("*/*");
        startActivityForResult(intent, REQ_PICK_FILE);
    }

    /* JADX INFO: renamed from: lambda$showAttachMenu$29$com-jarvis-meshchat-ui-ChatActivity, reason: not valid java name */
    /* synthetic */ void m146lambda$showAttachMenu$29$comjarvismeshchatuiChatActivity(Dialog dialog) {
        dialog.dismiss();
        showCreatePollDialog();
    }

    /* JADX INFO: renamed from: lambda$showAttachMenu$30$com-jarvis-meshchat-ui-ChatActivity, reason: not valid java name */
    /* synthetic */ void m147lambda$showAttachMenu$30$comjarvismeshchatuiChatActivity(Dialog dialog) {
        dialog.dismiss();
        showCreateEventDialog();
    }

    /* JADX INFO: renamed from: lambda$showAttachMenu$31$com-jarvis-meshchat-ui-ChatActivity, reason: not valid java name */
    /* synthetic */ void m148lambda$showAttachMenu$31$comjarvismeshchatuiChatActivity(Dialog dialog) {
        dialog.dismiss();
        startVoiceNoteFlow();
    }

    private View makeSheetBtn(int i, String str, String str2, final Runnable runnable) {
        LinearLayout linearLayout = new LinearLayout(this);
        linearLayout.setOrientation(1);
        linearLayout.setGravity(17);
        linearLayout.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1.0f));
        linearLayout.setPadding(UiUtils.dp(this, 4.0f), UiUtils.dp(this, 4.0f), UiUtils.dp(this, 4.0f), UiUtils.dp(this, 4.0f));
        ImageView imageView = new ImageView(this);
        imageView.setImageResource(i);
        int color = Color.parseColor(str);
        imageView.setColorFilter(color);
        imageView.setPadding(UiUtils.dp(this, 16.0f), UiUtils.dp(this, 14.0f), UiUtils.dp(this, 16.0f), UiUtils.dp(this, 14.0f));
        imageView.setBackground(UiUtils.roundRectStroke(this.theme.card, adjustAlpha(color, 0.35f), 1.2f, 18.0f, this));
        linearLayout.addView(imageView, new LinearLayout.LayoutParams(UiUtils.dp(this, 64.0f), UiUtils.dp(this, 56.0f)));
        TextView textView = new TextView(this);
        textView.setText(str2);
        textView.setTextColor(this.theme.textPrimary);
        textView.setTextSize(12.0f);
        textView.setTypeface(null, 1);
        textView.setGravity(17);
        textView.setPadding(0, UiUtils.dp(this, 6.0f), 0, 0);
        linearLayout.addView(textView);
        linearLayout.setOnClickListener(new View.OnClickListener() { // from class: com.jarvis.meshchat.ui.ChatActivity.60
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                runnable.run();
            }
        });
        return linearLayout;
    }

    private void openCameraCapture() {
        if (checkSelfPermission("android.permission.CAMERA") != 0) {
            requestPermissions(new String[]{"android.permission.CAMERA"}, REQ_PERM_CAMERA);
            return;
        }
        try {
            Intent intent = new Intent("android.media.action.IMAGE_CAPTURE");
            this.pendingCameraUri = null;
            if (Build.VERSION.SDK_INT >= 29) {
                ContentValues contentValues = new ContentValues();
                contentValues.put("_display_name", "doomchat_" + System.currentTimeMillis() + ".jpg");
                contentValues.put("mime_type", "image/jpeg");
                contentValues.put("relative_path", Environment.DIRECTORY_PICTURES + "/DoomChat");
                this.pendingCameraUri = getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, contentValues);
                if (this.pendingCameraUri != null) {
                    intent.putExtra("output", this.pendingCameraUri);
                }
            }
            startActivityForResult(intent, REQ_CAPTURE_PHOTO);
        } catch (Exception e) {
            Toast.makeText(this, "Camera launch failed: " + e.getMessage(), 0).show();
        }
    }

    private void showShareContactDialog() {
        final List<Peer> peersList = this.app.router.getPeersList();
        String[] strArr = new String[peersList.size() + 1];
        int i = 0;
        strArr[0] = "Share My Card (" + this.app.prefs.getNickname() + " • " + this.app.prefs.getNodeId() + ")";
        while (i < peersList.size()) {
            Peer peer = peersList.get(i);
            i++;
            strArr[i] = peer.nickname + " • " + peer.nodeId;
        }
        new AlertDialog.Builder(this).setTitle("👤 Share DoomChat Contact").setItems(strArr, new DialogInterface.OnClickListener() { // from class: com.jarvis.meshchat.ui.ChatActivity.40
            @Override // android.content.DialogInterface.OnClickListener
            public final void onClick(DialogInterface dialogInterface, int i2) {
                ChatActivity.this.m158xbbfe9ed1(peersList, dialogInterface, i2);
            }
        }).show();
    }

    /* JADX INFO: renamed from: lambda$showShareContactDialog$33$com-jarvis-meshchat-ui-ChatActivity, reason: not valid java name */
    /* synthetic */ void m158xbbfe9ed1(List list, DialogInterface dialogInterface, int i) {
        try {
            JSONObject jSONObject = new JSONObject();
            if (i == 0) {
                jSONObject.put("ct", 1);
                jSONObject.put("name", this.app.prefs.getNickname());
                jSONObject.put("id", this.app.prefs.getNodeId());
                jSONObject.put("fp", this.app.crypto.getMyFingerprint());
            } else {
                Peer peer = (Peer) list.get(i - 1);
                jSONObject.put("ct", 1);
                jSONObject.put("name", peer.nickname);
                jSONObject.put("id", peer.nodeId);
                jSONObject.put("fp", peer.fingerprint == null ? "" : peer.fingerprint);
            }
            this.app.router.sendStructuredMessage(this.convId, ChatMessage.KIND_CONTACT, "👤 Contact: " + jSONObject.getString("name") + " (" + jSONObject.getString("id") + ")", jSONObject);
        } catch (Exception e) {
        }
    }

    private void showCreatePollDialog() {
        LinearLayout linearLayout = new LinearLayout(this);
        linearLayout.setOrientation(1);
        final EditText editTextMakeStyledField = makeStyledField(Lang.tr("Ask a question...", "सवाल लिखें..."));
        final EditText editTextMakeStyledField2 = makeStyledField(Lang.tr("Option 1", "विकल्प 1"));
        final EditText editTextMakeStyledField3 = makeStyledField(Lang.tr("Option 2", "विकल्प 2"));
        final EditText editTextMakeStyledField4 = makeStyledField(Lang.tr("Option 3 (optional)", "विकल्प 3 (वैकल्पिक)"));
        final EditText editTextMakeStyledField5 = makeStyledField(Lang.tr("Option 4 (optional)", "विकल्प 4 (वैकल्पिक)"));
        addField(linearLayout, editTextMakeStyledField);
        addField(linearLayout, editTextMakeStyledField2);
        addField(linearLayout, editTextMakeStyledField3);
        addField(linearLayout, editTextMakeStyledField4);
        addField(linearLayout, editTextMakeStyledField5);
        ModernSheet.showCustomSheet(this, this.theme, Lang.tr("📊 Create Offline Poll", "📊 ऑफ़लाइन पोल बनाएं"), linearLayout, Lang.tr("Send Poll", "पोल भेजें"), Color.parseColor("#F59E0B"), -1, new Runnable() { // from class: com.jarvis.meshchat.ui.ChatActivity.20
            @Override // java.lang.Runnable
            public final void run() {
                ChatActivity.this.m155xad2bfa78(editTextMakeStyledField, editTextMakeStyledField2, editTextMakeStyledField3, editTextMakeStyledField4, editTextMakeStyledField5);
            }
        });
    }

    /* JADX WARN: Type inference fix 'apply assigned field type' failed
    java.lang.UnsupportedOperationException: ArgType.getObject(), call class: class jadx.core.dex.instructions.args.ArgType$UnknownArg
    	at jadx.core.dex.instructions.args.ArgType.getObject(ArgType.java:596)
    	at jadx.core.dex.attributes.nodes.ClassTypeVarsAttr.getTypeVarsMapFor(ClassTypeVarsAttr.java:35)
    	at jadx.core.dex.nodes.utils.TypeUtils.replaceClassGenerics(TypeUtils.java:177)
    	at jadx.core.dex.visitors.typeinference.FixTypesVisitor.insertExplicitUseCast(FixTypesVisitor.java:397)
    	at jadx.core.dex.visitors.typeinference.FixTypesVisitor.tryFieldTypeWithNewCasts(FixTypesVisitor.java:359)
    	at jadx.core.dex.visitors.typeinference.FixTypesVisitor.applyFieldType(FixTypesVisitor.java:309)
    	at jadx.core.dex.visitors.typeinference.FixTypesVisitor.visit(FixTypesVisitor.java:94)
     */
    /* JADX INFO: renamed from: lambda$showCreatePollDialog$34$com-jarvis-meshchat-ui-ChatActivity, reason: not valid java name */
    /* synthetic */ void m155xad2bfa78(EditText editText, EditText editText2, EditText editText3, EditText editText4, EditText editText5) {
        String strTrim = editText.getText().toString().trim();
        JSONArray jSONArray = new JSONArray();
        EditText[] editTextArr = {editText2, editText3, editText4, editText5};
        for (int i = 0; i < 4; i++) {
            String strTrim2 = editTextArr[i].getText().toString().trim();
            if (!strTrim2.isEmpty()) {
                jSONArray.put(strTrim2);
            }
        }
        if (strTrim.isEmpty() || jSONArray.length() < 2) {
            Toast.makeText(this, Lang.tr("Enter a question and at least 2 options", "सवाल और कम से कम 2 विकल्प डालें"), 0).show();
            return;
        }
        try {
            JSONObject jSONObject = new JSONObject();
            jSONObject.put("poll", 1);
            jSONObject.put("q", strTrim);
            jSONObject.put("opts", jSONArray);
            jSONObject.put("votes", new JSONObject());
            this.app.router.sendStructuredMessage(this.convId, ChatMessage.KIND_POLL, "📊 " + strTrim, jSONObject);
        } catch (Exception e) {
        }
    }

    private void showCreateEventDialog() {
        LinearLayout linearLayout = new LinearLayout(this);
        linearLayout.setOrientation(1);
        final EditText editTextMakeStyledField = makeStyledField(Lang.tr("Event title (e.g. Meetup at Gate 2)", "इवेंट का नाम (जैसे गेट 2 पर मीटअप)"));
        final EditText editTextMakeStyledField2 = makeStyledField(Lang.tr("Date & Time (e.g. Today, 6:30 PM)", "तारीख और समय"));
        final EditText editTextMakeStyledField3 = makeStyledField(Lang.tr("Place (optional)", "जगह (वैकल्पिक)"));
        addField(linearLayout, editTextMakeStyledField);
        addField(linearLayout, editTextMakeStyledField2);
        addField(linearLayout, editTextMakeStyledField3);
        ModernSheet.showCustomSheet(this, this.theme, Lang.tr("📅 Share Offline Event", "📅 ऑफ़लाइन इवेंट शेयर करें"), linearLayout, Lang.tr("Share Event", "इवेंट भेजें"), Color.parseColor("#EF4444"), -1, new Runnable() { // from class: com.jarvis.meshchat.ui.ChatActivity.28
            @Override // java.lang.Runnable
            public final void run() {
                ChatActivity.this.m154x7319cdaa(editTextMakeStyledField, editTextMakeStyledField2, editTextMakeStyledField3);
            }
        });
    }

    /* JADX INFO: renamed from: lambda$showCreateEventDialog$35$com-jarvis-meshchat-ui-ChatActivity, reason: not valid java name */
    /* synthetic */ void m154x7319cdaa(EditText editText, EditText editText2, EditText editText3) {
        String strTrim = editText.getText().toString().trim();
        String strTrim2 = editText2.getText().toString().trim();
        String strTrim3 = editText3.getText().toString().trim();
        if (strTrim.isEmpty()) {
            Toast.makeText(this, Lang.tr("Please enter an event title", "कृपया इवेंट का नाम डालें"), 0).show();
            return;
        }
        try {
            JSONObject jSONObject = new JSONObject();
            jSONObject.put("ev", 1);
            jSONObject.put(EXTRA_TITLE, strTrim);
            jSONObject.put("when", strTrim2);
            jSONObject.put("where", strTrim3);
            this.app.router.sendStructuredMessage(this.convId, ChatMessage.KIND_EVENT, "📅 " + strTrim + (strTrim2.isEmpty() ? "" : "\n🕒 " + strTrim2) + (strTrim3.isEmpty() ? "" : "\n📍 " + strTrim3), jSONObject);
        } catch (Exception e) {
        }
    }

    private EditText makeStyledField(String str) {
        EditText editText = new EditText(this);
        editText.setHint(str);
        editText.setTextColor(this.theme.textPrimary);
        editText.setHintTextColor(this.theme.textSecondary);
        editText.setBackground(UiUtils.roundRectStroke(this.theme.card, this.theme.divider, 1.0f, 14.0f, this));
        editText.setPadding(UiUtils.dp(this, 14.0f), UiUtils.dp(this, 11.0f), UiUtils.dp(this, 14.0f), UiUtils.dp(this, 11.0f));
        return editText;
    }

    private void addField(LinearLayout linearLayout, EditText editText) {
        LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(-1, -2);
        layoutParams.bottomMargin = UiUtils.dp(this, 8.0f);
        linearLayout.addView(editText, layoutParams);
    }

    private void buildContactCard(LinearLayout linearLayout, ChatMessage chatMessage) {
        try {
            JSONObject jSONObject = new JSONObject(chatMessage.mediaName);
            final String strOptString = jSONObject.optString("name", "Peer");
            final String strOptString2 = jSONObject.optString("id", "");
            String strOptString3 = jSONObject.optString("fp", "");
            LinearLayout linearLayout2 = new LinearLayout(this);
            linearLayout2.setOrientation(0);
            linearLayout2.setGravity(16);
            linearLayout2.setPadding(UiUtils.dp(this, 10.0f), UiUtils.dp(this, 8.0f), UiUtils.dp(this, 12.0f), UiUtils.dp(this, 8.0f));
            linearLayout2.setBackground(UiUtils.roundRect(adjustAlpha(-16777216, 0.22f), 10.0f, this));
            TextView textView = new TextView(this);
            textView.setText(UiUtils.initials(strOptString));
            textView.setTextColor(-1);
            textView.setTypeface(null, 1);
            textView.setGravity(17);
            textView.setBackground(UiUtils.circle(UiUtils.avatarColor(strOptString2)));
            LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(UiUtils.dp(this, 38.0f), UiUtils.dp(this, 38.0f));
            layoutParams.rightMargin = UiUtils.dp(this, 10.0f);
            linearLayout2.addView(textView, layoutParams);
            TextView textView2 = new TextView(this);
            textView2.setText(strOptString + "\nID: " + strOptString2 + (strOptString3.isEmpty() ? "" : " • 🔒 " + strOptString3));
            textView2.setTextColor(-1);
            textView2.setTextSize(this.fontScale * 12.5f);
            linearLayout2.addView(textView2);
            linearLayout2.setOnClickListener(new View.OnClickListener() { // from class: com.jarvis.meshchat.ui.ChatActivity.37
                @Override // android.view.View.OnClickListener
                public final void onClick(View view) {
                    ChatActivity.this.m123lambda$buildContactCard$36$comjarvismeshchatuiChatActivity(strOptString2, strOptString, view);
                }
            });
            linearLayout.addView(linearLayout2);
        } catch (Exception e) {
            TextView textView3 = new TextView(this);
            textView3.setText(chatMessage.text);
            textView3.setTextColor(-1);
            linearLayout.addView(textView3);
        }
    }

    /* JADX INFO: renamed from: lambda$buildContactCard$36$com-jarvis-meshchat-ui-ChatActivity, reason: not valid java name */
    /* synthetic */ void m123lambda$buildContactCard$36$comjarvismeshchatuiChatActivity(String str, String str2, View view) {
        if (!str.isEmpty() && !str.equals(this.app.prefs.getNodeId())) {
            Peer peer = this.app.router.getPeer(str);
            if (peer != null && "LOCKED".equals(peer.privacyMode) && !peer.authorized) {
                Toast.makeText(this, Lang.tr("This peer's network is locked — unlock them in Peers tab first.", "इस पीयर का नेटवर्क लॉक है — पहले पीयर टैब से अनलॉक करें।"), 1).show();
                return;
            }
            Intent intent = new Intent(this, (Class<?>) ChatActivity.class);
            intent.putExtra(EXTRA_CONV_ID, "dm:" + str);
            intent.putExtra(EXTRA_TITLE, str2);
            startActivity(intent);
            return;
        }
        Toast.makeText(this, "This is your own contact card!", 0).show();
    }

    private void buildPollCard(LinearLayout linearLayout, final ChatMessage chatMessage) {
        int i;
        int i2;
        try {
            JSONObject jSONObject = new JSONObject(chatMessage.mediaName);
            String strOptString = jSONObject.optString("q", "Poll");
            JSONArray jSONArrayOptJSONArray = jSONObject.optJSONArray("opts");
            JSONObject jSONObjectOptJSONObject = jSONObject.optJSONObject("votes");
            if (jSONArrayOptJSONArray == null) {
                return;
            }
            int length = jSONArrayOptJSONArray.length();
            int[] iArr = new int[length];
            String nodeId = this.app.prefs.getNodeId();
            if (jSONObjectOptJSONObject == null) {
                i = -1;
                i2 = 0;
            } else {
                Iterator<String> itKeys = jSONObjectOptJSONObject.keys();
                i = -1;
                i2 = 0;
                while (itKeys.hasNext()) {
                    String next = itKeys.next();
                    int iOptInt = jSONObjectOptJSONObject.optInt(next, -1);
                    if (iOptInt >= 0 && iOptInt < length) {
                        iArr[iOptInt] = iArr[iOptInt] + 1;
                        i2++;
                        if (nodeId.equals(next)) {
                            i = iOptInt;
                        }
                    }
                }
            }
            LinearLayout linearLayout2 = new LinearLayout(this);
            linearLayout2.setOrientation(1);
            linearLayout2.setPadding(UiUtils.dp(this, 10.0f), UiUtils.dp(this, 8.0f), UiUtils.dp(this, 10.0f), UiUtils.dp(this, 8.0f));
            linearLayout2.setBackground(UiUtils.roundRect(adjustAlpha(-16777216, 0.22f), 10.0f, this));
            linearLayout2.setMinimumWidth(UiUtils.dp(this, 210.0f));
            TextView textView = new TextView(this);
            textView.setText("📊 " + strOptString);
            textView.setTextColor(-1);
            textView.setTextSize(this.fontScale * 14.0f);
            textView.setTypeface(null, 1);
            int i3 = 0;
            textView.setPadding(0, 0, 0, UiUtils.dp(this, 6.0f));
            linearLayout2.addView(textView);
            int i4 = 0;
            while (i4 < jSONArrayOptJSONArray.length()) {
                final int optionIndex = i4;
                String strOptString2 = jSONArrayOptJSONArray.optString(i4, "Option");
                int iRound = i2 == 0 ? i3 : Math.round((iArr[i4] * 100.0f) / i2);
                int i5 = i == i4 ? 1 : i3;
                TextView textView2 = new TextView(this);
                textView2.setText((i5 != 0 ? "✓ " : "○ ") + strOptString2 + "   (" + iArr[i4] + " • " + iRound + "%)");
                textView2.setTextColor(-1);
                textView2.setTextSize(this.fontScale * 12.5f);
                textView2.setPadding(UiUtils.dp(this, 10.0f), UiUtils.dp(this, 7.0f), UiUtils.dp(this, 10.0f), UiUtils.dp(this, 7.0f));
                textView2.setBackground(UiUtils.roundRect(i5 != 0 ? adjustAlpha(this.theme.accent, 0.55f) : adjustAlpha(-1, 0.12f), 8.0f, this));
                LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(-1, -2);
                layoutParams.bottomMargin = UiUtils.dp(this, 5.0f);
                textView2.setOnClickListener(new View.OnClickListener() { // from class: com.jarvis.meshchat.ui.ChatActivity.18
                    @Override // android.view.View.OnClickListener
                    public final void onClick(View view) {
                        ChatActivity.this.m125lambda$buildPollCard$37$comjarvismeshchatuiChatActivity(chatMessage, optionIndex, view);
                    }
                });
                linearLayout2.addView(textView2, layoutParams);
                i4++;
                i3 = 0;
            }
            TextView textView3 = new TextView(this);
            textView3.setText(i2 + " vote" + (i2 == 1 ? "" : "s") + " • Tap option to vote");
            textView3.setTextColor(Color.parseColor("#CBD5E1"));
            textView3.setTextSize(10.5f);
            linearLayout2.addView(textView3);
            linearLayout.addView(linearLayout2);
        } catch (Exception e) {
            TextView textView4 = new TextView(this);
            textView4.setText(chatMessage.text);
            textView4.setTextColor(-1);
            linearLayout.addView(textView4);
        }
    }

    /* JADX INFO: renamed from: lambda$buildPollCard$37$com-jarvis-meshchat-ui-ChatActivity, reason: not valid java name */
    /* synthetic */ void m125lambda$buildPollCard$37$comjarvismeshchatuiChatActivity(ChatMessage chatMessage, int i, View view) {
        this.app.router.sendPollVote(this.convId, chatMessage.id, i);
    }

    private void buildEventCard(LinearLayout linearLayout, final ChatMessage chatMessage) {
        TextView textView = new TextView(this);
        textView.setText(chatMessage.text + "\n\nTap to copy event details");
        textView.setTextColor(-1);
        textView.setTextSize(this.fontScale * 13.0f);
        textView.setPadding(UiUtils.dp(this, 10.0f), UiUtils.dp(this, 8.0f), UiUtils.dp(this, 10.0f), UiUtils.dp(this, 8.0f));
        textView.setBackground(UiUtils.roundRect(adjustAlpha(Color.parseColor("#EF4444"), 0.35f), 10.0f, this));
        textView.setOnClickListener(new View.OnClickListener() { // from class: com.jarvis.meshchat.ui.ChatActivity.22
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                ChatActivity.this.m124lambda$buildEventCard$38$comjarvismeshchatuiChatActivity(chatMessage, view);
            }
        });
        linearLayout.addView(textView);
    }

    /* JADX INFO: renamed from: lambda$buildEventCard$38$com-jarvis-meshchat-ui-ChatActivity, reason: not valid java name */
    /* synthetic */ void m124lambda$buildEventCard$38$comjarvismeshchatuiChatActivity(ChatMessage chatMessage, View view) {
        ClipboardManager clipboardManager = (ClipboardManager) getSystemService("clipboard");
        if (clipboardManager != null) {
            clipboardManager.setPrimaryClip(ClipData.newPlainText("event", chatMessage.text));
        }
        Toast.makeText(this, "Event details copied!", 0).show();
    }

    private void startDirectCall(boolean z) {
        String strTr;
        String strSubstring = this.convId.substring(3);
        String lanIpForPeer = this.app.router.getLanIpForPeer(strSubstring);
        if (lanIpForPeer == null || lanIpForPeer.isEmpty()) {
            if (z) {
                strTr = Lang.tr("Both phones must be on the same offline Hotspot or Wi-Fi for live video calls.", "लाइव वीडियो कॉल के लिए दोनों फोन एक ही ऑफ़लाइन हॉटस्पॉट या वाई-फाई से जुड़े होने चाहिए।");
            } else {
                strTr = Lang.tr("Both phones must be on the same offline Hotspot or Wi-Fi for live voice calls.", "लाइव वॉइस कॉल के लिए दोनों फोन एक ही ऑफ़लाइन हॉटस्पॉट या वाई-फाई से जुड़े होने चाहिए।");
            }
            Toast.makeText(this, strTr, 1).show();
            return;
        }
        CallActivity.launchOutgoing(this, strSubstring, this.chatTitle, lanIpForPeer, "c_" + System.currentTimeMillis(), z);
    }

    private void showChatMenu() {
        String str;
        String str2;
        String strTr;
        String str3;
        String str4;
        String str5;
        String str6;
        final boolean zIsChatLocked = this.app.prefs.isChatLocked(this.convId);
        ArrayList arrayList = new ArrayList();
        if (this.activeSearchQuery.isEmpty()) {
            str = "Search Messages";
            str2 = "मैसेज खोजें";
        } else {
            str = "Clear Search";
            str2 = "खोज हटाएं";
        }
        String strTr2 = Lang.tr(str, str2);
        if (this.activeSearchQuery.isEmpty()) {
            strTr = Lang.tr("Find text or sender in offline history", "ऑफ़लाइन इतिहास में संदेश खोजें");
        } else {
            strTr = "\"" + this.activeSearchQuery + "\"";
        }
        arrayList.add(new ModernSheet.Option("🔍", strTr2, strTr, "", this.theme.accent, false, new Runnable() { // from class: com.jarvis.meshchat.ui.ChatActivity.23
            @Override // java.lang.Runnable
            public final void run() {
                ChatActivity.this.m150lambda$showChatMenu$40$comjarvismeshchatuiChatActivity();
            }
        }));
        String str7 = zIsChatLocked ? "🔓" : "🔒";
        if (zIsChatLocked) {
            str3 = "Unlock This Chat";
            str4 = "चैट अनलॉक करें";
        } else {
            str3 = "Lock This Chat";
            str4 = "चैट लॉक करें";
        }
        String strTr3 = Lang.tr(str3, str4);
        if (zIsChatLocked) {
            str5 = "Move back to main chat list";
            str6 = "मुख्य चैट सूची में वापस लाएं";
        } else {
            str5 = "Hide chat behind PIN / Fingerprint";
            str6 = "पिन या फ़िंगरप्रिंट से चैट छिपाएं";
        }
        arrayList.add(new ModernSheet.Option(str7, strTr3, Lang.tr(str5, str6), "", Color.parseColor("#8B5CF6"), false, new Runnable() { // from class: com.jarvis.meshchat.ui.ChatActivity.24
            @Override // java.lang.Runnable
            public final void run() {
                ChatActivity.this.m151lambda$showChatMenu$41$comjarvismeshchatuiChatActivity(zIsChatLocked);
            }
        }));
        arrayList.add(new ModernSheet.Option("💾", Lang.tr("Export Chat (.txt)", "चैट एक्सपोर्ट (.txt)"), Lang.tr("Save full transcript to Downloads/DoomChat", "पूरी चैट Downloads/DoomChat में सेव करें"), "TXT", Color.parseColor("#10B981"), false, new Runnable() { // from class: com.jarvis.meshchat.ui.ChatActivity.25
            @Override // java.lang.Runnable
            public final void run() {
                ChatActivity.this.exportChatHistory();
            }
        }));
        arrayList.add(new ModernSheet.Option("📡", Lang.tr("Ping Mesh Network", "मेश नेटवर्क पिंग करें"), Lang.tr("Refresh nearby peer connections", "आस-पास के फोन कनेक्शन रिफ्रेश करें"), "", Color.parseColor("#0EA5E9"), false, new Runnable() { // from class: com.jarvis.meshchat.ui.ChatActivity.26
            @Override // java.lang.Runnable
            public final void run() {
                ChatActivity.this.m152lambda$showChatMenu$42$comjarvismeshchatuiChatActivity();
            }
        }));
        arrayList.add(new ModernSheet.Option("🗑", Lang.tr("Clear Chat History", "चैट इतिहास साफ़ करें"), Lang.tr("Delete all messages in this chat locally", "इस चैट के सभी संदेश हटाएं"), "", this.theme.sos, false, new Runnable() { // from class: com.jarvis.meshchat.ui.ChatActivity.27
            @Override // java.lang.Runnable
            public final void run() {
                ChatActivity.this.m153lambda$showChatMenu$43$comjarvismeshchatuiChatActivity();
            }
        }));
        if (this.convId.startsWith("dm:")) {
            final String peerId = this.convId.substring(3);
            Peer peer = this.app.router.getPeer(peerId);
            final boolean isBlocked = peer != null && peer.blocked;
            arrayList.add(new ModernSheet.Option(
                    isBlocked ? "✅" : "🚫",
                    isBlocked ? Lang.tr("Unblock Peer", "पीयर अनब्लॉक करें") : Lang.tr("Block Peer", "पीयर ब्लॉक करें"),
                    isBlocked
                            ? Lang.tr("Allow messages & calls from this peer again", "इस पीयर के मैसेज और कॉल फिर से अनुमति दें")
                            : Lang.tr("Stop messages & calls from this peer", "इस पीयर के मैसेज और कॉल रोकें"),
                    "",
                    isBlocked ? this.theme.online : this.theme.sos,
                    false,
                    new Runnable() {
                        @Override
                        public final void run() {
                            ChatActivity.this.toggleBlockFromMenu(peerId, isBlocked);
                        }
                    }));
            arrayList.add(new ModernSheet.Option(
                    "🚩",
                    Lang.tr("Report Peer", "पीयर की रिपोर्ट करें"),
                    Lang.tr("Save a safety report or report & block this peer", "सेफ़्टी रिपोर्ट सेव करें या ब्लॉक करें"),
                    "",
                    Color.parseColor("#F59E0B"),
                    false,
                    () -> SafetyHelper.showReportDialog(
                            ChatActivity.this, peerId, ChatActivity.this.chatTitle,
                            ChatActivity.this.convId, "", "", ChatActivity.this::updateHeaderSubtitle)));
        }
        ModernSheet.showOptions(this, this.theme, this.chatTitle, Lang.tr("Chat Options", "चैट विकल्प"), arrayList);
    }

    private void toggleBlockFromMenu(final String peerId, boolean isBlocked) {
        if (isBlocked) {
            this.app.router.setPeerBlocked(peerId, this.chatTitle, false);
            updateHeaderSubtitle();
            Toast.makeText(this, Lang.tr("Peer unblocked", "पीयर अनब्लॉक हो गया"), 0).show();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle(Lang.tr("Block " + this.chatTitle + "?", this.chatTitle + " को ब्लॉक करें?"))
                .setMessage(Lang.tr(
                        "Their messages, files, and calls will be blocked (SOS alerts are still allowed).",
                        "इनके मैसेज, फ़ाइलें और कॉल ब्लॉक हो जाएंगी (SOS अलर्ट फिर भी आएंगे)।"))
                .setPositiveButton(Lang.tr("Block", "ब्लॉक करें"), (d, w) -> {
                    ChatActivity.this.app.router.setPeerBlocked(peerId, ChatActivity.this.chatTitle, true);
                    ChatActivity.this.updateHeaderSubtitle();
                    Toast.makeText(ChatActivity.this, Lang.tr("Peer blocked", "पीयर ब्लॉक हो गया"), 0).show();
                })
                .setNegativeButton(Lang.tr("Cancel", "रद्द करें"), null)
                .show();
    }

    /* JADX INFO: renamed from: lambda$showChatMenu$40$com-jarvis-meshchat-ui-ChatActivity, reason: not valid java name */
    /* synthetic */ void m150lambda$showChatMenu$40$comjarvismeshchatuiChatActivity() {
        if (!this.activeSearchQuery.isEmpty()) {
            this.activeSearchQuery = "";
            reloadMessages();
            return;
        }
        LinearLayout linearLayout = new LinearLayout(this);
        linearLayout.setOrientation(1);
        final EditText editTextMakeStyledField = makeStyledField(Lang.tr("Search text or sender...", "टेक्स्ट या भेजने वाले का नाम..."));
        linearLayout.addView(editTextMakeStyledField);
        ModernSheet.showCustomSheet(this, this.theme, Lang.tr("🔍 Search Offline History", "🔍 ऑफ़लाइन इतिहास खोजें"), linearLayout, Lang.tr("Search", "खोजें"), this.theme.accent, this.theme.accentText, new Runnable() { // from class: com.jarvis.meshchat.ui.ChatActivity.39
            @Override // java.lang.Runnable
            public final void run() {
                ChatActivity.this.m149lambda$showChatMenu$39$comjarvismeshchatuiChatActivity(editTextMakeStyledField);
            }
        });
    }

    /* JADX INFO: renamed from: lambda$showChatMenu$39$com-jarvis-meshchat-ui-ChatActivity, reason: not valid java name */
    /* synthetic */ void m149lambda$showChatMenu$39$comjarvismeshchatuiChatActivity(EditText editText) {
        this.activeSearchQuery = editText.getText().toString().trim();
        reloadMessages();
    }

    /* JADX INFO: renamed from: lambda$showChatMenu$41$com-jarvis-meshchat-ui-ChatActivity, reason: not valid java name */
    /* synthetic */ void m151lambda$showChatMenu$41$comjarvismeshchatuiChatActivity(boolean z) {
        if (z) {
            this.app.prefs.setChatLocked(this.convId, false);
            Toast.makeText(this, Lang.tr("Chat unlocked!", "चैट अनलॉक हो गई!"), 0).show();
        } else {
            ChatLockHelper.ensurePinAndLock(this, this.convId, null);
        }
    }

    /* JADX INFO: renamed from: lambda$showChatMenu$42$com-jarvis-meshchat-ui-ChatActivity, reason: not valid java name */
    /* synthetic */ void m152lambda$showChatMenu$42$comjarvismeshchatuiChatActivity() {
        this.app.router.sendHelloBeacon();
        Toast.makeText(this, Lang.tr("Mesh ping sent!", "मेश पिंग भेजा गया!"), 0).show();
    }

    /* JADX INFO: renamed from: lambda$showChatMenu$43$com-jarvis-meshchat-ui-ChatActivity, reason: not valid java name */
    /* synthetic */ void m153lambda$showChatMenu$43$comjarvismeshchatuiChatActivity() {
        this.app.db.clearConversation(this.convId);
        reloadMessages();
    }

    private void startVoiceNoteFlow() {
        if (checkSelfPermission("android.permission.RECORD_AUDIO") != 0) {
            requestPermissions(new String[]{"android.permission.RECORD_AUDIO"}, REQ_PERM_AUDIO);
            return;
        }
        ArrayList arrayList = new ArrayList();
        arrayList.add(new ModernSheet.Option("⚡", Lang.tr("Ultra Compress", "अल्ट्रा कंप्रेस"), Lang.tr("Best for 2–5 min over Bluetooth (~178 KB / 5 min)", "ब्लूटूथ पर 2–5 मिनट के लिए बेस्ट (~178 KB / 5 मिनट)"), "4.75 kbps", Color.parseColor("#22C55E"), this.selectedVoiceBitrate == 4750, new Runnable() { // from class: com.jarvis.meshchat.ui.ChatActivity.44
            @Override // java.lang.Runnable
            public final void run() {
                ChatActivity.this.m159lambda$startVoiceNoteFlow$44$comjarvismeshchatuiChatActivity();
            }
        }));
        arrayList.add(new ModernSheet.Option("🎚", Lang.tr("Balanced Voice", "संतुलित आवाज़"), Lang.tr("Clear & compact for everyday chat (~277 KB / 5 min)", "साफ़ आवाज़ और छोटा साइज़ (~277 KB / 5 मिनट)"), "7.4 kbps", Color.parseColor("#38BDF8"), this.selectedVoiceBitrate == 7400, new Runnable() { // from class: com.jarvis.meshchat.ui.ChatActivity.45
            @Override // java.lang.Runnable
            public final void run() {
                ChatActivity.this.m160lambda$startVoiceNoteFlow$45$comjarvismeshchatuiChatActivity();
            }
        }));
        arrayList.add(new ModernSheet.Option("🎙", Lang.tr("Clear Speech", "क्रिस्टल साफ़ आवाज़"), Lang.tr("Best for Hotspot / Wi-Fi LAN (~458 KB / 5 min)", "हॉटस्पॉट / वाई-फाई के लिए बेस्ट (~458 KB / 5 मिनट)"), "12.2 kbps", Color.parseColor("#A78BFA"), this.selectedVoiceBitrate == 12200, new Runnable() { // from class: com.jarvis.meshchat.ui.ChatActivity.46
            @Override // java.lang.Runnable
            public final void run() {
                ChatActivity.this.m161lambda$startVoiceNoteFlow$46$comjarvismeshchatuiChatActivity();
            }
        }));
        ModernSheet.showOptions(this, this.theme, Lang.tr("Voice Quality Mode", "वॉइस क्वालिटी मोड"), Lang.tr("Select compression before recording (max 5 min)", "रिकॉर्डिंग से पहले क्वालिटी चुनें (अधिकतम 5 मिनट)"), arrayList);
    }

    /* JADX INFO: renamed from: lambda$startVoiceNoteFlow$44$com-jarvis-meshchat-ui-ChatActivity, reason: not valid java name */
    /* synthetic */ void m159lambda$startVoiceNoteFlow$44$comjarvismeshchatuiChatActivity() {
        this.selectedVoiceBitrate = 4750;
        beginRecording();
    }

    /* JADX INFO: renamed from: lambda$startVoiceNoteFlow$45$com-jarvis-meshchat-ui-ChatActivity, reason: not valid java name */
    /* synthetic */ void m160lambda$startVoiceNoteFlow$45$comjarvismeshchatuiChatActivity() {
        this.selectedVoiceBitrate = 7400;
        beginRecording();
    }

    /* JADX INFO: renamed from: lambda$startVoiceNoteFlow$46$com-jarvis-meshchat-ui-ChatActivity, reason: not valid java name */
    /* synthetic */ void m161lambda$startVoiceNoteFlow$46$comjarvismeshchatuiChatActivity() {
        this.selectedVoiceBitrate = 12200;
        beginRecording();
    }

    private void beginRecording() {
        stopPlayback();
        try {
            File file = new File(getFilesDir(), "voice_notes");
            if (!file.exists()) {
                file.mkdirs();
            }
            this.currentVoiceFile = new File(file, "vn_" + System.currentTimeMillis() + ".3gp");
            this.recorder = new MediaRecorder();
            this.recorder.setAudioSource(1);
            this.recorder.setOutputFormat(1);
            this.recorder.setAudioEncoder(1);
            try {
                this.recorder.setAudioSamplingRate(8000);
            } catch (Exception e) {
            }
            try {
                this.recorder.setAudioChannels(1);
            } catch (Exception e2) {
            }
            try {
                this.recorder.setAudioEncodingBitRate(this.selectedVoiceBitrate);
            } catch (Exception e3) {
            }
            this.recorder.setOutputFile(this.currentVoiceFile.getAbsolutePath());
            this.recorder.setMaxDuration(MAX_VOICE_MS);
            LinearLayout linearLayout = new LinearLayout(this);
            linearLayout.setOrientation(1);
            linearLayout.setGravity(17);
            linearLayout.setPadding(UiUtils.dp(this, 20.0f), UiUtils.dp(this, 16.0f), UiUtils.dp(this, 20.0f), UiUtils.dp(this, 8.0f));
            final TextView textView = new TextView(this);
            textView.setText("🔴  00:00 / 05:00");
            textView.setTextSize(22.0f);
            textView.setTypeface(null, 1);
            textView.setGravity(17);
            linearLayout.addView(textView);
            final TextView textView2 = new TextView(this);
            textView2.setText("Auto-compressed • ~0 KB  (" + (((double) this.selectedVoiceBitrate) / 1000.0d) + " kbps)");
            textView2.setTextSize(12.5f);
            textView2.setPadding(0, UiUtils.dp(this, 6.0f), 0, UiUtils.dp(this, 10.0f));
            textView2.setGravity(17);
            linearLayout.addView(textView2);
            final Button button = new Button(this);
            button.setText("⏸ Pause");
            button.setAllCaps(false);
            button.setOnClickListener(new View.OnClickListener() { // from class: com.jarvis.meshchat.ui.ChatActivity.48
                @Override // android.view.View.OnClickListener
                public final void onClick(View view) {
                    ChatActivity.this.m110lambda$beginRecording$47$comjarvismeshchatuiChatActivity(button, view);
                }
            });
            linearLayout.addView(button);
            this.recorder.setOnInfoListener(new MediaRecorder.OnInfoListener() { // from class: com.jarvis.meshchat.ui.ChatActivity.49
                @Override // android.media.MediaRecorder.OnInfoListener
                public final void onInfo(MediaRecorder mediaRecorder, int i, int i2) {
                    ChatActivity.this.m112lambda$beginRecording$49$comjarvismeshchatuiChatActivity(mediaRecorder, i, i2);
                }
            });
            this.recorder.prepare();
            this.recorder.start();
            this.recordStartMs = System.currentTimeMillis();
            this.recordPausedAccumMs = 0L;
            this.isRecordingPaused = false;
            final Runnable runnable = new Runnable() { // from class: com.jarvis.meshchat.ui.ChatActivity.5
                @Override // java.lang.Runnable
                public void run() {
                    long jCurrentTimeMillis;
                    if (ChatActivity.this.recorder == null) {
                        return;
                    }
                    if (ChatActivity.this.isRecordingPaused) {
                        jCurrentTimeMillis = (ChatActivity.this.recordPauseStartedMs - ChatActivity.this.recordStartMs) - ChatActivity.this.recordPausedAccumMs;
                    } else {
                        jCurrentTimeMillis = (System.currentTimeMillis() - ChatActivity.this.recordStartMs) - ChatActivity.this.recordPausedAccumMs;
                    }
                    int iMax = Math.max(0, (int) (jCurrentTimeMillis / 1000));
                    long length = (ChatActivity.this.currentVoiceFile == null || !ChatActivity.this.currentVoiceFile.exists()) ? 0L : ChatActivity.this.currentVoiceFile.length();
                    textView.setText((ChatActivity.this.isRecordingPaused ? "⏸  " : "🔴  ") + ChatActivity.formatDuration(iMax) + " / 05:00");
                    textView2.setText("Size: " + UiUtils.formatBytes(length) + " • Auto-retry delivery ON");
                    ChatActivity.this.uiHandler.postDelayed(this, 350L);
                }
            };
            this.uiHandler.post(runnable);
            this.recorderDialog = new AlertDialog.Builder(this).setTitle("🎤 Recording Voice Message").setView(linearLayout).setCancelable(false).setPositiveButton("Stop & Send", new DialogInterface.OnClickListener() { // from class: com.jarvis.meshchat.ui.ChatActivity.50
                @Override // android.content.DialogInterface.OnClickListener
                public final void onClick(DialogInterface dialogInterface, int i) {
                    ChatActivity.this.m113lambda$beginRecording$50$comjarvismeshchatuiChatActivity(runnable, dialogInterface, i);
                }
            }).setNegativeButton("Cancel", new DialogInterface.OnClickListener() { // from class: com.jarvis.meshchat.ui.ChatActivity.51
                @Override // android.content.DialogInterface.OnClickListener
                public final void onClick(DialogInterface dialogInterface, int i) {
                    ChatActivity.this.m114lambda$beginRecording$51$comjarvismeshchatuiChatActivity(runnable, dialogInterface, i);
                }
            }).show();
        } catch (Exception e4) {
            Toast.makeText(this, "Mic error: " + e4.getMessage(), 0).show();
            cancelVoice();
        }
    }

    /* JADX INFO: renamed from: lambda$beginRecording$47$com-jarvis-meshchat-ui-ChatActivity, reason: not valid java name */
    /* synthetic */ void m110lambda$beginRecording$47$comjarvismeshchatuiChatActivity(Button button, View view) {
        if (this.recorder == null) {
            return;
        }
        try {
            boolean z = this.isRecordingPaused;
            MediaRecorder mediaRecorder = this.recorder;
            if (!z) {
                mediaRecorder.pause();
                this.isRecordingPaused = true;
                this.recordPauseStartedMs = System.currentTimeMillis();
                button.setText("▶ Resume");
            } else {
                mediaRecorder.resume();
                this.isRecordingPaused = false;
                this.recordPausedAccumMs += System.currentTimeMillis() - this.recordPauseStartedMs;
                button.setText("⏸ Pause");
            }
        } catch (Exception e) {
        }
    }

    /* JADX INFO: renamed from: lambda$beginRecording$49$com-jarvis-meshchat-ui-ChatActivity, reason: not valid java name */
    /* synthetic */ void m112lambda$beginRecording$49$comjarvismeshchatuiChatActivity(MediaRecorder mediaRecorder, int i, int i2) {
        if (i == 800) {
            this.uiHandler.post(new Runnable() { // from class: com.jarvis.meshchat.ui.ChatActivity.43
                @Override // java.lang.Runnable
                public final void run() {
                    ChatActivity.this.m111lambda$beginRecording$48$comjarvismeshchatuiChatActivity();
                }
            });
        }
    }

    /* JADX INFO: renamed from: lambda$beginRecording$48$com-jarvis-meshchat-ui-ChatActivity, reason: not valid java name */
    /* synthetic */ void m111lambda$beginRecording$48$comjarvismeshchatuiChatActivity() {
        Toast.makeText(this, Lang.tr("5 min limit reached — auto-compressing & sending!", "5 मिनट पूरे — ऑटो-कंप्रेस करके भेजा जा रहा है!"), 0).show();
        if (this.recorderDialog != null) {
            this.recorderDialog.dismiss();
        }
        stopAndSendVoice();
    }

    /* JADX INFO: renamed from: lambda$beginRecording$50$com-jarvis-meshchat-ui-ChatActivity, reason: not valid java name */
    /* synthetic */ void m113lambda$beginRecording$50$comjarvismeshchatuiChatActivity(Runnable runnable, DialogInterface dialogInterface, int i) {
        this.uiHandler.removeCallbacks(runnable);
        stopAndSendVoice();
    }

    /* JADX INFO: renamed from: lambda$beginRecording$51$com-jarvis-meshchat-ui-ChatActivity, reason: not valid java name */
    /* synthetic */ void m114lambda$beginRecording$51$comjarvismeshchatuiChatActivity(Runnable runnable, DialogInterface dialogInterface, int i) {
        this.uiHandler.removeCallbacks(runnable);
        cancelVoice();
    }

    private void stopAndSendVoice() {
        try {
            long jCurrentTimeMillis = this.isRecordingPaused ? this.recordPauseStartedMs : System.currentTimeMillis();
            if (this.recorder != null) {
                try {
                    this.recorder.stop();
                } catch (Exception e) {
                }
                try {
                    this.recorder.release();
                } catch (Exception e2) {
                }
                this.recorder = null;
            }
            int iMax = Math.max(1, Math.round(((jCurrentTimeMillis - this.recordStartMs) - this.recordPausedAccumMs) / 1000.0f));
            if (this.currentVoiceFile == null || !this.currentVoiceFile.exists() || this.currentVoiceFile.length() <= 0) {
                Toast.makeText(this, "Recording empty or too short", 0).show();
                return;
            }
            FileInputStream fileInputStream = new FileInputStream(this.currentVoiceFile);
            try {
                int length = (int) this.currentVoiceFile.length();
                byte[] bArr = new byte[length];
                int i = 0;
                while (i < length) {
                    int i2 = fileInputStream.read(bArr, i, length - i);
                    if (i2 <= 0) {
                        break;
                    } else {
                        i += i2;
                    }
                }
                fileInputStream.close();
                this.app.router.sendFileOrImage(this.convId, this.currentVoiceFile.getName(), ChatMessage.KIND_VOICE, bArr, this.currentVoiceFile.getAbsolutePath(), iMax);
                Toast.makeText(this, "Compressing & sending " + formatDuration(iMax) + " voice note (" + UiUtils.formatBytes(length) + ")...", 1).show();
            } catch (Throwable th) {
                try {
                    fileInputStream.close();
                    throw th;
                } catch (Throwable th2) {
                    th.addSuppressed(th2);
                    throw th;
                }
            }
        } catch (Exception e3) {
            Toast.makeText(this, "Voice save error: " + e3.getMessage(), 0).show();
        }
    }

    private void cancelVoice() {
        try {
            if (this.recorder != null) {
                try {
                    this.recorder.stop();
                } catch (Exception e) {
                }
                try {
                    this.recorder.release();
                } catch (Exception e2) {
                }
            }
        } catch (Exception e3) {
        }
        this.recorder = null;
        if (this.currentVoiceFile == null || !this.currentVoiceFile.exists()) {
            return;
        }
        this.currentVoiceFile.delete();
    }

    private void toggleVoicePlayback(ChatMessage chatMessage, SeekBar seekBar, TextView textView, TextView textView2, TextView textView3) {
        if (chatMessage.id.equals(this.playingMsgId) && this.activePlayer != null) {
            boolean z = this.isPlayerPaused;
            MediaPlayer mediaPlayer = this.activePlayer;
            if (!z) {
                mediaPlayer.pause();
                this.isPlayerPaused = true;
                textView2.setText("▶");
                this.uiHandler.removeCallbacks(this.playbackTicker);
                return;
            }
            mediaPlayer.start();
            this.isPlayerPaused = false;
            textView2.setText("⏸");
            this.uiHandler.post(this.playbackTicker);
            return;
        }
        stopPlayback();
        try {
            File file = new File(chatMessage.mediaPath);
            if (!file.exists()) {
                Toast.makeText(this, "Voice file missing", 0).show();
                return;
            }
            this.activePlayer = new MediaPlayer();
            this.activePlayer.setDataSource(file.getAbsolutePath());
            this.activePlayer.setOnCompletionListener(new MediaPlayer.OnCompletionListener() { // from class: com.jarvis.meshchat.ui.ChatActivity.17
                @Override // android.media.MediaPlayer.OnCompletionListener
                public final void onCompletion(MediaPlayer mediaPlayer2) {
                    ChatActivity.this.m162xcb57cf95(mediaPlayer2);
                }
            });
            this.activePlayer.prepare();
            applyPlaybackSpeed(this.playbackSpeed);
            this.activePlayer.start();
            this.playingMsgId = chatMessage.id;
            this.isPlayerPaused = false;
            this.activeSeekBar = seekBar;
            this.activeTimeView = textView;
            this.activePlayBtn = textView2;
            textView2.setText("⏸");
            textView3.setText(formatSpeed(this.playbackSpeed));
            this.uiHandler.post(this.playbackTicker);
        } catch (Exception e) {
            Toast.makeText(this, "Cannot play voice note", 0).show();
        }
    }

    /* JADX INFO: renamed from: lambda$toggleVoicePlayback$52$com-jarvis-meshchat-ui-ChatActivity, reason: not valid java name */
    /* synthetic */ void m162xcb57cf95(MediaPlayer mediaPlayer) {
        stopPlayback();
        reloadMessages();
    }

    private void cyclePlaybackSpeed(ChatMessage chatMessage, TextView textView) {
        if (this.playbackSpeed < 1.25f) {
            this.playbackSpeed = 1.5f;
        } else if (this.playbackSpeed < 1.75f) {
            this.playbackSpeed = 2.0f;
        } else {
            this.playbackSpeed = 1.0f;
        }
        textView.setText(formatSpeed(this.playbackSpeed));
        if (chatMessage.id.equals(this.playingMsgId) && this.activePlayer != null) {
            applyPlaybackSpeed(this.playbackSpeed);
        }
    }

    private void applyPlaybackSpeed(float f) {
        if (this.activePlayer != null) {
            try {
                PlaybackParams playbackParams = this.activePlayer.getPlaybackParams();
                playbackParams.setSpeed(f);
                this.activePlayer.setPlaybackParams(playbackParams);
            } catch (Exception e) {
            }
        }
    }

    private void stopPlayback() {
        this.uiHandler.removeCallbacks(this.playbackTicker);
        if (this.activePlayer != null) {
            try {
                this.activePlayer.stop();
            } catch (Exception e) {
            }
            try {
                this.activePlayer.release();
            } catch (Exception e2) {
            }
            this.activePlayer = null;
        }
        this.playingMsgId = null;
        this.isPlayerPaused = false;
        this.activeSeekBar = null;
        this.activeTimeView = null;
        this.activePlayBtn = null;
    }

    /* JADX INFO: Access modifiers changed from: private */
    public static String formatDuration(int i) {
        return String.format(Locale.US, "%02d:%02d", Integer.valueOf(Math.max(0, i) / 60), Integer.valueOf(Math.max(0, i) % 60));
    }

    private static String formatSpeed(float f) {
        if (Math.abs(f - 1.0f) < 0.05f) {
            return "1x";
        }
        return Math.abs(f - 1.5f) < 0.05f ? "1.5x" : "2x";
    }

    private void shareOfflineLocation() {
        Location lastKnownLocation;
        if (checkSelfPermission("android.permission.ACCESS_FINE_LOCATION") != 0) {
            requestPermissions(new String[]{"android.permission.ACCESS_FINE_LOCATION"}, REQ_PERM_LOC);
            return;
        }
        try {
            LocationManager locationManager = (LocationManager) getSystemService("location");
            if (locationManager == null) {
                lastKnownLocation = null;
            } else {
                lastKnownLocation = locationManager.getLastKnownLocation("gps");
                if (lastKnownLocation == null) {
                    lastKnownLocation = locationManager.getLastKnownLocation("network");
                }
                if (lastKnownLocation == null) {
                    lastKnownLocation = locationManager.getLastKnownLocation("passive");
                }
            }
            if (lastKnownLocation == null) {
                Toast.makeText(this, "No GPS fix yet — step outside / enable Location & retry", 1).show();
            } else {
                this.app.router.sendLocationPin(this.convId, lastKnownLocation.getLatitude(), lastKnownLocation.getLongitude(), lastKnownLocation.getAccuracy());
                Toast.makeText(this, "Offline GPS pin shared!", 0).show();
            }
        } catch (SecurityException e) {
            Toast.makeText(this, "Location permission needed", 0).show();
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void exportChatHistory() {
        try {
            List<ChatMessage> messages = this.app.db.getMessages(this.convId, 2000);
            StringBuilder sb = new StringBuilder();
            sb.append("DoomChat Export: ").append(this.chatTitle).append("\n");
            sb.append("------------------------------------\n");
            for (ChatMessage chatMessage : messages) {
                sb.append("[").append(UiUtils.formatTime(chatMessage.timestamp)).append("] ").append(chatMessage.senderName).append(": ").append(chatMessage.text).append("\n");
            }
            File file = new File(getCacheDir(), "export_" + System.currentTimeMillis() + ".txt");
            FileOutputStream fileOutputStream = new FileOutputStream(file);
            try {
                fileOutputStream.write(sb.toString().getBytes(StandardCharsets.UTF_8));
                fileOutputStream.close();
                String str = "DoomChat_" + this.chatTitle.replaceAll("[^a-zA-Z0-9_-]", "_") + ".txt";
                boolean zSaveToDownloads = UiUtils.saveToDownloads(this, file, str);
                file.delete();
                Toast.makeText(this, zSaveToDownloads ? "Saved to Downloads/DoomChat/" + str : "Export failed", 1).show();
            } catch (Throwable th) {
                try {
                    fileOutputStream.close();
                } catch (Throwable th2) {
                    th.addSuppressed(th2);
                }
                throw th;
            }
        } catch (Exception e) {
            Toast.makeText(this, "Export error: " + e.getMessage(), 0).show();
        }
    }

    @Override // android.app.Activity
    public void onRequestPermissionsResult(int i, String[] strArr, int[] iArr) {
        super.onRequestPermissionsResult(i, strArr, iArr);
        if (iArr.length > 0 && iArr[0] == 0) {
            if (i != REQ_PERM_AUDIO) {
                if (i != REQ_PERM_LOC) {
                    if (i == REQ_PERM_CAMERA) {
                        openCameraCapture();
                        return;
                    }
                    return;
                }
                shareOfflineLocation();
                return;
            }
            startVoiceNoteFlow();
        }
    }

    private final java.util.concurrent.ExecutorService mediaExecutor = java.util.concurrent.Executors.newSingleThreadExecutor();

    @Override // android.app.Activity
    protected void onActivityResult(int i, int i2, Intent intent) {
        super.onActivityResult(i, i2, intent);
        if (i2 != -1) {
            return;
        }
        final int targetBytes = this.app.router.hasLanConnection() ? 225280 : 87040;
        final Uri capturedUri = this.pendingCameraUri;
        this.pendingCameraUri = null;
        this.mediaExecutor.execute(() -> processMediaResult(i, intent, targetBytes, capturedUri));
    }

    private void processMediaResult(int i, Intent intent, int targetBytes, Uri capturedUri) {
        try {
            if (i == REQ_CAPTURE_PHOTO) {
                byte[] bytes = null;
                if (capturedUri != null) {
                    bytes = UiUtils.compressImageToTarget(this, capturedUri, targetBytes);
                } else if (intent != null && intent.getExtras() != null) {
                    Bitmap bmp = (Bitmap) intent.getExtras().get("data");
                    if (bmp != null) {
                        ByteArrayOutputStream baos = new ByteArrayOutputStream();
                        bmp.compress(Bitmap.CompressFormat.JPEG, 68, baos);
                        bytes = baos.toByteArray();
                    }
                }
                if (bytes != null && bytes.length > 0) {
                    String name = "cam_" + System.currentTimeMillis() + ".jpg";
                    File saved = UiUtils.saveTempMedia(this, name, bytes);
                    byte[] finalBytes = bytes;
                    this.app.router.sendFileOrImage(this.convId, name, ChatMessage.KIND_IMAGE, finalBytes, saved.getAbsolutePath());
                    runOnUiThread(() -> Toast.makeText(this,
                            Lang.tr("Auto-compressed & sending camera photo (", "ऑटो-कंप्रेस करके कैमरा फोटो भेजा जा रहा है (")
                                    + UiUtils.formatBytes(finalBytes.length) + ")...", 0).show());
                } else {
                    runOnUiThread(() -> Toast.makeText(this, Lang.tr("Camera photo read failed", "कैमरा फोटो पढ़ने में त्रुटि"), 0).show());
                }
                return;
            }
            if (intent == null || intent.getData() == null) {
                return;
            }
            Uri data = intent.getData();
            String fileName = UiUtils.queryFileName(this, data);
            if (i == REQ_PICK_IMAGE) {
                long origSize = UiUtils.queryFileSize(this, data);
                byte[] comp = UiUtils.compressImageToTarget(this, data, targetBytes);
                if (comp != null && comp.length > 0) {
                    if (!fileName.endsWith(".jpg")) {
                        fileName = fileName + ".jpg";
                    }
                    File saved = UiUtils.saveTempMedia(this, fileName, comp);
                    this.app.router.sendFileOrImage(this.convId, saved.getName(), ChatMessage.KIND_IMAGE, comp, saved.getAbsolutePath());
                    String label = origSize > comp.length
                            ? UiUtils.formatBytes(origSize) + " → " + UiUtils.formatBytes(comp.length)
                            : UiUtils.formatBytes(comp.length);
                    runOnUiThread(() -> Toast.makeText(this, Lang.tr("Auto-compressed photo: ", "ऑटो-कंप्रेस्ड फोटो: ") + label, 0).show());
                } else {
                    runOnUiThread(() -> Toast.makeText(this, Lang.tr("Image read failed", "इमेज पढ़ने में त्रुटि"), 0).show());
                }
                return;
            }
            if (i == REQ_PICK_FILE) {
                final String finalFileName = fileName;
                byte[] allBytes = UiUtils.readAllBytes(this, data, 15_728_640);
                if (allBytes.length > MAX_RAW_FILE_BYTES) {
                    runOnUiThread(() -> offerOffGridShareFallback(finalFileName, allBytes.length));
                    return;
                }
                File saved = UiUtils.saveTempMedia(this, fileName, allBytes);
                this.app.router.sendFileOrImage(this.convId, fileName, ChatMessage.KIND_FILE, allBytes, saved.getAbsolutePath());
                String sizeText = UiUtils.formatBytes(allBytes.length);
                runOnUiThread(() -> Toast.makeText(this, Lang.tr("Sending file: ", "फ़ाइल भेजी जा रही है: ") + sizeText, 0).show());
            }
        } catch (Exception e) {
            runOnUiThread(() -> Toast.makeText(this,
                    Lang.tr("File too large — use ⚡ DoomChat Share!", "फ़ाइल बहुत बड़ी है — ⚡ DoomChat Share का उपयोग करें!"), 1).show());
        }
    }

    private void offerOffGridShareFallback(String str, long j) {
        TextView textView = new TextView(this);
        textView.setText(Lang.tr(str + " is " + UiUtils.formatBytes(j) + " even after auto-compression (chat limit: 10 MB).\n\nOpen ⚡ DoomChat Share to transfer unlimited-size files at high speed over Hotspot!", str + " ऑटो-कंप्रेशन के बाद भी " + UiUtils.formatBytes(j) + " की है (चैट सीमा: 10 MB)।\n\nतेज़ और असीमित ट्रांसफ़र के लिए ⚡ DoomChat Share खोलें!"));
        textView.setTextColor(this.theme.textSecondary);
        textView.setTextSize(13.0f);
        ModernSheet.showCustomSheet(this, this.theme, Lang.tr("⚡ Use DoomChat Share", "⚡ DoomChat Share इस्तेमाल करें"), textView, Lang.tr("Open Share", "Share खोलें"), this.theme.accent, this.theme.accentText, new Runnable() { // from class: com.jarvis.meshchat.ui.ChatActivity.21
            @Override // java.lang.Runnable
            public final void run() {
                ChatActivity.this.m138x9126cbe7();
            }
        });
    }

    /* JADX INFO: renamed from: lambda$offerOffGridShareFallback$53$com-jarvis-meshchat-ui-ChatActivity, reason: not valid java name */
    /* synthetic */ void m138x9126cbe7() {
        startActivity(new Intent(this, (Class<?>) ShareActivity.class));
    }

    private void sendReadReceiptsIfDm() {
        if (this.convId.startsWith("dm:")) {
            String strSubstring = this.convId.substring(3);
            for (ChatMessage chatMessage : this.app.db.getLatestMessages(this.convId, 30)) {
                if (!chatMessage.outgoing && chatMessage.status < 3 && chatMessage.id != null) {
                    this.app.db.updateMessageStatus(chatMessage.id, 3);
                    this.app.router.sendReadReceipt(strSubstring, chatMessage.id);
                }
            }
        }
    }

    private int adjustAlpha(int i, float f) {
        return Color.argb(Math.round(f * 255.0f), Color.red(i), Color.green(i), Color.blue(i));
    }

    @Override // com.jarvis.meshchat.mesh.MeshRouter.MeshListener
    public void onPeersChanged() {
        updateHeaderSubtitle();
    }

    @Override // com.jarvis.meshchat.mesh.MeshRouter.MeshListener
    public void onMessageReceived(ChatMessage chatMessage) {
        if (this.convId.equals(chatMessage.conversationId)) {
            reloadMessages();
            if (!chatMessage.outgoing && this.convId.startsWith("dm:")) {
                this.app.router.sendReadReceipt(this.convId.substring(3), chatMessage.id);
            }
        }
    }

    @Override // com.jarvis.meshchat.mesh.MeshRouter.MeshListener
    public void onMessageUpdated(String str, String str2) {
        if (this.convId.equals(str)) {
            reloadMessages();
        }
    }

    @Override // com.jarvis.meshchat.mesh.MeshRouter.MeshListener
    public void onTyping(String str, String str2) {
        if (this.convId.equals(str)) {
            this.typingView.setText(str2 + " is typing...");
            this.typingView.setVisibility(0);
            this.uiHandler.removeCallbacks(this.clearTyping);
            this.uiHandler.postDelayed(this.clearTyping, 3000L);
        }
    }

    @Override // com.jarvis.meshchat.mesh.MeshRouter.MeshListener
    public void onStatusChanged(String str) {
        updateHeaderSubtitle();
    }

    @Override // com.jarvis.meshchat.mesh.MeshRouter.MeshListener
    public void onFileProgress(String str, String str2, int i, int i2) {
        if (i >= i2) {
            this.fileProgressBar.setVisibility(8);
            return;
        }
        int iRound = Math.round((i * 100.0f) / Math.max(1, i2));
        this.fileProgressBar.setVisibility(0);
        if (!str2.startsWith("Sending ")) {
            str2 = "Receiving " + str2;
        }
        this.fileProgressBar.setText(str2 + " • " + iRound + "% (" + i + "/" + i2 + " chunks)");
    }
}
