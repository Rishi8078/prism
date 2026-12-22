package local.prism;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.media.AudioManager;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextClock;
import android.widget.TextView;

/**
 * The Control Centre. Laid out like APL Launcher's (launcher.css .cc, MIT): a 542 px panel 32 px from the top
 * and 60 px from the right, a square power tile beside two pills, 113 px pills, a volume slider. Focused tiles
 * turn white. Like tvOS-Launcher's Control Panel (Apache-2.0) it sits over a blurred screenshot of the
 * screen (taken by CtrlAct, which hosts it).
 */
final class Panel extends FrameLayout {
    private static final int CELL = 113, COL = 240, GAP = 14;
    static final int[] TIMER = {0, 15, 30, 60, 90};   // sleep timer steps, minutes

    private final Context c;
    private final Runnable done;   // removes the panel (finishes the activity, or removes the overlay)
    private final AudioManager audio;
    private final ImageView backdrop;
    private final View dim, sleepTile;
    private final LinearLayout panel;
    private TextView volValue, timerSub;
    private View volBar;
    private boolean shown, closing;
    private View first;   // focused on opening: play/pause when something is playing, else Sleep
    private android.media.session.MediaController media;
    private final android.media.session.MediaController.Callback mediaCb = new android.media.session.MediaController.Callback() {
        @Override public void onPlaybackStateChanged(android.media.session.PlaybackState st) { showMedia(); }
        @Override public void onMetadataChanged(android.media.MediaMetadata m) { showMedia(); }
    };
    private ImageView npArt;
    private TextView npTitle, npArtist, npPlay;

    private int px(float v) { return Home.apl(c, v); }

