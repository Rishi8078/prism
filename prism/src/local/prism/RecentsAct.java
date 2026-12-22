package local.prism;

import android.animation.ObjectAnimator;
import android.app.Activity;
import android.app.ActivityManager;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Recent apps, opened by holding Home (see Clicks); the firmware has none of its own.
 * Look and motion adapted from tvOS-Launcher's RecentAppsOverlay (github.com/techgenius1/tvOS-Launcher, Apache-2.0):
 * big 16:9 cards in a stacked deck, the focused one's name above it, and Close all at the end.
 * OK opens an app, Up closes it (task removed and app stopped, which frees its memory), Back returns.
 */
public class RecentsAct extends Activity {
    private static final PathInterpolator EASE = new PathInterpolator(0.22f, 1f, 0.36f, 1f);

    private static final class Item { int task; String pkg; Home.App app; }

    private LinearLayout row;
    private HorizontalScrollView scroll;
    private TextView hint, empty;
    private int cardW, cardH, scrollX, screenH;
    private float u;
    private ObjectAnimator scroller;

    private int px(float v) { return Math.round(v * u); }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Clicks.hold();   // see Clicks.hold: keeps the app underneath from losing its focus when this closes
        getWindow().setWindowAnimations(0);
        int screenW = getResources().getDisplayMetrics().widthPixels;
        screenH = getResources().getDisplayMetrics().heightPixels;
        u = screenW / 1920f;

        FrameLayout root = new FrameLayout(this);
        root.setClipChildren(false);
        Bitmap wall = Home.blurredWallpaper(this);   // the frosted home behind, darkened
        if (wall != null) {
            ImageView back = new ImageView(this);
            back.setScaleType(ImageView.ScaleType.CENTER_CROP);
            back.setImageBitmap(wall);
            back.setAlpha(0.88f);
            root.addView(back, new FrameLayout.LayoutParams(-1, -1));
        }
        View scrim = new View(this);
        scrim.setBackgroundColor(wall != null ? 0x94000000 : 0xF0000000);
        root.addView(scrim, new FrameLayout.LayoutParams(-1, -1));

