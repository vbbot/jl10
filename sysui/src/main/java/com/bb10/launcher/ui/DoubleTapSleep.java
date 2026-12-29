package com.bb10.launcher.ui;

import android.content.Context;
import android.os.PowerManager;
import android.util.Log;
import android.view.MotionEvent;
import android.view.ViewConfiguration;

/**
 * Detects a double tap on a status bar and puts the device to sleep.
 *
 * Shared by StatusBarView (the launcher's own status bar) and ShadePanel
 * (touches intercepted from SystemUI's PhoneStatusBarView).
 */
public final class DoubleTapSleep {
    private static final String TAG = "JL10";

    private final int touchSlop;
    private final int doubleTapSlop;
    private final long timeout;
    private final PowerManager powerManager;

    private boolean tracking;
    private boolean moved;
    private boolean secondTap;
    private float downX, downY;
    private long lastDownTime;
    private float lastDownX, lastDownY;

    public DoubleTapSleep(Context context) {
        ViewConfiguration vc = ViewConfiguration.get(context);
        touchSlop = vc.getScaledTouchSlop();
        doubleTapSlop = vc.getScaledDoubleTapSlop();
        timeout = ViewConfiguration.getDoubleTapTimeout();
        powerManager = context.getSystemService(PowerManager.class);
    }

    public void onDown(MotionEvent e) {
        float x = e.getRawX();
        float y = e.getRawY();
        long t = e.getDownTime();
        secondTap = lastDownTime != 0 && t >= lastDownTime
                && t - lastDownTime <= timeout
                && distanceSq(x, y, lastDownX, lastDownY)
                        <= (float) doubleTapSlop * doubleTapSlop;
        tracking = true;
        moved = false;
        downX = x;
        downY = y;
    }

    public void onMove(MotionEvent e) {
        if (!tracking || moved) return;
        if (distanceSq(e.getRawX(), e.getRawY(), downX, downY)
                > (float) touchSlop * touchSlop) {
            moved = true;
        }
    }

    /** Call for ACTION_UP. Returns true when this tap completed a double tap. */
    public boolean onUp(MotionEvent e) {
        if (!tracking) return false;
        tracking = false;
        if (moved) {
            reset();
            return false;
        }
        if (secondTap) {
            reset();
            putToSleep(e);
            return true;
        }
        lastDownTime = e.getDownTime();
        lastDownX = downX;
        lastDownY = downY;
        secondTap = false;
        return false;
    }

    public void cancel() {
        tracking = false;
        moved = false;
        secondTap = false;
        reset();
    }

    private void reset() {
        lastDownTime = 0;
        lastDownX = 0;
        lastDownY = 0;
        secondTap = false;
    }

    private void putToSleep(MotionEvent e) {
        if (powerManager == null) return;
        try {
            powerManager.goToSleep(e.getEventTime());
        } catch (Throwable t) {
            Log.w(TAG, "double tap sleep failed", t);
        }
    }

    private static float distanceSq(float x1, float y1, float x2, float y2) {
        float dx = x1 - x2;
        float dy = y1 - y2;
        return dx * dx + dy * dy;
    }
}
