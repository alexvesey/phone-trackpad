package dev.local.trackpad;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.hardware.display.DisplayManager;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Display;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;

/**
 * A small volume bar shown on the desktop (scrcpy's virtual display) when the
 * laptop's volume keys are pressed. The laptop plays the phone's sound, so
 * the netbook reports its own volume here; Android's volume panel doesn't
 * apply. Needs "display over other apps", which phone-touch.py grants.
 */
final class VolumeOsd {
    private static final long SHOW_MS = 1500;

    private final Context base;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable hide = this::hide;
    private WindowManager wm;
    private Bar bar;
    private int displayId = -1;

    VolumeOsd(Context base) {
        this.base = base;
    }

    /** Returns false if it couldn't be shown on that display. */
    boolean show(int onDisplay, int percent, boolean muted) {
        if (bar == null || onDisplay != displayId) {
            remove();
            if (!create(onDisplay)) {
                return false;
            }
        }
        bar.set(percent, muted);
        bar.setVisibility(View.VISIBLE);
        handler.removeCallbacks(hide);
        handler.postDelayed(hide, SHOW_MS);
        return true;
    }

    private boolean create(int onDisplay) {
        if (onDisplay < 0 || !Settings.canDrawOverlays(base)) {
            return false;
        }
        Display d = base.getSystemService(DisplayManager.class).getDisplay(onDisplay);
        if (d == null) {
            return false;
        }
        try {
            Context wc = base.createWindowContext(
                    d, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null);
            float dp = wc.getResources().getDisplayMetrics().density;
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                    Math.round(300 * dp), Math.round(44 * dp),
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    PixelFormat.TRANSLUCENT);
            lp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
            lp.y = Math.round(48 * dp);
            lp.setTitle("Volume");
            Bar b = new Bar(wc, dp);
            WindowManager m = wc.getSystemService(WindowManager.class);
            m.addView(b, lp);
            wm = m;
            bar = b;
            displayId = onDisplay;
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    private void hide() {
        if (bar != null) {
            bar.setVisibility(View.GONE);
        }
    }

    void remove() {
        handler.removeCallbacks(hide);
        if (bar != null) {
            try {
                wm.removeViewImmediate(bar);
            } catch (RuntimeException ignored) {
                // display already gone
            }
        }
        bar = null;
        wm = null;
        displayId = -1;
    }

    /** "Volume [=====     ] 40%" on a dark rounded pill. */
    static final class Bar extends View {
        private final float dp;
        private final Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private int percent;
        private boolean muted;

        Bar(Context c, float dp) {
            super(c);
            this.dp = dp;
            bg.setColor(0xE6202124);
            track.setColor(0x40FFFFFF);
            text.setColor(0xFFFFFFFF);
            text.setTextSize(14 * dp);
        }

        void set(int percent, boolean muted) {
            this.percent = Math.max(0, Math.min(100, percent));
            this.muted = muted;
            fill.setColor(muted ? 0xFF808080 : 0xFFFFFFFF);
            invalidate();
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            r.set(0, 0, w, h);
            c.drawRoundRect(r, h / 2, h / 2, bg);

            float pad = 18 * dp;
            float baseline = h / 2 - (text.descent() + text.ascent()) / 2;
            String label = muted ? "Muted" : "Volume";
            text.setTextAlign(Paint.Align.LEFT);
            c.drawText(label, pad, baseline, text);
            String pct = percent + "%";
            text.setTextAlign(Paint.Align.RIGHT);
            c.drawText(pct, w - pad, baseline, text);

            float left = pad + text.measureText("Volume") + 12 * dp;
            float right = w - pad - text.measureText("100%") - 12 * dp;
            float th = 6 * dp;
            r.set(left, h / 2 - th / 2, right, h / 2 + th / 2);
            c.drawRoundRect(r, th / 2, th / 2, track);
            r.right = left + (right - left) * percent / 100f;
            c.drawRoundRect(r, th / 2, th / 2, fill);
        }
    }
}
