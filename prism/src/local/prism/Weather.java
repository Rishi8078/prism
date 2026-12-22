package local.prism;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.Locale;
import java.util.Scanner;

/**
 * Current weather from Open-Meteo (no account, no key). Only the saved city's coordinates are sent.
 * The city is set in Settings > Date & time > Weather location; nothing is fetched until it is.
 */
final class Weather {
    private static final long MAX_AGE = 30 * 60 * 1000L;

    interface Done { void done(int icon, String temp); }

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences(Home.PREFS, Context.MODE_PRIVATE); }

    static String city(Context c) { return prefs(c).getString("city", ""); }

    /** Calls back on the main thread with the cached reading, then a fresh one if it is older than 30 minutes. */
    static void load(Context c, Done d) {
        SharedPreferences p = prefs(c);
        if (p.getString("lat", "").isEmpty()) return;
        if (p.contains("wTemp")) d.done(p.getInt("wIcon", Ui.I_CLOUD), p.getString("wTemp", ""));
        if (System.currentTimeMillis() - p.getLong("wTime", 0) < MAX_AGE) return;
        Handler main = new Handler(Looper.getMainLooper());
        new Thread(() -> {
            try {
                JSONObject cur = get("https://api.open-meteo.com/v1/forecast?latitude=" + p.getString("lat", "")
                        + "&longitude=" + p.getString("lon", "") + "&current=temperature_2m,weather_code").getJSONObject("current");
                int icon = icon(cur.getInt("weather_code"));
                String temp = Math.round(cur.getDouble("temperature_2m")) + "°";
                p.edit().putInt("wIcon", icon).putString("wTemp", temp).putLong("wTime", System.currentTimeMillis()).apply();
                main.post(() -> d.done(icon, temp));
            } catch (Exception e) { android.util.Log.w(Sys.TAG, "weather: " + e); }
        }).start();
    }

    /** Looks a city up and saves it; returns its display name. Network: call off the main thread. */
    static String setCity(Context c, String query) throws Exception {
        JSONArray r = get("https://geocoding-api.open-meteo.com/v1/search?count=1&name="
                + URLEncoder.encode(query.trim(), "UTF-8") + "&language=" + Locale.getDefault().getLanguage()).optJSONArray("results");
        if (r == null || r.length() == 0) return null;
        JSONObject g = r.getJSONObject(0);
        String name = g.getString("name") + (g.has("country") ? ", " + g.getString("country") : "");
        prefs(c).edit().putString("city", name).putString("lat", g.getString("latitude")).putString("lon", g.getString("longitude"))
                .remove("wTemp").remove("wTime").apply();
        return name;
    }

    static void clear(Context c) {
        prefs(c).edit().remove("city").remove("lat").remove("lon").remove("wTemp").remove("wTime").remove("wIcon").apply();
    }

    private static JSONObject get(String url) throws Exception {
        HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
        h.setConnectTimeout(8000); h.setReadTimeout(8000);
        try (InputStream in = h.getInputStream(); Scanner s = new Scanner(in, "UTF-8").useDelimiter("\\A")) {
            return new JSONObject(s.hasNext() ? s.next() : "{}");
        } finally { h.disconnect(); }
    }

    /** WMO weather code to a Material Symbol. */
    static int icon(int code) {
        if (code == 0) return Ui.I_SUNNY;
        if (code <= 2) return Ui.I_PARTLY;
        if (code == 3) return Ui.I_CLOUD;
        if (code == 45 || code == 48) return Ui.I_FOG;
        if (code >= 51 && code <= 57) return Ui.I_DRIZZLE;
        if ((code >= 71 && code <= 77) || code == 85 || code == 86) return Ui.I_SNOW;
        if (code >= 95) return Ui.I_STORM;
        return Ui.I_RAIN;
    }
}
