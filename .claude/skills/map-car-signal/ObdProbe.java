import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattDescriptor;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanRecord;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.os.Looper;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * Sends read-only requests to a Bluetooth LE ELM327 (service fff0, like ObdSource) from an adb shell
 * and prints the answers. How to build and run it: SKILL.md.
 *
 *   ObdProbe check                                 tests the filter; no Bluetooth
 *   ObdProbe scan                                  who is around: address, signal, name, services
 *   ObdProbe <address> 0100 010C                    each request once
 *   ObdProbe <address> seconds=60 ATSH7E0 010C      over and over; prints an answer when it changes
 */
public class ObdProbe {

    /**
     * The only things that may be sent; the rest could change something in the car or the adapter, or
     * read who owns it. Don't widen it to get past a refusal. In order: live data (01), trouble codes
     * (03, 07, 0A), read by identifier (22, KWP 21), and adapter commands that only change how it asks and listens.
     */
    static final String ALLOWED = "01([0-9A-F]{2}){1,6}[0-9A-F]?|03|07|0A|21[0-9A-F]{2}|22([0-9A-F]{4}){1,3}[0-9A-F]?"
        + "|ATZ|ATI|ATE0|ATL0|ATS0|ATH[01]|ATCAF1|ATSP0|ATDPN?|ATRV|ATAT[0-2]|ATST[0-9A-F]{2}|ATAR|ATCRA([0-9A-F]{3}|[0-9A-F]{8})"
        + "|AT(FC)?SH7(?!E[89A-F])[0-9A-F]{2}|ATSH(DB33F1|DA[0-9A-F]{2}F1)|ATFCSH18DA[0-9A-F]{2}F1|ATFCSD30[0-9A-F]{4}|ATFCSM[01]";

    /** Where the VIN and serial numbers usually are. A maker may keep them elsewhere too. */
    static final String PRIVATE = "22([0-9A-F]{4}){0,2}F[18].*|21[89F].*";

    /** Adapter commands that answer something other than OK. */
    static final String INFO = "ATZ|ATI|ATDPN?|ATRV";

    static final int MAX_SECONDS = 900;

    /** Why the list can't be sent, or null if it can. */
    static String refusal(String... commands) {
        String module = null;
        List<String> all = Arrays.asList(commands);
        for (String c : commands) {
            if (!c.matches(ALLOWED) || c.matches(PRIVATE)) return "not a known read: " + c;
            if (c.startsWith("ATSH")) {
                module = c.substring(4);
                if (all.contains("ATCRA" + module)) return module + " is where a module answers from";
            }
            // Without a module it would go to all of them, airbags included.
            if (c.matches("2[12].*") && (module == null || module.equals("7DF") || module.equals("DB33F1"))) return "choose the module (ATSH) before " + c;
        }
        return null;
    }

    static void check() {
        for (String c : "0100 010C0D1 03 ATSH7E0 ATSHDA10F1 ATCRA7E8 ATFCSH771 ATFCSD300000 ATRV".split(" "))
            if (refusal(c) != null) throw new AssertionError("refuses " + c);
        if (refusal("ATSH771", "ATCRA779", "22BC05BC06", "22BC05BC064", "2101") != null) throw new AssertionError("refuses a module's data");
        String[] never = {"", "01", "04", "0902", "08", "1003", "1101", "14FFFFFF", "2701", "2EC10100", "2F000003", "3101FF00", "3E00",
            "22F190", "22F1901", "22C101F190", "22F802", "2181", "22C10", "ATCRA7XX", "ATMA", "ATCAF0", "ATSP6", "ATPP2CSV81",
            "ATSH7E8", "ATSH123", "ATFCSD320000", "010C\r04", "010C\n"};
        for (String c : never) if (refusal("ATSH7E0", c) == null) throw new AssertionError("allows " + c);
        if (refusal("22C101") == null || refusal("ATSH7DF", "22C101") == null) throw new AssertionError("asks every module");
        if (refusal("ATSH7D9", "ATCRA7D9") == null) throw new AssertionError("speaks as a module");
        System.out.println("filter ok");
    }

