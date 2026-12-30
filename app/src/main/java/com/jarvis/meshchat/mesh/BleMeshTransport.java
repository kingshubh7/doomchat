package com.jarvis.meshchat.mesh;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattDescriptor;
import android.bluetooth.BluetoothGattServer;
import android.bluetooth.BluetoothGattServerCallback;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothManager;
import android.bluetooth.le.AdvertiseCallback;
import android.bluetooth.le.AdvertiseData;
import android.bluetooth.le.AdvertiseSettings;
import android.bluetooth.le.BluetoothLeAdvertiser;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanFilter;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.Context;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelUuid;
import android.util.Log;
import com.jarvis.meshchat.MeshApp;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * BLE Mesh Transport hardened with:
 * - Single serialized send executor (eliminates GATT write races & thread storms)
 * - Timestamped reassembly buffers with automatic stale eviction & size cap
 * - Proper CCCD subscribe/unsubscribe handling
 * - Fallback discoverServices() if requestMtu() callback never arrives
 * - onScanFailed() logging
 * - Full state cleanup in stop()
 */
public class BleMeshTransport {
    private static final int DEFAULT_CHUNK_PAYLOAD = 160;
    private static final int MAX_REASSEMBLY_FRAMES = 32;
    private static final long REASSEMBLY_TTL_MS = 15_000L;
    private static final long MTU_DISCOVER_FALLBACK_MS = 1_200L;
    private static final String TAG = "BleMesh";

    public static final UUID SERVICE_UUID = UUID.fromString("7a4b0001-6f3c-4d2e-9b1a-8c5d2e1f0001");
    public static final UUID CHAR_TX_UUID = UUID.fromString("7a4b0002-6f3c-4d2e-9b1a-8c5d2e1f0001");
    public static final UUID CHAR_RX_UUID = UUID.fromString("7a4b0003-6f3c-4d2e-9b1a-8c5d2e1f0001");
    public static final UUID CCCD_UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");

    private final Context ctx;
    private final MeshRouter router;
    private final BluetoothManager btManager;
    private final BluetoothAdapter btAdapter;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService sendExecutor = Executors.newSingleThreadExecutor();

    private BluetoothLeAdvertiser advertiser;
    private BluetoothLeScanner scanner;
    private BluetoothGattServer gattServer;
    private BluetoothGattCharacteristic rxNotifyChar;

    private final Set<BluetoothDevice> subscribedCentrals = ConcurrentHashMap.newKeySet();
    private final ConcurrentHashMap<String, BluetoothGatt> clientGatts = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Boolean> servicesDiscovered = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Integer> peerMtu = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Integer> peerRssi = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, ReassemblyEntry> reassembly = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Long> connectCooldown = new ConcurrentHashMap<>();
    private final AtomicInteger frameSeq = new AtomicInteger(1);
    private volatile boolean running = false;

    private static final class ReassemblyEntry {
        final byte[][] parts;
        final int total;
        long updatedAt;

        ReassemblyEntry(int total) {
            this.parts = new byte[total][];
            this.total = total;
            this.updatedAt = System.currentTimeMillis();
        }
    }

    private final AdvertiseCallback advertiseCallback = new AdvertiseCallback() {
        @Override
        public void onStartSuccess(AdvertiseSettings settings) {
            Log.i(TAG, "BLE Advertising active");
        }

        @Override
        public void onStartFailure(int errorCode) {
            Log.w(TAG, "BLE Advertising error: " + errorCode);
        }
    };

    private final ScanCallback scanCallback = new ScanCallback() {
        @Override
        public void onScanResult(int callbackType, ScanResult result) {
            if (!running || result == null) {
                return;
            }
            BluetoothDevice device = result.getDevice();
            if (device == null) {
                return;
            }
            String addr = device.getAddress();
            peerRssi.put(addr, result.getRssi());
            if (clientGatts.containsKey(addr) || clientGatts.size() >= 6) {
                return;
            }
            long now = System.currentTimeMillis();
            Long last = connectCooldown.get(addr);
            if (last != null && now - last < 8_000L) {
                return;
            }
            connectCooldown.put(addr, now);
            try {
                BluetoothGatt gatt = device.connectGatt(ctx, false, gattClientCallback, BluetoothDevice.TRANSPORT_LE);
                if (gatt != null) {
                    clientGatts.put(addr, gatt);
                }
            } catch (SecurityException ignored) {
            }
        }

        @Override
        public void onScanFailed(int errorCode) {
            Log.w(TAG, "BLE scan failed with code: " + errorCode);
        }
    };

