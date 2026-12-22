package local.prism;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Scanner;

/**
 * Home Assistant over its REST API (long-lived token). Setup comes from /data/local/tmp/prism-ha.json
 * ({"url":..., "token":..., "entities":[...]}), which only adb (shell) can write, so no app on the projector can
 * point Prism, and the token, somewhere else. It is copied into prefs when it changes; delete it afterwards.
 * Network calls: off the main thread.
 */
final class HA {
    private static final File SETUP = new File("/data/local/tmp/prism-ha.json");

    static SharedPreferences prefs(Context c) {
        SharedPreferences p = c.getSharedPreferences(Home.PREFS, Context.MODE_PRIVATE);
        try {
            if (SETUP.canRead() && SETUP.lastModified() != p.getLong("haSetup", 0)) {
                JSONObject j = new JSONObject(read(new java.io.FileInputStream(SETUP)));
                p.edit().putString("haUrl", j.getString("url").replaceAll("/+$", "")).putString("haToken", j.getString("token"))
                        .putString("haEntities", j.optJSONArray("entities") == null ? "[]" : j.getJSONArray("entities").toString())
                        .putLong("haSetup", SETUP.lastModified()).apply();
            }
        } catch (Exception e) { android.util.Log.w(Sys.TAG, "ha setup: " + e); }
        return p;
    }

    static boolean on(Context c) { return !prefs(c).getString("haToken", "").isEmpty(); }

    static String[] entities(Context c) {
        try {
            JSONArray a = new JSONArray(prefs(c).getString("haEntities", "[]"));
            String[] r = new String[a.length()];
            for (int i = 0; i < r.length; i++) r[i] = a.getString(i);
            return r;
        } catch (Exception e) { return new String[0]; }
    }

    static JSONObject state(Context c, String entity) throws Exception {
        return new JSONObject(request(c, "GET", "/api/states/" + entity, null));
    }

    /** OK on a tile: what it does depends on the domain. Sensors return false (shown, not changed). */
    static boolean press(Context c, String entity, String state) throws Exception {
        String d = entity.substring(0, entity.indexOf('.'));
        String svc;
        switch (d) {
            case "light": case "switch": case "fan": case "input_boolean": case "climate": case "media_player": case "cover":
                svc = "homeassistant/toggle"; break;
            case "scene": case "script": svc = d + "/turn_on"; break;
            case "button": case "input_button": svc = d + "/press"; break;
            case "lock": svc = "lock/" + ("locked".equals(state) ? "unlock" : "lock"); break;
            default: return false;
        }
        request(c, "POST", "/api/services/" + svc, new JSONObject().put("entity_id", entity).toString());
        return true;
    }

    /** An answer to a question on screen reaches Home Assistant as the event prism_answer {id, answer}. */
    static void answer(Context c, String id, String answer) throws Exception {
        event(c, "prism_answer", new JSONObject().put("id", id).put("answer", answer));
    }

    /** Fires a Home Assistant event (automations trigger on event_type). Off the main thread. */
    static void event(Context c, String type, JSONObject data) throws Exception {
        request(c, "POST", "/api/events/" + type, data.toString());
    }

    /** A camera snapshot (/api/camera_proxy/...) needs the token; other image URLs are fetched as they are. */
    static InputStream image(Context c, String url) throws Exception {
        if (url.startsWith("/api/camera_proxy/")) return open(c, "GET", url, null).getInputStream();
        HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
        h.setConnectTimeout(8000); h.setReadTimeout(8000);
        return h.getInputStream();
    }

    private static HttpURLConnection open(Context c, String method, String path, String body) throws Exception {
        SharedPreferences p = prefs(c);
        HttpURLConnection h = (HttpURLConnection) new URL(p.getString("haUrl", "") + path).openConnection();
        h.setConnectTimeout(5000); h.setReadTimeout(8000);
        h.setRequestMethod(method);
        h.setRequestProperty("Authorization", "Bearer " + p.getString("haToken", ""));
        if (body != null) {
            h.setDoOutput(true);
            h.setRequestProperty("Content-Type", "application/json");
            try (OutputStream o = h.getOutputStream()) { o.write(body.getBytes("UTF-8")); }
        }
        if (h.getResponseCode() >= 300) throw new java.io.IOException("HTTP " + h.getResponseCode() + " " + path);
        return h;
    }

    private static String request(Context c, String method, String path, String body) throws Exception {
        HttpURLConnection h = open(c, method, path, body);
        try { return read(h.getInputStream()); } finally { h.disconnect(); }
    }

    private static String read(InputStream in) throws Exception {
        try (Scanner s = new Scanner(in, "UTF-8").useDelimiter("\\A")) { return s.hasNext() ? s.next() : ""; }
    }
}
