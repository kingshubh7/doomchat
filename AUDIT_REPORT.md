# DoomChat (`com.jarvis.meshchat` v2.12.2) — Full Code & Security Audit

- **Source APK:** `/data/user/0/ai.antigem/files/home/base.apk` (`161,088` bytes, `versionCode: 16`)
- **SDK:** `minSdk 24`, `targetSdk 34`, `compileSdk 35`
- **Decompiled Java:** `27` files, `12,569` lines (`jadx 1.5.7`)
- **Decoded APK:** `apktool 3.0.3-dirty` (`AndroidManifest.xml`, `res/`, `smali/`)

---

## Executive Summary

DoomChat is a clean, pure-Android-SDK offline mesh chat app (zero third-party runtime dependencies) with BLE + LAN mesh routing, ECDH/AES-GCM DMs, passphrase channels, SOS broadcast, voice notes, camera/file transfer, LAN voice/video calls, walkie-talkie PTT, and high-speed LAN file sharing.

During the full audit across all 27 classes, I found **23 concrete issues** spanning **crashes**, **BLE/LAN reliability**, **calls & audio**, **file sharing**, **security/privacy**, and **UI/UX**.

---

## 1. Critical / High Crash & Stability Bugs

### [C1] Android 14+ `ForegroundServiceDidNotStartInTimeException` Crash
- **Files:** `MeshService.java`, `MainActivity.java`
- **Issue:** On Android 14+ (`targetSdk 34`), `MainActivity.onResume()` calls `MeshService.startService()` (which calls `startForegroundService()`) even before Bluetooth runtime permissions are granted. Inside `MeshService.promoteForeground()`, `startForeground(...)` is silently skipped when BT permissions are missing. Android kills the app with `ForegroundServiceDidNotStartInTimeException` after ~5 seconds.
- **Fix:** Check BT permissions before calling `startForegroundService()` in `MainActivity.onResume()`, AND inside `MeshService.promoteForeground()` call `stopSelf()` cleanly if API 34+ lacks required permissions for `FOREGROUND_SERVICE_CONNECTED_DEVICE`.

### [C2] `MeshRouter.handleFileChunk()` — Crash & OOM Vectors
- **File:** `MeshRouter.java` (`handleFileMeta`, `handleFileChunk`)
- **Issues:**
  - `Integer.parseInt(strArrSplit[1])` is unguarded → malformed packet throws `NumberFormatException`.
  - `Base64.decode(meshPacket.payload, 2)` is unguarded → invalid Base64 throws `IllegalArgumentException`.
  - `new byte[incomingFile.totalChunks][]` has **no max chunk cap** → malicious/corrupt `chunks` value triggers `OutOfMemoryError`.
  - `GZIPInputStream` loop has **no max decompressed size cap** → gzip bomb / OOM risk.
  - `senderId` is **not verified** in `handleFileChunk()` → another peer can overwrite/corrupt an active transfer with the same `fid`.
  - Full file held in RAM 3× simultaneously (`chunks[][]` + raw `ByteArrayOutputStream` + decompressed `ByteArrayOutputStream`).
- **Fix:** Validate `totalChunks` (`1..16384`), verify `incomingFile.senderId.equals(meshPacket.originId)`, wrap `parseInt`/`Base64.decode` in `try/catch`, enforce max decompressed size (15 MB), and cap `pendingFiles` size.

### [C3] `MeshRouter.activeSosId` Overwritten by Every Normal Message
- **File:** `MeshRouter.java` (`sendTextMessage`, `sendStructuredMessage`, `sendLocationPin`)
- **Issue:** Lines setting `this.activeSosId = meshPacket.packetId;` run on **every regular text, poll, event, contact, and GPS pin** — not just SOS! `MainActivity.onStatusChanged()` then falsely displays `"SOS reached X/15+ peers"` for normal messages, and breaks real SOS tracking.
- **Fix:** Only assign `activeSosId` inside `sendSos()`.

### [C4] `CallActivity` — Background Launch Block & Race NPE
- **File:** `CallActivity.java` (`handleRemoteSignal`, `launchIncoming`, `onCreate`)
- **Issues:**
  - `activeInstance = this` is assigned before `this.callId` is initialized → `callActivity.callId.equals(str)` can throw `NullPointerException`.
  - Incoming calls call `context.startActivity()` directly from `MeshRouter` (application context), which is blocked on Android 10+ when app is in background (missing high-priority notification + `fullScreenIntent` + `USE_FULL_SCREEN_INTENT`).
  - `onRequestPermissionsResult()` is not overridden — accepting a call before granting mic/cam permission causes `CallEngine.start()` to fail silently.
- **Fix:** Null-safe `callId` check, assign `callId` before `activeInstance = this`, add `onRequestPermissionsResult()` retry, and keep incoming call notification support.

