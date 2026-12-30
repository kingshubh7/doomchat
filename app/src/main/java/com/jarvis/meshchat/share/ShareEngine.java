package com.jarvis.meshchat.share;

import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.util.Log;
import com.jarvis.meshchat.MeshApp;
import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * High-speed Hotspot LAN ShareEngine hardened with:
 * - Socket read timeouts (30s) so stalled peers cannot hang threads
 * - File count & non-negative file size validation
 * - Safe filename sanitization (blocks path traversal / empty / overly long names)
 * - AtomicBoolean guard preventing concurrent transfer state corruption
 */
public class ShareEngine {
    private static final int BUF_SIZE = 65536;
    private static final int MAGIC = 1330074440;
    private static final int MAX_FILES = 200;
    private static final int SOCKET_TIMEOUT_MS = 30_000;
    public static final int SHARE_PORT = 45685;
    private static final String TAG = "ShareEngine";

    private final Context ctx;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final CopyOnWriteArraySet<ShareListener> listeners = new CopyOnWriteArraySet<>();
    private final AtomicBoolean transferring = new AtomicBoolean(false);

    private volatile Socket activeSocket;
    private ServerSocket serverSocket;
    private volatile boolean listening = false;
    private volatile boolean cancelled = false;

    public interface ShareListener {
        void onComplete(boolean outgoing, int fileCount, long totalBytes);
        void onError(String message);
        void onIncomingRequest(IncomingRequest request);
        void onProgress(boolean outgoing, String fileName, int fileIdx, int totalFiles,
                        long sentBytes, long totalBytes, double mbPerSec);
    }

    public static class FileItem {
        public final String name;
        public final long size;
        public final Uri uri;

        public FileItem(Uri uri, String name, long size) {
            this.uri = uri;
            this.name = name;
            this.size = Math.max(0L, size);
        }
    }

    public static class IncomingRequest {
        final DataInputStream dis;
        final DataOutputStream dos;
        final Socket socket;
        public final List<String> fileNames;
        public final List<Long> fileSizes;
        public final String senderIp;
        public final String senderName;
        public final long totalBytes;
        volatile boolean responded = false;

        IncomingRequest(String senderName, String senderIp, List<String> names,
                        List<Long> sizes, long totalBytes, Socket socket,
                        DataInputStream dis, DataOutputStream dos) {
            this.senderName = senderName;
            this.senderIp = senderIp;
            this.fileNames = names;
            this.fileSizes = sizes;
            this.totalBytes = totalBytes;
            this.socket = socket;
            this.dis = dis;
            this.dos = dos;
        }
    }

    public ShareEngine(Context context) {
        this.ctx = context.getApplicationContext();
    }

    public void addListener(ShareListener l) {
        this.listeners.add(l);
    }

    public void removeListener(ShareListener l) {
        this.listeners.remove(l);
    }

    public boolean isListening() {
        return this.listening;
    }

    public void cancelActive() {
        this.cancelled = true;
        Socket s = this.activeSocket;
        if (s != null) {
            try {
                s.close();
            } catch (Exception ignored) {
            }
        }
    }

    public static String sanitizeFileName(String raw) {
        if (raw == null) {
            return "file_" + System.currentTimeMillis();
        }
        String clean = raw.replaceAll("[/\\\\:*?\"<>|\\p{Cntrl}]", "_").trim();
        while (clean.contains("..")) {
            clean = clean.replace("..", "_");
        }
        if (clean.length() > 180) {
            clean = clean.substring(clean.length() - 180);
        }
        if (clean.isEmpty() || ".".equals(clean)) {
            return "file_" + System.currentTimeMillis();
        }
        return clean;
    }

