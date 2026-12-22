package local.prism;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothClass;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothProfile;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;

import java.util.LinkedHashMap;
import java.util.Map;

/** Bluetooth: on/off, paired devices (connect/disconnect/forget), search and pair new ones. */
public class BtAct extends Screen {
    static final int HID_HOST = 4;   // BluetoothProfile.HID_HOST, hidden constant
    private BluetoothAdapter ba;
    private final Map<Integer, BluetoothProfile> proxies = new LinkedHashMap<>();
    private final Map<String, BluetoothDevice> found = new LinkedHashMap<>();

    @Override String title() { return "Bluetooth"; }

    private final BroadcastReceiver rx = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            if (BluetoothDevice.ACTION_FOUND.equals(i.getAction())) {
                BluetoothDevice d = i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
                if (d != null) found.put(d.getAddress(), d);
            }
            h.removeCallbacks(refresh); h.postDelayed(refresh, 300);
        }
    };
    private final Runnable refresh = this::rebuild;

    @Override protected void onCreate(android.os.Bundle b) {
        ba = BluetoothAdapter.getDefaultAdapter();
        super.onCreate(b);
        if (ba == null) return;
        BluetoothProfile.ServiceListener l = new BluetoothProfile.ServiceListener() {
            @Override public void onServiceConnected(int p, BluetoothProfile proxy) { proxies.put(p, proxy); }
            @Override public void onServiceDisconnected(int p) { proxies.remove(p); }
        };
        for (int p : new int[]{BluetoothProfile.A2DP, BluetoothProfile.HEADSET, HID_HOST}) ba.getProfileProxy(this, l, p);
    }

    @Override protected void onResume() {
        super.onResume();
        IntentFilter f = new IntentFilter();
        for (String a : new String[]{BluetoothDevice.ACTION_FOUND, BluetoothDevice.ACTION_BOND_STATE_CHANGED,
                BluetoothDevice.ACTION_ACL_CONNECTED, BluetoothDevice.ACTION_ACL_DISCONNECTED, BluetoothDevice.ACTION_NAME_CHANGED,
                BluetoothAdapter.ACTION_STATE_CHANGED, BluetoothAdapter.ACTION_DISCOVERY_STARTED, BluetoothAdapter.ACTION_DISCOVERY_FINISHED})
            f.addAction(a);
        registerReceiver(rx, f);
        rebuild();
    }

    @Override protected void onPause() {
        super.onPause();
        unregisterReceiver(rx);
        if (ba != null) ba.cancelDiscovery();
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        for (Map.Entry<Integer, BluetoothProfile> e : proxies.entrySet()) ba.closeProfileProxy(e.getKey(), e.getValue());
    }

    @Override void build() {
        if (ba == null) { note("This projector has no Bluetooth adapter."); return; }
        boolean on = ba.isEnabled();
        add(Ui.toggle(this, "Bluetooth", on, v -> { if (v) ba.enable(); else ba.disable(); }).icon(Ui.I_BLUETOOTH));
        if (!on) return;

        section("Paired devices");
        for (BluetoothDevice d : ba.getBondedDevices()) {
            boolean connected = Boolean.TRUE.equals(Sys.tryCall(d, "isConnected"));
            add(new Ui.Row(this, name(d)).icon(icon(d)).iconColor(connected ? Ui.PRIMARY : Ui.ON_SURFACE_VARIANT).sub(kind(d) + (connected ? "  ·  connected" : "")).onClick(() -> pairedMenu(d, connected)));
        }
        if (ba.getBondedDevices().isEmpty()) note("No paired devices.");

        section("Available devices");
        boolean searching = ba.isDiscovering();
        add(new Ui.Row(this, searching ? "Searching…" : "Search for devices").icon(Ui.I_BT_SEARCH)
                .sub("Put the device in pairing mode first").onClick(() -> { found.clear(); ba.startDiscovery(); }));
        for (BluetoothDevice d : found.values()) {
            if (d.getBondState() == BluetoothDevice.BOND_BONDED) continue;
            String state = d.getBondState() == BluetoothDevice.BOND_BONDING ? "  ·  pairing…" : "";
            add(new Ui.Row(this, name(d)).icon(icon(d)).trailing(Ui.I_ADD).sub(kind(d) + state).onClick(() -> {
                ba.cancelDiscovery();
                d.createBond();
                toast("Pairing with " + name(d) + "…");
            }));
        }
    }

    private static String name(BluetoothDevice d) {
        String n = d.getAlias();
        if (n == null || n.isEmpty()) n = d.getName();
        return n == null || n.isEmpty() ? d.getAddress() : n;
    }

    private static int icon(BluetoothDevice d) {
        BluetoothClass c = d.getBluetoothClass();
        int major = c == null ? 0 : c.getMajorDeviceClass();
        if (major == BluetoothClass.Device.Major.AUDIO_VIDEO) return c.getDeviceClass() == BluetoothClass.Device.AUDIO_VIDEO_LOUDSPEAKER ? Ui.I_SPEAKER : Ui.I_HEADPHONES;
        if (major == BluetoothClass.Device.Major.PERIPHERAL) return (c.getDeviceClass() & 0x3C) == 0x08 ? Ui.I_GAMEPAD : Ui.I_REMOTE;
        return Ui.I_DEVICES;
    }

    private static String kind(BluetoothDevice d) {
        BluetoothClass c = d.getBluetoothClass();
        if (c == null) return "Device";
        switch (c.getMajorDeviceClass()) {
            case BluetoothClass.Device.Major.AUDIO_VIDEO: return "Audio";
            case BluetoothClass.Device.Major.PERIPHERAL: return "Remote / input";
            case BluetoothClass.Device.Major.PHONE: return "Phone";
            case BluetoothClass.Device.Major.COMPUTER: return "Computer";
            default: return "Device";
        }
    }

    private void pairedMenu(BluetoothDevice d, boolean connected) {
        Ui.dialog(this).setTitle(name(d)).setItems(new String[]{connected ? "Disconnect" : "Connect", "Forget device"}, (dlg, w) -> {
            if (w == 0) {
                // connect()/disconnect() on the profile proxies are system APIs; try every profile the device may use.
                for (BluetoothProfile p : proxies.values()) Sys.tryCall(p, connected ? "disconnect" : "connect", d);
                toast(connected ? "Disconnecting…" : "Connecting…");
            } else {
                Sys.tryCall(d, "removeBond");
                toast("Forgot " + name(d));
            }
            h.postDelayed(refresh, 800);
        }).show();
    }
}
