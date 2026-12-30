package com.jarvis.meshchat.call;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.ImageFormat;
import android.graphics.Matrix;
import android.graphics.Rect;
import android.graphics.YuvImage;
import android.hardware.Camera;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.AudioTrack;
import android.media.MediaRecorder;
import android.media.audiofx.AcousticEchoCanceler;
import android.media.audiofx.NoiseSuppressor;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.SurfaceHolder;
import java.io.ByteArrayOutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Direct LAN CallEngine hardened with:
 * - Single-thread videoSendExecutor (fixes per-frame thread storm)
 * - Remote sender IP filtering on UDP audio & video receive
 * - AudioRecord/AudioTrack STATE_INITIALIZED checks
 * - Dynamic camera orientation via CameraInfo
 * - Clean stop() guarding against mid-send/read races
 * - Unconditional stale video frame eviction (>800ms)
 */
public class CallEngine {
    private static final int AUDIO_FRAME_BYTES = 640;
    public static final int AUDIO_PORT = 45680;
    private static final long MIN_FRAME_INTERVAL_MS = 75;
    private static final long FRAME_MAX_AGE_MS = 800;
    private static final int SAMPLE_RATE = 8000;
    private static final String TAG = "CallEngine";
    private static final int VIDEO_CHUNK_BYTES = 1150;
    public static final int VIDEO_PORT = 45681;

    private final Context ctx;
    private final AudioManager audioManager;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService videoSendExecutor = Executors.newSingleThreadExecutor();
    private final AtomicInteger audioSeq = new AtomicInteger(1);
    private final AtomicInteger frameSeq = new AtomicInteger(1);
    private final ConcurrentHashMap<Integer, FrameBuffer> incomingFrames = new ConcurrentHashMap<>();
    private final Object audioLock = new Object();

    private volatile boolean active = false;
    private volatile boolean muted = false;
    private volatile boolean videoEnabled = false;
    private volatile boolean usingFrontCamera = true;
    private int savedAudioMode = AudioManager.MODE_NORMAL;
    private long lastVideoSendMs = 0;

    private InetAddress remoteAddr;
    private DatagramSocket audioSocket;
    private DatagramSocket videoSocket;
    private AudioRecord recorder;
    private AudioTrack track;
    private AcousticEchoCanceler echoCanceler;
    private NoiseSuppressor noiseSuppressor;
    private Camera camera;
    private SurfaceHolder previewHolder;
    private RemoteVideoListener videoListener;

    public interface RemoteVideoListener {
        void onRemoteFrame(Bitmap bitmap);
    }

    private static final class FrameBuffer {
        long createdAt;
        byte[][] parts;
        int received;
        int rot;
        int total;
    }

    public CallEngine(Context context, RemoteVideoListener listener) {
        this.ctx = context.getApplicationContext();
        this.audioManager = (AudioManager) this.ctx.getSystemService(Context.AUDIO_SERVICE);
        this.videoListener = listener;
    }

    public void start(String remoteIp, boolean enableVideo) {
        if (this.active) {
            return;
        }
        try {
            this.remoteAddr = InetAddress.getByName(remoteIp);
            this.active = true;
            this.videoEnabled = enableVideo;
            if (this.audioManager != null) {
                this.savedAudioMode = this.audioManager.getMode();
                this.audioManager.setMode(AudioManager.MODE_IN_COMMUNICATION);
                this.audioManager.setSpeakerphoneOn(enableVideo);
            }
            startAudioEngine();
            if (enableVideo) {
                startVideoReceiver();
            }
        } catch (Exception e) {
            this.active = false;
            Log.e(TAG, "Invalid remote IP", e);
        }
    }

    public void setMuted(boolean muted) {
        this.muted = muted;
    }

    public boolean isMuted() {
        return this.muted;
    }

    public void setSpeakerOn(boolean on) {
        if (this.audioManager != null) {
            this.audioManager.setSpeakerphoneOn(on);
        }
    }

    public boolean isSpeakerOn() {
        return this.audioManager != null && this.audioManager.isSpeakerphoneOn();
    }

    public boolean isVideoEnabled() {
        return this.videoEnabled;
    }

    public void setVideoEnabled(boolean enabled) {
        this.videoEnabled = enabled;
        if (enabled) {
            startVideoReceiver();
            if (this.previewHolder != null) {
                startCamera(this.previewHolder);
            }
        } else {
            stopCamera();
        }
    }

    public void attachPreview(SurfaceHolder holder) {
        this.previewHolder = holder;
        if (this.active && this.videoEnabled) {
            startCamera(holder);
        }
    }

    public void detachPreview() {
        this.previewHolder = null;
        stopCamera();
    }

