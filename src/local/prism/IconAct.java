package local.prism;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Change an app's home-screen icon: the app's own banner, or a tvOS-style tile made from an icon, either the
 * app's App Store icon (assets/icons/<pkg>.jpg, bundled for popular apps) or its Android icon. The choice is
 * saved as files/icons/<pkg>.png, which Home.apps() uses in place of the banner.
 */
public class IconAct extends Activity {
    static final int W = 500, H = 300;   // twice the 250x150 tile
    private static final String[] STYLES = {"Colour", "Glass", "Large"};

    static File custom(Context c, String pkg) { return new File(new File(c.getFilesDir(), "icons"), pkg + ".png"); }

    /** The chosen icon, or null for the app's own. */
    static Drawable customBanner(Context c, String pkg) {
        File f = custom(c, pkg);
        return f.exists() ? new BitmapDrawable(c.getResources(), BitmapFactory.decodeFile(f.getPath())) : null;
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        String pkg = getIntent().getStringExtra("pkg");
        Home.App app = Home.apps(this).get(pkg);
        if (app == null) { finish(); return; }
        int u = Home.apl(this, 1);

        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(Home.apl(this, 110), Home.apl(this, 68), Home.apl(this, 60), 0);
        page.setBackgroundColor(0xFF0E0E12);
        TextView title = Ui.text(this, "Change icon", 10, 0xFFFFFFFF, true);
        title.setTextSize(TypedValue.COMPLEX_UNIT_PX, Home.apl(this, 48));
        page.addView(title);
        TextView sub = Ui.text(this, app.label, 10, 0x9EFFFFFF, false);
        sub.setTextSize(TypedValue.COMPLEX_UNIT_PX, Home.apl(this, 26));
        sub.setPadding(0, Home.apl(this, 6), 0, Home.apl(this, 40));
        page.addView(sub);

        GridLayout grid = new GridLayout(this);
        grid.setColumnCount(4);
        grid.setClipChildren(false); grid.setClipToPadding(false);
        page.setClipChildren(false);
        page.addView(grid);

        // the app's own banner first, then each source in each style
        add(grid, stripCustom(pkg, app), "Default", () -> { custom(this, pkg).delete(); finish(); });
        List<Object[]> sources = new ArrayList<>();
        Bitmap store = storeIcon(this, pkg);
        if (store != null) sources.add(new Object[]{"App Store", store});
        Bitmap own = drawableBitmap(app.icon);
        if (own != null) sources.add(new Object[]{"App icon", own});
        for (Object[] s : sources)
            for (int st = 0; st < STYLES.length; st++) {
                Bitmap tile = render((Bitmap) s[1], st);
                Home.App a = new Home.App();
                a.pkg = pkg; a.label = app.label; a.banner = new BitmapDrawable(getResources(), tile);
                add(grid, a, s[0] + " · " + STYLES[st], () -> { save(pkg, tile); finish(); });
            }
        setContentView(page);
        grid.post(() -> { if (grid.getChildCount() > 0) ((LinearLayout) grid.getChildAt(0)).getChildAt(0).requestFocus(); });
    }

    /** The app as it looks without a custom icon (Home.apps() already swapped one in). */
    private Home.App stripCustom(String pkg, Home.App app) {
        Home.App a = new Home.App();
        a.pkg = pkg; a.label = app.label; a.icon = app.icon;
        try {
            android.content.pm.PackageManager pm = getPackageManager();
            a.banner = pm.getApplicationBanner(pkg);
            if (a.banner == null && app.launch != null) a.banner = pm.getActivityBanner(app.launch);
        } catch (Exception ignored) { }
        if (pkg.equals("local.settingsshortcut"))
            try (java.io.InputStream in = getAssets().open("settings-tile.png")) { a.banner = Drawable.createFromStream(in, null); }
            catch (java.io.IOException ignored) { }
        return a;
    }

