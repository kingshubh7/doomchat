package com.jarvis.meshchat.model;

/* JADX INFO: loaded from: classes.dex */
public class ChatMessage {
    public static final String KIND_CONTACT = "CONTACT";
    public static final String KIND_EVENT = "EVENT";
    public static final String KIND_FILE = "FILE";
    public static final String KIND_IMAGE = "IMAGE";
    public static final String KIND_LOCATION = "LOC";
    public static final String KIND_POLL = "POLL";
    public static final String KIND_SOS = "SOS";
    public static final String KIND_TEXT = "TEXT";
    public static final String KIND_VOICE = "VOICE";
    public static final int STATUS_DELIVERED = 2;
    public static final int STATUS_PENDING = 0;
    public static final int STATUS_READ = 3;
    public static final int STATUS_SENT = 1;
    public String conversationId;
    public boolean encrypted;
    public int hopCount;
    public String id;
    public long mediaSize;
    public boolean outgoing;
    public String senderId;
    public String senderName;
    public String text;
    public String kind = KIND_TEXT;
    public long timestamp = System.currentTimeMillis();
    public int status = 1;
    public String mediaPath = "";
    public String mediaName = "";
    public String replyToText = "";
    public String reaction = "";
    public int durationSec = 0;
    public boolean pinned = false;
}
