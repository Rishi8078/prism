package local.prism;

import android.app.Activity;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.PixelFormat;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.View;
import android.view.WindowManager;
import android.view.animation.PathInterpolator;

/**
 * Remote power key = soft off / on. The firmware's PhoneWindowManager starts persist.sys.power_package/_class
 * on a short press (holding it still shuts down), so those props point here.
 * Off = fade to black like Apple TV's Sleep, then the screensaver: the firmware cuts lamp + fans (fan2power=0) while
 * Android, Wi-Fi and Bluetooth stay up. On = power key again or any remote key, fading back in. Silent, like tvOS.
 */
public class SoftOff extends Activity {
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (Hold.active) wake(this);
        else startService(new Intent(this, Hold.class));
        finish();   // must not stay on top: the firmware shuts down if power_class is the top activity
    }

    static void wake(Context c) {
        if (!Hold.dreaming) {   // pressed again during the off animation: cancel it
            Fade.remove();
            c.stopService(new Intent(c, Hold.class));
            return;
        }
        Fade.on(c);   // cover the screen before the lamp comes back
        try {
            PowerManager pm = c.getSystemService(PowerManager.class);
            PowerManager.class.getMethod("wakeUp", long.class).invoke(pm, SystemClock.uptimeMillis());
        } catch (Exception e) { android.util.Log.w(Sys.TAG, "wakeUp", e); }
    }

    /** Keeps Android awake while dreaming (dreaming alone drops into sleep = full shutdown here). */
    public static class Hold extends Service {
        static volatile boolean active, dreaming;
        private static final String DREAMS = "screensaver_components", BLACK = "local.prism/local.prism.SoftOff$Black";
        private PowerManager.WakeLock lock;
        private String userDream;   // e.g. Aerial Views, put back on wake
        private final BroadcastReceiver stopped = new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) { Fade.on(c); Fade.open(); stopSelf(); }   // dream gone (any key)
        };

        @Override public void onCreate() {
            active = true;
            // screensaver_enabled must be 1 or the dream request falls back to sleep; restored in onDestroy
            Settings.Secure.putInt(getContentResolver(), "screensaver_enabled", 1);
            // saved to prefs, not just memory: if this service is killed while off, the next run still finds it
            android.content.SharedPreferences p = getSharedPreferences("softoff", MODE_PRIVATE);
            String cur = Settings.Secure.getString(getContentResolver(), DREAMS);
            if (!BLACK.equals(cur)) p.edit().putString("dream", cur).commit();   // BLACK = left over from a kill
            userDream = p.getString("dream", null);
            Settings.Secure.putString(getContentResolver(), DREAMS, BLACK);   // a black dream: nothing shows while the lamp comes back
            lock = getSystemService(PowerManager.class).newWakeLock(PowerManager.SCREEN_DIM_WAKE_LOCK, "prism:softoff");
            lock.acquire();
            Fade.off(this, () -> {
                if (!active) return;
                dreaming = true;
                registerReceiver(stopped, new IntentFilter(Intent.ACTION_DREAMING_STOPPED));
                startActivity(new Intent().setComponent(new ComponentName("com.android.systemui",
                        "com.android.systemui.Somnambulator")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            });
        }

        @Override public void onDestroy() {
            active = false;
            if (dreaming) unregisterReceiver(stopped);
            dreaming = false;
            if (lock.isHeld()) lock.release();
            Settings.Secure.putInt(getContentResolver(), "screensaver_enabled", 0);
            if (userDream != null) Settings.Secure.putString(getContentResolver(), DREAMS, userDream);
        }

        // never restart after a crash: that would switch the projector off again
        @Override public int onStartCommand(Intent i, int f, int id) { return START_NOT_STICKY; }

        @Override public IBinder onBind(Intent i) { return null; }
    }

    /** The soft-off screensaver: plain black (the user's own screensaver would show while waking). */
    public static class Black extends android.service.dreams.DreamService {
        @Override public void onAttachedToWindow() {
            super.onAttachedToWindow();
            setInteractive(false);
            setFullscreen(true);
            View v = new View(this);
            v.setBackgroundColor(0xFF000000);
            setContentView(v);
        }
    }

    /** tvOS-style sleep/wake: a full-screen black window (above the dream) fades in, and out again on wake. */
    static final class Fade {
        private static final Handler H = new Handler(Looper.getMainLooper());
        private static final PathInterpolator EASE = new PathInterpolator(0.4f, 0f, 0.2f, 1f);
        private static View window;
        private static boolean opening;

        static void off(Context c, Runnable done) {
            View black = show(c);
            black.setAlpha(0f);
            black.animate().alpha(1f).setDuration(700).setInterpolator(EASE).withEndAction(() -> {
                done.run();
                H.postDelayed(Fade::remove, 4000);   // the dream has started and the lamp is off by then
            }).start();
        }

        /** Black at once: the lamp comes back while the dream fades out underneath; open() fades in the picture. */
        static void on(Context c) {
            if (opening) return;
            remove();
            opening = true;
            show(c);
            H.postDelayed(Fade::open, 3500);   // fallback if DREAMING_STOPPED never comes
        }

        static void open() {
            if (!opening || window == null || window.getTag() != null) return;
            View black = window;
            black.setTag("open");
            black.animate().alpha(0f).setStartDelay(300).setDuration(800).setInterpolator(EASE)
                    .withEndAction(Fade::remove).start();
        }

        static void remove() {
            H.removeCallbacksAndMessages(null);
            if (window != null) {
                try { window.getContext().getSystemService(WindowManager.class).removeView(window); } catch (Exception ignored) {}
                window = null;
            }
            opening = false;
        }

        private static View show(Context c) {
            Context app = c.getApplicationContext();
            View black = new View(app);
            black.setBackgroundColor(0xFF000000);
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(-1, -1, 2015 /* TYPE_SECURE_SYSTEM_OVERLAY: above the dream */,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_FULLSCREEN
                            | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                    PixelFormat.TRANSLUCENT);
            try { app.getSystemService(WindowManager.class).addView(black, lp); window = black; }
            catch (Exception e) { android.util.Log.w(Sys.TAG, "fade overlay: " + e); }
            return black;
        }
    }
}
