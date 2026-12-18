package com.bb10.launcher.settings;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.net.Uri;
import android.preference.PreferenceManager;
import android.provider.Settings;
import android.text.TextUtils;
import android.widget.Toast;

import com.bb10.launcher.LauncherActivity;
import com.bb10.launcher.LauncherApp;
import com.bb10.launcher.Prefs;
import com.bb10.launcher.gesture.GestureService;
import com.bb10.launcher.hub.HubListenerService;
import com.bb10.launcher.quickstep.RemoteAnims;
import com.bb10.launcher.ui.Ui;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

@SuppressWarnings("deprecation")
public final class SettingsTools {
    private SettingsTools() {}

    static boolean alive(Activity a) {
        return a != null && !a.isFinishing() && !a.isDestroyed();
    }

    static AlertDialog.Builder dialog(Activity a) {
        boolean dark = "dark".equals(LauncherApp.get().prefs.sp.getString(Prefs.HUB_THEME, "bright"));
        return new AlertDialog.Builder(a, dark ? android.R.style.Theme_DeviceDefault_Dialog_Alert
                : android.R.style.Theme_DeviceDefault_Light_Dialog_Alert);
    }

    static void open(Activity a, Intent i) {
        try {
            a.startActivity(i);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(a, "Not available on this device", Toast.LENGTH_SHORT).show();
        }
    }

    public static String status(Activity a, String key) {
        switch (key) {
            case "perm_notif": return HubListenerService.isGranted(a) ? "On" : "Off — tap to turn on";
            case "perm_a11y": return GestureService.isRunning() ? "On" : "Off — tap to turn on";
            case "perm_usage": return usageGranted(a) ? "On" : "Off — tap to turn on";
            case "set_default": return isDefaultHome(a) ? "JL10" : "Not JL10 — tap to change";
            case "nav_buttons": return navButtons(a) ? "Done — Android's gestures are off" : "Android's gestures are on — tap to use buttons";
            case "setup_screen": {
                int missing = (HubListenerService.isGranted(a) ? 0 : 1) + (GestureService.isRunning() ? 0 : 1)
                        + (usageGranted(a) ? 0 : 1) + (isDefaultHome(a) ? 0 : 1) + (navButtons(a) ? 0 : 1);
                return missing == 0 ? "All set" : missing + (missing == 1 ? " thing needs" : " things need") + " attention";
            }
            case "qs_status": {
                if (com.bb10.launcher.quickstep.ShellTransitions.homeRegistered()) return "Active";
                return "Built in; waiting for System UI";
            }
            case "sysui_status": {
                String st = Settings.Global.getString(a.getContentResolver(), "bb10_sysui_status");
                return st == null || st.isEmpty()
                        ? "Built into System UI"
                        : st.startsWith(com.bb10.launcher.sysui.SysUiHook.SAFE_STATUS)
                        ? "Switched off: System UI kept crashing with it"
                        : st.contains("not available") || st.contains("failed")
                        ? "Active, with problems (see Diagnostics)"
                        : "Active";
            }
            case "font_pick": return Ui.fontFile(a).exists() ? "In use" : "Pick a .ttf or .otf";
        }
        return null;
    }