    Panel(Context c, Runnable done) {
        super(c);
        this.c = c; this.done = done;
        audio = c.getSystemService(AudioManager.class);
        backdrop = new ImageView(c);
        backdrop.setScaleType(ImageView.ScaleType.FIT_XY);
        backdrop.setAlpha(0f);
        addView(backdrop, new LayoutParams(-1, -1));
        dim = new View(c);
        dim.setBackground(new GradientDrawable(GradientDrawable.Orientation.RIGHT_LEFT, new int[]{0xB3000000, 0x80000000, 0x59000000}));
        dim.setOnClickListener(v -> close());
        addView(dim, new LayoutParams(-1, -1));

        panel = new LinearLayout(c);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setClipChildren(false); panel.setClipToPadding(false);
        panel.setPadding(px(24), 0, px(24), 0);
        LayoutParams plp = new LayoutParams(px(542), -2, Gravity.END | Gravity.TOP);
        plp.topMargin = px(32); plp.rightMargin = px(60);
        addView(panel, plp);

        // head: the time, and a round button for Prism's settings
        LinearLayout head = row();
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextClock clock = new TextClock(c);
        clock.setFormat24Hour("HH:mm"); clock.setFormat12Hour("h:mm");
        clock.setTextColor(0xFFFFFFFF);
        clock.setTextSize(TypedValue.COMPLEX_UNIT_PX, px(34));
        clock.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD));
        clock.setPadding(px(6), 0, 0, 0);
        head.addView(clock, new LinearLayout.LayoutParams(0, -2, 1));
        TextView gear = Ui.icon(c, Ui.I_SETTINGS, 10, 0xFFFFFFFF);
        gear.setTextSize(TypedValue.COMPLEX_UNIT_PX, px(32));
        gear.setGravity(Gravity.CENTER);
        style(gear, px(30), 1.1f, new TextView[]{gear});
        gear.setContentDescription("Settings");
        gear.setOnClickListener(v -> open(new Intent(c, SettingsAct.class)));
        head.addView(gear, new LinearLayout.LayoutParams(px(60), px(60)));
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(-1, px(60));
        hlp.bottomMargin = px(12);
        panel.addView(head, hlp);

        View np = nowPlaying();
        if (np != null) panel.addView(np, cell(-1, 124, 0, GAP));

        // power tile beside Wi-Fi and Bluetooth
        LinearLayout main = row();
        String[] ha = HA.on(c) ? HA.entities(c) : new String[0];
        if (ha.length > 0) {   // Home Assistant's light takes the Sleep tile's place
            View[] t = new View[1];
            t[0] = tile(true, Ui.I_LIGHT, "Lights", null, () -> haPress(t[0], ha[0]));
            sleepTile = t[0];
            haRefresh(sleepTile, ha[0], 0);
        } else sleepTile = tile(true, Ui.I_POWER, "Sleep", null, this::sleep);
        main.addView(sleepTile, new LinearLayout.LayoutParams(px(COL), px(CELL * 2 + GAP)));
        LinearLayout right = new LinearLayout(c);
        right.setOrientation(LinearLayout.VERTICAL);
        right.setClipChildren(false);
        right.addView(tile(false, Ui.I_WIFI, "Wi-Fi", wifiName(), () -> open(new Intent(c, WifiAct.class))), cell(COL, CELL, 0, GAP));
        right.addView(tile(false, Ui.I_BLUETOOTH, "Bluetooth", btState(), () -> open(new Intent(c, BtAct.class))), cell(COL, CELL, 0, 0));
        main.addView(right, cell(COL, CELL * 2 + GAP, GAP, 0));
        panel.addView(main, cell(-1, -2, 0, GAP));

        LinearLayout pills = row();
        pills.addView(tile(false, Ui.I_TV, "Input", "HDMI source", () -> open(new Intent().setClassName("com.softwinner.awsource", "com.softwinner.awsource.MainActivity"))), cell(COL, CELL, 0, 0));
        pills.addView(tile(false, Ui.I_FIT_SCREEN, "Keystone", "Adjust corners", () -> open(new Intent(c, KeystoneAct.class))), cell(COL, CELL, GAP, 0));
        panel.addView(pills, cell(-1, -2, 0, GAP));

        LinearLayout more = row();
        more.addView(tile(false, Ui.I_FOCUS, "Focus", "Autofocus", () -> { try { Sys.focusNow(c); } catch (Exception e) { } done.run(); }), cell(COL, CELL, 0, 0));
        View timer = tile(false, Ui.I_SCHEDULE, "Sleep timer", timerState(c), this::cycleTimer);
        timerSub = (TextView) timer.getTag();
        more.addView(timer, cell(COL, CELL, GAP, 0));
        panel.addView(more, cell(-1, -2, 0, GAP));

        panel.addView(volume(), cell(-1, CELL, 0, 0));
        setAlpha(0f);
    }

    /** Shows the panel, over `blurred` (a blurred screenshot) when there is one. Runs once. */
    void show(Bitmap blurred) {
        if (shown) return;
        shown = true;
        if (blurred != null) {
            backdrop.setImageBitmap(blurred);
            backdrop.setColorFilter(0x40000000);
            backdrop.setAlpha(1f);
        }
        (first != null ? first : sleepTile).requestFocus();
        // tvOS-Launcher's reveal: everything fades in (180 ms) while the panel slides down 10 px (240 ms, ease-out)
        panel.setTranslationY(-px(10));
        animate().alpha(1).setDuration(180).start();
        panel.animate().translationY(0).setDuration(240).setInterpolator(new android.view.animation.PathInterpolator(0.2f, 0f, 0f, 1f)).start();
    }

    /** Like tvOS-Launcher: no exit animation, the panel just goes. */
    void close() {
        if (closing) return;
        closing = true;
        done.run();
    }

    // ---- now playing: the active media session (Spotify, YouTube, ...); Prism holds MEDIA_CONTENT_CONTROL ----

    private View nowPlaying() {
        try {
            java.util.List<android.media.session.MediaController> all = c.getSystemService(android.media.session.MediaSessionManager.class).getActiveSessions(null);
            for (android.media.session.MediaController m : all) {
                if (m.getMetadata() == null) continue;
                if (media == null) media = m;
                android.media.session.PlaybackState st = m.getPlaybackState();
                if (st != null && st.getState() == android.media.session.PlaybackState.STATE_PLAYING) { media = m; break; }
            }
        } catch (Exception e) { android.util.Log.w(Sys.TAG, "sessions: " + e); }
        if (media == null) return null;

        LinearLayout card = row();
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(px(14), 0, px(14), 0);
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0xFF363944, 0xFF24262E});
        bg.setCornerRadius(px(36)); bg.setStroke(Math.max(1, px(1.5f)), 0x18FFFFFF);
        card.setBackground(bg);
        card.setElevation(px(8));

        npArt = new ImageView(c);
        npArt.setScaleType(ImageView.ScaleType.CENTER_CROP);
        npArt.setBackground(pill(0x1FFFFFFF, px(18)));
        npArt.setClipToOutline(true);
        card.addView(npArt, new LinearLayout.LayoutParams(px(96), px(96)));

        LinearLayout txt = new LinearLayout(c);
        txt.setOrientation(LinearLayout.VERTICAL);
        npTitle = Ui.text(c, "", 10, 0xFFFFFFFF, true);
        npTitle.setTextSize(TypedValue.COMPLEX_UNIT_PX, px(24));
        npTitle.setSingleLine(); npTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        npArtist = Ui.text(c, "", 10, 0x9EFFFFFF, false);
        npArtist.setTextSize(TypedValue.COMPLEX_UNIT_PX, px(19));
        npArtist.setSingleLine(); npArtist.setEllipsize(android.text.TextUtils.TruncateAt.END);
        txt.addView(npTitle); txt.addView(npArtist);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, -2, 1); tl.leftMargin = px(16); tl.rightMargin = px(8);
        card.addView(txt, tl);

        card.addView(mediaButton(Ui.I_PREV, "Previous", () -> media.getTransportControls().skipToPrevious()), new LinearLayout.LayoutParams(px(56), px(56)));
        npPlay = mediaButton(Ui.I_PLAY, "Play or pause", () -> {
            android.media.session.PlaybackState st = media.getPlaybackState();
            if (st != null && st.getState() == android.media.session.PlaybackState.STATE_PLAYING) media.getTransportControls().pause();
            else media.getTransportControls().play();
        });
        LinearLayout.LayoutParams ml = new LinearLayout.LayoutParams(px(56), px(56)); ml.leftMargin = ml.rightMargin = px(6);
        card.addView(npPlay, ml);
        card.addView(mediaButton(Ui.I_NEXT, "Next", () -> media.getTransportControls().skipToNext()), new LinearLayout.LayoutParams(px(56), px(56)));
        first = npPlay;

        showMedia();
        media.registerCallback(mediaCb);
        return card;
    }

    private TextView mediaButton(int icon, String name, Runnable r) {
        TextView b = Ui.icon(c, icon, 10, 0xFFFFFFFF);
        b.setTextSize(TypedValue.COMPLEX_UNIT_PX, px(34));
        b.setGravity(Gravity.CENTER);
        style(b, px(28), 1.15f, new TextView[]{b});
        b.setBackground(new StateListDrawable() {{   // no tile behind the buttons until focused
            addState(new int[]{android.R.attr.state_focused}, pill(0xFFF5F5F7, px(28)));
            addState(new int[]{}, pill(0x00000000, px(28)));
        }});
        b.setElevation(0);
        b.setContentDescription(name);
        b.setOnClickListener(v -> { try { r.run(); } catch (Exception ignored) { } });
        return b;
    }

    private void showMedia() {
        android.media.MediaMetadata m = media.getMetadata();
        if (m != null) {
            CharSequence t = m.getText(android.media.MediaMetadata.METADATA_KEY_TITLE);
            CharSequence a = m.getText(android.media.MediaMetadata.METADATA_KEY_ARTIST);
            if (a == null) a = m.getText(android.media.MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE);
            npTitle.setText(t != null ? t : "Now playing");
            npArtist.setText(a != null ? a : appName(media.getPackageName()));
            Bitmap art = m.getBitmap(android.media.MediaMetadata.METADATA_KEY_ALBUM_ART);
            if (art == null) art = m.getBitmap(android.media.MediaMetadata.METADATA_KEY_ART);
            if (art == null) art = m.getBitmap(android.media.MediaMetadata.METADATA_KEY_DISPLAY_ICON);
            if (art != null) npArt.setImageBitmap(art);
            else try { npArt.setImageDrawable(c.getPackageManager().getApplicationIcon(media.getPackageName())); } catch (Exception ignored) { }
        }
        android.media.session.PlaybackState st = media.getPlaybackState();
        npPlay.setText(String.valueOf((char) (st != null && st.getState() == android.media.session.PlaybackState.STATE_PLAYING ? Ui.I_PAUSE : Ui.I_PLAY)));
    }

    private String appName(String pkg) {
        try { return c.getPackageManager().getApplicationLabel(c.getPackageManager().getApplicationInfo(pkg, 0)).toString(); }
        catch (Exception e) { return pkg; }
    }

    @Override protected void onDetachedFromWindow() {
        if (media != null) media.unregisterCallback(mediaCb);
        super.onDetachedFromWindow();
    }

    private void open(Intent i) {
        try { c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); }
        catch (Exception e) { android.widget.Toast.makeText(c, "Not available", android.widget.Toast.LENGTH_SHORT).show(); }
        done.run();
    }

    private void sleep() { goToSleep(c); done.run(); }

    static void goToSleep(Context c) {
        try {
            PowerManager pm = c.getSystemService(PowerManager.class);
            PowerManager.class.getMethod("goToSleep", long.class).invoke(pm, SystemClock.uptimeMillis());
        } catch (Exception e) { android.util.Log.w(Sys.TAG, "sleep: " + e); }
    }

    // ---- sleep timer: Off, 15, 30, 60, 90 minutes; an alarm puts the projector to sleep ----

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences(Home.PREFS, Context.MODE_PRIVATE); }

    private static PendingIntent alarm(Context c) {
        return PendingIntent.getBroadcast(c, 0, new Intent(c, SleepTimer.class), PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    static String timerState(Context c) {
        long left = prefs(c).getLong("sleepAt", 0) - System.currentTimeMillis();
        return left <= 0 ? "Off" : "Sleeps in " + Math.max(1, (left + 59_999) / 60_000) + " min";
    }

    private void cycleTimer() {
        SharedPreferences p = prefs(c);
        boolean on = p.getLong("sleepAt", 0) > System.currentTimeMillis();
        int step = on ? (p.getInt("sleepStep", 0) + 1) % TIMER.length : 1;
        setTimer(c, step);
        timerSub.setText(timerState(c));
    }

    /** Sets the sleep timer to TIMER[step] minutes (0 = off). Also used by the web admin. */
    static void setTimer(Context c, int step) {
        SharedPreferences p = prefs(c);
        AlarmManager am = c.getSystemService(AlarmManager.class);
        if (TIMER[step] == 0) {
            am.cancel(alarm(c));
            p.edit().remove("sleepAt").remove("sleepStep").apply();
        } else {
            long at = System.currentTimeMillis() + TIMER[step] * 60_000L;
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, alarm(c));
            p.edit().putLong("sleepAt", at).putInt("sleepStep", step).apply();
        }
    }

    /** The sleep timer's alarm. */
    public static class SleepTimer extends BroadcastReceiver {
        @Override public void onReceive(Context c, Intent i) {
            prefs(c).edit().remove("sleepAt").remove("sleepStep").apply();
            goToSleep(c);
        }
    }

    // ---- volume slider: Left / Right change it ----
    private View volume() {
        LinearLayout v = row();
        v.setGravity(Gravity.CENTER_VERTICAL);
        v.setPadding(px(24), 0, px(26), 0);
        TextView ic = Ui.icon(c, Ui.I_VOLUME, 10, 0xFFFFFFFF);
        ic.setTextSize(TypedValue.COMPLEX_UNIT_PX, px(40));
        v.addView(ic, new LinearLayout.LayoutParams(px(40), -2));
        FrameLayout track = new FrameLayout(c);
        track.setBackground(pill(0x33FFFFFF, px(8)));
        volBar = new View(c);
        volBar.setBackground(pill(0xFFFFFFFF, px(8)));
        track.addView(volBar, new LayoutParams(0, -1));
        v.addView(track, cell(0, 16, 20, 0));
        ((LinearLayout.LayoutParams) track.getLayoutParams()).weight = 1;
        volValue = Ui.text(c, "", 10, 0xFFFFFFFF, true);
        volValue.setTextSize(TypedValue.COMPLEX_UNIT_PX, px(25));
        volValue.setGravity(Gravity.END);
        v.addView(volValue, cell(56, -2, 20, 0));
        style(v, px(CELL) / 2f, 1.06f, new TextView[]{ic, volValue});
        View.OnFocusChangeListener base = v.getOnFocusChangeListener();
        v.setOnFocusChangeListener((x, f) -> {   // the bar turns dark on the white focused tile
            base.onFocusChange(x, f);
            volBar.setBackground(pill(f ? 0xFF1C1C1E : 0xFFFFFFFF, px(8)));
            track.setBackground(pill(f ? 0x331C1C1E : 0x33FFFFFF, px(8)));
        });
        v.setOnKeyListener((x, code, e) -> {
            if (code != KeyEvent.KEYCODE_DPAD_RIGHT && code != KeyEvent.KEYCODE_DPAD_LEFT) return false;
            if (e.getAction() == KeyEvent.ACTION_DOWN) {
                int s = AudioManager.STREAM_MUSIC, d = code == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : -1;
                audio.setStreamVolume(s, Math.max(0, Math.min(audio.getStreamMaxVolume(s), audio.getStreamVolume(s) + d)), 0);
                showVolume(track);
            }
            return true;
        });
        track.post(() -> showVolume(track));
        return v;
    }

    private void showVolume(View track) {
        int s = AudioManager.STREAM_MUSIC, max = Math.max(1, audio.getStreamMaxVolume(s)), cur = audio.getStreamVolume(s);
        ViewGroup.LayoutParams lp = volBar.getLayoutParams();
        lp.width = track.getWidth() * cur / max;
        volBar.setLayoutParams(lp);
        volValue.setText(String.valueOf(cur * 100 / max));
    }

    // ---- Home Assistant bar: OK toggles a light/switch, runs a scene, locks; sensors are only shown ----

    private void haPress(View t, String id) {
        String state = (String) t.getTag(R_STATE);
        new Thread(() -> {
            try { if (HA.press(c, id, state)) haRefresh(t, id, 600); }
            catch (Exception e) { android.util.Log.w(Sys.TAG, "ha " + id + ": " + e); }
        }).start();
    }

    private static final int R_STATE = 0x7f0f0001;   // view tag key: the entity's last state

    /** Reads the entity (after `delay` ms, so a toggle has landed) and shows its name, state and icon. */
    private void haRefresh(View t, String id, long delay) {
        new Thread(() -> {
            try {
                if (delay > 0) Thread.sleep(delay);
                org.json.JSONObject s = HA.state(c, id), a = s.getJSONObject("attributes");
                String state = s.getString("state"), name = a.optString("friendly_name", id), sub = haSub(id, state, a);
                post(() -> {
                    t.setTag(R_STATE, state);
                    LinearLayout tile = (LinearLayout) t;
                    TextView ic = (TextView) tile.getChildAt(0), ti = (TextView) tile.getChildAt(1);
                    ic.setText(new String(Character.toChars(haIcon(id, state))));
                    ic.setAlpha("on".equals(state) ? 1f : 0.45f);
                    ti.setSingleLine(false); ti.setMaxLines(2); ti.setGravity(Gravity.CENTER);
                    ti.setText(name + "\n" + sub);
                    t.setContentDescription(name + ", " + sub);
                });
            } catch (Exception e) { android.util.Log.w(Sys.TAG, "ha " + id + ": " + e); }
        }).start();
    }

    private static String haSub(String id, String state, org.json.JSONObject a) {
        if ("unavailable".equals(state)) return "Unavailable";
        if (id.startsWith("climate.") && a.has("current_temperature"))
            return a.optString("current_temperature") + "° · " + cap(state);
        if (id.startsWith("light.") && "on".equals(state) && a.has("brightness"))
            return "On · " + Math.round(a.optDouble("brightness") * 100 / 255) + "%";
        if (id.startsWith("scene.") || id.startsWith("script.") || id.contains("button.")) return "Run";
        String unit = a.optString("unit_of_measurement", "");
        return unit.isEmpty() ? cap(state.replace('_', ' ')) : state + " " + unit;
    }

    private static String cap(String s) { return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1); }

    private static int haIcon(String id, String state) {
        boolean on = "on".equals(state) || "open".equals(state) || "playing".equals(state);
        switch (id.substring(0, id.indexOf('.'))) {
            case "light": return Ui.I_LIGHT;
            case "lock": return Ui.I_LOCK;
            case "scene": case "script": case "button": case "input_button": return Ui.I_PLAY;
            case "media_player": return on ? Ui.I_PAUSE : Ui.I_PLAY;
            case "climate": return Ui.I_TUNE;
            case "switch": case "fan": case "input_boolean": case "cover": return on ? Ui.I_TOGGLE_ON : Ui.I_TOGGLE_OFF;
            default: return Ui.I_INFO;
        }
    }

    // ---- status text ----
    @SuppressWarnings("deprecation")
    private String wifiName() {
        android.net.wifi.WifiManager wm = c.getSystemService(android.net.wifi.WifiManager.class);
        if (wm == null || !wm.isWifiEnabled()) return "Off";
        android.net.wifi.WifiInfo i = wm.getConnectionInfo();
        if (i == null || i.getNetworkId() == -1) return "Not connected";
        return i.getSSID().replace("\"", "");
    }

    private String btState() {
        BluetoothAdapter a = BluetoothAdapter.getDefaultAdapter();
        if (a == null || !a.isEnabled()) return "Off";
        try {
            for (BluetoothDevice d : a.getBondedDevices())
                if ((boolean) BluetoothDevice.class.getMethod("isConnected").invoke(d))
                    return d.getName() == null || d.getName().trim().isEmpty() ? "Connected" : d.getName();
        } catch (Exception ignored) {}
        return "On";
    }

    // ---- building blocks ----
    private LinearLayout row() {
        LinearLayout l = new LinearLayout(c);
        l.setClipChildren(false); l.setClipToPadding(false);
        return l;
    }

    private LinearLayout.LayoutParams cell(int w, int h, int left, int bottom) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w > 0 ? px(w) : w, h > 0 ? px(h) : h);
        p.leftMargin = px(left); p.bottomMargin = px(bottom);
        return p;
    }

    private static GradientDrawable pill(int color, float radius) {
        GradientDrawable g = new GradientDrawable(); g.setColor(color); g.setCornerRadius(radius); return g;
    }

    /** APL's tile (dark, light top edge); white with dark content when focused. */
    private void style(View v, float radius, float grow, TextView[] texts) {
        StateListDrawable sl = new StateListDrawable();
        sl.addState(new int[]{android.R.attr.state_focused}, pill(0xFFF5F5F7, radius));
        GradientDrawable glass = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0xFF363944, 0xFF24262E});
        glass.setCornerRadius(radius); glass.setStroke(Math.max(1, px(1.5f)), 0x18FFFFFF);
        sl.addState(new int[]{}, glass);
        v.setBackground(sl);
        v.setFocusable(true); v.setFocusableInTouchMode(true); v.setClickable(true);
        v.setOnTouchListener((x, e) -> { if (e.getAction() == android.view.MotionEvent.ACTION_DOWN) x.requestFocus(); return false; });   // else the first tap only focuses
        v.setElevation(px(8));
        v.setOnFocusChangeListener((x, f) -> {   // tvOS-Launcher: the tile turns white, no grow
            for (TextView t : texts) if (t != null)
                t.setTextColor(!"sub".equals(t.getTag()) ? (f ? 0xFF1C1C1E : 0xFFFFFFFF) : (f ? 0xFF6E6E73 : 0x9EFFFFFF));
        });
    }

    /** The big square tile (icon over title) or a pill (round icon, title and status; its status view is the tile's tag). */
    private View tile(boolean big, int icon, String title, String sub, Runnable r) {
        LinearLayout t = row();
        t.setOrientation(big ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        t.setGravity(big ? Gravity.CENTER : Gravity.CENTER_VERTICAL);
        TextView ic = Ui.icon(c, icon, 10, 0xFFFFFFFF);
        ic.setTextSize(TypedValue.COMPLEX_UNIT_PX, px(big ? 84 : 30));
        ic.setGravity(Gravity.CENTER);
        TextView ti = Ui.text(c, title, 10, 0xFFFFFFFF, true);
        ti.setTextSize(TypedValue.COMPLEX_UNIT_PX, px(big ? 26 : 24));
        ti.setSingleLine(); ti.setEllipsize(android.text.TextUtils.TruncateAt.END);
        TextView su = null;
        if (big) {
            t.addView(ic);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2); lp.topMargin = px(16);
            t.addView(ti, lp);
        } else {
            t.setPadding(px(16), 0, px(16), 0);
            ic.setBackground(new GradientDrawable() {{ setShape(OVAL); setColor(0x1FFFFFFF); }});
            t.addView(ic, new LinearLayout.LayoutParams(px(48), px(48)));
            LinearLayout txt = new LinearLayout(c);
            txt.setOrientation(LinearLayout.VERTICAL);
            txt.addView(ti);
            su = Ui.text(c, sub, 10, 0x9EFFFFFF, false);
            su.setTextSize(TypedValue.COMPLEX_UNIT_PX, px(19));
            su.setSingleLine(); su.setEllipsize(android.text.TextUtils.TruncateAt.END);
            su.setTag("sub");
            txt.addView(su);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1); lp.leftMargin = px(12);
            t.addView(txt, lp);
        }
        style(t, big ? px(44) : px(CELL) / 2f, 1.06f, new TextView[]{ic, ti, su});
        t.setContentDescription(title);
        t.setTag(su);
        t.setOnClickListener(v -> r.run());
        return t;
    }
}
