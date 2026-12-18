package com.bb10.launcher.sysui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.media.AudioManager;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

import com.bb10.launcher.ui.StatusBarView;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/**
 * Native entry points called directly from the LineageOS SystemUI/WM Shell
 * call sites. Replaces the old Xposed SysUiHook for the status bar, shade,
 * notifications, volume, screen recording and hide-status-bar features.
 */
public final class Bb10SysUi {
    private Bb10SysUi() {}

    // ----- status bar -----

    public static void onStatusBarInflated(ViewGroup host) {
        if (host == null) return;
        try {
            SysUi.init(host.getContext());
            if (SysUi.res == null || SysUi.hosts.contains(host)) return;
            SysUi.hosts.add(host);
            StatusBarView v = new StatusBarView(SysUi.wrap(host.getContext()));
            v.passTouches = true;
            v.darkIntensity = SysUi.dark;
            v.transparent = true;
            v.setVisibility(SysUi.sbOn ? View.VISIBLE : View.GONE);
            ViewGroup.LayoutParams lp = host instanceof FrameLayout
                    ? new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    : new ViewGroup.MarginLayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            host.addView(v, lp);
            SysUi.ours.add(v);
            host.setClipToPadding(false);
            host.addOnLayoutChangeListener((h, l, t, r, b, ol, ot, or, ob) -> {
                if (h instanceof ViewGroup) ((ViewGroup) h).setClipToPadding(false);
                ViewGroup.LayoutParams p = v.getLayoutParams();
                if (!(p instanceof ViewGroup.MarginLayoutParams)) return;
                ViewGroup.MarginLayoutParams m = (ViewGroup.MarginLayoutParams) p;
                int nl = -h.getPaddingLeft(), nr = -h.getPaddingRight();
                if (m.leftMargin != nl || m.rightMargin != nr) {
                    m.leftMargin = nl;
                    m.rightMargin = nr;
                    v.post(v::requestLayout);
                }
            });
            v.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                @Override
                public void onViewAttachedToWindow(View x) { v.start(); }

                @Override
                public void onViewDetachedFromWindow(View x) { v.stop(); }
            });
            if (v.isAttachedToWindow()) v.start();
            watchHost(host);
            SysUi.note("BB10 status bar attached (" + host.getClass().getSimpleName() + ")");
        } catch (Throwable t) {
            SysUi.note("status bar attach failed: " + t);
        }
    }

    /**
     * @return true if the touch was consumed by the BB10 status bar.
     */
    public static boolean dispatchStatusBarTouch(View host, MotionEvent event) {
        if (SysUi.res == null || host == null || !SysUi.hosts.contains(host)) return false;
        if (SysUi.lockShowing) return true;
        if (!SysUi.shadeOn) return false;
        try {
            ShadePanel.get().statusBarTouch(event);
        } catch (Throwable t) {
            SysUi.note("pull-down failed: " + t);
        }
        return true;
    }

    private static final Rect EMPTY = new Rect();
    private static final Rect tmp = new Rect();

    private static void watchHost(ViewGroup host) {
        List<TextView> clocks = new ArrayList<>();
        Class<?> clockCls = null;
        try {
            clockCls = Class.forName("com.android.systemui.statusbar.policy.Clock");
        } catch (Throwable ignored) {
        }
        int[] lastColor = {0};
        final Class<?> cc = clockCls;
        host.getViewTreeObserver().addOnPreDrawListener(() -> {
            try {
                boolean hide = SysUi.sbOn;
                for (int i = 0; i < host.getChildCount(); i++) {
                    View ch = host.getChildAt(i);
                    if (SysUi.ours.contains(ch)) continue;
                    boolean clipped = ch.getClipBounds(tmp) && tmp.isEmpty();
                    if (hide && !clipped) ch.setClipBounds(EMPTY);
                    else if (!hide && clipped) ch.setClipBounds(null);
                }
                if (cc != null) {
                    if (clocks.isEmpty()) collect(host, cc, clocks);
                    for (TextView c : clocks) {
                        int col = c.getCurrentTextColor();
                        if (col != lastColor[0]) {
                            lastColor[0] = col;
                            SysUi.setDark(android.graphics.Color.luminance(col) < 0.5f ? 1f : 0f, 3);
                        }
                        break;
                    }
                }
            } catch (Throwable t) {
                SysUi.note("status bar check failed: " + t);
            }
            return true;
        });
        host.addOnLayoutChangeListener((h, l, t, r, b, ol, ot, or, ob) -> clocks.clear());
    }

    private static void collect(View v, Class<?> cls, List<TextView> out) {
        if (cls.isInstance(v)) out.add((TextView) v);
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) collect(g.getChildAt(i), cls, out);
        }
    }

    // ----- dark icons / splash -----

    private static volatile boolean splashWhite;
    private static volatile boolean forcing;
    private static volatile Object darkDispatcher;
    private static volatile float realDark;

    public static float beforeDarkIntensity(Object dispatcher, float intensity) {
        if (!forcing) {
            darkDispatcher = dispatcher;
            realDark = intensity;
        }
        return splashWhite ? 0f : intensity;
    }

    public static void afterDarkIntensity(float intensity) {
        SysUi.setDark(intensity, 2);
    }

    public static void setSplashWhite(boolean on) {
        if (splashWhite == on) return;
        splashWhite = on;
        Object d = darkDispatcher;
        if (d == null) return;
        try {
            for (Class<?> c = d.getClass(); c != null; c = c.getSuperclass()) {
                for (Method m : c.getDeclaredMethods()) {
                    if (!m.getName().equals("applyDarkIntensity") || m.getParameterTypes().length != 1) continue;
                    m.setAccessible(true);
                    forcing = true;
                    try {
                        m.invoke(d, on ? 0f : realDark);
                    } finally {
                        forcing = false;
                    }
                    return;
                }
            }
        } catch (Throwable t) {
            SysUi.note("splash status bar: " + t);
        }
    }

    // ----- CommandQueue / shade -----

    public static boolean interceptExpand(boolean settings, String subPanel) {
        if (SysUi.lockShowing) return true;
        if (!SysUi.shadeOn || SysUi.res == null) return false;
        SysUi.main.post(ShadePanel::expand);
        return true;
    }

    public static boolean interceptToggle() {
        if (SysUi.lockShowing) return true;
        if (!SysUi.shadeOn || SysUi.res == null) return false;
        SysUi.main.post(ShadePanel::toggle);
        return true;
    }

    public static void onCollapseCommand() {
        SysUi.main.post(() -> ShadePanel.closeIfOpen(true));
    }

    public static void onShadeCollapse() {
        SysUi.main.post(() -> ShadePanel.closeIfOpen(true));
    }

    // ----- notifications -----

    public static void onNotificationsConnected(Context c, StatusBarNotification[] notifications) {
        ensureInit(c);
        SysUi.sync(notifications);
    }

    public static void onNotificationPosted(StatusBarNotification sbn) {
        if (sbn != null) SysUi.posted(sbn);
    }

    public static void onNotificationRemoved(StatusBarNotification sbn) {
        if (sbn != null) SysUi.removed(sbn);
    }

    // ----- volume / shutdown -----

    public static void onVolumeChangedW(Context c, int stream, int flags) {
        ensureInit(c);
        if (VolumeHud.shown(stream)) VolumeHud.lastStream = stream;
        boolean showUi = (flags & AudioManager.FLAG_SHOW_UI) != 0;
        if (showUi && SysUi.volumeOn && SysUi.res != null) SysUi.main.post(VolumeHud::onShowRequested);
        else VolumeHud.onVolumeChanged();
    }

    public static boolean suppressSystemVolumeDialog() {
        return SysUi.shuttingDown() || (SysUi.volumeOn && SysUi.res != null);
    }

    public static void onShutdownUi() {
        SysUi.markShutdown();
        VolumeHud.dismissNow();
    }

    public static void dismissVolumeHud() {
        VolumeHud.dismissNow();
    }

    // ----- screen record -----

    public static void setScreenRecordUx(Object ux) {
        BbTiles.recordUx = ux;
    }

    public static void setRecordingController(Object ctl) {
        BbTiles.recordCtl = ctl;
    }

    // ----- hide status bar window -----

    public static void watchNoStatusBar(Context c, Runnable onChange) {
        NoStatusBar.watch(c, onChange);
    }

    public static boolean hideStatusBar() {
        return NoStatusBar.isOn();
    }

    public static int noStatusBarHeight(Context c) {
        return NoStatusBar.stripPx(c);
    }

    // ----- misc -----

    public static void ensureInit(Context c) {
        if (c != null) SysUi.init(c);
    }

    public static void note(String s) {
        SysUi.note(s);
    }
}
