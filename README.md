# phone-trackpad

A tiny Android app (plain Java, no Gradle, no Android Studio) that turns the
**phone's own screen into a trackpad** for a computer driving the phone's
desktop-mode display — dark screen, all pad. Gestures: tap = click, two-finger
tap = right click, two-finger drag = scroll, tap-and-drag = drag. A volume bar
can also be drawn on the desktop display.

It doesn't talk to anything on its own: it connects to `127.0.0.1:27199`, which
the host exposes with `adb reverse tcp:27199 tcp:27199`. It's the companion of
[pixel-desktop](https://github.com/alexvesey/pixel-desktop), which runs the host
side (`phone-touch.py`), but the protocol is simple enough to drive from
anything.

## Build

```
sh build.sh
```
Downloads Android build-tools 36, platform 36 and a JDK 21 into
`~/.cache/android-build` (about 650 MB, checksums verified), then produces
`trackpad.apk` and `trackpad.version`. A signing key `trackpad.keystore` is
generated on first build (git-ignored; keep it, updates must use the same key).
Install: `adb install -r trackpad.apk`. `minSdk` is 34.

## Protocol (newline-delimited text)

Host speaks first: `hello tap=<ms> drag=<ms> twotap=<ms> slop=<dp> orient=<cw|ccw|portrait|auto> display=<id>`
(any subset; tunes gestures and orientation without a rebuild).

| Direction | Line | Meaning |
|---|---|---|
| phone → host | `m dx dy` | pointer motion, dp |
| phone → host | `s dx dy` | two-finger scroll, dp of finger travel |
| phone → host | `b n 1\|0` | button n (1 left, 2 right) down/up |
| host → phone | `v pct 0\|1` | volume percent, muted (shows the volume bar) |

The app closes itself 4 s after the link drops, or 30 s after launch if the
host never answers. The volume bar needs `SYSTEM_ALERT_WINDOW`:
`adb shell appops set dev.local.trackpad SYSTEM_ALERT_WINDOW allow`.

Package: `dev.local.trackpad`.
