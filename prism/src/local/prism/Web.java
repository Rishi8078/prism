package local.prism;

import android.app.ActivityManager;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;
import android.view.InputDevice;
import android.view.InputEvent;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;
import android.view.MotionEvent;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Remote admin in a browser at http://<projector>:2324 (layout after Kiosk Satellite's remote administration):
 * live screen, remote control, status, picture, projection, sound, apps, logs and backup.
 * Page = assets/web/index.html; everything else is JSON under /api/.
 * Auth: password in prefs "webPass" (made on first start, shown in Settings), session cookie SameSite=Strict,
 * and every POST must carry the X-Prism header, which a cross-site form can't send.
 */
final class Web {
    static final int PORT = 2324;
    private static final String COOKIE = "prism_session";
    private static final Set<String> sessions = Collections.synchronizedSet(new HashSet<>());
    private static boolean started, mdns;
    private static Context c;

    /** Idempotent; called from Clicks.watch, which runs on boot, on Prism updates and when Home resumes. */
    static synchronized void start(Context any) {
        if (started) return;
        started = true;
        c = any.getApplicationContext();
        password(c);
        ExecutorService pool = Executors.newFixedThreadPool(4);
        Thread t = new Thread(() -> {
            try (ServerSocket ss = new ServerSocket(PORT)) {
                while (true) {
                    Socket s = ss.accept();
                    pool.execute(() -> handle(s));
                }
            } catch (Exception e) { Log.e(Sys.TAG, "web server stopped", e); synchronized (Web.class) { started = false; } }
        }, "prism-web");
        t.setDaemon(true);
        t.start();
        if (mdns) return;
        mdns = true;
        // Wi-Fi drops multicast unless an app holds this lock
        WifiManager.MulticastLock lock = c.getSystemService(WifiManager.class).createMulticastLock("prism-mdns");
        lock.setReferenceCounted(false);
        lock.acquire();
        Thread m = new Thread(Mdns::run, "prism-mdns");
        m.setDaemon(true);
        m.start();
    }

    static String password(Context c) {
        SharedPreferences p = c.getSharedPreferences(Home.PREFS, Context.MODE_PRIVATE);
        String pw = p.getString("webPass", "");
        if (pw.isEmpty()) {
            String abc = "abcdefghjkmnpqrstuvwxyz23456789";
            SecureRandom r = new SecureRandom();
            StringBuilder b = new StringBuilder();
            for (int i = 0; i < 8; i++) b.append(abc.charAt(r.nextInt(abc.length())));
            pw = b.toString();
            p.edit().putString("webPass", pw).apply();
        }
        return pw;
    }

