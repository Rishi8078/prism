package local.prism;

import android.accessibilityservice.AccessibilityService;
import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.media.AudioAttributes;
import android.media.SoundPool;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityEvent;

/**
 * System-wide click sound: plays navigate/click/back.ogg (tvOS-style UI sounds) when a navigation button on the remote is pressed,
 * in any app. Only key codes are looked at; key events are passed on untouched.
 */
public class Clicks extends AccessibilityService {
    static final String PREF = "clickSound";
    // One pool for the process: the firmware unbinds this service on every window change (see watch()),
    // and releasing the pool then would cut off the click that caused the change.
    private static SoundPool pool;
    private static int navigate, select, back;

    @Override protected void onServiceConnected() {
        if (pool == null) pool = new SoundPool.Builder().setMaxStreams(3).setAudioAttributes(new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()).build();
        bound = true;
        watch(this);
        Watching.start(this);
        if (navigate == 0) { navigate = load("navigate.ogg"); select = load("click.ogg"); back = load("back.ogg"); }
        // The stock tick would play on top of this one.
        Settings.System.putInt(getContentResolver(), Settings.System.SOUND_EFFECTS_ENABLED, 0);
    }

    static final String COMPONENT = "local.prism/local.prism.Clicks";

    /** Android drops the service from the enabled list when Prism is updated; put it back. */
    static void ensureRunning(Context c) {
        try {
            android.content.ContentResolver r = c.getContentResolver();
            String list = Settings.Secure.getString(r, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            if (list == null || !list.contains(COMPONENT)) {
                Settings.Secure.putString(r, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                        list == null || list.isEmpty() ? COMPONENT : list + ":" + COMPONENT);
                android.util.Log.i(Sys.TAG, "re-enabled click sound service (list was: " + list + ")");
            }
            if (Settings.Secure.getInt(r, Settings.Secure.ACCESSIBILITY_ENABLED, 0) != 1)
                Settings.Secure.putInt(r, Settings.Secure.ACCESSIBILITY_ENABLED, 1);
        } catch (Exception e) { android.util.Log.w(Sys.TAG, "click service: " + e); }
    }

    private static android.database.ContentObserver watcher;

    /**
     * The firmware (DisplayContent.updateFocusedWindowLocked -> enableNfxAccessibility(false)) empties
     * enabled_accessibility_services on every window focus change outside Netflix, which unbinds this
     * service. Put it back as soon as that happens; once per process, on the app context.
     */
    static synchronized void watch(Context c) {
        Context app = c.getApplicationContext();
        Web.start(app);   // runs from the same places (boot, update, Home): the browser admin on :2324
        if (watcher != null) { if (!held) ensureRunning(app); return; }   // Home resumed: back on after a game
        watcher = new android.database.ContentObserver(new android.os.Handler(android.os.Looper.getMainLooper())) {
            @Override public void onChange(boolean self) { if (!held && !gameInFront(app)) ensureRunning(app); }
        };
        app.getContentResolver().registerContentObserver(
                Settings.Secure.getUriFor(Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES), false, watcher);
        ensureRunning(app);
    }

    /**
     * While a key filter is installed, Lemuroid gets no gamepad input in game (seen 2026-12-16 with an Xbox pad:
     * the presses reached the app but the game ignored them). So in games the service is left off once the
     * firmware switches it off on the focus change; Home.onResume (watch) puts it back.
     */
    private static final java.util.Set<String> GAMES = new java.util.HashSet<>(java.util.Arrays.asList(
            "com.swordfish.lemuroid", "com.limelight", "com.valvesoftware.steamlink"));

    @SuppressWarnings("deprecation")
    static boolean gameInFront(Context c) {
        try {
            java.util.List<android.app.ActivityManager.RunningTaskInfo> t =
                    ((android.app.ActivityManager) c.getSystemService(ACTIVITY_SERVICE)).getRunningTasks(1);
            if (t.isEmpty() || t.get(0).topActivity == null) return false;
            String pkg = t.get(0).topActivity.getPackageName();
            if (GAMES.contains(pkg)) return true;
            return c.getPackageManager().getApplicationInfo(pkg, 0).category == android.content.pm.ApplicationInfo.CATEGORY_GAME;
        } catch (Exception e) { return false; }
    }

    // Switching this service on or off installs or removes Android's input filter, which resets the input dispatcher and
    // drops its queued events. Closing an overlay screen (Control Centre, Recent apps) hands focus straight back to the
    // app underneath, and if that focus event is in the queue during the reset the app never learns it has focus: it
    // drops every key ("Dropping event due to no window focus"; seen with Nuvio). So those screens hold the service off
    // while they are open (the firmware switches it off as they open; it is not put back) and bring it back once the
    // app underneath has its focus. They play the click sounds themselves meanwhile.
    private static volatile boolean held, bound;

    static void hold() { held = true; }

    static void release(Context c) {
        held = false;
        Context app = c.getApplicationContext();
        new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> { if (!held) ensureRunning(app); }, 1500);
    }

