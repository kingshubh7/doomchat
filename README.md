# DoomChat (`com.jarvis.meshchat`) — Recovered & Patched Project

- **Original APK:** `orig/base.apk` (`v2.12.2`, `versionCode 16`)
- **Fixed APK:** `DoomChat-v2.12.3-fixed.apk` (`v2.12.3`, `versionCode 17`, v2+v3 signed, 4-byte aligned)
- **Full Audit Report:** [AUDIT_REPORT.md](AUDIT_REPORT.md)

## Folder Layout
- `orig/base.apk` — Untouched original backup
- `DoomChat-v2.12.3-fixed.apk` — Rebuilt, aligned, signed APK ready to install
- `doomchat-dev.jks` — Signing keystore (alias `doomchat`, RSA-2048)
- `apktool_out/` — Patched smali, `AndroidManifest.xml`, and `res/` (rebuildable on-device via `apktool b`)
- `app/src/main/java/` — Recreated Java source tree (28 files, decompiled from patched APK)
- `app/src/main/res/` & `app/src/main/AndroidManifest.xml` — App resources & manifest
- `analysis/` — Initial `aapt2` manifest, resources, and DEX overview dumps

## Fixes Applied in `v2.12.3`
1. **Android 14+ Foreground Service crash (`MeshService`, `MainActivity`)** — Prevents `ForegroundServiceDidNotStartInTimeException` when Bluetooth permissions are not yet granted; checks BT permissions before `startForegroundService()` and calls `stopSelf()` safely if missing.
2. **SOS tracking hijack (`MeshRouter`)** — Removed bogus `activeSosId` overwrites in `sendTextMessage()`, `sendStructuredMessage()`, and `sendLocationPin()` so only real `sendSos()` sets `activeSosId`.
3. **File chunk crashes & spoofing (`MeshRouter`)** — Capped `totalChunks` at `16384`, verified `originId.equals(incomingFile.senderId)`, and guarded `Integer.parseInt()` / `Base64.decode()`.
4. **Incoming call race & badge accuracy (`CallActivity`)** — Moved `activeInstance = this` after `callId` initialization, null-checked `callId` in `handleRemoteSignal()`, removed misleading lock icon on unencrypted LAN calls.
5. **BLE unsubscribe & state leak (`BleMeshTransport`)** — Checks `ENABLE_NOTIFICATION_VALUE` before adding to `subscribedCentrals`, removes on unsubscribe, and clears `peerMtu`, `peerRssi`, `reassembly`, and `connectCooldown` in `stop()`.
6. **Voice recorder & read receipt leaks (`ChatActivity`)** — Added `onDestroy()` to stop playback, cancel dangling `MediaRecorder`, and dismiss `recorderDialog`; guarded `sendReadReceiptsIfDm()` with `status < 3` and updates DB to avoid duplicate READ spam.
7. **Channel passphrase exposure (`MainActivity`)** — Masked EditText (`inputType = 129`) and stopped pre-filling plaintext passphrase in `showChannelPasswordDialog()`.
8. **Stale notification channels (`NotificationHelper`)** — Deletes previous `mesh_messages_ch_v{oldVer}` channel when changing notification tone.
9. **Manifest permissions (`AndroidManifest.xml`)** — Added `WRITE_EXTERNAL_STORAGE` (`maxSdkVersion="28"`) for Android 7–9 Downloads saves and `USE_FULL_SCREEN_INTENT` for Android 14 incoming calls.

## Install Note
`DoomChat-v2.12.3-fixed.apk` is signed with a new key (`doomchat-dev.jks`), so **uninstall the old `base.apk` first** before installing this build.

## Next-Level Upgrades — Now Implemented in `app/src/main/java/`!
All major security, reliability, and performance upgrades have been implemented directly in the clean Java source tree (`app/src/main/java/com/jarvis/meshchat/` — 27 files, 0 unused jadx artifacts):

### Crypto & Security Hardening
- **`CryptoManager.java`**: HKDF-SHA256 DM key derivation (+ legacy v1 decrypt), PBKDF2-HMAC-SHA256 (`120k` iters) channel keys (+ legacy v1 decrypt), AES-256-GCM AAD + byte-array E2EE helpers for media, ECDSA (`SHA256withECDSA`) signing/verification, Android Keystore (`doomchat_local_master_v1`) secret sealing, constant-time comparison.
- **`PrefsManager.java` & `ChatLockHelper.java`**: Android Keystore sealing for EC private key (with transparent legacy migration), random-salted PBKDF2 (`100k` iters) for Chat Lock PIN (removed `hashCode()` fallback), exponential lockout backoff after 5 wrong PIN attempts, replay-resistant 60s-windowed `AUTH_REQ` tokens (`v2|bucket|token`).
- **`MeshDatabase.java`**: Keystore-sealed channel passphrases, single `LEFT JOIN` query in `getAllChannels()` (fixes N+1), `getLatestMessages()`, token-safe reaction dedupe, removed UI constant coupling.
- **`MeshPacket.java`**: ECDSA signature field (`s`), canonical `signingInput()`, `MAX_TTL` clamping.