### [C5] `CallEngine` & `WalkieTalkieEngine` — Audio/Video Crash & Resource Bugs
- **Files:** `CallEngine.java`, `WalkieTalkieEngine.java`
- **Issues:**
  - No `AudioRecord.getState() == STATE_INITIALIZED` check before `startRecording()`.
  - `CallEngine.stop()` releases `recorder`/`track`/`videoSocket` without checking thread access (can throw `IllegalStateException`/native crash while threads call `read()`/`write()`/`send()`).
  - `CallEngine.onPreviewFrame()` spawns a **new `Thread` per frame** (~13 threads/sec) instead of using a single background executor.
  - `CallEngine.startCamera()` hardcodes `setDisplayOrientation(90)` and `rot` flags, causing rotated video on devices with non-default sensor orientation.
  - `CallEngine` plays audio from **any sender IP** on UDP `45680` instead of checking `packet.getAddress().equals(this.remoteAddr)`.
  - `WalkieTalkieEngine` lacks AEC/NoiseSuppressor and audio focus/mode handling.

### [C6] `UiUtils.saveToDownloads()` & `ShareEngine.openDownloadOutputStream()` Fail on Android 7–9
- **Files:** `AndroidManifest.xml`, `UiUtils.java`, `ShareEngine.java`
- **Issue:** On API 24–28 (`< 29`), writing to public `Downloads/DoomChat` requires `WRITE_EXTERNAL_STORAGE`, which is not declared in `AndroidManifest.xml`.
- **Fix:** Declare `<uses-permission android:name="android.permission.WRITE_EXTERNAL_STORAGE" android:maxSdkVersion="28" />` (and sanitize filenames against `..` and control characters).

### [C7] `UiUtils.compressImage()` & `ChatActivity.reloadMessages()` — OOM & Main-Thread Freeze
- **Files:** `UiUtils.java`, `ChatActivity.java`
- **Issues:**
  - `UiUtils.compressImage()` decodes full 12–48 MP images into heap without `inJustDecodeBounds` / `inSampleSize`.
  - `ChatActivity.reloadMessages()` decodes every photo bitmap on the **UI thread** whenever any message/reaction/update arrives.
  - `ChatActivity.onActivityResult()` reads up to 15 MB and runs level-9 GZIP compression directly on the **UI thread** (and GZIPs twice — once in `ChatActivity`, again in `MeshRouter`).
- **Fix:** Add `inSampleSize` downsampling in `UiUtils.compressImage()`, cache/downsample chat thumbnails, and move file processing off UI thread.

### [C8] `ChatActivity.onPause()` Leaks `MediaRecorder` / `AlertDialog`
- **File:** `ChatActivity.java`
- **Issue:** Leaving the chat while recording leaves the microphone locked and can leak `recorderDialog`.
- **Fix:** Cancel/stop recording and dismiss `recorderDialog` in `onPause()`/`onDestroy()`.

---

## 2. BLE & LAN Mesh Bugs

### [M1] `BleMeshTransport` — Concurrent Write Race & Unbounded Thread Spawning
- **File:** `BleMeshTransport.java`
- **Issue:** Every call to `sendChunkedToPeripheral` / `sendChunkedToCentral` spawns a new `Thread` and sleeps 22 ms between chunks without waiting for GATT callbacks (`onCharacteristicWrite` / `onNotificationSent`) or serializing writes. Android's BLE stack drops overlapping writes.
- **Fix:** Use a single serialized send queue/executor per transport and null-check `gattServer` / `rxNotifyChar`.

### [M2] `BleMeshTransport` — `reassembly` Memory Leak & Unsubscribe Bug
- **File:** `BleMeshTransport.java`
- **Issues:**
  - Incomplete frames in `this.reassembly` never expire (permanent leak on any dropped BLE chunk).
  - `onDescriptorWriteRequest()` adds devices to `subscribedCentrals` even when they write `DISABLE_NOTIFICATION_VALUE`!
  - If `requestMtu(247)` fails or never fires `onMtuChanged()`, `discoverServices()` is never called.
  - No `onScanFailed()` callback logged/handled.
  - `stop()` does not clear `peerMtu`, `peerRssi`, `reassembly`, `connectCooldown`.

### [M3] `LanMeshTransport` — Simultaneous Connect Flapping & Unbounded Line Read
- **File:** `LanMeshTransport.java`
- **Issues:**
  - Both peers discover each other via UDP broadcast and initiate TCP connections simultaneously; `registerSocket()` closes the existing socket on each side → connection flapping.
  - `BufferedReader.readLine()` has no max line length cap → malformed payload can cause OOM.
  - `peerSockets` keyed by IP while `nodeIdToIp` maps nodeId → IP (breaks cleanly only when 1 node per IP; NAT/bridge setups collide).
  - `runUdpBeaconLoop()` uses fixed 4 s interval even in Battery Saver mode.

