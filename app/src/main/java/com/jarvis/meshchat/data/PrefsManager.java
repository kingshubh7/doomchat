package com.jarvis.meshchat.data;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.util.Base64;
import com.jarvis.meshchat.crypto.CryptoManager;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.HashSet;
import java.util.Set;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/**
 * SharedPreferences storage hardened with:
 * - Android Keystore sealing for EC identity private key (with transparent legacy migration)
 * - Random-salted PBKDF2-HMAC-SHA256 (100k iterations) for Chat Lock PIN
 * - Exponential backoff lockout after repeated wrong PIN attempts
 * - Constant-time hash comparison
 */
public class PrefsManager {
    private static final String PREF_NAME = "meshchat_prefs";
    private static final String PBKDF2_PREFIX = "pbkdf2$";
    private static final int PIN_PBKDF2_ITERS = 100_000;
    private static final int MAX_FREE_PIN_ATTEMPTS = 5;
    private static final SecureRandom RNG = new SecureRandom();

    private final SharedPreferences sp;

    public PrefsManager(Context context) {
        this.sp = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
    }

    public String getNodeId() {
        String id = this.sp.getString("node_id", "");
        if (id.isEmpty()) {
            return regenerateNodeId();
        }
        return id;
    }

    public String regenerateNodeId() {
        byte[] buf = new byte[4];
        RNG.nextBytes(buf);
        StringBuilder sb = new StringBuilder(8);
        for (byte b : buf) {
            sb.append(String.format("%02x", b & 0xFF));
        }
        String id = sb.toString();
        this.sp.edit().putString("node_id", id).apply();
        return id;
    }

    public String getNickname() {
        String fallback = (Build.MODEL == null || Build.MODEL.isEmpty()) ? "MeshUser" : Build.MODEL;
        return this.sp.getString("nickname", fallback);
    }

    public void setNickname(String nickname) {
        this.sp.edit().putString("nickname", nickname == null ? "" : nickname.trim()).apply();
    }

    public String getPrivateKey() {
        String stored = this.sp.getString("priv_key", "");
        if (stored.isEmpty()) {
            return "";
        }
        String plain = CryptoManager.unsealLocalSecret(stored);
        // Migrate legacy plaintext private key to Android Keystore sealed format
        if (!stored.startsWith("ks1:") && !plain.isEmpty()) {
            String sealed = CryptoManager.sealLocalSecret(plain);
            if (!sealed.equals(stored)) {
                this.sp.edit().putString("priv_key", sealed).apply();
            }
        }
        return plain;
    }

    public String getPublicKey() {
        return this.sp.getString("pub_key", "");
    }

    public void saveKeyPair(String privateKeyB64, String publicKeyB64) {
        this.sp.edit()
                .putString("priv_key", CryptoManager.sealLocalSecret(privateKeyB64))
                .putString("pub_key", publicKeyB64)
                .apply();
    }

    public String getThemeId() {
        String raw = this.sp.getString("theme_id", "system");
        if ("light".equals(raw) || "dark".equals(raw) || "system".equals(raw)) {
            return raw;
        }
        // Migrate removed legacy custom themes cleanly
        return "dark";
    }

    public void setThemeId(String id) {
        if (!"light".equals(id) && !"dark".equals(id) && !"system".equals(id)) {
            id = "system";
        }
        this.sp.edit().putString("theme_id", id).apply();
    }

    public float getFontScale() {
        return this.sp.getFloat("font_scale", 1.0f);
    }

    public void setFontScale(float scale) {
        this.sp.edit().putFloat("font_scale", scale).apply();
    }

    public boolean isReadReceiptsEnabled() {
        return this.sp.getBoolean("read_receipts", true);
    }

    public void setReadReceiptsEnabled(boolean enabled) {
        this.sp.edit().putBoolean("read_receipts", enabled).apply();
    }

    public boolean isRelayEnabled() {
        return this.sp.getBoolean("relay_enabled", true);
    }