    public void switchCamera() {
        this.usingFrontCamera = !this.usingFrontCamera;
        stopCamera();
        if (this.active && this.videoEnabled && this.previewHolder != null) {
            startCamera(this.previewHolder);
        }
    }

    public void stop() {
        this.active = false;
        stopCamera();
        DatagramSocket aSock = this.audioSocket;
        DatagramSocket vSock = this.videoSocket;
        this.audioSocket = null;
        this.videoSocket = null;
        if (aSock != null) {
            try {
                aSock.close();
            } catch (Exception ignored) {
            }
        }
        if (vSock != null) {
            try {
                vSock.close();
            } catch (Exception ignored) {
            }
        }
        synchronized (this.audioLock) {
            if (this.echoCanceler != null) {
                try {
                    this.echoCanceler.release();
                } catch (Exception ignored) {
                }
                this.echoCanceler = null;
            }
            if (this.noiseSuppressor != null) {
                try {
                    this.noiseSuppressor.release();
                } catch (Exception ignored) {
                }
                this.noiseSuppressor = null;
            }
            if (this.recorder != null) {
                try {
                    this.recorder.stop();
                } catch (Exception ignored) {
                }
                try {
                    this.recorder.release();
                } catch (Exception ignored) {
                }
                this.recorder = null;
            }
            if (this.track != null) {
                try {
                    this.track.stop();
                } catch (Exception ignored) {
                }
                try {
                    this.track.release();
                } catch (Exception ignored) {
                }
                this.track = null;
            }
        }
        this.incomingFrames.clear();
        if (this.audioManager != null) {
            this.audioManager.setSpeakerphoneOn(false);
            this.audioManager.setMode(this.savedAudioMode);
        }
    }

    private void startAudioEngine() {
        try {
            DatagramSocket sock = new DatagramSocket(null);
            sock.setReuseAddress(true);
            sock.bind(new InetSocketAddress(AUDIO_PORT));
            this.audioSocket = sock;
            new Thread(this::runAudioSend, "CallAudioTx").start();
            new Thread(this::runAudioRecv, "CallAudioRx").start();
        } catch (Exception e) {
            Log.e(TAG, "Audio socket bind failed", e);
        }
    }

