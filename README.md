<p align="center">
  <img src="docs/logo_512.png" alt="AA XL7" width="480" />
</p>

AA XL7 brings Android Auto to the Suzuki XL7 (Smart Hybrid gen 1, Indonesia) head unit, whose screen only supports CarbitLink / EasyConnection phone mirroring.

This started as a fork of [AA Bridge](https://github.com/alimorgaan/AA-Bridge) but has grown into a separate product: the connection logic was reworked around the XL7 head unit, and LAN / phone-hotspot is now the primary (and user-facing) wireless path. Behaviour and setup are intentionally different from upstream.

The app runs on your phone. It starts a local Android Auto session and sends it to the head unit, over a USB cable or wirelessly over the same Wi-Fi network / the phone's own hotspot. Touches on the car screen go back to Android Auto.


## Screenshots

<p align="center">
  <img src="docs/screenshots/android-auto-xl7-head-unit.jpg" alt="Android Auto navigation and music on the Suzuki XL7 head unit, with AA XL7 connected over hotspot on the phone" height="480" />
</p>

<p align="center">
  <img src="docs/screenshots/home-ready-to-drive.jpg" alt="Home screen ready to drive over Wi-Fi" height="440" />
  <img src="docs/screenshots/home-connected-hotspot.jpg" alt="Home screen connected — Suzuki XL7, Android Auto is on the car screen" height="440" />
</p>

## Will it work in my car?

- **Tested and supported:** Suzuki XL7 Indonesia (Smart Hybrid gen 1, head unit June 2023–June 2026), over cable and over LAN / hotspot wireless.
- **May work:** other CarbitLink / EasyConnection head units with a similar phone-link menu. Results elsewhere are not guaranteed — this build is tuned for the XL7.
- **Tried it in your car?** Open an [issue](../../issues) with the car model and year, the name of the phone-link app on the car screen, and whether cable or wireless worked.

## What you need

- An Android 10 or newer phone with Android Auto
- A head unit with CarbitLink / EasyConnection (the XL7's phone-link menu)
- A USB data cable, or Wi-Fi turned on for wireless (same network or phone hotspot)

## Download

Download the latest [AA-XL7.apk](https://github.com/aditianurulhuda-beep/AA-XL7/releases/latest/download/AA-XL7.apk). Android asks once to allow installs from your browser or chat app. The app checks this repository for updates by itself.

See the [Releases page](https://github.com/aditianurulhuda-beep/AA-XL7/releases) for the changelog and older builds.

## Setup

The app walks you through a one-time guided flow (about 2 minutes):

1. **Permissions** — allow notifications, location, and microphone. Notifications tell you when Android Auto needs a tap. Location sets night mode. The microphone is for voice commands.
2. **Android Auto server** — open Android Auto developer mode (tap "Version" 10 times in Android Auto settings), then tap ⋮ → **Start head unit server**.
3. **Connect to your car** — plug in the USB cable and choose "AA XL7" + "Always", or connect without a cable (see Wireless below).

After setup, the Home screen shows whether everything is ready and any missing prerequisites.

## Home Screen

The Home screen is the command centre. A **status ring** doubles as the connect/disconnect button:

| Ring state | What it means | Tap action |
|---|---|---|
| **READY / Setup** | Prerequisites not yet met | Shows missing items; tap to run the setup flow |
| **Searching / Connecting** | Looking for the head unit | Stops the search |
| **Connected** | Android Auto is on the car screen | Disconnects the link |
| **Not found** | Couldn't reach the head unit | Retries the search |
| **Wi-Fi off** | Wi-Fi is disabled | Opens Wi-Fi settings |

A **speedometer ring** shows GPS speed (km/h) while connected.

Below the ring are **connectivity tiles** (AA Server, Hotspot, Bluetooth, Wi-Fi) as circular buttons — green when on, red when off, pulsing red/amber when the link needs attention. The tile layout adapts to portrait/landscape orientation.

The connection mode is shown as plain status text (not a button): **Auto** (USB if a cable is plugged in), **USB** (forced), or **Wireless** (forced). You can override the mode in Settings → Connection.

## Every drive

- **Cable:** plug in. Android Auto opens on the car screen by itself. Plugging in while connected wirelessly switches over without restarting Android Auto.
- **Wireless:** tap **Connect without a cable** on the Home screen. It finds the head unit and connects. You can close the app after that.

Music, navigation voice and calls play through the phone's Bluetooth to the car, so keep the phone paired with the car.

**Audio route** (which mic/speaker Android Auto uses): Settings → Connection → **Mic / speaker for Android Auto** — choose *Bluetooth if connected, else phone*, *Always phone mic/speaker*, or *Phone plays music and prompts itself (over its Bluetooth to the car)* (default).

**Microphone gain:** Settings → Connection → **Microphone gain** — slider from 0.1× to 5.0× (default 1.0×) so voice commands and calls come through clearer on the head unit.

## Wireless over LAN / hotspot

The XL7 head unit has no usable Wi-Fi Direct menu, but it answers when the phone and the head unit are on the **same ordinary Wi-Fi network** — a home router, **the phone's own hotspot**, or a MiFi. Use **Connect without a cable** on the Home screen:

1. Connect the phone and the head unit to the same Wi-Fi network (or turn on the phone hotspot).
2. Open the car's CarbitLink / Easy Connection screen and leave it there.
3. Tap **Connect without a cable** in AA XL7.

The app finds the head unit by mDNS (`_EasyConn._tcp.`) or by probing the local subnet for the CarbitLink hello port (port 10930), sends the same hello used by Wi-Fi Direct, and waits for the car to connect back on the mirror ports. When the phone itself is the hotspot, it uses its own `wlan`/`ap` address as the network gateway instead of the cellular one. The head unit's address is discovered every time, so this keeps working when the network changes. A dropped link opens a fresh session and retries rather than stopping on the first Wi-Fi blip. The mode is remembered.

**Auto-start (optional):** in Settings → Connection, enable "Auto-start when head unit detected". When enabled, AA XL7 starts the link automatically once the phone and the head unit are on the same network (Wi-Fi router, or the phone's hotspot after the head unit joins it). No manual tap required.

**Standby:** when auto-start is on and the AA server is running, a standby watcher keeps an eye on the network. If the connection drops (e.g. head unit power cycle) it auto-reconnects on its own — re-running car discovery and the hello handshake — without a manual tap. The status ring shows "reconnecting" while it retries. Standby cooldowns and attempt budgets are per-network so switching networks resets the counter.

If it cannot find your car, send the logs from Developer tools and include the head unit model and the network in use.

## Settings

Settings are grouped into **Language → Appearance → Connection → Video → Tools → About**.

### Language
- **Language / Bahasa:** switch between English and Indonesian. The choice is persisted and applied immediately without restarting the app.

### Appearance
- **Theme:** System default (follows day/night), Light (Savanna Ivory), or Dark (Google Maps Night style).
- **App orientation:** Auto (follow phone), Landscape, or Portrait — applied immediately, no relaunch needed.

### Connection
- **Connection mode:** Auto (USB if cable connected), USB (forced), or Wireless (forced).
- **Auto-start when head unit detected:** starts the link automatically on a known network.
- **Wireless car:** the last connected head unit is remembered by name/address; tap **Forget** to clear it.
- **Mic / speaker for Android Auto:** audio route (see Every drive above).
- **Microphone gain:** 0.1× – 5.0× slider.
- **Car name:** customizable display name for the connected car (max 10 characters, default "Suzuki XL7").

### Video
- **Resolution:** Auto (match head unit) or Custom (exact width × height). Custom inputs are hidden in Auto mode.
- **DPI:** Auto-detect (scales off the video frame size) or Manual (fixed value). Manual DPI is hidden while auto-detect is on.
- **Car screen fill:** Fit (letterbox/pillarbox, nothing cropped) or Fill (covers the whole panel, may clip AA's UI). The XL7 panel is 1920×720 (2.67:1); AA has no resolution matching it, so one of these is unavoidable.
- **Downscale 720p:** send AA a 720p frame instead of 1080p — fewer pixels for the adaptive bitrate to cover, less blocky. Separate from Custom resolution.
- **Auto-crop to car screen shape:** computes the AA video crop automatically from the car's real reported screen size instead of plain letterboxing.
- **Target frame rate:** e.g. 30 fps.
- **Video bitrate (kbps):** e.g. 8000 kbps.
- **Fast video defaults:** one-tap move to 720p @ 30 fps with downscale on.
- **XL7 video defaults:** one-tap move to native 800×480 @ 30 fps with downscale off.

Changing video settings reconnects the running AA session with the new values.

### Tools
- **Check for updates:** checks this repository once per launch and notifies only when something newer exists.
- **Developer tools (debug only):** log export/clear, Car Preview (real Android Auto session on the phone with decoded video + touch), Connection Diagnostics, Connection History.

### About
- App version and build, credits, license (GPL-3.0), source link, AI development assistance.

## Car Profiles

Save and load named snapshots of the per-car video / AA settings: screen shape, resolution, DPI, fill mode, bitrate, and audio route. Loading a profile reconnects the AA session if it is active. Useful when the same phone is used with multiple head units.

## Widgets & Quick Settings Tile

Two 1×1 home screen widgets:

- **AA Server** — shows whether the Android Auto head-unit server is running; tap it to open Android Auto settings, where you start or stop the server.
- **Connect / Disconnect** — circular native-style tile: Connect when idle, Disconnect when connected, Searching… while searching, and disabled while the AA server is off.

A **Quick Settings tile** shows the link state: Inactive, Standby, Searching for car…, Connected via USB / hotspot / Wi-Fi, or Standby failed.

## Developer Tools

Available from Settings → Developer tools (debug build only):

- **Export latest log** / **Clear logs** — share the diagnostic log file or wipe it.
- **Car Preview** — starts (or attaches to) a real Android Auto session on this phone, with decoded video and touch, for testing without the car.
- **Connection diagnostics** — opens the Connection Diagnostics activity (ADB/USB handshake probe, USB sniffer diagnostic, protocol sniffer).
- **Connection history** — a timestamped list of connect attempts with mode and duration; clearable.
- **Connection metrics** — per-transport stats: attempts, first-try %, average seconds to streaming, average taps to connect, plus standby auto-connect count.

Debug-only toggles also live in Settings: **Mock mode** (simulate a head-unit link without real hardware), **On-screen debug overlay** (fps/bitrate/drops), and **Protocol sniffer** (log every CarbitLink / Android Auto control message with hex preview — noisy, exported from Developer tools).

## Troubleshooting

- **"Android Auto needs a tap":** Android Auto's server stops when the phone restarts. Tap the notification, then ⋮ → **Start head unit server**.
- **Stuck on "Starting…":** go to Settings → Apps → Android Auto → Force stop, then start the server again.
- **Can't find your car:** make sure the car screen is on and showing the phone-link page, Wi-Fi is on, and the phone is close by. Try tapping the ring to restart the search.
- **The QDLink app opens instead:** go to Settings → Apps → QDLink → Open by default, clear it, then plug in again and choose AA XL7.
- **Standby not connecting:** make sure the AA server is running, Bluetooth is on, and the phone is on the same network as the car. Check Developer tools → Connection history for recent failures.

## Known limits

- Android Auto's developer mode is not an official feature, so an Android Auto update can break it.
- This build is tuned for the Suzuki XL7; other head units are not guaranteed to work.
- QDLink (Neusoft) cable support is still in the code for other head units, but this build is tuned for the XL7 / CarbitLink path.
- When **Mic / speaker for Android Auto** is set to "Phone plays music and prompts itself", AA's own on-screen media controls are unavailable; use the car screen's media controls instead.

## Building

Needs JDK 17 and the Android SDK (`compileSdk 34`, `minSdk 29`).

```bash
export JAVA_HOME=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home  # macOS Homebrew
export ANDROID_HOME=$HOME/Library/Android/sdk
./gradlew assembleDebug
```

**Rule: debug builds must be unique.** The Gradle config names every APK `AA-XL7-<short-commit-sha>.apk` (e.g. `AA-XL7-0727b2af.apk`) so a freshly built debug APK never overwrites an older one when copied to testers or to `~/Downloads/aa-bridge`. Do not rename it to a static name — testers need to know which commit they are testing, and old builds must not be clobbered.

**Rule: release builds must be signed.** Release signing requires `keystore.properties` in the project root, with four keys: `storeFile` (path to the release `.jks`), `storePassword`, `keyAlias`, `keyPassword`. Both `keystore.properties` and the release `.jks` (`aabridge-xl7-release.jks`) are gitignored and must never be committed — only `app/debug.keystore` is committed (for debug-only, shared signature). If `keystore.properties` is missing, release builds are unsigned. The signed release APK lands at `app/build/outputs/apk/release/app-release.apk` (generic AGP name) and is published to GitHub Releases as `AA-XL7.apk` for a stable download URL. Note: configuration cache is enabled, so the file's presence is captured when the cache is stored — if you add `keystore.properties` after an unsigned build, clear the cache (`./gradlew --configuration-cache-clear assembleRelease`) or the next build stays unsigned.

```bash
# Release build (requires keystore.properties present)
./gradlew assembleRelease
```

### Tests

```bash
# All unit tests (JUnit 4 + Mockito pure JVM; Robolectric + Compose UI debug)
./gradlew test

# Single class
./gradlew test --tests "dev.caraalink.aa.AaProtobufTest"

# Substring filter
./gradlew test --tests "*Protobuf*"
```

Hardware-only paths (AA audio/video, head-unit rendering, Wi-Fi P2P/mDNS, USB accessory, ADB/USB diagnostics) are manual-tested on real devices and head units — not covered by JVM / Robolectric tests.

### Dead-code check

```bash
./gradlew detektMain   # unused private functions, properties, parameters and classes
```

The plain `detekt` task is disabled: the `UnusedPrivate*` rules need type resolution, so only `detektMain` (all variants) or `detektDebug` (debug only) can see them. Pre-existing style debt is recorded in `config/detekt/baseline.xml` (plus the generated `baseline-debug.xml` / `baseline-release.xml`); anything new fails CI. The rules themselves live in `config/detekt/detekt.yml`.


## Credits

- Developed and maintained by **Adit elHuda**.
- Based on [AA Bridge](https://github.com/alimorgaan/AA-Bridge) by alimorgaan, which is based on [CarAALink](https://github.com/JObersi10/CarAALink) by JObersi10. Both are released under GPL-3.0; see [NOTICE](NOTICE.md) for the modification notice.
- Development assistance by **Hy4 Flash**, the AI model used during development.
- The Android Auto head unit certificate comes from aasdk, see [PROVENANCE.md](app/src/main/assets/aa/PROVENANCE.md).

## License

GPL-3.0, see [LICENSE](LICENSE) and [NOTICE](NOTICE.md).

Android Auto is a trademark of Google LLC. AA XL7 is not affiliated with Google, Suzuki, or the makers of CarbitLink / QDLink.
# CI trigger