    static final LinkedBlockingQueue<String> events = new LinkedBlockingQueue<>();
    static final StringBuffer answer = new StringBuffer();
    static volatile boolean lost;

    static boolean await(String event, int ms) throws InterruptedException {
        long end = System.currentTimeMillis() + ms;
        for (String e; !lost && (e = events.poll(Math.max(0, end - System.currentTimeMillis()), TimeUnit.MILLISECONDS)) != null; )
            if (e.equals(event)) return true;
        return false;
    }

    /**
     * One command, up to its prompt: the adapter takes no other until then. Without one it gives up: another
     * command could interrupt the adapter and arrive cut, or get this one's answer.
     */
    @SuppressWarnings("deprecation")
    static String ask(BluetoothGatt gatt, BluetoothGattCharacteristic out, String command) throws InterruptedException {
        events.clear();
        answer.setLength(0);
        out.setValue((command + "\r").getBytes());
        if (!gatt.writeCharacteristic(out) || !await("prompt", 15000))
            throw new IllegalStateException((lost ? "link lost" : "the adapter went silent") + " at " + command + ", after: " + answer);
        return answer.toString().replaceAll("[\\r\\n>]+", "|");
    }

    /** An adapter command that must take effect: with the wrong module or format, the next request is another one. */
    static String set(BluetoothGatt gatt, BluetoothGattCharacteristic out, String command, String expected) throws InterruptedException {
        for (int i = 0; ; i++) {
            String a = ask(gatt, out, command);
            if (a.contains(expected)) return a;
            if (i == 1) throw new IllegalStateException(command + " answered " + a + " instead of " + expected);
        }
    }

    public static void main(String[] args) {
        int code = 1;
        try {
            run(args);
            code = 0;
        } catch (Throwable e) {
            System.out.println("ERROR " + e); // uncaught, it would only show in logcat
        }
        System.exit(code);
    }

