package local.prism;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothClass;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothProfile;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;

/**
 * After boot, connects the bonded audio devices (the Echo) over A2DP. Android tries once at boot, but the Echo is often
 * not ready by then and the 30 s attempt times out, so retry every 15 s for 3 minutes until they are all connected.
 */
final class BtAuto {
    private static final Handler H = new Handler(Looper.getMainLooper());
    private static boolean running;

    static void start(Context any) {
        BluetoothAdapter ba = BluetoothAdapter.getDefaultAdapter();
        if (running || ba == null || !ba.isEnabled()) return;
        running = true;
        ba.getProfileProxy(any.getApplicationContext(), new BluetoothProfile.ServiceListener() {
            @Override public void onServiceConnected(int p, BluetoothProfile proxy) { tick(ba, proxy, 0); }
            @Override public void onServiceDisconnected(int p) { }
        }, BluetoothProfile.A2DP);
    }

    private static void tick(BluetoothAdapter ba, BluetoothProfile proxy, int n) {
        boolean pending = false;
        for (BluetoothDevice d : ba.getBondedDevices()) {
            BluetoothClass k = d.getBluetoothClass();
            if (k == null || k.getMajorDeviceClass() != BluetoothClass.Device.Major.AUDIO_VIDEO) continue;
            int st = proxy.getConnectionState(d);
            if (st == BluetoothProfile.STATE_CONNECTED) continue;
            pending = true;
            if (st == BluetoothProfile.STATE_DISCONNECTED) Sys.tryCall(proxy, "connect", d);
        }
        if (!pending || n >= 12) { ba.closeProfileProxy(BluetoothProfile.A2DP, proxy); running = false; return; }
        H.postDelayed(() -> tick(ba, proxy, n + 1), 15000);
    }
}
