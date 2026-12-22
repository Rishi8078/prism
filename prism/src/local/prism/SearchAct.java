package local.prism;

import android.app.Activity;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.GridLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;

import java.util.ArrayList;
import java.util.List;

/** Search, opened from the home screen's search button: type to filter the apps, OK on the keyboard opens the first. */
public class SearchAct extends Activity {
    private GridLayout grid;
    private final List<Home.App> shown = new ArrayList<>();

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        ScrollView sv = new ScrollView(this);
        android.graphics.Bitmap blur = Home.blurredWallpaper(this);
        sv.setBackground(blur == null ? new ColorDrawable(Ui.BG) : new android.graphics.drawable.LayerDrawable(new Drawable[]{
                new android.graphics.drawable.BitmapDrawable(getResources(), blur), new ColorDrawable(0x8C000000)}));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(Home.apl(this, 85), Home.apl(this, 50), Home.apl(this, 85), Home.apl(this, 50));
        col.setClipChildren(false); col.setClipToPadding(false);

        EditText q = new EditText(this);
        q.setHint("Search apps");
        q.setSingleLine(); q.setImeOptions(EditorInfo.IME_ACTION_GO);
        q.setTextSize(TypedValue.COMPLEX_UNIT_PX, Home.apl(this, 34));
        q.setTextColor(0xFFFFFFFF); q.setHintTextColor(0x99FFFFFF);
        GradientDrawable bg = new GradientDrawable(); bg.setColor(0x33FFFFFF); bg.setCornerRadius(Home.apl(this, 40));
        q.setBackground(bg);
        q.setPadding(Home.apl(this, 36), 0, Home.apl(this, 36), 0);
        LinearLayout.LayoutParams qlp = new LinearLayout.LayoutParams(-1, Home.apl(this, 80));
        qlp.bottomMargin = Home.apl(this, 56);
        col.addView(q, qlp);

        grid = new GridLayout(this);
        grid.setColumnCount(Home.MAX_FAV);
        grid.setClipChildren(false); grid.setClipToPadding(false);
        col.addView(grid);
        sv.addView(col);
        setContentView(sv);

        q.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {}
            public void afterTextChanged(Editable e) { show(e.toString()); }
        });
        q.setOnEditorActionListener((v, id, e) -> {
            if (!shown.isEmpty()) Home.launch(this, shown.get(0));
            return true;
        });
        show("");
        q.requestFocus();
    }

    /** Close the keyboard before leaving: left open, it kept window focus from the home screen, which then dropped every key. */
    @Override protected void onPause() {
        View v = getCurrentFocus();
        if (v != null) getSystemService(android.view.inputmethod.InputMethodManager.class).hideSoftInputFromWindow(v.getWindowToken(), 0);
        super.onPause();
    }

    private void show(String text) {
        String t = text.trim().toLowerCase();
        shown.clear();
        for (Home.App a : Home.apps(this).values())
            if (t.isEmpty() || a.label.toString().toLowerCase().contains(t)) shown.add(a);
        shown.sort((x, y) -> x.label.toString().compareToIgnoreCase(y.label.toString()));
        grid.removeAllViews();
        for (Home.App a : shown) {
            GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
            lp.width = Home.apl(this, Home.TILE_W); lp.height = Home.apl(this, Home.TILE_H);
            lp.setMargins(0, 0, Home.apl(this, Home.GAP), Home.apl(this, Home.GAP));
            grid.addView(Home.tile(this, a, () -> Home.launch(this, a), null), lp);
        }
    }
}
