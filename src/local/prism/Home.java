package local.prism;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.graphics.BitmapFactory;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.ScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextClock;
import android.widget.TextView;

import java.io.File;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Home screen, laid out like APL Launcher / tvOS (github.com/Knikt/APL-Launcher, MIT): top bar, a glass dock
 * of up to six favourites at 72% of the screen height, and every other app in a grid below it.
 */
public class Home extends Activity {
    static final String PREFS = "prism", FAV = "favourites";
    static final String[] DEFAULT_FAVS = {"org.smarttube.stable", "org.jellyfin.androidtv", "org.videolan.vlc", "com.spotify.tv.android"};

    private LinearLayout favRow;
    private GridLayout grid;
    private ScrollView scroll;
    private FrameLayout root;
    private android.animation.ObjectAnimator slide;
    private android.graphics.drawable.Drawable wallBg, gridBg;
    private LinearLayout weather;
    private TextView wIcon, wTemp;
    private Glass glass;

    static final class App {
        String pkg; CharSequence label; Drawable banner, icon; Intent launch; int symbol;
    }

    /** Every launchable app (TV launcher entries first), keyed by package. */
    static Map<String, App> apps(Context c) {
        PackageManager pm = c.getPackageManager();
        Map<String, App> out = new LinkedHashMap<>();
        for (String cat : new String[]{Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER}) {
            Intent q = new Intent(Intent.ACTION_MAIN).addCategory(cat);
            for (ResolveInfo ri : pm.queryIntentActivities(q, 0)) {
                String pkg = ri.activityInfo.packageName;
                if (out.containsKey(pkg) || pkg.equals(c.getPackageName())) continue;
                App a = new App();
                a.pkg = pkg;
                a.label = ri.loadLabel(pm);
                a.banner = ri.activityInfo.loadBanner(pm);
                if (a.banner == null) a.banner = ri.activityInfo.applicationInfo.loadBanner(pm);
                a.icon = ri.loadIcon(pm);
                if (pkg.equals("local.settingsshortcut"))   // opens Android Settings; its wrench banner is old; APL's tvOS-style tile instead (MIT)
                    try (java.io.InputStream in = c.getAssets().open("settings-tile.png")) { a.banner = Drawable.createFromStream(in, null); }
                    catch (java.io.IOException ignored) { }
                Drawable mine = IconAct.customBanner(c, pkg);   // chosen in Change icon
                if (mine != null) a.banner = mine;
                a.launch = new Intent(Intent.ACTION_MAIN).addCategory(cat)
                        .setClassName(pkg, ri.activityInfo.name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
                out.put(pkg, a);
            }
        }
        return out;
    }

    static List<String> favourites(Context c) {
        SharedPreferences p = c.getSharedPreferences(PREFS, MODE_PRIVATE);
        if (!p.contains(FAV)) {
            List<String> d = new ArrayList<>();
            Map<String, App> all = apps(c);
            for (String s : DEFAULT_FAVS) if (all.containsKey(s)) d.add(s);
            saveFavourites(c, d);
            return d;
        }
        String s = p.getString(FAV, "");
        return s.isEmpty() ? new ArrayList<>() : new ArrayList<>(Arrays.asList(s.split(",")));
    }

    static void saveFavourites(Context c, List<String> f) {
        c.getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString(FAV, TextUtils.join(",", f)).apply();
    }

    /** Apps hidden from the home grid and dock (still found by Search and in Settings > Apps). */
    static java.util.Set<String> hidden(Context c) {
        String s = c.getSharedPreferences(PREFS, MODE_PRIVATE).getString("hidden", "");
        return s.isEmpty() ? new java.util.HashSet<>() : new java.util.HashSet<>(Arrays.asList(s.split(",")));
    }

    static void setHidden(Context c, String pkg, boolean hide) {
        java.util.Set<String> h = hidden(c);
        if (hide) h.add(pkg); else h.remove(pkg);
        c.getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString("hidden", TextUtils.join(",", h)).apply();
        if (hide) { List<String> f = favourites(c); if (f.remove(pkg)) saveFavourites(c, f); }
    }

    static void launch(Context c, App a) {
        try { c.startActivity(a.launch); } catch (Exception e) { android.widget.Toast.makeText(c, "Can't open " + a.label, android.widget.Toast.LENGTH_SHORT).show(); }
    }

    /** A 5:3 app tile showing the TV banner, or the icon and name when the app has no banner. Focus lifts it (tvOS). */
    static View tile(Context c, App a, Runnable onClick, Runnable onMenu) {
        FrameLayout f = new FrameLayout(c);
        f.setFocusable(true); f.setClickable(true);
        f.setClipToOutline(true);
        GradientDrawable sheen = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{0x4DFFFFFF, 0x0FFFFFFF, 0x00FFFFFF});
        sheen.setCornerRadius(apl(c, RADIUS));
        android.graphics.drawable.StateListDrawable fg = new android.graphics.drawable.StateListDrawable();
        fg.addState(new int[]{android.R.attr.state_focused}, sheen);
        f.setForeground(fg);
        if (a.banner != null) {
            f.setBackground(Ui.round(c, 0xFF2A2A2E, apl(c, RADIUS) / c.getResources().getDisplayMetrics().density));
            ImageView iv = new ImageView(c);
            iv.setImageDrawable(a.banner);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            f.addView(iv, new FrameLayout.LayoutParams(-1, -1));
        } else if (a.symbol != 0) {
            LinearLayout col = new LinearLayout(c);
            col.setOrientation(LinearLayout.VERTICAL); col.setGravity(Gravity.CENTER);
            GradientDrawable idle = Ui.round(c, 0x26FFFFFF, apl(c, RADIUS) / c.getResources().getDisplayMetrics().density); idle.setStroke(Ui.dp(c, 1), 0x40FFFFFF);
            f.setBackground(idle);
            col.addView(Ui.icon(c, a.symbol, 28, 0xFFFFFFFF));
            TextView t = Ui.text(c, a.label, Ui.BODY_M, 0xFFFFFFFF, true);
            t.setPadding(0, Ui.dp(c, 4), 0, 0); t.setGravity(Gravity.CENTER);
            col.addView(t);
            f.addView(col, new FrameLayout.LayoutParams(-1, -1));
        } else {
            f.setBackground(Ui.round(c, 0xFF2A2A2E, apl(c, RADIUS) / c.getResources().getDisplayMetrics().density));
            LinearLayout col = new LinearLayout(c);
            col.setOrientation(LinearLayout.VERTICAL); col.setGravity(Gravity.CENTER);
            ImageView iv = new ImageView(c);
            iv.setImageDrawable(a.icon);
            col.addView(iv, new LinearLayout.LayoutParams(Ui.dp(c, 36), Ui.dp(c, 36)));
            TextView t = Ui.text(c, a.label, Ui.BODY_M, 0xFFFFFFFF, false);
            t.setSingleLine(); t.setEllipsize(TextUtils.TruncateAt.END); t.setPadding(Ui.dp(c, 8), Ui.dp(c, 6), Ui.dp(c, 8), 0);
            col.addView(t);
            f.addView(col, new FrameLayout.LayoutParams(-1, -1));
        }
        f.setContentDescription(a.label);
        android.view.animation.Interpolator spring = new android.view.animation.OvershootInterpolator(1.3f);
        f.setOnFocusChangeListener((v, has) -> {
            v.animate().scaleX(has ? 1.2f : 1f).scaleY(has ? 1.2f : 1f).setDuration(200).setInterpolator(spring).start();
            v.setElevation(has ? Ui.dp(c, 16) : Ui.dp(c, 2));
            v.setTranslationZ(has ? 1 : 0);
        });
        f.setElevation(Ui.dp(c, 2));
        f.setOnClickListener(v -> onClick.run());
        if (onMenu != null) {
            f.setOnLongClickListener(v -> { onMenu.run(); return true; });
            f.setOnKeyListener((v, code, e) -> {
                if (code == KeyEvent.KEYCODE_MENU && e.getAction() == KeyEvent.ACTION_UP) { onMenu.run(); return true; }
                return false;
            });
        }
        return f;
    }

