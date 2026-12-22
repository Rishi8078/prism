package local.prism;

import android.content.Context;
import android.util.Log;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

/** Reflection helpers for hidden framework APIs and the vendor SDK inside LuminaOS. */
final class Sys {
    static final String TAG = "Prism";

    static String prop(String key, String def) {
        try {
            return (String) Class.forName("android.os.SystemProperties").getMethod("get", String.class, String.class).invoke(null, key, def);
        } catch (Exception e) { return def; }
    }

    static void setProp(String key, String value) {
        try {
            Class.forName("android.os.SystemProperties").getMethod("set", String.class, String.class).invoke(null, key, value);
        } catch (Exception e) { Log.e(TAG, "setprop " + key, e); }
    }

    static final String FOCUS_APP = "com.hysd.vafocus";

    /**
     * Runs the lens focus once, the same run as at power-on: the vendor's LocalService with hotack.vaf.runEnable=1 does
     * calib_begin(0), and with persist.sys.focusupdn=1 that is focus only (no keystone or screen recognition, so the
     * corners stay). Its full screen, VajzActivity, also runs the camera correction and reset every corner to 0.
     * persist.sys.vafocus (also the power-on switch, kept off) is read when the run starts, so it is on just for that.
     */
    static void focusNow(Context c) {
        boolean wasOff = !"1".equals(prop("persist.sys.vafocus", "1"));
        if (wasOff) setProp("persist.sys.vafocus", "1");
        setProp("hotack.vaf.runEnable", "1");
        c.startService(new android.content.Intent().setClassName(FOCUS_APP, FOCUS_APP + ".LocalService"));
        if (wasOff) new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> setProp("persist.sys.vafocus", "0"), 4000);
    }

    static int propInt(String key, int def) {
        try { return Integer.parseInt(prop(key, "").trim()); } catch (NumberFormatException e) { return def; }
    }

    /** Calls a public (possibly hidden) method by name, picking the overload whose types accept the args. */
    static Object call(Object target, String name, Object... args) throws Exception {
        Class<?> c = target instanceof Class ? (Class<?>) target : target.getClass();
        Object self = target instanceof Class ? null : target;
        for (Method m : c.getMethods()) {
            if (!m.getName().equals(name) || m.getParameterTypes().length != args.length) continue;
            try {
                return m.invoke(self, args);
            } catch (IllegalArgumentException wrongOverload) {
                // try the next overload
            } catch (InvocationTargetException e) {
                Throwable cause = e.getCause();
                throw cause instanceof Exception ? (Exception) cause : new RuntimeException(cause);
            }
        }
        throw new NoSuchMethodException(c.getName() + "." + name + "/" + args.length);
    }

    /** Same as call() but logs and returns null instead of throwing. */
    static Object tryCall(Object target, String name, Object... args) {
        try { return call(target, name, args); } catch (Exception e) { Log.w(TAG, name + " failed: " + e); return null; }
    }

    static int asInt(Object o, int def) { return o instanceof Number ? ((Number) o).intValue() : def; }

    private static Context lumina;

    /** LuminaOS package context: its code carries the Allwinner TV SDK (PQControl, AwTvDisplayManager, ...)
     *  and its resources hold the option labels the SDK looks up. */
    static synchronized Context luminaContext(Context c) throws Exception {
        if (lumina == null) {
            lumina = c.getApplicationContext().createPackageContext("com.htc.luminaos", Context.CONTEXT_INCLUDE_CODE | Context.CONTEXT_IGNORE_SECURITY);
            fixSdkResourceIds(lumina);
        }
        return lumina;
    }

    /**
     * The SDK reads its option lists through com.softwinner.R, whose (non-final) fields are only
     * filled in when LuminaOS itself starts. Outside LuminaOS they are 0, so look every one up by
     * name in LuminaOS's resources.
     */
    private static void fixSdkResourceIds(Context lum) {
        try {
            Class<?> r = lum.getClassLoader().loadClass("com.softwinner.R");
            android.content.res.Resources res = lum.getResources();
            for (Class<?> type : r.getDeclaredClasses())
                for (java.lang.reflect.Field f : type.getFields()) {
                    if (f.getType() != int.class || f.getInt(null) != 0) continue;
                    int id = res.getIdentifier(f.getName(), type.getSimpleName(), "com.htc.luminaos");
                    if (id != 0) f.setInt(null, id);
                }
        } catch (Exception e) { Log.w(TAG, "SDK resource ids: " + e); }
    }

    static ClassLoader lumina(Context c) throws Exception { return luminaContext(c).getClassLoader(); }

    @SuppressWarnings({"unchecked", "rawtypes"})
    static Object luminaEnum(Context c, String cls, String name) throws Exception {
        return Enum.valueOf((Class<Enum>) lumina(c).loadClass(cls), name);
    }
}
