package com.jarvis.meshchat.mesh;

import android.content.Context;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Base64;
import android.util.Log;
import com.jarvis.meshchat.MeshApp;
import com.jarvis.meshchat.call.CallActivity;
import com.jarvis.meshchat.crypto.CryptoManager;
import com.jarvis.meshchat.data.PrefsManager;
import com.jarvis.meshchat.model.Channel;
import com.jarvis.meshchat.model.ChatMessage;
import com.jarvis.meshchat.model.MeshPacket;
import com.jarvis.meshchat.model.Peer;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.security.SecureRandom;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Hardened Mesh Router:
 * - E2EE for DM/locked-channel text, GPS pins, structured cards, AND media files
 * - No plaintext DM fallback when peer public key is missing (queues in outbox until HELLO)
 * - TOFU public-key pinning (ignores silent key replacement in HELLO)
 * - ECDSA signatures on HELLO beacons
 * - Replay-resistant AUTH_REQ tokens (60s window) with legacy fallback disabled for unsigned replay
 * - Fixed activeSosId (only set by sendSos())
 * - Safe file assembly: chunk cap, pendingFiles cap, senderId verification, gzip bomb cap
 * - Periodic eviction of stale sosAckPeers & lastHelloReply entries
 */
public class MeshRouter {
    private static final int BLE_CHUNK_RAW_BYTES = 1152;
    private static final int LAN_CHUNK_RAW_BYTES = 16384;
    private static final int MAX_NACK_BATCH = 24;
    private static final int MAX_NACK_RETRIES = 8;
    private static final int MAX_SEEN = 2500;
    private static final int MAX_FILE_CHUNKS = 16384;
    private static final int MAX_PENDING_FILES = 20;
    private static final int MAX_DECOMPRESSED_BYTES = 15 * 1024 * 1024;
    private static final String TAG = "MeshRouter";

    private final MeshApp app;
    private BleMeshTransport bleTransport;
    private LanMeshTransport lanTransport;
    private TorMeshTransport torTransport;
    private volatile long lastTorHelloBroadcastMs = 0L;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final Handler relayHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService ioExecutor = Executors.newCachedThreadPool();
    private final Random random = new Random();

