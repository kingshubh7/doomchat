package com.jarvis.meshchat.data;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import com.jarvis.meshchat.crypto.CryptoManager;
import com.jarvis.meshchat.model.Channel;
import com.jarvis.meshchat.model.ChatMessage;
import com.jarvis.meshchat.model.Peer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * SQLite storage layer hardened with:
 * - Keystore-sealed channel passphrases at rest
 * - Eliminated UI coupling ("conv_id" constant owned here)
 * - Single LEFT JOIN query in getAllChannels() (fixes N+1)
 * - getLatestMessages() sorted newest-first then reversed (fixes read receipts)
 * - Token-safe reaction deduplication
 */
public class MeshDatabase extends SQLiteOpenHelper {
    private static final String DB_NAME = "meshchat.db";
    private static final int DB_VERSION = 6;
    private static final String COL_CONV_ID = "conv_id";

    public static class InviteToken {
        public String tokenHash;
        public String label;
        public long createdAt;
        public long expiresAt;
        public boolean oneTime;
        public int usedCount;
        public String usedBy;
        public boolean revoked;
    }

    public MeshDatabase(Context context) {
        super(context, DB_NAME, null, DB_VERSION);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE messages (id TEXT PRIMARY KEY,conv_id TEXT NOT NULL,sender_id TEXT,sender_name TEXT,text TEXT,kind TEXT,media_path TEXT,media_name TEXT,media_size INTEGER DEFAULT 0,reply_to TEXT,reaction TEXT,ts INTEGER,outgoing INTEGER DEFAULT 0,encrypted INTEGER DEFAULT 0,hops INTEGER DEFAULT 0,status INTEGER DEFAULT 1,pinned INTEGER DEFAULT 0,duration_sec INTEGER DEFAULT 0)");
        db.execSQL("CREATE INDEX idx_msg_conv ON messages(conv_id, ts)");
        db.execSQL("CREATE TABLE peers (node_id TEXT PRIMARY KEY,nickname TEXT,pub_key TEXT,fingerprint TEXT,rssi INTEGER DEFAULT 0,hops INTEGER DEFAULT 0,transport TEXT,last_seen INTEGER,blocked INTEGER DEFAULT 0,trusted INTEGER DEFAULT 0,status_tag TEXT DEFAULT '',privacy_mode TEXT DEFAULT 'OPEN',authorized INTEGER DEFAULT 0,pending_req INTEGER DEFAULT 0,onion_addr TEXT DEFAULT '')");
        db.execSQL("CREATE TABLE channels (name TEXT PRIMARY KEY,description TEXT,passphrase TEXT,created_at INTEGER,unread INTEGER DEFAULT 0)");
        db.execSQL("CREATE TABLE unread (conv_id TEXT PRIMARY KEY,count INTEGER DEFAULT 0)");
        db.execSQL("CREATE TABLE outbox (packet_id TEXT PRIMARY KEY,target_id TEXT,packet_json TEXT NOT NULL,created_at INTEGER)");
        db.execSQL("CREATE TABLE safety_reports (id TEXT PRIMARY KEY,peer_id TEXT,peer_name TEXT,conv_id TEXT,message_id TEXT,reason TEXT,snippet TEXT,created_at INTEGER)");
        db.execSQL("CREATE TABLE invite_tokens (token_hash TEXT PRIMARY KEY,label TEXT,created_at INTEGER,expires_at INTEGER DEFAULT 0,one_time INTEGER DEFAULT 1,used_count INTEGER DEFAULT 0,used_by TEXT DEFAULT '',revoked INTEGER DEFAULT 0)");
        insertDefaultChannel(db, "general", "Open nearby group chat");
        insertDefaultChannel(db, "emergency", "SOS & safety coordination");
        insertDefaultChannel(db, "friends", "Hangout channel");
    }

