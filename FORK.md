# Fork boundary

This is a compatibility fork of [leonavas/veincast](https://github.com/leonavas/veincast)
at `14d2ebb30f7c282e03f4deadcd7db29e9479343c`. Destination:
[shuv1337/veincast](https://github.com/shuv1337/veincast).

No rebranding: the package, binary, CLI, display name, existing environment
variables, cache paths, agent wire protocol, scrcpy server and version remain
Veincast. Original history, 0BSD license and NOTICE remain; bundled scrcpy
server/Apache-2.0 and transfuse/MIT attribution retained. Future upstream merges
should preserve the TV compatibility tests and explicit TV input selection.

The fork introduces a TV keypad mode and Leanback launcher support while
preserving ordinary phone input and the explicit `--phone` real-display guard.

## Initial validation

On Linux x86_64 with Blood 0.0.28 and SDL3 3.4.22:

- Upstream and fork release builds passed. Four native Blood tests and 41 Java
  launcher/real-display checks passed. Rebuilding the helper with JDK 21 plus
  platform/build-tools 36 produces the tracked JAR byte for byte; the original
  scrcpy server SHA-256 is unchanged.
- On a fresh Android TV API 33 emulator, `apps` returned the union of five
  ordinary/Leanback launcher packages. `com.android.tv.settings` resolves
  under Leanback but not under ordinary LAUNCHER; `agent open --phone` opened it.
  Without `--phone`, the helper refused TV background launch (exit 1).
- Real-display snapshots, D-pad/center/back/home, and a JPEG screenshot ran on
  that emulator. The scrcpy video path connected and rendered actual H.264
  frames in an isolated X11 window. Sending Down/Enter in the TV GUI entered
  Device Preferences, and sending Escape returned to Settings, as verified
  by live agent snapshots.
- Both baseline and patched affected-source lint had one existing warning
  and six existing advice findings; no new findings.
- Physical Google TV, wireless latency/quality, DRM playback, audio, and
  phone hardware compatibility are not qualified by these tests. No physical
  device was awakened or modified.

## Physical dogfood and paired desktop launchers

The owner subsequently tested interactive Veincast on a physical Google TV
(Chromecast with Google TV, Basement/Den). They confirmed it worked great and
felt very fast. This is subjective owner feedback, not a measured FPS, latency,
or audio/DRM qualification.

The Linux desktop entry is designed to pick from already-authenticated, online
ADB transports. The optional one-click Basement launcher resolves a locally
configured, known mDNS identity and address; mDNS collision aliases for the
same endpoint are collapsed and a dynamically rotated port can be used only
if the corresponding transport is already authorized and online. The launcher
never runs `adb connect`, `adb pair`, or `adb tcpip`; ambiguity or offline state
is an error, not permission to connect to another TV. Private identity details
remain local. Existing matching interactive sessions are focused where possible
rather than duplicated. The standard CLI retains its upstream options.
