package local.prism;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Continue Watching (tvOS-Launcher's top shelf): what each app last played, from the media sessions apps publish.
 * One entry per app (title, subtitle, position, artwork); music-length items are skipped, finished ones dropped,
 * and anything not played for 7 days expires.
 */
final class Watching {
    static final class Item { String pkg, title, sub, line = "", id = "", type = ""; long pos, dur, at; File art, backdrop, logo; }

    private static final String PREFS = "watching";
    private static final long MIN_DUR = 5 * 60_000L, EXPIRE = 7 * 86_400_000L;
    private static final int MAX = 6;
    private static final Map<android.media.session.MediaSession.Token, MediaController.Callback> watched = new HashMap<>();
    private static MediaSessionManager.OnActiveSessionsChangedListener listener;

    /** Start recording (idempotent): called from Home and the click service, both in Prism's long-lived process. */
    static synchronized void start(Context any) {
        if (listener != null) return;
        Context c = any.getApplicationContext();
        Handler h = new Handler(Looper.getMainLooper());
        try {
            MediaSessionManager m = c.getSystemService(MediaSessionManager.class);
            listener = list -> { if (list != null) for (MediaController mc : list) follow(c, mc, h); push(c, h); };
            m.addOnActiveSessionsChangedListener(listener, null, h);
            listener.onActiveSessionsChanged(m.getActiveSessions(null));
        } catch (Exception e) { android.util.Log.w(Sys.TAG, "watching: " + e); listener = null; }
    }

    private static void follow(Context c, MediaController mc, Handler h) {
        android.media.session.MediaSession.Token key = mc.getSessionToken();
        if (watched.containsKey(key) || mc.getPackageName().equals(c.getPackageName())) return;
        MediaController.Callback cb = new MediaController.Callback() {
            @Override public void onPlaybackStateChanged(PlaybackState s) { record(c, mc); push(c, h); }
            @Override public void onMetadataChanged(MediaMetadata m) { record(c, mc); }
            @Override public void onSessionDestroyed() { watched.remove(key); push(c, h); }
        };
        watched.put(key, cb);
        mc.registerCallback(cb, h);
        record(c, mc);
    }

    private static String sent = "";
    private static Runnable pendingPush;

    /**
     * Tells Home Assistant (event prism_playback {state: playing|paused|idle, app}) when playback starts, pauses or
     * stops, so automations react at once instead of waiting for the ADB integration's poll. "playing" goes out
     * immediately; the others wait 1.5 s so skipping to the next video does not flicker the lights. Buffering keeps
     * the last state.
     */
    private static void push(Context c, Handler h) {
        String state = null, app = "";
        try {
            boolean paused = false, busy = false;
            for (MediaController mc : c.getSystemService(MediaSessionManager.class).getActiveSessions(null)) {
                PlaybackState s = mc.getPlaybackState();
                if (s == null || mc.getPackageName().equals(c.getPackageName())) continue;
                int st = s.getState();
                if (st == PlaybackState.STATE_PLAYING) { state = "playing"; app = mc.getPackageName(); break; }
                if (st == PlaybackState.STATE_BUFFERING || st == PlaybackState.STATE_CONNECTING) busy = true;
                if (st == PlaybackState.STATE_PAUSED) paused = true;
            }
            if (state == null) state = busy ? null : paused ? "paused" : "idle";
        } catch (Exception e) { return; }
        if (pendingPush != null) h.removeCallbacks(pendingPush);
        pendingPush = null;
        if (state == null || state.equals(sent) || !HA.on(c)) return;
        String st = state, a = app;
        pendingPush = () -> {
            pendingPush = null;
            sent = st;
            new Thread(() -> { try { HA.event(c, "prism_playback", new JSONObject().put("state", st).put("app", a)); }
                catch (Exception e) { android.util.Log.w(Sys.TAG, "ha playback: " + e); } }).start();
        };
        h.postDelayed(pendingPush, "playing".equals(state) ? 0 : 1500);
    }

    private static void record(Context c, MediaController mc) {
        MediaMetadata m = mc.getMetadata();
        PlaybackState s = mc.getPlaybackState();
        if (m == null || s == null) return;
        int st = s.getState();
        if (st != PlaybackState.STATE_PLAYING && st != PlaybackState.STATE_PAUSED) return;
        CharSequence title = m.getDescription().getTitle();
        long dur = m.getLong(MediaMetadata.METADATA_KEY_DURATION);
        if (title == null || title.length() == 0 || dur < MIN_DUR) return;   // music, clips and live streams
        long pos = s.getPosition();
        if (st == PlaybackState.STATE_PLAYING && s.getLastPositionUpdateTime() > 0)
            pos += (long) ((android.os.SystemClock.elapsedRealtime() - s.getLastPositionUpdateTime()) * s.getPlaybackSpeed());
        String pkg = mc.getPackageName();
        SharedPreferences p = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (pos > dur * 0.95) { remove(c, pkg); return; }   // finished
        CharSequence sub = m.getDescription().getSubtitle();
        String before = p.getString(pkg, null);
        boolean sameTitle = before != null && before.contains(JSONObject.quote(title.toString()));
        try {
            JSONObject o = new JSONObject().put("title", title.toString()).put("sub", sub == null ? "" : sub.toString())
                    .put("pos", Math.max(0, pos)).put("dur", dur).put("at", System.currentTimeMillis());
            p.edit().putString(pkg, o.toString()).apply();
        } catch (Exception ignored) { }
        if (!sameTitle || !art(c, pkg).exists()) saveArt(c, pkg, m);
        if (!sameTitle) lookup(c, pkg, title.toString(), sub == null ? "" : sub.toString());
    }

    private static void saveArt(Context c, String pkg, MediaMetadata m) {
        Bitmap b = null;
        for (String k : new String[]{MediaMetadata.METADATA_KEY_ART, MediaMetadata.METADATA_KEY_ALBUM_ART, MediaMetadata.METADATA_KEY_DISPLAY_ICON})
            if (b == null) b = m.getBitmap(k);
        String uri = null;
        for (String k : new String[]{MediaMetadata.METADATA_KEY_ART_URI, MediaMetadata.METADATA_KEY_ALBUM_ART_URI, MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI}) {
            String u = m.getString(k);
            if (uri == null && u != null && u.startsWith("http")) uri = u;
        }
        File f = art(c, pkg);
        f.getParentFile().mkdirs();
        if (b != null) write(b, f);
        else f.delete();
        if (uri == null) return;
        String url = uri;   // the session's bitmap is capped at ~320 px; the app's own URL is usually full size
        new Thread(() -> {
            try {
                java.net.HttpURLConnection h = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
                h.setConnectTimeout(8000); h.setReadTimeout(15000);
                try (java.io.InputStream in = h.getInputStream()) {
                    Bitmap big = BitmapFactory.decodeStream(in);
                    if (big != null) write(big, f);
                }
            } catch (Exception e) { android.util.Log.w(Sys.TAG, "watching art: " + e); }
        }).start();
    }

    private static void write(Bitmap b, File f) {
        if (b.getWidth() > 1280) b = Bitmap.createScaledBitmap(b, 1280, Math.round(1280f * b.getHeight() / b.getWidth()), true);
        File tmp = new File(f.getPath() + ".tmp");
        try (FileOutputStream out = new FileOutputStream(tmp)) { b.compress(Bitmap.CompressFormat.JPEG, 90, out); }
        catch (Exception e) { return; }
        tmp.renameTo(f);
    }

    static File art(Context c, String pkg) { return new File(c.getFilesDir(), "watching/" + pkg + ".jpg"); }

    static File backdrop(Context c, String pkg) { return new File(c.getFilesDir(), "watching/" + pkg + ".bg.jpg"); }
    static File logo(Context c, String pkg) { return new File(c.getFilesDir(), "watching/" + pkg + ".logo.png"); }

    static void remove(Context c, String pkg) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(pkg).apply();
        c.getSharedPreferences(META, Context.MODE_PRIVATE).edit().remove(pkg).apply();
        art(c, pkg).delete(); backdrop(c, pkg).delete(); logo(c, pkg).delete();
    }

    private static final String META = "watching_meta";
    private static final java.util.Set<String> tried = new java.util.HashSet<>();
    /** Set by Home: called on the main thread when a lookup has brought artwork. */
    static Runnable changed;
    private static final java.util.regex.Pattern EPISODE = java.util.regex.Pattern.compile("S\\d+\\s*:?\\s*E\\d+", java.util.regex.Pattern.CASE_INSENSITIVE);

    /**
     * Session artwork is a small poster at best. Like tvOS-Launcher's top shelf, find the title in Cinemeta (Stremio's
     * free catalogue, no key; Nuvio uses the same ids) for a 1920x1080 backdrop, the title's logo, year, genres and
     * rating. Only an exact name match is used (and the year, when the app gives one); YouTube videos are skipped.
     */
    private static void lookup(Context c, String pkg, String title, String sub) {
        c.getSharedPreferences(META, Context.MODE_PRIVATE).edit().remove(pkg).apply();
        backdrop(c, pkg).delete(); logo(c, pkg).delete();
        if (pkg.contains("youtube") || pkg.contains("smarttube")) return;
        new Thread(() -> {
            try {
                String type = EPISODE.matcher(sub).find() ? "series" : "movie";
                String year = sub.matches("\\d{4}") ? sub : null;
                JSONObject hit = null;
                org.json.JSONArray metas = new JSONObject(get("https://v3-cinemeta.strem.io/catalog/" + type + "/top/search="
                        + java.net.URLEncoder.encode(title, "UTF-8") + ".json")).optJSONArray("metas");
                for (int i = 0; metas != null && i < metas.length() && hit == null; i++) {
                    JSONObject o = metas.getJSONObject(i);
                    if (o.optString("name").equalsIgnoreCase(title) && (year == null || o.optString("releaseInfo").startsWith(year))) hit = o;
                }
                if (hit == null) return;
                JSONObject meta = new JSONObject(get("https://v3-cinemeta.strem.io/meta/" + type + "/" + hit.getString("id") + ".json")).getJSONObject("meta");
                List<String> parts = new ArrayList<>();
                String rel = meta.optString("releaseInfo");
                if (!rel.isEmpty()) parts.add(rel.trim());
                parts.add(type.equals("series") ? "Series" : "Movie");
                org.json.JSONArray g = meta.optJSONArray("genres");
                if (g != null && g.length() > 0) parts.add(g.length() > 1 ? g.getString(0) + " \u00B7 " + g.getString(1) : g.getString(0));
                String rating = meta.optString("imdbRating");
                if (!rating.isEmpty()) parts.add("\u2605 " + rating);
                String bg = meta.optString("background"), lg = meta.optString("logo");
                if (!bg.isEmpty()) download(bg.replace("/medium/", "/large/"), backdrop(c, pkg));
                if (!lg.isEmpty()) download(lg, logo(c, pkg));
                c.getSharedPreferences(META, Context.MODE_PRIVATE).edit()
                        .putString(pkg, new JSONObject().put("title", title).put("line", android.text.TextUtils.join("  \u00B7  ", parts))
                                .put("id", hit.getString("id")).put("type", type).toString()).commit();
                new Handler(Looper.getMainLooper()).post(() -> { if (changed != null) changed.run(); });
            } catch (Exception e) { android.util.Log.w(Sys.TAG, "watching lookup: " + e); }
        }).start();
    }

    private static String get(String url) throws Exception {
        java.net.HttpURLConnection h = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
        h.setConnectTimeout(8000); h.setReadTimeout(15000);
        try (java.io.InputStream in = h.getInputStream()) {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
            return out.toString("UTF-8");
        }
    }

    private static void download(String url, File f) throws Exception {
        java.net.HttpURLConnection h = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
        h.setConnectTimeout(8000); h.setReadTimeout(20000);
        f.getParentFile().mkdirs();
        File tmp = new File(f.getPath() + ".tmp");
        try (java.io.InputStream in = h.getInputStream(); FileOutputStream out = new FileOutputStream(tmp)) {
            byte[] buf = new byte[16384];
            for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
        }
        tmp.renameTo(f);
    }

    /**
     * Resume on the home shelf. Opening the app alone lands on its home page, so:
     *  1. the app still has its (paused) session: bring its player forward (session activity) and send play;
     *  2. Nuvio was closed: nuvio://<type>/<imdb id> opens the title's page, where Nuvio's own Resume is
     *     (its deep links can't start playback, see NuvioTV DeepLinkParser);
     *  3. otherwise just open the app.
     */
    static boolean resume(Context c, Item it) {
        try {
            for (MediaController mc : c.getSystemService(MediaSessionManager.class).getActiveSessions(null)) {
                if (!mc.getPackageName().equals(it.pkg) || mc.getMetadata() == null) continue;
                android.app.PendingIntent pi = mc.getSessionActivity();
                if (pi != null) pi.send();
                else c.startActivity(c.getPackageManager().getLaunchIntentForPackage(it.pkg).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK));
                new Handler(Looper.getMainLooper()).postDelayed(() -> mc.getTransportControls().play(), 800);
                return true;
            }
        } catch (Exception e) { android.util.Log.w(Sys.TAG, "resume session: " + e); }
        if (it.pkg.equals("com.nuvio.tv") && !it.id.isEmpty())
            try {
                c.startActivity(new android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("nuvio://" + it.type + "/" + it.id))
                        .setPackage(it.pkg).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK | android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP));
                return true;
            } catch (Exception e) { android.util.Log.w(Sys.TAG, "resume nuvio: " + e); }
        return false;
    }

    /** Newest first, at most six, expired ones dropped. */
    static List<Item> list(Context c) {
        List<Item> out = new ArrayList<>();
        long now = System.currentTimeMillis();
        for (Map.Entry<String, ?> e : c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getAll().entrySet()) {
            try {
                JSONObject o = new JSONObject((String) e.getValue());
                Item i = new Item();
                i.pkg = e.getKey(); i.title = o.getString("title"); i.sub = o.optString("sub");
                i.pos = o.getLong("pos"); i.dur = o.getLong("dur"); i.at = o.getLong("at");
                i.art = art(c, i.pkg);
                JSONObject meta = new JSONObject(c.getSharedPreferences(META, Context.MODE_PRIVATE).getString(i.pkg, "{}"));
                if (i.title.equals(meta.optString("title"))) {   // the lookup belongs to this title
                    i.line = meta.optString("line"); i.backdrop = backdrop(c, i.pkg); i.logo = logo(c, i.pkg);
                    i.id = meta.optString("id"); i.type = meta.optString("type");
                    if (i.id.isEmpty() && tried.add(i.pkg + "|" + i.title)) lookup(c, i.pkg, i.title, i.sub);   // saved before ids were kept
                } else if (tried.add(i.pkg + "|" + i.title)) lookup(c, i.pkg, i.title, i.sub);   // recorded before lookups existed, or offline
                if (now - i.at > EXPIRE) remove(c, i.pkg); else out.add(i);
            } catch (Exception ignored) { }
        }
        out.sort((a, b) -> Long.compare(b.at, a.at));
        return out.size() > MAX ? out.subList(0, MAX) : out;
    }
}