    private void insertDefaultChannel(SQLiteDatabase db, String name, String desc) {
        ContentValues cv = new ContentValues();
        cv.put("name", name);
        cv.put("description", desc);
        cv.put("passphrase", "");
        cv.put("created_at", System.currentTimeMillis());
        cv.put("unread", 0);
        db.insertWithOnConflict("channels", null, cv, SQLiteDatabase.CONFLICT_IGNORE);
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        if (oldVersion < 2) {
            tryExec(db, "ALTER TABLE messages ADD COLUMN pinned INTEGER DEFAULT 0");
            tryExec(db, "ALTER TABLE messages ADD COLUMN duration_sec INTEGER DEFAULT 0");
            tryExec(db, "ALTER TABLE peers ADD COLUMN status_tag TEXT DEFAULT ''");
        }
        if (oldVersion < 3) {
            tryExec(db, "ALTER TABLE peers ADD COLUMN privacy_mode TEXT DEFAULT 'OPEN'");
            tryExec(db, "ALTER TABLE peers ADD COLUMN authorized INTEGER DEFAULT 0");
            tryExec(db, "ALTER TABLE peers ADD COLUMN pending_req INTEGER DEFAULT 0");
        }
        if (oldVersion < 4) {
            tryExec(db, "ALTER TABLE peers ADD COLUMN onion_addr TEXT DEFAULT ''");
        }
        if (oldVersion < 5) {
            tryExec(db, "CREATE TABLE IF NOT EXISTS safety_reports (id TEXT PRIMARY KEY,peer_id TEXT,peer_name TEXT,conv_id TEXT,message_id TEXT,reason TEXT,snippet TEXT,created_at INTEGER)");
        }
        if (oldVersion < 6) {
            tryExec(db, "CREATE TABLE IF NOT EXISTS invite_tokens (token_hash TEXT PRIMARY KEY,label TEXT,created_at INTEGER,expires_at INTEGER DEFAULT 0,one_time INTEGER DEFAULT 1,used_count INTEGER DEFAULT 0,used_by TEXT DEFAULT '',revoked INTEGER DEFAULT 0)");
        }
    }

    private static void tryExec(SQLiteDatabase db, String sql) {
        try {
            db.execSQL(sql);
        } catch (Exception ignored) {
        }
    }

    public synchronized void saveMessage(ChatMessage msg) {
        SQLiteDatabase db = getWritableDatabase();
        ContentValues cv = new ContentValues();
        cv.put("id", msg.id);
        cv.put(COL_CONV_ID, msg.conversationId);
        cv.put("sender_id", msg.senderId);
        cv.put("sender_name", msg.senderName);
        cv.put("text", msg.text);
        cv.put("kind", msg.kind);
        cv.put("media_path", msg.mediaPath == null ? "" : msg.mediaPath);
        cv.put("media_name", msg.mediaName == null ? "" : msg.mediaName);
        cv.put("media_size", msg.mediaSize);
        cv.put("reply_to", msg.replyToText == null ? "" : msg.replyToText);
        cv.put("reaction", msg.reaction == null ? "" : msg.reaction);
        cv.put("ts", msg.timestamp);
        cv.put("outgoing", msg.outgoing ? 1 : 0);
        cv.put("encrypted", msg.encrypted ? 1 : 0);
        cv.put("hops", msg.hopCount);
        cv.put("status", msg.status);
        cv.put("pinned", msg.pinned ? 1 : 0);
        cv.put("duration_sec", msg.durationSec);
        db.insertWithOnConflict("messages", null, cv, SQLiteDatabase.CONFLICT_REPLACE);
    }

