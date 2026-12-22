package local.prism;

import android.app.ActivityManager;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.Uri;

import java.util.Arrays;
import java.util.List;

/** One app: open, force stop, clear data, disable/enable, uninstall, permissions. */
public class AppAct extends Screen {
    /** Packages the projector or this launcher can't work without: no stop/disable/clear here. */
    static final List<String> PROTECTED = Arrays.asList("local.prism", "com.htc.luminaos", "com.hysd.vafocus",
            "com.htc.closedialog", "com.android.systemui", "com.android.settings", "android", "com.overdevs.at4k",
            "com.softwinner.awlivetv", "com.android.vending", "com.google.android.gms");

    private String pkg;

    @Override String title() {
        pkg = getIntent().getStringExtra("pkg");
        try { return getPackageManager().getApplicationInfo(pkg, PackageManager.MATCH_DISABLED_COMPONENTS).loadLabel(getPackageManager()).toString(); }
        catch (Exception e) { return pkg; }
    }

    @Override protected void onResume() { super.onResume(); rebuild(); }

    @Override void build() {
        PackageManager pm = getPackageManager();
        ApplicationInfo ai; PackageInfo pi;
        try {
            ai = pm.getApplicationInfo(pkg, PackageManager.MATCH_DISABLED_COMPONENTS);
            pi = pm.getPackageInfo(pkg, PackageManager.GET_PERMISSIONS | PackageManager.MATCH_DISABLED_COMPONENTS);
        } catch (PackageManager.NameNotFoundException e) { note("This app is no longer installed."); return; }
        boolean system = (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0, prot = PROTECTED.contains(pkg);

        note(pkg + "  ·  version " + pi.versionName + (system ? "  ·  system app" : ""));
        Home.App a = Home.apps(this).get(pkg);
        if (a != null && ai.enabled) add(new Ui.Row(this, "Open").icon(Ui.I_OPEN).onClick(() -> Home.launch(this, a)));
        if (a != null) add(Ui.toggle(this, "Show on home screen", !Home.hidden(this).contains(pkg), on -> Home.setHidden(this, pkg, !on)));

        if (!prot) {
            add(new Ui.Row(this, "Force stop").icon(Ui.I_STOP).sub("Close the app and its background work").onClick(() -> {
                Sys.tryCall(getSystemService(ActivityManager.class), "forceStopPackage", pkg);
                toast("Stopped");
            }));
            add(new Ui.Row(this, "Clear data").icon(Ui.I_CLEAN).sub("Deletes the app's settings, logins and downloads").onClick(() -> confirm(
                    "Clear all data of " + title() + "?", () -> {
                        Sys.tryCall(getSystemService(ActivityManager.class), "clearApplicationUserData", pkg, null);
                        toast("Data cleared");
                    })));
            if (ai.enabled)
                add(new Ui.Row(this, "Disable").icon(Ui.I_BLOCK).sub("Hide and stop the app; can be enabled again here").onClick(() -> confirm(
                        "Disable " + title() + "?", () -> setEnabled(PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER))));
            else
                add(new Ui.Row(this, "Enable").icon(Ui.I_CHECK_CIRCLE).onClick(() -> setEnabled(PackageManager.COMPONENT_ENABLED_STATE_DEFAULT)));
        }
        if (!system)
            add(new Ui.Row(this, "Uninstall").icon(Ui.I_DELETE).iconColor(Ui.ERROR).onClick(() ->
                    startActivity(new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + pkg)))));

        permissions(pm, pi);
    }

    /** Runtime permissions (camera, microphone, location, storage...) with a toggle each. */
    private void permissions(PackageManager pm, PackageInfo pi) {
        if (pi.requestedPermissions == null || (pi.applicationInfo.flags & ApplicationInfo.FLAG_SYSTEM) != 0) return;
        boolean header = false;
        for (int i = 0; i < pi.requestedPermissions.length; i++) {
            String perm = pi.requestedPermissions[i];
            try {
                if ((pm.getPermissionInfo(perm, 0).getProtection()) != android.content.pm.PermissionInfo.PROTECTION_DANGEROUS) continue;
            } catch (Exception e) { continue; }
            if (!header) { section("Permissions"); header = true; }
            boolean granted = (pi.requestedPermissionsFlags[i] & PackageInfo.REQUESTED_PERMISSION_GRANTED) != 0;
            String name = perm.substring(perm.lastIndexOf('.') + 1).replace('_', ' ').toLowerCase();
            add(Ui.toggle(this, Character.toUpperCase(name.charAt(0)) + name.substring(1), granted, on -> {
                try {
                    if (on) pm.getClass().getMethod("grantRuntimePermission", String.class, String.class, android.os.UserHandle.class)
                            .invoke(pm, pkg, perm, android.os.Process.myUserHandle());
                    else pm.getClass().getMethod("revokeRuntimePermission", String.class, String.class, android.os.UserHandle.class)
                            .invoke(pm, pkg, perm, android.os.Process.myUserHandle());
                } catch (Exception e) { toast("Couldn't change permission"); android.util.Log.w(Sys.TAG, "perm " + perm, e); }
            }));
        }
    }

    private void setEnabled(int state) {
        try {
            getPackageManager().setApplicationEnabledSetting(pkg, state, 0);
            rebuild();
        } catch (Exception e) { toast("Couldn't change: " + e.getMessage()); }
    }

    private void confirm(String q, Runnable yes) {
        Ui.dialog(this).setMessage(q).setPositiveButton("Yes", (d, w) -> yes.run()).setNegativeButton("Cancel", null).show();
    }
}