    private void add(GridLayout grid, Home.App a, String label, Runnable pick) {
        LinearLayout cell = new LinearLayout(this);
        cell.setOrientation(LinearLayout.VERTICAL);
        cell.setGravity(Gravity.CENTER_HORIZONTAL);
        cell.setClipChildren(false); cell.setClipToPadding(false);
        cell.addView(Home.tile(this, a, pick, null), new LinearLayout.LayoutParams(Home.apl(this, Home.TILE_W), Home.apl(this, Home.TILE_H)));
        TextView name = Ui.text(this, label, 10, 0xB3FFFFFF, false);
        name.setTextSize(TypedValue.COMPLEX_UNIT_PX, Home.apl(this, 22));
        name.setGravity(Gravity.CENTER);
        name.setPadding(0, Home.apl(this, 22), 0, Home.apl(this, 30));
        cell.addView(name);
        GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
        lp.width = Home.apl(this, Home.TILE_W + Home.GAP);
        grid.addView(cell, lp);
    }

    private void save(String pkg, Bitmap tile) {
        File f = custom(this, pkg);
        f.getParentFile().mkdirs();
        try (FileOutputStream out = new FileOutputStream(f)) { tile.compress(Bitmap.CompressFormat.PNG, 100, out); }
        catch (Exception e) { android.util.Log.w(Sys.TAG, "icon: " + e); }
    }

    // ---- making tiles ----

    static Bitmap storeIcon(Context c, String pkg) {
        try (java.io.InputStream in = c.getAssets().open("icons/" + pkg + ".jpg")) { return BitmapFactory.decodeStream(in); }
        catch (Exception e) { return null; }
    }

    static Bitmap drawableBitmap(Drawable d) {
        if (d == null) return null;
        Bitmap b = Bitmap.createBitmap(384, 384, Bitmap.Config.ARGB_8888);
        d.setBounds(0, 0, 384, 384);
        d.draw(new Canvas(b));
        return b;
    }

    /** The icon's background colour: the commonest colour on a ring just inside its edge (past any rounded frame). */
    static int edgeColour(Bitmap s) {
        int w = s.getWidth(), h = s.getHeight(), in = w * 12 / 100;
        java.util.Map<Integer, int[]> buckets = new java.util.HashMap<>();   // 4 bits a channel -> count, r, g, b sums
        for (int i = in; i < w - in; i += 2)
            for (int[] xy : new int[][]{{i, in}, {i, h - 1 - in}, {in, i * h / w}, {w - 1 - in, i * h / w}}) {
                int p = s.getPixel(xy[0], xy[1]);
                if ((p >>> 24) < 128) continue;
                int k = (p >> 4 & 0xF) | (p >> 8 & 0xF0) | (p >> 12 & 0xF00);
                int[] v = buckets.computeIfAbsent(k, x -> new int[4]);
                v[0]++; v[1] += (p >> 16) & 255; v[2] += (p >> 8) & 255; v[3] += p & 255;
            }
        int[] best = null;
        for (int[] v : buckets.values()) if (best == null || v[0] > best[0]) best = v;
        if (best == null) return 0xFF2A2A2E;
        return 0xFF000000 | (best[1] / best[0]) << 16 | (best[2] / best[0]) << 8 | (best[3] / best[0]);
    }

    static final int DARK = 0xFF1C1C1E;

