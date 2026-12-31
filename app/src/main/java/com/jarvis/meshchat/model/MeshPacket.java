package com.jarvis.meshchat.model;

import java.security.SecureRandom;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Mesh packet model with optional ECDSA signature ("s") and TTL clamping.
 */
public class MeshPacket {
    public static final int DEFAULT_TTL = 5;
    public static final int MAX_TTL = 10;
    public static final int SOS_TARGET_PEERS = 15;
    public static final int SOS_TTL = 10;

    public static final String TYPE_ACK = "ACK";
    public static final String TYPE_AUTH_DENY = "AUTH_DENY";
    public static final String TYPE_AUTH_OK = "AUTH_OK";
    public static final String TYPE_AUTH_REQ = "AUTH_REQ";
    public static final String TYPE_BROADCAST = "BROADCAST";
    public static final String TYPE_CALL_SIGNAL = "CALL_SIG";
    public static final String TYPE_CHANNEL = "CHANNEL";
    public static final String TYPE_DM = "DM";
    public static final String TYPE_FILE_CHUNK = "FILE_CHUNK";
    public static final String TYPE_FILE_META = "FILE_META";
    public static final String TYPE_FILE_NACK = "FILE_NACK";
    public static final String TYPE_HELLO = "HELLO";
    public static final String TYPE_POLL_VOTE = "POLL_VOTE";
    public static final String TYPE_REACTION = "REACT";
    public static final String TYPE_READ = "READ";
    public static final String TYPE_SOS = "SOS";
    public static final String TYPE_SOS_ACK = "SOS_ACK";
    public static final String TYPE_TYPING = "TYPING";

    private static final SecureRandom RNG = new SecureRandom();

    public String originId;
    public String originName;
    public String type;
    public String packetId = generateId();
    public int ttl = DEFAULT_TTL;
    public int hopCount = 0;
    public long timestamp = System.currentTimeMillis();
    public String targetId = "*";
    public String channel = "nearby";
    public String payload = "";
    public String extra = "";
    public boolean encrypted = false;
    public String signature = "";
    public String onion = "";

    public static String generateId() {
        byte[] buf = new byte[6];
        RNG.nextBytes(buf);
        StringBuilder sb = new StringBuilder(12);
        for (byte b : buf) {
            sb.append(String.format("%02x", b & 0xFF));
        }
        return sb.toString();
    }

    /** Canonical string signed by the origin node (excludes mutable ttl/hopCount). */
    public String signingInput() {
        return packetId + "|" + type + "|" + originId + "|" + targetId + "|"
                + channel + "|" + timestamp + "|" + (encrypted ? 1 : 0) + "|"
                + (payload == null ? "" : payload) + "|"
                + (extra == null ? "" : extra)
                + (onion == null || onion.isEmpty() ? "" : "|" + onion);
    }

    public MeshPacket copyForRelay() {
        MeshPacket copy = new MeshPacket();
        copy.packetId = this.packetId;
        copy.type = this.type;
        copy.originId = this.originId;
        copy.originName = this.originName;
        copy.targetId = this.targetId;
        copy.channel = this.channel;
        copy.ttl = Math.max(0, this.ttl - 1);
        copy.hopCount = this.hopCount + 1;
        copy.timestamp = this.timestamp;
        copy.payload = this.payload;
        copy.extra = this.extra;
        copy.encrypted = this.encrypted;
        copy.signature = this.signature;
        copy.onion = this.onion;
        return copy;
    }

    public String toJsonString() {
        JSONObject obj = new JSONObject();
        try {
            obj.put("id", this.packetId);
            obj.put("t", this.type);
            obj.put("o", this.originId);
            obj.put("on", this.originName == null ? "" : this.originName);
            obj.put("d", this.targetId == null ? "*" : this.targetId);
            obj.put("c", this.channel == null ? "nearby" : this.channel);
            obj.put("ttl", this.ttl);
            obj.put("h", this.hopCount);
            obj.put("ts", this.timestamp);
            obj.put("p", this.payload == null ? "" : this.payload);
            if (this.extra != null && !this.extra.isEmpty()) {
                obj.put("x", this.extra);
            }
            if (this.encrypted) {
                obj.put("e", 1);
            }
            if (this.signature != null && !this.signature.isEmpty()) {
                obj.put("s", this.signature);
            }
            if (this.onion != null && !this.onion.isEmpty()) {
                obj.put("tor", this.onion);
            }
        } catch (JSONException ignored) {
        }
        return obj.toString();
    }

    public static MeshPacket fromJsonString(String raw) {
        if (raw == null || raw.isEmpty() || raw.length() > 1_048_576) {
            return null;
        }
        try {
            JSONObject obj = new JSONObject(raw);
            MeshPacket p = new MeshPacket();
            p.packetId = obj.optString("id", generateId());
            p.type = obj.optString("t", TYPE_BROADCAST);
            p.originId = obj.optString("o", "");
            p.originName = obj.optString("on", "Unknown");
            p.targetId = obj.optString("d", "*");
            p.channel = obj.optString("c", "nearby");
            p.ttl = Math.max(0, Math.min(MAX_TTL, obj.optInt("ttl", DEFAULT_TTL)));
            p.hopCount = Math.max(0, obj.optInt("h", 0));
            p.timestamp = obj.optLong("ts", System.currentTimeMillis());
            p.payload = obj.optString("p", "");
            p.extra = obj.optString("x", "");
            p.encrypted = obj.optInt("e", 0) == 1;
            p.signature = obj.optString("s", "");
            p.onion = obj.optString("tor", "");
            if (p.originId.isEmpty() || p.packetId.isEmpty()) {
                return null;
            }
            return p;
        } catch (JSONException e) {
            return null;
        }
    }
}
