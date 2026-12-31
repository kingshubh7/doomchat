package com.jarvis.meshchat.mesh;

import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import com.jarvis.meshchat.MeshApp;

/**
 * Foreground mesh service hardened for Android 14+ (API 34+):
 * - Checks connectedDevice runtime permissions before startForegroundService()
 * - Calls stopSelf() safely if promoted without permissions
 * - Renews WakeLock periodically so long-running mesh sessions stay alive
 */
public class MeshService extends Service {
    public static final String ACTION_REFRESH = "com.jarvis.meshchat.REFRESH";
    public static final String ACTION_START = "com.jarvis.meshchat.START";
    public static final String ACTION_STOP = "com.jarvis.meshchat.STOP";
    private static final long WAKELOCK_MS = 3_600_000L;

    private BleMeshTransport ble;
    private LanMeshTransport lan;
    private TorMeshTransport tor;
    private PowerManager.WakeLock wakeLock;
    private final Handler beaconHandler = new Handler(Looper.getMainLooper());
    private boolean started = false;
    private static volatile boolean running = false;

    public static boolean isRunning() {
        return running;
    }

    private final Runnable beaconRunnable = new Runnable() {
        @Override
        public void run() {
            MeshApp app = MeshApp.get();
            if (app != null && app.prefs.isMeshRunning()) {
                renewWakeLock();
                app.router.sendHelloBeacon();
                app.router.notifyStatusChanged();
            }
            long delay = (app == null || !app.prefs.isBatterySaver()) ? 900_000L : 1_800_000L;
            MeshService.this.beaconHandler.postDelayed(this, delay);
        }
    };

    public static boolean hasConnectedDevicePermission(Context ctx) {
        if (Build.VERSION.SDK_INT < 34) {
            return true;
        }
        return ctx.checkSelfPermission("android.permission.BLUETOOTH_CONNECT") == 0
                || ctx.checkSelfPermission("android.permission.BLUETOOTH_SCAN") == 0
                || ctx.checkSelfPermission("android.permission.BLUETOOTH_ADVERTISE") == 0;
    }

    public static void startService(Context context) {
        if (!hasConnectedDevicePermission(context)) {
            return;
        }
        Intent intent = new Intent(context, MeshService.class);
        intent.setAction(ACTION_START);
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                context.startForegroundService(intent);
            } else {
                context.startService(intent);
            }
        } catch (Exception ignored) {
        }
    }

    public static void stopService(Context context) {
        Intent intent = new Intent(context, MeshService.class);
        intent.setAction(ACTION_STOP);
        try {
            context.startService(intent);
        } catch (Exception ignored) {
        }
    }

    public static void refreshTransports(Context context) {
        Intent intent = new Intent(context, MeshService.class);
        intent.setAction(ACTION_REFRESH);
        try {
            context.startService(intent);
        } catch (Exception ignored) {
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        MeshApp app = MeshApp.get();
        this.ble = new BleMeshTransport(this, app.router);
        this.lan = new LanMeshTransport(this, app.router);
        this.tor = new TorMeshTransport(this, app.router);
        app.router.attachTransports(this.ble, this.lan, this.tor);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent != null ? intent.getAction() : ACTION_START;
        if (ACTION_STOP.equals(action)) {
            stopMesh();
            if (Build.VERSION.SDK_INT >= 24) {
                stopForeground(STOP_FOREGROUND_REMOVE);
            } else {
                stopForeground(true);
            }
            stopSelf();
            return START_NOT_STICKY;
        }
        if (!promoteForeground()) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (ACTION_REFRESH.equals(action)) {
            restartTransports();
        } else if (!this.started) {
            this.started = true;
            running = true;
            startMesh();
        }
        return START_STICKY;
    }

    private boolean promoteForeground() {
        MeshApp app = MeshApp.get();
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                if (!hasConnectedDevicePermission(this)) {
                    return false;
                }
                startForeground(
                        NotificationHelper.SERVICE_NOTIF_ID,
                        app.notifications.buildServiceNotification(app.router.getStatusSummary()),
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
            } else {
                startForeground(
                        NotificationHelper.SERVICE_NOTIF_ID,
                        app.notifications.buildServiceNotification(app.router.getStatusSummary()));
            }
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private void renewWakeLock() {
        try {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            if (pm == null) {
                return;
            }
            if (this.wakeLock == null) {
                this.wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "MeshChat::MeshLock");
                this.wakeLock.setReferenceCounted(false);
            }
            this.wakeLock.acquire(WAKELOCK_MS);
        } catch (Exception ignored) {
        }
    }

    private void startMesh() {
        MeshApp app = MeshApp.get();
        app.prefs.setMeshRunning(true);
        renewWakeLock();
        String mode = app.prefs.getHybridMode();
        if (!"ONLINE".equals(mode) && app.prefs.isLanEnabled()) {
            this.lan.start();
        }
        if (!"ONLINE".equals(mode) && app.prefs.isBleEnabled()) {
            this.ble.start();
        }
        if (app.prefs.isTorEnabled()) {
            this.tor.start();
        }
        this.beaconHandler.removeCallbacks(this.beaconRunnable);
        this.beaconHandler.postDelayed(this.beaconRunnable, 1500L);
        app.router.notifyStatusChanged();
    }

    private void restartTransports() {
        MeshApp app = MeshApp.get();
        this.ble.stop();
        this.lan.stop();
        this.tor.stop();
        if (app.prefs.isMeshRunning()) {
            String mode = app.prefs.getHybridMode();
            if (!"ONLINE".equals(mode) && app.prefs.isLanEnabled()) {
                this.lan.start();
            }
            if (!"ONLINE".equals(mode) && app.prefs.isBleEnabled()) {
                this.ble.start();
            }
            if (app.prefs.isTorEnabled()) {
                this.tor.start();
            }
        }
        app.router.notifyStatusChanged();
    }

    private void stopMesh() {
        this.started = false;
        running = false;
        this.beaconHandler.removeCallbacks(this.beaconRunnable);
        if (this.ble != null) {
            this.ble.stop();
        }
        if (this.lan != null) {
            this.lan.stop();
        }
        if (this.tor != null) {
            this.tor.stop();
        }
        try {
            if (this.wakeLock != null && this.wakeLock.isHeld()) {
                this.wakeLock.release();
            }
        } catch (Exception ignored) {
        }
        MeshApp app = MeshApp.get();
        if (app != null) {
            app.prefs.setMeshRunning(false);
            app.notifications.clearServiceNotificationState();
            app.router.notifyStatusChanged();
        }
    }

    @Override
    public void onDestroy() {
        stopMesh();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
