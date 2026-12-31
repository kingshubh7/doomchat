package com.jarvis.meshchat.mesh;

import android.content.Context;
import android.net.wifi.WifiManager;
import android.util.Log;
import com.jarvis.meshchat.MeshApp;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * LAN/Hotspot Mesh Transport hardened with:
 * - Symmetric connect tie-breaker (prevents dual-socket flapping)
 * - Bounded line reader (1 MB cap, prevents OOM from malformed streams)
 * - Deduplicated UDP broadcast targets & Battery Saver beacon interval
 * - Socket read timeouts for dead-peer cleanup
 */
public class LanMeshTransport {
    private static final String TAG = "LanMesh";
    private static final int TCP_PORT = 45679;
    private static final int UDP_PORT = 45678;
    private static final int MAX_LINE_CHARS = 1_048_576;
    private static final int SOCKET_TIMEOUT_MS = 60_000;

    private final Context ctx;
    private final MeshRouter router;
    private final ExecutorService executor = Executors.newCachedThreadPool();
    private final ConcurrentHashMap<String, Socket> peerSockets = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, String> nodeIdToIp = new ConcurrentHashMap<>();

    private WifiManager.MulticastLock multicastLock;
    private ServerSocket serverSocket;
    private DatagramSocket udpSocket;
    private volatile boolean running = false;

    public LanMeshTransport(Context context, MeshRouter router) {
        this.ctx = context.getApplicationContext();
        this.router = router;
    }

    public int getConnectedCount() {
        return this.peerSockets.size();
    }

    public void mapNodeIp(String nodeId, String ip) {
        if (nodeId != null && !nodeId.isEmpty() && ip != null && !ip.isEmpty()) {
            this.nodeIdToIp.put(nodeId, ip);
        }
    }

    public String getIpForNode(String nodeId) {
        return nodeId == null ? null : this.nodeIdToIp.get(nodeId);
    }

    public boolean sendDirectPacket(String ip, String json) {
        if (!this.running || ip == null || json == null) {
            return false;
        }
        Socket socket = this.peerSockets.get(ip);
        if (socket == null || socket.isClosed()) {
            return false;
        }
        String line = json + "\n";
        this.executor.execute(() -> writeLine(socket, ip, line));
        return true;
    }