    @SuppressWarnings("deprecation")
    static void run(String[] args) throws Exception {
        if (args.length == 1 && args[0].equals("check")) {
            check();
            return;
        }
        boolean scan = args.length == 1 && args[0].equals("scan");
        boolean loop = args.length > 1 && args[1].startsWith("seconds=");
        int first = loop ? 2 : 1;
        if (!scan && args.length <= first) throw new IllegalArgumentException("ObdProbe check | scan | <address> [seconds=N] <command>...");
        // All of them before connecting: nothing is sent if one is refused.
        String refusal = scan ? null : refusal(Arrays.copyOfRange(args, first, args.length));
        if (refusal != null) throw new IllegalArgumentException("refused, " + refusal);
        int seconds = loop ? Integer.parseInt(args[1].substring(8)) : 0;
        if (seconds > MAX_SECONDS) throw new IllegalArgumentException("at most " + MAX_SECONDS + " seconds: the battery isn't charging");

        try {
            // Recent Android sets Bluetooth up when an app starts; this isn't an app. Older ones don't have it.
            if (Looper.myLooper() == null) Looper.prepareMainLooper();
            Class.forName("android.app.ActivityThread").getMethod("initializeMainlineModules").invoke(null);
        } catch (NoSuchMethodException e) {
            // Nothing to set up.
        }
        BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
        if (adapter == null || !adapter.isEnabled()) throw new IllegalStateException("Bluetooth is off");
        if (scan) {
            scan(adapter);
            return;
        }
        BluetoothGatt gatt = adapter.getRemoteDevice(args[0]).connectGatt(null, false, new BluetoothGattCallback() {
            @Override public void onConnectionStateChange(BluetoothGatt g, int status, int state) {
                if (state == 2) events.add("connected");
                else if (state == 0) {
                    System.out.println("disconnected, status " + status);
                    lost = true;
                    events.add("lost");
                }
            }
            @Override public void onServicesDiscovered(BluetoothGatt g, int status) { events.add("services"); }
            @Override public void onDescriptorWrite(BluetoothGatt g, BluetoothGattDescriptor d, int status) { events.add("subscribed"); }
            @Override public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic c) {
                String text = new String(c.getValue());
                answer.append(text);
                if (text.indexOf('>') >= 0) events.add("prompt");
            }
        }, BluetoothDevice.TRANSPORT_LE);
        try {
            if (gatt == null || !await("connected", 15000)) throw new IllegalStateException("no connection");
            if (!gatt.discoverServices() || !await("services", 10000)) throw new IllegalStateException("no services");
            for (BluetoothGattService s : gatt.getServices()) System.out.println("service " + s.getUuid());
            BluetoothGattService serial = gatt.getService(uuid("fff0"));
            if (serial == null) throw new IllegalStateException("no fff0 service: not an adapter the launcher can use");
            BluetoothGattCharacteristic in = serial.getCharacteristic(uuid("fff1"));
            BluetoothGattCharacteristic out = serial.getCharacteristic(uuid("fff2"));
            gatt.setCharacteristicNotification(in, true);
            BluetoothGattDescriptor config = in.getDescriptor(uuid("2902"));
            config.setValue(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
            if (!gatt.writeDescriptor(config) || !await("subscribed", 5000)) throw new IllegalStateException("can't listen");

            System.out.println(set(gatt, out, "ATZ", "ELM327"));
            for (String c : new String[] {"ATE0", "ATL0", "ATS0", "ATH0", "ATCAF1", "ATSP0"}) set(gatt, out, c, "OK");
            System.out.println("0100 -> " + ask(gatt, out, "0100")); // it looks for the car's protocol
            Map<Integer, String> last = new HashMap<>();
            long start = System.currentTimeMillis();
            long end = start + seconds * 1000L;
            int rounds = 0;
            do {
                for (int i = first; i < args.length; i++) {
                    long asked = System.currentTimeMillis();
                    boolean sets = args[i].startsWith("AT") && !args[i].matches(INFO);
                    String a = sets ? set(gatt, out, args[i], "OK") : ask(gatt, out, args[i]);
                    long took = System.currentTimeMillis() - asked;
                    if (!args[i].startsWith("AT")) Thread.sleep(100); // leaves room on the car's network
                    if (loop && a.equals(last.put(i, a))) continue;
                    System.out.printf(Locale.ROOT, "%6.1f s  %s -> %s  (%d ms)%n", (asked - start) / 1000f, args[i], a, took);
                }
                rounds++;
            } while (loop && System.currentTimeMillis() < end);
            System.out.println(rounds + " rounds");
            ask(gatt, out, "ATZ"); // the next one to use the adapter finds it clean
        } finally {
            if (gatt != null) {
                gatt.disconnect();
                Thread.sleep(300);
                gatt.close();
            }
        }
    }

    static void scan(BluetoothAdapter adapter) throws InterruptedException {
        Map<String, String> seen = new ConcurrentHashMap<>();
        ScanCallback callback = new ScanCallback() {
            @Override public void onScanResult(int type, ScanResult r) {
                ScanRecord record = r.getScanRecord();
                if (record != null) seen.put(r.getDevice().getAddress(), r.getRssi() + " dBm  " + record.getDeviceName() + "  " + record.getServiceUuids());
            }
            @Override public void onScanFailed(int error) { System.out.println("scan failed: " + error); }
        };
        adapter.getBluetoothLeScanner().startScan(null, new ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), callback);
        Thread.sleep(10000);
        adapter.getBluetoothLeScanner().stopScan(callback);
        seen.forEach((address, what) -> System.out.println(address + "  " + what));
        System.out.println(seen.size() + " found");
    }

    static UUID uuid(String id) {
        return UUID.fromString("0000" + id + "-0000-1000-8000-00805f9b34fb");
    }
}
