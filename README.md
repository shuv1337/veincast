<h1 align="center"><img src="branding/cover.png" alt="Veincast" width="100%"></h1>

Shows your Android screen on the computer, lets you control it with mouse and keyboard, and gives AI agents a phone that they can really use. No app to install on the phone.

- **A faster rewrite of [scrcpy](https://github.com/Genymobile/scrcpy)**: the original client, in C, was rewritten in [Blood](https://github.com/anomalyco/blood). The picture reacts 13 ms sooner, with half the CPU and less than half the memory ([numbers](#faster-than-scrcpy)). Some [features are still missing](#status), such as recording and camera.
- **Made for agents too**: `veincast agent` reads the screen as text in less than 0.1 s, against 2.5 s for adb, and works on a virtual display while you use the phone ([how to use it](#for-agents)).

The server, which runs on the phone, is the official one from scrcpy v5.2, unchanged.

## For agents

With plain adb, an agent waits 2.5 s to read the screen, computes coordinates and takes over the phone. With `veincast agent`, it reads a short text, taps by reference and gets the new screen in the same call:

```console
$ out/veincast agent open com.android.settings -s
background 702x1560 display=7
window com.android.settings "Settings"
  text "Settings"
  button "Search settings" ref=e1
  list scrollable ref=e2
    item "Connections · Wi-Fi • Bluetooth • SIM manager" ref=e5
    …
$ out/veincast agent tap e5 -s
```

- **Stays out of your way**: apps open on a virtual display. There is no window on the PC, and the phone's screen stays free. `--phone` uses the real screen.
- **Does not tap the wrong item**: if what the ref pointed to is gone or has changed, the command fails instead of tapping.
- **Needs no `sleep`**: `-s` waits for the screen to settle, and `wait --text` waits for a text.
- **Accepts accents**, which `adb shell input text` does not handle well.

Measured on 2026-12-30 on an S21+, over USB, in Settings. 5 measurements for Veincast, on the virtual display, and 3 for adb:

| | `veincast agent` | plain adb |
|---|---|---|
| Read the screen | 60 to 75 ms | 2.5 s (`uiautomator dump`) |
| Screenshot | 55 to 110 ms | 1.5 s (`screencap -p`) |

An action with `-s` takes about 1 s, because it waits for the new screen to settle. The first call takes longer (0.9 s on the real screen), because it sends and starts the helper.

Commands: `open`, `snapshot`, `tap`, `type`, `key`, `scroll`, `swipe`, `wait`, `screenshot`, `apps` and `close`. See `out/veincast agent --help`. With several devices, use `ANDROID_SERIAL`.

To teach your agent, give it the skill [`skills/veincast-agent`](skills/veincast-agent/SKILL.md). The details are in [How the agent works](#how-the-agent-works).

## Faster than scrcpy

Measured on 2026-12-30, at 1080x2400, against scrcpy 5.2 in its default mode (VA-API). With the phone in power saving mode, 60 Hz, 2 runs per client and a game open on the PC:

| | Veincast | scrcpy | |
|---|---|---|---|
| From the scroll until the picture changes, median / p95 | 46.2 / 55.6 ms | 59.2 / 66.0 ms | -22% / -16% |
| From the packet to the screen, median / p95 | 2.5 / 4.9 ms | 3.3 / 5.9 ms | -24% / -17% |
| From start to picture | 861 ms | 1123 ms | -23% |

With a replayed video, without the phone and without the game:

| | Veincast | scrcpy | |
|---|---|---|---|
| CPU at 60 fps, per second | 28 ms | 59 ms | -53% |
| CPU when idle, per second | 6 ms | 20 ms | -70% |
| Memory (PSS) | 70 MB | 181 MB | -61% |

What counts against it:

- Most of the gain in reaction time comes from the phone's encoder, which Veincast puts in a fast mode. In exchange, the picture is a little coarser in motion.
- There are few runs with the phone, on only one device and one PC.
- With the recorded video, counting until the GPU is done, the median is a tie (2.1 ms) and scrcpy wins at p95 (2.8 against 3.7 ms).

The full tables and the raw data are in [`tools/bench/results`](tools/bench/results/2026-12-30/README.md), and the method is in [`tools/bench`](tools/bench/README.md).

## Usage

```sh
blood build veincast.main --release -o out/veincast
out/veincast            # mirrors the device
out/veincast --help
```

The program looks for the server in `server/`, next to the folder of the binary, or in `$VEINCAST_SERVER`.

The scrcpy shortcuts, with left Alt or Super: `Alt+H` home, `Alt+B` back, `Alt+S` recents, `Alt+V` paste, `Alt+←/→` rotate the window, `Alt+F` full screen, `Alt+Q` quit. Our own:

- `Alt+L`: locks touch, with a red frame.
- `Alt+E`: crops or shows the black bars. `--keep-bars` starts without cropping.
- `Alt+W`: fits the window to the picture, also on Hyprland.
- `pkill -USR1 -x veincast` fits the window and `pkill -USR2 -x veincast` locks, for use in a bar.

Options that are not obvious:

- `--power-saving`: uses the server's defaults. Uses less battery, with more delay.
- `--video-encoder=NAME` and `--video-codec-options=key[:type]=value,...`: your values win over ours.
- `--software-decoder`: decodes on the CPU, without Vulkan.
- `--tcpip[=[+]IP[:PORT]]`: connects over the network (Wi-Fi, Tailscale; port 5555). Without an address, it moves the device from the cable to Wi-Fi. `+` reconnects.
- `--keep-active`: keeps the device awake on battery too.

## Status

Made on Linux and tested on a Galaxy S21+ (Android 15), over USB:

- H.264 video on the GPU, with the pure Blood decoder as a fallback. Changes of size and color.
- Click, scroll, keyboard with accents, shortcuts, lock and window rotation.
- Window on Hyprland: floats, centers and takes the shape of the phone.
- `veincast agent`: all commands. Not tested yet: another device, and the virtual display with the phone locked or off the cable.
- Tunnel through `adb reverse` and `adb forward`, and virtual display (`--new-display`).

Written, but not tested yet:

- Sound: the stream opens and plays, but nobody has listened to it yet.
- `--tcpip` and the change of encoder after a refusal: only with a simulated adb.
- Clipboard in both directions, pinch, touch screen and device rotation.
- Full screen, pause, `-S`, `-w`, `--crop` and closing with the window button.
- AMD or Intel GPU.

Open problem: in 1 of more than 100 test sessions, the server ignored all commands. The cause is unknown.

Missing: recording, camera, gamepad, UHID keyboard and mouse, file drop, H.265 and AV1, macOS and Windows.

## How it works

| Folder | What it is |
|---|---|
| `app/` | The client: `adb` and `server` (connection), `link` (sockets), `video`, `audio`, `input`, `keys`, `screen`, `control` (messages) |
| `agent/` | The `veincast agent` helper on the phone; the PC side is `app/agent.blood` |
| `pkg/gpu/` | The H.264 decoder with Vulkan Video, through FFI |
| `pkg/sdl/` | The SDL3 functions that we use, through FFI, without C code |
| `pkg/transfuse/` | The H.264 decoder from [transfuse](https://github.com/oglassdev/transfuse) (commit `c250ee5`), in pure Blood |
| `server/` | The official server, the scrcpy license and the compiled helper |
| `tools/decode/` | Measures the decoder and writes the result to compare with FFmpeg |
| `tools/bench/` | The method and the results of the comparison with the original scrcpy |

One thread reads and decodes the video and leaves only the newest frame for the main thread, which takes care of the window. Sound, sending and receiving have one thread each.

### Decisions

- **SDL3 and not the `ui` package**: it takes YUV directly, gives audio and input, and is what scrcpy uses.
- **Sound as PCM** (`audio_codec=raw`): costs 1.5 Mbit/s and needs no Opus decoder, which does not exist in Blood.
- **A copy of transfuse**: it only decodes whole files. `h264/decode/live.blood` is ours and decodes one frame at a time, without delay. It does not accept B-frames, which the server does not ask for. We removed the encoders, HEVC and the tests.
- **At most 3 rows of macroblocks in parallel**: the transfuse rings hold 4 rows; with 4 threads, the picture comes out wrong now and then.
- **Vulkan Video and not NVDEC**: it has the same delay here and also exists on AMD and Intel. The picture is drawn where it was decoded, without a trip through the CPU. If it fails, the Blood decoder takes over.
- **Encoder**: uses `OMX.Exynos.AVC.Encoder` when the phone has it, with `operating-rate=32767` and no periodic key frames. If it refuses, Veincast tries the device's own and then the server's default. The one that worked is kept in `~/.cache/veincast`, per device and Android version. After an error in the video, the client asks for a full picture.
- **Samsung limit**: the encoder brings the server down if the arguments are longer than 255 bytes. Veincast drops its own options first and tells you.
- **Files on the phone**: the server is kept in `/data/local/tmp/veincast` and is sent only if it is missing or has changed. The folder is read-only, so that the server's cleanup does not delete the file; to delete it, use `chmod 755` first.

### How the agent works

- **Helper on the phone** (`agent/`, in Java): a `.jar` started with `app_process`, like the scrcpy server. It uses `UiAutomation`, the same API as `uiautomator`, but stays alive between calls. It exits after 10 minutes without use.
- **Virtual display**: only one, the size of the real screen, created on the first `open` and used again. Without it, commands fail instead of going to the real screen. The keyboard does not appear. If the app was already open on the real screen, `open` moves it to the virtual one.
- **Watch the agent work**: the snapshot shows `display=N`; `veincast --display-id N` should mirror that display (not tested).
- **One at a time**: Android accepts one `UiAutomation` client. While the helper is alive, `uiautomator dump`, Appium and the like fail.
- **Accessibility**: while the helper is alive, apps can see accessibility as turned on. Some banking apps may complain.
- **Access**: the helper serves only the adb user. Other apps on the phone are refused.
- **Refs**: lists reuse their rows, so a ref checks the text before the tap and fails if it has changed. If only the numbers changed and the place is the same (a clock), it is valid.
- **Connection**: the CLI talks directly to the adb server (port 5037), without starting processes or opening ports.

The compiled `.jar` is in `server/`. To build it after a change in `agent/`, with a JDK and the Android SDK: `mise x java@temurin-25 -- agent/build.sh`.

### Performance details

From the capture to the PC it takes 9.3 ms, against 18.1 ms with the default encoder. In motion, the picture is a little coarser (QP 22 against 19); `-b 12M` should make up for it.

The rest of the delay is in the phone. At 120 Hz the estimate is a further cut of 15 to 18 ms, not measured yet: power saving holds the screen at 60 Hz.

The Blood decoder and the GPU one give the same result as FFmpeg, bit for bit. Many virtual displays in a row hang the phone's interface (it happened with 20 in one minute): in tests, use few, with pauses.

```sh
ffmpeg -i video.mp4 -c:v libx264 -bf 0 -x264-params aud=1 a.h264
blood build decode.main --release -o out/decode && out/decode a.h264 a.yuv
```

## Protocol

- Documentation: scrcpy's [`doc/develop.md`](https://github.com/Genymobile/scrcpy/blob/master/doc/develop.md).
- The protocol is internal and changes between versions. The server refuses a client of a different version, so the server version is fixed here. The newest on 2026-12-30 is v5.2, but the text of the documentation describes 4.0: check the code of the version you choose.
- Up to three sockets, opened in this order: video, audio and control.

## License

The Veincast code is [0BSD](LICENSE): use, change, sell and distribute it as you like, with no need to give credit.

What came from third parties keeps its original license, with the credits in [`NOTICE`](NOTICE):

- **scrcpy**: Apache-2.0, in `server/LICENSE`. It covers the server and what the client derives from it. Veincast is an unofficial port.
- **transfuse**: MIT, in `pkg/transfuse/LICENSE`.

## Environment

- Blood 0.0.28, as set in `workspace.blood`.
- The program looks for `adb` in `~/Android/Sdk/platform-tools`. For another path, use `$ADB`.
- SDL3 from the system. Blood warns that Clang 23.1.5 has a vectorization bug at `-O2`; the comparison with FFmpeg showed no problem.
- References: `blood guide` and `blood guide std`.

## Android TV / Google TV (fork)

This compatible fork adds TV remote navigation and TV app discovery. The
client still uses ADB rather than Google Cast. Use an already-authorized ADB
transport, and always specify one serial if multiple devices are attached.
Do not restart ADB or connect a second client to a TV managed by Home
Assistant's Android TV ADB integration.

Start with a watch-only session, if the TV is already awake and idle:

```sh
veincast -s SERIAL --tv --no-control --no-audio --no-clipboard-autosync --max-size 1920
```

For active control, omit `--no-control` only when the owner is ready. With
`--tv`, Enter and keypad Enter select the focused item (DPAD_CENTER), Escape
goes back, and the arrow keys move focus. Modified keys keep their keyboard
meaning, and phone mode is unchanged. Existing Alt/Super shortcuts still work.

The agent detects Android TV by the Leanback or television feature. It
requires explicit `--phone` on TV screen operations, because virtual displays
can move apps away from the user's TV and have not been qualified on TV.
`apps` includes TV-specific Leanback launcher packages as well as ordinary
launcher packages; `open --phone` prefers the TV entry activity, then falls
back to ordinary launcher if necessary.

```sh
export ANDROID_SERIAL=SERIAL
veincast agent apps
veincast agent snapshot --phone
veincast agent key --phone KEYCODE_DPAD_RIGHT -s
veincast agent key --phone KEYCODE_DPAD_CENTER -s
veincast agent key --phone KEYCODE_BACK -s
```

Use D-pad navigation rather than touchscreen taps on TV apps; protected
content may be black, as on scrcpy. On a paired TV, do not use `--tcpip` to
switch or reconfigure debugging. The real-display agent is visible to anyone
watching the TV. See [fork boundary](FORK.md).

### Fork regression check
With the pinned Blood toolchain, JDK and Android SDK 36/build-tools 36.0.0:
```sh
sh tests/check-tv.sh
```

### User-local desktop launcher

The fork includes a Linux desktop launcher that only offers existing authorized
ADB connections. It does not pair or connect devices itself. The optional
Basement TV mode is an exact identity match with a privately configured address;
never substitute a different device when the TV is unavailable.

Build a commit-addressed archive:
```sh
BLOOD=/path/to/blood-0.0.28 tools/package-local.sh
```
Extract the archive under a user-owned directory. Its `bin/veincast` locates
both bundled server files relative to itself. The sibling
`bin/veincast-launch` opens the authorized-device selector (requires Python,
ADB and Zenity). It launches with audio and clipboard sharing disabled; the
CLI's defaults are unchanged. Hyprland is optional for focusing existing
windows.

For a one-click TV shortcut, create a private
`~/.config/veincast/basement.json` containing the previously verified
`{"instance":"adb-EXACT-IDENTITY","ip":"192.0.2.10"}`, replacing both
example values locally. Run `bin/veincast-launch --basement`, or use the
same command in a user desktop entry. The launcher requires the exact
identity/address advertised by ADB mDNS and an existing authorized transport.
Verify resolution without launching or focusing anything:
```sh
bin/veincast-launch --basement --dry-run
```
Run `python tests/test-paired-launch.py` for resolver fixtures.