### [M4] `MeshRouter` — `sendReadReceiptsIfDm()` Sends Receipts for Oldest 30 Messages
- **File:** `ChatActivity.java`, `MeshDatabase.java`
- **Issue:** `getMessages(convId, 30)` sorts `ORDER BY ts ASC LIMIT 30` (oldest 30 messages), NOT newest 30, and re-sends receipts on every `onResume()`.

---

## 3. Security & Privacy Findings

### [S1] Plaintext Media, Location, Contacts, Polls & Events in DMs and Locked Channels
- **File:** `MeshRouter.java` (`sendFileOrImage`, `sendStructuredMessage`, `sendLocationPin`)
- **Issue:** Unlike `sendTextMessage()`, files, photos, voice notes, **exact GPS coordinates**, contacts, polls, and events are sent **unencrypted in plaintext** even inside private DMs and passphrase-locked channels.

### [S2] Plaintext Private Key & Channel Passphrases at Rest
- **Files:** `PrefsManager.java`, `MeshDatabase.java`
- **Issues:**
  - EC private key (`priv_key`) stored plaintext in `SharedPreferences` (`meshchat_prefs`) instead of Android Keystore.
  - Channel passphrases stored plaintext in SQLite `channels.passphrase`.

### [S3] Weak KDF / Static Salt Hashing & No PIN Rate Limit
- **Files:** `CryptoManager.java`, `PrefsManager.java`, `ChatLockHelper.java`
- **Issues:**
  - `hashPin()` uses single-round SHA-256 with static salt `"offgrid_pin_v1:"` (fallback on exception is `str.hashCode()`!).
  - `deriveChannelKey()` uses single-round SHA-256 (no PBKDF2/Argon2).
  - `ChatLockHelper.showPinPrompt()` has no brute-force retry limit/cooldown.
  - `AUTH_REQ` sends static `SHA-256("offgrid_net_v1:" + nodeId + ":" + passcode)` over the mesh (TTL 4), allowing replay attacks by any observer.

### [S4] Unauthenticated `HELLO` / Public Key Overwrite (Silent MITM) & Plaintext DM Fallback
- **File:** `MeshRouter.java` (`updatePeerFromPacket`, `sendTextMessage`)
- **Issues:**
  - `updatePeerFromPacket()` blindly overwrites an existing peer's `publicKey` and `fingerprint` on any incoming `HELLO` with zero warning/pinning.
  - `sendTextMessage()` falls back to sending **plaintext DM** and broadcasting it when `peer.publicKey` is missing or encryption fails.
  - Calls (`CallEngine` UDP 45680/45681), Walkie-Talkie (UDP 45682), and `ShareEngine` (TCP 45685) are all **unencrypted**, despite `CallActivity` displaying a `🔒` lock badge.
  - Packets have no sender digital signature (any peer can spoof `originId`, `ACK`, `READ`, `AUTH_OK`, or `SOS`).

### [S5] `ShareEngine` Validation Gaps
- **File:** `ShareEngine.java`
- **Issues:**
  - No `setSoTimeout()` on incoming/outgoing sockets (stalled peer holds thread indefinitely).
  - No negative `fileSize` check (`jLongValue < 0` silently skips).
  - Filename sanitization doesn't guard against empty name, `".."`, or excessive length.

---

## 4. UI / UX & Performance Findings

### [U1] Full View Hierarchy Rebuild on Every Peer Beacon
- **Files:** `MainActivity.java`, `ShareActivity.java`
- **Issue:** `onPeersChanged()` and `onMessageReceived()` call `renderTab()` / `refreshContent()`, removing all views and destroying `ScrollView` scroll position, `RadarView` animation, and **Hold-to-Talk button mid-press**!

### [U2] `RadarView` Allocates `SweepGradient` Every Frame (30 FPS)
- **File:** `RadarView.java`
- **Issue:** Creates a new `SweepGradient` every 33 ms in `onDraw()`. Caching it by width/height/theme eliminates GC stutter.

### [U3] `NotificationHelper` Stale Channels & ID Collisions
- **File:** `NotificationHelper.java`
- **Issue:** `recreateMessageChannelWithTone()` never deletes old `mesh_messages_ch_v{N-1}` channels. SOS notification ID `System.currentTimeMillis() % 1000 + 9000` can collide.

### [U4] Incomplete Hindi Localization & Missing `REQ_PTT_AUDIO` Handling
- **Files:** `MainActivity.java`, `UiUtils.java`
- **Issue:** Several section headers/buttons remain English in Hindi mode; `onRequestPermissionsResult()` ignores `REQ_PTT_AUDIO`.

### [U5] `MainActivity.showChannelPasswordDialog()` Pre-fills Plaintext Passphrase
- **File:** `MainActivity.java`
- **Issue:** Displays existing channel passphrase in visible plain text EditText.

### [U6] `MeshService` 1-Hour WakeLock Never Renewed
- **File:** `MeshService.java`
- **Issue:** `wakeLock.acquire(3600000L)` expires after 1 hour with no renewal in `beaconRunnable`.
