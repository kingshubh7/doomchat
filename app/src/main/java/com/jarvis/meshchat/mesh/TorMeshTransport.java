package com.jarvis.meshchat.mesh;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkInfo;
import android.os.Build;
import android.util.Log;
import com.jarvis.meshchat.MeshApp;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/**
 * Zero-server Hybrid P2P Internet Transport over Tor (.onion hidden service + SOCKS5):
 * - Runs completely without any central relay or data server.
 * - Listens ONLY on 127.0.0.1:<listenPort> (forwarded by Termux `tor` HiddenServicePort).
 * - Dials remote peers strictly as .onion domains via raw SOCKS5 (ATYP=0x03 remote DNS, zero DNS leak).
 * - Probes internet + local SOCKS5 proxy periodically for automatic online <-> offline mesh switching.
 */
public class TorMeshTransport {
    private static final String TAG = "TorMesh";
    public static final int DEFAULT_SOCKS_PORT = 9050;
    public static final int DEFAULT_LISTEN_PORT = 45690;
    private static final String LOOPBACK = "127.0.0.1";
    private static final int MAX_LINE_CHARS = 1_048_576;
    private static final int SOCKET_TIMEOUT_MS = 45_000;
    private static final int PROXY_PROBE_MS = 450;
    private static final int SOCKS_CONNECT_TIMEOUT_MS = 25_000;
    private static final Pattern ONION_PATTERN =
            Pattern.compile("^([a-z2-7]{16}|[a-z2-7]{56})\\.onion(:([0-9]{1,5}))?$");

    private final Context ctx;
    private final MeshRouter router;
    private final ExecutorService executor = Executors.newCachedThreadPool();
    private final ScheduledExecutorService probeScheduler = Executors.newSingleThreadScheduledExecutor();
    private final ConcurrentHashMap<String, Socket> outboundSockets = new ConcurrentHashMap<>();
    private final Set<Socket> inboundSockets = ConcurrentHashMap.newKeySet();

    private ServerSocket serverSocket;
    private volatile boolean running = false;
    private volatile boolean internetAvailable = false;
    private volatile boolean torProxyReady = false;
    private volatile boolean lastActiveState = false;
    private volatile int consecutiveMisses = 0;

    public TorMeshTransport(Context context, MeshRouter router) {
        this.ctx = context.getApplicationContext();
        this.router = router;
    }

