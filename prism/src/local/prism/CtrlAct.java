package local.prism;

import android.app.Activity;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.view.KeyEvent;

/**
 * The Control Centre (Panel), opened by the remote's Settings key: the firmware's PhoneWindowManager.startSettings()
 * opens persist.sys.settings_package/_class, which point here. Pressing the key again sends Menu, which closes it.
 */
public class CtrlAct extends Activity {
    private Panel panel;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Clicks.hold();   // see Clicks.hold: keeps the app underneath from losing its focus when this closes
        getWindow().setWindowAnimations(0);   // the panel animates itself
        Bitmap shot = backdrop();   // before this window is drawn: the app underneath
        panel = new Panel(this, () -> { finish(); overridePendingTransition(0, 0); });
        setContentView(panel);
        panel.post(() -> panel.show(shot));
    }

    /**
     * A blurred screenshot for the frosted backdrop, as tvOS-Launcher does; none while something plays (it would
     * freeze the picture) or when the capture is black (protected video). SurfaceControl.screenshot is hidden API;
     * Prism is platform-signed with READ_FRAME_BUFFER.
     */
    private Bitmap backdrop() {
        if (getSystemService(android.media.AudioManager.class).isMusicActive()) return null;
        try {
            android.util.DisplayMetrics m = new android.util.DisplayMetrics();
            getWindowManager().getDefaultDisplay().getRealMetrics(m);
            Bitmap hw = (Bitmap) Class.forName("android.view.SurfaceControl")
                    .getMethod("screenshot", android.graphics.Rect.class, int.class, int.class, int.class)
                    .invoke(null, new android.graphics.Rect(), m.widthPixels / 2, m.heightPixels / 2, 0);
            if (hw == null) return null;
            Bitmap blurred = Glass.blur(hw.copy(Bitmap.Config.ARGB_8888, false));
            return dark(blurred) ? null : blurred;
        } catch (Throwable t) { android.util.Log.w(Sys.TAG, "screenshot: " + t); return null; }
    }

    private static boolean dark(Bitmap b) {
        long sum = 0; int n = 0;
        for (int y = 0; y < b.getHeight(); y += 8) for (int x = 0; x < b.getWidth(); x += 8) {
            int p = b.getPixel(x, y); sum += ((p >> 16) & 0xff) + ((p >> 8) & 0xff) + (p & 0xff); n++;
        }
        return n == 0 || sum / (3L * n) < 8;
    }

    @Override public boolean onKeyDown(int code, KeyEvent e) {
        if (code == KeyEvent.KEYCODE_MENU || code == KeyEvent.KEYCODE_SETTINGS) { if (e.getRepeatCount() == 0) panel.close(); return true; }
        return super.onKeyDown(code, e);
    }

    @Override public void onBackPressed() { panel.close(); }

    @Override public boolean dispatchKeyEvent(KeyEvent e) { Clicks.play(this, e); return super.dispatchKeyEvent(e); }

    @Override protected void onDestroy() { super.onDestroy(); Clicks.release(this); }
}