    // APL Launcher's sizes in 1080p pixels (apl() scales them to the screen): 250x150 tiles 50 apart,
    // dock 1836x225 at y=783 with 43/37 px padding, grid starting at y=1052.
    static final int MAX_FAV = 6, TILE_W = 250, TILE_H = 150, GAP = 50, EDGE = 42, RADIUS = 20;

    static int apl(Context c, float px) { return Math.round(px * c.getResources().getDisplayMetrics().widthPixels / 1920f); }

    static LinearLayout.LayoutParams tileLp(Context c) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(apl(c, TILE_W), apl(c, TILE_H));
        p.rightMargin = apl(c, GAP);
        return p;
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        // Home places the page itself, as APL does (launcher.js layout()): the ScrollView's own key scrolling
        // and scroll-to-focus are turned off.
        scroll = new ScrollView(this) {
            @Override public boolean executeKeyEvent(KeyEvent e) { return false; }
            @Override protected int computeScrollDeltaToGetChildRectOnScreen(android.graphics.Rect r) { return 0; }
        };
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setSmoothScrollingEnabled(true);
        shownWallGen = wallGen;
        Bitmap wall = wallpaper(this), blur = blurredWallpaper(this);
        wallBg = wall != null ? new android.graphics.drawable.BitmapDrawable(getResources(), wall)
                : new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{Ui.NEUTRAL2[Ui.T800], Ui.BG, Ui.BG});
        gridBg = blur == null ? new android.graphics.drawable.ColorDrawable(Ui.BG) : new android.graphics.drawable.LayerDrawable(new Drawable[]{
                new android.graphics.drawable.BitmapDrawable(getResources(), blur), new android.graphics.drawable.ColorDrawable(0x52040510)});
        root = new FrameLayout(this);
        root.setBackground(wallBg);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        int edge = apl(this, EDGE);
        col.setPadding(edge, 0, edge, apl(this, 1080));   // room to slide the dock up even with one grid row
        col.setClipChildren(false); col.setClipToPadding(false);

        FrameLayout header = new FrameLayout(this);
        header.setClipChildren(false); header.setClipToPadding(false);   // pushes the dock down to 72% of the screen
        View bar = topBarView = topBar();
        bar.setPadding(0, apl(this, 50), apl(this, 15), 0);   // search 42 px from the left, status 57 px from the right
        header.addView(bar, new FrameLayout.LayoutParams(-1, -2));
        col.addView(header, new LinearLayout.LayoutParams(-1, apl(this, 783)));

        glass = new Glass(this, blur, root);
        glass.setPadding(apl(this, 43), apl(this, 37), 0, apl(this, 38));
        favRow = new LinearLayout(this);
        favRow.setClipChildren(false); favRow.setClipToPadding(false);
        glass.addView(favRow);
        col.addView(glass, new LinearLayout.LayoutParams(-1, -2));

        grid = new GridLayout(this);
        grid.setColumnCount(MAX_FAV);
        grid.setClipChildren(false); grid.setClipToPadding(false);
        grid.setPadding(apl(this, 43 - GAP / 2), apl(this, 44), 0, 0);   // cells are tile + gap wide, tile centred
        col.addView(grid);

        scroll.addView(col);
        scroll.setOnScrollChangeListener((v, x, y, ox, oy) -> glass.invalidate());   // keep the frosted copy lined up
        // tvOS: the wallpaper frosts while browsing the grid; back on the dock, the page returns to the top.
        scroll.getViewTreeObserver().addOnGlobalFocusChangeListener((old, now) -> {
            if (menuLayer != null) return;   // focus is in the options popover: keep the page where it is
            boolean inGrid = now != null && now.getParent() != null && now.getParent().getParent() == grid;
            root.setBackground(inGrid ? gridBg : wallBg);
            setHeroShown(!inGrid && !shelfItems.isEmpty());
            // APL: in the grid the dock rises to y=64 and stays; lower rows scroll only past y=850 (1080 - tile - name).
            int y = 0;
            if (inGrid) {
                View cell = (View) now.getParent();
                y = Math.max(apl(this, 783 - 64), grid.getTop() + cell.getTop() - apl(this, 1080 - (TILE_H + 80)));
            }
            if (slide != null) slide.cancel();
            slide = android.animation.ObjectAnimator.ofInt(scroll, "scrollY", y).setDuration(200);
            slide.setInterpolator(new android.view.animation.DecelerateInterpolator(2f));
            slide.start();
        });
        heroBack = heroImage(); heroFront = heroImage();
        root.addView(heroBack); root.addView(heroFront);
        root.addView(scroll, new FrameLayout.LayoutParams(-1, -1));
        buildHero();
        setContentView(root);
        if (!started && (android.os.SystemClock.elapsedRealtime() < 5 * 60_000 || "1".equals(Sys.prop("debug.prism.unblur", "")))) unblurIn();
        started = true;

        IntentFilter f = new IntentFilter();
        f.addAction(Intent.ACTION_PACKAGE_ADDED); f.addAction(Intent.ACTION_PACKAGE_REMOVED); f.addAction(Intent.ACTION_PACKAGE_CHANGED);
        f.addDataScheme("package");
        registerReceiver(pkgs, f);
    }

    /** Top bar as in APL: a round search button on the left; on the right a glass pill with Wi-Fi, the time and Settings. */
    private View topBar() {
        FrameLayout bar = new FrameLayout(this);
        int h = apl(this, 60);
        bar.setClipChildren(false); bar.setClipToPadding(false);   // focused buttons grow past their box
        TextView search = searchBtn = roundButton(Ui.I_SEARCH, "Search", 32, 0xAD1A1C24, () -> startActivity(new Intent(this, SearchAct.class)));
        bar.addView(search, new FrameLayout.LayoutParams(h, h, Gravity.START | Gravity.TOP));

        LinearLayout pill = new LinearLayout(this);
        pill.setGravity(Gravity.CENTER_VERTICAL);
        pill.setPadding(apl(this, 24), 0, apl(this, 24), 0);
        GradientDrawable glass = new GradientDrawable();
        glass.setColor(0x7328282E); glass.setCornerRadius(h / 2f); glass.setStroke(Math.max(1, apl(this, 1)), 0x14FFFFFF);
        pill.setBackground(glass);
        // weather before the clock, as in APL (.status__weather): its sky and temperature at the clock's size
        weather = new LinearLayout(this);
        weather.setGravity(Gravity.CENTER_VERTICAL);
        weather.setVisibility(View.GONE);
        wIcon = Ui.icon(this, Ui.I_CLOUD, 10, 0xF2FFFFFF);
        wIcon.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, apl(this, 28));
        wTemp = Ui.text(this, "", 10, 0xF2FFFFFF, true);
        wTemp.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, apl(this, 24));
        weather.addView(wIcon);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-2, -2); tlp.leftMargin = apl(this, 6);
        weather.addView(wTemp, tlp);
        LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(-2, -2); wlp.rightMargin = apl(this, 14);
        pill.addView(weather, wlp);
        TextClock clock = new TextClock(this);
        clock.setFormat24Hour("HH:mm"); clock.setFormat12Hour("h:mm");
        clock.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, apl(this, 24)); clock.setTextColor(0xF2FFFFFF);
        clock.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
        pill.addView(clock);
        bar.addView(pill, new FrameLayout.LayoutParams(-2, h, Gravity.END | Gravity.TOP));
        return bar;
    }

    /** A round icon button: white with a dark icon when focused (tvOS), else the given background. */
    private TextView roundButton(int icon, String name, int iconPx, int idle, Runnable r) {
        TextView v = Ui.icon(this, icon, 10, 0xE6FFFFFF);
        v.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, apl(this, iconPx));
        v.setGravity(Gravity.CENTER);
        v.setFocusable(true); v.setClickable(true);
        android.graphics.drawable.StateListDrawable sl = new android.graphics.drawable.StateListDrawable();
        GradientDrawable on = new GradientDrawable(); on.setShape(GradientDrawable.OVAL); on.setColor(0xFFFFFFFF);
        GradientDrawable off = new GradientDrawable(); off.setShape(GradientDrawable.OVAL); off.setColor(idle);
        sl.addState(new int[]{android.R.attr.state_focused}, on);
        sl.addState(new int[]{}, off);
        v.setBackground(sl);
        v.setContentDescription(name);
        v.setOnClickListener(x -> r.run());
        android.view.animation.Interpolator spring = new android.view.animation.OvershootInterpolator(1.3f);
        v.setOnFocusChangeListener((x, f) -> {
            v.setTextColor(f ? 0xFF1D1D1F : 0xE6FFFFFF);
            x.animate().scaleX(f ? 1.12f : 1f).scaleY(f ? 1.12f : 1f).setDuration(200).setInterpolator(spring).start();
        });
        return v;
    }

    private void showWeather() {
        if (Weather.city(this).isEmpty()) { weather.setVisibility(View.GONE); return; }
        Weather.load(this, (icon, temp) -> {
            Ui.setIcon(wIcon, icon); wTemp.setText(temp);
            weather.setVisibility(View.VISIBLE);
        });
    }

    /** The system wallpaper, centre-cropped to the screen, or null. */
    private static Bitmap wall, wallBlur;

    static synchronized Bitmap wallpaper(Context c) {
        if (wall != null) return wall;
        try {
            android.app.WallpaperManager wm = android.app.WallpaperManager.getInstance(c);
            java.io.File f = WallpaperAct.chosen(c);   // picked in Settings > Wallpaper
            Drawable d = f.exists() ? new android.graphics.drawable.BitmapDrawable(c.getResources(), android.graphics.BitmapFactory.decodeFile(f.getPath()))
                    : wm.getWallpaperFile(android.app.WallpaperManager.FLAG_SYSTEM) != null ? wm.getDrawable() : null;
            if (d instanceof android.graphics.drawable.BitmapDrawable && ((android.graphics.drawable.BitmapDrawable) d).getBitmap() == null) d = null;
            if (!(d instanceof android.graphics.drawable.BitmapDrawable)) {
                // Nothing picked and no system wallpaper: the first bundled one (assets/wallpapers/).
                String[] own = c.getAssets().list("wallpapers");
                java.util.Arrays.sort(own);
                try (java.io.InputStream in = c.getAssets().open("wallpapers/" + own[0])) {
                    d = new android.graphics.drawable.BitmapDrawable(c.getResources(), android.graphics.BitmapFactory.decodeStream(in));
                }
            }
            if (!(d instanceof android.graphics.drawable.BitmapDrawable)) return null;
            Bitmap src = ((android.graphics.drawable.BitmapDrawable) d).getBitmap();
            android.util.DisplayMetrics m = c.getResources().getDisplayMetrics();
            int sw = m.widthPixels, sh = m.heightPixels;
            float scale = Math.max(sw / (float) src.getWidth(), sh / (float) src.getHeight());
            int cw = Math.round(sw / scale), ch = Math.round(sh / scale);
            Bitmap crop = Bitmap.createBitmap(src, (src.getWidth() - cw) / 2, (src.getHeight() - ch) / 2, cw, ch);
            return wall = Bitmap.createScaledBitmap(crop, sw, sh, true);
        } catch (Exception e) { android.util.Log.w(Sys.TAG, "wallpaper: " + e); return null; }
    }

    private static int wallGen;
    private int shownWallGen;

    /** Settings > Wallpaper picked a new one: drop the cached bitmaps; Home rebuilds on its next resume. */
    static synchronized void wallpaperChanged() { wall = null; wallBlur = null; wallGen++; }

    /** The wallpaper, blurred (a quarter of screen size; draw it stretched), or null. */
    static synchronized Bitmap blurredWallpaper(Context c) {
        if (wallBlur == null && wallpaper(c) != null) wallBlur = Glass.blur(wall);
        return wallBlur;
    }


    private final BroadcastReceiver pkgs = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            refresh();
            for (int ms : new int[]{3000, 15000}) favRow.postDelayed(() -> Clicks.ensureRunning(Home.this), ms);   // installs can switch the click service off
        }
    };

    private static boolean started;   // once per boot: Prism's process starts with the system

    /**
     * Startup, after the boot animation: its last frame (assets/bootend.png) fades into a heavily frosted home,
     * then a lightly frosted one, then the sharp page (two blur levels read as a focus pull, not a cross-fade),
     * while the page zooms in slightly (0.94 to 1). The tvOS click (assets/click.ogg) marks the start.
     */
    private void unblurIn() {
        FrameLayout veil = new FrameLayout(this);
        android.widget.ImageView light = img(), heavy = img(), end = img();
        Bitmap wb = blurredWallpaper(this);
        if (wb != null) { light.setImageBitmap(wb); heavy.setImageBitmap(wb); } else veil.setBackgroundColor(Ui.BG);
        try (java.io.InputStream in = getAssets().open("bootend.png")) { end.setImageBitmap(android.graphics.BitmapFactory.decodeStream(in)); }
        catch (java.io.IOException e) { end.setImageDrawable(null); }
        veil.addView(light); veil.addView(heavy); veil.addView(end);
        addContentView(veil, new ViewGroup.LayoutParams(-1, -1));
        if (wb != null) getWindow().setBackgroundDrawable(new android.graphics.drawable.BitmapDrawable(getResources(), wb));   // behind the zooming page's edges
        root.setScaleX(0.94f); root.setScaleY(0.94f);
        root.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
            @Override public boolean onPreDraw() {   // frosted shots of the real page: dock, apps and all
                root.getViewTreeObserver().removeOnPreDrawListener(this);
                if (root.getWidth() == 0) return true;
                Bitmap shot = Bitmap.createBitmap(root.getWidth() / 2, root.getHeight() / 2, Bitmap.Config.ARGB_8888);
                android.graphics.Canvas cv = new android.graphics.Canvas(shot);
                cv.scale(0.5f, 0.5f);
                root.draw(cv);
                heavy.setImageBitmap(Glass.blur(shot));
                light.setImageBitmap(Bitmap.createScaledBitmap(Bitmap.createScaledBitmap(shot, shot.getWidth() / 6, shot.getHeight() / 6, true),
                        shot.getWidth(), shot.getHeight(), true));
                return true;
            }
        });
        long until = android.os.SystemClock.uptimeMillis() + 30_000;
        Runnable[] wait = new Runnable[1];
        wait[0] = () -> {   // the boot video draws over every window: start once it has stopped
            if (!"stopped".equals(Sys.prop("init.svc.bootanim", "stopped")) && android.os.SystemClock.uptimeMillis() < until) {
                veil.postDelayed(wait[0], 100); return;
            }
            if (Clicks.enabled(this)) click();
            android.view.animation.Interpolator out = new android.view.animation.DecelerateInterpolator(1.8f);
            android.view.animation.Interpolator inOut = new android.view.animation.AccelerateDecelerateInterpolator();
            // the black screen the Welcome animation ends on gives way to the frosted page, which pulls into focus over ~3 s
            end.animate().alpha(0f).setDuration(500).setInterpolator(inOut).start();
            heavy.animate().alpha(0f).setStartDelay(300).setDuration(1200).setInterpolator(out).start();
            light.animate().alpha(0f).setStartDelay(1000).setDuration(1800).setInterpolator(out)
                    .withEndAction(() -> ((ViewGroup) veil.getParent()).removeView(veil)).start();
            root.animate().scaleX(1f).scaleY(1f).setDuration(3000).setInterpolator(out).start();
        };
        veil.post(wait[0]);
    }

    private android.widget.ImageView img() {
        android.widget.ImageView v = new android.widget.ImageView(this);
        v.setScaleType(android.widget.ImageView.ScaleType.FIT_XY);
        v.setLayoutParams(new FrameLayout.LayoutParams(-1, -1));
        return v;
    }

    private void click() {
        try (android.content.res.AssetFileDescriptor fd = getAssets().openFd("click.ogg")) {
            android.media.MediaPlayer mp = new android.media.MediaPlayer();
            mp.setAudioAttributes(new android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION).build());
            mp.setDataSource(fd.getFileDescriptor(), fd.getStartOffset(), fd.getLength());
            mp.setVolume(0.6f, 0.6f);
            mp.setOnCompletionListener(android.media.MediaPlayer::release);
            mp.prepare(); mp.start();
        } catch (Exception e) { android.util.Log.w(Sys.TAG, "startup click: " + e); }
    }

    @Override protected void onResume() { super.onResume(); if (shownWallGen != wallGen) { recreate(); return; } refresh(); showWeather(); Clicks.watch(this); Watching.start(this); Watching.changed = this::showShelf; showShelf(); }

    @Override protected void onPause() { super.onPause(); Watching.changed = null; }

    @Override protected void onDestroy() { super.onDestroy(); unregisterReceiver(pkgs); }

    /** Back in the grid returns to the dock; on the dock, home stays home. */
    @Override public void onBackPressed() {
        View v = getCurrentFocus();
        if (v != null && v.getParent() != null && v.getParent().getParent() == grid && favRow.getChildCount() > 0)
            favRow.getChildAt(0).requestFocus();
    }

    void refresh() {
        View before = getCurrentFocus();   // rebuilding the rows moves focus, so note where it was
        int focusFav = favRow.indexOfChild(favRow.getFocusedChild());
        Map<String, App> all = apps(this);
        List<String> favs = favourites(this);
        boolean changed = favs.retainAll(all.keySet());
        while (favs.size() > MAX_FAV) { favs.remove(favs.size() - 1); changed = true; }
        if (changed) saveFavourites(this, favs);
        favRow.removeAllViews();
        for (String pkg : favs) {
            App a = all.get(pkg);
            favRow.addView(tile(this, a, () -> launch(this, a), () -> favMenu(pkg)), tileLp(this));
        }
        if (favs.isEmpty()) {
            App hint = sys("Add favourites", Ui.I_ADD);
            favRow.addView(tile(this, hint, () -> { if (grid.getChildCount() > 0) grid.getChildAt(0).requestFocus(); }, null), tileLp(this));
        }

        // Every other app, A to Z, in the grid under the dock. Its name shows under it when focused.
        int focusGrid = grid.indexOfChild(grid.getFocusedChild());
        grid.removeAllViews();
        List<App> rest = new ArrayList<>();
        java.util.Set<String> hide = hidden(this);
        for (App a : all.values()) if (!favs.contains(a.pkg) && !hide.contains(a.pkg)) rest.add(a);
        rest.sort((x, y) -> x.label.toString().compareToIgnoreCase(y.label.toString()));
        List<String> order = order(this);   // the user's arrangement; apps not in it (new installs) go after, A to Z
        rest.sort((x, y) -> Integer.compare(rank(order, x.pkg), rank(order, y.pkg)));
        gridPkgs.clear();
        for (App a : rest) gridPkgs.add(a.pkg);
        for (App a : rest) {
            LinearLayout cell = new LinearLayout(this);
            cell.setOrientation(LinearLayout.VERTICAL); cell.setGravity(Gravity.CENTER_HORIZONTAL);
            cell.setClipChildren(false); cell.setClipToPadding(false);
            View t = tile(this, a, () -> launch(this, a), () -> gridMenu(a));
            cell.addView(t, new LinearLayout.LayoutParams(apl(this, TILE_W), apl(this, TILE_H)));
            TextView name = Ui.text(this, a.label, Ui.BODY_M, 0xFFFFFFFF, true);
            name.setSingleLine(); name.setEllipsize(TextUtils.TruncateAt.END); name.setGravity(Gravity.CENTER);
            name.setShadowLayer(8, 0, 1, 0x99000000);
            name.setPadding(0, Ui.dp(this, 14), 0, 0);
            name.setVisibility(View.INVISIBLE);
            cell.addView(name, new LinearLayout.LayoutParams(apl(this, TILE_W + GAP), -2));
            View.OnFocusChangeListener lift = t.getOnFocusChangeListener();
            t.setOnFocusChangeListener((v, has) -> { lift.onFocusChange(v, has); name.setVisibility(has ? View.VISIBLE : View.INVISIBLE); });
            GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
            lp.setMargins(0, 0, 0, Ui.dp(this, 8));
            lp.width = apl(this, TILE_W + GAP);
            grid.addView(cell, lp);
        }
        if (before != null && before.isAttachedToWindow() && before.getParent() != null && before.getParent().getParent() != grid) {
            before.requestFocus();   // a top-bar button
        } else if (focusGrid >= 0 && grid.getChildCount() > 0) {
            ((ViewGroup) grid.getChildAt(Math.min(focusGrid, grid.getChildCount() - 1))).getChildAt(0).requestFocus();
        } else {
            View target = favRow.getChildAt(focusFav >= 0 && focusFav < favRow.getChildCount() ? focusFav : 0);
            if (target != null) target.requestFocus();
        }
    }

    // ---- move mode (tvOS-Launcher): the card wiggles, arrows carry it across the dock and grid, OK/Back/Menu drops it ----

    private final List<String> gridPkgs = new ArrayList<>();   // grid order as shown
    private String moving;
    private android.animation.ObjectAnimator wiggle;

    static List<String> order(Context c) {
        String s = c.getSharedPreferences(PREFS, MODE_PRIVATE).getString("order", "");
        return s.isEmpty() ? new ArrayList<>() : new ArrayList<>(Arrays.asList(s.split(",")));
    }

    private static int rank(List<String> order, String pkg) {
        int i = order.indexOf(pkg);
        return i < 0 ? Integer.MAX_VALUE : i;
    }

    private void startMove(String pkg) {
        moving = pkg;
        place();
    }

    /** Focuses the moving card and sets it wiggling. */
    private void place() {
        if (wiggle != null) { wiggle.cancel(); ((View) wiggle.getTarget()).setRotation(0); }
        int f = favourites(this).indexOf(moving), g = gridPkgs.indexOf(moving);
        View t = f >= 0 ? favRow.getChildAt(f) : g >= 0 ? ((ViewGroup) grid.getChildAt(g)).getChildAt(0) : null;
        if (t == null) { moving = null; return; }
        t.requestFocus();
        wiggle = android.animation.ObjectAnimator.ofFloat(t, "rotation", -1.6f, 1.6f);
        wiggle.setDuration(130);
        wiggle.setRepeatCount(android.animation.ValueAnimator.INFINITE);
        wiggle.setRepeatMode(android.animation.ValueAnimator.REVERSE);
        wiggle.start();
    }

    private void endMove() {
        if (wiggle != null) { wiggle.cancel(); ((View) wiggle.getTarget()).setRotation(0); wiggle = null; }
        moving = null;
    }

    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        if (menuLayer != null && (e.getKeyCode() == KeyEvent.KEYCODE_BACK || e.getKeyCode() == KeyEvent.KEYCODE_MENU || e.getKeyCode() == KeyEvent.KEYCODE_ESCAPE)) {
            if (e.getAction() == KeyEvent.ACTION_UP) closeMenu();
            return true;
        }
        if (moving == null && menuLayer == null && heroKeys(e)) return true;
        if (moving == null) return super.dispatchKeyEvent(e);
        int code = e.getKeyCode();
        if (code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_BACK
                || code == KeyEvent.KEYCODE_MENU || code == KeyEvent.KEYCODE_ESCAPE) {
            if (e.getAction() == KeyEvent.ACTION_UP) endMove();
            return true;
        }
        if (e.getAction() == KeyEvent.ACTION_DOWN) {
            if (code == KeyEvent.KEYCODE_DPAD_LEFT) step(-1, 0);
            else if (code == KeyEvent.KEYCODE_DPAD_RIGHT) step(1, 0);
            else if (code == KeyEvent.KEYCODE_DPAD_UP) step(0, -1);
            else if (code == KeyEvent.KEYCODE_DPAD_DOWN) step(0, 1);
        }
        return true;   // nothing else while moving
    }

    private void step(int dx, int dy) {
        List<String> favs = favourites(this), g = new ArrayList<>(gridPkgs);
        int f = favs.indexOf(moving), i = g.indexOf(moving), cols = MAX_FAV;
        if (f >= 0) {
            if (dx != 0) {
                int n = f + dx;
                if (n < 0 || n >= favs.size()) return;
                favs.remove(f); favs.add(n, moving);
            } else if (dy > 0) {   // down out of the dock, into the grid's first row, same column
                favs.remove(f); g.add(Math.min(f, g.size()), moving);
            } else return;
        } else if (i >= 0) {
            int n = dx != 0 ? i + dx : i + dy * cols;
            if (dy < 0 && n < 0) {   // up out of the grid's first row, into the dock
                if (favs.size() >= MAX_FAV) { android.widget.Toast.makeText(this, "The dock is full", android.widget.Toast.LENGTH_SHORT).show(); return; }
                g.remove(i); favs.add(Math.min(i, favs.size()), moving);
            } else {
                if (n < 0 || n >= g.size()) { if (dy > 0 && i != g.size() - 1) n = g.size() - 1; else return; }
                g.remove(i); g.add(n, moving);
            }
        } else return;
        saveFavourites(this, favs);
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString("order", TextUtils.join(",", g)).apply();
        if (wiggle != null) { wiggle.cancel(); ((View) wiggle.getTarget()).setRotation(0); wiggle = null; }
        refresh();
        place();
    }

    private App sys(String label, int symbol) {
        App a = new App(); a.label = label; a.symbol = symbol; return a;
    }

    private void gridMenu(App a) {
        List<String> l = new ArrayList<>(); List<Runnable> r = new ArrayList<>();
        l.add("Open"); r.add(() -> launch(this, a));
        l.add("Add to favourites"); r.add(() -> {
            List<String> favs = favourites(this);
            if (favs.size() >= MAX_FAV) {
                android.widget.Toast.makeText(this, "Only " + MAX_FAV + " favourites: remove one from the dock first", android.widget.Toast.LENGTH_LONG).show();
                return;
            }
            favs.add(a.pkg);
            saveFavourites(this, favs);
            refresh();
            favRow.getChildAt(favs.size() - 1).requestFocus();
        });
        l.add("Move"); r.add(() -> startMove(a.pkg));
        appItems(a.pkg, l, r);
        showMenu(a.label, l, r);
    }

    private void favMenu(String pkg) {
        App a = apps(this).get(pkg);
        List<String> l = new ArrayList<>(); List<Runnable> r = new ArrayList<>();
        l.add("Open"); r.add(() -> launch(this, a));
        l.add("Move"); r.add(() -> startMove(pkg));
        l.add("Remove from favourites"); r.add(() -> {
            List<String> favs = favourites(this);
            favs.remove(pkg);
            saveFavourites(this, favs);
            refresh();
        });
        appItems(pkg, l, r);
        showMenu(a.label, l, r);
    }

    /** The items both menus end with: hide, app settings, uninstall (apps the user installed), reset layout. */
    private void appItems(String pkg, List<String> l, List<Runnable> r) {
        l.add("Change icon"); r.add(() -> startActivity(new Intent(this, IconAct.class).putExtra("pkg", pkg)));
        l.add("Hide from home"); r.add(() -> { setHidden(this, pkg, true); refresh(); });
        l.add("App settings"); r.add(() -> startActivity(new Intent(this, AppAct.class).putExtra("pkg", pkg)));
        boolean system = true;
        try { system = (getPackageManager().getApplicationInfo(pkg, 0).flags & android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0; } catch (Exception ignored) { }
        if (!system) { l.add("Uninstall"); r.add(() -> startActivity(new Intent(Intent.ACTION_DELETE, android.net.Uri.parse("package:" + pkg)))); }
        l.add("Reset layout"); r.add(() -> { getSharedPreferences(PREFS, MODE_PRIVATE).edit().remove("order").apply(); refresh(); });
    }

    // ---- tvOS-Launcher's options popover (MainActivity.showMenu): beside the card, dark glass, white focused row ----

    private FrameLayout menuLayer;
    private View menuReturn;

    private void showMenu(CharSequence title, List<String> labels, List<Runnable> actions) {
        closeMenu();
        View anchor = getCurrentFocus();
        menuReturn = anchor;
        FrameLayout content = findViewById(android.R.id.content);
        menuLayer = new FrameLayout(this);
        menuLayer.setClickable(true);
        menuLayer.setBackgroundColor(0x59000000);

        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(apl(this, 16), apl(this, 24), apl(this, 16), apl(this, 20));
        GradientDrawable glass = new GradientDrawable();
        glass.setCornerRadius(apl(this, 40));
        glass.setColor(0xEB1C1C22);
        glass.setStroke(Math.max(1, apl(this, 1.5f)), 0x1FFFFFFF);
        panel.setBackground(glass);
        panel.setElevation(apl(this, 24));

        TextView head = Ui.text(this, title, 10, 0x8CFFFFFF, true);
        head.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, apl(this, 22));
        head.setPadding(apl(this, 24), 0, apl(this, 24), apl(this, 16));
        head.setSingleLine(); head.setEllipsize(TextUtils.TruncateAt.END);
        panel.addView(head);

        List<View> rows = new ArrayList<>();
        for (int i = 0; i < labels.size(); i++) {
            int idx = i;
            boolean red = "Uninstall".equals(labels.get(i));
            int base = red ? 0xFFFF6B5E : 0xFFFFFFFF;
            TextView row = Ui.text(this, labels.get(i), 10, base, true);
            row.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, apl(this, 28));
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinHeight(apl(this, 68));
            row.setPadding(apl(this, 24), apl(this, 12), apl(this, 24), apl(this, 14));
            row.setFocusable(true); row.setClickable(true);
            GradientDrawable pill = new GradientDrawable();
            pill.setCornerRadius(apl(this, 24));
            pill.setColor(0);
            row.setBackground(pill);
            row.setOnFocusChangeListener((v, has) -> {
                pill.setColor(has ? 0xFFFFFFFF : 0);
                row.setTextColor(has ? (red ? 0xFFD7372A : 0xFF111114) : base);
            });
            row.setOnClickListener(v -> { closeMenu(); actions.get(idx).run(); });
            row.setId(View.generateViewId());
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
            rlp.topMargin = apl(this, 4);
            panel.addView(row, rlp);
            rows.add(row);
        }
        for (int i = 0; i < rows.size(); i++) {   // focus wraps top <-> bottom and stays in the menu
            View v = rows.get(i);
            v.setNextFocusUpId(rows.get((i - 1 + rows.size()) % rows.size()).getId());
            v.setNextFocusDownId(rows.get((i + 1) % rows.size()).getId());
            v.setNextFocusLeftId(v.getId()); v.setNextFocusRightId(v.getId());
        }

        // beside the card, on whichever side has room, centred on it
        int sw = content.getWidth(), sh = content.getHeight(), w = apl(this, 472), m = apl(this, 48);
        int[] loc = new int[2];
        float aw = 0, ah = 0;
        if (anchor != null) { anchor.getLocationInWindow(loc); aw = anchor.getWidth() * anchor.getScaleX(); ah = anchor.getHeight() * anchor.getScaleY();
            loc[0] -= (int) (anchor.getWidth() * (anchor.getScaleX() - 1) / 2); loc[1] -= (int) (anchor.getHeight() * (anchor.getScaleY() - 1) / 2); }
        else { loc[0] = sw / 2; loc[1] = sh / 2; }
        int x = (int) (loc[0] + aw + apl(this, 36));
        if (x + w > sw - m) x = (int) (loc[0] - w - apl(this, 36));
        x = Math.max(m, x);
        panel.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED);
        int h = panel.getMeasuredHeight();
        int y = Math.max(m, Math.min((int) (loc[1] + ah / 2 - h / 2f), sh - h - m));
        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(w, -2);
        plp.leftMargin = x; plp.topMargin = y;
        menuLayer.addView(panel, plp);
        content.addView(menuLayer, new FrameLayout.LayoutParams(-1, -1));

        // pops out of the card's side
        panel.setPivotX(x > loc[0] ? 0 : w); panel.setPivotY(h / 2f);
        panel.setAlpha(0f); panel.setScaleX(0.9f); panel.setScaleY(0.9f);
        panel.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(220).setInterpolator(new android.view.animation.OvershootInterpolator(1.3f)).start();
        if (!rows.isEmpty()) rows.get(0).requestFocus();
    }

    private void closeMenu() {
        if (menuLayer == null) return;
        FrameLayout m = menuLayer;
        menuLayer = null;
        m.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        m.animate().alpha(0f).setDuration(150).withEndAction(() -> ((ViewGroup) m.getParent()).removeView(m)).start();
        if (menuReturn != null && menuReturn.isAttachedToWindow()) menuReturn.requestFocus();
        menuReturn = null;
    }

    // ---- Continue Watching: tvOS-Launcher's top shelf (MainActivity buildHeroInfo / heroFocused / crossfadeHero /
    // bakeScrims), copied with their design units (1/960 of the screen width) and timings. With a dock app focused the
    // artwork fills the screen and the title sits just above the dock; Up from the dock focuses the shelf: the dock
    // slides off the bottom, the title drops to the foot of the screen and the overview and Resume / Remove appear.

    private static final android.view.animation.Interpolator EASE = new android.view.animation.PathInterpolator(0.2f, 0f, 0f, 1f);
    private TextView searchBtn;
    private View topBarView;   // stays put while the page slides down under the shelf
    private ImageView heroBack, heroFront, heroProvider, heroLogo, heroBtnIcon;
    private LinearLayout heroInfo, heroDots, heroButton;
    private TextView heroTitle, heroMeta, heroOverview, heroBtnText, heroRemove;
    private GradientDrawable heroBtnBg, heroRemoveBg;
    private List<Watching.Item> shelfItems = new ArrayList<>();
    private int heroIndex;
    private boolean heroShown, removeSelected;
    private Bitmap heroBlur;

    /** Their dp(): design units, 1/960 of the screen width. */
    private int u(float v) { return Math.round(v * getResources().getDisplayMetrics().widthPixels / 960f); }

    private static Typeface inter(Context c, String face) {
        try { return Typeface.createFromAsset(c.getAssets(), "fonts/" + face + ".ttf"); } catch (Exception e) { return Typeface.DEFAULT; }
    }

    private TextView heroText(float units, String face, float alpha) {
        TextView t = new TextView(this);
        t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, units * getResources().getDisplayMetrics().widthPixels / 960f);
        t.setTypeface(inter(this, face));
        t.setTextColor(0xFFFFFFFF);
        t.setAlpha(alpha);
        t.setShadowLayer(10, 0, 2, 0x99000000);
        return t;
    }

    private ImageView heroImage() {
        ImageView v = new ImageView(this);
        v.setScaleType(ImageView.ScaleType.CENTER_CROP);
        v.setAlpha(0f);
        v.setLayoutParams(new FrameLayout.LayoutParams(-1, -1));
        return v;
    }

    private android.view.ViewOutlineProvider rounded(float r) {
        return new android.view.ViewOutlineProvider() {
            @Override public void getOutline(View v, android.graphics.Outline o) { o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), r); }
        };
    }

    private void buildHero() {
        heroInfo = new LinearLayout(this);
        heroInfo.setOrientation(LinearLayout.VERTICAL);
        heroInfo.setClipChildren(false); heroInfo.setClipToPadding(false);
        heroInfo.setAlpha(0f);
        heroProvider = new ImageView(this);
        heroProvider.setScaleType(ImageView.ScaleType.CENTER_CROP);
        heroProvider.setOutlineProvider(rounded(u(7)));
        heroProvider.setClipToOutline(true);
        heroProvider.setElevation(u(2));
        LinearLayout.LayoutParams pvlp = new LinearLayout.LayoutParams(u(30), u(30));
        pvlp.bottomMargin = u(12);
        heroInfo.addView(heroProvider, pvlp);
        heroLogo = new ImageView(this);
        heroLogo.setAdjustViewBounds(true);
        heroLogo.setScaleType(ImageView.ScaleType.FIT_START);
        heroLogo.setMaxWidth(u(260)); heroLogo.setMaxHeight(u(90));
        heroInfo.addView(heroLogo, new LinearLayout.LayoutParams(-2, -2));
        heroTitle = heroText(36, "InterDisplay-Bold", 1f);
        heroTitle.setLetterSpacing(-0.02f);
        heroTitle.setIncludeFontPadding(false);
        heroTitle.setMaxLines(2);
        heroTitle.setEllipsize(TextUtils.TruncateAt.END);
        heroInfo.addView(heroTitle, new LinearLayout.LayoutParams(u(420), -2));
        heroMeta = heroText(12.5f, "Inter-Medium", 0.8f);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(-2, -2); mlp.topMargin = u(10);
        heroInfo.addView(heroMeta, mlp);
        heroOverview = heroText(12.5f, "Inter-Regular", 0.8f);
        heroOverview.setMaxLines(2);
        heroOverview.setEllipsize(TextUtils.TruncateAt.END);
        heroOverview.setLineSpacing(0, 1.15f);
        LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(u(380), -2); olp.topMargin = u(6);
        heroInfo.addView(heroOverview, olp);
        heroButton = new LinearLayout(this);
        heroButton.setGravity(Gravity.CENTER_VERTICAL);
        heroButton.setPadding(u(18), 0, u(20), 0);
        heroBtnBg = new GradientDrawable(); heroBtnBg.setCornerRadius(u(16)); heroBtnBg.setColor(0x47FFFFFF);
        heroButton.setBackground(heroBtnBg);
        heroBtnText = heroText(13, "Inter-SemiBold", 1f);
        heroBtnText.setShadowLayer(0, 0, 0, 0);
        heroBtnText.setText("▶  Resume");
        heroButton.addView(heroBtnText);
        heroBtnIcon = new ImageView(this);   // the app, inside the capsule beside "Resume" (their "Open [prime video]")
        heroBtnIcon.setScaleType(ImageView.ScaleType.CENTER_CROP);
        heroBtnIcon.setOutlineProvider(rounded(u(5)));
        heroBtnIcon.setClipToOutline(true);
        LinearLayout.LayoutParams iclp = new LinearLayout.LayoutParams(u(22), u(22)); iclp.leftMargin = u(9);
        heroButton.addView(heroBtnIcon, iclp);
        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setClipChildren(false);
        btnRow.addView(heroButton, new LinearLayout.LayoutParams(-2, u(32)));
        heroRemove = heroText(13, "Inter-SemiBold", 1f);
        heroRemove.setShadowLayer(0, 0, 0, 0);
        heroRemove.setText("✕  Remove");
        heroRemove.setGravity(Gravity.CENTER);
        heroRemove.setPadding(u(16), 0, u(18), 0);
        heroRemoveBg = new GradientDrawable(); heroRemoveBg.setCornerRadius(u(16)); heroRemoveBg.setColor(0x47FFFFFF);
        heroRemove.setBackground(heroRemoveBg);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-2, u(32)); rlp.leftMargin = u(10);
        btnRow.addView(heroRemove, rlp);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-2, u(32)); blp.topMargin = u(14);
        heroInfo.addView(btnRow, blp);
        // overview and buttons only while the shelf itself is focused (tvOS)
        heroOverview.setAlpha(0f); heroOverview.setVisibility(View.GONE);
        heroButton.setAlpha(0f); heroButton.setVisibility(View.GONE);
        heroRemove.setVisibility(View.GONE);
        int room = u(12);
        heroInfo.setPadding(room, room, room, room);
        FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.START);
        ilp.leftMargin = apl(this, EDGE + 43) - room;   // lines up with the first dock card
        ilp.bottomMargin = u(40) - room;
        root.addView(heroInfo, ilp);
        heroInfo.setTranslationY(heroInfoRestY());
        heroInfo.setOnFocusChangeListener((v, has) -> heroFocused(has));

        heroDots = new LinearLayout(this);
        heroDots.setAlpha(0f);
        FrameLayout.LayoutParams dlp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        dlp.bottomMargin = u(22);
        root.addView(heroDots, dlp);
        heroDots.setTranslationY(heroDotsRestY());
    }

    private int shelfH() { return apl(this, 783); }   // top of the dock
    private float heroInfoRestY() { return -(getResources().getDisplayMetrics().heightPixels - shelfH()) + u(40) - u(36); }
    private float heroDotsRestY() { return -(getResources().getDisplayMetrics().heightPixels - shelfH()) + u(22) - u(12); }

    private void showShelf() {
        Map<String, App> all = apps(this);
        shelfItems = new ArrayList<>();
        for (Watching.Item i : Watching.list(this)) if (all.containsKey(i.pkg)) shelfItems.add(i);
        heroDots.removeAllViews();
        if (shelfItems.isEmpty()) {
            if (heroInfo.hasFocus() && favRow.getChildCount() > 0) favRow.getChildAt(0).requestFocus();
            setHeroShown(false);
            return;
        }
        for (int k = 0; k < shelfItems.size() && shelfItems.size() > 1; k++) {
            View d = new View(this);
            GradientDrawable dot = new GradientDrawable(); dot.setShape(GradientDrawable.OVAL); dot.setColor(0xFFFFFFFF);
            d.setBackground(dot);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(u(4), u(4)); lp.leftMargin = lp.rightMargin = u(3);
            heroDots.addView(d, lp);
        }
        heroIndex = Math.min(heroIndex, shelfItems.size() - 1);
        showHero(heroIndex, 0);
        View f = getCurrentFocus();
        boolean inGrid = f != null && f.getParent() != null && f.getParent().getParent() == grid;
        setHeroShown(!inGrid);
    }

    /** Their setHeroShown: the artwork fades over the wallpaper (360 ms in, 220 ms out) with the title and dots. */
    private void setHeroShown(boolean show) {
        show = show && !shelfItems.isEmpty();
        if (show == heroShown) return;
        heroShown = show;
        glass.setBlurred(show && heroBlur != null ? heroBlur : blurredWallpaper(this));
        float a = show ? 1f : 0f;
        int dur = show ? 360 : 220;
        heroFront.animate().alpha(a).setDuration(dur).start();
        heroBack.animate().alpha(0f).setDuration(dur).start();
        heroInfo.animate().alpha(a).setDuration(dur).start();
        heroDots.animate().alpha(a).setDuration(dur).start();
    }

    /** dir: +1 next, -1 previous, 0 first show (no slide). */
    private void showHero(int index, int dir) {
        heroIndex = index;
        Watching.Item it = shelfItems.get(index);
        for (int i = 0; i < heroDots.getChildCount(); i++) heroDots.getChildAt(i).animate().alpha(i == index ? 1f : 0.35f).setDuration(250).start();
        if (removeSelected) selectRemove(false);
        App a = apps(this).get(it.pkg);
        heroProvider.setVisibility(View.GONE);   // the app shows inside the Resume capsule instead
        heroBtnIcon.setImageDrawable(a == null ? null : a.icon);
        heroBtnIcon.setVisibility(a == null ? View.GONE : View.VISIBLE);
        Bitmap logo = it.logo != null && it.logo.exists() ? BitmapFactory.decodeFile(it.logo.getPath()) : null;
        heroLogo.setImageBitmap(logo);
        heroLogo.setVisibility(logo != null ? View.VISIBLE : View.GONE);
        heroTitle.setText(it.title);
        heroTitle.setVisibility(logo != null ? View.GONE : View.VISIBLE);
        // their Continue Watching meta: app and time left; with the Cinemeta match, its year, type, genres and rating first
        List<String> meta = new ArrayList<>();
        if (!it.line.isEmpty()) meta.add(it.line); else if (a != null) meta.add(a.label.toString());
        long left = Math.max(1, (it.dur - it.pos) / 60_000);
        meta.add(left >= 60 ? (left / 60) + " h " + (left % 60) + " min left" : left + " min left");
        heroMeta.setText(TextUtils.join("  ·  ", meta));
        boolean subIsYear = it.sub.matches("\\d{4}") && !it.line.isEmpty();
        heroOverview.setText(subIsYear ? "" : it.sub);
        if (heroShown && dir != 0) {   // text glides in from the side pressed, like the artwork
            heroInfo.animate().cancel();
            heroInfo.setAlpha(0f);
            heroInfo.setTranslationX(u(28) * dir);
            heroInfo.animate().withLayer().alpha(1f).translationX(0).setDuration(520).setInterpolator(EASE).start();
        }
        File bd = it.backdrop != null && it.backdrop.exists() ? it.backdrop : it.art.exists() ? it.art : null;
        Bitmap page = bake(bd == null ? null : BitmapFactory.decodeFile(bd.getPath()));
        heroBlur = Glass.blur(page);
        if (heroShown) glass.setBlurred(heroBlur);
        crossfadeHero(page, dir);
    }

    /** Their crossfadeHero: the new image slides in from the side pressed and fades up; the old drifts the other way. */
    private void crossfadeHero(Bitmap bd, int dir) {
        ImageView next = heroBack;
        heroBack = heroFront;
        heroFront = next;
        ImageView old = heroBack;
        next.animate().cancel();
        next.setImageBitmap(bd);
        next.bringToFront(); scroll.bringToFront(); heroInfo.bringToFront(); heroDots.bringToFront();
        int w = getResources().getDisplayMetrics().widthPixels;
        float target = heroShown ? 1f : 0f;
        if (dir == 0 || !heroShown) {
            next.setTranslationX(0); next.setAlpha(target); old.setAlpha(0f);
            return;
        }
        next.setTranslationX(w * 0.12f * dir);
        next.setAlpha(0f);
        next.animate().translationX(0).alpha(1f).setDuration(650).setInterpolator(EASE).start();
        old.animate().cancel();
        old.animate().translationX(-w * 0.06f * dir).alpha(0f).setDuration(650).setInterpolator(EASE)
                .withEndAction(() -> old.setTranslationX(0)).start();
    }

    private void heroStep(int dir) {
        if (shelfItems.size() < 2) return;
        showHero((heroIndex + dir + shelfItems.size()) % shelfItems.size(), dir);
    }

    /** Their heroFocused: the dock slides off the bottom, the title drops to the foot of the screen, the button appears. */
    private void heroFocused(boolean has) {
        int sh = getResources().getDisplayMetrics().heightPixels;
        if (has) {
            setHeroShown(true);
            heroButton.animate().scaleX(1.08f).scaleY(1.08f).setDuration(220).setInterpolator(new android.view.animation.OvershootInterpolator(1.3f)).start();
            heroButton.setElevation(u(10));
            heroBtnBg.setColor(0xFFFFFFFF);
            heroBtnText.setTextColor(0xFF111114);
            scroll.animate().translationY(sh - shelfH() + u(30)).setDuration(380).setInterpolator(EASE).withEndAction(glass::invalidate).start();
            topBarView.animate().translationY(-(sh - shelfH() + u(30))).setDuration(380).setInterpolator(EASE).start();
            heroInfo.animate().translationY(0).setDuration(380).setInterpolator(EASE).start();
            heroDots.animate().translationY(0).setDuration(380).setInterpolator(EASE).start();
            heroOverview.setVisibility(heroOverview.length() > 0 ? View.VISIBLE : View.GONE);
            heroButton.setVisibility(View.VISIBLE);
            heroRemove.setVisibility(View.VISIBLE);
            heroRemove.setAlpha(1f);
            heroOverview.animate().alpha(0.85f).setDuration(320).setStartDelay(80).start();
            heroButton.animate().alpha(1f).setDuration(320).setStartDelay(80).start();
        } else {
            heroInfo.setFocusable(false);
            heroButton.animate().scaleX(1f).scaleY(1f).setDuration(180).start();
            heroButton.setElevation(0);
            heroBtnBg.setColor(0x47FFFFFF);
            heroBtnText.setTextColor(0xFFFFFFFF);
            scroll.animate().translationY(0).setDuration(340).setInterpolator(EASE).withEndAction(glass::invalidate).start();
            topBarView.animate().translationY(0).setDuration(340).setInterpolator(EASE).start();
            heroInfo.animate().translationY(heroInfoRestY()).setDuration(340).setInterpolator(EASE).start();
            heroDots.animate().translationY(heroDotsRestY()).setDuration(340).setInterpolator(EASE).start();
            heroOverview.animate().alpha(0f).setDuration(160).setStartDelay(0).withEndAction(() -> heroOverview.setVisibility(View.GONE)).start();
            heroButton.animate().alpha(0f).setDuration(160).setStartDelay(0).withEndAction(() -> heroButton.setVisibility(View.GONE)).start();
            if (removeSelected) selectRemove(false);
            heroRemove.setVisibility(View.GONE);
        }
    }

    /** Moves the highlight between Resume and Remove (the shelf keeps focus). */
    private void selectRemove(boolean on) {
        removeSelected = on;
        heroBtnBg.setColor(on ? 0x47FFFFFF : 0xFFFFFFFF);
        heroBtnText.setTextColor(on ? 0xFFFFFFFF : 0xFF111114);
        heroRemoveBg.setColor(on ? 0xFFFFFFFF : 0x47FFFFFF);
        heroRemove.setTextColor(on ? 0xFF111114 : 0xFFFFFFFF);
        heroButton.animate().scaleX(on ? 1f : 1.08f).scaleY(on ? 1f : 1.08f).setDuration(180).start();
        heroRemove.animate().scaleX(on ? 1.08f : 1f).scaleY(on ? 1.08f : 1f).setDuration(180).start();
    }

    /** Their heroKeys: Up from the dock enters the shelf; there Left/Right browse (Right reaches Remove first), OK acts. */
    private boolean heroKeys(KeyEvent e) {
        int k = e.getKeyCode();
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
        View f = getCurrentFocus();
        if (f != null && f.getParent() == favRow && k == KeyEvent.KEYCODE_DPAD_UP && !shelfItems.isEmpty()) {
            if (down) { lastDock = favRow.indexOfChild(f); heroInfo.setFocusable(true); heroInfo.requestFocus(); }
            return true;
        }
        if (f != heroInfo) return false;
        switch (k) {
            case KeyEvent.KEYCODE_DPAD_LEFT:
                if (down) { if (removeSelected) selectRemove(false); else heroStep(-1); }
                return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                if (down) { if (!removeSelected) selectRemove(true); else heroStep(1); }
                return true;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                if (!down) {
                    Watching.Item it = shelfItems.get(heroIndex);
                    if (removeSelected) {
                        selectRemove(false);
                        Watching.remove(this, it.pkg);
                        android.widget.Toast.makeText(this, "Removed " + it.title, android.widget.Toast.LENGTH_SHORT).show();
                        showShelf();
                    } else {
                        App a = apps(this).get(it.pkg);
                        if (!Watching.resume(this, it) && a != null) launch(this, a);
                    }
                }
                return true;
            case KeyEvent.KEYCODE_DPAD_UP:
                if (down) searchBtn.requestFocus();
                return true;
            case KeyEvent.KEYCODE_DPAD_DOWN:
            case KeyEvent.KEYCODE_BACK:
                if (down && favRow.getChildCount() > 0) favRow.getChildAt(Math.min(lastDock, favRow.getChildCount() - 1)).requestFocus();
                return true;
            case KeyEvent.KEYCODE_MENU:
                return true;
            default:
                return false;
        }
    }

    private int lastDock;

    /**
     * The page behind the shelf. Wide artwork is centre-cropped over the whole screen and gets their bakeScrims; a
     * poster or thumbnail gets their bakeNews: a darkened, heavily blurred copy fills the screen and the picture sits
     * sharp on the right, fading in from the left.
     */
    private Bitmap bake(Bitmap src) {
        int w = getResources().getDisplayMetrics().widthPixels, h = getResources().getDisplayMetrics().heightPixels;
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        android.graphics.Canvas c = new android.graphics.Canvas(out);
        android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG | android.graphics.Paint.DITHER_FLAG);
        android.graphics.Paint g = new android.graphics.Paint(android.graphics.Paint.DITHER_FLAG);
        if (src != null && src.getWidth() >= src.getHeight() * 1.4f) {
            float s = Math.max(w / (float) src.getWidth(), h / (float) src.getHeight());
            float dw = src.getWidth() * s, dh = src.getHeight() * s;
            c.drawBitmap(src, null, new android.graphics.RectF((w - dw) / 2, (h - dh) / 2, (w + dw) / 2, (h + dh) / 2), p);
            g.setShader(new android.graphics.LinearGradient(0, 0, w * 0.75f, 0, new int[]{0xCC000000, 0x66000000, 0x00000000}, null, android.graphics.Shader.TileMode.CLAMP));
            c.drawRect(0, 0, w * 0.75f, h, g);
        } else {
            if (src != null) {
                Bitmap tiny = Bitmap.createScaledBitmap(src, 32, Math.max(1, 32 * src.getHeight() / src.getWidth()), true);
                c.drawBitmap(tiny, null, new android.graphics.RectF(0, 0, w, h), p);
            } else {
                Bitmap wb = blurredWallpaper(this);
                if (wb != null) c.drawBitmap(wb, null, new android.graphics.Rect(0, 0, w, h), p); else c.drawColor(Ui.BG);
            }
            c.drawColor(0xB30B0B10);
            if (src != null) {   // the picture in the right 60%, centre-cropped, soft left edge
                android.graphics.RectF dst = new android.graphics.RectF(w * 0.4f, 0, w, h);
                float s = Math.max(dst.width() / src.getWidth(), dst.height() / src.getHeight());
                float sw = dst.width() / s, shh = dst.height() / s;
                android.graphics.Rect from = new android.graphics.Rect((int) ((src.getWidth() - sw) / 2), (int) ((src.getHeight() - shh) / 2),
                        (int) ((src.getWidth() + sw) / 2), (int) ((src.getHeight() + shh) / 2));
                int layer = c.saveLayer(dst, null);
                c.drawBitmap(src, from, dst, p);
                android.graphics.Paint mask = new android.graphics.Paint();
                mask.setXfermode(new android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST_IN));
                mask.setShader(new android.graphics.LinearGradient(dst.left, 0, dst.left + dst.width() * 0.35f, 0, 0x00000000, 0xFF000000, android.graphics.Shader.TileMode.CLAMP));
                c.drawRect(dst, mask);
                c.restoreToCount(layer);
            }
            g.setShader(new android.graphics.LinearGradient(0, 0, w * 0.62f, 0, new int[]{0xF20B0B10, 0xD90B0B10, 0x000B0B10}, new float[]{0f, 0.6f, 1f}, android.graphics.Shader.TileMode.CLAMP));
            c.drawRect(0, 0, w * 0.62f, h, g);
        }
        g.setShader(new android.graphics.LinearGradient(0, 0, 0, h, new int[]{0x14000000, 0x40000000, 0xB3000000}, null, android.graphics.Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, g);
        g.setShader(new android.graphics.LinearGradient(0, 0, 0, h * 0.2f, 0x66000000, 0x00000000, android.graphics.Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h * 0.2f, g);
        return out;
    }
}