    public static String getLocalIpAddress() {
        try {
            Enumeration<NetworkInterface> ifaces = NetworkInterface.getNetworkInterfaces();
            String privateFallback = null;
            String otherFallback = null;
            while (ifaces != null && ifaces.hasMoreElements()) {
                NetworkInterface nif = ifaces.nextElement();
                if (nif.isLoopback() || !nif.isUp()) {
                    continue;
                }
                String name = nif.getName() == null ? "" : nif.getName().toLowerCase();
                boolean preferred = name.startsWith("wlan") || name.startsWith("ap")
                        || name.startsWith("swlan") || name.startsWith("eth");
                Enumeration<InetAddress> addrs = nif.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    InetAddress addr = addrs.nextElement();
                    if (!(addr instanceof Inet4Address) || addr.isLoopbackAddress()) {
                        continue;
                    }
                    String ip = addr.getHostAddress();
                    if (ip == null || ip.startsWith("192.0.0.")) {
                        continue;
                    }
                    if (preferred) {
                        return ip;
                    }
                    if (ip.startsWith("192.168.") || ip.startsWith("172.") || ip.startsWith("10.")) {
                        privateFallback = ip;
                    } else if (otherFallback == null) {
                        otherFallback = ip;
                    }
                }
            }
            if (privateFallback != null) {
                return privateFallback;
            }
            return otherFallback != null ? otherFallback : "No Hotspot/Wi-Fi";
        } catch (Exception e) {
            return "—";
        }
    }

    public void startServer() {
        if (this.listening) {
            return;
        }
        this.listening = true;
        new Thread(() -> {
            try {
                this.serverSocket = new ServerSocket();
                this.serverSocket.setReuseAddress(true);
                this.serverSocket.bind(new InetSocketAddress(SHARE_PORT));
                while (this.listening) {
                    Socket client = this.serverSocket.accept();
                    new Thread(() -> handleIncomingSocket(client), "ShareClient").start();
                }
            } catch (Exception e) {
                if (this.listening) {
                    Log.w(TAG, "Share server stopped: " + e.getMessage());
                }
                this.listening = false;
            }
        }, "ShareServer").start();
    }

    public void stopServer() {
        this.listening = false;
        if (this.serverSocket != null) {
            try {
                this.serverSocket.close();
            } catch (Exception ignored) {
            }
        }
    }

    private void handleIncomingSocket(Socket socket) {
        try {
            socket.setSoTimeout(SOCKET_TIMEOUT_MS);
            socket.setReceiveBufferSize(131072);
            DataInputStream dis = new DataInputStream(new BufferedInputStream(socket.getInputStream(), BUF_SIZE));
            DataOutputStream dos = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream(), 1024));
            if (dis.readInt() != MAGIC) {
                socket.close();
                return;
            }
            String senderName = dis.readUTF();
            int count = dis.readInt();
            if (count <= 0 || count > MAX_FILES) {
                socket.close();
                return;
            }
            List<String> names = new ArrayList<>(count);
            List<Long> sizes = new ArrayList<>(count);
            long totalBytes = 0L;
            for (int i = 0; i < count; i++) {
                String name = sanitizeFileName(dis.readUTF());
                long size = dis.readLong();
                if (size < 0L) {
                    socket.close();
                    return;
                }
                names.add(name);
                sizes.add(size);
                totalBytes += size;
            }
            String ip = socket.getInetAddress() != null ? socket.getInetAddress().getHostAddress() : "";
            IncomingRequest req = new IncomingRequest(senderName, ip, names, sizes, totalBytes, socket, dis, dos);
            mainHandler.post(() -> {
                if (listeners.isEmpty()) {
                    rejectIncoming(req);
                    return;
                }
                for (ShareListener l : listeners) {
                    l.onIncomingRequest(req);
                }
            });
        } catch (Exception e) {
            try {
                socket.close();
            } catch (Exception ignored) {
            }
        }
    }

    public void rejectIncoming(IncomingRequest req) {
        if (req.responded) {
            return;
        }
        req.responded = true;
        new Thread(() -> {
            try {
                req.dos.writeByte(0);
                req.dos.flush();
            } catch (Exception ignored) {
            }
            try {
                req.socket.close();
            } catch (Exception ignored) {
            }
        }).start();
    }

    public void acceptIncoming(IncomingRequest req) {
        if (req.responded) {
            return;
        }
        if (!transferring.compareAndSet(false, true)) {
            rejectIncoming(req);
            notifyError("Another transfer is already in progress");
            return;
        }
        req.responded = true;
        this.cancelled = false;
        this.activeSocket = req.socket;
        new Thread(() -> runAccept(req), "ShareRecv").start();
    }

    private void runAccept(IncomingRequest req) {
        try {
            req.dos.writeByte(1);
            req.dos.flush();
            byte[] buf = new byte[BUF_SIZE];
            long startNs = System.nanoTime();
            long doneBytes = 0L;
            long lastNotifyMs = 0L;
            for (int i = 0; i < req.fileNames.size(); i++) {
                String name = req.fileNames.get(i);
                long remaining = req.fileSizes.get(i);
                try (OutputStream out = openDownloadOutputStream(name)) {
                    while (remaining > 0L) {
                        if (this.cancelled) {
                            break;
                        }
                        int read = req.dis.read(buf, 0, (int) Math.min(BUF_SIZE, remaining));
                        if (read < 0) {
                            throw new IllegalStateException("Connection dropped");
                        }
                        out.write(buf, 0, read);
                        remaining -= read;
                        doneBytes += read;
                        long now = System.currentTimeMillis();
                        if (now - lastNotifyMs >= 120L || remaining == 0L) {
                            double sec = Math.max(0.05d, (System.nanoTime() - startNs) / 1.0E9d);
                            double speed = (doneBytes / 1_048_576.0d) / sec;
                            notifyProgress(false, name, i + 1, req.fileNames.size(), doneBytes, req.totalBytes, speed);
                            lastNotifyMs = now;
                        }
                    }
                }
                if (this.cancelled) {
                    notifyError("Transfer cancelled");
                    return;
                }
            }
            notifyComplete(false, req.fileNames.size(), doneBytes);
        } catch (Exception e) {
            notifyError(this.cancelled ? "Transfer cancelled" : "Receive error: " + e.getMessage());
        } finally {
            this.activeSocket = null;
            this.transferring.set(false);
            try {
                req.socket.close();
            } catch (Exception ignored) {
            }
        }
    }

    public void sendFiles(String targetIp, List<FileItem> items) {
        if (items == null || items.isEmpty()) {
            return;
        }
        if (!transferring.compareAndSet(false, true)) {
            notifyError("Another transfer is already in progress");
            return;
        }
        this.cancelled = false;
        new Thread(() -> runSend(targetIp, items), "ShareSend").start();
    }

    private void runSend(String targetIp, List<FileItem> items) {
        Socket socket = null;
        try {
            socket = new Socket();
            socket.setSoTimeout(SOCKET_TIMEOUT_MS);
            socket.setSendBufferSize(131072);
            socket.connect(new InetSocketAddress(targetIp, SHARE_PORT), 6_000);
            this.activeSocket = socket;

            DataOutputStream dos = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream(), BUF_SIZE));
            DataInputStream dis = new DataInputStream(new BufferedInputStream(socket.getInputStream(), 1024));

            long totalBytes = 0L;
            for (FileItem item : items) {
                totalBytes += Math.max(0L, item.size);
            }
            dos.writeInt(MAGIC);
            dos.writeUTF(MeshApp.get().prefs.getNickname());
            dos.writeInt(items.size());
            for (FileItem item : items) {
                dos.writeUTF(sanitizeFileName(item.name));
                dos.writeLong(Math.max(0L, item.size));
            }
            dos.flush();

            if (dis.readByte() != 1) {
                notifyError("Receiver declined the transfer");
                return;
            }

            byte[] buf = new byte[BUF_SIZE];
            long startNs = System.nanoTime();
            long doneBytes = 0L;
            long lastNotifyMs = 0L;
            for (int i = 0; i < items.size(); i++) {
                FileItem item = items.get(i);
                long fileDone = 0L;
                try (InputStream in = this.ctx.getContentResolver().openInputStream(item.uri)) {
                    if (in == null) {
                        throw new IllegalStateException("Cannot read " + item.name);
                    }
                    int read;
                    while ((read = in.read(buf)) != -1 && !this.cancelled) {
                        dos.write(buf, 0, read);
                        fileDone += read;
                        doneBytes += read;
                        long now = System.currentTimeMillis();
                        if (now - lastNotifyMs >= 120L || fileDone >= item.size) {
                            double sec = Math.max(0.05d, (System.nanoTime() - startNs) / 1.0E9d);
                            double speed = (doneBytes / 1_048_576.0d) / sec;
                            notifyProgress(true, item.name, i + 1, items.size(), doneBytes, totalBytes, speed);
                            lastNotifyMs = now;
                        }
                    }
                }
                dos.flush();
                if (this.cancelled) {
                    notifyError("Transfer cancelled");
                    return;
                }
            }
            notifyComplete(true, items.size(), doneBytes);
        } catch (Exception e) {
            notifyError(this.cancelled ? "Transfer cancelled" : "Send failed: " + e.getMessage());
        } finally {
            this.activeSocket = null;
            this.transferring.set(false);
            if (socket != null) {
                try {
                    socket.close();
                } catch (Exception ignored) {
                }
            }
        }
    }

    private OutputStream openDownloadOutputStream(String fileName) throws Exception {
        String safe = sanitizeFileName(fileName);
        if (Build.VERSION.SDK_INT >= 29) {
            ContentValues cv = new ContentValues();
            cv.put("_display_name", safe);
            cv.put("relative_path", Environment.DIRECTORY_DOWNLOADS + "/DoomChat");
            Uri uri = this.ctx.getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
            if (uri == null) {
                throw new IllegalStateException("Cannot create file in Downloads/DoomChat");
            }
            OutputStream out = this.ctx.getContentResolver().openOutputStream(uri);
            if (out == null) {
                throw new IllegalStateException("OutputStream unavailable");
            }
            return out;
        }
        File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "DoomChat");
        if (!dir.exists()) {
            dir.mkdirs();
        }
        File outFile = new File(dir, safe);
        if (outFile.exists()) {
            outFile = new File(dir, System.currentTimeMillis() + "_" + safe);
        }
        return new FileOutputStream(outFile);
    }

    private void notifyProgress(boolean outgoing, String name, int idx, int total,
                                long done, long totalBytes, double mbps) {
        mainHandler.post(() -> {
            for (ShareListener l : listeners) {
                l.onProgress(outgoing, name, idx, total, done, totalBytes, mbps);
            }
        });
    }

    private void notifyComplete(boolean outgoing, int count, long totalBytes) {
        mainHandler.post(() -> {
            for (ShareListener l : listeners) {
                l.onComplete(outgoing, count, totalBytes);
            }
        });
    }

    private void notifyError(String msg) {
        mainHandler.post(() -> {
            for (ShareListener l : listeners) {
                l.onError(msg);
            }
        });
    }
}
