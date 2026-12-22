package local.prism;

import android.bluetooth.BluetoothAdapter;
import android.content.Intent;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;

/** Settings menu. */
public class SettingsAct extends Screen {
    @Override String title() { return "Settings"; }

    @Override protected void onResume() { super.onResume(); rebuild(); }

    @Override void build() {
        add(new Ui.Row(this, "Wi-Fi").icon(Ui.I_WIFI).nav().sub(wifiSummary()).onClick(() -> open(WifiAct.class)));
        BluetoothAdapter ba = BluetoothAdapter.getDefaultAdapter();
        add(new Ui.Row(this, "Bluetooth").icon(Ui.I_BLUETOOTH).nav().sub(ba == null ? "Not available" : ba.isEnabled() ? "On" : "Off").onClick(() -> open(BtAct.class)));
        add(new Ui.Row(this, "Picture").icon(Ui.I_PALETTE).nav().sub("Mode, brightness, colour, gamma").onClick(() -> open(PictureAct.class)));
        add(new Ui.Row(this, "Projection").icon(Ui.I_FIT_SCREEN).nav().sub("Installation mode, keystone, focus").onClick(() -> open(ProjectionAct.class)));
        add(new Ui.Row(this, "Wallpaper").icon(Ui.I_BLUR).nav().sub("Home screen picture").onClick(() -> open(WallpaperAct.class)));
        add(new Ui.Row(this, "Sound").icon(Ui.I_VOLUME).nav().sub("Volume, system sounds").onClick(() -> open(SoundAct.class)));
        add(new Ui.Row(this, "Date & time").icon(Ui.I_SCHEDULE).nav().sub("Time zone, 24-hour clock").onClick(() -> open(TimeAct.class)));
        add(new Ui.Row(this, "Apps").icon(Ui.I_APPS).nav().sub("Open, stop, disable, uninstall").onClick(() -> open(AppsAct.class)));
        add(new Ui.Row(this, "Remote admin").icon(Ui.I_REMOTE).sub("http://" + Mdns.HOST + ":" + Web.PORT + "   or   " + Web.url() + "   ·   password " + Web.password(this)));
        section("More");
        add(new Ui.Row(this, "Android settings").icon(Ui.I_ANDROID).trailing(Ui.I_OPEN).sub("Full system settings").onClick(() ->
                start(new Intent().setClassName("com.android.settings", "com.android.settings.Settings"))));
        add(new Ui.Row(this, "Projector settings").icon(Ui.I_TV).trailing(Ui.I_OPEN).sub("The manufacturer's menu").onClick(() ->
                start(new Intent().setClassName("com.htc.luminaos", "com.htc.luminaos.activity.MainSettingActivity"))));
    }

    private String wifiSummary() {
        WifiManager wm = getSystemService(WifiManager.class);
        if (wm == null || !wm.isWifiEnabled()) return "Off";
        WifiInfo i = wm.getConnectionInfo();
        String ssid = i == null ? null : WifiAct.unquote(i.getSSID());
        return ssid == null || ssid.isEmpty() || "<unknown ssid>".equals(ssid) ? "Not connected" : ssid;
    }

    private void open(Class<?> c) { startActivity(new Intent(this, c)); }

    private void start(Intent i) {
        try { startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); } catch (Exception e) { toast("Not available"); }
    }
}
