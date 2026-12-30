package com.jarvis.meshchat.model;

/* JADX INFO: loaded from: classes.dex */
public class Channel {
    public long createdAt;
    public String description;
    public String name;
    public String passphrase;
    public int unreadCount;

    public Channel(String str, String str2, String str3) {
        this.name = str;
        this.description = str2 == null ? "" : str2;
        this.passphrase = str3 == null ? "" : str3;
        this.createdAt = System.currentTimeMillis();
        this.unreadCount = 0;
    }

    public boolean isLocked() {
        return (this.passphrase == null || this.passphrase.isEmpty()) ? false : true;
    }

    public String getConversationId() {
        return "ch:" + this.name;
    }
}
