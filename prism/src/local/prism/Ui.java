package local.prism;

import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Prism's look, following Material You (source.android.com/docs/core/display/material):
 *
 * Colour: Android 11 has no system_accent / system_neutral palettes, so the five tonal palettes are
 * generated offline with the same algorithm (HCT/CAM16) from Material's default seed 0xFF1B6EF3:
 * accent1 chroma 48 (40 for tones 0-100), accent2 16, accent3 hue+60 chroma 32, neutral1 4,
 * neutral2 8. Index order = system palette order: 0, 10, 50, 100, 200 ... 900, 1000 (light to dark).
 * Roles use the documented dark-theme mapping: background/surface neutral1_900, on-surface
 * neutral1_100, primary accent1_200, on-primary accent1_800; neutral2 for raised surfaces.
 *
 * Icons: Material Symbols Rounded (Apache 2.0), subset to the glyphs used, drawn by codepoint with
 * FILL 0 / wght 400 / GRAD -25 (the guide's low grade for light icons on dark) / opsz 24.
 *
 * TV focus (not covered by the docs): the focused item becomes a light primary container with dark
 * content, scales up slightly and gets a primary outline, so focus is visible from across the room.
 */
final class Ui {
    // ---- tonal palettes (generated, see above) ----
    static final int[] ACCENT1 = {0xFFFFFFFF, 0xFFFEFBFF, 0xFFEEF0FF, 0xFFD9E2FF, 0xFFB0C6FF, 0xFF88A9FC, 0xFF6D8FDF, 0xFF5275C3, 0xFF375CA9, 0xFF1A438F, 0xFF002C6F, 0xFF001945, 0xFF000000};
    static final int[] ACCENT2 = {0xFFFFFFFF, 0xFFFEFBFF, 0xFFEEF0FF, 0xFFDCE2F9, 0xFFC0C6DC, 0xFFA4ABC1, 0xFF8A90A5, 0xFF70778B, 0xFF575E71, 0xFF404659, 0xFF2A3042, 0xFF151B2C, 0xFF000000};
    static final int[] ACCENT3 = {0xFFFFFFFF, 0xFFFFFBFF, 0xFFFFEBFA, 0xFFFFD6FC, 0xFFE8B7E7, 0xFFCB9CCA, 0xFFAF82AF, 0xFF936994, 0xFF79507A, 0xFF5F3961, 0xFF462349, 0xFF2F0D33, 0xFF000000};
    static final int[] NEUTRAL1 = {0xFFFFFFFF, 0xFFFEFBFF, 0xFFF2F0F4, 0xFFE3E2E6, 0xFFC7C6CA, 0xFFACABAF, 0xFF919094, 0xFF77777A, 0xFF5E5E62, 0xFF46464A, 0xFF303034, 0xFF1B1B1F, 0xFF000000};
    static final int[] NEUTRAL2 = {0xFFFFFFFF, 0xFFFEFBFF, 0xFFF0F0FA, 0xFFE1E2EC, 0xFFC5C6D0, 0xFFA9ABB4, 0xFF8F9099, 0xFF757780, 0xFF5C5E67, 0xFF44464F, 0xFF2E3038, 0xFF191B23, 0xFF000000};
    // indices into the arrays above
    static final int T0 = 0, T10 = 1, T50 = 2, T100 = 3, T200 = 4, T300 = 5, T400 = 6, T500 = 7, T600 = 8, T700 = 9, T800 = 10, T900 = 11, T1000 = 12;

    // ---- dark-theme roles ----
    static final int BG = NEUTRAL1[T900];                  // background / surface
    static final int SURFACE_RAISED = NEUTRAL2[T800];      // cards, rows, tiles
    static final int ON_SURFACE = NEUTRAL1[T100];
    static final int ON_SURFACE_VARIANT = NEUTRAL2[T200];
    // Accent is white rather than the blue palette (user choice 2026-12-06), matching the home screen and Control Centre.
    static final int PRIMARY = 0xFFFFFFFF;
    static final int ON_PRIMARY = 0xFF1C1C1E;
    static final int PRIMARY_CONTAINER = 0xFFF5F5F7;      // focused item (TV)
    static final int ON_PRIMARY_CONTAINER = 0xFF1C1C1E;
    static final int ON_PRIMARY_CONTAINER_DIM = 0xFF6E6E73;
    static final int SECONDARY_CONTAINER = ACCENT2[T700];
    static final int TERTIARY = ACCENT3[T200];
    static final int ERROR = 0xFFFFB4AB;                   // Material dark error (static, not dynamic)

    // ---- shape (Material corner scale) ----
    static final float CORNER_M = 12, CORNER_L = 16, CORNER_XL = 28;

    // ---- type scale (sp) ----
    static final float HEADLINE_L = 32, HEADLINE_S = 24, TITLE_M = 16, BODY_M = 14, BODY_S = 12, LABEL_M = 12;

    // ---- Material Symbols Rounded codepoints ----
    static final int I_WIFI = 0xe63e, I_WIFI_OFF = 0xe648, I_BLUETOOTH = 0xe1a7, I_BT_CONNECTED = 0xe1a8, I_BT_SEARCH = 0xe60f,
            I_TUNE = 0xe429, I_FIT_SCREEN = 0xea10, I_FOCUS = 0xe3b4, I_VOLUME = 0xe050, I_VOLUME_OFF = 0xe04f,
            I_SCHEDULE = 0xefd6, I_PUBLIC = 0xe80b, I_APPS = 0xe5c3, I_SETTINGS = 0xe8b8, I_SEARCH = 0xe8b6, I_POWER = 0xe8ac, I_CHECK = 0xe668,
            I_CHEVRON_LEFT = 0xe5cb, I_CHEVRON_RIGHT = 0xe5cc, I_PALETTE = 0xe40a, I_CONTRAST = 0xeb37, I_BRIGHTNESS = 0xe3ab,
            I_RESET = 0xf053, I_REFRESH = 0xe5d5, I_INFO = 0xe88e, I_STAR = 0xf09a, I_DELETE = 0xe92e, I_BLOCK = 0xf08c,
            I_STOP = 0xef71, I_CLEAN = 0xf0ff, I_OPEN = 0xe89e, I_BACK = 0xe5c4, I_FORWARD = 0xe5c8, I_ADD = 0xe990,
            I_SIGNAL_4 = 0xf065, I_SIGNAL_3 = 0xebe1, I_SIGNAL_2 = 0xebd6, I_SIGNAL_1 = 0xebe4, I_SIGNAL_0 = 0xf0b0,
            I_HEADPHONES = 0xf01f, I_SPEAKER = 0xe32d, I_GAMEPAD = 0xe30f, I_REMOTE = 0xe8c7, I_DEVICES = 0xe337,
            I_LIGHT = 0xe518, I_BLUR = 0xe3a5, I_FLIP = 0xe3e8, I_TV = 0xe63b, I_ANDROID = 0xe859, I_CHECK_CIRCLE = 0xf0be,
            I_SHIELD = 0xe9e0, I_WIFI_LOCK = 0xe1e1, I_TOGGLE_ON = 0xe9f6, I_TOGGLE_OFF = 0xe9f5, I_LOCK = 0xe899,
            I_SUNNY = 0xe81a, I_PARTLY = 0xf172, I_CLOUD = 0xf15c, I_RAIN = 0xf176, I_SNOW = 0xe2cd, I_STORM = 0xebdb, I_FOG = 0xe818,
            I_DRIZZLE = 0xf61e, I_PREV = 0xe045, I_NEXT = 0xe044, I_PLAY = 0xe037, I_PAUSE = 0xe034, I_MUSIC = 0xe405;

    private static Typeface symbols, symbolsFilled;

    static Typeface symbols(Context c, boolean filled) {
        if (symbols == null) {
            symbols = new Typeface.Builder(c.getAssets(), "symbols.ttf")
                    .setFontVariationSettings("'FILL' 0, 'wght' 400, 'GRAD' -25, 'opsz' 24").build();
            symbolsFilled = new Typeface.Builder(c.getAssets(), "symbols.ttf")
                    .setFontVariationSettings("'FILL' 1, 'wght' 500, 'GRAD' 0, 'opsz' 24").build();
        }
        return filled ? symbolsFilled : symbols;
    }

    static TextView icon(Context c, int codepoint, float sp, int color) {
        TextView t = new TextView(c);
        t.setTypeface(symbols(c, false));
        t.setText(new String(Character.toChars(codepoint)));
        t.setTextSize(sp); t.setTextColor(color);
        t.setIncludeFontPadding(false);
        t.setGravity(Gravity.CENTER);
        return t;
    }

    static void setIcon(TextView t, int codepoint) { t.setText(new String(Character.toChars(codepoint))); }

    static int dp(Context c, float v) { return Math.round(v * c.getResources().getDisplayMetrics().density); }

    static GradientDrawable round(Context c, int color, float radius) {
        GradientDrawable d = new GradientDrawable(); d.setColor(color); d.setCornerRadius(dp(c, radius)); return d;
    }

    /** Raised surface that turns into a light primary container with an outline when focused. */
    static Drawable card(Context c, float radius) {
        GradientDrawable f = round(c, PRIMARY_CONTAINER, radius);
        f.setStroke(dp(c, 2), PRIMARY);
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_focused}, f);
        s.addState(new int[]{android.R.attr.state_pressed}, f);
        s.addState(new int[]{}, round(c, SURFACE_RAISED, radius));
        return s;
    }

    static TextView text(Context c, CharSequence s, float sp, int color, boolean medium) {
        TextView t = new TextView(c);
        t.setText(s); t.setTextSize(sp); t.setTextColor(color);
        t.setTypeface(Typeface.create(medium ? "sans-serif-medium" : "sans-serif", Typeface.NORMAL));
        return t;
    }

    static AlertDialog.Builder dialog(Context c) {
        return new AlertDialog.Builder(c, android.R.style.Theme_DeviceDefault_Dialog_Alert);
    }

    /** Material-style list item for TV: leading icon, headline + supporting text, trailing value or icon. */
    static final class Row extends LinearLayout {
        final TextView lead, title, sub, value, left, right, trail;

        Row(Context c, CharSequence t) {
            super(c);
            setOrientation(HORIZONTAL); setGravity(Gravity.CENTER_VERTICAL);
            setFocusable(true); setClickable(true);
            setBackground(card(c, CORNER_L));
            setMinimumHeight(dp(c, 56));
            setPadding(dp(c, 16), dp(c, 8), dp(c, 16), dp(c, 8));

            lead = Ui.icon(c, I_SETTINGS, 22, ON_SURFACE_VARIANT);
            lead.setVisibility(GONE);
            LayoutParams lp = new LayoutParams(dp(c, 28), LayoutParams.WRAP_CONTENT);
            lp.rightMargin = dp(c, 16);
            addView(lead, lp);

            LinearLayout mid = new LinearLayout(c); mid.setOrientation(VERTICAL);
            title = text(c, t, TITLE_M, ON_SURFACE, false);
            sub = text(c, "", BODY_S, ON_SURFACE_VARIANT, false); sub.setVisibility(GONE);
            mid.addView(title); mid.addView(sub);
            addView(mid, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));

            left = Ui.icon(c, I_CHEVRON_LEFT, 20, ON_SURFACE_VARIANT); left.setVisibility(GONE);
            value = text(c, "", BODY_M, ON_SURFACE_VARIANT, true);
            value.setPadding(dp(c, 4), 0, dp(c, 4), 0);
            right = Ui.icon(c, I_CHEVRON_RIGHT, 20, ON_SURFACE_VARIANT); right.setVisibility(GONE);
            trail = Ui.icon(c, I_CHEVRON_RIGHT, 22, ON_SURFACE_VARIANT); trail.setVisibility(GONE);
            addView(left); addView(value); addView(right); addView(trail);

            setOnFocusChangeListener((v, f) -> {
                animate().scaleX(f ? 1.02f : 1f).scaleY(f ? 1.02f : 1f).setDuration(150).start();
                int main = f ? ON_PRIMARY_CONTAINER : ON_SURFACE, dim = f ? ON_PRIMARY_CONTAINER_DIM : ON_SURFACE_VARIANT;
                title.setTextColor(titleColor != 0 && !f ? titleColor : main);
                sub.setTextColor(dim); value.setTextColor(f ? main : dim);
                lead.setTextColor(f ? main : leadColor);
                lead.setTypeface(symbols(getContext(), f));
                left.setTextColor(dim); right.setTextColor(dim); trail.setTextColor(f ? main : trailColor);
                left.setVisibility(adjustable && f ? VISIBLE : adjustable ? INVISIBLE : GONE);
                right.setVisibility(left.getVisibility());
            });
        }

        private int leadColor = ON_SURFACE_VARIANT, titleColor, trailColor = ON_SURFACE_VARIANT;
        private boolean adjustable;

        Row icon(int codepoint) { setIcon(lead, codepoint); lead.setVisibility(VISIBLE); return this; }
        Row iconColor(int color) { leadColor = color; lead.setTextColor(color); return this; }
        Row titleColor(int color) { titleColor = color; title.setTextColor(color); return this; }
        Row sub(CharSequence s) { sub.setText(s); sub.setVisibility(s == null || s.length() == 0 ? GONE : VISIBLE); return this; }
        Row value(CharSequence s) { value.setText(s); return this; }
        /** Trailing icon instead of a value, e.g. a signal-strength or check mark. */
        Row trailing(int codepoint) { if (codepoint != 0) setIcon(trail, codepoint); trail.setVisibility(codepoint == 0 ? GONE : VISIBLE); return this; }
        Row trailColor(int color) { trailColor = color; if (!isFocused()) trail.setTextColor(color); return this; }
        /** Row that opens another screen: trailing chevron. */
        Row nav() { return trailing(I_CHEVRON_RIGHT); }
        Row onClick(Runnable r) { setOnClickListener(v -> r.run()); return this; }

        Row adjustable() {
            adjustable = true;
            left.setVisibility(INVISIBLE); right.setVisibility(INVISIBLE);
            return this;
        }
    }

    interface Stepper { String step(int dir); }   // dir: -1 / +1, or 0 to just read the current label
    interface IntSetter { void set(int v); }
    interface BoolSetter { void set(boolean v); }

    /** Row changed with D-pad left/right (OK steps forward); chevrons appear while focused. */
    static Row adjust(Context c, CharSequence title, Stepper s) {
        Row r = new Row(c, title).adjustable();
        r.value(s.step(0));
        r.setOnKeyListener((v, code, e) -> {
            int dir = code == KeyEvent.KEYCODE_DPAD_LEFT ? -1 : code == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : 0;
            if (dir == 0) return false;
            if (e.getAction() == KeyEvent.ACTION_DOWN) r.value(s.step(dir));
            return true;
        });
        r.setOnClickListener(v -> r.value(s.step(1)));
        return r;
    }

    static Row slider(Context c, CharSequence title, int min, int max, int step, int start, IntSetter set) {
        final int[] cur = {start};
        return adjust(c, title, dir -> {
            if (dir != 0) {
                int n = Math.max(min, Math.min(max, cur[0] + dir * step));
                if (n != cur[0]) { cur[0] = n; set.set(n); }
            }
            return String.valueOf(cur[0]);
        });
    }

    static Row choice(Context c, CharSequence title, String[] opts, int start, IntSetter set) {
        final int[] cur = {Math.max(0, Math.min(opts.length - 1, start))};
        return adjust(c, title, dir -> {
            if (dir != 0 && opts.length > 1) {
                cur[0] = (cur[0] + dir + opts.length) % opts.length;
                set.set(cur[0]);
            }
            return opts.length == 0 ? "-" : opts[cur[0]];
        });
    }

    /** On/off row with a Material toggle icon; OK or left/right flips it. */
    static Row toggle(Context c, CharSequence title, boolean start, BoolSetter set) {
        Row r = new Row(c, title);
        final boolean[] on = {start};
        Runnable show = () -> {
            r.trailing(on[0] ? I_TOGGLE_ON : I_TOGGLE_OFF);
            r.trail.setTypeface(symbols(c, on[0]));
            r.trail.setTextSize(30);
            r.trailColor(on[0] ? PRIMARY : ON_SURFACE_VARIANT);
        };
        show.run();
        View.OnClickListener flip = v -> { on[0] = !on[0]; set.set(on[0]); show.run(); };
        r.setOnClickListener(flip);
        r.setOnKeyListener((v, code, e) -> {
            if (code != KeyEvent.KEYCODE_DPAD_LEFT && code != KeyEvent.KEYCODE_DPAD_RIGHT) return false;
            if (e.getAction() == KeyEvent.ACTION_DOWN && (code == KeyEvent.KEYCODE_DPAD_RIGHT) != on[0]) flip.onClick(v);
            return true;
        });
        return r;
    }
}