    public void setRelayEnabled(boolean enabled) {
        this.sp.edit().putBoolean("relay_enabled", enabled).apply();
    }

    public boolean isBleEnabled() {
        return this.sp.getBoolean("ble_enabled", true);
    }

    public void setBleEnabled(boolean enabled) {
        this.sp.edit().putBoolean("ble_enabled", enabled).apply();
    }

    public boolean isLanEnabled() {
        return this.sp.getBoolean("lan_enabled", true);
    }

    public void setLanEnabled(boolean enabled) {
        this.sp.edit().putBoolean("lan_enabled", enabled).apply();
    }

    // --- Hybrid / Zero-Server Tor P2P settings ---

    /** Returns "AUTO" (hybrid), "OFFLINE" (BLE/LAN only), or "ONLINE" (Tor only). */
    public String getHybridMode() {
        String mode = this.sp.getString("hybrid_mode", "AUTO");
        if (!"AUTO".equals(mode) && !"OFFLINE".equals(mode) && !"ONLINE".equals(mode)) {
            return "AUTO";
        }
        return mode;
    }

    public void setHybridMode(String mode) {
        if (!"AUTO".equals(mode) && !"OFFLINE".equals(mode) && !"ONLINE".equals(mode)) {
            mode = "AUTO";
        }
        this.sp.edit().putString("hybrid_mode", mode).apply();
    }

    public boolean isTorEnabled() {
        return !"OFFLINE".equals(getHybridMode());
    }

    public String getMyOnionAddress() {
        return this.sp.getString("my_onion_addr", "");
    }

    public void setMyOnionAddress(String onionAddr) {
        this.sp.edit().putString("my_onion_addr", onionAddr == null ? "" : onionAddr.trim().toLowerCase()).apply();
    }

    public int getTorSocksPort() {
        return this.sp.getInt("tor_socks_port", 9050);
    }

    public void setTorSocksPort(int port) {
        int safe = (port >= 1 && port <= 65535) ? port : 9050;
        this.sp.edit().putInt("tor_socks_port", safe).apply();
    }

    public int getTorListenPort() {
        return this.sp.getInt("tor_listen_port", 45690);
    }

    public boolean isNotificationsEnabled() {
        return this.sp.getBoolean("notifs_enabled", true);
    }

    public void setNotificationsEnabled(boolean enabled) {
        this.sp.edit().putBoolean("notifs_enabled", enabled).apply();
    }

    public boolean isVibrateEnabled() {
        return this.sp.getBoolean("vibrate_enabled", true);
    }

    public void setVibrateEnabled(boolean enabled) {
        this.sp.edit().putBoolean("vibrate_enabled", enabled).apply();
    }

    public int getDefaultTtl() {
        return this.sp.getInt("default_ttl", 5);
    }

    public void setDefaultTtl(int ttl) {
        this.sp.edit().putInt("default_ttl", Math.max(1, Math.min(7, ttl))).apply();
    }

    public boolean isMeshRunning() {
        return this.sp.getBoolean("mesh_running", true);
    }

    public void setMeshRunning(boolean running) {
        this.sp.edit().putBoolean("mesh_running", running).apply();
    }

    public String getStatusTag() {
        return this.sp.getString("status_tag", "🟢 Available");
    }

    public void setStatusTag(String tag) {
        this.sp.edit().putString("status_tag", tag == null ? "" : tag.trim()).apply();
    }

    public boolean isBatterySaver() {
        return this.sp.getBoolean("battery_saver", false);
    }

    public void setBatterySaver(boolean enabled) {
        this.sp.edit().putBoolean("battery_saver", enabled).apply();
    }

    public String getNotifToneUri() {
        return this.sp.getString("notif_tone_uri", "default");
    }

    public void setNotifToneUri(String uri) {
        this.sp.edit().putString("notif_tone_uri", uri == null ? "" : uri).apply();
    }

    public int getNotifChannelVersion() {
        return this.sp.getInt("notif_ch_ver", 1);
    }

