package com.jarvis.meshchat.mesh;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.media.AudioAttributes;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import com.jarvis.meshchat.MeshApp;
import com.jarvis.meshchat.R;
import com.jarvis.meshchat.ui.ChatActivity;
import com.jarvis.meshchat.ui.MainActivity;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Notification helper with automatic old-channel cleanup and collision-free SOS IDs.
 */
public class NotificationHelper {
    public static final String CH_MESSAGES = "mesh_messages_ch";
    public static final String CH_SOS = "mesh_sos_ch";
    public static final String CH_STATUS = "mesh_status_ch";
    public static final int SERVICE_NOTIF_ID = 1001;

    private final Context ctx;
    private final NotificationManager nm;
    private final AtomicInteger sosNotifSeq = new AtomicInteger(9000);
    private volatile String lastServiceMode = null;

    public NotificationHelper(Context context) {
        this.ctx = context.getApplicationContext();
        this.nm = (NotificationManager) this.ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        createChannels();
    }

    private String currentMsgChannelId() {
        MeshApp app = MeshApp.get();
        int ver = (app == null || app.prefs == null) ? 1 : app.prefs.getNotifChannelVersion();
        return "mesh_messages_ch_v" + ver;
    }

    public void recreateMessageChannelWithTone() {
        if (Build.VERSION.SDK_INT < 26 || this.nm == null) {
            return;
        }
        MeshApp app = MeshApp.get();
        if (app == null) {
            return;
        }
        int oldVer = app.prefs.getNotifChannelVersion();
        int newVer = app.prefs.bumpNotifChannelVersion();
        if (oldVer != newVer) {
            try {
                this.nm.deleteNotificationChannel("mesh_messages_ch_v" + oldVer);
            } catch (Exception ignored) {
            }
        }
        NotificationChannel ch = new NotificationChannel(
                "mesh_messages_ch_v" + newVer,
                this.ctx.getString(R.string.notif_channel_messages),
                NotificationManager.IMPORTANCE_HIGH);
        ch.setDescription("Incoming offline DMs, channel messages, voice notes, and files");
        ch.enableVibration(app.prefs.isVibrateEnabled());
        ch.setShowBadge(true);
        String toneUri = app.prefs.getNotifToneUri();
        if (toneUri.isEmpty()) {
            ch.setSound(null, null);
        } else if (!"default".equals(toneUri)) {
            ch.setSound(Uri.parse(toneUri), new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build());
        }
        this.nm.createNotificationChannel(ch);
    }