    private final BluetoothGattServerCallback gattServerCallback = new BluetoothGattServerCallback() {
        @Override
        public void onConnectionStateChange(BluetoothDevice device, int status, int newState) {
            if (newState == BluetoothGatt.STATE_DISCONNECTED) {
                subscribedCentrals.remove(device);
                router.notifyStatusChanged();
            } else if (newState == BluetoothGatt.STATE_CONNECTED) {
                router.notifyStatusChanged();
            }
        }

        @Override
        public void onDescriptorWriteRequest(BluetoothDevice device, int requestId,
                                             BluetoothGattDescriptor descriptor,
                                             boolean preparedWrite, boolean responseNeeded,
                                             int offset, byte[] value) {
            if (CCCD_UUID.equals(descriptor.getUuid())) {
                boolean enable = value != null && value.length > 0 && (value[0] & 0x01) != 0;
                if (enable) {
                    subscribedCentrals.add(device);
                    router.onTransportPeerConnected();
                } else {
                    subscribedCentrals.remove(device);
                    router.notifyStatusChanged();
                }
            }
            if (responseNeeded && gattServer != null) {
                try {
                    gattServer.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, 0, value);
                } catch (SecurityException ignored) {
                }
            }
        }

        @Override
        public void onCharacteristicWriteRequest(BluetoothDevice device, int requestId,
                                                 BluetoothGattCharacteristic characteristic,
                                                 boolean preparedWrite, boolean responseNeeded,
                                                 int offset, byte[] value) {
            if (CHAR_TX_UUID.equals(characteristic.getUuid()) && value != null) {
                handleIncomingChunk(device.getAddress(), value);
            }
            if (responseNeeded && gattServer != null) {
                try {
                    gattServer.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, 0, null);
                } catch (SecurityException ignored) {
                }
            }
        }

        @Override
        public void onMtuChanged(BluetoothDevice device, int mtu) {
            peerMtu.put(device.getAddress(), mtu);
        }
    };

    private final BluetoothGattCallback gattClientCallback = new BluetoothGattCallback() {
        @Override
        public void onConnectionStateChange(BluetoothGatt gatt, int status, int newState) {
            String addr = gatt.getDevice().getAddress();
            if (newState == BluetoothGatt.STATE_CONNECTED) {
                servicesDiscovered.put(addr, Boolean.FALSE);
                try {
                    gatt.requestMtu(247);
                } catch (SecurityException ignored) {
                }
                // Fallback if device never emits onMtuChanged
                handler.postDelayed(() -> {
                    if (running && Boolean.FALSE.equals(servicesDiscovered.get(addr))) {
                        BluetoothGatt live = clientGatts.get(addr);
                        if (live != null) {
                            try {
                                servicesDiscovered.put(addr, Boolean.TRUE);
                                live.discoverServices();
                            } catch (SecurityException ignored) {
                            }
                        }
                    }
                }, MTU_DISCOVER_FALLBACK_MS);
                router.notifyStatusChanged();
            } else if (newState == BluetoothGatt.STATE_DISCONNECTED) {
                clientGatts.remove(addr);
                servicesDiscovered.remove(addr);
                try {
                    gatt.close();
                } catch (Exception ignored) {
                }
                router.notifyStatusChanged();
            }
        }

        @Override
        public void onMtuChanged(BluetoothGatt gatt, int mtu, int status) {
            String addr = gatt.getDevice().getAddress();
            peerMtu.put(addr, mtu);
            if (!Boolean.TRUE.equals(servicesDiscovered.get(addr))) {
                servicesDiscovered.put(addr, Boolean.TRUE);
                try {
                    gatt.discoverServices();
                } catch (SecurityException ignored) {
                }
            }
        }

        @Override
        public void onServicesDiscovered(BluetoothGatt gatt, int status) {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                return;
            }
            BluetoothGattService svc = gatt.getService(SERVICE_UUID);
            if (svc == null) {
                return;
            }
            BluetoothGattCharacteristic rx = svc.getCharacteristic(CHAR_RX_UUID);
            if (rx == null) {
                return;
            }
            try {
                gatt.setCharacteristicNotification(rx, true);
                BluetoothGattDescriptor cccd = rx.getDescriptor(CCCD_UUID);
                if (cccd != null) {
                    if (Build.VERSION.SDK_INT >= 33) {
                        gatt.writeDescriptor(cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
                    } else {
                        cccd.setValue(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
                        gatt.writeDescriptor(cccd);
                    }
                }
                router.onTransportPeerConnected();
            } catch (SecurityException ignored) {
            }
        }

        @Override
        @Deprecated
        public void onCharacteristicChanged(BluetoothGatt gatt, BluetoothGattCharacteristic ch) {
            if (CHAR_RX_UUID.equals(ch.getUuid())) {
                byte[] val = ch.getValue();
                if (val != null) {
                    handleIncomingChunk(gatt.getDevice().getAddress(), val);
                }
            }
        }

        @Override
        public void onCharacteristicChanged(BluetoothGatt gatt, BluetoothGattCharacteristic ch, byte[] value) {
            if (CHAR_RX_UUID.equals(ch.getUuid()) && value != null) {
                handleIncomingChunk(gatt.getDevice().getAddress(), value);
            }
        }
    };

    public BleMeshTransport(Context context, MeshRouter router) {
        this.ctx = context.getApplicationContext();
        this.router = router;
        this.btManager = (BluetoothManager) this.ctx.getSystemService(Context.BLUETOOTH_SERVICE);
        this.btAdapter = this.btManager != null ? this.btManager.getAdapter() : null;
    }

    public int getConnectedCount() {
        return this.subscribedCentrals.size() + this.clientGatts.size();
    }

    public boolean isAvailable() {
        return this.btAdapter != null && this.btAdapter.isEnabled();
    }

    public void start() {
        if (this.running) {
            return;
        }
        if (!isAvailable()) {
            Log.w(TAG, "Bluetooth disabled or unavailable");
            return;
        }
        this.running = true;
        try {
            startGattServer();
            startAdvertising();
            startScanning();
        } catch (SecurityException e) {
            Log.e(TAG, "Missing BLE permission", e);
            this.running = false;
        } catch (Exception e) {
            Log.e(TAG, "BLE start failed", e);
            this.running = false;
        }
    }

    public void stop() {
        this.running = false;
        this.handler.removeCallbacksAndMessages(null);
        try {
            if (this.scanner != null) {
                this.scanner.stopScan(this.scanCallback);
            }
        } catch (Exception ignored) {
        }
        try {
            if (this.advertiser != null) {
                this.advertiser.stopAdvertising(this.advertiseCallback);
            }
        } catch (Exception ignored) {
        }
        try {
            for (BluetoothGatt gatt : this.clientGatts.values()) {
                gatt.disconnect();
                gatt.close();
            }
        } catch (Exception ignored) {
        }
        this.clientGatts.clear();
        this.servicesDiscovered.clear();
        this.subscribedCentrals.clear();
        this.peerMtu.clear();
        this.peerRssi.clear();
        this.reassembly.clear();
        this.connectCooldown.clear();
        try {
            if (this.gattServer != null) {
                this.gattServer.close();
                this.gattServer = null;
            }
        } catch (Exception ignored) {
        }
    }

    private void startGattServer() throws SecurityException {
        this.gattServer = this.btManager.openGattServer(this.ctx, this.gattServerCallback);
        if (this.gattServer == null) {
            return;
        }
        BluetoothGattService svc = new BluetoothGattService(SERVICE_UUID, BluetoothGattService.SERVICE_TYPE_PRIMARY);
        BluetoothGattCharacteristic tx = new BluetoothGattCharacteristic(
                CHAR_TX_UUID,
                BluetoothGattCharacteristic.PROPERTY_WRITE | BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE,
                BluetoothGattCharacteristic.PERMISSION_WRITE);
        this.rxNotifyChar = new BluetoothGattCharacteristic(
                CHAR_RX_UUID,
                BluetoothGattCharacteristic.PROPERTY_NOTIFY | BluetoothGattCharacteristic.PROPERTY_READ,
                BluetoothGattCharacteristic.PERMISSION_READ);
        this.rxNotifyChar.addDescriptor(new BluetoothGattDescriptor(
                CCCD_UUID,
                BluetoothGattDescriptor.PERMISSION_READ | BluetoothGattDescriptor.PERMISSION_WRITE));
        svc.addCharacteristic(tx);
        svc.addCharacteristic(this.rxNotifyChar);
        this.gattServer.addService(svc);
    }

    private void startAdvertising() throws SecurityException {
        this.advertiser = this.btAdapter.getBluetoothLeAdvertiser();
        if (this.advertiser == null) {
            return;
        }
        boolean saver = MeshApp.get() != null && MeshApp.get().prefs.isBatterySaver();
        AdvertiseSettings settings = new AdvertiseSettings.Builder()
                .setAdvertiseMode(saver ? AdvertiseSettings.ADVERTISE_MODE_BALANCED
                        : AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
                .setTxPowerLevel(saver ? AdvertiseSettings.ADVERTISE_TX_POWER_MEDIUM
                        : AdvertiseSettings.ADVERTISE_TX_POWER_HIGH)
                .setConnectable(true)
                .build();
        AdvertiseData data = new AdvertiseData.Builder()
                .setIncludeDeviceName(false)
                .addServiceUuid(new ParcelUuid(SERVICE_UUID))
                .build();
        this.advertiser.startAdvertising(settings, data, this.advertiseCallback);
    }

    private void startScanning() throws SecurityException {
        this.scanner = this.btAdapter.getBluetoothLeScanner();
        if (this.scanner == null) {
            return;
        }
        boolean saver = MeshApp.get() != null && MeshApp.get().prefs.isBatterySaver();
        ScanFilter filter = new ScanFilter.Builder()
                .setServiceUuid(new ParcelUuid(SERVICE_UUID))
                .build();
        ScanSettings settings = new ScanSettings.Builder()
                .setScanMode(saver ? ScanSettings.SCAN_MODE_BALANCED : ScanSettings.SCAN_MODE_LOW_LATENCY)
                .build();
        this.scanner.startScan(Collections.singletonList(filter), settings, this.scanCallback);
    }

    private void evictStaleReassembly(long now) {
        reassembly.entrySet().removeIf(e -> now - e.getValue().updatedAt > REASSEMBLY_TTL_MS);
        if (reassembly.size() > MAX_REASSEMBLY_FRAMES) {
            reassembly.clear();
        }
    }

    private void handleIncomingChunk(String addr, byte[] data) {
        if (data.length < 6) {
            return;
        }
        ByteBuffer buf = ByteBuffer.wrap(data);
        int seq = buf.getShort() & 0xFFFF;
        int idx = buf.getShort() & 0xFFFF;
        int total = buf.getShort() & 0xFFFF;
        if (total == 0 || total > 4096 || idx >= total) {
            return;
        }
        byte[] payload = Arrays.copyOfRange(data, 6, data.length);
        int rssi = peerRssi.getOrDefault(addr, 0);
        if (total == 1) {
            router.handleIncomingJson(new String(payload, StandardCharsets.UTF_8), "BLE", addr, rssi);
            return;
        }
        long now = System.currentTimeMillis();
        evictStaleReassembly(now);
        String key = addr + ":" + seq;
        ReassemblyEntry entry = reassembly.computeIfAbsent(key, k -> new ReassemblyEntry(total));
        if (entry.total != total) {
            entry = new ReassemblyEntry(total);
            reassembly.put(key, entry);
        }
        entry.parts[idx] = payload;
        entry.updatedAt = now;

        int got = 0;
        int size = 0;
        for (byte[] p : entry.parts) {
            if (p != null) {
                got++;
                size += p.length;
            }
        }
        if (got == entry.total) {
            reassembly.remove(key);
            byte[] full = new byte[size];
            int pos = 0;
            for (byte[] p : entry.parts) {
                System.arraycopy(p, 0, full, pos, p.length);
                pos += p.length;
            }
            router.handleIncomingJson(new String(full, StandardCharsets.UTF_8), "BLE", addr, rssi);
        }
    }

    public void broadcastPacket(String json, String excludeAddr) {
        if (!this.running || json == null) {
            return;
        }
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        int seq = this.frameSeq.getAndIncrement() & 0xFFFF;

        BluetoothGattServer server = this.gattServer;
        BluetoothGattCharacteristic notifyChar = this.rxNotifyChar;
        if (server != null && notifyChar != null) {
            for (BluetoothDevice central : this.subscribedCentrals) {
                String addr = central.getAddress();
                if (excludeAddr == null || !excludeAddr.equals(addr)) {
                    byte[][] frames = sliceFrames(seq, bytes, computeChunkSize(addr));
                    sendExecutor.execute(() -> sendFramesToCentral(central, frames));
                }
            }
        }
        for (Map.Entry<String, BluetoothGatt> entry : this.clientGatts.entrySet()) {
            String addr = entry.getKey();
            if (excludeAddr == null || !excludeAddr.equals(addr)) {
                BluetoothGatt gatt = entry.getValue();
                BluetoothGattService svc = gatt.getService(SERVICE_UUID);
                if (svc != null) {
                    BluetoothGattCharacteristic tx = svc.getCharacteristic(CHAR_TX_UUID);
                    if (tx != null) {
                        byte[][] frames = sliceFrames(seq, bytes, computeChunkSize(addr));
                        sendExecutor.execute(() -> sendFramesToPeripheral(gatt, tx, frames));
                    }
                }
            }
        }
    }

    private int computeChunkSize(String addr) {
        Integer mtu = this.peerMtu.get(addr);
        if (mtu != null && mtu > 29) {
            return Math.min(DEFAULT_CHUNK_PAYLOAD, mtu - 10);
        }
        return 14;
    }

    private byte[][] sliceFrames(int seq, byte[] raw, int chunkSize) {
        int count = Math.max(1, (int) Math.ceil((double) raw.length / (double) chunkSize));
        if (count > 4096) {
            return new byte[0][];
        }
        byte[][] out = new byte[count][];
        for (int i = 0; i < count; i++) {
            int start = i * chunkSize;
            int len = Math.min(chunkSize, raw.length - start);
            byte[] frame = new byte[len + 6];
            frame[0] = (byte) ((seq >> 8) & 0xFF);
            frame[1] = (byte) (seq & 0xFF);
            frame[2] = (byte) ((i >> 8) & 0xFF);
            frame[3] = (byte) (i & 0xFF);
            frame[4] = (byte) ((count >> 8) & 0xFF);
            frame[5] = (byte) (count & 0xFF);
            System.arraycopy(raw, start, frame, 6, len);
            out[i] = frame;
        }
        return out;
    }

    private void sendFramesToCentral(BluetoothDevice device, byte[][] frames) {
        for (byte[] frame : frames) {
            BluetoothGattServer server = this.gattServer;
            BluetoothGattCharacteristic notifyChar = this.rxNotifyChar;
            if (!this.running || server == null || notifyChar == null) {
                return;
            }
            try {
                if (Build.VERSION.SDK_INT >= 33) {
                    server.notifyCharacteristicChanged(device, notifyChar, false, frame);
                } else {
                    notifyChar.setValue(frame);
                    server.notifyCharacteristicChanged(device, notifyChar, false);
                }
                Thread.sleep(24L);
            } catch (Exception e) {
                return;
            }
        }
    }

    private void sendFramesToPeripheral(BluetoothGatt gatt, BluetoothGattCharacteristic tx, byte[][] frames) {
        for (byte[] frame : frames) {
            if (!this.running) {
                return;
            }
            try {
                if (Build.VERSION.SDK_INT >= 33) {
                    gatt.writeCharacteristic(tx, frame, BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE);
                } else {
                    tx.setWriteType(BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE);
                    tx.setValue(frame);
                    gatt.writeCharacteristic(tx);
                }
                Thread.sleep(24L);
            } catch (Exception e) {
                return;
            }
        }
    }
}
