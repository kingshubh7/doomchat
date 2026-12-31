package com.jarvis.meshchat.model;

/* JADX INFO: loaded from: classes.dex */
public class Peer {
    public boolean authorized;
    public boolean blocked;
    public String fingerprint;
    public int hopCount;
    public long lastSeen;
    public String nickname;
    public String nodeId;
    public String onionAddress;
    public boolean pendingRequest;
    public String privacyMode;
    public String publicKey;
    public int rssi;
    public String statusTag;
    public String transport;
    public boolean trusted;

    public Peer(String str, String str2) {
        this.nodeId = str;
        if (str2 == null || str2.isEmpty()) {
            str2 = "Node-" + str.substring(0, Math.min(4, str.length()));
        }
        this.nickname = str2;
        this.publicKey = "";
        this.fingerprint = "";
        this.rssi = 0;
        this.hopCount = 0;
        this.transport = "RELAY";
        this.lastSeen = System.currentTimeMillis();
        this.blocked = false;
        this.trusted = false;
        this.statusTag = "";
        this.privacyMode = "OPEN";
        this.authorized = false;
        this.pendingRequest = false;
        this.onionAddress = "";
    }

    public boolean needsPermissionToChat() {
        return !this.authorized && ("LOCKED".equals(this.privacyMode) || "REQUEST".equals(this.privacyMode));
    }

    public boolean isOnline() {
        return System.currentTimeMillis() - this.lastSeen < 60000;
    }

    public String getDistanceHint() {
        if (this.transport != null && this.transport.contains("LAN")) {
            return "Same Wi-Fi/Hotspot";
        }
        if (this.hopCount > 0) {
            return this.hopCount + " hop" + (this.hopCount > 1 ? "s" : "") + " away";
        }
        if (this.rssi == 0) {
            return "Nearby";
        }
        if (this.rssi >= -60) {
            return "Very close (~1-5m)";
        }
        if (this.rssi >= -75) {
            return "Close (~5-15m)";
        }
        return this.rssi >= -88 ? "Medium (~15-35m)" : "Far edge (>35m)";
    }

    public String getSignalLabel() {
        if (this.transport != null && this.transport.contains("LAN")) {
            return "LAN";
        }
        if (this.hopCount > 0) {
            return "MESH";
        }
        if (this.rssi == 0) {
            return "BLE";
        }
        return this.rssi + " dBm";
    }
}
