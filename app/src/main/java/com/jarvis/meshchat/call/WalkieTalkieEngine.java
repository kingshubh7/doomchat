package com.jarvis.meshchat.call;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.AudioTrack;
import android.media.MediaRecorder;
import android.media.audiofx.AcousticEchoCanceler;
import android.media.audiofx.NoiseSuppressor;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import com.jarvis.meshchat.MeshApp;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.nio.charset.StandardCharsets;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.Set;

/**
 * Push-to-Talk Walkie-Talkie engine hardened with:
 * - RECORD_AUDIO permission & AudioRecord/AudioTrack STATE_INITIALIZED checks
 * - AcousticEchoCanceler & NoiseSuppressor
 * - Deduplicated broadcast addresses
 * - Safe synchronized cleanup of sockets/audio handles
 */
public class WalkieTalkieEngine {
    private static final int FRAME_BYTES = 640;
    public static final int PTT_PORT = 45682;
    private static final int SAMPLE_RATE = 8000;
    private static final String TAG = "WalkieTalkie";

    private final Context ctx;
    private final StatusListener listener;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final Object lock = new Object();

    private AudioRecord recorder;
    private AudioTrack track;
    private AcousticEchoCanceler aec;
    private NoiseSuppressor ns;
    private DatagramSocket rxSocket;
    private DatagramSocket txSocket;
    private volatile boolean listening = false;
    private volatile boolean transmitting = false;
    private volatile long lastRxMs = 0;

    private final Runnable silenceClear = new Runnable() {
        @Override
        public void run() {
            if (!listening) {
                return;
            }
            if (System.currentTimeMillis() - lastRxMs > 700 && listener != null) {
                listener.onSpeakerChanged(null);
            }
            mainHandler.postDelayed(this, 400L);
        }
    };

    public interface StatusListener {
        void onSpeakerChanged(String speakerName);
    }

    public WalkieTalkieEngine(Context context, StatusListener listener) {
        this.ctx = context.getApplicationContext();
        this.listener = listener;
    }

    public boolean isListening() {
        return this.listening;
    }

    public boolean isTransmitting() {
        return this.transmitting;
    }

    public void startListening() {
        if (this.listening) {
            return;
        }
        this.listening = true;
        this.mainHandler.post(this.silenceClear);
        new Thread(this::runRxLoop, "WalkieRx").start();
    }