    public int bumpNotifChannelVersion() {
        int next = getNotifChannelVersion() + 1;
        this.sp.edit().putInt("notif_ch_ver", next).apply();
        return next;
    }

    // --- Chat Lock PIN (PBKDF2-HMAC-SHA256 + lockout backoff) ---

    public boolean hasChatLockPin() {
        return !this.sp.getString("chat_lock_pin_hash", "").isEmpty();
    }

    public void setChatLockPin(String pin) {
        String hashed = hashPinPbkdf2(pin);
        if (!hashed.isEmpty()) {
            this.sp.edit()
                    .putString("chat_lock_pin_hash", hashed)
                    .putInt("pin_fail_count", 0)
                    .putLong("pin_lock_until", 0L)
                    .apply();
        }
    }

    public long getPinLockoutRemainingMs() {
        long until = this.sp.getLong("pin_lock_until", 0L);
        return Math.max(0L, until - System.currentTimeMillis());
    }

    public void resetPinFailures() {
        this.sp.edit().putInt("pin_fail_count", 0).putLong("pin_lock_until", 0L).apply();
    }

    public void recordPinFailure() {
        int fails = this.sp.getInt("pin_fail_count", 0) + 1;
        long lockUntil = 0L;
        if (fails >= MAX_FREE_PIN_ATTEMPTS) {
            int tier = Math.min(4, fails - MAX_FREE_PIN_ATTEMPTS);
            long penaltyMs = Math.min(300_000L, 30_000L << tier);
            lockUntil = System.currentTimeMillis() + penaltyMs;
        }
        this.sp.edit().putInt("pin_fail_count", fails).putLong("pin_lock_until", lockUntil).apply();
    }

    public boolean verifyChatLockPin(String pin) {
        if (pin == null || getPinLockoutRemainingMs() > 0L) {
            return false;
        }
        String stored = this.sp.getString("chat_lock_pin_hash", "");
        if (stored.isEmpty()) {
            return false;
        }
        boolean ok;
        if (stored.startsWith(PBKDF2_PREFIX)) {
            String[] parts = stored.split("\\$");
            if (parts.length != 3) {
                return false;
            }
            byte[] salt = Base64.decode(parts[1], Base64.NO_WRAP);
            String computed = pbkdf2Hex(pin.trim(), salt, PIN_PBKDF2_ITERS);
            ok = CryptoManager.constantTimeEquals(parts[2], computed);
        } else {
            // Transparently verify and upgrade legacy v1 static-salt SHA-256 PIN hash
            ok = CryptoManager.constantTimeEquals(stored, legacyHashPin(pin));
            if (ok) {
                setChatLockPin(pin);
            }
        }
        if (ok) {
            resetPinFailures();
        } else {
            recordPinFailure();
        }
        return ok;
    }

    private String hashPinPbkdf2(String pin) {
        byte[] salt = new byte[16];
        RNG.nextBytes(salt);
        String hex = pbkdf2Hex(pin.trim(), salt, PIN_PBKDF2_ITERS);
        if (hex.isEmpty()) {
            return "";
        }
        return PBKDF2_PREFIX + Base64.encodeToString(salt, Base64.NO_WRAP) + "$" + hex;
    }

    private static String pbkdf2Hex(String input, byte[] salt, int iters) {
        try {
            SecretKeyFactory skf = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
            PBEKeySpec spec = new PBEKeySpec(input.toCharArray(), salt, iters, 256);
            byte[] out = skf.generateSecret(spec).getEncoded();
            spec.clearPassword();
            StringBuilder sb = new StringBuilder(out.length * 2);
            for (byte b : out) {
                sb.append(String.format("%02x", b & 0xFF));
            }
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }

    private static String legacyHashPin(String pin) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(("offgrid_pin_v1:" + pin.trim()).getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : digest) {
                sb.append(String.format("%02x", b & 0xFF));
            }
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }

    public boolean isUseBiometricForChatLock() {
        return this.sp.getBoolean("chat_lock_bio", true);
    }

    public void setUseBiometricForChatLock(boolean enabled) {
        this.sp.edit().putBoolean("chat_lock_bio", enabled).apply();
    }