    /** A light background (YouTube's, Chrome's white) turned dark: pixels near the background colour fade to DARK, the logo keeps its colours. */
    static Bitmap darkBackground(Bitmap src) {
        int bg = edgeColour(src);
        int br = (bg >> 16) & 255, bgG = (bg >> 8) & 255, bb = bg & 255;
        if (0.2126 * br + 0.7152 * bgG + 0.0722 * bb < 200) return src;   // already dark or coloured
        int w = src.getWidth(), h = src.getHeight();
        int[] px = new int[w * h];
        src.getPixels(px, 0, w, 0, 0, w, h);
        int dr = (DARK >> 16) & 255, dg = (DARK >> 8) & 255, db = DARK & 255;
        // only background connected to the edge: white inside a logo (YouTube's triangle) stays white
        boolean[] seen = new boolean[w * h];
        java.util.ArrayDeque<Integer> q = new java.util.ArrayDeque<>();
        for (int x = 0; x < w; x++) { q.add(x); q.add((h - 1) * w + x); }
        for (int y = 0; y < h; y++) { q.add(y * w); q.add(y * w + w - 1); }
        while (!q.isEmpty()) {
            int i = q.poll();
            if (seen[i]) continue;
            seen[i] = true;
            int c = px[i], r = (c >> 16) & 255, g = (c >> 8) & 255, b2 = c & 255;
            int d = Math.abs(r - br) + Math.abs(g - bgG) + Math.abs(b2 - bb);
            if (d > 114) continue;
            float t = Math.max(0, Math.min(1, (d - 24) / 90f));   // 0 = background, 1 = logo
            px[i] = 0xFF000000 | (int) (dr + (r - dr) * t) << 16 | (int) (dg + (g - dg) * t) << 8 | (int) (db + (b2 - db) * t);
            if (t < 1) {
                int x = i % w, y = i / w;
                if (x > 0) q.add(i - 1);
                if (x < w - 1) q.add(i + 1);
                if (y > 0) q.add(i - w);
                if (y < h - 1) q.add(i + w);
            }
        }
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888);
    }

    /** 0 Colour: the icon on its own colour. 1 Glass: the icon on a frosted copy of itself. 2 Large: the icon's middle, the tile's full height. */
    static Bitmap render(Bitmap src, int style) {
        Bitmap out = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        src = darkBackground(src);
        int bg = edgeColour(src);
        c.drawColor(bg);
        if (style == 1) {
            Bitmap blur = Glass.blur(src);
            float s = Math.max(W / (float) blur.getWidth(), H / (float) blur.getHeight()) * 1.3f;
            float bw = blur.getWidth() * s, bh = blur.getHeight() * s;
            c.drawBitmap(blur, null, new RectF((W - bw) / 2, (H - bh) / 2, (W + bw) / 2, (H + bh) / 2), p);
            c.drawColor(0x33000000);
        }
        if (style == 2) {   // trim the outer 12% (rounded frames) and fill the height
            int in = src.getWidth() * 12 / 100;
            android.graphics.Rect from = new android.graphics.Rect(in, in, src.getWidth() - in, src.getHeight() - in);
            // on a layer whose left and right sides fade out, so the square melts into the background
            int layer = c.saveLayer(0, 0, W, H, null);
            c.drawBitmap(src, from, new RectF((W - H) / 2f, 0, (W + H) / 2f, H), p);
            Paint fade = new Paint();
            fade.setShader(new android.graphics.LinearGradient((W - H) / 2f, 0, (W + H) / 2f, 0,
                    new int[]{0, 0xFF000000, 0xFF000000, 0}, new float[]{0, 0.1f, 0.9f, 1}, android.graphics.Shader.TileMode.CLAMP));
            fade.setXfermode(new android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST_IN));
            c.drawRect(0, 0, W, H, fade);
            c.restoreToCount(layer);
            return out;
        }
        float size = H * (style == 1 ? 0.62f : 0.70f), r = size * 0.225f;
        RectF dst = new RectF((W - size) / 2, (H - size) / 2, (W + size) / 2, (H + size) / 2);
        if (style == 1) {   // soft shadow under the glass icon
            Paint sh = new Paint(Paint.ANTI_ALIAS_FLAG);
            sh.setColor(0x66000000);
            sh.setMaskFilter(new android.graphics.BlurMaskFilter(18, android.graphics.BlurMaskFilter.Blur.NORMAL));
            RectF s = new RectF(dst); s.offset(0, 8);
            c.drawRoundRect(s, r, r, sh);
        }
        c.save();
        Path clip = new Path();
        clip.addRoundRect(dst, r, r, Path.Direction.CW);
        c.clipPath(clip);
        c.drawBitmap(src, null, dst, p);
        c.restore();
        return out;
    }
}