    /** Click sounds for a Prism screen while the service is held off. */
    static void play(Context c, KeyEvent e) {
        if (!bound) sound(c, e);
    }

    @Override public boolean onUnbind(android.content.Intent i) { bound = false; return super.onUnbind(i); }

    private int load(String asset) {
        try (AssetFileDescriptor fd = getAssets().openFd(asset)) { return pool.load(fd, 1); }
        catch (Exception e) { android.util.Log.w(Sys.TAG, asset + ": " + e); return 0; }
    }

    /** At boot and after Prism is updated (which switches the service off), switch it back on. */
    public static class Restore extends android.content.BroadcastReceiver {
        @Override public void onReceive(Context c, android.content.Intent i) {
            PendingResult r = goAsync();
            watch(c);
            new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> BtAuto.start(c), 10000);
            ProjectionAct.applyKeystone(ProjectionAct.keystone());   // the saved corners, live (a vendor screen may have changed them)
            // twice: the system can clear the setting again while it finishes the update
            android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
            h.postDelayed(() -> ensureRunning(c), 3000);
            h.postDelayed(() -> { ensureRunning(c); r.finish(); }, 9000);
        }
    }

    static boolean enabled(Context c) {
        android.content.SharedPreferences p = c.getSharedPreferences(Home.PREFS, MODE_PRIVATE);
        if (!p.getBoolean("clickReset1", false)) p.edit().putBoolean(PREF, true).putBoolean("clickReset1", true).apply();   // one-off 2026-12-07: it had been left off
        return p.getBoolean(PREF, true);
    }

    // Holding Home opens RecentsAct. Both the press and the release are kept from the system, and the screen
    // opens on release: opening it while the key is still down changes the focused window, which makes the
    // firmware switch this service off for a moment, so the release would reach the system as a Home press.
    // A short press is replayed as the normal Home action.
    private final android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
    private boolean homeLong;
    private final Runnable longHome = () -> {
        homeLong = true;
        if (pool != null) pool.play(select, 0.6f, 0.6f, 1, 0, 1f);   // tells you it's held long enough
    };

    private boolean home(KeyEvent e) {
        if (e.getAction() == KeyEvent.ACTION_DOWN) {
            if (e.getRepeatCount() == 0) { homeLong = false; h.removeCallbacks(longHome); h.postDelayed(longHome, 600); }
        } else {
            h.removeCallbacks(longHome);
            if (homeLong) startActivity(new android.content.Intent(this, RecentsAct.class)
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK | android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK));
            else performGlobalAction(GLOBAL_ACTION_HOME);
            homeLong = false;
        }
        return true;
    }

    @Override protected boolean onKeyEvent(KeyEvent e) {
        int code = e.getKeyCode();
        if (code == KeyEvent.KEYCODE_HOME) return home(e);
        sound(this, e);
        return false;
    }

    private static long last;

    private static void sound(Context c, KeyEvent e) {
        if (e.getAction() != KeyEvent.ACTION_DOWN || pool == null || !enabled(c)) return;
        int sound;
        switch (e.getKeyCode()) {
            case KeyEvent.KEYCODE_DPAD_UP: case KeyEvent.KEYCODE_DPAD_DOWN:
            case KeyEvent.KEYCODE_DPAD_LEFT: case KeyEvent.KEYCODE_DPAD_RIGHT: sound = navigate; break;
            case KeyEvent.KEYCODE_DPAD_CENTER: case KeyEvent.KEYCODE_ENTER: sound = select; break;
            case KeyEvent.KEYCODE_BACK: sound = back; break;
            default: return;
        }
        long now = SystemClock.uptimeMillis();
        if (now - last > 60) { last = now; pool.play(sound, 0.6f, 0.6f, 1, 0, 1f); }
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent event) { }
    @Override public void onInterrupt() { }

}