    private void writeLine(Socket socket, String ip, String line) {
        try {
            synchronized (socket) {
                BufferedWriter bw = new BufferedWriter(
                        new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8));
                bw.write(line);
                bw.flush();
            }
        } catch (Exception e) {
            this.peerSockets.remove(ip, socket);
            try {
                socket.close();
            } catch (Exception ignored) {
            }
        }
    }

    public void start() {
        if (this.running) {
            return;
        }
        this.running = true;
        try {
            WifiManager wm = (WifiManager) this.ctx.getApplicationContext()
                    .getSystemService(Context.WIFI_SERVICE);
            if (wm != null) {
                this.multicastLock = wm.createMulticastLock("meshchat_lan_lock");
                this.multicastLock.setReferenceCounted(false);
                this.multicastLock.acquire();
            }
        } catch (Exception ignored) {
        }
        this.executor.execute(this::runTcpServer);
        this.executor.execute(this::runUdpListener);
        this.executor.execute(this::runUdpBeaconLoop);
    }

    public void stop() {
        this.running = false;
        try {
            if (this.udpSocket != null) {
                this.udpSocket.close();
            }
        } catch (Exception ignored) {
        }
        try {
            if (this.serverSocket != null) {
                this.serverSocket.close();
            }
        } catch (Exception ignored) {
        }
        for (Socket s : this.peerSockets.values()) {
            try {
                s.close();
            } catch (Exception ignored) {
            }
        }
        this.peerSockets.clear();
        try {
            if (this.multicastLock != null && this.multicastLock.isHeld()) {
                this.multicastLock.release();
            }
        } catch (Exception ignored) {
        }
    }

    private void runTcpServer() {
        try {
            this.serverSocket = new ServerSocket();
            this.serverSocket.setReuseAddress(true);
            this.serverSocket.bind(new InetSocketAddress(TCP_PORT));
            while (this.running) {
                Socket s = this.serverSocket.accept();
                s.setSoTimeout(SOCKET_TIMEOUT_MS);
                registerSocket(s.getInetAddress().getHostAddress(), s);
            }
        } catch (Exception e) {
            if (this.running) {
                Log.w(TAG, "TCP server stopped: " + e.getMessage());
            }
        }
    }

    private void runUdpListener() {
        try {
            this.udpSocket = new DatagramSocket(null);
            this.udpSocket.setReuseAddress(true);
            this.udpSocket.setBroadcast(true);
            this.udpSocket.bind(new InetSocketAddress(UDP_PORT));
            byte[] buf = new byte[512];
            while (this.running) {
                DatagramPacket pkt = new DatagramPacket(buf, buf.length);
                this.udpSocket.receive(pkt);
                String msg = new String(pkt.getData(), 0, pkt.getLength(), StandardCharsets.UTF_8);
                String senderIp = pkt.getAddress().getHostAddress();
                String myId = MeshApp.get().prefs.getNodeId();
                if (!msg.startsWith("MESHCHAT:")) {
                    continue;
                }
                String[] parts = msg.split(":");
                if (parts.length < 2) {
                    continue;
                }
                String peerId = parts[1];
                if (peerId.equals(myId)) {
                    continue;
                }
                this.nodeIdToIp.put(peerId, senderIp);
                Socket existing = this.peerSockets.get(senderIp);
                if (existing != null && !existing.isClosed()) {
                    continue;
                }
                // Tie-breaker: only lexicographically smaller nodeId initiates outbound TCP
                if (myId.compareTo(peerId) < 0) {
                    this.executor.execute(() -> connectToPeer(senderIp));
                }
            }
        } catch (Exception e) {
            if (this.running) {
                Log.w(TAG, "UDP listener stopped: " + e.getMessage());
            }
        }
    }

    private void runUdpBeaconLoop() {
        while (this.running) {
            try {
                MeshApp app = MeshApp.get();
                byte[] beacon = ("MESHCHAT:" + app.prefs.getNodeId() + ":" + TCP_PORT)
                        .getBytes(StandardCharsets.UTF_8);
                DatagramSocket sock = this.udpSocket;
                if (sock != null && !sock.isClosed()) {
                    Set<InetAddress> targets = new HashSet<>();
                    targets.add(InetAddress.getByName("255.255.255.255"));
                    Enumeration<NetworkInterface> ifaces = NetworkInterface.getNetworkInterfaces();
                    while (ifaces != null && ifaces.hasMoreElements()) {
                        NetworkInterface nif = ifaces.nextElement();
                        if (!nif.isLoopback() && nif.isUp()) {
                            for (InterfaceAddress ia : nif.getInterfaceAddresses()) {
                                InetAddress bcast = ia.getBroadcast();
                                if (bcast != null) {
                                    targets.add(bcast);
                                }
                            }
                        }
                    }
                    for (InetAddress target : targets) {
                        try {
                            sock.send(new DatagramPacket(beacon, beacon.length, target, UDP_PORT));
                        } catch (Exception ignored) {
                        }
                    }
                }
            } catch (Exception ignored) {
            }
            try {
                boolean saver = MeshApp.get() != null && MeshApp.get().prefs.isBatterySaver();
                int waitSec = saver ? 1800 : 900; // 30 min saver / 15 min normal
                for (int i = 0; i < waitSec && this.running; i++) {
                    Thread.sleep(1_000L);
                }
            } catch (InterruptedException e) {
                return;
            }
        }
    }

    private void connectToPeer(String ip) {
        Socket existing = this.peerSockets.get(ip);
        if (existing != null && !existing.isClosed()) {
            return;
        }
        try {
            Socket s = new Socket();
            s.connect(new InetSocketAddress(ip, TCP_PORT), 2_500);
            s.setSoTimeout(SOCKET_TIMEOUT_MS);
            registerSocket(ip, s);
        } catch (Exception ignored) {
        }
    }

    private void registerSocket(String ip, Socket socket) {
        Socket prev = this.peerSockets.put(ip, socket);
        if (prev != null && prev != socket) {
            try {
                prev.close();
            } catch (Exception ignored) {
            }
        }
        this.router.onTransportPeerConnected();
        this.executor.execute(() -> readLoop(socket, ip));
    }

    private static String readBoundedLine(BufferedReader br) throws IOException {
        StringBuilder sb = new StringBuilder(256);
        int ch;
        while ((ch = br.read()) != -1) {
            if (ch == '\n') {
                return sb.toString();
            }
            if (ch != '\r') {
                if (sb.length() >= MAX_LINE_CHARS) {
                    throw new IOException("Packet line exceeds maximum allowed size");
                }
                sb.append((char) ch);
            }
        }
        return sb.length() == 0 ? null : sb.toString();
    }

    private void readLoop(Socket socket, String ip) {
        try (BufferedReader br = new BufferedReader(
                new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while (this.running && (line = readBoundedLine(br)) != null) {
                if (!line.isEmpty()) {
                    this.router.handleIncomingJson(line, "LAN", ip, 0);
                }
            }
        } catch (Exception ignored) {
        } finally {
            this.peerSockets.remove(ip, socket);
            try {
                socket.close();
            } catch (Exception ignored) {
            }
            this.router.notifyStatusChanged();
        }
    }

    public void broadcastPacket(String json, String excludeIp) {
        if (!this.running || json == null) {
            return;
        }
        String line = json + "\n";
        for (Map.Entry<String, Socket> entry : this.peerSockets.entrySet()) {
            String ip = entry.getKey();
            if (excludeIp == null || !excludeIp.equals(ip)) {
                Socket s = entry.getValue();
                this.executor.execute(() -> writeLine(s, ip, line));
            }
        }
    }
}
