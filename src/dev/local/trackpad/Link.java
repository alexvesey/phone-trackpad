package dev.local.trackpad;

import android.os.SystemClock;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.LinkedBlockingQueue;

/**
 * Text-line link to phone-touch.py on the netbook, through `adb reverse
 * tcp:27199 tcp:27199`. The netbook speaks first ("hello key=value ..."),
 * which is also how gesture timings are tuned without rebuilding the app.
 *
 * Netbook -> phone:  v pct 0|1 laptop volume changed (percent, muted)
 * Phone -> netbook:  m dx dy   pointer motion, dp
 *                    s dx dy   two-finger scroll, dp of finger travel
 *                    b n 1|0   button n (1 left, 2 right) down/up
 */
final class Link {
    static final int PORT = 27199;
    /** Give up if the netbook never answers within this long after launch. */
    private static final long FIRST_CONNECT_MS = 30000;
    /** ...or if it disappears (unplug) for this long. */
    private static final long LOST_MS = 4000;

    /** Gesture timings; the netbook can override them in its hello line. */
    static final class Tuning {
        int tapMs = 180;      // longest touch that still counts as a tap
        int dragMs = 180;     // after a tap, how long a new touch turns into a drag
        int twoTapMs = 300;   // longest two-finger tap (right click)
        float slopDp = 8;     // movement allowed in a tap
        String orient = "";   // how the phone is held: cw, ccw, portrait, or auto
        int display = -1;     // the desktop's (virtual) display id
    }

    private final MainActivity activity;
    private final LinkedBlockingQueue<String> queue = new LinkedBlockingQueue<>();
    private volatile boolean running = true;
    private volatile boolean connected;
    private volatile Socket socket;
    private volatile OutputStream out;
    private Thread reader, writer;

    Link(MainActivity activity) {
        this.activity = activity;
    }

    void start() {
        reader = new Thread(this::readLoop, "trackpad-link");
        writer = new Thread(this::writeLoop, "trackpad-write");
        reader.start();
        writer.start();
    }

    void stop() {
        running = false;
        closeSocket();
        reader.interrupt();
        writer.interrupt();
    }

    void move(float dx, float dy) {
        send(String.format(Locale.ROOT, "m %.2f %.2f\n", dx, dy));
    }

    void scroll(float dx, float dy) {
        send(String.format(Locale.ROOT, "s %.2f %.2f\n", dx, dy));
    }

    void button(int n, boolean down) {
        send("b " + n + (down ? " 1\n" : " 0\n"));
    }

    private void send(String line) {
        if (connected) {
            queue.offer(line);
        }
    }

    private void readLoop() {
        long startedAt = SystemClock.elapsedRealtime();
        long lostAt = -1;
        while (running) {
            Socket s = new Socket();
            try {
                s.connect(new InetSocketAddress("127.0.0.1", PORT), 1000);
                s.setTcpNoDelay(true);
                // adb accepts the connection even when nothing listens on the
                // netbook side, so only the hello line proves it's there.
                s.setSoTimeout(3000);
                BufferedReader in = new BufferedReader(
                        new InputStreamReader(s.getInputStream(), StandardCharsets.US_ASCII));
                String hello = in.readLine();
                if (hello == null || !hello.startsWith("hello")) {
                    throw new IOException("no hello");
                }
                s.setSoTimeout(0);
                socket = s;
                queue.clear();
                out = s.getOutputStream();
                connected = true;
                activity.onLinkState(true, parseTuning(hello));
                String line;
                while (running && (line = in.readLine()) != null) {
                    String[] p = line.trim().split("\\s+");
                    if (p.length == 3 && p[0].equals("v")) {
                        try {
                            activity.onVolume(Integer.parseInt(p[1]), p[2].equals("1"));
                        } catch (NumberFormatException ignored) {
                            // malformed: skip
                        }
                    }
                }
            } catch (IOException e) {
                // not there (yet), or gone
            }
            boolean wasConnected = connected;
            connected = false;
            out = null;
            closeQuietly(s);
            if (wasConnected) {
                lostAt = SystemClock.elapsedRealtime();
                activity.onLinkState(false, null);
            }
            if (!running) {
                return;
            }
            long now = SystemClock.elapsedRealtime();
            if ((lostAt < 0 && now - startedAt > FIRST_CONNECT_MS)
                    || (lostAt >= 0 && now - lostAt > LOST_MS)) {
                activity.onLinkGone();
                return;
            }
            SystemClock.sleep(500);
        }
    }

    private void writeLoop() {
        while (running) {
            String line;
            try {
                line = queue.take();
            } catch (InterruptedException e) {
                return;
            }
            OutputStream o = out;
            if (o == null) {
                continue;
            }
            try {
                o.write(line.getBytes(StandardCharsets.US_ASCII));
            } catch (IOException e) {
                closeSocket();
            }
        }
    }

    private static Tuning parseTuning(String hello) {
        Tuning t = new Tuning();
        for (String kv : hello.trim().split("\\s+")) {
            int eq = kv.indexOf('=');
            if (eq <= 0) {
                continue;
            }
            String k = kv.substring(0, eq);
            String v = kv.substring(eq + 1);
            try {
                switch (k) {
                    case "tap": t.tapMs = Integer.parseInt(v); break;
                    case "drag": t.dragMs = Integer.parseInt(v); break;
                    case "twotap": t.twoTapMs = Integer.parseInt(v); break;
                    case "slop": t.slopDp = Float.parseFloat(v); break;
                    case "orient": t.orient = v; break;
                    case "display": t.display = Integer.parseInt(v); break;
                    default: break;
                }
            } catch (NumberFormatException ignored) {
                // keep the default
            }
        }
        return t;
    }

    private void closeSocket() {
        closeQuietly(socket);
    }

    private static void closeQuietly(Socket s) {
        if (s != null) {
            try {
                s.close();
            } catch (IOException ignored) {
                // closing anyway
            }
        }
    }
}