    public static String normalizeOnionAddress(String raw) {
        if (raw == null) {
            return null;
        }
        String s = raw.trim().toLowerCase(Locale.US);
        if (s.startsWith("http://")) {
            s = s.substring(7);
        } else if (s.startsWith("https://")) {
            s = s.substring(8);
        }
        int slash = s.indexOf('/');
        if (slash >= 0) {
            s = s.substring(0, slash);
        }
        if (s.isEmpty() || !ONION_PATTERN.matcher(s).matches()) {
            return null;
        }
        int colon = s.indexOf(':');
        if (colon < 0) {
            return s + ":" + DEFAULT_LISTEN_PORT;
        }
        try {
            int port = Integer.parseInt(s.substring(colon + 1));
            if (port < 1 || port > 65535) {
                return null;
            }
            return s.substring(0, colon) + ":" + port;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    public static boolean isValidOnion(String raw) {
        return normalizeOnionAddress(raw) != null;
    }

    public boolean isRunning() {
        return this.running;
    }

    public boolean isInternetAvailable() {
        return this.internetAvailable;
    }

    public boolean isTorProxyReady() {
        return this.torProxyReady;
    }

    public boolean isTorActive() {
        return this.running && this.internetAvailable && this.torProxyReady;
    }

    public int getConnectedCount() {
        return this.outboundSockets.size() + this.inboundSockets.size();
    }

    public void start() {
        if (this.running) {
            return;
        }
        this.running = true;
        this.executor.execute(this::runAcceptLoop);
        this.probeScheduler.scheduleWithFixedDelay(this::probeStatus, 0L, 4L, TimeUnit.SECONDS);
    }

    public void stop() {
        this.running = false;
        this.lastActiveState = false;
        this.torProxyReady = false;
        this.consecutiveMisses = 0;
        try {
            if (this.serverSocket != null) {
                this.serverSocket.close();
            }
        } catch (Exception ignored) {
        }
        this.serverSocket = null;
        closeAllSockets();
    }

    public void triggerProbeNow() {
        if (this.running) {
            this.executor.execute(this::probeStatus);
        }
    }

    private void closeAllSockets() {
        for (Map.Entry<String, Socket> entry : this.outboundSockets.entrySet()) {
            closeQuietly(entry.getValue());
        }
        this.outboundSockets.clear();
        for (Socket s : this.inboundSockets) {
            closeQuietly(s);
        }
        this.inboundSockets.clear();
    }

    private void runAcceptLoop() {
        MeshApp app = MeshApp.get();
        int port = app != null ? app.prefs.getTorListenPort() : DEFAULT_LISTEN_PORT;
        try {
            ServerSocket ss = new ServerSocket();
            ss.setReuseAddress(true);
            ss.bind(new InetSocketAddress(InetAddress.getByName(LOOPBACK), port), 16);
            this.serverSocket = ss;
            Log.i(TAG, "Listening on " + LOOPBACK + ":" + port + " for Tor hidden service");
            while (this.running && !ss.isClosed()) {
                Socket client = ss.accept();
                client.setSoTimeout(SOCKET_TIMEOUT_MS);
                this.inboundSockets.add(client);
                this.executor.execute(() -> readLoop(client, "tor-in", true));
            }
        } catch (IOException e) {
            if (this.running) {
                Log.w(TAG, "Tor local listener stopped: " + e.getMessage());
            }
        }
    }

    private void probeStatus() {
        if (!this.running) {
            return;
        }
        boolean netOk = checkInternet();
        MeshApp app = MeshApp.get();
        int socksPort = app != null ? app.prefs.getTorSocksPort() : DEFAULT_SOCKS_PORT;
        boolean proxyOk = netOk && checkSocksPort(socksPort);

        this.internetAvailable = netOk;
        boolean rawActive = this.running && netOk && proxyOk;
        boolean prev = this.lastActiveState;

        if (rawActive) {
            this.consecutiveMisses = 0;
            this.torProxyReady = true;
            this.lastActiveState = true;
            if (!prev) {
                Log.i(TAG, "Tor P2P online mode active (SOCKS " + socksPort + ")");
                this.router.onTorBecameActive();
            }
            return;
        }

        if (prev && this.running && netOk && this.consecutiveMisses < 1) {
            // Debounce a single transient loopback probe timeout (prevents Online<->Offline flap)
            this.consecutiveMisses++;
            return;
        }

        this.consecutiveMisses = 0;
        this.torProxyReady = false;
        this.lastActiveState = false;
        if (prev) {
            Log.i(TAG, "Tor P2P unavailable — auto-falling back to offline BLE/LAN mesh");
            closeAllSockets();
            this.router.notifyStatusChanged();
        }
    }

    private boolean checkInternet() {
        try {
            ConnectivityManager cm = (ConnectivityManager) this.ctx.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) {
                return false;
            }
            if (Build.VERSION.SDK_INT >= 23) {
                Network nw = cm.getActiveNetwork();
                if (nw == null) {
                    return false;
                }
                NetworkCapabilities caps = cm.getNetworkCapabilities(nw);
                return caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
            }
            NetworkInfo info = cm.getActiveNetworkInfo();
            return info != null && info.isConnected();
        } catch (Exception e) {
            return false;
        }
    }

    private boolean checkSocksPort(int socksPort) {
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(LOOPBACK, socksPort), PROXY_PROBE_MS);
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    /** Sends one JSON packet asynchronously to a peer's .onion[:port] over local Tor SOCKS5. */
    public boolean sendToOnion(String rawOnion, String json, Runnable onFailure) {
        if (!isTorActive() || json == null) {
            return false;
        }
        String target = normalizeOnionAddress(rawOnion);
        if (target == null) {
            return false;
        }
        String line = json + "\n";
        this.executor.execute(() -> {
            if (!tryWriteToPeer(target, line) && onFailure != null) {
                onFailure.run();
            }
        });
        return true;
    }

    private boolean tryWriteToPeer(String target, String line) {
        Socket cached = this.outboundSockets.get(target);
        if (cached != null && !cached.isClosed()) {
            if (writeLine(cached, line)) {
                return true;
            }
            this.outboundSockets.remove(target, cached);
            closeQuietly(cached);
        }
        if (!isTorActive()) {
            return false;
        }
        Socket fresh = null;
        try {
            int colon = target.indexOf(':');
            String host = target.substring(0, colon);
            int port = Integer.parseInt(target.substring(colon + 1));
            MeshApp app = MeshApp.get();
            int socksPort = app != null ? app.prefs.getTorSocksPort() : DEFAULT_SOCKS_PORT;
            fresh = openSocks5Socket(host, port, socksPort);
            Socket prev = this.outboundSockets.put(target, fresh);
            if (prev != null && prev != fresh) {
                closeQuietly(prev);
            }
            final Socket readerSock = fresh;
            this.executor.execute(() -> readLoop(readerSock, target, false));
            if (writeLine(fresh, line)) {
                this.router.notifyStatusChanged();
                return true;
            }
            this.outboundSockets.remove(target, fresh);
            closeQuietly(fresh);
            return false;
        } catch (Exception e) {
            Log.w(TAG, "SOCKS5 send failed to " + target + ": " + e.getMessage());
            closeQuietly(fresh);
            return false;
        }
    }

    /** Raw SOCKS5 handshake sending ATYP=0x03 (domain name) so .onion resolves strictly inside Tor. */
    private Socket openSocks5Socket(String onionHost, int targetPort, int socksPort) throws IOException {
        Socket sock = new Socket();
        sock.connect(new InetSocketAddress(LOOPBACK, socksPort), 5_000);
        sock.setSoTimeout(SOCKS_CONNECT_TIMEOUT_MS);
        try {
            OutputStream out = sock.getOutputStream();
            DataInputStream in = new DataInputStream(sock.getInputStream());

            // 1. Greeting: SOCKS5, 1 auth method, NO_AUTH (0x00)
            out.write(new byte[]{0x05, 0x01, 0x00});
            out.flush();
            byte[] methodResp = new byte[2];
            in.readFully(methodResp);
            if (methodResp[0] != 0x05 || methodResp[1] != 0x00) {
                throw new IOException("SOCKS5 auth negotiation failed");
            }

            // 2. CONNECT command with domain name (0x03)
            byte[] hostBytes = onionHost.getBytes(StandardCharsets.US_ASCII);
            if (hostBytes.length == 0 || hostBytes.length > 255) {
                throw new IOException("Invalid .onion host length");
            }
            byte[] req = new byte[7 + hostBytes.length];
            req[0] = 0x05;
            req[1] = 0x01; // CONNECT
            req[2] = 0x00; // RSV
            req[3] = 0x03; // DOMAINNAME
            req[4] = (byte) hostBytes.length;
            System.arraycopy(hostBytes, 0, req, 5, hostBytes.length);
            req[5 + hostBytes.length] = (byte) ((targetPort >> 8) & 0xFF);
            req[6 + hostBytes.length] = (byte) (targetPort & 0xFF);
            out.write(req);
            out.flush();

            // 3. CONNECT reply
            byte[] rep = new byte[4];
            in.readFully(rep);
            if (rep[0] != 0x05 || rep[1] != 0x00) {
                throw new IOException("SOCKS5 connect rejected (rep=" + (rep[1] & 0xFF) + ")");
            }
            int atyp = rep[3] & 0xFF;
            if (atyp == 0x01) {
                in.skipBytes(6);
            } else if (atyp == 0x03) {
                int len = in.readUnsignedByte();
                in.skipBytes(len + 2);
            } else if (atyp == 0x04) {
                in.skipBytes(18);
            }
            sock.setSoTimeout(SOCKET_TIMEOUT_MS);
            return sock;
        } catch (IOException e) {
            closeQuietly(sock);
            throw e;
        }
    }

    private boolean writeLine(Socket socket, String line) {
        try {
            synchronized (socket) {
                BufferedWriter bw = new BufferedWriter(
                        new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8));
                bw.write(line);
                bw.flush();
            }
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private void readLoop(Socket socket, String label, boolean inbound) {
        try {
            BufferedReader br = new BufferedReader(
                    new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
            String line;
            while (this.running && !socket.isClosed() && (line = readBoundedLine(br)) != null) {
                if (!line.isEmpty()) {
                    this.router.handleIncomingJson(line, "TOR", label, 0);
                }
            }
        } catch (Exception ignored) {
        } finally {
            if (inbound) {
                this.inboundSockets.remove(socket);
            } else {
                this.outboundSockets.remove(label, socket);
            }
            closeQuietly(socket);
        }
    }

    private static String readBoundedLine(BufferedReader br) throws IOException {
        StringBuilder sb = new StringBuilder();
        int ch;
        while ((ch = br.read()) != -1) {
            if (ch == '\n') {
                return sb.toString();
            }
            if (ch != '\r') {
                sb.append((char) ch);
                if (sb.length() > MAX_LINE_CHARS) {
                    throw new IOException("Line exceeded max size");
                }
            }
        }
        return sb.length() > 0 ? sb.toString() : null;
    }

    private static void closeQuietly(Socket s) {
        if (s != null) {
            try {
                s.close();
            } catch (Exception ignored) {
            }
        }
    }
}
