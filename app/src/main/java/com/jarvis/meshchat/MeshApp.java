package com.jarvis.meshchat;

import android.app.Application;
import com.jarvis.meshchat.crypto.CryptoManager;
import com.jarvis.meshchat.data.MeshDatabase;
import com.jarvis.meshchat.data.PrefsManager;
import com.jarvis.meshchat.mesh.MeshRouter;
import com.jarvis.meshchat.mesh.NotificationHelper;

/* JADX INFO: loaded from: classes.dex */
public class MeshApp extends Application {
    private static MeshApp instance;
    public volatile String activeConversationId = null;
    public CryptoManager crypto;
    public MeshDatabase db;
    public NotificationHelper notifications;
    public PrefsManager prefs;
    public MeshRouter router;

    @Override // android.app.Application
    public void onCreate() {
        super.onCreate();
        instance = this;
        this.prefs = new PrefsManager(this);
        this.db = new MeshDatabase(this);
        this.crypto = new CryptoManager(this.prefs.getPrivateKey(), this.prefs.getPublicKey());
        if (this.prefs.getPrivateKey().isEmpty()) {
            this.prefs.saveKeyPair(this.crypto.getPrivateKeyBase64(), this.crypto.getPublicKeyBase64());
        }
        this.notifications = new NotificationHelper(this);
        this.router = new MeshRouter(this);
    }

    public static MeshApp get() {
        return instance;
    }

    public void panicWipeIdentityAndData() {
        this.db.wipeAllData();
        this.prefs.clearChatLockData();
        this.prefs.regenerateNodeId();
        this.crypto.regenerateIdentity();
        this.prefs.saveKeyPair(this.crypto.getPrivateKeyBase64(), this.crypto.getPublicKeyBase64());
        this.router.clearMemoryCaches();
        this.router.sendHelloBeacon();
    }
}
