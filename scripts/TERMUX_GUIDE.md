# DoomChat — Termux Zero-Server Tor P2P Setup Guide

इस किट की मदद से आप और आपके दोस्त बिना किसी सेंट्रल सर्वर के, इंटरनेट पर हज़ारों किलोमीटर दूर तक **DoomChat** में एंड-टू-एंड एन्क्रिप्टेड चैट कर सकते हैं। सारा डेटा सिर्फ़ आपके फ़ोन में रहता है।

> **English Quick Summary:** This kit runs a local-only Tor SOCKS5 proxy (`127.0.0.1:9050`) and v3 Onion Service forwarded to DoomChat (`127.0.0.1:45690`). Zero central server, zero data stored outside your phone.

---

## 1. ज़रूरी पैकेज इंस्टॉल करें (एक बार)
Termux में ये कमांड चलाएँ:

```bash
pkg update && pkg upgrade -y
pkg install tor unzip -y
```

*(वैकल्पिक — स्क्रीन बंद रहने पर Termux को जागा रखने के लिए: `pkg install termux-api -y`)*

---

## 2. फ़ोन के `Download` फ़ोल्डर से अनज़िप करें

1. **`DoomChat-Termux-Tor-Kit.zip`** फ़ाइल को अपने फ़ोन के **`Download`** फ़ोल्डर में सेव करें।
2. Termux में यह कमांड चलाएँ (StreamX जैसा ही सेटअप):

```bash
termux-setup-storage
unzip -o /sdcard/Download/DoomChat-Termux-Tor-Kit.zip -d ~/
cd ~/doomchat-tor
chmod +x doomchat-tor.sh
```

*(वैकल्पिक पाथ — अगर आप `~/storage/downloads` इस्तेमाल करना चाहें, तो वह भी यही फ़ोल्डर है:)*
```bash
unzip -o ~/storage/downloads/DoomChat-Termux-Tor-Kit.zip -d ~/
```

*(नोट: अगर आपने zip को पहले ही फ़ोन के `Download` फ़ोल्डर के अंदर अनज़िप कर दिया है, तो सीधे चलाएँ: `bash /sdcard/Download/doomchat-tor/doomchat-tor.sh` — और Android पर `Download` फ़ोल्डर में बड़ा `D` और बिना `s` के होता है: `/sdcard/Download/`।)*

---

## 3. लोकल Tor नोड शुरू करें

```bash
bash doomchat-tor.sh
```

कुछ सेकंड इंतज़ार करें। स्क्रीन पर कुछ ऐसा पता दिखेगा:

```text
=========================================================
  YOUR DOOMCHAT .ONION ADDRESS:
  xxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxx.onion:45690
  Paste this into DoomChat -> Settings -> Hybrid / Tor P2P
=========================================================
```

*(Android बैटरी सेटिंग में Termux के लिए **Unrestricted / No battery optimization** सेट रखें, ताकि बैकग्राउंड में Tor बंद न हो।)*

### बैकग्राउंड में चलाने के लिए (वैकल्पिक)
```bash
nohup bash ~/doomchat-tor/doomchat-tor.sh > ~/doomchat-tor/tor.log 2>&1 &
cat ~/.doomchat_tor/hs/hostname
```

बंद करने के लिए:
```bash
pkill tor
```

---

## 4. DoomChat ऐप में सेटअप करें (एक बार, `v2.17.0+`)

1. DoomChat खोलें → **Settings** → **`Online P2P (Tor)`**
2. **Mode** को **`AUTO`** रखें:
   - इंटरनेट + Tor चालू रहते ही लाइव स्टेटस **`🟢 Online`** दिखेगा और मैसेज **Tor** से जाएँगे।
   - इंटरनेट या Tor बंद होते ही ऐप अपने-आप ऑफ़लाइन **BLE + Wi-Fi/LAN** मेश पर शिफ्ट हो जाएगी।
3. **`Set My .onion Address`** में Termux से मिला `.onion:45690` पता पेस्ट करके सेव करें।
4. **`Create Invite Link (1-Time / Expiring)`** दबाकर **One-Time (1h / 24h / 7d)**, **Reusable (24h)** या **Permanent** `doomchat://onion?...` लिंक बनाएँ और दोस्त को भेजें। *(रद्द करने के लिए **`Manage Active Invites`** देखें।)*
5. दोस्त के फ़ोन में **Settings → `Online P2P (Tor)` → `Add Online Peer (.onion Invite)`** (या होम स्क्रीन के **`+`** बटन से) वह लिंक पेस्ट करें।
6. संवेदनशील बात शुरू करने से पहले **Safety Fingerprint** ज़रूर मिलाएँ, और **`Check Tor & Ping Peers`** से टेस्ट करें।

---

## 5. क्या-क्या चलेगा और सीमाएँ
- **Tor पर चलेगा:** टेक्स्ट DM, ग्रुप चैनल, वॉइस नोट्स, फ़ोटो, फ़ाइलें, GPS पिन, पोल, इवेंट, कॉन्टैक्ट, रीड रिसीट, ब्लॉक और SOS (सभी E2EE + ECDSA साइन)।
- **सिर्फ़ LAN पर रहेगा:** लाइव UDP ऑडियो/वीडियो कॉल और वॉकी-टॉकी (Tor सिर्फ़ TCP सपोर्ट करता है और लेटेंसी देता है)।
- **बैकअप/प्राइवेसी:** `~/.doomchat_tor/hs/` की प्राइवेट की किसी के साथ शेयर न करें—इसी से आपका `.onion` पता बनता है।
