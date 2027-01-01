# DoomChat (`com.jarvis.meshchat`) — v2.20.0

- **Latest Release:** [`v2.20.0`](https://github.com/kingshubh7/doomchat/releases/latest) (`versionCode 27`, `targetSdk 36` / Android 16, v2+v3 signed APK + validated Play Store `.aab`)
- **User Manual (PDF):** `DoomChat-v2.20.0-User-Manual.pdf` (attached on every GitHub Release)
- **Original Backup:** `orig/base.apk` (`v2.12.2`, `versionCode 16`)
- **Privacy Policy:** [PRIVACY_POLICY.md](PRIVACY_POLICY.md) • **Full Audit Report:** [AUDIT_REPORT.md](AUDIT_REPORT.md)

## Folder Layout
- `orig/base.apk` — Untouched original backup
- `DoomChat-v2.20.0.apk` / `DoomChat-v2.20.0.aab` — Latest signed APK & Play Store App Bundle (gitignored; download from [GitHub Releases](https://github.com/kingshubh7/doomchat/releases/latest))
- `DoomChat-v2.20.0-User-Manual.pdf` — Updated 6-page vector PDF setup & feature manual
- `doomchat-v214-dev.jks` / `doomchat-dev.jks` — Signing keystores (excluded from Git via `.gitignore`)
- `app/src/main/java/` — Hardened Java source tree (zero third-party trackers/SDKs)
- `app/src/main/res/` & `app/src/main/AndroidManifest.xml` — Adaptive icons, network security config, manifest
- `scripts/doomchat-tor.sh` & `scripts/TERMUX_GUIDE.md` — Zero-server Termux Tor P2P helper kit
- `docs/` — GitHub Pages `privacy-policy.html` & `terms.html`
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

## Release History (`v2.14.0` → `v2.20.0`)

### `v2.20.0` — 2-Step SOS Confirmation, Trusted Circle, Live GPS & Emergency Dialer/SMS
- **2-Step SOS Confirmation (`MainActivity`):** Prevents accidental pocket taps — Step 1 reviews recipients, optional note, and GPS status (`REVIEW & CONFIRM →`); Step 2 displays a dedicated red confirmation dialog (`CONFIRM & SEND SOS`).
- **Trusted Emergency SOS Circle (`PrefsManager`, Settings → `Emergency SOS Circle`):** Save up to 5 **Trusted DoomChat Peers** (recommended: 3) and up to 5 **Trusted Phone Numbers** (via zero-permission Contacts Picker or manual entry) — **zero `READ_CONTACTS`, `SEND_SMS`, or `CALL_PHONE` permissions**.
- **Online + Offline Priority Routing & Live GPS Tracking (`MeshRouter`):** On SOS confirm, broadcasts `TYPE_SOS` (`TTL 10`, target `15+` phones) over **BLE + Wi-Fi LAN + Tor** (including blocked peers), **and** sends direct priority `TYPE_SOS` alerts + Google Maps GPS link to every Trusted DoomChat Peer (via Tor P2P with outbox queueing when offline), plus silent live GPS updates every `45s` / `>= 25m` move for up to `15 minutes` until stopped.
- **Active SOS Control Panel:** Tap the active red SOS pill anytime for live ACK reach count, coordinates, **one-tap `Call 112` (Police/Emergency) & `Call 1091` (Women's Helpline) dialer** (`ACTION_DIAL`), **one-tap pre-filled SMS to Trusted Circle with GPS link** (`ACTION_SENDTO`), Share SOS, and **`I'm Safe — Stop SOS`**. *(Note: no third-party app can auto-dispatch directly to police servers without official govt integration.)*

### `v2.19.0` — Brand Logo in App Headers
- Added the crisp vector **DoomChat** logo badge (`R.drawable.ic_launcher`) beside the **DoomChat** title in the main top bar (visible across **Chats**, **Channels**, **Peers**, and **Settings**) and inside the **DoomChat Share** header (`ShareActivity`).

### `v2.18.0` — Bottom Share Tab & Top-Menu Settings
- Replaced the bottom navigation **Settings** tab with direct **Share** (`ShareActivity`, fast LAN file transfer) — **Settings** lives cleanly inside the top **`⋮`** menu with a `← Settings` header and back-button navigation to **Chats**.
- Refreshed Settings icon badges for crisp uniform contrast (`Invite Friends & Share`, `Help, Legal & Reset`).

### `v2.17.0` — Modern WhatsApp-Style UI & Zero-Permission Contacts Invite
- Crisp **Dark** (`#0B141A` / `#005C4B` bubbles / `#22C55E`) and **Light** (`#F0F2F5` / `#008069`) palettes (3 modes: **System Default**, **Dark**, **Light**).
- Compact edge-to-edge **Chats** & **Channels** rows with circular avatars, timestamps, unread badges, hairline dividers, and circular chat header avatars (`ChatActivity`).
- **Grouped Settings (7 compact rows)** replacing sprawling cards (*Account & Identity*, *Chats & Theme*, *Privacy & Security*, *Online P2P (Tor)*, *Mesh & Notifications*, *Invite Friends & Share*, *Help, Legal & Reset*).
- **Floating `+` button & top `⋮` Quick Actions menu** with Android's **no-permission Contacts Picker** (**zero `READ_CONTACTS` permission**, Play Store-safe) to invite friends via **WhatsApp**, **SMS**, or **Any App** with the latest GitHub link, setup guide, and optional 24h one-time Tor link.

### `v2.16.0` — One-Time & Expiring Online Invite Links
- Added `invite_tokens` SQLite table (`MeshDatabase` v6) storing **SHA-256 hashes** of 128-bit tokens (cleared on Panic Wipe).
- Generate **One-Time (1h / 24h / 7d)**, **Reusable (24h)**, or **Permanent** `doomchat://onion?...` links; ECDSA-signed `inv1|` claim verification auto-burns one-time links on first join and queues in outbox while offline.
- **Manage Active Invites** dialog with remaining expiry timer, individual **Revoke**, and **Revoke All**.

### `v2.15.0` — Simplified 3-Mode Themes & Play Store API 36 Prep
- Simplified theme picker to **System Default** (auto follows phone Dark/Light), **Dark**, and **Light**.
- Upgraded `targetSdk 36` (Android 16) with Edge-to-Edge `UiUtils.applyEdgeToEdge(...)`, UGC Terms consent & **Report Peer/Message** (`SafetyHelper`, `MeshDatabase` v5 `safety_reports`), `network_security_config.xml` (cleartext loopback-only), adaptive launcher icons, removed `USE_FULL_SCREEN_INTENT`, and added signed `.aab` bundle builds via `bundletool`.

### `v2.14.1` – `v2.14.2` — Live Online/Offline Status & Quiet Background Sync
- Live `🟢 Online` / `⚪ Offline` indicators across Home, Peers, and Chat headers (4s Tor probe with 2-miss debounce).
- Silent `CH_STATUS` notification updates only on real state transitions; background beacons slowed to **15 min** (normal) / **30 min** (Battery Saver) with `SCAN_MODE_LOW_POWER`.

### `v2.14.0` — Block/Unblock Peers & Zero-Server Hybrid Tor P2P
- **In-chat `Block Peer` / `Unblock Peer` (`ChatActivity`)** inside the DM 3-dot (`⋮`) menu, plus **`BLOCKED PEERS`** management in Settings (persists even after deleting chat history).
- **Zero-Server Hybrid Tor P2P (`TorMeshTransport`, `MeshService`, `MeshDatabase` v4)** — loopback-only Tor SOCKS5 (`127.0.0.1:9050`) + v3 Onion Service (`127.0.0.1:45690`) with `AUTO` / `OFFLINE` / `ONLINE` modes, signed `.onion` discovery in `HELLO`, and TOFU-pinned `doomchat://onion?...` invites.
- **Termux helper kit (`scripts/doomchat-tor.sh`, `scripts/TERMUX_GUIDE.md`)** — sets up local-only Tor in Termux and prints your `.onion:45690` address.

## Compiling `app/` into a New APK & AAB
To compile the Java source directly on Termux or PC:
1. Place official Android SDK **`android-36.jar`** at `sdk/android-36.jar` (and `bundletool.jar` at `sdk/bundletool.jar` for `.aab`).
2. Provide your signing keystore (`KEYSTORE=/path/to/your.jks`, `KS_ALIAS=<alias>`). Note: `v2.14.0–v2.17.0` share `doomchat-v214-dev.jks` (excluded from Git).
3. Run:
   ```bash
   KS_PASS='<your-password>' bash build.sh
   ```
   (Uses `aapt2`, `javac`, `d8`, Python 4-byte zipalign, `apksigner`, `jarsigner`, and `bundletool validate`.)

> Download the prebuilt signed APK, AAB, Termux Tor Kit, and User Manual PDF from the [GitHub Releases](https://github.com/kingshubh7/doomchat/releases/latest) page.

## Repository Structure
- `app/src/main/java/com/jarvis/meshchat/` — 27 hardened Android Java source files (zero external dependencies)
- `app/src/main/res/` & `app/src/main/AndroidManifest.xml` — Vector drawables, colors, strings, manifest
- `build.sh` — Pure CLI APK build & signing script (`aapt2` + `javac` + `d8` + zipalign + `apksigner`)
- `AUDIT_REPORT.md` — Full 23-issue code, BLE/LAN, call, share, crash & security audit
