package local.prism;

import android.content.Intent;
import android.os.IBinder;
import android.os.Parcel;
import android.util.Log;

/**
 * Projection: installation mode (mirror/flip), manual keystone, focus and the auto-correction
 * switches. Mirrors what LuminaOS's ProjectActivity / KeystoneUtils do:
 *  - mode: AwTvDisplayManager.factorySetPanelValue(MIRROR, n) + persist.sys.panelvalue
 *  - keystone: persist.htc.keystone.* corners, applied by SurfaceFlinger transaction 1050 with
 *    eight floats (lb, lt, rt, rb; x then y; value * 0.001)
 *  - switches: persist.sys.* properties read by the focus/keystone service (com.hysd.vafocus)
 */
public class ProjectionAct extends Screen {
    static final String[] MODES = {"Front", "Rear", "Ceiling front", "Ceiling rear"};
    static final String[] CORNERS = {"ltx", "lty", "rtx", "rty", "lbx", "lby", "rbx", "rby"};
    static final String[][] SWITCHES = {
            {"persist.sys.vafocus", "Auto focus", "Refocus when the projector starts or moves"},
            {"persist.sys.tpryauto", "Auto keystone", "Straighten the image automatically"},
            {"persist.sys.tpryxcrt", "Auto four-corner correction", "Fit the image to the screen using the camera"},
            {"persist.sys.obstacle", "Intelligent obstacle avoidance", "Shrink the image around objects in the way"},
            {"persist.sys.mbrecognize", "Screen recognition", "Detect the projection screen's edges"},
    };

    @Override String title() { return "Projection"; }

    static int[] keystone() {
        int[] v = new int[8];
        for (int i = 0; i < 8; i++) v[i] = Sys.propInt("persist.display.keystone_" + CORNERS[i], 0);
        return v;
    }

    static void applyKeystone(int[] v) {
        for (int i = 0; i < 8; i++) {
            Sys.setProp("persist.htc.keystone." + CORNERS[i], String.valueOf(v[i]));
            Sys.setProp("persist.display.keystone_" + CORNERS[i], String.valueOf(v[i]));
        }
        Parcel p = Parcel.obtain();
        try {
            IBinder flinger = (IBinder) Sys.call(Class.forName("android.os.ServiceManager"), "getService", "SurfaceFlinger");
            p.writeInterfaceToken("android.ui.ISurfaceComposer");
            int[] order = {4, 5, 0, 1, 2, 3, 6, 7};   // lb, lt, rt, rb
            for (int i : order) p.writeFloat(v[i] * 0.001f);
            flinger.transact(1050, p, null, 0);
        } catch (Exception e) { Log.e(Sys.TAG, "keystone transact", e); }
        finally { p.recycle(); }
    }

    void setMode(int mode) { if (!setMode(this, mode)) toast("Couldn't change mode"); }

    static boolean setMode(android.content.Context c, int mode) {
        int old = Sys.propInt("persist.sys.panelvalue", 0);
        try {
            ClassLoader cl = Sys.lumina(c);
            Object dm = Sys.call(cl.loadClass("com.softwinner.tv.AwTvDisplayManager"), "getInstance");
            Sys.call(dm, "factorySetPanelValue",
                    Sys.luminaEnum(c, "com.softwinner.tv.common.AwTvDisplayTypes$EnumPanelConfigType", "E_AW_PANEL_CONFIG_MIRROR"), mode);
            Sys.setProp("persist.sys.panelvalue", String.valueOf(mode));
            if ("1".equals(Sys.prop("persist.sys.camok", "0")) && "0".equals(Sys.prop("persist.sys.focusupdn", "0")))
                Sys.call(cl.loadClass("com.htc.luminaos.utils.KeystoneUtils"), "setKeystoneNormalXY", old, mode);
            if ("true".equals(Sys.prop("persist.sys.tpryauto", "false")) || "1".equals(Sys.prop("persist.sys.tpryauto", "0")))
                c.sendBroadcast(new Intent("android.intent.projective_mode"));
            return true;
        } catch (Exception e) { Log.e(Sys.TAG, "projection mode", e); return false; }
    }

    static boolean on(String prop) {
        String v = Sys.prop(prop, "0");
        return "1".equals(v) || "true".equals(v);
    }

    @Override Runnable snapshot() {
        int mode = Sys.propInt("persist.sys.panelvalue", 0);
        int[] ks = keystone();
        String[] sw = new String[SWITCHES.length];
        for (int i = 0; i < sw.length; i++) sw[i] = Sys.prop(SWITCHES[i][0], "0");
        return () -> {
            if (Sys.propInt("persist.sys.panelvalue", 0) != mode) setMode(mode);
            applyKeystone(ks);
            for (int i = 0; i < sw.length; i++) Sys.setProp(SWITCHES[i][0], sw[i]);
        };
    }

    @Override void build() {
        add(Ui.choice(this, "Installation mode", MODES, Sys.propInt("persist.sys.panelvalue", 0), v -> { setMode(v); changed(); }).icon(Ui.I_FLIP));
        add(new Ui.Row(this, "Focus now").icon(Ui.I_FOCUS).sub("Run autofocus once").onClick(() -> {
            try { Sys.focusNow(this); }
            catch (Exception e) { toast("Autofocus app not available"); }
        }));
        add(new Ui.Row(this, "Auto keystone now").icon(Ui.I_FIT_SCREEN).sub("Measure and straighten the image once").onClick(() -> {
            sendBroadcast(new Intent("android.intent.hotack_keystone"));
            toast("Correcting…");
        }));

        section("Automatic");
        for (String[] s : SWITCHES)
            add(Ui.toggle(this, s[1], on(s[0]), v -> { Sys.setProp(s[0], v ? "1" : "0"); changed(); }).sub(s[2]));

        section("Manual keystone");
        int[] ks = keystone();
        int moved = 0; for (int k : ks) if (k != 0) moved++;
        add(new Ui.Row(this, "Adjust corners").icon(Ui.I_FIT_SCREEN).nav()
                .sub(moved == 0 ? "No correction" : "Corrected: " + ks[0] + "," + ks[1] + "  " + ks[2] + "," + ks[3] + "  " + ks[4] + "," + ks[5] + "  " + ks[6] + "," + ks[7])
                .onClick(() -> startActivity(new android.content.Intent(this, KeystoneAct.class))));
        add(new Ui.Row(this, "Reset keystone").icon(Ui.I_RESET).sub("Remove all corner correction").onClick(() -> {
            applyKeystone(new int[8]);
            changed();
            rebuild();
        }));
    }
}