    private void runAudioSend() {
        AudioRecord rec = null;
        try {
            int bufSize = Math.max(AudioRecord.getMinBufferSize(
                    SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT), 2560);
            rec = new AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                    SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, bufSize);
            if (rec.getState() != AudioRecord.STATE_INITIALIZED) {
                Log.e(TAG, "AudioRecord failed to initialize");
                rec.release();
                return;
            }
            synchronized (this.audioLock) {
                if (!this.active) {
                    rec.release();
                    return;
                }
                this.recorder = rec;
                int sid = rec.getAudioSessionId();
                if (AcousticEchoCanceler.isAvailable()) {
                    this.echoCanceler = AcousticEchoCanceler.create(sid);
                    if (this.echoCanceler != null) {
                        this.echoCanceler.setEnabled(true);
                    }
                }
                if (NoiseSuppressor.isAvailable()) {
                    this.noiseSuppressor = NoiseSuppressor.create(sid);
                    if (this.noiseSuppressor != null) {
                        this.noiseSuppressor.setEnabled(true);
                    }
                }
            }
            rec.startRecording();
            byte[] pcm = new byte[AUDIO_FRAME_BYTES];
            byte[] pktBuf = new byte[AUDIO_FRAME_BYTES + 4];
            pktBuf[0] = 'O';
            pktBuf[1] = 'A';
            while (this.active) {
                int read = rec.read(pcm, 0, AUDIO_FRAME_BYTES);
                DatagramSocket sock = this.audioSocket;
                InetAddress dst = this.remoteAddr;
                if (read > 0 && !this.muted && dst != null && sock != null && !sock.isClosed()) {
                    int seq = this.audioSeq.getAndIncrement() & 0xFFFF;
                    pktBuf[2] = (byte) ((seq >> 8) & 0xFF);
                    pktBuf[3] = (byte) (seq & 0xFF);
                    System.arraycopy(pcm, 0, pktBuf, 4, read);
                    sock.send(new DatagramPacket(pktBuf, read + 4, dst, AUDIO_PORT));
                }
            }
        } catch (SecurityException e) {
            Log.e(TAG, "RECORD_AUDIO denied", e);
        } catch (Exception e) {
            if (this.active) {
                Log.w(TAG, "Audio send error: " + e.getMessage());
            }
        }
    }

    private void runAudioRecv() {
        try {
            int bufSize = Math.max(AudioTrack.getMinBufferSize(
                    SAMPLE_RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT), 2560);
            AudioTrack at = new AudioTrack.Builder()
                    .setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build())
                    .setAudioFormat(new AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(SAMPLE_RATE)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build())
                    .setBufferSizeInBytes(bufSize)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build();
            if (at.getState() != AudioTrack.STATE_INITIALIZED) {
                at.release();
                return;
            }
            synchronized (this.audioLock) {
                if (!this.active) {
                    at.release();
                    return;
                }
                this.track = at;
            }
            at.play();
            byte[] buf = new byte[1500];
            while (this.active) {
                DatagramSocket sock = this.audioSocket;
                if (sock == null || sock.isClosed()) {
                    break;
                }
                DatagramPacket pkt = new DatagramPacket(buf, buf.length);
                sock.receive(pkt);
                // Ignore spoofed audio packets from non-peer IPs
                if (this.remoteAddr != null && !this.remoteAddr.equals(pkt.getAddress())) {
                    continue;
                }
                int len = pkt.getLength();
                if (len > 4 && buf[0] == 'O' && buf[1] == 'A' && this.active) {
                    at.write(buf, 4, len - 4);
                }
            }
        } catch (Exception e) {
            if (this.active) {
                Log.w(TAG, "Audio recv error: " + e.getMessage());
            }
        }
    }

    private void startVideoReceiver() {
        if (this.videoSocket != null && !this.videoSocket.isClosed()) {
            return;
        }
        try {
            DatagramSocket sock = new DatagramSocket(null);
            sock.setReuseAddress(true);
            sock.bind(new InetSocketAddress(VIDEO_PORT));
            this.videoSocket = sock;
            new Thread(this::runVideoRecv, "CallVideoRx").start();
        } catch (Exception e) {
            Log.e(TAG, "Video socket bind failed", e);
        }
    }

    private void runVideoRecv() {
        byte[] buf = new byte[1500];
        while (this.active) {
            try {
                DatagramSocket sock = this.videoSocket;
                if (sock == null || sock.isClosed()) {
                    break;
                }
                DatagramPacket pkt = new DatagramPacket(buf, buf.length);
                sock.receive(pkt);
                if (this.remoteAddr != null && !this.remoteAddr.equals(pkt.getAddress())) {
                    continue;
                }
                int len = pkt.getLength();
                if (len < 7 || buf[0] != 'O' || buf[1] != 'V') {
                    continue;
                }
                ByteBuffer bb = ByteBuffer.wrap(buf, 2, 5);
                int seq = bb.getShort() & 0xFFFF;
                int idx = bb.get() & 0xFF;
                int total = bb.get() & 0xFF;
                int rot = bb.get() & 0xFF;
                if (total == 0 || total > 60 || idx >= total) {
                    continue;
                }
                long now = System.currentTimeMillis();
                incomingFrames.entrySet().removeIf(e -> now - e.getValue().createdAt > FRAME_MAX_AGE_MS);
                FrameBuffer fb = incomingFrames.computeIfAbsent(seq, k -> {
                    FrameBuffer f = new FrameBuffer();
                    f.parts = new byte[total][];
                    f.total = total;
                    f.rot = rot;
                    f.createdAt = now;
                    return f;
                });
                if (fb.parts.length == total && fb.parts[idx] == null) {
                    fb.parts[idx] = Arrays.copyOfRange(buf, 7, len);
                    fb.received++;
                }
                if (fb.received >= fb.total) {
                    incomingFrames.remove(seq);
                    ByteArrayOutputStream baos = new ByteArrayOutputStream();
                    for (byte[] p : fb.parts) {
                        if (p != null) {
                            baos.write(p);
                        }
                    }
                    byte[] jpeg = baos.toByteArray();
                    Bitmap bmp = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length);
                    if (bmp != null) {
                        Bitmap rotated = rotateBitmap(bmp, fb.rot);
                        RemoteVideoListener listener = this.videoListener;
                        if (listener != null) {
                            mainHandler.post(() -> listener.onRemoteFrame(rotated));
                        }
                    }
                }
            } catch (Exception e) {
                if (this.active) {
                    Log.w(TAG, "Video recv error: " + e.getMessage());
                }
            }
        }
    }

    private Bitmap rotateBitmap(Bitmap bmp, int rotByte) {
        int deg = (rotByte & 0x7F) * 90;
        boolean mirror = (rotByte & 0x80) != 0;
        if (deg == 0 && !mirror) {
            return bmp;
        }
        Matrix m = new Matrix();
        if (deg != 0) {
            m.postRotate(deg);
        }
        if (mirror) {
            m.postScale(-1.0f, 1.0f);
        }
        Bitmap out = Bitmap.createBitmap(bmp, 0, 0, bmp.getWidth(), bmp.getHeight(), m, false);
        if (out != bmp) {
            bmp.recycle();
        }
        return out;
    }

    @SuppressWarnings("deprecation")
    private void startCamera(SurfaceHolder holder) {
        stopCamera();
        try {
            int camId = findCameraId(this.usingFrontCamera);
            Camera.CameraInfo info = new Camera.CameraInfo();
            Camera.getCameraInfo(camId, info);
            this.camera = Camera.open(camId);
            Camera.Parameters params = this.camera.getParameters();
            Camera.Size size = pickPreviewSize(params.getSupportedPreviewSizes());
            if (size != null) {
                params.setPreviewSize(size.width, size.height);
            }
            params.setPreviewFormat(ImageFormat.NV21);
            this.camera.setParameters(params);

            int displayOri = this.usingFrontCamera ? (360 - (info.orientation % 360)) % 360 : info.orientation;
            this.camera.setDisplayOrientation(displayOri);
            this.camera.setPreviewDisplay(holder);

            int w = params.getPreviewSize().width;
            int h = params.getPreviewSize().height;
            int rotQuarters = ((info.orientation / 90) & 0x03) | (this.usingFrontCamera ? 0x80 : 0);

            this.camera.setPreviewCallback((data, cam) -> {
                if (!active || !videoEnabled || remoteAddr == null || videoSocket == null || videoSocket.isClosed()) {
                    return;
                }
                long now = System.currentTimeMillis();
                if (now - lastVideoSendMs < MIN_FRAME_INTERVAL_MS) {
                    return;
                }
                lastVideoSendMs = now;
                byte[] copy = Arrays.copyOf(data, data.length);
                videoSendExecutor.execute(() -> sendVideoFrame(copy, w, h, rotQuarters));
            });
            this.camera.startPreview();
        } catch (Exception e) {
            Log.e(TAG, "Camera open error: " + e.getMessage());
        }
    }

    @SuppressWarnings("deprecation")
    private void stopCamera() {
        Camera cam = this.camera;
        this.camera = null;
        if (cam != null) {
            try {
                cam.setPreviewCallback(null);
            } catch (Exception ignored) {
            }
            try {
                cam.stopPreview();
            } catch (Exception ignored) {
            }
            try {
                cam.release();
            } catch (Exception ignored) {
            }
        }
    }

    private void sendVideoFrame(byte[] nv21, int width, int height, int rotByte) {
        DatagramSocket sock = this.videoSocket;
        InetAddress dst = this.remoteAddr;
        if (!this.active || sock == null || sock.isClosed() || dst == null) {
            return;
        }
        try {
            YuvImage yuv = new YuvImage(nv21, ImageFormat.NV21, width, height, null);
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            yuv.compressToJpeg(new Rect(0, 0, width, height), 38, baos);
            byte[] jpeg = baos.toByteArray();
            int count = Math.max(1, (int) Math.ceil((double) jpeg.length / VIDEO_CHUNK_BYTES));
            if (count > 60) {
                return;
            }
            int seq = this.frameSeq.getAndIncrement() & 0xFFFF;
            for (int i = 0; i < count && this.active; i++) {
                int start = i * VIDEO_CHUNK_BYTES;
                int len = Math.min(VIDEO_CHUNK_BYTES, jpeg.length - start);
                byte[] pkt = new byte[len + 7];
                pkt[0] = 'O';
                pkt[1] = 'V';
                pkt[2] = (byte) ((seq >> 8) & 0xFF);
                pkt[3] = (byte) (seq & 0xFF);
                pkt[4] = (byte) i;
                pkt[5] = (byte) count;
                pkt[6] = (byte) rotByte;
                System.arraycopy(jpeg, start, pkt, 7, len);
                sock.send(new DatagramPacket(pkt, pkt.length, dst, VIDEO_PORT));
            }
        } catch (Exception ignored) {
        }
    }

    @SuppressWarnings("deprecation")
    private int findCameraId(boolean front) {
        Camera.CameraInfo info = new Camera.CameraInfo();
        int desired = front ? Camera.CameraInfo.CAMERA_FACING_FRONT : Camera.CameraInfo.CAMERA_FACING_BACK;
        for (int i = 0; i < Camera.getNumberOfCameras(); i++) {
            Camera.getCameraInfo(i, info);
            if (info.facing == desired) {
                return i;
            }
        }
        return 0;
    }

    @SuppressWarnings("deprecation")
    private Camera.Size pickPreviewSize(List<Camera.Size> sizes) {
        if (sizes == null || sizes.isEmpty()) {
            return null;
        }
        Camera.Size best = sizes.get(0);
        int bestDiff = Integer.MAX_VALUE;
        for (Camera.Size s : sizes) {
            int diff = Math.abs(s.width - 320) + Math.abs(s.height - 240);
            if (diff < bestDiff) {
                best = s;
                bestDiff = diff;
            }
        }
        return best;
    }
}
