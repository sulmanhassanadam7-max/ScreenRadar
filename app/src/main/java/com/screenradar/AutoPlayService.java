package com.screenradar;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.content.Intent;
import android.graphics.Path;
import android.util.DisplayMetrics;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;

public class AutoPlayService extends AccessibilityService {
    public static volatile AutoPlayService instance;
    private boolean busy = false;
    private long lastDispatch = 0;

    @Override
    protected void onServiceConnected() {
        instance = this;
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
    }

    @Override
    public void onInterrupt() {
    }

    @Override
    public boolean onUnbind(Intent intent) {
        instance = null;
        return super.onUnbind(intent);
    }

    public void play(float jx, float jy, float dx, float dy, float[] btn) {
        long now = System.currentTimeMillis();
        if (busy && now - lastDispatch < 700) return;
        boolean move = dx != 0 || dy != 0;
        if (!move && btn == null) return;

        DisplayMetrics dm = new DisplayMetrics();
        ((WindowManager) getSystemService(WINDOW_SERVICE)).getDefaultDisplay().getRealMetrics(dm);
        float sw = dm.widthPixels;
        float sh = dm.heightPixels;

        GestureDescription.Builder b = new GestureDescription.Builder();
        if (move) {
            float r = 0.06f * sw;
            Path p = new Path();
            p.moveTo(jx * sw, jy * sh);
            p.lineTo(jx * sw + dx * r, jy * sh + dy * r);
            b.addStroke(new GestureDescription.StrokeDescription(p, 0, 380));
        }
        if (btn != null) {
            Path t = new Path();
            t.moveTo(btn[0] * sw, btn[1] * sh);
            b.addStroke(new GestureDescription.StrokeDescription(t, 120, 70));
        }
        busy = true;
        lastDispatch = now;
        boolean ok = dispatchGesture(b.build(), new GestureResultCallback() {
            @Override
            public void onCompleted(GestureDescription g) {
                busy = false;
            }

            @Override
            public void onCancelled(GestureDescription g) {
                busy = false;
            }
        }, null);
        if (!ok) busy = false;
    }
}
