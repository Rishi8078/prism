package local.prism;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Home Assistant on the screen, sent over the HA Android TV (ADB) integration:
 *   am broadcast -n local.prism/.Notice\$Show --es title T --es text X [--es image URL] [--es buttons "Yes,No" --es id ID] [--ei seconds N]
 * Without buttons it is a card at the top right that never takes focus (the app keeps playing and keeps the remote).
 * With buttons it is a question (Ask): the remote picks one and HA gets the event prism_answer {id, answer}.
 * image: any URL, or /api/camera_proxy/camera.x for a doorbell snapshot (fetched with the HA token).
 */
final class Notice {
    private Notice() {}

    public static class Show extends BroadcastReceiver {
        @Override public void onReceive(Context c, Intent i) {
            HA.prefs(c);   // picks up a new setup file (ha-setup.sh)
            if (i.getStringExtra("buttons") != null) {
                c.startActivity(new Intent(c, Ask.class).putExtras(i).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP));
                return;
            }
            WindowManager wm = c.getSystemService(WindowManager.class);
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(-2, -2, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE, PixelFormat.TRANSLUCENT);
            lp.gravity = Gravity.TOP | Gravity.END;
            lp.x = Home.apl(c, 60); lp.y = Home.apl(c, 32);
            View card = card(c, i, null);
            card.setAlpha(0f); card.setTranslationY(-Home.apl(c, 10));
            try { wm.addView(card, lp); } catch (Exception e) { android.util.Log.w(Sys.TAG, "notice: " + e); return; }
            card.animate().alpha(1).translationY(0).setDuration(240).start();
            card.postDelayed(() -> card.animate().alpha(0).setDuration(300).withEndAction(() -> {
                try { wm.removeView(card); } catch (Exception ignored) {}
            }).start(), i.getIntExtra("seconds", 10) * 1000L);
        }
    }

    /** A question: takes focus so the remote can answer. Closes by itself after `seconds` (default 60). */
    public static class Ask extends Activity {
        private final Handler h = new Handler(Looper.getMainLooper());

        @Override protected void onCreate(Bundle b) {
            super.onCreate(b);
            Clicks.hold();   // as CtrlAct: keep the app underneath from losing its focus when this closes
            show(getIntent());
        }

        @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); setIntent(i); show(i); }

        private void show(Intent i) {
            FrameLayout root = new FrameLayout(this);
            root.setBackgroundColor(0x59000000);
            String id = i.getStringExtra("id") == null ? "" : i.getStringExtra("id");
            View card = card(this, i, answer -> {
                new Thread(() -> { try { HA.answer(this, id, answer); } catch (Exception e) { android.util.Log.w(Sys.TAG, "answer: " + e); } }).start();
                finish();
            });
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER);
            root.addView(card, lp);
            setContentView(root);
            h.removeCallbacksAndMessages(null);
            h.postDelayed(this::finish, i.getIntExtra("seconds", 60) * 1000L);
        }

        @Override public boolean dispatchKeyEvent(KeyEvent e) { Clicks.play(this, e); return super.dispatchKeyEvent(e); }

        @Override protected void onDestroy() { h.removeCallbacksAndMessages(null); super.onDestroy(); Clicks.release(this); }
    }

    interface Answer { void answer(String a); }

    /** The card: title, text, an optional picture and, for a question, a row of buttons (first one focused). */
    static View card(Context c, Intent i, Answer ask) {
        LinearLayout v = new LinearLayout(c);
        v.setOrientation(LinearLayout.VERTICAL);
        int pad = Home.apl(c, 28);
        v.setPadding(pad, pad, pad, pad);
        v.setMinimumWidth(Home.apl(c, 480));
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0xF2363944, 0xF224262E});
        bg.setCornerRadius(Home.apl(c, 36)); bg.setStroke(Math.max(1, Home.apl(c, 1.5f)), 0x18FFFFFF);
        v.setBackground(bg);
        v.setElevation(Home.apl(c, 12));

        String title = i.getStringExtra("title"), text = i.getStringExtra("text"), image = i.getStringExtra("image");
        if (title != null) v.addView(label(c, title, 30, 0xFFFFFFFF, true));
        if (text != null) v.addView(label(c, text, 23, 0xC8FFFFFF, false));
        if (image != null) {
            ImageView img = new ImageView(c);
            img.setScaleType(ImageView.ScaleType.CENTER_CROP);
            GradientDrawable ib = new GradientDrawable(); ib.setColor(0x1FFFFFFF); ib.setCornerRadius(Home.apl(c, 20));
            img.setBackground(ib); img.setClipToOutline(true);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Home.apl(c, 640), Home.apl(c, 360));
            lp.topMargin = Home.apl(c, 18);
            v.addView(img, lp);
            Handler main = new Handler(Looper.getMainLooper());
            new Thread(() -> {
                try (java.io.InputStream in = HA.image(c, image)) {
                    Bitmap bm = BitmapFactory.decodeStream(in);
                    if (bm != null) main.post(() -> img.setImageBitmap(bm));
                } catch (Exception e) { android.util.Log.w(Sys.TAG, "notice image: " + e); }
            }).start();
        }
        if (ask != null) {
            LinearLayout row = new LinearLayout(c);
            LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(-2, -2); rl.topMargin = Home.apl(c, 22);
            v.addView(row, rl);
            for (String name : i.getStringExtra("buttons").split(",")) {
                String a = name.trim();
                TextView b = label(c, a, 24, 0xFFFFFFFF, true);
                b.setGravity(Gravity.CENTER);
                b.setPadding(Home.apl(c, 34), 0, Home.apl(c, 34), 0);
                StateListDrawable sl = new StateListDrawable();
                GradientDrawable f = new GradientDrawable(); f.setColor(0xFFF5F5F7); f.setCornerRadius(Home.apl(c, 32));
                GradientDrawable n = new GradientDrawable(); n.setColor(0x1FFFFFFF); n.setCornerRadius(Home.apl(c, 32));
                sl.addState(new int[]{android.R.attr.state_focused}, f); sl.addState(new int[]{}, n);
                b.setBackground(sl);
                b.setFocusable(true); b.setClickable(true);
                b.setOnFocusChangeListener((x, on) -> b.setTextColor(on ? 0xFF1C1C1E : 0xFFFFFFFF));
                b.setOnClickListener(x -> ask.answer(a));
                LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-2, Home.apl(c, 64));
                if (row.getChildCount() > 0) bl.leftMargin = Home.apl(c, 14);
                row.addView(b, bl);
            }
            if (row.getChildCount() > 0) row.getChildAt(0).post(() -> row.getChildAt(0).requestFocus());
        }
        return v;
    }

    private static TextView label(Context c, String s, float apl, int color, boolean medium) {
        TextView t = Ui.text(c, s, 10, color, medium);
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, Home.apl(c, apl));
        t.setMaxWidth(Home.apl(c, 640));
        return t;
    }
}