    private final Set<String> seenIds = Collections.synchronizedSet(
            Collections.newSetFromMap(new LinkedHashMap<String, Boolean>(256, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, Boolean> eldest) {
                    return size() > MAX_SEEN;
                }
            }));
    private final ConcurrentHashMap<String, Peer> livePeers = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, IncomingFile> pendingFiles = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, OutgoingFile> sentFilesCache = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Long> lastHelloReply = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Set<String>> sosAckPeers = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Long> sosAckCreatedAt = new ConcurrentHashMap<>();
    private final Set<MeshListener> listeners = new CopyOnWriteArraySet<>();

    private volatile String activeSosId = null;
    private volatile long activeSosStartedAt = 0L;
    private volatile String activeSosBaseText = "";
    private volatile double lastSosLat = 0.0;
    private volatile double lastSosLon = 0.0;
    private volatile float lastSosAcc = 0.0f;
    private volatile boolean hasSosLocation = false;
    private volatile long lastSosLocSentAt = 0L;
    private volatile int activeSosTrustedSentCount = 0;
    private LocationListener sosLocListener = null;
    private static final long SOS_LIVE_DURATION_MS = 15 * 60_000L;
    private static final long SOS_LIVE_INTERVAL_MS = 45_000L;
    private final Runnable sosExpiryRunnable = this::stopActiveSos;
    private volatile int totalRelayedCount = 0;

    private final Runnable nackWatchdog = new Runnable() {
        @Override
        public void run() {
            long now = System.currentTimeMillis();
            sentFilesCache.entrySet().removeIf(e -> now - e.getValue().createdAt > 600_000L);
            lastHelloReply.entrySet().removeIf(e -> now - e.getValue() > 120_000L);
            sosAckCreatedAt.entrySet().removeIf(e -> {
                if (now - e.getValue() > 3_600_000L) {
                    sosAckPeers.remove(e.getKey());
                    return true;
                }
                return false;
            });
            for (IncomingFile f : pendingFiles.values()) {
                if (f.receivedCount < f.totalChunks && now - f.lastChunkAt >= 2500L) {
                    if (f.nackRetries >= MAX_NACK_RETRIES) {
                        pendingFiles.remove(f.id);
                        notifyFileProgress(f.id, f.fileName, f.totalChunks, f.totalChunks);
                    } else {
                        List<Integer> missing = new ArrayList<>();
                        for (int i = 0; i < f.totalChunks && missing.size() < MAX_NACK_BATCH; i++) {
                            if (f.chunks[i] == null) {
                                missing.add(i);
                            }
                        }
                        if (!missing.isEmpty()) {
                            f.nackRetries++;
                            f.lastChunkAt = now;
                            sendFileNack(f, missing);
                        }
                    }
                }
            }
            relayHandler.postDelayed(this, 2200L);
        }
    };

    public interface MeshListener {
        void onFileProgress(String id, String name, int done, int total);
        void onMessageReceived(ChatMessage msg);
        void onMessageUpdated(String convId, String msgId);
        void onPeersChanged();
        void onStatusChanged(String status);
        void onTyping(String convId, String senderName);
    }

    private static final class OutgoingFile {
        String id;
        String fileName;
        String targetId;
        String channel;
        byte[] payloadBytes;
        int chunkSize;
        int totalChunks;
        long createdAt;
    }

    private static final class IncomingFile {
        String id;
        String convId;
        String senderId;
        String senderName;
        String targetId;
        String fileName;
        String kind;
        long fileSize;
        int durationSec;
        int hopCount;
        boolean gzipped;
        boolean encrypted;
        int totalChunks;
        byte[][] chunks;
        long lastChunkAt;
        int receivedCount = 0;
        int nackRetries = 0;
    }

    public MeshRouter(MeshApp app) {
        this.app = app;
        for (Peer peer : app.db.getAllPeers()) {
            this.livePeers.put(peer.nodeId, peer);
        }
        this.relayHandler.postDelayed(this.nackWatchdog, 2500L);
    }

    public void attachTransports(BleMeshTransport ble, LanMeshTransport lan, TorMeshTransport tor) {
        this.bleTransport = ble;
        this.lanTransport = lan;
        this.torTransport = tor;
    }

    public boolean isTorActive() {
        return this.torTransport != null && app.prefs.isTorEnabled() && this.torTransport.isTorActive();
    }

    public boolean isTorInternetAvailable() {
        return this.torTransport != null && this.torTransport.isInternetAvailable();
    }

    public boolean isTorProxyReady() {
        return this.torTransport != null && this.torTransport.isTorProxyReady();
    }

    public void triggerTorProbe() {
        if (this.torTransport != null) {
            this.torTransport.triggerProbeNow();
        }
    }

    public void onTorBecameActive() {
        this.lastTorHelloBroadcastMs = 0L;
        sendHelloBeacon();
        flushOutbox();
        notifyStatusChanged();
    }

    public int getOnlineOnionPeerCount() {
        int count = 0;
        for (Peer p : this.livePeers.values()) {
            if (!p.blocked && p.onionAddress != null && !p.onionAddress.isEmpty()) {
                count++;
            }
        }
        return count;
    }

    private static final SecureRandom INVITE_RNG = new SecureRandom();

    public static class InviteResult {
        public Peer peer;
        public String error; // null on success; "EXPIRED", "KEY_MISMATCH", "INVALID"
        public boolean claimQueued;
    }

    public String buildMyOnionInvite() {
        return buildMyOnionInvite(0L, false, "Permanent");
    }

    /**
     * Generates a DoomChat Tor invite link.
     * When ttlMs > 0 or oneTime is true, attaches a 128-bit cryptographic token (stored hashed in SQLite)
     * so peers presenting the link can be auto-verified & burned on first use without exposing a reusable pass.
     */
    public String buildMyOnionInvite(long ttlMs, boolean oneTime, String label) {
        String norm = TorMeshTransport.normalizeOnionAddress(app.prefs.getMyOnionAddress());
        if (norm == null) {
            return null;
        }
        Uri.Builder b = new Uri.Builder()
                .scheme("doomchat")
                .authority("onion")
                .appendQueryParameter("id", app.prefs.getNodeId())
                .appendQueryParameter("name", app.prefs.getNickname())
                .appendQueryParameter("key", app.crypto.getPublicKeyBase64())
                .appendQueryParameter("onion", norm);
        if (ttlMs > 0L || oneTime) {
            byte[] raw = new byte[16];
            INVITE_RNG.nextBytes(raw);
            StringBuilder tokSb = new StringBuilder(32);
            for (byte x : raw) {
                tokSb.append(String.format("%02x", x & 0xFF));
            }
            String token = tokSb.toString();
            long expiresAt = ttlMs > 0L ? (System.currentTimeMillis() + ttlMs) : 0L;
            app.db.saveInviteToken(token, label == null ? (oneTime ? "One-time" : "Expiring") : label, expiresAt, oneTime);
            b.appendQueryParameter("tok", token);
            b.appendQueryParameter("exp", String.valueOf(expiresAt));
            b.appendQueryParameter("ot", oneTime ? "1" : "0");
        }
        return b.build().toString();
    }

    public Peer addOrUpdateOnlinePeerFromInvite(String inviteRaw) {
        return addOrUpdateOnlinePeerFromInviteDetailed(inviteRaw).peer;
    }

    public InviteResult addOrUpdateOnlinePeerFromInviteDetailed(String inviteRaw) {
        InviteResult res = new InviteResult();
        if (inviteRaw == null || inviteRaw.trim().isEmpty()) {
            res.error = "INVALID";
            return res;
        }
        try {
            Uri uri = Uri.parse(inviteRaw.trim());
            if (!"doomchat".equalsIgnoreCase(uri.getScheme()) || !"onion".equalsIgnoreCase(uri.getHost())) {
                res.error = "INVALID";
                return res;
            }
            String nodeId = uri.getQueryParameter("id");
            String name = uri.getQueryParameter("name");
            String key = uri.getQueryParameter("key");
            String onion = TorMeshTransport.normalizeOnionAddress(uri.getQueryParameter("onion"));
            String tok = uri.getQueryParameter("tok");
            String expStr = uri.getQueryParameter("exp");
            if (nodeId == null || nodeId.trim().isEmpty() || nodeId.trim().equals(app.prefs.getNodeId()) || onion == null) {
                res.error = "INVALID";
                return res;
            }
            if (expStr != null && !expStr.trim().isEmpty()) {
                try {
                    long exp = Long.parseLong(expStr.trim());
                    if (exp > 0L && System.currentTimeMillis() > exp) {
                        res.error = "EXPIRED";
                        return res;
                    }
                } catch (NumberFormatException ignored) {
                    res.error = "INVALID";
                    return res;
                }
            }
            nodeId = nodeId.trim();
            Peer peer = getPeer(nodeId);
            if (peer == null) {
                peer = new Peer(nodeId, name == null ? nodeId : name.trim());
            } else if (name != null && !name.trim().isEmpty()) {
                peer.nickname = name.trim();
            }
            peer.onionAddress = onion;
            if (key != null && !key.trim().isEmpty()) {
                String cleanKey = key.trim();
                // TOFU key pinning: refuse silent key overwrite if already pinned
                if (peer.publicKey == null || peer.publicKey.isEmpty()) {
                    peer.publicKey = cleanKey;
                    peer.fingerprint = CryptoManager.fingerprintOf(cleanKey);
                } else if (!peer.publicKey.equals(cleanKey)) {
                    Log.w(TAG, "Refused online invite key change for peer " + nodeId);
                    res.error = "KEY_MISMATCH";
                    return res;
                }
            }
            if (peer.transport == null || "RELAY".equals(peer.transport)) {
                peer.transport = "TOR";
            } else if (!peer.transport.contains("TOR")) {
                peer.transport = peer.transport + "+TOR";
            }
            livePeers.put(nodeId, peer);
            app.db.upsertPeer(peer);
            notifyPeersChanged();
            if (isTorActive()) {
                sendHelloBeaconToOnion(peer.onionAddress);
                if (tok != null && !tok.trim().isEmpty()) {
                    sendInviteClaim(peer.nodeId, tok.trim());
                    res.claimQueued = true;
                }
                flushOutbox();
            } else if (tok != null && !tok.trim().isEmpty()) {
                sendInviteClaim(peer.nodeId, tok.trim());
                res.claimQueued = true;
            }
            res.peer = peer;
            return res;
        } catch (Exception e) {
            res.error = "INVALID";
            return res;
        }
    }

    private void sendInviteClaim(String targetId, String rawToken) {
        MeshPacket pkt = new MeshPacket();
        pkt.type = MeshPacket.TYPE_AUTH_REQ;
        pkt.originId = app.prefs.getNodeId();
        pkt.originName = app.prefs.getNickname();
        pkt.targetId = targetId;
        pkt.channel = "dm";
        pkt.ttl = 4;
        pkt.extra = app.crypto.getPublicKeyBase64();
        pkt.payload = "inv1|" + rawToken;
        signPacket(pkt);
        String json = pkt.toJsonString();
        this.seenIds.add(pkt.packetId);
        if (isTorActive()) {
            broadcastPacket(pkt, json, null);
        } else {
            app.db.enqueueOutbox(pkt.packetId, targetId, json);
        }
    }

    public void sendHelloBeaconToOnion(String onionAddr) {
        if (!isTorActive() || !TorMeshTransport.isValidOnion(onionAddr)) {
            return;
        }
        MeshPacket pkt = buildHelloPacket();
        this.seenIds.add(pkt.packetId);
        this.torTransport.sendToOnion(onionAddr, pkt.toJsonString(), null);
    }

    public void addListener(MeshListener l) {
        this.listeners.add(l);
    }

    public void removeListener(MeshListener l) {
        this.listeners.remove(l);
    }

    public boolean hasLanConnection() {
        return this.lanTransport != null && this.lanTransport.getConnectedCount() > 0;
    }

    public int getTotalRelayedCount() {
        return this.totalRelayedCount;
    }

    public String getLanIpForPeer(String nodeId) {
        return this.lanTransport != null ? this.lanTransport.getIpForNode(nodeId) : null;
    }

    public boolean sendCallSignal(String peerId, String action, String callId, boolean isVideo) {
        String ip = getLanIpForPeer(peerId);
        if (ip == null || ip.isEmpty() || this.lanTransport == null) {
            return false;
        }
        try {
            JSONObject obj = new JSONObject();
            obj.put("action", action);
            obj.put("callId", callId);
            obj.put("mode", isVideo ? "VIDEO" : ChatMessage.KIND_VOICE);
            MeshPacket pkt = new MeshPacket();
            pkt.type = MeshPacket.TYPE_CALL_SIGNAL;
            pkt.originId = app.prefs.getNodeId();
            pkt.originName = app.prefs.getNickname();
            pkt.targetId = peerId;
            pkt.channel = "dm";
            pkt.ttl = 1;
            pkt.payload = obj.toString();
            signPacket(pkt);
            this.seenIds.add(pkt.packetId);
            return this.lanTransport.sendDirectPacket(ip, pkt.toJsonString());
        } catch (Exception e) {
            return false;
        }
    }

    private void handleCallSignal(MeshPacket pkt, String senderIp) {
        try {
            JSONObject obj = new JSONObject(pkt.payload);
            String action = obj.optString("action", "");
            String callId = obj.optString("callId", "");
            boolean isVideo = "VIDEO".equals(obj.optString("mode", ChatMessage.KIND_VOICE));
            if ("INVITE".equals(action)) {
                mainHandler.post(() -> CallActivity.launchIncoming(
                        app, pkt.originId, pkt.originName, senderIp, callId, isVideo));
            } else {
                CallActivity.handleRemoteSignal(callId, action, senderIp);
            }
        } catch (Exception ignored) {
        }
    }

    public List<Peer> getPeersList() {
        List<Peer> list = new ArrayList<>(this.livePeers.values());
        list.sort((a, b) -> {
            if (a.isOnline() != b.isOnline()) {
                return a.isOnline() ? -1 : 1;
            }
            return Long.compare(b.lastSeen, a.lastSeen);
        });
        return list;
    }

    public int getOnlinePeerCount() {
        int count = 0;
        for (Peer p : this.livePeers.values()) {
            if (p.isOnline()) {
                count++;
            }
        }
        return count;
    }

    public Peer getPeer(String nodeId) {
        Peer p = this.livePeers.get(nodeId);
        return p == null ? this.app.db.getPeer(nodeId) : p;
    }

    public void clearMemoryCaches() {
        this.seenIds.clear();
        this.livePeers.clear();
        this.pendingFiles.clear();
        this.sentFilesCache.clear();
        this.lastHelloReply.clear();
        this.sosAckPeers.clear();
        this.sosAckCreatedAt.clear();
        stopSosLocationTracking();
        this.activeSosId = null;
        this.activeSosStartedAt = 0L;
        this.activeSosBaseText = "";
        this.hasSosLocation = false;
        this.activeSosTrustedSentCount = 0;
        this.totalRelayedCount = 0;
        notifyPeersChanged();
    }

    public String getStatusSummary() {
        int online = getOnlinePeerCount();
        int bleCount = bleTransport != null ? bleTransport.getConnectedCount() : 0;
        int lanCount = lanTransport != null ? lanTransport.getConnectedCount() : 0;
        int torCount = torTransport != null ? torTransport.getConnectedCount() : 0;
        String mode = app.prefs.getHybridMode();
        boolean torOn = isTorActive();
        String stateLabel = torOn ? "Online" : "Offline";
        if (!app.prefs.isMeshRunning()) {
            return "Offline • Mesh paused";
        }
        if (online > 0) {
            return stateLabel + " • " + online + " peer" + (online > 1 ? "s" : "")
                    + " (BLE:" + bleCount + " LAN:" + lanCount
                    + (torOn ? " TOR:" + torCount : "") + ")";
        }
        if ("ONLINE".equals(mode) && !torOn) {
            return "Offline • Waiting for server...";
        }
        if (torOn) {
            return "Online • Server connected";
        }
        return "Offline • Scanning mesh...";
    }

    public int getActiveSosReachCount() {
        String id = this.activeSosId;
        if (id == null) {
            return 0;
        }
        Set<String> set = this.sosAckPeers.get(id);
        return set == null ? 0 : set.size();
    }

    public boolean isSosActive() {
        return this.activeSosId != null;
    }

    public int getActiveSosTrustedSentCount() {
        return this.activeSosTrustedSentCount;
    }

    public boolean hasActiveSosLocation() {
        return this.hasSosLocation;
    }

    public String getActiveSosCoords() {
        if (!this.hasSosLocation) {
            return "";
        }
        return String.format(Locale.US, "%.5f,%.5f", this.lastSosLat, this.lastSosLon);
    }

    public String getActiveSosMapsUrl() {
        if (!this.hasSosLocation) {
            return "";
        }
        return "https://maps.google.com/?q=" + String.format(Locale.US, "%.5f,%.5f", this.lastSosLat, this.lastSosLon);
    }

    public String getActiveSosShareText() {
        StringBuilder sb = new StringBuilder();
        sb.append(this.activeSosBaseText.isEmpty() ? "EMERGENCY SOS! I need help right now." : this.activeSosBaseText);
        if (this.hasSosLocation) {
            sb.append("\nLocation: ").append(getActiveSosMapsUrl());
            sb.append(" (").append(getActiveSosCoords()).append(", ±").append(Math.round(this.lastSosAcc)).append("m)");
        }
        return sb.toString();
    }

    public Location getBestLastKnownLocation() {
        if (app.checkSelfPermission("android.permission.ACCESS_FINE_LOCATION") != 0
                && app.checkSelfPermission("android.permission.ACCESS_COARSE_LOCATION") != 0) {
            return null;
        }
        try {
            LocationManager lm = (LocationManager) app.getSystemService(Context.LOCATION_SERVICE);
            if (lm == null) {
                return null;
            }
            Location best = null;
            for (String prov : new String[]{LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER}) {
                try {
                    Location loc = lm.getLastKnownLocation(prov);
                    if (loc != null && (best == null || loc.getTime() > best.getTime())) {
                        best = loc;
                    }
                } catch (Exception ignored) {
                }
            }
            return best;
        } catch (SecurityException e) {
            return null;
        }
    }

    public void stopActiveSos() {
        if (this.activeSosId == null) {
            return;
        }
        stopSosLocationTracking();
        List<PrefsManager.TrustedSosPeer> trusted = app.prefs.getTrustedSosPeers();
        String safeText = "✅ I am safe now. Emergency SOS ended.";
        for (PrefsManager.TrustedSosPeer tp : trusted) {
            if (!tp.nodeId.equals(app.prefs.getNodeId())) {
                try {
                    sendTextMessage("dm:" + tp.nodeId, safeText, null);
                } catch (Exception ignored) {
                }
            }
        }
        ChatMessage note = new ChatMessage();
        note.id = MeshPacket.generateId() + "_safe";
        note.conversationId = "ch:emergency";
        note.senderId = app.prefs.getNodeId();
        note.senderName = app.prefs.getNickname();
        note.text = safeText;
        note.kind = ChatMessage.KIND_TEXT;
        note.timestamp = System.currentTimeMillis();
        note.outgoing = true;
        note.status = ChatMessage.STATUS_SENT;
        app.db.saveMessage(note);
        notifyMessageReceived(note);

        this.activeSosId = null;
        this.activeSosStartedAt = 0L;
        this.activeSosTrustedSentCount = 0;
        notifyStatusChanged();
    }

    private void startSosLocationTracking() {
        stopSosLocationTracking();
        if (!app.prefs.isSosShareLocationEnabled()) {
            return;
        }
        if (app.checkSelfPermission("android.permission.ACCESS_FINE_LOCATION") != 0
                && app.checkSelfPermission("android.permission.ACCESS_COARSE_LOCATION") != 0) {
            return;
        }
        mainHandler.post(() -> {
            if (this.activeSosId == null) {
                return;
            }
            try {
                LocationManager lm = (LocationManager) app.getSystemService(Context.LOCATION_SERVICE);
                if (lm == null) {
                    return;
                }
                LocationListener listener = new LocationListener() {
                    @Override
                    public void onLocationChanged(Location loc) {
                        handleLiveSosLocation(loc);
                    }

                    @Override
                    public void onStatusChanged(String provider, int status, Bundle extras) {
                    }

                    @Override
                    public void onProviderEnabled(String provider) {
                    }

                    @Override
                    public void onProviderDisabled(String provider) {
                    }
                };
                this.sosLocListener = listener;
                if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                    lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 15_000L, 10.0f, listener, Looper.getMainLooper());
                }
                if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                    lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 15_000L, 10.0f, listener, Looper.getMainLooper());
                }
                relayHandler.postDelayed(this.sosExpiryRunnable, SOS_LIVE_DURATION_MS);
            } catch (Exception e) {
                Log.w(TAG, "SOS GPS tracking unavailable: " + e.getMessage());
            }
        });
    }

    private void stopSosLocationTracking() {
        relayHandler.removeCallbacks(this.sosExpiryRunnable);
        LocationListener listener = this.sosLocListener;
        this.sosLocListener = null;
        if (listener != null) {
            mainHandler.post(() -> {
                try {
                    LocationManager lm = (LocationManager) app.getSystemService(Context.LOCATION_SERVICE);
                    if (lm != null) {
                        lm.removeUpdates(listener);
                    }
                } catch (Exception ignored) {
                }
            });
        }
    }

    private void handleLiveSosLocation(Location loc) {
        if (loc == null || this.activeSosId == null) {
            return;
        }
        long now = System.currentTimeMillis();
        if (now - this.activeSosStartedAt > SOS_LIVE_DURATION_MS) {
            stopActiveSos();
            return;
        }
        boolean movedEnough = true;
        if (this.hasSosLocation) {
            float[] dist = new float[1];
            Location.distanceBetween(this.lastSosLat, this.lastSosLon, loc.getLatitude(), loc.getLongitude(), dist);
            movedEnough = dist[0] >= 25.0f;
        }
        boolean shouldSend = !this.hasSosLocation || movedEnough || (now - this.lastSosLocSentAt >= SOS_LIVE_INTERVAL_MS);
        this.lastSosLat = loc.getLatitude();
        this.lastSosLon = loc.getLongitude();
        this.lastSosAcc = loc.getAccuracy();
        this.hasSosLocation = true;
        if (!shouldSend) {
            return;
        }
        this.lastSosLocSentAt = now;
        for (PrefsManager.TrustedSosPeer tp : app.prefs.getTrustedSosPeers()) {
            if (!tp.nodeId.equals(app.prefs.getNodeId())) {
                try {
                    sendLocationPin("dm:" + tp.nodeId, this.lastSosLat, this.lastSosLon, this.lastSosAcc);
                } catch (Exception ignored) {
                }
            }
        }
        notifyStatusChanged();
    }

    public List<Peer> getPendingRequestPeers() {
        List<Peer> out = new ArrayList<>();
        for (Peer p : this.livePeers.values()) {
            if (p.pendingRequest && !p.authorized && !p.blocked) {
                out.add(p);
            }
        }
        return out;
    }

    public List<Peer> getBlockedPeers() {
        List<Peer> out = new ArrayList<>();
        for (Peer p : this.livePeers.values()) {
            if (p.blocked) {
                out.add(p);
            }
        }
        out.sort((a, b) -> {
            String na = a.nickname == null ? "" : a.nickname;
            String nb = b.nickname == null ? "" : b.nickname;
            return na.compareToIgnoreCase(nb);
        });
        return out;
    }

    /** Sends a replay-resistant time-windowed AUTH_REQ token (v2). */
    public void sendAuthRequest(String targetId, String passcode) {
        long bucket = System.currentTimeMillis() / 60_000L;
        String baseHash = PrefsManager.computeNetworkPassHash(targetId, passcode);
        String token = PrefsManager.deriveAuthToken(baseHash, app.prefs.getNodeId(), bucket);
        MeshPacket pkt = new MeshPacket();
        pkt.type = MeshPacket.TYPE_AUTH_REQ;
        pkt.originId = app.prefs.getNodeId();
        pkt.originName = app.prefs.getNickname();
        pkt.targetId = targetId;
        pkt.channel = "dm";
        pkt.ttl = 4;
        pkt.payload = "v2|" + bucket + "|" + token;
        signPacket(pkt);
        markSeenAndBroadcast(pkt, null);
    }

    public void approvePeerRequest(String peerId) {
        Peer p = getPeer(peerId);
        if (p != null) {
            p.authorized = true;
            p.pendingRequest = false;
            livePeers.put(peerId, p);
            app.db.upsertPeer(p);
            notifyPeersChanged();
        }
        MeshPacket pkt = new MeshPacket();
        pkt.type = MeshPacket.TYPE_AUTH_OK;
        pkt.originId = app.prefs.getNodeId();
        pkt.originName = app.prefs.getNickname();
        pkt.targetId = peerId;
        pkt.channel = "dm";
        pkt.ttl = 4;
        pkt.payload = "APPROVED";
        signPacket(pkt);
        markSeenAndBroadcast(pkt, null);
    }

    public void denyPeerRequest(String peerId) {
        Peer p = getPeer(peerId);
        if (p != null) {
            p.authorized = false;
            p.pendingRequest = false;
            livePeers.put(peerId, p);
            app.db.upsertPeer(p);
            notifyPeersChanged();
        }
        MeshPacket pkt = new MeshPacket();
        pkt.type = MeshPacket.TYPE_AUTH_DENY;
        pkt.originId = app.prefs.getNodeId();
        pkt.originName = app.prefs.getNickname();
        pkt.targetId = peerId;
        pkt.channel = "dm";
        pkt.ttl = 4;
        pkt.payload = "DENIED";
        signPacket(pkt);
        markSeenAndBroadcast(pkt, null);
    }

    public void setPeerBlocked(String peerId, String fallbackName, boolean blocked) {
        if (peerId == null || peerId.isEmpty()) {
            return;
        }
        Peer p = getPeer(peerId);
        if (p == null) {
            p = new Peer(peerId, fallbackName);
        }
        p.blocked = blocked;
        if (blocked) {
            p.authorized = false;
            p.pendingRequest = false;
        }
        livePeers.put(peerId, p);
        app.db.upsertPeer(p);
        notifyPeersChanged();
    }

    private void signPacket(MeshPacket pkt) {
        pkt.signature = app.crypto.sign(pkt.signingInput());
    }

    private MeshPacket buildHelloPacket() {
        MeshPacket pkt = new MeshPacket();
        pkt.type = MeshPacket.TYPE_HELLO;
        pkt.originId = app.prefs.getNodeId();
        pkt.originName = app.prefs.getNickname();
        pkt.targetId = "*";
        pkt.channel = "nearby";
        pkt.ttl = 3;
        pkt.extra = app.crypto.getPublicKeyBase64();
        pkt.payload = "v3|" + app.prefs.getNetworkPrivacyMode() + "|" + app.prefs.getStatusTag();
        String myOnion = TorMeshTransport.normalizeOnionAddress(app.prefs.getMyOnionAddress());
        if (myOnion != null) {
            pkt.onion = myOnion;
        }
        signPacket(pkt);
        return pkt;
    }

    public void sendHelloBeacon() {
        markSeenAndBroadcast(buildHelloPacket(), null);
    }

    private boolean encryptPacketPayload(MeshPacket pkt, String convId, String plaintext) {
        if ("nearby".equals(convId)) {
            pkt.type = MeshPacket.TYPE_BROADCAST;
            pkt.channel = "nearby";
            pkt.targetId = "*";
            pkt.payload = plaintext;
            pkt.encrypted = false;
            return true;
        }
        if (convId.startsWith("ch:")) {
            String chName = convId.substring(3);
            Channel ch = app.db.getChannel(chName);
            pkt.type = MeshPacket.TYPE_CHANNEL;
            pkt.channel = chName;
            pkt.targetId = "*";
            if (ch != null && ch.isLocked()) {
                String enc = app.crypto.encryptForChannel(plaintext, ch.passphrase, chName);
                if (enc == null) {
                    return false;
                }
                pkt.payload = enc;
                pkt.encrypted = true;
            } else {
                pkt.payload = plaintext;
                pkt.encrypted = false;
            }
            return true;
        }
        if (convId.startsWith("dm:")) {
            String peerId = convId.substring(3);
            Peer peer = getPeer(peerId);
            pkt.type = MeshPacket.TYPE_DM;
            pkt.channel = "dm";
            pkt.targetId = peerId;
            if (peer == null || peer.publicKey == null || peer.publicKey.isEmpty()) {
                return false;
            }
            String enc = app.crypto.encryptForPeer(plaintext, peer.publicKey, pkt.packetId);
            if (enc == null) {
                return false;
            }
            pkt.payload = enc;
            pkt.encrypted = true;
            return true;
        }
        return false;
    }

    public ChatMessage sendTextMessage(String convId, String text, String replyTo) {
        String myId = app.prefs.getNodeId();
        String myName = app.prefs.getNickname();
        MeshPacket pkt = new MeshPacket();
        pkt.originId = myId;
        pkt.originName = myName;
        pkt.ttl = app.prefs.getDefaultTtl();

        ChatMessage msg = new ChatMessage();
        msg.id = pkt.packetId;
        msg.conversationId = convId;
        msg.senderId = myId;
        msg.senderName = myName;
        msg.text = text;
        msg.kind = ChatMessage.KIND_TEXT;
        msg.replyToText = replyTo == null ? "" : replyTo;
        msg.timestamp = pkt.timestamp;
        msg.outgoing = true;
        msg.hopCount = 0;
        msg.status = ChatMessage.STATUS_SENT;

        if (replyTo != null && !replyTo.isEmpty()) {
            try {
                JSONObject x = new JSONObject();
                x.put("reply", replyTo.length() > 80 ? replyTo.substring(0, 80) : replyTo);
                pkt.extra = x.toString();
            } catch (Exception ignored) {
            }
        }

        boolean encryptedOrPublic = encryptPacketPayload(pkt, convId, text);
        msg.encrypted = pkt.encrypted;

        if (!encryptedOrPublic) {
            // Never broadcast plaintext DM — keep pending until peer key is known
            msg.status = ChatMessage.STATUS_PENDING;
            app.db.saveMessage(msg);
            notifyMessageReceived(msg);
            if (convId.startsWith("dm:")) {
                sendHelloBeacon();
            }
            return msg;
        }

        signPacket(pkt);
        boolean shouldQueue = false;
        if (convId.startsWith("dm:")) {
            Peer targetPeer = getPeer(pkt.targetId);
            boolean hasOnion = targetPeer != null && targetPeer.onionAddress != null && !targetPeer.onionAddress.isEmpty();
            if (getOnlinePeerCount() == 0 || (hasOnion && !isTorActive())) {
                shouldQueue = true;
            }
        }
        if (shouldQueue) {
            msg.status = ChatMessage.STATUS_PENDING;
            app.db.enqueueOutbox(pkt.packetId, pkt.targetId, pkt.toJsonString());
        }
        app.db.saveMessage(msg);
        notifyMessageReceived(msg);
        markSeenAndBroadcast(pkt, null);
        String json = pkt.toJsonString();
        relayHandler.postDelayed(() -> {
            if (!isTorActive()) {
                broadcastOfflineRaw(json, null);
            }
        }, 2500L);
        return msg;
    }

    public ChatMessage sendSos(String note) {
        Location loc = app.prefs.isSosShareLocationEnabled() ? getBestLastKnownLocation() : null;
        if (loc != null) {
            return sendSos(note, loc.getLatitude(), loc.getLongitude(), loc.getAccuracy());
        }
        return sendSos(note, null, null, null);
    }

    public ChatMessage sendSos(String note, Double lat, Double lon, Float accuracy) {
        String myId = app.prefs.getNodeId();
        String myName = app.prefs.getNickname();
        String baseText = (note == null || note.trim().isEmpty())
                ? "EMERGENCY SOS! Need help right now."
                : "SOS: " + note.trim();
        this.activeSosBaseText = baseText;

        String extraJson = "";
        StringBuilder bodySb = new StringBuilder(baseText);
        if (lat != null && lon != null) {
            float accVal = accuracy == null ? 0.0f : accuracy;
            this.lastSosLat = lat;
            this.lastSosLon = lon;
            this.lastSosAcc = accVal;
            this.hasSosLocation = true;
            this.lastSosLocSentAt = System.currentTimeMillis();
            String coords = String.format(Locale.US, "%.5f,%.5f", lat, lon);
            bodySb.append("\n📍 GPS: ").append(coords).append(" (±").append(Math.round(accVal)).append("m)");
            bodySb.append("\nhttps://maps.google.com/?q=").append(coords);
            try {
                JSONObject x = new JSONObject();
                x.put("loc", coords);
                x.put("acc", Math.round(accVal));
                x.put("live", true);
                extraJson = x.toString();
            } catch (Exception ignored) {
            }
        } else {
            this.hasSosLocation = false;
        }
        String body = bodySb.toString();

        // 1. Broadcast SOS to 15+ nearby devices (BLE + LAN + Tor)
        MeshPacket pkt = new MeshPacket();
        pkt.type = MeshPacket.TYPE_SOS;
        pkt.originId = myId;
        pkt.originName = myName;
        pkt.targetId = "*";
        pkt.channel = "nearby";
        pkt.ttl = MeshPacket.SOS_TTL;
        pkt.payload = body;
        pkt.extra = extraJson;
        signPacket(pkt);

        ChatMessage m1 = new ChatMessage();
        m1.id = pkt.packetId;
        m1.conversationId = "nearby";
        m1.senderId = myId;
        m1.senderName = myName;
        m1.text = body;
        m1.kind = ChatMessage.KIND_SOS;
        m1.timestamp = pkt.timestamp;
        m1.outgoing = true;
        m1.status = ChatMessage.STATUS_SENT;
        app.db.saveMessage(m1);
        notifyMessageReceived(m1);

        ChatMessage m2 = new ChatMessage();
        m2.id = pkt.packetId + "_em";
        m2.conversationId = "ch:emergency";
        m2.senderId = myId;
        m2.senderName = myName;
        m2.text = body;
        m2.kind = ChatMessage.KIND_SOS;
        m2.timestamp = pkt.timestamp;
        m2.outgoing = true;
        m2.status = ChatMessage.STATUS_SENT;
        app.db.saveMessage(m2);

        this.activeSosId = pkt.packetId;
        this.activeSosStartedAt = System.currentTimeMillis();
        this.sosAckPeers.put(pkt.packetId, ConcurrentHashMap.newKeySet());
        this.sosAckCreatedAt.put(pkt.packetId, this.activeSosStartedAt);

        markSeenAndBroadcast(pkt, null);
        String json = pkt.toJsonString();
        relayHandler.postDelayed(() -> {
            if (isSosActive()) {
                broadcastPacket(pkt, json, null);
            }
        }, 2500L);

        // 2. Direct priority SOS alert to Trusted DoomChat Peers (works Online via Tor + Offline via Mesh + outbox queue)
        int trustedSent = 0;
        for (PrefsManager.TrustedSosPeer tp : app.prefs.getTrustedSosPeers()) {
            if (tp.nodeId.equals(myId)) {
                continue;
            }
            MeshPacket dpkt = new MeshPacket();
            dpkt.type = MeshPacket.TYPE_SOS;
            dpkt.originId = myId;
            dpkt.originName = myName;
            dpkt.targetId = tp.nodeId;
            dpkt.channel = "dm";
            dpkt.ttl = MeshPacket.SOS_TTL;
            dpkt.payload = body;
            dpkt.extra = extraJson;
            signPacket(dpkt);

            ChatMessage dm = new ChatMessage();
            dm.id = dpkt.packetId;
            dm.conversationId = "dm:" + tp.nodeId;
            dm.senderId = myId;
            dm.senderName = myName;
            dm.text = body;
            dm.kind = ChatMessage.KIND_SOS;
            dm.timestamp = dpkt.timestamp;
            dm.outgoing = true;
            dm.status = ChatMessage.STATUS_SENT;
            app.db.saveMessage(dm);
            notifyMessageReceived(dm);

            // Queue in outbox when peer isn't immediately reachable online so Tor reconnect delivers it
            Peer known = getPeer(tp.nodeId);
            boolean hasOnion = known != null && known.onionAddress != null && !known.onionAddress.isEmpty();
            if (getOnlinePeerCount() == 0 || (hasOnion && !isTorActive())) {
                app.db.enqueueOutbox(dpkt.packetId, tp.nodeId, dpkt.toJsonString());
            }
            markSeenAndBroadcast(dpkt, null);
            trustedSent++;
        }
        this.activeSosTrustedSentCount = trustedSent;

        // 3. Start live GPS location updates (up to 15 min) for trusted peers
        startSosLocationTracking();
        notifyStatusChanged();
        return m1;
    }

    public void sendTyping(String convId) {
        MeshPacket pkt = new MeshPacket();
        pkt.type = MeshPacket.TYPE_TYPING;
        pkt.originId = app.prefs.getNodeId();
        pkt.originName = app.prefs.getNickname();
        pkt.ttl = 1;
        routeTarget(pkt, convId);
        pkt.payload = "1";
        markSeenAndBroadcast(pkt, null);
    }

    public void sendReaction(String convId, String msgId, String emoji) {
        app.db.addReaction(msgId, emoji);
        notifyMessageUpdated(convId, msgId);
        MeshPacket pkt = new MeshPacket();
        pkt.type = MeshPacket.TYPE_REACTION;
        pkt.originId = app.prefs.getNodeId();
        pkt.originName = app.prefs.getNickname();
        pkt.ttl = 3;
        routeTarget(pkt, convId);
        pkt.extra = msgId;
        pkt.payload = emoji;
        signPacket(pkt);
        markSeenAndBroadcast(pkt, null);
    }

    public void sendReadReceipt(String peerId, String msgId) {
        if (!app.prefs.isReadReceiptsEnabled()) {
            return;
        }
        MeshPacket pkt = new MeshPacket();
        pkt.type = MeshPacket.TYPE_READ;
        pkt.originId = app.prefs.getNodeId();
        pkt.originName = app.prefs.getNickname();
        pkt.targetId = peerId;
        pkt.channel = "dm";
        pkt.ttl = app.prefs.getDefaultTtl();
        pkt.payload = msgId;
        signPacket(pkt);
        markSeenAndBroadcast(pkt, null);
    }

    /** Sends contacts, polls, or events — encrypting envelope for DMs & locked channels. */
    public ChatMessage sendStructuredMessage(String convId, String kind, String displayText, JSONObject extraObj) {
        String myId = app.prefs.getNodeId();
        String myName = app.prefs.getNickname();
        MeshPacket pkt = new MeshPacket();
        pkt.originId = myId;
        pkt.originName = myName;
        pkt.ttl = app.prefs.getDefaultTtl();

        String envelope = "";
        try {
            JSONObject env = new JSONObject();
            env.put("text", displayText);
            env.put("extra", extraObj);
            envelope = env.toString();
        } catch (Exception ignored) {
        }

        ChatMessage msg = new ChatMessage();
        msg.id = pkt.packetId;
        msg.conversationId = convId;
        msg.senderId = myId;
        msg.senderName = myName;
        msg.text = displayText;
        msg.kind = kind;
        msg.mediaName = extraObj.toString();
        msg.timestamp = pkt.timestamp;
        msg.outgoing = true;
        msg.status = ChatMessage.STATUS_SENT;

        if ("nearby".equals(convId) || (convId.startsWith("ch:") && !isChannelLocked(convId.substring(3)))) {
            routeTarget(pkt, convId);
            pkt.type = "nearby".equals(convId) ? MeshPacket.TYPE_BROADCAST : MeshPacket.TYPE_CHANNEL;
            pkt.payload = displayText;
            pkt.extra = extraObj.toString();
        } else {
            if (!encryptPacketPayload(pkt, convId, envelope)) {
                msg.status = ChatMessage.STATUS_PENDING;
                app.db.saveMessage(msg);
                notifyMessageReceived(msg);
                return msg;
            }
            pkt.extra = "{\"env\":1}";
            msg.encrypted = true;
        }
        signPacket(pkt);
        app.db.saveMessage(msg);
        notifyMessageReceived(msg);
        markSeenAndBroadcast(pkt, null);
        String json = pkt.toJsonString();
        relayHandler.postDelayed(() -> broadcastRaw(json, null), 2500L);
        return msg;
    }

    public void sendPollVote(String convId, String msgId, int optionIndex) {
        String myId = app.prefs.getNodeId();
        applyPollVoteLocal(convId, msgId, myId, optionIndex);
        MeshPacket pkt = new MeshPacket();
        pkt.type = MeshPacket.TYPE_POLL_VOTE;
        pkt.originId = myId;
        pkt.originName = app.prefs.getNickname();
        pkt.ttl = 3;
        routeTarget(pkt, convId);
        pkt.extra = msgId;
        pkt.payload = String.valueOf(optionIndex);
        signPacket(pkt);
        markSeenAndBroadcast(pkt, null);
    }

    private void applyPollVoteLocal(String convId, String msgId, String voterId, int optionIdx) {
        ChatMessage m = app.db.getMessageById(msgId);
        if (m == null || !ChatMessage.KIND_POLL.equals(m.kind)) {
            return;
        }
        try {
            JSONObject obj = new JSONObject(m.mediaName);
            JSONObject votes = obj.optJSONObject("votes");
            if (votes == null) {
                votes = new JSONObject();
                obj.put("votes", votes);
            }
            votes.put(voterId, optionIdx);
            app.db.updateMessageMediaName(msgId, obj.toString());
            notifyMessageUpdated(convId, msgId);
        } catch (Exception ignored) {
        }
    }

    /** Sends an offline GPS pin — encrypted inside DMs & locked channels! */
    public ChatMessage sendLocationPin(String convId, double lat, double lon, float accuracy) {
        String coords = String.format(Locale.US, "%.5f,%.5f", lat, lon);
        String text = "📍 Offline GPS Location\n" + coords + " (±" + Math.round(accuracy) + "m)";
        JSONObject extra = new JSONObject();
        try {
            extra.put("loc", coords);
            extra.put("acc", Math.round(accuracy));
        } catch (Exception ignored) {
        }
        ChatMessage msg = sendStructuredMessage(convId, ChatMessage.KIND_LOCATION, text, extra);
        msg.mediaName = coords;
        app.db.updateMessageMediaName(msg.id, coords);
        return msg;
    }

    public ChatMessage sendFileOrImage(String convId, String fileName, String kind,
                                       byte[] rawBytes, String localPath) {
        return sendFileOrImage(convId, fileName, kind, rawBytes, localPath, 0);
    }

    public ChatMessage sendFileOrImage(String convId, String fileName, String kind,
                                       byte[] rawBytes, String localPath, int durationSec) {
        String myId = app.prefs.getNodeId();
        String myName = app.prefs.getNickname();
        String fileId = MeshPacket.generateId();

        byte[] payload = rawBytes;
        boolean gzipped = false;
        try {
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            try (GZIPOutputStream gz = new GZIPOutputStream(baos) {{
                this.def.setLevel(6);
            }}) {
                gz.write(rawBytes);
            }
            byte[] comp = baos.toByteArray();
            if (comp.length > 0 && comp.length < rawBytes.length * 0.96d) {
                payload = comp;
                gzipped = true;
            }
        } catch (Exception ignored) {
        }

        // Encrypt raw media bytes for DMs and passphrase-locked channels
        boolean encrypted = false;
        if (convId.startsWith("dm:")) {
            Peer peer = getPeer(convId.substring(3));
            if (peer != null && peer.publicKey != null && !peer.publicKey.isEmpty()) {
                byte[] enc = app.crypto.encryptBytesForPeer(payload, peer.publicKey);
                if (enc != null) {
                    payload = enc;
                    encrypted = true;
                }
            }
        } else if (convId.startsWith("ch:")) {
            String chName = convId.substring(3);
            Channel ch = app.db.getChannel(chName);
            if (ch != null && ch.isLocked()) {
                byte[] enc = app.crypto.encryptBytesForChannel(payload, ch.passphrase, chName);
                if (enc != null) {
                    payload = enc;
                    encrypted = true;
                }
            }
        }

        boolean lanOnly = hasLanConnection() && (bleTransport == null || bleTransport.getConnectedCount() == 0);
        int chunkSize = lanOnly ? LAN_CHUNK_RAW_BYTES : BLE_CHUNK_RAW_BYTES;
        int totalChunks = Math.max(1, (int) Math.ceil((double) payload.length / chunkSize));

        String targetId = "*";
        String channel = "nearby";
        if (convId.startsWith("dm:")) {
            targetId = convId.substring(3);
            channel = "dm";
        } else if (convId.startsWith("ch:")) {
            channel = convId.substring(3);
        }

        OutgoingFile out = new OutgoingFile();
        out.id = fileId;
        out.fileName = fileName;
        out.targetId = targetId;
        out.channel = channel;
        out.payloadBytes = payload;
        out.chunkSize = chunkSize;
        out.totalChunks = totalChunks;
        out.createdAt = System.currentTimeMillis();
        sentFilesCache.put(fileId, out);

        ChatMessage msg = new ChatMessage();
        msg.id = fileId;
        msg.conversationId = convId;
        msg.senderId = myId;
        msg.senderName = myName;
        msg.text = ChatMessage.KIND_IMAGE.equals(kind)
                ? "Photo: " + fileName
                : (ChatMessage.KIND_VOICE.equals(kind)
                        ? "🎤 Voice note (" + durationSec + "s)"
                        : "File: " + fileName);
        msg.kind = kind;
        msg.mediaPath = localPath;
        msg.mediaName = fileName;
        msg.mediaSize = rawBytes.length;
        msg.durationSec = durationSec;
        msg.encrypted = encrypted;
        msg.timestamp = System.currentTimeMillis();
        msg.outgoing = true;
        msg.status = ChatMessage.STATUS_SENT;
        app.db.saveMessage(msg);
        notifyMessageReceived(msg);

        try {
            JSONObject meta = new JSONObject();
            meta.put("fid", fileId);
            meta.put("name", fileName);
            meta.put("kind", kind);
            meta.put("size", rawBytes.length);
            meta.put("dur", durationSec);
            meta.put("gz", gzipped ? 1 : 0);
            meta.put("enc", encrypted ? 1 : 0);
            meta.put("chunks", totalChunks);

            MeshPacket pkt = new MeshPacket();
            pkt.type = MeshPacket.TYPE_FILE_META;
            pkt.originId = myId;
            pkt.originName = myName;
            pkt.targetId = targetId;
            pkt.channel = channel;
            pkt.ttl = 3;
            pkt.encrypted = encrypted;
            pkt.payload = meta.toString();
            signPacket(pkt);
            markSeenAndBroadcast(pkt, null);
        } catch (Exception ignored) {
        }

        int paceMs = lanOnly ? 10 : 85;
        ioExecutor.execute(() -> {
            notifyFileProgress(fileId, "Sending " + fileName, 0, totalChunks);
            for (int i = 0; i < totalChunks; i++) {
                sendSingleChunk(out, i, myId, myName);
                if (i % 2 == 0 || i == totalChunks - 1) {
                    notifyFileProgress(fileId, "Sending " + fileName, i + 1, totalChunks);
                }
                try {
                    Thread.sleep(paceMs);
                } catch (InterruptedException e) {
                    return;
                }
            }
        });
        return msg;
    }

    private void sendSingleChunk(OutgoingFile out, int idx, String myId, String myName) {
        int start = out.chunkSize * idx;
        if (start >= out.payloadBytes.length) {
            return;
        }
        int len = Math.min(out.chunkSize, out.payloadBytes.length - start);
        byte[] slice = new byte[len];
        System.arraycopy(out.payloadBytes, start, slice, 0, len);
        MeshPacket pkt = new MeshPacket();
        pkt.type = MeshPacket.TYPE_FILE_CHUNK;
        pkt.originId = myId;
        pkt.originName = myName;
        pkt.targetId = out.targetId;
        pkt.channel = out.channel;
        pkt.ttl = 3;
        pkt.extra = out.id + ":" + idx + ":" + out.totalChunks;
        pkt.payload = Base64.encodeToString(slice, Base64.NO_WRAP);
        markSeenAndBroadcast(pkt, null);
    }

    private void sendFileNack(IncomingFile f, List<Integer> missing) {
        try {
            JSONObject obj = new JSONObject();
            obj.put("fid", f.id);
            JSONArray arr = new JSONArray();
            for (Integer idx : missing) {
                arr.put(idx);
            }
            obj.put("m", arr);
            MeshPacket pkt = new MeshPacket();
            pkt.type = MeshPacket.TYPE_FILE_NACK;
            pkt.originId = app.prefs.getNodeId();
            pkt.originName = app.prefs.getNickname();
            pkt.targetId = f.senderId;
            pkt.channel = "dm";
            pkt.ttl = 3;
            pkt.payload = obj.toString();
            signPacket(pkt);
            markSeenAndBroadcast(pkt, null);
        } catch (Exception ignored) {
        }
    }

    private void handleFileNack(MeshPacket pkt) {
        try {
            JSONObject obj = new JSONObject(pkt.payload);
            OutgoingFile out = sentFilesCache.get(obj.optString("fid", ""));
            JSONArray arr = obj.optJSONArray("m");
            if (out == null || arr == null) {
                return;
            }
            String myId = app.prefs.getNodeId();
            String myName = app.prefs.getNickname();
            ioExecutor.execute(() -> {
                for (int i = 0; i < arr.length(); i++) {
                    int idx = arr.optInt(i, -1);
                    if (idx >= 0 && idx < out.totalChunks) {
                        sendSingleChunk(out, idx, myId, myName);
                        try {
                            Thread.sleep(75L);
                        } catch (InterruptedException e) {
                            return;
                        }
                    }
                }
            });
        } catch (Exception ignored) {
        }
    }

    public void onTransportPeerConnected() {
        sendHelloBeacon();
        flushOutbox();
        notifyStatusChanged();
    }

    public void flushOutbox() {
        List<String> list = app.db.getOutboxPacketsJson(30);
        for (String json : list) {
            MeshPacket pkt = MeshPacket.fromJsonString(json);
            if (pkt != null) {
                broadcastRaw(pkt.toJsonString(), null);
            }
        }
    }

    public void handleIncomingJson(String raw, String transport, String sourceAddr, int rssi) {
        MeshPacket pkt = MeshPacket.fromJsonString(raw);
        if (pkt == null) {
            return;
        }
        String myId = app.prefs.getNodeId();
        if (myId.equals(pkt.originId) || !seenIds.add(pkt.packetId)) {
            return;
        }
        boolean isSos = MeshPacket.TYPE_SOS.equals(pkt.type) || MeshPacket.TYPE_SOS_ACK.equals(pkt.type);
        Peer known = livePeers.get(pkt.originId);
        if (!isSos && known != null && known.blocked) {
            return;
        }
        // Verify signature on HELLO if present
        if (MeshPacket.TYPE_HELLO.equals(pkt.type)
                && pkt.signature != null && !pkt.signature.isEmpty()
                && pkt.extra != null && !pkt.extra.isEmpty()
                && !CryptoManager.verify(pkt.signingInput(), pkt.signature, pkt.extra)) {
            Log.w(TAG, "Dropped forged HELLO signature from " + pkt.originId);
            return;
        }
        if ("LAN".equals(transport) && pkt.hopCount == 0 && lanTransport != null && sourceAddr != null) {
            lanTransport.mapNodeIp(pkt.originId, sourceAddr);
        }
        updatePeerFromPacket(pkt, transport, rssi);

        boolean forMe = myId.equals(pkt.targetId);
        boolean broadcast = "*".equals(pkt.targetId);
        String privacy = app.prefs.getNetworkPrivacyMode();
        if (forMe && !isSos && isGatedPacketType(pkt.type)) {
            Peer peer = livePeers.get(pkt.originId);
            boolean auth = peer != null && peer.authorized;
            if ("LOCKED".equals(privacy) && !auth) {
                return;
            }
            if ("REQUEST".equals(privacy) && !auth) {
                if (peer != null && !peer.pendingRequest) {
                    peer.pendingRequest = true;
                    livePeers.put(peer.nodeId, peer);
                    app.db.upsertPeer(peer);
                    notifyPeersChanged();
                    app.notifications.showMessageNotification(
                            "nearby", "✋ Message Request",
                            pkt.originName + " wants to connect — open Peers tab to Accept/Decline",
                            false, false);
                }
                return;
            }
        }

        switch (pkt.type) {
            case MeshPacket.TYPE_HELLO:
                handleHello(pkt);
                break;
            case MeshPacket.TYPE_BROADCAST:
                if (broadcast) {
                    handleChatMessage(pkt, "nearby", false);
                }
                break;
            case MeshPacket.TYPE_CHANNEL:
                if (broadcast) {
                    handleChannelMessage(pkt);
                }
                break;
            case MeshPacket.TYPE_DM:
                if (forMe) {
                    handleDmMessage(pkt);
                }
                break;
            case MeshPacket.TYPE_SOS:
                handleSosMessage(pkt);
                break;
            case MeshPacket.TYPE_SOS_ACK:
                if (forMe) {
                    sosAckPeers.computeIfAbsent(pkt.payload, k -> ConcurrentHashMap.newKeySet())
                            .add(pkt.originId);
                    sosAckCreatedAt.putIfAbsent(pkt.payload, System.currentTimeMillis());
                    notifyStatusChanged();
                }
                break;
            case MeshPacket.TYPE_AUTH_REQ:
                if (forMe) {
                    handleAuthReq(pkt);
                }
                break;
            case MeshPacket.TYPE_AUTH_OK:
                if (forMe) {
                    Peer p = getPeer(pkt.originId);
                    if (p != null) {
                        p.authorized = true;
                        livePeers.put(p.nodeId, p);
                        app.db.upsertPeer(p);
                        notifyPeersChanged();
                        notifyStatusChanged();
                    }
                }
                break;
            case MeshPacket.TYPE_AUTH_DENY:
                if (forMe) {
                    Peer p = getPeer(pkt.originId);
                    if (p != null) {
                        p.authorized = false;
                        livePeers.put(p.nodeId, p);
                        app.db.upsertPeer(p);
                        notifyPeersChanged();
                    }
                    if ("INVITE_INVALID".equals(pkt.payload)) {
                        app.notifications.showMessageNotification(
                                "nearby", "Invite Rejected",
                                pkt.originName + " rejected your invite (expired, used, or revoked).",
                                false, false);
                    }
                }
                break;
            case MeshPacket.TYPE_ACK:
                if (forMe) {
                    app.db.updateMessageStatus(pkt.payload, ChatMessage.STATUS_DELIVERED);
                    app.db.removeOutbox(pkt.payload);
                    notifyMessageUpdated("dm:" + pkt.originId, pkt.payload);
                }
                break;
            case MeshPacket.TYPE_READ:
                if (forMe) {
                    app.db.updateMessageStatus(pkt.payload, ChatMessage.STATUS_READ);
                    notifyMessageUpdated("dm:" + pkt.originId, pkt.payload);
                }
                break;
            case MeshPacket.TYPE_TYPING:
                if (forMe || broadcast) {
                    notifyTyping(convIdFor(pkt, forMe), pkt.originName);
                }
                break;
            case MeshPacket.TYPE_REACTION:
                if (forMe || broadcast) {
                    String conv = convIdFor(pkt, forMe);
                    app.db.addReaction(pkt.extra, pkt.payload);
                    notifyMessageUpdated(conv, pkt.extra);
                }
                break;
            case MeshPacket.TYPE_FILE_META:
                if (forMe || broadcast) {
                    handleFileMeta(pkt);
                }
                break;
            case MeshPacket.TYPE_FILE_CHUNK:
                if (forMe || broadcast) {
                    handleFileChunk(pkt);
                }
                break;
            case MeshPacket.TYPE_FILE_NACK:
                if (forMe) {
                    handleFileNack(pkt);
                }
                break;
            case MeshPacket.TYPE_CALL_SIGNAL:
                if (forMe) {
                    handleCallSignal(pkt, sourceAddr);
                }
                break;
            case MeshPacket.TYPE_POLL_VOTE:
                if (forMe || broadcast) {
                    try {
                        applyPollVoteLocal(convIdFor(pkt, forMe), pkt.extra, pkt.originId,
                                Integer.parseInt(pkt.payload));
                    } catch (NumberFormatException ignored) {
                    }
                }
                break;
            default:
                break;
        }

        if ((app.prefs.isRelayEnabled() || isSos) && pkt.ttl > 0 && !forMe) {
            MeshPacket relay = pkt.copyForRelay();
            int delay = isSos ? random.nextInt(140) + 60 : random.nextInt(260) + 120;
            relayHandler.postDelayed(() -> {
                totalRelayedCount++;
                broadcastRaw(relay.toJsonString(), sourceAddr);
            }, delay);
        }
    }

    private void handleAuthReq(MeshPacket pkt) {
        String payload = pkt.payload == null ? "" : pkt.payload;
        boolean ok = false;
        boolean isInvite = false;
        if (payload.startsWith("v2|")) {
            String[] parts = payload.split("\\|", 3);
            if (parts.length == 3) {
                try {
                    long bucket = Long.parseLong(parts[1]);
                    ok = app.prefs.verifyNetworkPasscodeToken(pkt.originId, parts[2], bucket);
                } catch (NumberFormatException ignored) {
                }
            }
        } else if (payload.startsWith("inv1|")) {
            isInvite = true;
            String rawTok = payload.substring(5).trim();
            Peer known = getPeer(pkt.originId);
            String verifyKey = (known != null && known.publicKey != null && !known.publicKey.isEmpty())
                    ? known.publicKey : pkt.extra;
            if (verifyKey != null && !verifyKey.isEmpty()
                    && pkt.signature != null && !pkt.signature.isEmpty()
                    && CryptoManager.verify(pkt.signingInput(), pkt.signature, verifyKey)) {
                if (known != null && (known.publicKey == null || known.publicKey.isEmpty())) {
                    known.publicKey = verifyKey;
                    known.fingerprint = CryptoManager.fingerprintOf(verifyKey);
                    livePeers.put(known.nodeId, known);
                    app.db.upsertPeer(known);
                }
                ok = app.db.consumeInviteToken(rawTok, pkt.originId);
            }
        }
        if (ok) {
            approvePeerRequest(pkt.originId);
            if (isInvite) {
                app.notifications.showMessageNotification(
                        "dm:" + pkt.originId, "Invite Link Accepted",
                        pkt.originName + " joined via your invite link.",
                        false, false);
            }
        } else if (isInvite) {
            sendAuthDenyReason(pkt.originId, "INVITE_INVALID");
        } else {
            denyPeerRequest(pkt.originId);
        }
    }

    private void sendAuthDenyReason(String peerId, String reason) {
        MeshPacket pkt = new MeshPacket();
        pkt.type = MeshPacket.TYPE_AUTH_DENY;
        pkt.originId = app.prefs.getNodeId();
        pkt.originName = app.prefs.getNickname();
        pkt.targetId = peerId;
        pkt.channel = "dm";
        pkt.ttl = 4;
        pkt.payload = reason;
        signPacket(pkt);
        markSeenAndBroadcast(pkt, null);
    }

    private static boolean isGatedPacketType(String type) {
        return MeshPacket.TYPE_DM.equals(type)
                || MeshPacket.TYPE_CALL_SIGNAL.equals(type)
                || MeshPacket.TYPE_FILE_META.equals(type)
                || MeshPacket.TYPE_FILE_CHUNK.equals(type)
                || MeshPacket.TYPE_FILE_NACK.equals(type)
                || MeshPacket.TYPE_TYPING.equals(type)
                || MeshPacket.TYPE_REACTION.equals(type)
                || MeshPacket.TYPE_READ.equals(type);
    }

    private static String convIdFor(MeshPacket pkt, boolean forMe) {
        if (forMe) {
            return "dm:" + pkt.originId;
        }
        return "nearby".equals(pkt.channel) ? "nearby" : "ch:" + pkt.channel;
    }

    private boolean isChannelLocked(String chName) {
        Channel ch = app.db.getChannel(chName);
        return ch != null && ch.isLocked();
    }

    private void routeTarget(MeshPacket pkt, String convId) {
        if (convId.startsWith("dm:")) {
            pkt.targetId = convId.substring(3);
            pkt.channel = "dm";
        } else if (convId.startsWith("ch:")) {
            pkt.targetId = "*";
            pkt.channel = convId.substring(3);
        } else {
            pkt.targetId = "*";
            pkt.channel = "nearby";
        }
    }

    private void updatePeerFromPacket(MeshPacket pkt, String transport, int rssi) {
        Peer peer = livePeers.get(pkt.originId);
        if (peer == null) {
            peer = new Peer(pkt.originId, pkt.originName);
        } else if (pkt.originName != null && !pkt.originName.isEmpty()) {
            peer.nickname = pkt.originName;
        }
        peer.lastSeen = System.currentTimeMillis();
        peer.hopCount = pkt.hopCount;
        if (rssi != 0 && pkt.hopCount == 0) {
            peer.rssi = rssi;
        }
        if (pkt.hopCount > 0) {
            if (peer.transport == null || "RELAY".equals(peer.transport)) {
                peer.transport = "RELAY";
            }
        } else if (transport != null) {
            if (peer.transport == null || "RELAY".equals(peer.transport)) {
                peer.transport = transport;
            } else if (!peer.transport.contains(transport)) {
                peer.transport = peer.transport + "+" + transport;
            }
        }
        if (MeshPacket.TYPE_HELLO.equals(pkt.type)) {
            if (pkt.onion != null && !pkt.onion.isEmpty()) {
                String normOnion = TorMeshTransport.normalizeOnionAddress(pkt.onion);
                if (normOnion != null) {
                    peer.onionAddress = normOnion;
                }
            }
            if (pkt.extra != null && !pkt.extra.isEmpty()) {
                // TOFU key pinning: never silently overwrite an existing peer's public key
                if (peer.publicKey == null || peer.publicKey.isEmpty()) {
                    peer.publicKey = pkt.extra;
                    peer.fingerprint = CryptoManager.fingerprintOf(pkt.extra);
                } else if (!peer.publicKey.equals(pkt.extra)) {
                    Log.w(TAG, "Blocked silent public key change for peer " + peer.nodeId);
                }
            }
            if (pkt.payload != null && pkt.payload.startsWith("v3|")) {
                String[] parts = pkt.payload.split("\\|", 3);
                if (parts.length >= 2) {
                    peer.privacyMode = parts[1];
                }
                if (parts.length >= 3) {
                    peer.statusTag = parts[2];
                }
            } else if (pkt.payload != null && pkt.payload.startsWith("v2|")) {
                peer.statusTag = pkt.payload.substring(3);
            }
        }
        livePeers.put(peer.nodeId, peer);
        app.db.upsertPeer(peer);
        notifyPeersChanged();
        notifyStatusChanged();
    }

    private void handleHello(MeshPacket pkt) {
        long now = System.currentTimeMillis();
        Long last = lastHelloReply.get(pkt.originId);
        if (last == null || now - last > 15_000L) {
            lastHelloReply.put(pkt.originId, now);
            relayHandler.postDelayed(this::sendHelloBeacon, random.nextInt(400) + 300);
        }
        flushOutbox();
    }

    private void unwrapEnvelopeIfPresent(MeshPacket pkt, String decrypted) {
        if (pkt.extra != null && pkt.extra.contains("\"env\":1")) {
            try {
                JSONObject env = new JSONObject(decrypted);
                pkt.payload = env.optString("text", decrypted);
                JSONObject x = env.optJSONObject("extra");
                if (x != null) {
                    pkt.extra = x.toString();
                }
                return;
            } catch (Exception ignored) {
            }
        }
        pkt.payload = decrypted;
    }

    private void handleChannelMessage(MeshPacket pkt) {
        String chName = pkt.channel == null ? "general" : pkt.channel.toLowerCase().trim();
        Channel ch = app.db.getChannel(chName);
        if (ch == null) {
            ch = new Channel(chName, "Discovered mesh channel", "");
            app.db.saveChannel(ch);
        }
        boolean decryptedOk = false;
        if (pkt.encrypted) {
            if (ch.isLocked()) {
                String plain = app.crypto.decryptForChannel(pkt.payload, ch.passphrase, chName);
                if (plain != null) {
                    decryptedOk = true;
                    unwrapEnvelopeIfPresent(pkt, plain);
                } else {
                    pkt.payload = "🔒 Encrypted message (wrong or missing channel passphrase)";
                }
            } else {
                pkt.payload = "🔒 Encrypted channel message — set passphrase in Channels tab";
            }
        }
        handleChatMessage(pkt, "ch:" + chName, decryptedOk);
    }

    private void handleDmMessage(MeshPacket pkt) {
        boolean decryptedOk = false;
        if (pkt.encrypted) {
            Peer peer = getPeer(pkt.originId);
            if (peer != null && peer.publicKey != null && !peer.publicKey.isEmpty()) {
                String plain = app.crypto.decryptFromPeer(pkt.payload, peer.publicKey, pkt.packetId);
                if (plain != null) {
                    decryptedOk = true;
                    unwrapEnvelopeIfPresent(pkt, plain);
                } else {
                    pkt.payload = "🔒 Could not decrypt DM (key mismatch)";
                }
            } else {
                pkt.payload = "🔒 Encrypted DM (waiting for peer public key)";
            }
        }
        handleChatMessage(pkt, "dm:" + pkt.originId, decryptedOk);
        // Only send delivery ACK for authenticated/decrypted messages
        if (decryptedOk || !pkt.encrypted) {
            MeshPacket ack = new MeshPacket();
            ack.type = MeshPacket.TYPE_ACK;
            ack.originId = app.prefs.getNodeId();
            ack.originName = app.prefs.getNickname();
            ack.targetId = pkt.originId;
            ack.channel = "dm";
            ack.ttl = app.prefs.getDefaultTtl();
            ack.payload = pkt.packetId;
            signPacket(ack);
            markSeenAndBroadcast(ack, null);
        }
    }

    private void handleSosMessage(MeshPacket pkt) {
        String myId = app.prefs.getNodeId();
        boolean isDirect = myId.equals(pkt.targetId);
        String primaryConv = isDirect ? ("dm:" + pkt.originId) : "nearby";
        String notifTitle = isDirect ? ("TRUSTED CIRCLE • " + pkt.originName) : pkt.originName;

        ChatMessage m1 = new ChatMessage();
        m1.id = pkt.packetId;
        m1.conversationId = primaryConv;
        m1.senderId = pkt.originId;
        m1.senderName = pkt.originName;
        m1.text = pkt.payload;
        m1.kind = ChatMessage.KIND_SOS;
        m1.timestamp = pkt.timestamp;
        m1.outgoing = false;
        m1.hopCount = pkt.hopCount;
        m1.status = ChatMessage.STATUS_DELIVERED;
        app.db.saveMessage(m1);
        app.db.incrementUnread(primaryConv);

        ChatMessage m2 = new ChatMessage();
        m2.id = pkt.packetId + "_em";
        m2.conversationId = "ch:emergency";
        m2.senderId = pkt.originId;
        m2.senderName = pkt.originName;
        m2.text = pkt.payload;
        m2.kind = ChatMessage.KIND_SOS;
        m2.timestamp = pkt.timestamp;
        m2.outgoing = false;
        m2.hopCount = pkt.hopCount;
        m2.status = ChatMessage.STATUS_DELIVERED;
        app.db.saveMessage(m2);

        notifyMessageReceived(m1);
        app.notifications.showMessageNotification(primaryConv, notifTitle, pkt.payload, false, true);

        MeshPacket ack = new MeshPacket();
        ack.type = MeshPacket.TYPE_SOS_ACK;
        ack.originId = myId;
        ack.originName = app.prefs.getNickname();
        ack.targetId = pkt.originId;
        ack.channel = "dm";
        ack.ttl = MeshPacket.SOS_TTL;
        ack.payload = pkt.packetId;
        signPacket(ack);
        markSeenAndBroadcast(ack, null);
    }

    private void handleChatMessage(MeshPacket pkt, String convId, boolean decrypted) {
        ChatMessage msg = new ChatMessage();
        msg.id = pkt.packetId;
        msg.conversationId = convId;
        msg.senderId = pkt.originId;
        msg.senderName = pkt.originName;
        msg.text = pkt.payload;
        msg.kind = ChatMessage.KIND_TEXT;
        msg.timestamp = pkt.timestamp;
        msg.outgoing = false;
        msg.encrypted = decrypted || pkt.encrypted;
        msg.hopCount = pkt.hopCount;
        msg.status = ChatMessage.STATUS_DELIVERED;

        if (pkt.extra != null && pkt.extra.startsWith("{")) {
            try {
                JSONObject x = new JSONObject(pkt.extra);
                msg.replyToText = x.optString("reply", "");
                if (x.has("loc")) {
                    msg.kind = ChatMessage.KIND_LOCATION;
                    msg.mediaName = x.optString("loc", "");
                } else if (x.has("ct")) {
                    msg.kind = ChatMessage.KIND_CONTACT;
                    msg.mediaName = pkt.extra;
                } else if (x.has("poll")) {
                    msg.kind = ChatMessage.KIND_POLL;
                    msg.mediaName = pkt.extra;
                } else if (x.has("ev")) {
                    msg.kind = ChatMessage.KIND_EVENT;
                    msg.mediaName = pkt.extra;
                }
            } catch (Exception ignored) {
            }
        }
        app.db.saveMessage(msg);
        if (!convId.equals(app.activeConversationId)) {
            app.db.incrementUnread(convId);
        }
        notifyMessageReceived(msg);
        boolean isDm = convId.startsWith("dm:");
        String title = isDm ? pkt.originName
                : ("nearby".equals(convId) ? "Nearby • " + pkt.originName : "#" + pkt.channel + " • " + pkt.originName);
        app.notifications.showMessageNotification(convId, title, msg.text, isDm, false);
    }

    private void handleFileMeta(MeshPacket pkt) {
        if (pendingFiles.size() >= MAX_PENDING_FILES) {
            Log.w(TAG, "Ignoring FILE_META: too many pending transfers");
            return;
        }
        try {
            JSONObject obj = new JSONObject(pkt.payload);
            String fid = obj.getString("fid");
            if (pendingFiles.containsKey(fid)) {
                return;
            }
            IncomingFile f = new IncomingFile();
            f.id = fid;
            f.senderId = pkt.originId;
            f.senderName = pkt.originName;
            f.fileName = obj.optString("name", "file.bin");
            f.kind = obj.optString("kind", ChatMessage.KIND_FILE);
            f.fileSize = Math.max(0L, obj.optLong("size", 0L));
            f.durationSec = Math.max(0, obj.optInt("dur", 0));
            f.gzipped = obj.optInt("gz", 0) == 1;
            f.encrypted = obj.optInt("enc", 0) == 1;
            f.totalChunks = Math.max(1, Math.min(MAX_FILE_CHUNKS, obj.optInt("chunks", 1)));
            f.chunks = new byte[f.totalChunks][];
            f.targetId = pkt.targetId;
            f.hopCount = pkt.hopCount;
            f.lastChunkAt = System.currentTimeMillis();
            if (app.prefs.getNodeId().equals(pkt.targetId)) {
                f.convId = "dm:" + pkt.originId;
            } else if (!"nearby".equals(pkt.channel)) {
                f.convId = "ch:" + pkt.channel;
            } else {
                f.convId = "nearby";
            }
            pendingFiles.put(fid, f);
            notifyFileProgress(fid, f.fileName, 0, f.totalChunks);
        } catch (Exception e) {
            Log.e(TAG, "FILE_META parse error", e);
        }
    }

    private void handleFileChunk(MeshPacket pkt) {
        if (pkt.extra == null || !pkt.extra.contains(":")) {
            return;
        }
        String[] parts = pkt.extra.split(":");
        if (parts.length < 3) {
            return;
        }
        String fid = parts[0];
        int idx;
        try {
            idx = Integer.parseInt(parts[1]);
        } catch (NumberFormatException e) {
            return;
        }
        IncomingFile f = pendingFiles.get(fid);
        if (f == null || f.senderId == null || !f.senderId.equals(pkt.originId)
                || idx < 0 || idx >= f.totalChunks) {
            return;
        }
        if (f.chunks[idx] == null) {
            try {
                f.chunks[idx] = Base64.decode(pkt.payload, Base64.NO_WRAP);
            } catch (IllegalArgumentException e) {
                return;
            }
            f.receivedCount++;
            f.lastChunkAt = System.currentTimeMillis();
            notifyFileProgress(fid, f.fileName, f.receivedCount, f.totalChunks);
        }
        if (f.receivedCount >= f.totalChunks) {
            pendingFiles.remove(fid);
            ioExecutor.execute(() -> assembleAndSaveFile(f));
        }
    }

    private void assembleAndSaveFile(IncomingFile f) {
        try {
            ByteArrayOutputStream rawOut = new ByteArrayOutputStream();
            int total = 0;
            for (byte[] chunk : f.chunks) {
                if (chunk != null) {
                    total += chunk.length;
                    if (total > MAX_DECOMPRESSED_BYTES + 65536) {
                        throw new IllegalStateException("Incoming file exceeds max allowed size");
                    }
                    rawOut.write(chunk);
                }
            }
            byte[] data = rawOut.toByteArray();
            if (f.encrypted) {
                if (f.convId.startsWith("dm:")) {
                    Peer peer = getPeer(f.senderId);
                    if (peer == null || peer.publicKey == null || peer.publicKey.isEmpty()) {
                        throw new IllegalStateException("Missing sender public key for encrypted file");
                    }
                    byte[] dec = app.crypto.decryptBytesFromPeer(data, peer.publicKey);
                    if (dec == null) {
                        throw new IllegalStateException("File decryption failed");
                    }
                    data = dec;
                } else if (f.convId.startsWith("ch:")) {
                    String chName = f.convId.substring(3);
                    Channel ch = app.db.getChannel(chName);
                    if (ch == null || !ch.isLocked()) {
                        throw new IllegalStateException("Missing channel passphrase for encrypted file");
                    }
                    byte[] dec = app.crypto.decryptBytesFromChannel(data, ch.passphrase, chName);
                    if (dec == null) {
                        throw new IllegalStateException("Channel file decryption failed");
                    }
                    data = dec;
                }
            }
            if (f.gzipped) {
                ByteArrayOutputStream decOut = new ByteArrayOutputStream();
                try (GZIPInputStream gis = new GZIPInputStream(new ByteArrayInputStream(data))) {
                    byte[] buf = new byte[4096];
                    int written = 0;
                    int n;
                    while ((n = gis.read(buf)) != -1) {
                        written += n;
                        if (written > MAX_DECOMPRESSED_BYTES) {
                            throw new IllegalStateException("Decompressed file exceeds limit");
                        }
                        decOut.write(buf, 0, n);
                    }
                }
                data = decOut.toByteArray();
            }

            File dir = new File(app.getFilesDir(), "received_media");
            if (!dir.exists()) {
                dir.mkdirs();
            }
            String safeName = f.fileName.replaceAll("[^a-zA-Z0-9._-]", "_");
            if (safeName.isEmpty() || ".".equals(safeName) || "..".equals(safeName)) {
                safeName = "file.bin";
            }
            File outFile = new File(dir, f.id + "_" + safeName);
            try (FileOutputStream fos = new FileOutputStream(outFile)) {
                fos.write(data);
            }

            ChatMessage msg = new ChatMessage();
            msg.id = f.id;
            msg.conversationId = f.convId;
            msg.senderId = f.senderId;
            msg.senderName = f.senderName;
            msg.kind = f.kind;
            msg.mediaPath = outFile.getAbsolutePath();
            msg.mediaName = f.fileName;
            msg.mediaSize = outFile.length();
            msg.durationSec = f.durationSec;
            msg.encrypted = f.encrypted;
            msg.text = ChatMessage.KIND_IMAGE.equals(f.kind)
                    ? "Photo: " + f.fileName
                    : (ChatMessage.KIND_VOICE.equals(f.kind)
                            ? "🎤 Voice note (" + f.durationSec + "s)"
                            : "File: " + f.fileName);
            msg.timestamp = System.currentTimeMillis();
            msg.outgoing = false;
            msg.hopCount = f.hopCount;
            msg.status = ChatMessage.STATUS_DELIVERED;
            app.db.saveMessage(msg);
            if (!f.convId.equals(app.activeConversationId)) {
                app.db.incrementUnread(f.convId);
            }
            notifyMessageReceived(msg);
            boolean isDm = f.convId.startsWith("dm:");
            String title = isDm ? f.senderName
                    : ("nearby".equals(f.convId) ? "Nearby • " + f.senderName : f.convId.replace("ch:", "#"));
            app.notifications.showMessageNotification(f.convId, title, "📎 " + msg.text, isDm || f.encrypted, false);
        } catch (Exception e) {
            Log.e(TAG, "Failed assembling incoming file", e);
        }
    }

    private void markSeenAndBroadcast(MeshPacket pkt, String excludeAddr) {
        this.seenIds.add(pkt.packetId);
        broadcastPacket(pkt, pkt.toJsonString(), excludeAddr);
    }

    private void broadcastRaw(String json, String excludeAddr) {
        MeshPacket pkt = MeshPacket.fromJsonString(json);
        if (pkt != null) {
            broadcastPacket(pkt, json, excludeAddr);
        } else {
            broadcastOfflineRaw(json, excludeAddr);
        }
    }

    private void broadcastOfflineRaw(String json, String excludeAddr) {
        if (!app.prefs.isMeshRunning()) {
            return;
        }
        if ("ONLINE".equals(app.prefs.getHybridMode())) {
            return;
        }
        if (lanTransport != null && app.prefs.isLanEnabled()) {
            lanTransport.broadcastPacket(json, excludeAddr);
        }
        if (bleTransport != null && app.prefs.isBleEnabled()) {
            bleTransport.broadcastPacket(json, excludeAddr);
        }
    }

    private void broadcastPacket(MeshPacket pkt, String json, String excludeAddr) {
        if (!app.prefs.isMeshRunning()) {
            return;
        }
        String mode = app.prefs.getHybridMode();
        boolean isSos = MeshPacket.TYPE_SOS.equals(pkt.type) || MeshPacket.TYPE_SOS_ACK.equals(pkt.type);
        boolean isHello = MeshPacket.TYPE_HELLO.equals(pkt.type);
        boolean isTargeted = pkt.targetId != null && !pkt.targetId.isEmpty() && !"*".equals(pkt.targetId);
        boolean torActive = this.torTransport != null && !"OFFLINE".equals(mode) && this.torTransport.isTorActive();

        // 1. Targeted packet (DM / ACK / READ / AUTH / FILE): prefer Tor when online & peer has .onion
        if (isTargeted && !isSos) {
            Peer targetPeer = livePeers.get(pkt.targetId);
            String onion = targetPeer != null ? TorMeshTransport.normalizeOnionAddress(targetPeer.onionAddress) : null;
            if (torActive && onion != null) {
                boolean queued = this.torTransport.sendToOnion(onion, json, () -> {
                    if (MeshPacket.TYPE_DM.equals(pkt.type) || MeshPacket.TYPE_AUTH_REQ.equals(pkt.type)) {
                        app.db.enqueueOutbox(pkt.packetId, pkt.targetId, json);
                    }
                    if ("AUTO".equals(mode)) {
                        broadcastOfflineRaw(json, excludeAddr);
                    }
                });
                if (queued) {
                    return;
                }
            }
            if (!"ONLINE".equals(mode)) {
                broadcastOfflineRaw(json, excludeAddr);
            }
            return;
        }

        // 2. SOS always uses every available transport (Tor + BLE + LAN) and bypasses blocks
        if (isSos) {
            if (isTargeted) {
                Peer targetPeer = getPeer(pkt.targetId);
                String onion = targetPeer != null ? TorMeshTransport.normalizeOnionAddress(targetPeer.onionAddress) : null;
                if (torActive && onion != null) {
                    this.torTransport.sendToOnion(onion, json, () -> {
                        if (MeshPacket.TYPE_SOS.equals(pkt.type)) {
                            app.db.enqueueOutbox(pkt.packetId, pkt.targetId, json);
                        }
                    });
                }
            } else if (torActive) {
                broadcastOverTorPeers(json, true);
            }
            if (!"ONLINE".equals(mode)) {
                if (lanTransport != null && app.prefs.isLanEnabled()) {
                    lanTransport.broadcastPacket(json, excludeAddr);
                }
                if (bleTransport != null && app.prefs.isBleEnabled()) {
                    bleTransport.broadcastPacket(json, excludeAddr);
                }
            }
            return;
        }

        // 3. Broadcasts (HELLO / channels / nearby)
        if (!"ONLINE".equals(mode)) {
            broadcastOfflineRaw(json, excludeAddr);
        }
        if (torActive) {
            if (isHello) {
                long now = System.currentTimeMillis();
                if (now - this.lastTorHelloBroadcastMs >= 180_000L) {
                    this.lastTorHelloBroadcastMs = now;
                    broadcastOverTorPeers(json);
                }
            } else if (!"tor-in".equals(excludeAddr)) {
                broadcastOverTorPeers(json);
            }
        }
    }

    private void broadcastOverTorPeers(String json) {
        broadcastOverTorPeers(json, false);
    }

    private void broadcastOverTorPeers(String json, boolean includeBlocked) {
        if (this.torTransport == null || !this.torTransport.isTorActive()) {
            return;
        }
        for (Peer p : this.livePeers.values()) {
            if ((!includeBlocked && p.blocked) || p.onionAddress == null || p.onionAddress.isEmpty()) {
                continue;
            }
            this.torTransport.sendToOnion(p.onionAddress, json, null);
        }
    }

    private void notifyPeersChanged() {
        mainHandler.post(() -> {
            for (MeshListener l : listeners) {
                l.onPeersChanged();
            }
        });
    }

    private void notifyMessageReceived(ChatMessage msg) {
        mainHandler.post(() -> {
            for (MeshListener l : listeners) {
                l.onMessageReceived(msg);
            }
        });
    }

    private void notifyMessageUpdated(String convId, String msgId) {
        mainHandler.post(() -> {
            for (MeshListener l : listeners) {
                l.onMessageUpdated(convId, msgId);
            }
        });
    }

    private void notifyTyping(String convId, String name) {
        mainHandler.post(() -> {
            for (MeshListener l : listeners) {
                l.onTyping(convId, name);
            }
        });
    }

    public void notifyStatusChanged() {
        String status = getStatusSummary();
        app.notifications.updateServiceNotification(status);
        mainHandler.post(() -> {
            for (MeshListener l : listeners) {
                l.onStatusChanged(status);
            }
        });
    }

    private void notifyFileProgress(String id, String name, int done, int total) {
        mainHandler.post(() -> {
            for (MeshListener l : listeners) {
                l.onFileProgress(id, name, done, total);
            }
        });
    }
}
