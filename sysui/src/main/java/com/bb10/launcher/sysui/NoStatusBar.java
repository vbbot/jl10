package com.bb10.launcher.sysui;

import android.content.Context;
import android.database.ContentObserver;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Hide-in-apps support: the SystemUI status bar window is shrunk to a
 * non-touchable strip and made invisible while bb10_no_status_bar=1.
 * The actual layout changes live in the SystemUI call sites, which query
 * {@link #isOn()} and call {@link #watch(Context, Runnable)} once per
 * StatusBarWindowControllerImpl.
 */
public final class NoStatusBar {
    public static final String KEY = "bb10_no_status_bar";
    private static final int STRIP_DP = 8;

    private static volatile boolean on;
    private static ContentObserver observer;
    private static final List<Runnable> callbacks = new CopyOnWriteArrayList<>();

    private NoStatusBar() {}

    public static boolean isOn() {
        return on;
    }

    public static int stripPx(Context c) {
        return Math.round(STRIP_DP * c.getResources().getDisplayMetrics().density);
    }

    public static void watch(Context c, Runnable onChange) {
        if (c == null) return;
        synchronized (NoStatusBar.class) {
            if (onChange != null && !callbacks.contains(onChange)) callbacks.add(onChange);
            if (observer == null) {
                final Context app = c.getApplicationContext() != null ? c.getApplicationContext() : c;
                observer = new ContentObserver(new Handler(Looper.getMainLooper())) {
                    @Override
                    public void onChange(boolean self) {
                        on = "1".equals(Settings.Global.getString(
                                app.getContentResolver(), KEY));
                        for (Runnable r : callbacks) {
                            try {
                                r.run();
                            } catch (Throwable t) {
                                SysUi.note("hide status bar: " + t);
                            }
                        }
                    }
                };
                app.getContentResolver().registerContentObserver(
                        Settings.Global.getUriFor(KEY), false, observer);
            }
        }
        try {
            on = "1".equals(Settings.Global.getString(c.getContentResolver(), KEY));
        } catch (Throwable t) {
            SysUi.note("hide status bar: " + t);
        }
    }
}