        TextView title = label("Recent Apps", 40, 0xE6FFFFFF, true);
        FrameLayout.LayoutParams tl = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.START);
        tl.topMargin = px(68); tl.leftMargin = px(110);
        root.addView(title, tl);

        empty = label("No recent apps", 32, 0xB3FFFFFF, true);
        root.addView(empty, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));

        scroll = new HorizontalScrollView(this) {
            @Override protected int computeScrollDeltaToGetChildRectOnScreen(Rect r) { return 0; }   // scrollTo() below does it
        };
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.setClipChildren(false); scroll.setClipToPadding(false);
        row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setClipChildren(false); row.setClipToPadding(false);
        scroll.addView(row, new FrameLayout.LayoutParams(-2, -2));
        root.addView(scroll, new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER_VERTICAL));

        hint = label("Press ▲ on an app to close it", 26, 0x99FFFFFF, true);
        FrameLayout.LayoutParams hl = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        hl.bottomMargin = px(80);
        root.addView(hint, hl);

        cardW = Math.round(screenW * 0.44f); cardH = cardW * 9 / 16;
        int side = (screenW - cardW) / 2;
        scroll.setPadding(side, 0, side, 0);
        row.setPadding(0, px(144), 0, px(144));

        List<Item> items = items();
        for (Item it : items) row.addView(card(it));
        if (!items.isEmpty()) row.addView(closeAll());
        empty.setVisibility(items.isEmpty() ? View.VISIBLE : View.GONE);
        hint.setVisibility(items.isEmpty() ? View.GONE : View.VISIBLE);
        setContentView(root);

        // entrance: fade in, cards rise one after another
        root.setAlpha(0f);
        root.animate().alpha(1f).setDuration(220).setInterpolator(EASE).start();
        for (int i = 0; i < row.getChildCount(); i++) {
            View v = row.getChildAt(i);
            v.setTranslationY(px(140));
            v.animate().translationY(0).setStartDelay(i * 35L).setDuration(420).setInterpolator(new DecelerateInterpolator(1.8f)).start();
        }
        if (row.getChildCount() > 0) row.post(() -> row.getChildAt(0).requestFocus());
    }

    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        Clicks.play(this, e);
        if (e.getKeyCode() == KeyEvent.KEYCODE_BACK) { if (e.getAction() == KeyEvent.ACTION_UP) finish(); return true; }
        return super.dispatchKeyEvent(e);
    }

    @Override public void finish() { super.finish(); overridePendingTransition(0, android.R.anim.fade_out); }

    /** Apps with a task that Android hasn't killed yet (cached ones count: they still hold memory), newest first. */
    private List<Item> items() {
        ActivityManager am = getSystemService(ActivityManager.class);
        Map<String, Home.App> apps = Home.apps(this);
        Set<String> running = new HashSet<>(), seen = new HashSet<>();
        for (ActivityManager.RunningAppProcessInfo r : am.getRunningAppProcesses())
            if (r.pkgList != null) java.util.Collections.addAll(running, r.pkgList);
        List<Item> out = new ArrayList<>();
        for (ActivityManager.RecentTaskInfo t : am.getRecentTasks(24, ActivityManager.RECENT_IGNORE_UNAVAILABLE)) {
            if (t.baseIntent == null || t.baseIntent.getComponent() == null) continue;
            String pkg = t.baseIntent.getComponent().getPackageName();
            Home.App a = apps.get(pkg);   // only launchable apps: skips Prism, the home screens and system dialogs
            if (a == null || !running.contains(pkg) || !seen.add(pkg)) continue;
            Item it = new Item(); it.task = t.taskId; it.pkg = pkg; it.app = a;
            out.add(it);
        }
        return out;
    }

    // --- cards -------------------------------------------------------------------------------------

    private View card(Item it) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setFocusable(true); box.setClickable(true);
        box.setClipChildren(false); box.setClipToPadding(false);
        box.setTag(it);

        LinearLayout head = new LinearLayout(this);   // small artwork + name, shown for the focused card
        head.setGravity(Gravity.CENTER_VERTICAL);
        ImageView badge = new ImageView(this);
        badge.setImageBitmap(art(it.app, px(80) * 2, px(48) * 2));
        clip(badge, px(12));
        head.addView(badge, new LinearLayout.LayoutParams(px(80), px(48)));
        TextView name = label(it.app.label, 28, 0xFFFFFFFF, true);
        name.setSingleLine(); name.setEllipsize(TextUtils.TruncateAt.END); name.setAlpha(0f);
        LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(cardW - px(100), -2);
        nl.leftMargin = px(20);
        head.addView(name, nl);
        LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(-2, -2);
        hl.bottomMargin = px(24); hl.leftMargin = px(8);
        box.addView(head, hl);

        FrameLayout frame = new FrameLayout(this);
        frame.setClipChildren(false);
        int pad = px(144);
        ImageView shadow = new ImageView(this);
        shadow.setImageBitmap(shadow(pad));
        FrameLayout.LayoutParams sl = new FrameLayout.LayoutParams(cardW + 2 * pad, cardH + 2 * pad);
        sl.leftMargin = -pad; sl.topMargin = -pad;
        frame.addView(shadow, sl);
        ImageView art = new ImageView(this);
        art.setScaleType(ImageView.ScaleType.CENTER_CROP);
        art.setImageBitmap(art(it.app, 640, 360));
        clip(art, px(60));
        frame.addView(art, new FrameLayout.LayoutParams(cardW, cardH));
        box.addView(frame, new LinearLayout.LayoutParams(cardW, cardH));

        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-2, -2);
        bl.setMarginEnd(Math.round(cardW * -0.06f));   // cards overlap slightly, like a deck
        box.setLayoutParams(bl);

        box.setOnFocusChangeListener((v, has) -> { if (has) deck(v); });
        box.setOnClickListener(v -> open(it));
        box.setOnKeyListener((v, code, e) -> {
            if (e.getAction() != KeyEvent.ACTION_DOWN) return code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_MENU;
            int i = row.indexOfChild(v);
            switch (code) {
                case KeyEvent.KEYCODE_DPAD_LEFT: case KeyEvent.KEYCODE_DPAD_RIGHT:
                    int n = i + (code == KeyEvent.KEYCODE_DPAD_LEFT ? -1 : 1);
                    if (n >= 0 && n < row.getChildCount()) row.getChildAt(n).requestFocus();
                    return true;
                case KeyEvent.KEYCODE_DPAD_UP: case KeyEvent.KEYCODE_MENU:
                    if (e.getRepeatCount() == 0) close(v, true);
                    return true;
                case KeyEvent.KEYCODE_DPAD_DOWN: return true;
                default: return false;
            }
        });
        return box;
    }

    private View closeAll() {
        LinearLayout btn = new LinearLayout(this);
        btn.setOrientation(LinearLayout.VERTICAL);
        btn.setGravity(Gravity.CENTER_HORIZONTAL);
        btn.setFocusable(true); btn.setClickable(true);
        btn.setAlpha(0.7f);
        GradientDrawable disc = new GradientDrawable();
        disc.setShape(GradientDrawable.OVAL); disc.setColor(0x33FFFFFF); disc.setStroke(Math.max(1, px(2)), 0x59FFFFFF);
        TextView icon = Ui.icon(this, Ui.I_DELETE, 0, 0xFFFFFFFF);
        icon.setTextSize(TypedValue.COMPLEX_UNIT_PX, px(64));
        icon.setGravity(Gravity.CENTER);
        icon.setBackground(disc);
        btn.addView(icon, new LinearLayout.LayoutParams(px(168), px(168)));
        TextView l = label("Close all", 28, 0xFFFFFFFF, true);
        LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(-2, -2);
        ll.topMargin = px(24);
        btn.addView(l, ll);
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-2, -2);
        bl.topMargin = px(76);
        bl.setMarginStart(Math.round(cardW * 0.06f) + px(80));
        btn.setLayoutParams(bl);
        btn.setOnFocusChangeListener((v, has) -> {
            v.animate().scaleX(has ? 1.12f : 1f).scaleY(has ? 1.12f : 1f).alpha(has ? 1f : 0.7f).setDuration(220).start();
            disc.setColor(has ? 0xF2FFFFFF : 0x33FFFFFF);
            icon.setTextColor(has ? 0xFF1C1C1E : 0xFFFFFFFF);
            if (has) deck(v);
        });
        btn.setOnKeyListener((v, code, e) -> {
            if (e.getAction() != KeyEvent.ACTION_DOWN) return false;
            if (code == KeyEvent.KEYCODE_DPAD_LEFT) { int i = row.indexOfChild(v); if (i > 0) row.getChildAt(i - 1).requestFocus(); return true; }
            return code == KeyEvent.KEYCODE_DPAD_RIGHT || code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_DPAD_DOWN;
        });
        btn.setOnClickListener(v -> {
            int last = row.getChildCount() - 2;
            for (int i = last; i >= 0; i--) {
                View c = row.getChildAt(i);
                row.postDelayed(() -> close(c, false), (long) (last - i) * 70);
            }
        });
        return btn;
    }

    /** tvOS-Launcher's stacked deck: cards left of the focused one slide under it, only its name shows. */
    private void deck(View focused) {
        int at = row.indexOfChild(focused), n = row.getChildCount();
        boolean onClose = !(focused.getTag() instanceof Item);
        int anchor = onClose ? Math.max(0, n - 2) : at;
        for (int i = 0; i < n; i++) {
            View c = row.getChildAt(i);
            if (!(c.getTag() instanceof Item)) { c.animate().translationX(0).setDuration(380).setInterpolator(EASE).start(); continue; }
            int rel = i - anchor, d = Math.abs(rel);
            float x = rel < 0 ? (cardW + 0.06f * cardW) * d - (0.12f * d + 0.25f) * cardW : 0;
            c.setTranslationZ(((!onClose && d == 0) ? 40 : 20 - Math.min(9, d) * 2) * 2 * u);
            c.animate().translationX(x).alpha(1f).setDuration(380).setInterpolator(EASE).start();
            ((ViewGroup) ((ViewGroup) c).getChildAt(0)).getChildAt(1).setAlpha(!onClose && d == 0 ? 1f : 0f);
        }
        int step = cardW + Math.round(cardW * -0.06f), target;
        if (!onClose) target = Math.max(0, at * step);
        else {
            int left = at * step + Math.round(cardW * 0.06f) + px(80), w = focused.getWidth() > 0 ? focused.getWidth() : px(168);
            target = Math.max(0, left + w / 2 - scroll.getWidth() / 2 + scroll.getPaddingLeft());
        }
        if (scroller != null) scroller.cancel();
        scroller = ObjectAnimator.ofInt(scroll, "scrollX", scrollX, target);
        scroller.addUpdateListener(a -> scrollX = (Integer) a.getAnimatedValue());
        scroller.setDuration(380).setInterpolator(EASE);
        scroller.start();
    }

    private void open(Item it) {
        try { getSystemService(ActivityManager.class).moveTaskToFront(it.task, 0); }
        catch (Exception e) { Home.launch(this, it.app); }
        finish();
    }

    /** The card flies up and the app is closed: its task removed and the app stopped, so its memory is freed. */
    private void close(View card, boolean refocus) {
        if (!(card.getTag() instanceof Item)) return;
        Item it = (Item) card.getTag();
        card.setTag(null);
        try {
            Object atm = Class.forName("android.app.ActivityTaskManager").getMethod("getService").invoke(null);
            atm.getClass().getMethod("removeTask", int.class).invoke(atm, it.task);
        } catch (Exception e) { android.util.Log.w(Sys.TAG, "removeTask: " + e); }
        Sys.tryCall(getSystemService(ActivityManager.class), "forceStopPackage", it.pkg);
        card.animate().translationY(-screenH * 0.62f).alpha(0f).setStartDelay(0).setDuration(250)
                .setInterpolator(new AccelerateInterpolator(1.35f)).withEndAction(() -> {
                    int i = row.indexOfChild(card);
                    row.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
                    row.removeView(card);
                    row.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
                    boolean any = false;
                    for (int k = 0; k < row.getChildCount(); k++) any |= row.getChildAt(k).getTag() instanceof Item;
                    if (!any) {
                        row.removeAllViews();
                        hint.setVisibility(View.GONE);
                        empty.setAlpha(0f); empty.setVisibility(View.VISIBLE);
                        empty.animate().alpha(1f).setDuration(200).start();
                        row.postDelayed(this::finish, 1200);
                        return;
                    }
                    if (refocus) row.getChildAt(Math.max(0, Math.min(i, row.getChildCount() - 2))).requestFocus();
                    else if (row.getChildAt(0) != null && row.findFocus() == null) row.getChildAt(row.getChildCount() - 1).requestFocus();
                }).start();
    }

    // --- drawing helpers ---------------------------------------------------------------------------

    private TextView label(CharSequence s, float size, int color, boolean medium) {
        TextView t = Ui.text(this, s, 10, color, medium);
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, px(size));
        return t;
    }

    private static GradientDrawable round(int color, float radius, int stroke) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color); g.setCornerRadius(radius);
        if (stroke != 0) g.setStroke(1, stroke);
        return g;
    }

    private static void clip(View v, float r) {
        v.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View view, Outline o) { o.setRoundRect(0, 0, view.getWidth(), view.getHeight(), r); }
        });
        v.setClipToOutline(true);
    }

    private Bitmap shadowBmp;

    private Bitmap shadow(int pad) {
        if (shadowBmp != null) return shadowBmp;
        Bitmap b = Bitmap.createBitmap(cardW + 2 * pad, cardH + 2 * pad, Bitmap.Config.ARGB_8888);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(0x8C000000);
        p.setMaskFilter(new BlurMaskFilter(pad * 0.6f, BlurMaskFilter.Blur.NORMAL));
        float ox = pad * 0.18f, oy = pad * 0.12f;
        new Canvas(b).drawRoundRect(new RectF(pad + ox, pad + oy, pad + cardW - ox, pad + cardH + oy), px(44), px(44), p);
        return shadowBmp = b;
    }

    /** The app's TV banner, or its icon on a gradient of the icon's own colour. */
    private static Bitmap art(Home.App a, int w, int h) {
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(out);
        if (a.banner != null) { crop(cv, a.banner, w, h); return out; }
        float[] hsv = new float[3];
        Color.colorToHSV(dominant(a.icon), hsv);
        float sat = hsv[1] < 0.15f ? 0.12f : 0.72f;
        Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
        bg.setShader(new LinearGradient(0, 0, 0, h, Color.HSVToColor(new float[]{hsv[0], sat * 0.85f, 0.78f}),
                Color.HSVToColor(new float[]{(hsv[0] + 8) % 360, Math.min(1, sat * 1.1f), 0.42f}), Shader.TileMode.CLAMP));
        cv.drawRect(0, 0, w, h, bg);
        if (a.icon != null) {
            int s = Math.round(h * 0.46f);
            Rect old = a.icon.copyBounds();
            a.icon.setBounds((w - s) / 2, (h - s) / 2, (w + s) / 2, (h + s) / 2);
            a.icon.draw(cv);
            a.icon.setBounds(old);
        }
        return out;
    }

    private static void crop(Canvas cv, Drawable d, int w, int h) {
        int dw = d.getIntrinsicWidth() > 0 ? d.getIntrinsicWidth() : 16, dh = d.getIntrinsicHeight() > 0 ? d.getIntrinsicHeight() : 9;
        float s = Math.max((float) w / dw, (float) h / dh);
        int sw = Math.round(dw * s), sh = Math.round(dh * s), l = (w - sw) / 2, t = (h - sh) / 2;
        Rect old = d.copyBounds();
        d.setBounds(l, t, l + sw, t + sh); d.draw(cv); d.setBounds(old);
    }

    private static int dominant(Drawable d) {
        if (d == null) return 0xFF2C2C2E;
        Bitmap b = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888);
        Rect old = d.copyBounds();
        d.setBounds(0, 0, 16, 16); d.draw(new Canvas(b)); d.setBounds(old);
        long r = 0, g = 0, bl = 0, n = 0;
        for (int x = 0; x < 16; x++) for (int y = 0; y < 16; y++) {
            int p = b.getPixel(x, y);
            if (Color.alpha(p) < 128) continue;
            r += Color.red(p); g += Color.green(p); bl += Color.blue(p); n++;
        }
        return n == 0 ? 0xFF2C2C2E : Color.rgb((int) (r / n), (int) (g / n), (int) (bl / n));
    }

    @Override protected void onDestroy() { super.onDestroy(); Clicks.release(this); }
}