### Mesh, Calls, Share & UI Hardening
- **`MeshRouter.java`**: E2EE for DM/locked-channel text, GPS pins, structured cards, AND media files; removed plaintext DM fallback; TOFU public key pinning; ECDSA `HELLO` verification; fixed `activeSosId`; capped `totalChunks`/`pendingFiles`/decompressed size; `senderId` chunk verification; stale map eviction.
- **`BleMeshTransport.java`**: Single-thread serialized send queue, timestamped reassembly eviction, CCCD subscribe/unsubscribe check, `requestMtu()` fallback discovery, `onScanFailed()`, full `stop()` cleanup.
- **`LanMeshTransport.java`**: Symmetric connect tie-breaker (fixes dual-socket flapping), 1 MB bounded line reader, deduplicated UDP broadcasts, Battery Saver interval, socket timeouts.
- **`CallEngine.java` & `CallActivity.java`**: Single-thread `videoSendExecutor`, sender IP filtering on UDP audio/video, `STATE_INITIALIZED` checks, dynamic `CameraInfo` orientation, permission retry in `onRequestPermissionsResult()`, removed misleading lock badge.
- **`WalkieTalkieEngine.java`**: Permission & `STATE_INITIALIZED` checks, AEC & NoiseSuppressor, deduplicated broadcast targets, synchronized cleanup.
- **`ShareEngine.java` & `ShareActivity.java`**: 30s socket timeouts, non-negative size & filename sanitization, `AtomicBoolean` transfer lock, debounced peer refresh.
- **`UiUtils.java`, `RadarView.java`, `NotificationHelper.java`, `MeshService.java`, `MainActivity.java`, `ChatActivity.java`**: Two-pass `inSampleSize` image decoding, cached `SweepGradient`, old channel deletion & collision-free SOS IDs, `WakeLock` renewal, debounced tab refresh + `pttPressed` guard + `onPause()` TX stop, `REQ_PTT_AUDIO` handling, off-UI-thread media/file processing (no double-GZIP), `getLatestMessages()` read receipts, contact-card locked-network check.

## What's New in `v2.14.0`
- **In-chat `Block Peer` / `Unblock Peer` (`ChatActivity`)** — Added directly inside the DM 3-dot (`⋮`) menu below `Clear Chat History`, with confirmation dialog and `🚫 Blocked` chat subtitle.
- **`BLOCKED PEERS` in Settings (`MainActivity`, `MeshRouter`)** — Lists all blocked peers even after deleting their chat history, with one-tap confirmation to unblock. Unified `setPeerBlocked()` also clears `authorized`/`pendingRequest`.
- **Zero-Server Hybrid Tor P2P (`TorMeshTransport`, `MeshService`, `MeshDatabase` v4)** — Optional loopback-only Tor SOCKS5 (`127.0.0.1:9050`) + v3 Onion Service (`127.0.0.1:45690`) transport with `AUTO` (hybrid online ↔ offline BLE/LAN fallback), `OFFLINE`, and `ONLINE` modes, signed `.onion` discovery in `HELLO`, and TOFU-pinned `doomchat://onion?...` invites.
- **Termux helper kit (`scripts/doomchat-tor.sh`, `scripts/TERMUX_GUIDE.md`)** — Sets up local-only Tor in Termux and prints your `.onion:45690` address.

## Compiling `app/` into a New APK
To compile the hardened Java source (`app/src/main/java/`) into a new APK directly on Termux or PC:
1. Place an official Android SDK `android.jar` (API 34 or 35) at `sdk/android.jar` (or set `ANDROID_JAR=/path/to/android.jar`).
2. Provide your own signing keystore at `doomchat-dev.jks` (excluded from Git via `.gitignore`) or set `KEYSTORE=/path/to/your.jks` and `KS_ALIAS=<alias>`.
3. Run:
   ```bash
   KS_PASS='<your-password>' bash build.sh
   ```
   (Uses `aapt2`, `javac`, `d8`, Python 4-byte zipalign, and `apksigner`.)

> Download the prebuilt hardened APK from the [GitHub Releases](../../releases) page.

## Repository Structure
- `app/src/main/java/com/jarvis/meshchat/` — 27 hardened Android Java source files (zero external dependencies)
- `app/src/main/res/` & `app/src/main/AndroidManifest.xml` — Vector drawables, colors, strings, manifest
- `build.sh` — Pure CLI APK build & signing script (`aapt2` + `javac` + `d8` + zipalign + `apksigner`)
- `AUDIT_REPORT.md` — Full 23-issue code, BLE/LAN, call, share, crash & security audit
