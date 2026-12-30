package com.jarvis.meshchat.crypto;

import android.os.Build;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import javax.crypto.Cipher;
import javax.crypto.KeyAgreement;
import javax.crypto.KeyGenerator;
import javax.crypto.Mac;
import javax.crypto.SecretKey;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Cryptographic primitives for DoomChat:
 * - EC P-256 identity keypair (ECDH key agreement + ECDSA packet signatures)
 * - HKDF-style domain separation for DM keys
 * - PBKDF2-HMAC-SHA256 (120k iterations) for passphrase-locked channels (+ legacy v1 decrypt)
 * - AES-256-GCM encryption for text, structured payloads, and raw media bytes (with optional AAD)
 * - Android Keystore AES-256-GCM sealing for secrets stored at rest
 */
public class CryptoManager {
    private static final int GCM_IV_LEN = 12;
    private static final int GCM_TAG_BITS = 128;
    private static final int PBKDF2_ITERS = 120_000;
    private static final String KEYSTORE_PROVIDER = "AndroidKeyStore";
    private static final String LOCAL_KEY_ALIAS = "doomchat_local_master_v1";
    private static final String SEAL_PREFIX = "ks1:";
    private static final String ENC_V2_PREFIX = "v2:";
    private static final SecureRandom RNG = new SecureRandom();

    private KeyPair identityKeyPair;

    public CryptoManager(String privateKeyB64, String publicKeyB64) {
        if (privateKeyB64 != null && !privateKeyB64.isEmpty()
                && publicKeyB64 != null && !publicKeyB64.isEmpty()) {
            try {
                KeyFactory kf = KeyFactory.getInstance("EC");
                PublicKey pub = kf.generatePublic(
                        new X509EncodedKeySpec(Base64.decode(publicKeyB64, Base64.NO_WRAP)));
                this.identityKeyPair = new KeyPair(
                        pub,
                        kf.generatePrivate(
                                new PKCS8EncodedKeySpec(Base64.decode(privateKeyB64, Base64.NO_WRAP))));
            } catch (Exception ignored) {
            }
        }
        if (this.identityKeyPair == null) {
            this.identityKeyPair = generateNewKeyPair();
        }
    }

    public static KeyPair generateNewKeyPair() {
        try {
            KeyPairGenerator kpg = KeyPairGenerator.getInstance("EC");
            kpg.initialize(new ECGenParameterSpec("secp256r1"), RNG);
            return kpg.generateKeyPair();
        } catch (Exception e) {
            throw new RuntimeException("Unable to generate EC identity keypair", e);
        }
    }

    public void regenerateIdentity() {
        this.identityKeyPair = generateNewKeyPair();
    }

    public String getPublicKeyBase64() {
        return Base64.encodeToString(this.identityKeyPair.getPublic().getEncoded(), Base64.NO_WRAP);
    }

    public String getPrivateKeyBase64() {
        return Base64.encodeToString(this.identityKeyPair.getPrivate().getEncoded(), Base64.NO_WRAP);
    }