    private void createChannels() {
        if (Build.VERSION.SDK_INT < 26 || this.nm == null) {
            return;
        }
        NotificationChannel status = new NotificationChannel(
                CH_STATUS,
                this.ctx.getString(R.string.notif_channel_status),
                NotificationManager.IMPORTANCE_LOW);
        status.setDescription("Shows DoomChat Online / Offline status silently");
        status.setSound(null, null);
        status.enableVibration(false);
        status.setShowBadge(false);
        this.nm.createNotificationChannel(status);

        NotificationChannel msgs = new NotificationChannel(
                currentMsgChannelId(),
                this.ctx.getString(R.string.notif_channel_messages),
                NotificationManager.IMPORTANCE_HIGH);
        msgs.setDescription("Incoming offline DMs, channel messages, voice notes, and files");
        msgs.enableVibration(true);
        msgs.setShowBadge(true);
        this.nm.createNotificationChannel(msgs);

        NotificationChannel sos = new NotificationChannel(
                CH_SOS,
                this.ctx.getString(R.string.notif_channel_sos),
                NotificationManager.IMPORTANCE_HIGH);
        sos.setDescription("Emergency SOS alerts from nearby mesh phones");
        sos.enableVibration(true);
        sos.setVibrationPattern(new long[]{0, 400, 150, 400, 150, 600});
        sos.setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM),
                new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build());
        sos.setShowBadge(true);
        this.nm.createNotificationChannel(sos);
    }

    private boolean canPostNotifications() {
        return Build.VERSION.SDK_INT < 33
                || this.ctx.checkSelfPermission("android.permission.POST_NOTIFICATIONS") == 0;
    }

    private String computeServiceModeKey() {
        MeshApp app = MeshApp.get();
        if (app == null || !app.prefs.isMeshRunning()) {
            return "PAUSED";
        }
        return app.router.isTorActive() ? "ONLINE" : "OFFLINE";
    }

    private String computeServiceTitle(String mode) {
        if ("ONLINE".equals(mode)) {
            return "DoomChat • Online";
        }
        if ("PAUSED".equals(mode)) {
            return "DoomChat • Paused";
        }
        return "DoomChat • Offline";
    }

    public Notification buildServiceNotification(String text) {
        String mode = computeServiceModeKey();
        this.lastServiceMode = mode;
        Intent intent = new Intent(this.ctx, MainActivity.class);
        intent.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pi = PendingIntent.getActivity(
                this.ctx, 0, intent,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this.ctx, CH_STATUS)
                : new Notification.Builder(this.ctx);
        b.setContentTitle(computeServiceTitle(mode))
                .setContentText(text)
                .setSmallIcon(R.drawable.ic_mesh_notif)
                .setContentIntent(pi)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setShowWhen(false);
        if (Build.VERSION.SDK_INT < 26) {
            b.setSound(null).setVibrate(null);
        }
        return b.build();
    }

    /** Only re-posts the service notification when Online / Offline / Paused actually flips. */
    public void updateServiceNotification(String text) {
        if (this.nm == null || !canPostNotifications()) {
            return;
        }
        String mode = computeServiceModeKey();
        if (mode.equals(this.lastServiceMode)) {
            return;
        }
        this.nm.notify(SERVICE_NOTIF_ID, buildServiceNotification(text));
    }

    public void clearServiceNotificationState() {
        this.lastServiceMode = null;
    }

    public void showMessageNotification(String convId, String title, String body,
                                        boolean encrypted, boolean isSos) {
        MeshApp app = MeshApp.get();
        if ((app != null && !app.prefs.isNotificationsEnabled() && !isSos)
                || !canPostNotifications() || this.nm == null) {
            return;
        }
        if (!isSos && app != null && convId.equals(app.activeConversationId)) {
            return;
        }
        Intent intent = new Intent(this.ctx, ChatActivity.class);
        intent.putExtra(ChatActivity.EXTRA_CONV_ID, convId);
        intent.putExtra(ChatActivity.EXTRA_TITLE, title);
        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pi = PendingIntent.getActivity(
                this.ctx, convId.hashCode(), intent,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);

        boolean locked = !isSos && app != null && app.prefs.isChatLocked(convId);
        String displayTitle = locked
                ? "DoomChat • Locked Chat"
                : (isSos ? "🆘 SOS • " + title : (encrypted ? "🔒 " + title : title));
        String displayBody = locked ? "New message (unlock chat to view)" : body;
        String channelId = isSos ? CH_SOS : currentMsgChannelId();

        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this.ctx, channelId)
                : new Notification.Builder(this.ctx);
        b.setSmallIcon(R.drawable.ic_mesh_notif)
                .setContentTitle(displayTitle)
                .setContentText(displayBody)
                .setStyle(new Notification.BigTextStyle().bigText(displayBody))
                .setAutoCancel(true)
                .setContentIntent(pi);
        if (Build.VERSION.SDK_INT < 26) {
            b.setPriority(Notification.PRIORITY_HIGH);
            if (isSos || (app != null && app.prefs.isVibrateEnabled())) {
                b.setDefaults(Notification.DEFAULT_SOUND | Notification.DEFAULT_VIBRATE);
            }
        }
        int notifId = isSos ? this.sosNotifSeq.getAndIncrement() : convId.hashCode();
        this.nm.notify(notifId, b.build());
    }
}