    private void runRxLoop() {
        try {
            DatagramSocket sock = new DatagramSocket(null);
            sock.setReuseAddress(true);
            sock.setBroadcast(true);
            sock.bind(new InetSocketAddress(PTT_PORT));
            int bufSize = Math.max(AudioTrack.getMinBufferSize(
                    SAMPLE_RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT), 2560);
            AudioTrack at = new AudioTrack.Builder()
                    .setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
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
                sock.close();
                at.release();
                return;
            }
            synchronized (this.lock) {
                if (!this.listening) {
                    sock.close();
                    at.release();
                    return;
                }
                this.rxSocket = sock;
                this.track = at;
            }
            at.play();
            String myId = MeshApp.get().prefs.getNodeId();
            byte[] buf = new byte[1200];
            while (this.listening && !sock.isClosed()) {
                DatagramPacket pkt = new DatagramPacket(buf, buf.length);
                sock.receive(pkt);
                int len = pkt.getLength();
                if (len < 12 || buf[0] != 'O' || buf[1] != 'W') {
                    continue;
                }
                String senderId = new String(buf, 2, 8, StandardCharsets.US_ASCII);
                if (myId.equals(senderId)) {
                    continue;
                }
                int nameLen = buf[10] & 0xFF;
                int audioOff = nameLen + 11;
                if (audioOff >= len) {
                    continue;
                }
                String speaker = new String(buf, 11, nameLen, StandardCharsets.UTF_8);
                if (this.listening) {
                    at.write(buf, audioOff, len - audioOff);
                    this.lastRxMs = System.currentTimeMillis();
                    if (this.listener != null) {
                        this.mainHandler.post(() -> {
                            if (this.listener != null) {
                                this.listener.onSpeakerChanged(speaker);
                            }
                        });
                    }
                }
            }
        } catch (Exception e) {
            if (this.listening) {
                Log.w(TAG, "PTT rx stopped: " + e.getMessage());
            }
        }
    }

    public void stopListening() {
        stopTransmit();
        this.listening = false;
        this.mainHandler.removeCallbacks(this.silenceClear);
        synchronized (this.lock) {
            if (this.rxSocket != null) {
                try {
                    this.rxSocket.close();
                } catch (Exception ignored) {
                }
                this.rxSocket = null;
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
        if (this.listener != null) {
            this.listener.onSpeakerChanged(null);
        }
    }

    public void startTransmit() {
        if (this.transmitting) {
            return;
        }
        if (this.ctx.checkSelfPermission("android.permission.RECORD_AUDIO") != 0) {
            Log.w(TAG, "RECORD_AUDIO permission missing");
            return;
        }
        this.transmitting = true;
        new Thread(this::runTxLoop, "WalkieTx").start();
    }

    private void runTxLoop() {
        AudioRecord rec = null;
        DatagramSocket sock = null;
        try {
            sock = new DatagramSocket();
            sock.setBroadcast(true);
            int bufSize = Math.max(AudioRecord.getMinBufferSize(
                    SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT), 2560);
            rec = new AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                    SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, bufSize);
            if (rec.getState() != AudioRecord.STATE_INITIALIZED) {
                Log.w(TAG, "AudioRecord failed to initialize");
                return;
            }
            synchronized (this.lock) {
                this.txSocket = sock;
                this.recorder = rec;
                int sid = rec.getAudioSessionId();
                if (AcousticEchoCanceler.isAvailable()) {
                    this.aec = AcousticEchoCanceler.create(sid);
                    if (this.aec != null) {
                        this.aec.setEnabled(true);
                    }
                }
                if (NoiseSuppressor.isAvailable()) {
                    this.ns = NoiseSuppressor.create(sid);
                    if (this.ns != null) {
                        this.ns.setEnabled(true);
                    }
                }
            }
            rec.startRecording();
            String myId = MeshApp.get().prefs.getNodeId();
            if (myId.length() < 8) {
                myId = (myId + "00000000").substring(0, 8);
            }
            byte[] idBytes = myId.substring(0, 8).getBytes(StandardCharsets.US_ASCII);
            byte[] nameBytes = MeshApp.get().prefs.getNickname().getBytes(StandardCharsets.UTF_8);
            int nameLen = Math.min(24, nameBytes.length);
            int headerLen = nameLen + 11;
            byte[] pcm = new byte[FRAME_BYTES];
            byte[] pktBuf = new byte[headerLen + FRAME_BYTES];
            pktBuf[0] = 'O';
            pktBuf[1] = 'W';
            System.arraycopy(idBytes, 0, pktBuf, 2, 8);
            pktBuf[10] = (byte) nameLen;
            System.arraycopy(nameBytes, 0, pktBuf, 11, nameLen);

            Set<InetAddress> targets = collectBroadcastTargets();
            while (this.transmitting) {
                int read = rec.read(pcm, 0, FRAME_BYTES);
                if (read > 0) {
                    System.arraycopy(pcm, 0, pktBuf, headerLen, read);
                    int pktLen = headerLen + read;
                    for (InetAddress target : targets) {
                        try {
                            sock.send(new DatagramPacket(pktBuf, pktLen, target, PTT_PORT));
                        } catch (Exception ignored) {
                        }
                    }
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "PTT tx error: " + e.getMessage());
        } finally {
            synchronized (this.lock) {
                if (this.aec != null) {
                    try {
                        this.aec.release();
                    } catch (Exception ignored) {
                    }
                    this.aec = null;
                }
                if (this.ns != null) {
                    try {
                        this.ns.release();
                    } catch (Exception ignored) {
                    }
                    this.ns = null;
                }
                if (rec != null) {
                    try {
                        rec.stop();
                    } catch (Exception ignored) {
                    }
                    try {
                        rec.release();
                    } catch (Exception ignored) {
                    }
                }
                if (sock != null) {
                    try {
                        sock.close();
                    } catch (Exception ignored) {
                    }
                }
                this.recorder = null;
                this.txSocket = null;
                this.transmitting = false;
            }
        }
    }

    private static Set<InetAddress> collectBroadcastTargets() {
        Set<InetAddress> targets = new HashSet<>();
        try {
            targets.add(InetAddress.getByName("255.255.255.255"));
            Enumeration<NetworkInterface> ifaces = NetworkInterface.getNetworkInterfaces();
            while (ifaces != null && ifaces.hasMoreElements()) {
                NetworkInterface nif = ifaces.nextElement();
                if (!nif.isLoopback() && nif.isUp()) {
                    for (InterfaceAddress ia : nif.getInterfaceAddresses()) {
                        InetAddress bcast = ia.getBroadcast();
                        if (bcast != null) {
                            targets.add(bcast);
                        }
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return targets;
    }

    public void stopTransmit() {
        this.transmitting = false;
    }
}
