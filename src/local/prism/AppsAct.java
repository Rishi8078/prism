package local.prism;

import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;

import java.util.List;

/** Installed apps: the ones you installed first, then system apps that have a launcher entry. */
public class AppsAct extends Screen {
    @Override String title() { return "Apps"; }

    @Override protected void onResume() { super.onResume(); rebuild(); }

    @Override void build() {
        PackageManager pm = getPackageManager();
        List<ApplicationInfo> apps = pm.getInstalledApplications(PackageManager.MATCH_DISABLED_COMPONENTS);
        apps.sort((a, b) -> a.loadLabel(pm).toString().compareToIgnoreCase(b.loadLabel(pm).toString()));
        java.util.Set<String> launchable = Home.apps(this).keySet();

        section("Installed by you");
        for (ApplicationInfo a : apps) if ((a.flags & ApplicationInfo.FLAG_SYSTEM) == 0) row(pm, a);
        section("System apps");
        for (ApplicationInfo a : apps)
            if ((a.flags & ApplicationInfo.FLAG_SYSTEM) != 0 && (launchable.contains(a.packageName) || !a.enabled)) row(pm, a);
        note("System apps without a home-screen entry are hidden here; use Android settings for those.");
    }

    private void row(PackageManager pm, ApplicationInfo a) {
        String sub = a.packageName + (a.enabled ? "" : "  ·  disabled");
        add(new Ui.Row(this, a.loadLabel(pm)).nav().sub(sub)
                .onClick(() -> startActivity(new Intent(this, AppAct.class).putExtra("pkg", a.packageName))));
    }
}
