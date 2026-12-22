package local.prism;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.BitmapDrawable;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.GridLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.Arrays;

/**
 * Pick the home wallpaper: the bundled ones (assets/wallpapers/) or any picture in /sdcard/Wallpapers
 * (copy new ones there over ADB, USB or a file manager: no rebuild). The choice is copied to files/wallpaper,
 * which Home.wallpaper() prefers over the system wallpaper and the default.
 */
public class WallpaperAct extends Activity {
    static final File USER_DIR = new File("/sdcard/Wallpapers");

    static File chosen(Context c) { return new File(c.getFilesDir(), "wallpaper"); }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(Home.apl(this, 110), Home.apl(this, 68), Home.apl(this, 60), Home.apl(this, 60));
        page.setClipChildren(false);
        TextView title = Ui.text(this, "Wallpaper", 10, 0xFFFFFFFF, true);
        title.setTextSize(TypedValue.COMPLEX_UNIT_PX, Home.apl(this, 48));
        page.addView(title);
        TextView sub = Ui.text(this, "Add your own pictures to the Wallpapers folder on the projector's storage", 10, 0x9EFFFFFF, false);
        sub.setTextSize(TypedValue.COMPLEX_UNIT_PX, Home.apl(this, 26));
        sub.setPadding(0, Home.apl(this, 6), 0, Home.apl(this, 40));
        page.addView(sub);

        GridLayout grid = new GridLayout(this);
        grid.setColumnCount(4);
        grid.setClipChildren(false); grid.setClipToPadding(false);
        page.addView(grid);
        try {
            String[] names = getAssets().list("wallpapers");
            Arrays.sort(names);
            for (String n : names) add(grid, n.replaceFirst("\\.[^.]+$", ""), () -> getAssets().open("wallpapers/" + n));
        } catch (Exception e) { android.util.Log.w(Sys.TAG, "wallpapers: " + e); }
        File[] mine = USER_DIR.listFiles((d, n) -> n.toLowerCase().matches(".*\\.(jpe?g|png|webp)"));
        if (mine != null) {
            Arrays.sort(mine);
            for (File f : mine) add(grid, f.getName().replaceFirst("\\.[^.]+$", ""), () -> new java.io.FileInputStream(f));
        }

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(0xFF0E0E12);
        scroll.setClipChildren(false);
        scroll.addView(page);
        setContentView(scroll);
        grid.post(() -> { if (grid.getChildCount() > 0) ((LinearLayout) grid.getChildAt(0)).getChildAt(0).requestFocus(); });
    }

    interface Source { InputStream open() throws Exception; }

    private void add(GridLayout grid, String label, Source src) {
        Bitmap thumb;
        try (InputStream in = src.open()) {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inSampleSize = 4;   // ponytail: fixed downsample, fine for 1080p-6K pictures
            thumb = BitmapFactory.decodeStream(in, null, o);
        } catch (Exception e) { thumb = null; }
        if (thumb == null) return;
        Home.App a = new Home.App();
        a.pkg = "wallpaper:" + label; a.label = label;
        a.banner = new BitmapDrawable(getResources(), Bitmap.createScaledBitmap(thumb, IconAct.W, IconAct.H, true));
        LinearLayout cell = new LinearLayout(this);
        cell.setOrientation(LinearLayout.VERTICAL);
        cell.setGravity(Gravity.CENTER_HORIZONTAL);
        cell.setClipChildren(false); cell.setClipToPadding(false);
        cell.addView(Home.tile(this, a, () -> pick(src), null), new LinearLayout.LayoutParams(Home.apl(this, Home.TILE_W), Home.apl(this, Home.TILE_H)));
        TextView name = Ui.text(this, label, 10, 0xB3FFFFFF, false);
        name.setTextSize(TypedValue.COMPLEX_UNIT_PX, Home.apl(this, 22));
        name.setGravity(Gravity.CENTER);
        name.setPadding(0, Home.apl(this, 22), 0, Home.apl(this, 30));
        cell.addView(name);
        GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
        lp.width = Home.apl(this, Home.TILE_W + Home.GAP);
        grid.addView(cell, lp);
    }

    private void pick(Source src) {
        File tmp = new File(getFilesDir(), "wallpaper.tmp");
        try (InputStream in = src.open(); FileOutputStream out = new FileOutputStream(tmp)) {
            byte[] buf = new byte[65536];
            for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
        } catch (Exception e) { android.util.Log.w(Sys.TAG, "wallpaper pick: " + e); return; }
        tmp.renameTo(chosen(this));
        Home.wallpaperChanged();
        finish();
    }
}
