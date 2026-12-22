package local.prism;

import android.content.Context;
import android.util.Log;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Picture settings through the Allwinner PQControl SDK that ships inside LuminaOS (the same calls
 * the manufacturer's picture menu makes). Every change is guarded by the Screen auto-revert.
 */
public class PictureAct extends Screen {
    static final String[] BASIC = {null, "Brightness", "Contrast", "Colour", "Tint", "Sharpness"};
    static final int[] BASIC_ICON = {0, Ui.I_BRIGHTNESS, Ui.I_CONTRAST, Ui.I_PALETTE, Ui.I_TUNE, Ui.I_BLUR};
    private static Object pq;

    @Override String title() { return "Picture"; }

    private Object pq() { return pq(this); }

    /** The vendor PQControl, shared with the web admin (Web.java). */
    static synchronized Object pq(Context c) {
        if (pq == null) {
            try {
                Context lum = Sys.luminaContext(c);
                pq = lum.getClassLoader().loadClass("com.softwinner.PQControl").getConstructor(Context.class).newInstance(lum);
            } catch (Exception e) { Log.e(Sys.TAG, "PQControl unavailable", e); }
        }
        return pq;
    }

    private int get(String m, Object... a) { return Sys.asInt(Sys.tryCall(pq(), m, a), 0); }

    private void set(String m, Object... a) { Sys.tryCall(pq(), m, a); changed(); }

    // The firmware ships without the SDK's label arrays, so these are the labels for its value order.
    static final String[] LEVELS = {"Off", "Low", "Medium", "High"};
    static final String[] ON_OFF = {"Off", "On"};
    static final String[] GAMMA = {"1.8 (brightest shadows)", "2.0", "2.1", "2.2 (standard)", "2.4 (darkest)"};
    /** Standard, Cool, Warm (= EnumColorTempMode 0..2). User (3) is left out: selecting it blanked the image once. */
    static final String[] COLOUR_TEMP = {"Standard", "Cool", "Warm"};

    @Override Runnable snapshot() {
        if (pq() == null) return null;
        String mode = String.valueOf(Sys.tryCall(pq, "getPictureModeName"));
        int[] basic = new int[BASIC.length];
        for (int i = 1; i < BASIC.length; i++) basic[i] = get("getBasicControl", i);
        int ct = get("getColorTemperature"), gamma = get("getGammaFactor"), bl = get("getBacklight"), dci = get("getDCI"),
                be = get("getBlackExtension"), dbl = get("getDynamicBacklight"), tnr = get("getTNR"), snr = get("getSNR");
        return () -> {
            Sys.tryCall(pq, "setPictureMode", mode);
            for (int i = 1; i < BASIC.length; i++) Sys.tryCall(pq, "setBasicControl", i, basic[i]);
            Sys.tryCall(pq, "setColorTemperature", ct);
            Sys.tryCall(pq, "setGammaFactor", gamma);
            Sys.tryCall(pq, "setBacklight", bl);
            Sys.tryCall(pq, "setDCI", dci);
            Sys.tryCall(pq, "setBlackExtension", be);
            Sys.tryCall(pq, "setDynamicBacklight", dbl);
            Sys.tryCall(pq, "setTNR", tnr);
            Sys.tryCall(pq, "setSNR", snr);
        };
    }

    @Override void build() {
        if (pq() == null) { note("Picture controls are not available (LuminaOS missing?)."); return; }

        pictureMode();
        for (int i = 1; i < BASIC.length; i++) {
            final int idx = i;
            add(Ui.slider(this, BASIC[i], 0, 100, 1, get("getBasicControl", i), v -> set("setBasicControl", idx, v)).icon(BASIC_ICON[i]));
        }

        section("Colour and contrast");
        add(Ui.choice(this, "Colour temperature", colourTemps(), get("getColorTemperature"), v -> set("setColorTemperature", v)));
        add(Ui.choice(this, "Gamma", GAMMA, get("getGammaFactor"), v -> set("setGammaFactor", v))
                .sub("Lower gamma shows more shadow detail in a lit room"));
        add(Ui.choice(this, "Dynamic contrast", LEVELS, get("getDCI"), v -> set("setDCI", v)));
        add(Ui.choice(this, "Black extension", LEVELS, get("getBlackExtension"), v -> set("setBlackExtension", v)));

        section("Light and noise");
        add(Ui.slider(this, "Light source", 0, 100, 5, get("getBacklight"), v -> set("setBacklight", v)).icon(Ui.I_LIGHT));
        add(Ui.choice(this, "Dynamic light", ON_OFF, get("getDynamicBacklight"), v -> set("setDynamicBacklight", v)));
        add(Ui.choice(this, "Noise reduction", LEVELS, get("getTNR"), v -> set("setTNR", v)));
        add(Ui.choice(this, "Spatial noise reduction", LEVELS, get("getSNR"), v -> set("setSNR", v)));

        section("Reset");
        add(new Ui.Row(this, "Reset picture settings").icon(Ui.I_RESET).onClick(() ->
                Ui.dialog(this).setMessage("Reset every picture setting to the factory values?")
                        .setPositiveButton("Reset", (d, w) -> { set("resetAllSettings"); h.postDelayed(this::rebuild, 300); })
                        .setNegativeButton("Cancel", null).show()));
        note("Changes revert after " + GUARD_SECONDS + " s unless you press Keep, so a bad value can't leave the screen blank.");
    }

    private String[] colourTemps() {
        return get("getColorTemperature") < COLOUR_TEMP.length ? COLOUR_TEMP : new String[]{"Standard", "Cool", "Warm", "User"};
    }

    /**
     * getPictureModeList() returns a Map whose layout isn't documented: one side holds the internal
     * names setPictureMode() takes (getPictureModeName() returns one), the other the display labels.
     */
    private void pictureMode() {
        Object raw = Sys.tryCall(pq, "getPictureModeList");
        String current = String.valueOf(Sys.tryCall(pq, "getPictureModeName"));
        if (!(raw instanceof Map)) return;
        Map<?, ?> map = (Map<?, ?>) raw;
        Log.i(Sys.TAG, "picture modes: " + map + " current=" + current);
        boolean namesAreValues = map.containsValue(current) && !map.containsKey(current);
        List<String> ids = new ArrayList<>(), labels = new ArrayList<>();
        for (Map.Entry<?, ?> e : map.entrySet()) {
            String id = String.valueOf(namesAreValues ? e.getValue() : e.getKey());
            Object other = namesAreValues ? e.getKey() : e.getValue();
            ids.add(id);
            labels.add(other instanceof String ? (String) other : id);
        }
        int idx = Math.max(0, ids.indexOf(current));
        add(Ui.choice(this, "Picture mode", labels.toArray(new String[0]), idx, v -> {
            set("setPictureMode", ids.get(v));
            h.postDelayed(this::rebuild, 300);   // the mode changes the other values
        }));
    }
}
