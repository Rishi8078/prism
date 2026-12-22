package local.prism;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/**
 * Base for settings screens: a scrolling list of rows under a title.
 *
 * Screens that touch the picture or projection override {@link #snapshot()}. Any change then
 * starts a countdown: unless "Keep changes" is pressed within GUARD_SECONDS, everything is put
 * back. Leaving the screen without pressing Keep also reverts. This is the safety net for a
 * setting that blanks the image (it happened once with the User colour preset).
 */
abstract class Screen extends Activity {
    static final int GUARD_SECONDS = 20;

    LinearLayout list;
    final Handler h = new Handler(Looper.getMainLooper());
    private Runnable saved, pending;
    private int left;
    private Ui.Row keepRow;

    abstract String title();
    abstract void build();

    /** Returns a Runnable restoring the current state, or null if this screen needs no guard. */
    Runnable snapshot() { return null; }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(Ui.BG);
        sv.setFillViewport(true);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(Ui.dp(this, 120), Ui.dp(this, 28), Ui.dp(this, 120), Ui.dp(this, 28));
        list.setClipChildren(false); list.setClipToPadding(false);
        sv.addView(list);
        setContentView(sv);
        saved = snapshot();
        rebuild();
    }

    void rebuild() {
        int focused = list.indexOfChild(list.getFocusedChild());
        list.removeAllViews();
        TextView t = Ui.text(this, title(), Ui.HEADLINE_S, Ui.ON_SURFACE, false);
        t.setPadding(Ui.dp(this, 4), 0, 0, Ui.dp(this, 16));
        list.addView(t);
        if (pending != null) list.addView(keepRow(), lp());
        build();
        if (focused > 0 && focused < list.getChildCount()) list.getChildAt(focused).requestFocus();
        if (list.findFocus() == null)
            for (int i = 0; i < list.getChildCount(); i++) if (list.getChildAt(i).isFocusable()) { list.getChildAt(i).requestFocus(); break; }
    }

    Ui.Row add(Ui.Row r) { list.addView(r, lp()); return r; }

    LinearLayout.LayoutParams lp() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.bottomMargin = Ui.dp(this, 4);
        return p;
    }

    void section(String s) {
        TextView t = Ui.text(this, s, Ui.LABEL_M + 2, Ui.PRIMARY, true);
        t.setPadding(Ui.dp(this, 16), Ui.dp(this, 20), 0, Ui.dp(this, 8));
        list.addView(t);
    }

    void note(String s) {
        TextView t = Ui.text(this, s, Ui.BODY_S, Ui.ON_SURFACE_VARIANT, false);
        t.setPadding(Ui.dp(this, 16), Ui.dp(this, 6), 0, Ui.dp(this, 10));
        list.addView(t);
    }

    void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }

    // ---- change guard ---------------------------------------------------------------------

    /** Call after every picture/projection change. */
    void changed() {
        if (saved == null) return;
        if (pending == null) { pending = saved; list.addView(keepRow(), 1, lp()); }
        left = GUARD_SECONDS;
        h.removeCallbacks(ticker);
        updateKeep();
        h.postDelayed(ticker, 1000);
    }

    private Ui.Row keepRow() {
        if (keepRow == null) {
            keepRow = new Ui.Row(this, "Keep changes").icon(Ui.I_CHECK_CIRCLE).iconColor(Ui.TERTIARY).titleColor(Ui.TERTIARY);
            keepRow.onClick(this::keep);
        }
        if (keepRow.getParent() != null) ((ViewGroup) keepRow.getParent()).removeView(keepRow);
        return keepRow;
    }

    private void updateKeep() {
        if (keepRow != null) keepRow.sub("Not saved yet: everything reverts in " + left + " s unless you press OK here");
    }

    private final Runnable ticker = () -> {
        if (pending == null) return;
        if (--left <= 0) revertNow(); else { updateKeep(); h.postDelayed(this.ticker, 1000); }
    };

    private void keep() {
        pending = null;
        h.removeCallbacks(ticker);
        if (keepRow != null) list.removeView(keepRow);
        saved = snapshot();
        toast("Saved");
    }

    private void revertNow() {
        Runnable r = pending;
        pending = null;
        h.removeCallbacks(ticker);
        if (keepRow != null) list.removeView(keepRow);
        try { r.run(); } catch (Exception e) { android.util.Log.e("Prism", "revert failed", e); }
        toast("Changes reverted");
        rebuild();
    }

    /** Coming back from another screen (e.g. the keystone grid): the state it left is the new baseline. */
    @Override protected void onRestart() {
        super.onRestart();
        if (pending == null) { saved = snapshot(); rebuild(); }
    }

    @Override protected void onStop() {
        super.onStop();
        if (pending != null) revertNow();
    }
}