    public static String fingerprintOf(String publicKeyB64) {
        if (publicKeyB64 == null || publicKeyB64.isEmpty()) {
            return "NO-KEY";
        }
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(Base64.decode(publicKeyB64, Base64.NO_WRAP));
            return String.format("%02X%02X-%02X%02X",
                    digest[0] & 0xFF, digest[1] & 0xFF,
                    digest[2] & 0xFF, digest[3] & 0xFF);
        } catch (Exception e) {
            return "ERR";
        }
    }

    public String getMyFingerprint() {
        return fingerprintOf(getPublicKeyBase64());
    }

    /** Constant-time equality check for hashes and MACs. */
    public static boolean constantTimeEquals(String a, String b) {
        if (a == null || b == null) {
            return false;
        }
        byte[] ba = a.getBytes(StandardCharsets.UTF_8);
        byte[] bb = b.getBytes(StandardCharsets.UTF_8);
        return MessageDigest.isEqual(ba, bb);
    }

    /** Sign arbitrary text with our ECDSA identity private key. */
    public String sign(String message) {
        if (message == null) {
            return "";
        }
        try {
            Signature sig = Signature.getInstance("SHA256withECDSA");
            sig.initSign(this.identityKeyPair.getPrivate(), RNG);
            sig.update(message.getBytes(StandardCharsets.UTF_8));
            return Base64.encodeToString(sig.sign(), Base64.NO_WRAP);
        } catch (Exception e) {
            return "";
        }
    }

    /** Verify an ECDSA signature against a peer's Base64 X.509 public key. */
    public static boolean verify(String message, String signatureB64, String publicKeyB64) {
        if (message == null || signatureB64 == null || signatureB64.isEmpty()
                || publicKeyB64 == null || publicKeyB64.isEmpty()) {
            return false;
        }
        try {
            PublicKey pub = KeyFactory.getInstance("EC")
                    .generatePublic(new X509EncodedKeySpec(Base64.decode(publicKeyB64, Base64.NO_WRAP)));
            Signature sig = Signature.getInstance("SHA256withECDSA");
            sig.initVerify(pub);
            sig.update(message.getBytes(StandardCharsets.UTF_8));
            return sig.verify(Base64.decode(signatureB64, Base64.NO_WRAP));
        } catch (Exception e) {
            return false;
        }
    }

    /** HKDF-SHA256 (extract + single-block expand) for ECDH shared secrets. */
    private static byte[] hkdfSha256(byte[] ikm, byte[] salt, byte[] info) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(salt, "HmacSHA256"));
        byte[] prk = mac.doFinal(ikm);

        mac.init(new SecretKeySpec(prk, "HmacSHA256"));
        mac.update(info);
        mac.update((byte) 1);
        return mac.doFinal();
    }

    private SecretKey deriveSharedKeyV2(String peerPublicKeyB64) throws Exception {
        PublicKey peerPub = KeyFactory.getInstance("EC")
                .generatePublic(new X509EncodedKeySpec(Base64.decode(peerPublicKeyB64, Base64.NO_WRAP)));
        KeyAgreement ka = KeyAgreement.getInstance("ECDH");
        ka.init(this.identityKeyPair.getPrivate());
        ka.doPhase(peerPub, true);
        byte[] secret = ka.generateSecret();
        byte[] derived = hkdfSha256(
                secret,
                "doomchat-dm-v2".getBytes(StandardCharsets.UTF_8),
                "aes-256-gcm".getBytes(StandardCharsets.UTF_8));
        return new SecretKeySpec(derived, "AES");
    }

    private SecretKey deriveSharedKeyLegacy(String peerPublicKeyB64) throws Exception {
        PublicKey peerPub = KeyFactory.getInstance("EC")
                .generatePublic(new X509EncodedKeySpec(Base64.decode(peerPublicKeyB64, Base64.NO_WRAP)));
        KeyAgreement ka = KeyAgreement.getInstance("ECDH");
        ka.init(this.identityKeyPair.getPrivate());
        ka.doPhase(peerPub, true);
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(ka.generateSecret());
        return new SecretKeySpec(digest, "AES");
    }

    private SecretKey deriveChannelKeyV2(String passphrase, String channelName) throws Exception {
        byte[] salt = ("doomchat-ch-v2:" + channelName.toLowerCase().trim())
                .getBytes(StandardCharsets.UTF_8);
        SecretKeyFactory skf = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
        PBEKeySpec spec = new PBEKeySpec(passphrase.toCharArray(), salt, PBKDF2_ITERS, 256);
        byte[] keyBytes = skf.generateSecret(spec).getEncoded();
        spec.clearPassword();
        return new SecretKeySpec(keyBytes, "AES");
    }

    private SecretKey deriveChannelKeyLegacy(String passphrase, String channelName) throws Exception {
        byte[] digest = MessageDigest.getInstance("SHA-256")
                .digest(("meshchat-ch-v1:" + channelName + ":" + passphrase).getBytes(StandardCharsets.UTF_8));
        return new SecretKeySpec(digest, "AES");
    }

    private static byte[] encryptBytes(byte[] plain, SecretKey key, byte[] aad) throws Exception {
        byte[] iv = new byte[GCM_IV_LEN];
        RNG.nextBytes(iv);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_BITS, iv));
        if (aad != null && aad.length > 0) {
            cipher.updateAAD(aad);
        }
        byte[] ct = cipher.doFinal(plain);
        byte[] out = new byte[GCM_IV_LEN + ct.length];
        System.arraycopy(iv, 0, out, 0, GCM_IV_LEN);
        System.arraycopy(ct, 0, out, GCM_IV_LEN, ct.length);
        return out;
    }

    private static byte[] decryptBytes(byte[] blob, SecretKey key, byte[] aad) throws Exception {
        if (blob == null || blob.length <= GCM_IV_LEN) {
            throw new IllegalArgumentException("Ciphertext too short");
        }
        byte[] iv = new byte[GCM_IV_LEN];
        byte[] ct = new byte[blob.length - GCM_IV_LEN];
        System.arraycopy(blob, 0, iv, 0, GCM_IV_LEN);
        System.arraycopy(blob, GCM_IV_LEN, ct, 0, ct.length);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_BITS, iv));
        if (aad != null && aad.length > 0) {
            cipher.updateAAD(aad);
        }
        return cipher.doFinal(ct);
    }

    public String encryptForPeer(String plaintext, String peerPublicKeyB64) {
        return encryptForPeer(plaintext, peerPublicKeyB64, null);
    }

    public String encryptForPeer(String plaintext, String peerPublicKeyB64, String aad) {
        try {
            byte[] aadBytes = aad == null ? null : aad.getBytes(StandardCharsets.UTF_8);
            byte[] blob = encryptBytes(
                    plaintext.getBytes(StandardCharsets.UTF_8),
                    deriveSharedKeyV2(peerPublicKeyB64),
                    aadBytes);
            return ENC_V2_PREFIX + Base64.encodeToString(blob, Base64.NO_WRAP);
        } catch (Exception e) {
            return null;
        }
    }

    public String decryptFromPeer(String ciphertext, String peerPublicKeyB64) {
        return decryptFromPeer(ciphertext, peerPublicKeyB64, null);
    }

    public String decryptFromPeer(String ciphertext, String peerPublicKeyB64, String aad) {
        if (ciphertext == null || ciphertext.isEmpty()) {
            return null;
        }
        try {
            if (ciphertext.startsWith(ENC_V2_PREFIX)) {
                byte[] blob = Base64.decode(ciphertext.substring(ENC_V2_PREFIX.length()), Base64.NO_WRAP);
                byte[] aadBytes = aad == null ? null : aad.getBytes(StandardCharsets.UTF_8);
                return new String(decryptBytes(blob, deriveSharedKeyV2(peerPublicKeyB64), aadBytes),
                        StandardCharsets.UTF_8);
            }
            // Legacy v1 compatibility (no prefix, SHA-256 ECDH secret, no AAD)
            byte[] blob = Base64.decode(ciphertext, Base64.NO_WRAP);
            return new String(decryptBytes(blob, deriveSharedKeyLegacy(peerPublicKeyB64), null),
                    StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        }
    }

    public String encryptForChannel(String plaintext, String passphrase, String channelName) {
        try {
            byte[] aad = ("ch:" + channelName.toLowerCase().trim()).getBytes(StandardCharsets.UTF_8);
            byte[] blob = encryptBytes(
                    plaintext.getBytes(StandardCharsets.UTF_8),
                    deriveChannelKeyV2(passphrase, channelName),
                    aad);
            return ENC_V2_PREFIX + Base64.encodeToString(blob, Base64.NO_WRAP);
        } catch (Exception e) {
            return null;
        }
    }

    public String decryptForChannel(String ciphertext, String passphrase, String channelName) {
        if (ciphertext == null || ciphertext.isEmpty()) {
            return null;
        }
        try {
            if (ciphertext.startsWith(ENC_V2_PREFIX)) {
                byte[] blob = Base64.decode(ciphertext.substring(ENC_V2_PREFIX.length()), Base64.NO_WRAP);
                byte[] aad = ("ch:" + channelName.toLowerCase().trim()).getBytes(StandardCharsets.UTF_8);
                return new String(decryptBytes(blob, deriveChannelKeyV2(passphrase, channelName), aad),
                        StandardCharsets.UTF_8);
            }
            // Legacy v1 compatibility
            byte[] blob = Base64.decode(ciphertext, Base64.NO_WRAP);
            return new String(decryptBytes(blob, deriveChannelKeyLegacy(passphrase, channelName), null),
                    StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        }
    }

    public byte[] encryptBytesForPeer(byte[] raw, String peerPublicKeyB64) {
        try {
            return encryptBytes(raw, deriveSharedKeyV2(peerPublicKeyB64),
                    "file:dm".getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            return null;
        }
    }

    public byte[] decryptBytesFromPeer(byte[] blob, String peerPublicKeyB64) {
        try {
            return decryptBytes(blob, deriveSharedKeyV2(peerPublicKeyB64),
                    "file:dm".getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            return null;
        }
    }

    public byte[] encryptBytesForChannel(byte[] raw, String passphrase, String channelName) {
        try {
            byte[] aad = ("file:ch:" + channelName.toLowerCase().trim()).getBytes(StandardCharsets.UTF_8);
            return encryptBytes(raw, deriveChannelKeyV2(passphrase, channelName), aad);
        } catch (Exception e) {
            return null;
        }
    }

    public byte[] decryptBytesFromChannel(byte[] blob, String passphrase, String channelName) {
        try {
            byte[] aad = ("file:ch:" + channelName.toLowerCase().trim()).getBytes(StandardCharsets.UTF_8);
            return decryptBytes(blob, deriveChannelKeyV2(passphrase, channelName), aad);
        } catch (Exception e) {
            return null;
        }
    }

    // --- Android Keystore wrapping for secrets at rest ---

    private static SecretKey getOrCreateLocalKeystoreKey() throws Exception {
        KeyStore ks = KeyStore.getInstance(KEYSTORE_PROVIDER);
        ks.load(null);
        if (ks.containsAlias(LOCAL_KEY_ALIAS)) {
            return ((KeyStore.SecretKeyEntry) ks.getEntry(LOCAL_KEY_ALIAS, null)).getSecretKey();
        }
        KeyGenerator kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER);
        KeyGenParameterSpec spec = new KeyGenParameterSpec.Builder(
                LOCAL_KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build();
        kg.init(spec);
        return kg.generateKey();
    }

    /** Encrypt a sensitive string using Android Keystore before persisting locally. */
    public static String sealLocalSecret(String plaintext) {
        if (plaintext == null || plaintext.isEmpty()) {
            return "";
        }
        if (plaintext.startsWith(SEAL_PREFIX) || Build.VERSION.SDK_INT < 23) {
            return plaintext;
        }
        try {
            SecretKey key = getOrCreateLocalKeystoreKey();
            byte[] blob = encryptBytes(plaintext.getBytes(StandardCharsets.UTF_8), key, null);
            return SEAL_PREFIX + Base64.encodeToString(blob, Base64.NO_WRAP);
        } catch (Exception e) {
            return plaintext;
        }
    }

    /** Decrypt a Keystore-sealed string; returns plaintext unchanged for legacy unsealed values. */
    public static String unsealLocalSecret(String stored) {
        if (stored == null || stored.isEmpty()) {
            return "";
        }
        if (!stored.startsWith(SEAL_PREFIX)) {
            return stored;
        }
        try {
            SecretKey key = getOrCreateLocalKeystoreKey();
            byte[] blob = Base64.decode(stored.substring(SEAL_PREFIX.length()), Base64.NO_WRAP);
            return new String(decryptBytes(blob, key, null), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "";
        }
    }
}
