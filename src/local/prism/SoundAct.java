package local.prism;

import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.provider.Settings;

/** Sound: volume, mute, system sounds, and where audio is going. */
public class SoundAct extends Screen {
    @Override String title() { return "Sound"; }

    @Override protected void onResume() { super.onResume(); rebuild(); }

    @Override void build() {
        AudioManager am = getSystemService(AudioManager.class);
        int s = AudioManager.STREAM_MUSIC;
        add(Ui.slider(this, "Volume", 0, am.getStreamMaxVolume(s), 1, am.getStreamVolume(s), v -> am.setStreamVolume(s, v, 0)).icon(Ui.I_VOLUME));
        add(Ui.toggle(this, "Mute", am.isStreamMute(s), v -> am.adjustStreamVolume(s, v ? AudioManager.ADJUST_MUTE : AudioManager.ADJUST_UNMUTE, 0)).icon(Ui.I_VOLUME_OFF));
        add(Ui.toggle(this, "Click sound", Clicks.enabled(this), v ->
                getSharedPreferences(Home.PREFS, MODE_PRIVATE).edit().putBoolean(Clicks.PREF, v).apply()
        ).sub("Sounds when moving, selecting and going back, in every app"));

        section("Outputs");
        for (AudioDeviceInfo d : am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
            String type;
            switch (d.getType()) {
                case AudioDeviceInfo.TYPE_BUILTIN_SPEAKER: type = "Built-in speaker"; break;
                case AudioDeviceInfo.TYPE_BLUETOOTH_A2DP: type = "Bluetooth audio"; break;
                case AudioDeviceInfo.TYPE_HDMI: case AudioDeviceInfo.TYPE_HDMI_ARC: type = "HDMI"; break;
                case AudioDeviceInfo.TYPE_WIRED_HEADPHONES: case AudioDeviceInfo.TYPE_WIRED_HEADSET: type = "Headphones"; break;
                case AudioDeviceInfo.TYPE_USB_DEVICE: case AudioDeviceInfo.TYPE_USB_HEADSET: type = "USB audio"; break;
                default: continue;
            }
            add(new Ui.Row(this, type).icon(d.getType() == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER ? Ui.I_SPEAKER : d.getType() == AudioDeviceInfo.TYPE_HDMI || d.getType() == AudioDeviceInfo.TYPE_HDMI_ARC ? Ui.I_TV : Ui.I_HEADPHONES).sub(String.valueOf(d.getProductName())));
        }
        note("Connected Bluetooth speakers and headphones take over automatically.");
    }
}