    static String address() {
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (ni.isLoopback() || !ni.isUp()) continue;
                for (InetAddress a : Collections.list(ni.getInetAddresses()))
                    if (a instanceof Inet4Address) return a.getHostAddress();
            }
        } catch (Exception ignored) { }
        return null;
    }

    static String url() { String a = address(); return a == null ? "Not connected" : "http://" + a + ":" + PORT; }

    // ---------------------------------------------------------------- HTTP

    private static final class Req {
        String method, path, query = "", cookie = "", csrf;
        byte[] body = new byte[0];
        String param(String k) {
            for (String kv : query.split("&")) {
                int i = kv.indexOf('=');
                if (i > 0 && kv.substring(0, i).equals(k))
                    try { return java.net.URLDecoder.decode(kv.substring(i + 1), "UTF-8"); } catch (Exception e) { return null; }
            }
            return null;
        }
        JSONObject json() throws Exception { return new JSONObject(new String(body, StandardCharsets.UTF_8)); }
    }

    private static final class Res {
        int code = 200; String type = "application/json"; byte[] body; String extra = "";
        Res(Object json) { this(200, json); }
        Res(int code, Object json) { this.code = code; body = String.valueOf(json).getBytes(StandardCharsets.UTF_8); }
        Res(String type, byte[] body) { this.type = type; this.body = body; }
    }

    private static final Res OK = new Res("{\"ok\":true}");

    private static void handle(Socket s) {
        try (Socket sock = s) {
            sock.setSoTimeout(10_000);
            InputStream in = sock.getInputStream();
            Req r = new Req();
            String[] line = readLine(in).split(" ");
            if (line.length < 2) return;
            r.method = line[0];
            int q = line[1].indexOf('?');
            r.path = q < 0 ? line[1] : line[1].substring(0, q);
            if (q >= 0) r.query = line[1].substring(q + 1);
            int len = 0;
            for (String h; !(h = readLine(in)).isEmpty(); ) {
                int i = h.indexOf(':');
                if (i < 0) continue;
                String k = h.substring(0, i).trim().toLowerCase(Locale.ROOT), v = h.substring(i + 1).trim();
                if (k.equals("content-length")) len = Integer.parseInt(v);
                else if (k.equals("cookie")) r.cookie = v;
                else if (k.equals("x-prism")) r.csrf = v;
            }
            if (len > 2_000_000) return;
            r.body = new byte[len];
            for (int off = 0, n; off < len; off += n) if ((n = in.read(r.body, off, len - off)) < 0) return;

            Res res;
            try { res = route(r); }
            catch (Exception e) { Log.w(Sys.TAG, "web " + r.path, e); res = new Res(500, err(String.valueOf(e.getMessage()))); }
            OutputStream out = sock.getOutputStream();
            out.write(("HTTP/1.1 " + res.code + " OK\r\nContent-Type: " + res.type + "\r\nContent-Length: " + res.body.length
                    + "\r\nCache-Control: no-store\r\nX-Content-Type-Options: nosniff\r\nX-Frame-Options: DENY\r\nConnection: close\r\n"
                    + res.extra + "\r\n").getBytes(StandardCharsets.UTF_8));
            out.write(res.body);
            out.flush();
        } catch (Exception e) { Log.d(Sys.TAG, "web conn: " + e); }
    }

    private static String readLine(InputStream in) throws Exception {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        for (int ch; (ch = in.read()) != -1 && ch != '\n'; ) { if (ch != '\r') b.write(ch); if (b.size() > 8192) break; }
        return b.toString("UTF-8");
    }

    private static JSONObject err(String m) { try { return new JSONObject().put("error", m); } catch (Exception e) { return new JSONObject(); } }

    private static String session(Req r) {
        for (String kv : r.cookie.split(";")) {
            kv = kv.trim();
            if (kv.startsWith(COOKIE + "=")) return kv.substring(COOKIE.length() + 1);
        }
        return null;
    }

    private static Res route(Req r) throws Exception {
        boolean post = r.method.equals("POST");
        if (r.method.equals("GET") && (r.path.equals("/") || r.path.equals("/index.html"))) return asset("web/index.html", "text/html; charset=utf-8");
        if (r.path.equals("/symbols.ttf")) return asset("symbols.ttf", "font/ttf");
        if (r.path.startsWith("/fonts/Inter") && r.path.matches("/fonts/[A-Za-z-]+\\.ttf")) return asset(r.path.substring(1), "font/ttf");
        if (post && r.csrf == null) return new Res(403, err("missing X-Prism header"));

        if (post && r.path.equals("/login")) {
            byte[] want = password(c).getBytes(StandardCharsets.UTF_8), got = r.json().optString("password").getBytes(StandardCharsets.UTF_8);
            if (!MessageDigest.isEqual(want, got)) { Thread.sleep(1000); return new Res(401, err("Wrong password")); }
            byte[] t = new byte[24]; new SecureRandom().nextBytes(t);
            String token = android.util.Base64.encodeToString(t, android.util.Base64.URL_SAFE | android.util.Base64.NO_WRAP | android.util.Base64.NO_PADDING);
            sessions.add(token);
            Res res = new Res("{\"ok\":true}");
            res.extra = "Set-Cookie: " + COOKIE + "=" + token + "; Path=/; HttpOnly; SameSite=Strict; Max-Age=2592000\r\n";
            return res;
        }
        String token = session(r);
        if (token == null || !sessions.contains(token)) return new Res(401, err("login"));
        if (post && r.path.equals("/logout")) { sessions.remove(token); return OK; }

        switch (r.method + " " + r.path) {
            case "GET /api/status": return new Res(status());
            case "GET /api/screen.jpg": return screenshot(r.param("w"));
            case "POST /api/key": key(r.json()); return OK;
            case "POST /api/touch": touch(r.json().getJSONArray("points")); return OK;
            case "POST /api/text": text(r.json().getString("text")); return OK;
            case "POST /api/media": media(r.json().getString("action")); return OK;
            case "POST /api/sleep": Panel.setTimer(c, r.json().getInt("step")); return new Res(status());
            case "POST /api/focus": Sys.focusNow(c); return OK;
            case "GET /api/picture": return new Res(picture());
            case "POST /api/picture": setPicture(r.json()); return new Res(picture());
            case "GET /api/projection": return new Res(projection());
            case "POST /api/projection": return setProjection(r.json());
            case "GET /api/sound": return new Res(sound());
            case "POST /api/sound": setSound(r.json()); return new Res(sound());
            case "GET /api/apps": return new Res(apps());
            case "GET /api/icon": return icon(r.param("pkg"));
            case "POST /api/apps": return app(r.json());
            case "GET /api/logs": return logs(r.param("lines"));
            case "GET /api/backup": return backup();
            case "POST /api/restore": restore(r.json()); return OK;
            case "POST /api/password": return setPassword(r.json(), token);
        }
        return new Res(404, err("not found"));
    }

    private static Res asset(String name, String type) throws Exception {
        try (InputStream in = c.getAssets().open(name)) { return new Res(type, readAll(in)); }
    }

    private static byte[] readAll(InputStream in) throws Exception {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        for (int n; (n = in.read(buf)) > 0; ) b.write(buf, 0, n);
        return b.toByteArray();
    }

    // ---------------------------------------------------------------- status

    private static long[] lastCpu;

    /** CPU busy % since the previous call (the page polls every few seconds). */
    private static synchronized Integer cpu() {
        try (java.io.BufferedReader rd = new java.io.BufferedReader(new java.io.FileReader("/proc/stat"))) {
            String[] f = rd.readLine().trim().split("\\s+");
            long idle = Long.parseLong(f[4]) + Long.parseLong(f[5]), total = 0;
            for (int i = 1; i < f.length; i++) total += Long.parseLong(f[i]);
            long[] prev = lastCpu;
            lastCpu = new long[]{idle, total};
            if (prev == null || total == prev[1]) return null;
            return (int) (100 * (1 - (idle - prev[0]) / (double) (total - prev[1])));
        } catch (Exception e) { return null; }
    }

    private static Integer temp() {
        try (java.io.BufferedReader rd = new java.io.BufferedReader(new java.io.FileReader("/sys/class/thermal/thermal_zone0/temp"))) {
            return Integer.parseInt(rd.readLine().trim()) / 1000;
        } catch (Exception e) { return null; }
    }

    private static String label(String pkg) {
        try { return String.valueOf(c.getPackageManager().getApplicationLabel(c.getPackageManager().getApplicationInfo(pkg, 0))); }
        catch (Exception e) { return pkg; }
    }

    private static MediaController session() {
        MediaController pick = null;
        try {
            for (MediaController m : c.getSystemService(MediaSessionManager.class).getActiveSessions(null)) {
                if (m.getMetadata() == null) continue;
                if (pick == null) pick = m;
                PlaybackState st = m.getPlaybackState();
                if (st != null && st.getState() == PlaybackState.STATE_PLAYING) return m;
            }
        } catch (Exception e) { Log.w(Sys.TAG, "web sessions: " + e); }
        return pick;
    }

    @SuppressWarnings("deprecation")
    private static JSONObject status() throws Exception {
        JSONObject j = new JSONObject();
        String name = Settings.Global.getString(c.getContentResolver(), "device_name");
        j.put("name", name == null ? Build.MODEL : name).put("model", Build.MANUFACTURER + " " + Build.MODEL)
                .put("android", Build.VERSION.RELEASE).put("ip", address()).put("uptime", SystemClock.elapsedRealtime() / 1000)
                .put("cpu", cpu()).put("temp", temp()).put("softOff", SoftOff.Hold.active).put("sleep", Panel.timerState(c))
                .put("clickSound", Clicks.enabled(c)).put("ha", HA.on(c));
        try {
            j.put("prism", c.getPackageManager().getPackageInfo(c.getPackageName(), 0).lastUpdateTime);
        } catch (Exception ignored) { }

        ActivityManager am = c.getSystemService(ActivityManager.class);
        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        am.getMemoryInfo(mi);
        j.put("memTotal", mi.totalMem).put("memAvail", mi.availMem);
        try {
            List<ActivityManager.RunningTaskInfo> t = am.getRunningTasks(1);
            if (!t.isEmpty() && t.get(0).topActivity != null) {
                String pkg = t.get(0).topActivity.getPackageName();
                j.put("foreground", new JSONObject().put("pkg", pkg).put("label", label(pkg)));
            }
        } catch (Exception ignored) { }

        WifiManager wm = c.getSystemService(WifiManager.class);
        JSONObject wifi = new JSONObject().put("on", wm != null && wm.isWifiEnabled());
        WifiInfo wi = wm == null ? null : wm.getConnectionInfo();
        if (wi != null && wi.getNetworkId() != -1)
            wifi.put("ssid", WifiAct.unquote(wi.getSSID())).put("rssi", wi.getRssi()).put("bars", WifiManager.calculateSignalLevel(wi.getRssi(), 5))
                    .put("speed", wi.getLinkSpeed());
        j.put("wifi", wifi);

        BluetoothAdapter ba = BluetoothAdapter.getDefaultAdapter();
        JSONObject bt = new JSONObject().put("on", ba != null && ba.isEnabled());
        JSONArray conn = new JSONArray();
        if (ba != null && ba.isEnabled())
            for (BluetoothDevice d : ba.getBondedDevices())
                try {
                    if (!(boolean) BluetoothDevice.class.getMethod("isConnected").invoke(d)) continue;
                    Object alias = Sys.tryCall(d, "getAlias");
                    conn.put(alias != null ? alias : d.getName() != null ? d.getName() : d.getAddress());
                } catch (Exception ignored) { }
        j.put("bt", bt.put("connected", conn));

        AudioManager au = c.getSystemService(AudioManager.class);
        int s = AudioManager.STREAM_MUSIC;
        j.put("volume", new JSONObject().put("value", au.getStreamVolume(s)).put("max", au.getStreamMaxVolume(s)).put("muted", au.isStreamMute(s)));

        MediaController m = session();
        if (m != null) {
            MediaMetadata md = m.getMetadata();
            PlaybackState st = m.getPlaybackState();
            String title = md.getString(MediaMetadata.METADATA_KEY_TITLE), artist = md.getString(MediaMetadata.METADATA_KEY_ARTIST);
            if (artist == null) artist = md.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE);
            j.put("media", new JSONObject().put("title", title).put("artist", artist).put("app", label(m.getPackageName()))
                    .put("playing", st != null && st.getState() == PlaybackState.STATE_PLAYING)
                    .put("pos", st == null ? 0 : st.getPosition()).put("dur", md.getLong(MediaMetadata.METADATA_KEY_DURATION)));
        }
        return j;
    }

    // ---------------------------------------------------------------- screen and input

    private static Res screenshot(String w) throws Exception {
        android.util.DisplayMetrics dm = new android.util.DisplayMetrics();
        c.getSystemService(android.view.WindowManager.class).getDefaultDisplay().getRealMetrics(dm);
        int width = dm.widthPixels;
        try { width = Math.max(160, Math.min(dm.widthPixels, Integer.parseInt(w))); } catch (Exception ignored) { }
        int height = width * dm.heightPixels / dm.widthPixels;
        Bitmap hw = (Bitmap) Class.forName("android.view.SurfaceControl")
                .getMethod("screenshot", android.graphics.Rect.class, int.class, int.class, int.class)
                .invoke(null, new android.graphics.Rect(), width, height, 0);
        if (hw == null) return new Res(503, err("no screenshot"));
        Bitmap b = hw.copy(Bitmap.Config.ARGB_8888, false);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        b.compress(Bitmap.CompressFormat.JPEG, 75, out);
        b.recycle();
        return new Res("image/jpeg", out.toByteArray());
    }

    private static void inject(InputEvent e) throws Exception {
        Object im = Sys.call(Class.forName("android.hardware.input.InputManager"), "getInstance");
        Sys.call(im, "injectInputEvent", e, 0);
    }

    /** {"key":"DPAD_UP"} (KeyEvent name without KEYCODE_), optional "long":true. */
    private static void key(JSONObject j) throws Exception {
        int code = KeyEvent.keyCodeFromString("KEYCODE_" + j.getString("key"));
        if (code == KeyEvent.KEYCODE_UNKNOWN) throw new IllegalArgumentException("unknown key");
        long t = SystemClock.uptimeMillis();
        inject(new KeyEvent(t, t, KeyEvent.ACTION_DOWN, code, 0, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, InputDevice.SOURCE_KEYBOARD));
        if (j.optBoolean("long")) {
            Thread.sleep(700);
            inject(new KeyEvent(t, SystemClock.uptimeMillis(), KeyEvent.ACTION_DOWN, code, 1, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0,
                    KeyEvent.FLAG_LONG_PRESS, InputDevice.SOURCE_KEYBOARD));
        }
        inject(new KeyEvent(t, SystemClock.uptimeMillis(), KeyEvent.ACTION_UP, code, 0, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, InputDevice.SOURCE_KEYBOARD));
    }

    /**
     * One whole gesture, [[x, y, ms], ...] with x/y as 0..1 of the screen and ms since the finger went down, replayed at
     * its own speed. Sent complete rather than streamed, so a lost connection can't leave a finger down.
     */
    private static synchronized void touch(JSONArray p) throws Exception {
        int n = p.length();
        if (n < 2 || n > 500) throw new IllegalArgumentException("2 to 500 points");
        android.util.DisplayMetrics dm = new android.util.DisplayMetrics();
        c.getSystemService(android.view.WindowManager.class).getDefaultDisplay().getRealMetrics(dm);
        float[] x = new float[n], y = new float[n];
        long[] at = new long[n];
        for (int i = 0; i < n; i++) {   // check everything before the finger goes down
            JSONArray q = p.getJSONArray(i);
            double px = q.getDouble(0), py = q.getDouble(1);
            at[i] = q.getLong(2);
            if (!(px >= 0 && px <= 1 && py >= 0 && py <= 1) || at[i] < (i == 0 ? 0 : at[i - 1]) || at[i] > 10000)
                throw new IllegalArgumentException("bad point");
            x[i] = (float) px * (dm.widthPixels - 1); y[i] = (float) py * (dm.heightPixels - 1);
        }
        long t = SystemClock.uptimeMillis();
        boolean down = false;
        try {
            for (int i = 0; i < n; i++) {
                long wait = t + at[i] - SystemClock.uptimeMillis();
                if (wait > 0) Thread.sleep(wait);
                finger(t, t + at[i], i == 0 ? MotionEvent.ACTION_DOWN : i == n - 1 ? MotionEvent.ACTION_UP : MotionEvent.ACTION_MOVE, x[i], y[i]);
                down = i < n - 1;
            }
        } finally { if (down) finger(t, SystemClock.uptimeMillis(), MotionEvent.ACTION_CANCEL, x[0], y[0]); }
    }

    private static void finger(long down, long now, int action, float x, float y) throws Exception {
        MotionEvent e = MotionEvent.obtain(down, now, action, x, y, 0);
        e.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        inject(e);
    }

    private static void text(String s) throws Exception {
        KeyEvent[] ev = KeyCharacterMap.load(KeyCharacterMap.VIRTUAL_KEYBOARD).getEvents(s.toCharArray());
        if (ev == null) throw new IllegalArgumentException("can't type those characters");
        for (KeyEvent e : ev) inject(e);
    }

    private static void media(String action) {
        MediaController m = session();
        if (m == null) return;
        MediaController.TransportControls t = m.getTransportControls();
        switch (action) {
            case "play": t.play(); break;
            case "pause": t.pause(); break;
            case "next": t.skipToNext(); break;
            case "prev": t.skipToPrevious(); break;
        }
    }

    // ---------------------------------------------------------------- picture

    /** key -> {getter, setter, max}; basic controls use getBasicControl(i). */
    private static final String[][] PQ = {
            {"ct", "getColorTemperature", "setColorTemperature", "2"},   // 3 = User blanked the image once, never offered
            {"gamma", "getGammaFactor", "setGammaFactor", "4"},
            {"dci", "getDCI", "setDCI", "3"},
            {"be", "getBlackExtension", "setBlackExtension", "3"},
            {"backlight", "getBacklight", "setBacklight", "100"},
            {"dbl", "getDynamicBacklight", "setDynamicBacklight", "1"},
            {"tnr", "getTNR", "setTNR", "3"},
            {"snr", "getSNR", "setSNR", "3"},
    };

    private static Object pq() {
        Object pq = PictureAct.pq(c);
        if (pq == null) throw new IllegalStateException("Picture controls are not available");
        return pq;
    }

    private static JSONObject picture() throws Exception {
        Object pq = pq();
        JSONObject j = new JSONObject();
        JSONArray basic = new JSONArray();
        for (int i = 1; i < PictureAct.BASIC.length; i++)
            basic.put(new JSONObject().put("name", PictureAct.BASIC[i]).put("value", Sys.asInt(Sys.tryCall(pq, "getBasicControl", i), 0)));
        j.put("basic", basic);
        for (String[] k : PQ) j.put(k[0], Sys.asInt(Sys.tryCall(pq, k[1]), 0));
        String current = String.valueOf(Sys.tryCall(pq, "getPictureModeName"));
        JSONArray modes = new JSONArray();
        Object raw = Sys.tryCall(pq, "getPictureModeList");
        if (raw instanceof Map) {   // see PictureAct.pictureMode: which side holds the ids isn't documented
            Map<?, ?> map = (Map<?, ?>) raw;
            boolean namesAreValues = map.containsValue(current) && !map.containsKey(current);
            for (Map.Entry<?, ?> e : map.entrySet()) {
                String id = String.valueOf(namesAreValues ? e.getValue() : e.getKey());
                Object other = namesAreValues ? e.getKey() : e.getValue();
                modes.put(new JSONObject().put("id", id).put("label", other instanceof String ? other : id));
            }
        }
        return j.put("modes", modes).put("mode", current)
                .put("labels", new JSONObject().put("levels", new JSONArray(PictureAct.LEVELS)).put("gamma", new JSONArray(PictureAct.GAMMA))
                        .put("ct", new JSONArray(PictureAct.COLOUR_TEMP)).put("onoff", new JSONArray(PictureAct.ON_OFF)));
    }

    // ponytail: no 20 s auto-revert here (the TV screens have one); the page itself is the way back if a value looks wrong.
    private static void setPicture(JSONObject j) throws Exception {
        Object pq = pq();
        if (j.optBoolean("reset")) { Sys.call(pq, "resetAllSettings"); return; }
        if (j.has("mode")) {
            String want = j.getString("mode");
            JSONArray modes = picture().getJSONArray("modes");
            for (int i = 0; i < modes.length(); i++)
                if (modes.getJSONObject(i).getString("id").equals(want)) { Sys.call(pq, "setPictureMode", want); return; }
            throw new IllegalArgumentException("unknown mode");
        }
        int v = j.getInt("value");
        String key = j.getString("key");
        if (key.matches("basic[1-5]")) { Sys.call(pq, "setBasicControl", key.charAt(5) - '0', clamp(v, 100)); return; }
        for (String[] k : PQ) if (k[0].equals(key)) { Sys.call(pq, k[2], clamp(v, Integer.parseInt(k[3]))); return; }
        throw new IllegalArgumentException("unknown setting");
    }

    private static int clamp(int v, int max) {
        if (v < 0 || v > max) throw new IllegalArgumentException("out of range");
        return v;
    }

    // ---------------------------------------------------------------- projection

    private static JSONObject projection() throws Exception {
        JSONArray sw = new JSONArray();
        for (String[] s : ProjectionAct.SWITCHES)
            sw.put(new JSONObject().put("prop", s[0]).put("name", s[1]).put("sub", s[2]).put("on", ProjectionAct.on(s[0])));
        return new JSONObject().put("mode", Sys.propInt("persist.sys.panelvalue", 0)).put("modes", new JSONArray(ProjectionAct.MODES))
                .put("switches", sw).put("keystone", new JSONArray(ProjectionAct.keystone())).put("limit", KeystoneAct.LIMIT);
    }

    /** Pairs that share an edge (KeystoneAct.OPP_X/OPP_Y): each value >= 0 and a pair's sum <= LIMIT. */
    static final int[][] EDGE_PAIRS = {{0, 2}, {4, 6}, {1, 5}, {3, 7}};

    private static Res setProjection(JSONObject j) throws Exception {
        if (j.has("mode")) {
            if (!ProjectionAct.setMode(c, clamp(j.getInt("mode"), ProjectionAct.MODES.length - 1))) return new Res(500, err("Couldn't change mode"));
        } else if (j.has("switch")) {
            String prop = j.getString("switch");
            boolean known = false;
            for (String[] s : ProjectionAct.SWITCHES) known |= s[0].equals(prop);
            if (!known) return new Res(400, err("unknown switch"));
            Sys.setProp(prop, j.getBoolean("on") ? "1" : "0");
        } else if (j.has("keystone")) {
            JSONArray a = j.getJSONArray("keystone");
            int[] v = new int[8];
            for (int i = 0; i < 8; i++) v[i] = clamp(a.getInt(i), KeystoneAct.LIMIT);
            for (int[] p : EDGE_PAIRS) if (v[p[0]] + v[p[1]] > KeystoneAct.LIMIT) return new Res(400, err("Corners on one edge add up to more than " + KeystoneAct.LIMIT));
            ProjectionAct.applyKeystone(v);
        } else if (j.optBoolean("autoKeystone")) {
            c.sendBroadcast(new android.content.Intent("android.intent.hotack_keystone"));
        }
        return new Res(projection());
    }

    // ---------------------------------------------------------------- sound

    private static JSONObject sound() throws Exception {
        AudioManager am = c.getSystemService(AudioManager.class);
        int s = AudioManager.STREAM_MUSIC;
        return new JSONObject().put("value", am.getStreamVolume(s)).put("max", am.getStreamMaxVolume(s)).put("muted", am.isStreamMute(s))
                .put("clickSound", Clicks.enabled(c));
    }

    private static void setSound(JSONObject j) throws Exception {
        AudioManager am = c.getSystemService(AudioManager.class);
        int s = AudioManager.STREAM_MUSIC;
        if (j.has("value")) am.setStreamVolume(s, Math.max(0, Math.min(am.getStreamMaxVolume(s), j.getInt("value"))), 0);
        if (j.has("muted")) am.adjustStreamVolume(s, j.getBoolean("muted") ? AudioManager.ADJUST_MUTE : AudioManager.ADJUST_UNMUTE, 0);
        if (j.has("clickSound")) c.getSharedPreferences(Home.PREFS, Context.MODE_PRIVATE).edit().putBoolean(Clicks.PREF, j.getBoolean("clickSound")).apply();
    }

    // ---------------------------------------------------------------- apps

    private static JSONObject apps() throws Exception {
        List<String> fav = Home.favourites(c);
        Set<String> hidden = Home.hidden(c);
        JSONArray a = new JSONArray();
        for (Home.App app : Home.apps(c).values()) {
            boolean system = false;
            try { system = (c.getPackageManager().getApplicationInfo(app.pkg, 0).flags & ApplicationInfo.FLAG_SYSTEM) != 0; } catch (Exception ignored) { }
            a.put(new JSONObject().put("pkg", app.pkg).put("label", String.valueOf(app.label)).put("fav", fav.indexOf(app.pkg))
                    .put("hidden", hidden.contains(app.pkg)).put("system", system));
        }
        return new JSONObject().put("apps", a).put("maxFav", Home.MAX_FAV);
    }

    private static final Map<String, byte[]> icons = new HashMap<>();

    private static Res icon(String pkg) throws Exception {
        byte[] png;
        synchronized (icons) { png = icons.get(pkg); }
        if (png == null) {
            Drawable d = c.getPackageManager().getApplicationIcon(pkg);
            Bitmap b = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888);
            d.setBounds(0, 0, 96, 96);
            d.draw(new Canvas(b));
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            b.compress(Bitmap.CompressFormat.PNG, 100, out);
            png = out.toByteArray();
            synchronized (icons) { icons.put(pkg, png); }
        }
        return new Res("image/png", png);
    }

    private static Res app(JSONObject j) throws Exception {
        String pkg = j.getString("pkg"), action = j.getString("action");
        Home.App a = Home.apps(c).get(pkg);
        if (a == null) return new Res(404, err("no such app"));
        List<String> fav = Home.favourites(c);
        switch (action) {
            case "launch": c.startActivity(a.launch); break;
            case "stop": Sys.call(c.getSystemService(ActivityManager.class), "forceStopPackage", pkg); break;
            case "fav":
                if (fav.contains(pkg)) break;
                if (fav.size() >= Home.MAX_FAV) return new Res(400, err("The dock holds " + Home.MAX_FAV + " apps"));
                fav.add(pkg); Home.saveFavourites(c, fav); Home.setHidden(c, pkg, false); break;
            case "unfav": fav.remove(pkg); Home.saveFavourites(c, fav); break;
            case "left": case "right": {
                int i = fav.indexOf(pkg), k = i + (action.equals("left") ? -1 : 1);
                if (i >= 0 && k >= 0 && k < fav.size()) { Collections.swap(fav, i, k); Home.saveFavourites(c, fav); }
                break;
            }
            case "hide": Home.setHidden(c, pkg, true); break;
            case "show": Home.setHidden(c, pkg, false); break;
            default: return new Res(400, err("unknown action"));
        }
        return new Res(apps());
    }

    // ---------------------------------------------------------------- logs, backup

    private static Res logs(String lines) throws Exception {
        int n = 500;
        try { n = Math.max(50, Math.min(5000, Integer.parseInt(lines))); } catch (Exception ignored) { }
        Process p = new ProcessBuilder("logcat", "-d", "-v", "time", "-t", String.valueOf(n)).redirectErrorStream(true).start();
        byte[] out = readAll(p.getInputStream());
        p.waitFor();
        return new Res("text/plain; charset=utf-8", out);
    }

    /** Prefs that never leave or enter through the web: the password and the Home Assistant setup (adb only, see HA). */
    private static boolean secret(String key) { return key.equals("webPass") || key.startsWith("ha"); }

    private static Res backup() throws Exception {
        JSONObject prefs = new JSONObject();
        for (Map.Entry<String, ?> e : c.getSharedPreferences(Home.PREFS, Context.MODE_PRIVATE).getAll().entrySet()) {
            if (secret(e.getKey())) continue;
            Object v = e.getValue();
            String t = v instanceof Boolean ? "b" : v instanceof Integer ? "i" : v instanceof Long ? "l" : v instanceof Float ? "f" : v instanceof Set ? "set" : "s";
            prefs.put(e.getKey(), new JSONObject().put("t", t).put("v", v instanceof Set ? new JSONArray((Set<?>) v) : v));
        }
        JSONObject pic = picture();
        pic.remove("modes"); pic.remove("labels");
        JSONObject proj = projection();
        JSONObject j = new JSONObject().put("prism", 1).put("saved", System.currentTimeMillis()).put("prefs", prefs)
                .put("picture", pic).put("projection", new JSONObject().put("mode", proj.get("mode")).put("keystone", proj.get("keystone")));
        Res r = new Res(j.toString(2));
        r.extra = "Content-Disposition: attachment; filename=\"prism-backup.json\"\r\n";
        return r;
    }

    private static void restore(JSONObject j) throws Exception {
        if (j.optInt("prism") != 1) throw new IllegalArgumentException("not a Prism backup");
        JSONObject prefs = j.optJSONObject("prefs");
        if (prefs != null) {
            SharedPreferences.Editor ed = c.getSharedPreferences(Home.PREFS, Context.MODE_PRIVATE).edit();
            for (Iterator<String> it = prefs.keys(); it.hasNext(); ) {
                String k = it.next();
                if (secret(k)) continue;
                JSONObject e = prefs.getJSONObject(k);
                switch (e.getString("t")) {
                    case "b": ed.putBoolean(k, e.getBoolean("v")); break;
                    case "i": ed.putInt(k, e.getInt("v")); break;
                    case "l": ed.putLong(k, e.getLong("v")); break;
                    case "f": ed.putFloat(k, (float) e.getDouble("v")); break;
                    case "set": {
                        Set<String> s = new HashSet<>();
                        JSONArray a = e.getJSONArray("v");
                        for (int i = 0; i < a.length(); i++) s.add(a.getString(i));
                        ed.putStringSet(k, s); break;
                    }
                    default: ed.putString(k, e.getString("v"));
                }
            }
            ed.apply();
        }
        JSONObject pic = j.optJSONObject("picture");
        if (pic != null) {
            if (pic.has("mode")) try { setPicture(new JSONObject().put("mode", pic.getString("mode"))); } catch (Exception ignored) { }
            JSONArray basic = pic.optJSONArray("basic");
            for (int i = 0; basic != null && i < basic.length() && i < 5; i++)
                setPicture(new JSONObject().put("key", "basic" + (i + 1)).put("value", basic.getJSONObject(i).getInt("value")));
            for (String[] k : PQ) if (pic.has(k[0])) setPicture(new JSONObject().put("key", k[0]).put("value", pic.getInt(k[0])));
        }
        JSONObject proj = j.optJSONObject("projection");
        if (proj != null) {
            if (proj.has("keystone")) setProjection(new JSONObject().put("keystone", proj.getJSONArray("keystone")));
            if (proj.has("mode") && proj.getInt("mode") != Sys.propInt("persist.sys.panelvalue", 0)) setProjection(new JSONObject().put("mode", proj.getInt("mode")));
        }
    }

    private static Res setPassword(JSONObject j, String keep) throws Exception {
        String pw = j.getString("password");
        if (pw.length() < 6) return new Res(400, err("Use at least 6 characters"));
        c.getSharedPreferences(Home.PREFS, Context.MODE_PRIVATE).edit().putString("webPass", pw).apply();
        sessions.retainAll(Collections.singleton(keep));   // sign out every other browser
        return OK;
    }
}
