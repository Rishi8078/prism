package local.prism;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.wifi.ScanResult;
import android.net.wifi.WifiConfiguration;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.text.InputType;
import android.widget.EditText;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Wi-Fi: on/off, current network, nearby networks (connect with password), saved networks (forget). */
public class WifiAct extends Screen {
    private WifiManager wm;

    @Override String title() { return "Wi-Fi"; }

    static String unquote(String s) {
        return s != null && s.length() >= 2 && s.startsWith("\"") && s.endsWith("\"") ? s.substring(1, s.length() - 1) : s;
    }

    private final BroadcastReceiver rx = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { h.removeCallbacks(refresh); h.postDelayed(refresh, 400); }
    };
    private final Runnable refresh = this::rebuild;

    @Override protected void onResume() {
        super.onResume();
        wm = getSystemService(WifiManager.class);
        IntentFilter f = new IntentFilter();
        f.addAction(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION);
        f.addAction(WifiManager.NETWORK_STATE_CHANGED_ACTION);
        f.addAction(WifiManager.WIFI_STATE_CHANGED_ACTION);
        registerReceiver(rx, f);
        wm.startScan();
        rebuild();
    }

    @Override protected void onPause() { super.onPause(); unregisterReceiver(rx); h.removeCallbacks(refresh); }

    @Override void build() {
        if (wm == null) wm = getSystemService(WifiManager.class);
        boolean on = wm.isWifiEnabled();
        add(Ui.toggle(this, "Wi-Fi", on, v -> wm.setWifiEnabled(v)).icon(on ? Ui.I_WIFI : Ui.I_WIFI_OFF));
        if (!on) return;

        Map<String, WifiConfiguration> saved = new HashMap<>();
        List<WifiConfiguration> configs = wm.getConfiguredNetworks();
        if (configs != null) for (WifiConfiguration c : configs) saved.put(unquote(c.SSID), c);

        WifiInfo info = wm.getConnectionInfo();
        String current = info == null || info.getNetworkId() == -1 ? null : unquote(info.getSSID());
        if (current != null) {
            section("Connected");
            int ip = info.getIpAddress();
            String addr = (ip & 0xff) + "." + (ip >> 8 & 0xff) + "." + (ip >> 16 & 0xff) + "." + (ip >> 24 & 0xff);
            add(new Ui.Row(this, current).sub(addr + "  ·  " + info.getLinkSpeed() + " Mbps  ·  " + band(info.getFrequency()))
                    .icon(signal(info.getRssi())).iconColor(Ui.PRIMARY).trailing(Ui.I_CHECK_CIRCLE).onClick(() -> savedMenu(current, saved.get(current))));
        }

        section("Networks nearby");
        Map<String, ScanResult> best = new LinkedHashMap<>();
        List<ScanResult> scan = new ArrayList<>(wm.getScanResults());
        scan.sort((a, b) -> b.level - a.level);
        for (ScanResult r : scan) if (r.SSID != null && !r.SSID.isEmpty() && !best.containsKey(r.SSID)) best.put(r.SSID, r);
        for (ScanResult r : best.values()) {
            if (r.SSID.equals(current)) continue;
            WifiConfiguration cfg = saved.get(r.SSID);
            add(new Ui.Row(this, r.SSID).sub(security(r.capabilities) + "  ·  " + band(r.frequency) + (cfg != null ? "  ·  saved" : ""))
                    .icon(signal(r.level)).trailing(security(r.capabilities).equals("Open") ? 0 : Ui.I_LOCK).onClick(() -> {
                        if (cfg != null) connect(cfg.networkId, r.SSID);
                        else if (security(r.capabilities).equals("Open")) connect(config(r, null), r.SSID);
                        else askPassword(r);
                    }));
        }
        if (best.isEmpty()) note("Searching…");
        add(new Ui.Row(this, "Scan again").icon(Ui.I_REFRESH).onClick(() -> { wm.startScan(); toast("Scanning…"); }));

        boolean header = false;
        for (Map.Entry<String, WifiConfiguration> e : saved.entrySet()) {
            if (best.containsKey(e.getKey()) || e.getKey().equals(current)) continue;
            if (!header) { section("Saved, not in range"); header = true; }
            add(new Ui.Row(this, e.getKey()).icon(Ui.I_SIGNAL_0).sub("Saved").onClick(() -> savedMenu(e.getKey(), e.getValue())));
        }
    }

    private static String band(int mhz) { return mhz > 4900 ? "5 GHz" : "2.4 GHz"; }

    private static int signal(int rssi) {
        return new int[]{Ui.I_SIGNAL_1, Ui.I_SIGNAL_2, Ui.I_SIGNAL_3, Ui.I_SIGNAL_4}[WifiManager.calculateSignalLevel(rssi, 4)];
    }

    private static String security(String caps) {
        if (caps.contains("PSK")) return "WPA2";
        if (caps.contains("SAE")) return "WPA3";
        if (caps.contains("EAP")) return "Enterprise";
        if (caps.contains("WEP")) return "WEP";
        return "Open";
    }

    private WifiConfiguration config(ScanResult r, String password) {
        WifiConfiguration c = new WifiConfiguration();
        c.SSID = "\"" + r.SSID + "\"";
        switch (security(r.capabilities)) {
            case "WPA2": c.setSecurityParams(WifiConfiguration.SECURITY_TYPE_PSK); c.preSharedKey = "\"" + password + "\""; break;
            case "WPA3": c.setSecurityParams(WifiConfiguration.SECURITY_TYPE_SAE); c.preSharedKey = "\"" + password + "\""; break;
            case "WEP": c.setSecurityParams(WifiConfiguration.SECURITY_TYPE_WEP); c.wepKeys[0] = "\"" + password + "\""; c.wepTxKeyIndex = 0; break;
            default: c.setSecurityParams(WifiConfiguration.SECURITY_TYPE_OPEN);
        }
        return c;
    }

    private void askPassword(ScanResult r) {
        if (security(r.capabilities).equals("Enterprise")) { toast("Enterprise networks: use Android settings"); return; }
        EditText pw = new EditText(this);
        pw.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        pw.setHint("Password");
        Ui.dialog(this).setTitle(r.SSID).setView(pw)
                .setPositiveButton("Connect", (d, w) -> {
                    String p = pw.getText().toString();
                    if (p.length() < 8 && !security(r.capabilities).equals("WEP")) { toast("Password must be at least 8 characters"); return; }
                    connect(config(r, p), r.SSID);
                })
                .setNegativeButton("Cancel", null).show();
        pw.requestFocus();
    }

    /** WifiManager.connect(WifiConfiguration|int, ActionListener) is a system API: fine for us. */
    private void connect(Object configOrId, String ssid) {
        try { Sys.call(wm, "connect", configOrId, null); toast("Connecting to " + ssid + "…"); }
        catch (Exception e) { toast("Couldn't connect: " + e.getMessage()); }
    }

    private void savedMenu(String ssid, WifiConfiguration cfg) {
        if (cfg == null) return;
        Ui.dialog(this).setTitle(ssid).setItems(new String[]{"Connect", "Forget network"}, (d, w) -> {
            if (w == 0) connect(cfg.networkId, ssid);
            else {
                try { Sys.call(wm, "forget", cfg.networkId, null); } catch (Exception e) { wm.removeNetwork(cfg.networkId); }
                toast("Forgot " + ssid);
                h.postDelayed(refresh, 500);
            }
        }).show();
    }
}
