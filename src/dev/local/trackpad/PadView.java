package dev.local.trackpad;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.os.Handler;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.View;

/**
 * The whole screen is the pad.
 *
 *   one finger slides       -> move the pointer
 *   one-finger tap          -> left click
 *   tap, then touch & slide -> drag with the left button held
 *   double tap              -> double click
 *   two-finger tap          -> right click
 *   two fingers slide       -> scroll
 */
final class PadView extends View {
    private final Link link;
    private final float density;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);

    private boolean connected;
    private int volume = -1;          // >= 0 while the fallback volume bar shows
    private boolean volumeMuted;
    private final Paint bar = new Paint();
    private final Runnable hideVolume = () -> {
        volume = -1;
        invalidate();
    };
    private Link.Tuning tuning = new Link.Tuning();

    // State of the current gesture (first finger down .. last finger up).
    private long downTime;
    private int maxPointers;
    private boolean moved;      // went past the tap slop
    private boolean multi;      // two or more fingers were down (scroll / right click)
    private int trackId = -1;   // pointer followed for one-finger motion
    private float startX, startY, lastX, lastY;

    // Tap-and-drag: after a tap the left button stays down for tuning.dragMs.
    // A new touch in that window keeps it down and drags; otherwise it's released.
    private boolean tapHeld;
    private boolean dragging;
    private final Runnable releaseTap = this::releaseTapNow;

    private void releaseTapNow() {
        if (tapHeld) {
            tapHeld = false;
            link.button(1, false);
        }
    }

    PadView(Context context, Link link) {
        super(context);
        this.link = link;
        this.density = getResources().getDisplayMetrics().density;
        setBackgroundColor(Color.BLACK);
        setKeepScreenOn(true);
        text.setColor(0xFF555555);
        text.setTextAlign(Paint.Align.CENTER);
        text.setTextSize(16 * density);
    }

    void setConnected(boolean connected, Link.Tuning t) {
        this.connected = connected;
        if (t != null) {
            tuning = t;
        }
        if (!connected) {
            reset();
        }
        invalidate();
    }

    /** Fallback when the bar can't be drawn on the desktop itself. */
    void showVolume(int percent, boolean muted) {
        volume = Math.max(0, Math.min(100, percent));
        volumeMuted = muted;
        handler.removeCallbacks(hideVolume);
        handler.postDelayed(hideVolume, 1500);
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (!connected) {
            canvas.drawText("Trackpad: waiting for the netbook…",
                    getWidth() / 2f, getHeight() / 2f, text);
        } else if (volume >= 0) {
            float w = getWidth() * 0.6f, h = 8 * density;
            float x = (getWidth() - w) / 2f, y = getHeight() / 2f;
            bar.setColor(0xFF333333);
            canvas.drawRect(x, y, x + w, y + h, bar);
            bar.setColor(volumeMuted ? 0xFF555555 : 0xFF999999);
            canvas.drawRect(x, y, x + w * volume / 100f, y + h, bar);
            canvas.drawText((volumeMuted ? "Muted " : "Volume ") + volume + "%",
                    getWidth() / 2f, y - 12 * density, text);
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        float slop = tuning.slopDp * density;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                downTime = e.getEventTime();
                maxPointers = 1;
                moved = false;
                multi = false;
                trackId = e.getPointerId(0);
                startX = lastX = e.getX(0);
                startY = lastY = e.getY(0);
                if (tapHeld) {
                    // Touch right after a tap: keep the button down and drag.
                    handler.removeCallbacks(releaseTap);
                    tapHeld = false;
                    dragging = true;
                }
                break;
            }
            case MotionEvent.ACTION_POINTER_DOWN: {
                maxPointers = Math.max(maxPointers, e.getPointerCount());
                if (!dragging) {
                    multi = true;
                    lastX = centroidX(e, -1);
                    lastY = centroidY(e, -1);
                    if (!moved) {
                        startX = lastX;
                        startY = lastY;
                    }
                }
                break;
            }
            case MotionEvent.ACTION_MOVE: {
                if (multi) {
                    if (e.getPointerCount() < 2) {
                        break;   // one finger left over from a scroll: ignore
                    }
                    float cx = centroidX(e, -1), cy = centroidY(e, -1);
                    if (!moved && Math.hypot(cx - startX, cy - startY) > slop) {
                        moved = true;
                    }
                    if (moved) {
                        link.scroll((cx - lastX) / density, (cy - lastY) / density);
                    }
                    lastX = cx;
                    lastY = cy;
                } else {
                    int i = e.findPointerIndex(trackId);
                    if (i < 0) {
                        break;
                    }
                    float x = e.getX(i), y = e.getY(i);
                    if (!moved && Math.hypot(x - startX, y - startY) > slop) {
                        moved = true;
                    }
                    link.move((x - lastX) / density, (y - lastY) / density);
                    lastX = x;
                    lastY = y;
                }
                break;
            }
            case MotionEvent.ACTION_POINTER_UP: {
                int up = e.getActionIndex();
                if (multi) {
                    // Re-base on the fingers that stay, so the scroll doesn't jump.
                    lastX = centroidX(e, up);
                    lastY = centroidY(e, up);
                } else if (e.getPointerId(up) == trackId) {
                    for (int j = 0; j < e.getPointerCount(); j++) {
                        if (j != up) {
                            trackId = e.getPointerId(j);
                            lastX = e.getX(j);
                            lastY = e.getY(j);
                            break;
                        }
                    }
                }
                break;
            }
            case MotionEvent.ACTION_UP: {
                long duration = e.getEventTime() - downTime;
                if (dragging) {
                    dragging = false;
                    link.button(1, false);
                    if (!moved && duration < tuning.tapMs) {
                        // Second quick tap: make it a double click.
                        link.button(1, true);
                        link.button(1, false);
                    }
                } else if (!multi && !moved && duration < tuning.tapMs) {
                    link.button(1, true);
                    tapHeld = true;
                    handler.postDelayed(releaseTap, tuning.dragMs);
                } else if (multi && maxPointers == 2 && !moved && duration < tuning.twoTapMs) {
                    link.button(2, true);
                    link.button(2, false);
                }
                trackId = -1;
                break;
            }
            case MotionEvent.ACTION_CANCEL:
                reset();
                break;
            default:
                break;
        }
        return true;
    }

    /** Let go of anything held and forget the gesture. */
    private void reset() {
        handler.removeCallbacks(releaseTap);
        if (tapHeld || dragging) {
            link.button(1, false);
        }
        tapHeld = false;
        dragging = false;
        multi = false;
        moved = false;
        trackId = -1;
    }

    /** Centre of the first two pointers, leaving out index {@code skip}. */
    private static float centroidX(MotionEvent e, int skip) {
        float sum = 0;
        int n = 0;
        for (int i = 0; i < e.getPointerCount() && n < 2; i++) {
            if (i != skip) {
                sum += e.getX(i);
                n++;
            }
        }
        return n == 0 ? 0 : sum / n;
    }

    private static float centroidY(MotionEvent e, int skip) {
        float sum = 0;
        int n = 0;
        for (int i = 0; i < e.getPointerCount() && n < 2; i++) {
            if (i != skip) {
                sum += e.getY(i);
                n++;
            }
        }
        return n == 0 ? 0 : sum / n;
    }
}