    public Set<String> getLockedChats() {
        String raw = this.sp.getString("locked_chats", "");
        HashSet<String> set = new HashSet<>();
        if (!raw.isEmpty()) {
            for (String item : raw.split(",")) {
                if (!item.trim().isEmpty()) {
                    set.add(item.trim());
                }
            }
        }
        return set;
    }

    public boolean isChatLocked(String convId) {
        return convId != null && getLockedChats().contains(convId);
    }

    public void setChatLocked(String convId, boolean locked) {
        Set<String> set = getLockedChats();
        if (locked) {
            set.add(convId);
        } else {
            set.remove(convId);
        }
        StringBuilder sb = new StringBuilder();
        for (String id : set) {
            if (sb.length() > 0) {
                sb.append(",");
            }
            sb.append(id);
        }
        this.sp.edit().putString("locked_chats", sb.toString()).apply();
    }

    public int getLockedChatCount() {
        return getLockedChats().size();
    }

    public void clearChatLockData() {
        this.sp.edit()
                .remove("locked_chats")
                .remove("chat_lock_pin_hash")
                .remove("pin_fail_count")
                .remove("pin_lock_until")
                .apply();
    }

    // --- Network Privacy Mode & Replay-resistant Join Passcode ---

    public String getNetworkPrivacyMode() {
        return this.sp.getString("net_privacy_mode", "OPEN");
    }

    public void setNetworkPrivacyMode(String mode) {
        if (!"OPEN".equals(mode) && !"REQUEST".equals(mode) && !"LOCKED".equals(mode)) {
            mode = "OPEN";
        }
        this.sp.edit().putString("net_privacy_mode", mode).apply();
    }

    public boolean hasNetworkPasscode() {
        return !this.sp.getString("net_pass_hash", "").isEmpty();
    }

    public void setNetworkPasscode(String passcode) {
        this.sp.edit().putString("net_pass_hash", computeNetworkPassHash(getNodeId(), passcode)).apply();
    }

    public boolean verifyNetworkPasscodeHash(String providedHash) {
        String stored = this.sp.getString("net_pass_hash", "");
        return !stored.isEmpty() && CryptoManager.constantTimeEquals(stored, providedHash);
    }

    /**
     * Replay-resistant token: SHA-256(baseHash + ":" + senderId + ":" + timeBucket60s).
     */
    public boolean verifyNetworkPasscodeToken(String senderId, String token, long bucket) {
        String baseHash = this.sp.getString("net_pass_hash", "");
        if (baseHash.isEmpty() || senderId == null || token == null) {
            return false;
        }
        long nowBucket = System.currentTimeMillis() / 60_000L;
        if (Math.abs(nowBucket - bucket) > 1L) {
            return false;
        }
        String expected = deriveAuthToken(baseHash, senderId, bucket);
        return CryptoManager.constantTimeEquals(expected, token);
    }

    public static String deriveAuthToken(String baseHash, String senderId, long bucket) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(("offgrid_auth_v2:" + baseHash + ":" + senderId + ":" + bucket)
                            .getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                sb.append(String.format("%02x", b & 0xFF));
            }
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }

    public static String computeNetworkPassHash(String nodeId, String passcode) {
        byte[] salt = ("offgrid_net_v1:" + nodeId).getBytes(StandardCharsets.UTF_8);
        return pbkdf2Hex(passcode == null ? "" : passcode.trim(), salt, 50_000);
    }

    public String getAppLanguage() {
        return this.sp.getString("app_lang", "en");
    }

    public void setAppLanguage(String lang) {
        this.sp.edit().putString("app_lang", "hi".equals(lang) ? "hi" : "en").apply();
    }

    public boolean hasAcceptedTerms() {
        return this.sp.getBoolean("accepted_ugc_terms_v1", false);
    }

    public void setAcceptedTerms(boolean accepted) {
        this.sp.edit().putBoolean("accepted_ugc_terms_v1", accepted).apply();
    }
}