    public synchronized List<ChatMessage> getMessages(String convId, int limit) {
        List<ChatMessage> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT * FROM messages WHERE conv_id=? ORDER BY ts ASC LIMIT ?",
                new String[]{convId, String.valueOf(limit)})) {
            while (c.moveToNext()) {
                out.add(readMessage(c));
            }
        }
        return out;
    }

    /** Returns the most recent N messages ordered chronologically (oldest -> newest). */
    public synchronized List<ChatMessage> getLatestMessages(String convId, int limit) {
        List<ChatMessage> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT * FROM messages WHERE conv_id=? ORDER BY ts DESC LIMIT ?",
                new String[]{convId, String.valueOf(limit)})) {
            while (c.moveToNext()) {
                out.add(readMessage(c));
            }
        }
        Collections.reverse(out);
        return out;
    }

    public synchronized ChatMessage getLastMessage(String convId) {
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT * FROM messages WHERE conv_id=? ORDER BY ts DESC LIMIT 1",
                new String[]{convId})) {
            if (c.moveToFirst()) {
                return readMessage(c);
            }
        }
        return null;
    }

    public synchronized void updateMessageStatus(String id, int status) {
        ContentValues cv = new ContentValues();
        cv.put("status", status);
        getWritableDatabase().update("messages", cv, "id=? AND status<?",
                new String[]{id, String.valueOf(status)});
    }

    public synchronized void addReaction(String msgId, String emoji) {
        if (emoji == null || emoji.trim().isEmpty()) {
            return;
        }
        String cleanEmoji = emoji.trim();
        SQLiteDatabase db = getWritableDatabase();
        String existing = "";
        try (Cursor c = db.rawQuery("SELECT reaction FROM messages WHERE id=?", new String[]{msgId})) {
            if (c.moveToFirst() && c.getString(0) != null) {
                existing = c.getString(0);
            }
        }
        // Token-based check instead of substring contains()
        for (String token : existing.split("\\s+")) {
            if (cleanEmoji.equals(token)) {
                return;
            }
        }
        String updated = existing.isEmpty() ? cleanEmoji : existing + " " + cleanEmoji;
        ContentValues cv = new ContentValues();
        cv.put("reaction", updated);
        db.update("messages", cv, "id=?", new String[]{msgId});
    }

    public synchronized void deleteMessage(String msgId) {
        getWritableDatabase().delete("messages", "id=?", new String[]{msgId});
    }

    public synchronized ChatMessage getMessageById(String msgId) {
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT * FROM messages WHERE id=?", new String[]{msgId})) {
            if (c.moveToFirst()) {
                return readMessage(c);
            }
        }
        return null;
    }

    public synchronized void updateMessageMediaName(String msgId, String mediaName) {
        ContentValues cv = new ContentValues();
        cv.put("media_name", mediaName);
        getWritableDatabase().update("messages", cv, "id=?", new String[]{msgId});
    }

    public synchronized void clearConversation(String convId) {
        getWritableDatabase().delete("messages", "conv_id=?", new String[]{convId});
        setUnread(convId, 0);
    }

    public synchronized boolean togglePinMessage(String msgId) {
        SQLiteDatabase db = getWritableDatabase();
        boolean newPinned = true;
        try (Cursor c = db.rawQuery("SELECT pinned FROM messages WHERE id=?", new String[]{msgId})) {
            if (c.moveToFirst()) {
                newPinned = c.getInt(0) == 0;
            }
        }
        ContentValues cv = new ContentValues();
        cv.put("pinned", newPinned ? 1 : 0);
        db.update("messages", cv, "id=?", new String[]{msgId});
        return newPinned;
    }

    public synchronized ChatMessage getPinnedMessage(String convId) {
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT * FROM messages WHERE conv_id=? AND pinned=1 ORDER BY ts DESC LIMIT 1",
                new String[]{convId})) {
            if (c.moveToFirst()) {
                return readMessage(c);
            }
        }
        return null;
    }

    public synchronized List<ChatMessage> searchMessages(String convId, String query) {
        List<ChatMessage> out = new ArrayList<>();
        String like = "%" + query + "%";
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT * FROM messages WHERE conv_id=? AND (text LIKE ? OR sender_name LIKE ?) ORDER BY ts ASC LIMIT 200",
                new String[]{convId, like, like})) {
            while (c.moveToNext()) {
                out.add(readMessage(c));
            }
        }
        return out;
    }

    private ChatMessage readMessage(Cursor c) {
        ChatMessage m = new ChatMessage();
        m.id = c.getString(c.getColumnIndexOrThrow("id"));
        m.conversationId = c.getString(c.getColumnIndexOrThrow(COL_CONV_ID));
        m.senderId = c.getString(c.getColumnIndexOrThrow("sender_id"));
        m.senderName = c.getString(c.getColumnIndexOrThrow("sender_name"));
        m.text = c.getString(c.getColumnIndexOrThrow("text"));
        m.kind = c.getString(c.getColumnIndexOrThrow("kind"));
        m.mediaPath = c.getString(c.getColumnIndexOrThrow("media_path"));
        m.mediaName = c.getString(c.getColumnIndexOrThrow("media_name"));
        m.mediaSize = c.getLong(c.getColumnIndexOrThrow("media_size"));
        m.replyToText = c.getString(c.getColumnIndexOrThrow("reply_to"));
        m.reaction = c.getString(c.getColumnIndexOrThrow("reaction"));
        m.timestamp = c.getLong(c.getColumnIndexOrThrow("ts"));
        m.outgoing = c.getInt(c.getColumnIndexOrThrow("outgoing")) == 1;
        m.encrypted = c.getInt(c.getColumnIndexOrThrow("encrypted")) == 1;
        m.hopCount = c.getInt(c.getColumnIndexOrThrow("hops"));
        m.status = c.getInt(c.getColumnIndexOrThrow("status"));
        int pinCol = c.getColumnIndex("pinned");
        if (pinCol >= 0) {
            m.pinned = c.getInt(pinCol) == 1;
        }
        int durCol = c.getColumnIndex("duration_sec");
        if (durCol >= 0) {
            m.durationSec = c.getInt(durCol);
        }
        return m;
    }

    public synchronized List<String> getDmConversationIds() {
        List<String> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT conv_id, MAX(ts) AS last_ts FROM messages WHERE conv_id LIKE 'dm:%' GROUP BY conv_id ORDER BY last_ts DESC",
                null)) {
            while (c.moveToNext()) {
                out.add(c.getString(0));
            }
        }
        return out;
    }

    public synchronized void incrementUnread(String convId) {
        setUnread(convId, getUnread(convId) + 1);
    }

    public synchronized int getUnread(String convId) {
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT count FROM unread WHERE conv_id=?", new String[]{convId})) {
            if (c.moveToFirst()) {
                return c.getInt(0);
            }
        }
        return 0;
    }

    public synchronized void setUnread(String convId, int count) {
        ContentValues cv = new ContentValues();
        cv.put(COL_CONV_ID, convId);
        cv.put("count", count);
        getWritableDatabase().insertWithOnConflict("unread", null, cv, SQLiteDatabase.CONFLICT_REPLACE);
    }

    public synchronized void upsertPeer(Peer peer) {
        ContentValues cv = new ContentValues();
        cv.put("node_id", peer.nodeId);
        cv.put("nickname", peer.nickname);
        cv.put("pub_key", peer.publicKey == null ? "" : peer.publicKey);
        cv.put("fingerprint", peer.fingerprint == null ? "" : peer.fingerprint);
        cv.put("rssi", peer.rssi);
        cv.put("hops", peer.hopCount);
        cv.put("transport", peer.transport == null ? "RELAY" : peer.transport);
        cv.put("last_seen", peer.lastSeen);
        cv.put("blocked", peer.blocked ? 1 : 0);
        cv.put("trusted", peer.trusted ? 1 : 0);
        cv.put("status_tag", peer.statusTag == null ? "" : peer.statusTag);
        cv.put("privacy_mode", peer.privacyMode == null ? "OPEN" : peer.privacyMode);
        cv.put("authorized", peer.authorized ? 1 : 0);
        cv.put("pending_req", peer.pendingRequest ? 1 : 0);
        cv.put("onion_addr", peer.onionAddress == null ? "" : peer.onionAddress);
        getWritableDatabase().insertWithOnConflict("peers", null, cv, SQLiteDatabase.CONFLICT_REPLACE);
    }

    public synchronized Peer getPeer(String nodeId) {
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT * FROM peers WHERE node_id=?", new String[]{nodeId})) {
            if (c.moveToFirst()) {
                return readPeer(c);
            }
        }
        return null;
    }

    public synchronized List<Peer> getAllPeers() {
        List<Peer> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT * FROM peers ORDER BY last_seen DESC", null)) {
            while (c.moveToNext()) {
                out.add(readPeer(c));
            }
        }
        return out;
    }

    private Peer readPeer(Cursor c) {
        Peer p = new Peer(
                c.getString(c.getColumnIndexOrThrow("node_id")),
                c.getString(c.getColumnIndexOrThrow("nickname")));
        p.publicKey = c.getString(c.getColumnIndexOrThrow("pub_key"));
        p.fingerprint = c.getString(c.getColumnIndexOrThrow("fingerprint"));
        p.rssi = c.getInt(c.getColumnIndexOrThrow("rssi"));
        p.hopCount = c.getInt(c.getColumnIndexOrThrow("hops"));
        p.transport = c.getString(c.getColumnIndexOrThrow("transport"));
        p.lastSeen = c.getLong(c.getColumnIndexOrThrow("last_seen"));
        p.blocked = c.getInt(c.getColumnIndexOrThrow("blocked")) == 1;
        p.trusted = c.getInt(c.getColumnIndexOrThrow("trusted")) == 1;
        int stCol = c.getColumnIndex("status_tag");
        if (stCol >= 0 && c.getString(stCol) != null) {
            p.statusTag = c.getString(stCol);
        }
        int pmCol = c.getColumnIndex("privacy_mode");
        if (pmCol >= 0 && c.getString(pmCol) != null) {
            p.privacyMode = c.getString(pmCol);
        }
        int authCol = c.getColumnIndex("authorized");
        if (authCol >= 0) {
            p.authorized = c.getInt(authCol) == 1;
        }
        int reqCol = c.getColumnIndex("pending_req");
        if (reqCol >= 0) {
            p.pendingRequest = c.getInt(reqCol) == 1;
        }
        int onionCol = c.getColumnIndex("onion_addr");
        if (onionCol >= 0 && c.getString(onionCol) != null) {
            p.onionAddress = c.getString(onionCol);
        }
        return p;
    }

    public synchronized void saveChannel(Channel ch) {
        ContentValues cv = new ContentValues();
        cv.put("name", ch.name.toLowerCase().trim());
        cv.put("description", ch.description == null ? "" : ch.description);
        cv.put("passphrase", CryptoManager.sealLocalSecret(ch.passphrase == null ? "" : ch.passphrase));
        cv.put("created_at", ch.createdAt);
        getWritableDatabase().insertWithOnConflict("channels", null, cv, SQLiteDatabase.CONFLICT_REPLACE);
    }

    public synchronized Channel getChannel(String name) {
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT * FROM channels WHERE name=?", new String[]{name.toLowerCase().trim()})) {
            if (c.moveToFirst()) {
                String rawPass = c.getString(c.getColumnIndexOrThrow("passphrase"));
                Channel ch = new Channel(
                        c.getString(c.getColumnIndexOrThrow("name")),
                        c.getString(c.getColumnIndexOrThrow("description")),
                        CryptoManager.unsealLocalSecret(rawPass));
                ch.createdAt = c.getLong(c.getColumnIndexOrThrow("created_at"));
                return ch;
            }
        }
        return null;
    }

    public synchronized List<Channel> getAllChannels() {
        List<Channel> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT ch.name, ch.description, ch.passphrase, ch.created_at, COALESCE(u.count, 0) AS unread_cnt "
                        + "FROM channels ch LEFT JOIN unread u ON u.conv_id = ('ch:' || ch.name) "
                        + "ORDER BY ch.created_at ASC", null)) {
            while (c.moveToNext()) {
                Channel ch = new Channel(
                        c.getString(0),
                        c.getString(1),
                        CryptoManager.unsealLocalSecret(c.getString(2)));
                ch.createdAt = c.getLong(3);
                ch.unreadCount = c.getInt(4);
                out.add(ch);
            }
        }
        return out;
    }

    public synchronized void deleteChannel(String name) {
        getWritableDatabase().delete("channels", "name=?", new String[]{name});
        clearConversation("ch:" + name);
    }

    public synchronized void enqueueOutbox(String packetId, String targetId, String packetJson) {
        ContentValues cv = new ContentValues();
        cv.put("packet_id", packetId);
        cv.put("target_id", targetId);
        cv.put("packet_json", packetJson);
        cv.put("created_at", System.currentTimeMillis());
        getWritableDatabase().insertWithOnConflict("outbox", null, cv, SQLiteDatabase.CONFLICT_REPLACE);
    }

    public synchronized void removeOutbox(String packetId) {
        getWritableDatabase().delete("outbox", "packet_id=?", new String[]{packetId});
    }

    public synchronized List<String> getOutboxPacketsJson(int limit) {
        List<String> out = new ArrayList<>();
        SQLiteDatabase db = getWritableDatabase();
        db.delete("outbox", "created_at<?",
                new String[]{String.valueOf(System.currentTimeMillis() - 86_400_000L)});
        try (Cursor c = db.rawQuery(
                "SELECT packet_json FROM outbox ORDER BY created_at ASC LIMIT ?",
                new String[]{String.valueOf(limit)})) {
            while (c.moveToNext()) {
                out.add(c.getString(0));
            }
        }
        return out;
    }

    public synchronized String saveSafetyReport(String peerId, String peerName, String convId,
                                                  String messageId, String reason, String snippet) {
        String id = "rep_" + System.currentTimeMillis();
        ContentValues cv = new ContentValues();
        cv.put("id", id);
        cv.put("peer_id", peerId == null ? "" : peerId);
        cv.put("peer_name", peerName == null ? "" : peerName);
        cv.put("conv_id", convId == null ? "" : convId);
        cv.put("message_id", messageId == null ? "" : messageId);
        cv.put("reason", reason == null ? "" : reason);
        cv.put("snippet", snippet == null ? "" : snippet);
        cv.put("created_at", System.currentTimeMillis());
        getWritableDatabase().insertWithOnConflict("safety_reports", null, cv, SQLiteDatabase.CONFLICT_REPLACE);
        return id;
    }

    public synchronized int getSafetyReportCount() {
        try (Cursor c = getReadableDatabase().rawQuery("SELECT COUNT(*) FROM safety_reports", null)) {
            if (c.moveToFirst()) {
                return c.getInt(0);
            }
        } catch (Exception ignored) {
        }
        return 0;
    }

    public synchronized List<String> getSafetyReports(int limit) {
        List<String> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT id, peer_name, peer_id, reason, snippet, created_at FROM safety_reports ORDER BY created_at DESC LIMIT ?",
                new String[]{String.valueOf(limit)})) {
            while (c.moveToNext()) {
                String line = "• " + c.getString(3) + " — " + c.getString(1) + " (" + c.getString(2) + ")";
                String snip = c.getString(4);
                if (snip != null && !snip.isEmpty()) {
                    line += "\n  \"" + snip + "\"";
                }
                out.add(line);
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    public synchronized void clearSafetyReports() {
        getWritableDatabase().delete("safety_reports", null, null);
    }

    public static String sha256Hex(String raw) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256")
                    .digest((raw == null ? "" : raw).getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(d.length * 2);
            for (byte b : d) {
                sb.append(String.format("%02x", b & 0xFF));
            }
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }

    public synchronized void saveInviteToken(String rawToken, String label, long expiresAt, boolean oneTime) {
        String hash = sha256Hex(rawToken);
        if (hash.isEmpty()) {
            return;
        }
        ContentValues cv = new ContentValues();
        cv.put("token_hash", hash);
        cv.put("label", label == null ? "" : label);
        cv.put("created_at", System.currentTimeMillis());
        cv.put("expires_at", Math.max(0L, expiresAt));
        cv.put("one_time", oneTime ? 1 : 0);
        cv.put("used_count", 0);
        cv.put("used_by", "");
        cv.put("revoked", 0);
        getWritableDatabase().insertWithOnConflict("invite_tokens", null, cv, SQLiteDatabase.CONFLICT_REPLACE);
    }

    /** Atomically validates and consumes an invite token (marks one-time tokens as used). */
    public synchronized boolean consumeInviteToken(String rawToken, String peerId) {
        String hash = sha256Hex(rawToken == null ? "" : rawToken.trim());
        if (hash.isEmpty()) {
            return false;
        }
        long now = System.currentTimeMillis();
        SQLiteDatabase db = getWritableDatabase();
        try (Cursor c = db.rawQuery(
                "SELECT expires_at, one_time, used_count, revoked FROM invite_tokens WHERE token_hash=?",
                new String[]{hash})) {
            if (!c.moveToFirst()) {
                return false;
            }
            long expiresAt = c.getLong(0);
            boolean oneTime = c.getInt(1) == 1;
            int usedCount = c.getInt(2);
            boolean revoked = c.getInt(3) == 1;
            if (revoked) {
                return false;
            }
            if (expiresAt > 0L && now > expiresAt) {
                return false;
            }
            if (oneTime && usedCount > 0) {
                return false;
            }
            ContentValues cv = new ContentValues();
            cv.put("used_count", usedCount + 1);
            cv.put("used_by", peerId == null ? "" : peerId);
            db.update("invite_tokens", cv, "token_hash=?", new String[]{hash});
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    public synchronized List<InviteToken> getActiveInviteTokens() {
        List<InviteToken> out = new ArrayList<>();
        long now = System.currentTimeMillis();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT token_hash, label, created_at, expires_at, one_time, used_count, used_by, revoked "
                        + "FROM invite_tokens WHERE revoked=0 ORDER BY created_at DESC",
                null)) {
            while (c.moveToNext()) {
                InviteToken it = new InviteToken();
                it.tokenHash = c.getString(0);
                it.label = c.getString(1);
                it.createdAt = c.getLong(2);
                it.expiresAt = c.getLong(3);
                it.oneTime = c.getInt(4) == 1;
                it.usedCount = c.getInt(5);
                it.usedBy = c.getString(6);
                it.revoked = c.getInt(7) == 1;
                boolean expired = it.expiresAt > 0L && now > it.expiresAt;
                boolean exhausted = it.oneTime && it.usedCount > 0;
                if (!expired && !exhausted) {
                    out.add(it);
                }
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    public synchronized void revokeInviteToken(String tokenHash) {
        ContentValues cv = new ContentValues();
        cv.put("revoked", 1);
        getWritableDatabase().update("invite_tokens", cv, "token_hash=?", new String[]{tokenHash});
    }

    public synchronized void revokeAllInviteTokens() {
        ContentValues cv = new ContentValues();
        cv.put("revoked", 1);
        getWritableDatabase().update("invite_tokens", cv, "revoked=0", null);
    }

    public synchronized void wipeAllData() {
        SQLiteDatabase db = getWritableDatabase();
        db.delete("messages", null, null);
        db.delete("peers", null, null);
        db.delete("unread", null, null);
        db.delete("outbox", null, null);
        db.delete("safety_reports", null, null);
        db.delete("invite_tokens", null, null);
        db.delete("channels", null, null);
        insertDefaultChannel(db, "general", "Open nearby group chat");
        insertDefaultChannel(db, "emergency", "SOS & safety coordination");
        insertDefaultChannel(db, "friends", "Hangout channel");
    }
}
