package dev.local.trackpad;

import android.app.Activity;
import android.content.pm.ActivityInfo;
import android.os.Bundle;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.window.OnBackInvokedDispatcher;

/**
 * Full-screen, near-black trackpad. phone-touch.py on the netbook launches it
 * on the phone's own screen when the phone desktop starts; it closes itself a
 * few seconds after the netbook goes away (unplug).
 */
public class MainActivity extends Activity {
    private Link link;
    private PadView pad;
    private VolumeOsd osd;
    private int desktopDisplay = -1;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        // Usable straight away, even on the lock screen; wakes the screen.
        setShowWhenLocked(true);
        setTurnScreenOn(true);

        WindowManager.LayoutParams lp = getWindow().getAttributes();
        lp.screenBrightness = 0.01f;   // as dim as it goes while we're shown
        lp.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        getWindow().setAttributes(lp);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().setDecorFitsSystemWindows(false);

        osd = new VolumeOsd(this);
        link = new Link(this);
        pad = new PadView(this, link);
        setContentView(pad);

        // Swallow the back gesture so a stray edge swipe doesn't close the pad.
        // Swipe up from the bottom (home) still leaves.
        getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                OnBackInvokedDispatcher.PRIORITY_DEFAULT, () -> { });

        hideBars();
        link.start();
    }

    private void hideBars() {
        WindowInsetsController c = getWindow().getInsetsController();
        if (c != null) {
            c.hide(WindowInsets.Type.systemBars());
            c.setSystemBarsBehavior(
                    WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        }
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            hideBars();
        }
    }

    @Override
    protected void onDestroy() {
        link.stop();
        osd.remove();
        super.onDestroy();
    }

    /** Called from the link thread. */
    void onLinkState(boolean connected, Link.Tuning t) {
        runOnUiThread(() -> {
            if (t != null) {
                applyOrientation(t.orient);
                desktopDisplay = t.display;
            }
            pad.setConnected(connected, t);
        });
    }

    /**
     * Lock the pad to the way the phone is held, so "right" on the pad is
     * right on the desktop. "cw" = turned 90 degrees clockwise from upright
     * (top of the phone pointing right), which Android calls reverse landscape.
     */
    private void applyOrientation(String orient) {
        int o;
        switch (orient) {
            case "cw": o = ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE; break;
            case "ccw": o = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE; break;
            case "portrait": o = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT; break;
            default: o = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED; break;
        }
        if (getRequestedOrientation() != o) {
            setRequestedOrientation(o);
        }
    }

    /** Called from the link thread: the laptop's volume changed. */
    void onVolume(int percent, boolean muted) {
        runOnUiThread(() -> {
            if (!osd.show(desktopDisplay, percent, muted)) {
                pad.showVolume(percent, muted);   // fallback: on the phone screen
            }
        });
    }

    /** Called from the link thread when the netbook has gone for good. */
    void onLinkGone() {
        runOnUiThread(this::finish);
    }
}
