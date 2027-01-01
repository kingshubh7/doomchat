# DoomChat Privacy Policy

**Effective Date:** January 1, 2027  
**App Name:** DoomChat (`com.jarvis.meshchat`)  
**Developer Repository:** https://github.com/kingshubh7/doomchat

## 1. Zero Central Server & No Data Collection
DoomChat does **not** operate any central server, cloud database, analytics service, or advertising SDK. The developer does **not** collect, sell, track, or store your messages, contacts, location, voice recordings, photos, files, or device identifiers.

## 2. Data Stored Locally on Your Device
All data created by DoomChat stays **locally inside your phone's private app storage** (`allowBackup="false"`):
- Messages, media files, channels, discovered peers, blocked peers, local safety reports, and SHA-256 hashes of any one-time/expiring invite tokens you generate (`invite_tokens`).
- Your randomly generated Node ID and P-256 EC keypair (private key sealed with Android Keystore).
- Chat Lock PIN (salted PBKDF2-HMAC-SHA256) and channel passphrases (Keystore-sealed).

## 3. Permissions We Request & Why
- **Bluetooth / Nearby Devices (`BLUETOOTH_*`):** Peer-to-peer offline mesh discovery and messaging. (`neverForLocation` flag is set on `BLUETOOTH_SCAN`.)
- **Location (`ACCESS_FINE_LOCATION` / `ACCESS_COARSE_LOCATION`):** BLE discovery compatibility on older Android versions, optional GPS pins you send in chat, and optional live GPS location sharing during an active Emergency SOS (up to 15 minutes, sent only to your chosen Trusted SOS Circle & active SOS message).
- **Notifications (`POST_NOTIFICATIONS`):** Message alerts, SOS alerts, and quiet foreground service status.
- **Microphone (`RECORD_AUDIO`):** Only when recording voice notes, using Walkie-Talkie (PTT), or placing LAN voice/video calls.
- **Camera (`CAMERA`):** Only when capturing a photo or placing a LAN video call.
- **Biometric (`USE_BIOMETRIC`):** Optional fingerprint unlock for hidden Locked Chats.
- **Contacts Picker (No `READ_CONTACTS` Permission):** DoomChat does **not** declare or request `READ_CONTACTS`, `SEND_SMS`, or `CALL_PHONE`. When you tap **Invite from Contacts** or add a **Trusted SOS Number**, Android's system picker grants one-time access only to the single contact you select locally. Helpline buttons (`112`/`1091`) open your phone dialer and SOS SMS opens pre-filled Messages — nothing is ever uploaded or dialed silently.
- **Internet & Local Network (`INTERNET`, `ACCESS_WIFI_STATE`, `CHANGE_WIFI_MULTICAST_STATE`):** Same-Wi-Fi/Hotspot LAN mesh, LAN calls/file sharing, and optional user-configured local SOCKS5/Tor P2P proxy (`127.0.0.1:9050`).

## 4. Encryption Disclosure
- **Encrypted (E2EE + ECDSA):** Private DMs (text, media, GPS pins, structured cards) and passphrase-locked channels use AES-256-GCM. Optional Tor P2P traffic is wrapped in Tor's 3-hop onion transport on top of DoomChat E2EE.
- **Local LAN Only (Not Yet Encrypted):** Direct LAN voice/video calls (`UDP 45680/45681`), Walkie-Talkie (`UDP 45682`), and LAN fast file share (`TCP 45685`) operate only on your local Wi-Fi/hotspot and are currently unencrypted.

## 5. User Controls & Data Deletion
- **Block & Report:** You can block any peer from the DM 3-dot menu or Peers tab, manage/unblock them in Settings → Blocked Peers, and save/share local safety reports for any peer or message.
- **Delete Your Data:** Clear individual chats anytime, or use **Settings → Panic Wipe All Data & Reset ID** to permanently erase all local chats, peers, keys, reports, and settings. Uninstalling the app also deletes all app-private data.

## 6. Children's Privacy & Contact
DoomChat is not intended for children under 13. For privacy questions or abuse reports, open an issue at:  
https://github.com/kingshubh7/doomchat/issues