    public static boolean click(Activity a, String k, Runnable refresh) {
        switch (k) {
            case "root_setup":
                open(a, new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + a.getPackageName())));
                return true;
            case "nav_buttons":
                if (!navButtons(a)) setNavButtons(a, true, refresh);
                else dialog(a).setTitle("Turn Android's gestures back on?")
                        .setMessage("They use the same bottom edge as the BB10 gestures, so the two can get in each other's way.")
                        .setPositiveButton("Turn on", (d, w) -> setNavButtons(a, false, refresh))
                        .setNegativeButton("Keep buttons", null).show();
                return true;
            case "qs_diag":
                runDiagnostics(a);
                return true;
            case "perm_notif":
                open(a, new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
                return true;
            case "perm_a11y":
                open(a, new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
                return true;
            case "perm_usage":
                open(a, new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS));
                return true;
            case "set_default":
                open(a, new Intent(Settings.ACTION_HOME_SETTINGS));
                return true;
            case "wallpaper":
                open(a, new Intent(a, WallpaperActivity.class));
                return true;
            case "qs_edit":
                open(a, new Intent(a, QsEditActivity.class));
                return true;
            case "font_reset":
                Ui.fontFile(a).delete();
                fontChanged(a, refresh);
                return true;
            case "reset_layout":
                dialog(a).setTitle("Reset layout")
                        .setMessage("Remove all folders and sort apps alphabetically?")
                        .setPositiveButton("Reset", (d, w) -> LauncherApp.get().apps.resetLayout())
                        .setNegativeButton("Cancel", null).show();
                return true;
            case "hub_clear":
                dialog(a).setTitle("Clear Hub")
                        .setMessage("Delete all Hub items whose notifications are already gone?")
                        .setPositiveButton("Clear", (d, w) -> LauncherApp.get().hub.clearHistory())
                        .setNegativeButton("Cancel", null).show();
                return true;
        }
        return false;
    }

    private static final String NAV_OVERLAY = "com.android.internal.systemui.navbar.";

    static boolean navButtons(Context a) {
        try {
            return !a.getPackageManager().getApplicationInfo(NAV_OVERLAY + "gestural",
                    android.content.pm.PackageManager.MATCH_DISABLED_COMPONENTS).enabled;
        } catch (Exception e) {
            return Settings.Secure.getInt(a.getContentResolver(), "navigation_mode", 0) != 2;
        }
    }

    private static void setNavButtons(Activity a, boolean buttons, Runnable refresh) {
        try {
            int state = buttons ? android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                    : android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED;
            a.getPackageManager().setApplicationEnabledSetting(NAV_OVERLAY + "gestural", state, 0);
            Toast.makeText(a, buttons ? "Android's gestures are off" : "Android's gestures are back on", Toast.LENGTH_SHORT).show();
            new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> {
                if (alive(a)) refresh.run();
            }, 800);
        } catch (Throwable t) {
            dialog(a).setTitle("Couldn't change navigation")
                    .setMessage("Android's navigation mode couldn't be changed: " + t.getMessage())
                    .setPositiveButton("OK", null).show();
        }
    }

    private static String installedAt(Activity a) {
        try {
            long t = a.getPackageManager().getPackageInfo(a.getPackageName(), 0).lastUpdateTime;
            return new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US).format(new java.util.Date(t));
        } catch (Exception e) {
            return "?";
        }
    }

    static boolean usageGranted(Context a) {
        android.app.AppOpsManager ops = a.getSystemService(android.app.AppOpsManager.class);
        return ops != null && ops.unsafeCheckOpNoThrow(android.app.AppOpsManager.OPSTR_GET_USAGE_STATS,
                android.os.Process.myUid(), a.getPackageName()) == android.app.AppOpsManager.MODE_ALLOWED;
    }

    static boolean isDefaultHome(Context a) {
        android.content.pm.ResolveInfo ri = a.getPackageManager().resolveActivity(
                new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0);
        return ri != null && ri.activityInfo != null && a.getPackageName().equals(ri.activityInfo.packageName);
    }

    private static String sysUiStatus(Context c) {
        String s = Settings.Global.getString(c.getContentResolver(), "bb10_sysui_status");
        return s == null || s.isEmpty() ? "Built into System UI" : s;
    }

    static void runDiagnostics(Activity a) {
        String crashes = com.bb10.launcher.CrashGuard.log(a);
        String recents = "?";
        try {
            int id = android.content.res.Resources.getSystem().getIdentifier("config_recentsComponentName", "string", "android");
            if (id != 0) recents = android.content.res.Resources.getSystem().getString(id);
        } catch (Throwable ignored) {
        }
        String report = "JL10 diagnostics\n"
                + android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL + ", Android " + android.os.Build.VERSION.RELEASE
                + " (" + android.os.Build.DISPLAY + ")\n"
                + "JL10 build installed: " + installedAt(a) + "\n"
                + "recents component: " + recents + "\n"
                + "permission CONTROL_REMOTE_APP_TRANSITION_ANIMATIONS: " + RemoteAnims.hasPermission(a) + "\n"
                + "hidden APIs reachable: " + RemoteAnims.hiddenApisOk() + "\n"
                + "shell home transition registered: " + com.bb10.launcher.quickstep.ShellTransitions.homeRegistered() + "\n"
                + "system has asked for a close animation: " + com.bb10.launcher.quickstep.ShellTransitions.closeConfirmed() + "\n"
                + "frames use system task snapshots: " + LauncherApp.get().frames.usesTaskSnapshots() + "\n"
                + "READ_FRAME_BUFFER: " + granted(a, "android.permission.READ_FRAME_BUFFER")
                + ", REMOVE_TASKS: " + granted(a, "android.permission.REMOVE_TASKS")
                + ", WRITE_SECURE_SETTINGS: " + granted(a, "android.permission.WRITE_SECURE_SETTINGS") + "\n"
                + "accessibility service: " + GestureService.isRunning() + "\n"
                + "Hub listener connected: " + HubListenerService.isConnected() + "\n"
                + "default home: " + isDefaultHome(a) + "\n\n"
                + "== QuickStep trail (this boot)\n" + com.bb10.launcher.quickstep.ShellTransitions.trail() + "\n"
                + "== System UI\n" + sysUiStatus(a) + "\n\n"
                + "== JL10 crashes\n" + (crashes.isEmpty() ? "none\n" : crashes);
        android.widget.TextView tv = new android.widget.TextView(a);
        tv.setText(report);
        tv.setTextIsSelectable(true);
        tv.setTypeface(Typeface.MONOSPACE);
        tv.setTextSize(10);
        int pad = Ui.dp(12);
        tv.setPadding(pad, pad, pad, pad);
        android.widget.ScrollView sv = new android.widget.ScrollView(a);
        sv.addView(tv);
        dialog(a).setTitle("Diagnostics")
                .setView(sv)
                .setPositiveButton("Copy", (d, w) -> {
                    android.content.ClipboardManager cm = a.getSystemService(android.content.ClipboardManager.class);
                    cm.setPrimaryClip(android.content.ClipData.newPlainText("BB10 diagnostics", report));
                    Toast.makeText(a, "Copied", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("Close", null).show();
    }

    private static boolean granted(Context c, String permission) {
        return c.checkSelfPermission(permission) == android.content.pm.PackageManager.PERMISSION_GRANTED;
    }

    public static void importFont(Activity a, Uri uri, Runnable refresh) {
        File tmp = new File(a.getFilesDir(), "font.tmp");
        try (InputStream is = a.getContentResolver().openInputStream(uri); OutputStream os = new FileOutputStream(tmp)) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = is.read(buf)) > 0) os.write(buf, 0, n);
        } catch (Exception e) {
            Toast.makeText(a, "Couldn't read that file", Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            Typeface.createFromFile(tmp);
        } catch (Exception e) {
            tmp.delete();
            Toast.makeText(a, "That isn't a font file", Toast.LENGTH_SHORT).show();
            return;
        }
        tmp.renameTo(Ui.fontFile(a));
        fontChanged(a, refresh);
    }

    private static void fontChanged(Activity a, Runnable refresh) {
        LauncherApp app = LauncherApp.get();
        Ui.loadFont(app);
        app.prefs.sp.edit().putLong(Prefs.FONT_STAMP, System.currentTimeMillis()).apply();
        Settings.Global.putString(a.getContentResolver(), Ui.FONT_KEY, app.fontStamp());
        refresh.run();
        Toast.makeText(a, "Font updated", Toast.LENGTH_SHORT).show();
    }
}
