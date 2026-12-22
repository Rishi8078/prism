package local.prism;

import android.app.AlarmManager;
import android.provider.Settings;
import android.text.format.DateFormat;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.TimeZone;

/** Date & time: automatic time, time zone, 24-hour clock. */
public class TimeAct extends Screen {
    @Override String title() { return "Date & time"; }

    @Override protected void onResume() { super.onResume(); rebuild(); }

    @Override void build() {
        Date now = new Date();
        note(DateFormat.getLongDateFormat(this).format(now) + "  ·  " + DateFormat.getTimeFormat(this).format(now));
        add(Ui.toggle(this, "Automatic time", global(Settings.Global.AUTO_TIME, 1),
                v -> Settings.Global.putInt(getContentResolver(), Settings.Global.AUTO_TIME, v ? 1 : 0)).sub("Get the time from the internet"));
        add(Ui.toggle(this, "Automatic time zone", global(Settings.Global.AUTO_TIME_ZONE, 1),
                v -> Settings.Global.putInt(getContentResolver(), Settings.Global.AUTO_TIME_ZONE, v ? 1 : 0))
                .sub("Was wrong on this projector (Costa Rica); keep it off"));
        TimeZone tz = TimeZone.getDefault();
        add(new Ui.Row(this, "Time zone").icon(Ui.I_PUBLIC).nav().sub(label(tz)).onClick(this::pickZone));
        String city = Weather.city(this);
        add(new Ui.Row(this, "Weather location").icon(Ui.I_PARTLY).nav()
                .sub(city.isEmpty() ? "Not set: no weather on the home screen" : city).onClick(this::pickCity));
        add(Ui.toggle(this, "24-hour clock", DateFormat.is24HourFormat(this),
                v -> { Settings.System.putString(getContentResolver(), Settings.System.TIME_12_24, v ? "24" : "12"); rebuild(); }));
    }

    /** Type a city; it is looked up on Open-Meteo and its coordinates saved for the home screen's weather. */
    private void pickCity() {
        android.widget.EditText q = new android.widget.EditText(this);
        q.setSingleLine(); q.setHint("City, e.g. Munich"); q.setText(Weather.city(this).replaceAll(",.*", ""));
        q.setSelectAllOnFocus(true);
        android.widget.FrameLayout box = new android.widget.FrameLayout(this);
        box.setPadding(Ui.dp(this, 20), Ui.dp(this, 8), Ui.dp(this, 20), 0);
        box.addView(q);
        Ui.dialog(this).setTitle("Weather location").setView(box)
                .setPositiveButton("Find", (d, w) -> {
                    String text = q.getText().toString();
                    if (text.trim().isEmpty()) return;
                    new Thread(() -> {
                        String found;
                        try { found = Weather.setCity(this, text); } catch (Exception e) { found = null; }
                        String f = found;
                        runOnUiThread(() -> { toast(f == null ? "Couldn't find \"" + text + "\"" : "Weather for " + f); rebuild(); });
                    }).start();
                })
                .setNeutralButton("Turn off", (d, w) -> { Weather.clear(this); rebuild(); })
                .setNegativeButton("Cancel", null).show();
    }

    private boolean global(String key, int def) { return Settings.Global.getInt(getContentResolver(), key, def) == 1; }

    private static String label(TimeZone tz) {
        int min = tz.getOffset(System.currentTimeMillis()) / 60000;
        return String.format("%s  (GMT%s%02d:%02d)", tz.getID().replace('_', ' '), min < 0 ? "-" : "+", Math.abs(min) / 60, Math.abs(min) % 60);
    }

    private void pickZone() {
        List<TimeZone> zones = new ArrayList<>();
        for (String id : TimeZone.getAvailableIDs())
            if (id.matches("(Africa|America|Antarctica|Asia|Atlantic|Australia|Europe|Indian|Pacific)/[A-Za-z_/-]+")) zones.add(TimeZone.getTimeZone(id));
        long t = System.currentTimeMillis();
        zones.sort((a, b) -> a.getOffset(t) != b.getOffset(t) ? Integer.compare(a.getOffset(t), b.getOffset(t)) : a.getID().compareTo(b.getID()));
        String[] labels = new String[zones.size()];
        int current = 0;
        for (int i = 0; i < labels.length; i++) {
            labels[i] = label(zones.get(i));
            if (zones.get(i).getID().equals(TimeZone.getDefault().getID())) current = i;
        }
        Ui.dialog(this).setTitle("Time zone").setSingleChoiceItems(labels, current, (d, which) -> {
            Settings.Global.putInt(getContentResolver(), Settings.Global.AUTO_TIME_ZONE, 0);
            getSystemService(AlarmManager.class).setTimeZone(zones.get(which).getID());
            d.dismiss();
            h.postDelayed(this::rebuild, 300);
        }).show();
    }
}
