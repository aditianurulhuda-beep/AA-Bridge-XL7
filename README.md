<p align="center">
  <img src="docs/logo_512.png" alt="AA-Bridge XL7" width="480" />
</p>

AA-Bridge XL7 brings Android Auto to the Suzuki XL7 (Smart Hybrid gen 1, Indonesia) head unit, whose screen only supports CarbitLink / EasyConnection phone mirroring.

This started as a fork of [AA Bridge](https://github.com/alimorgaan/AA-Bridge) but has grown into a separate product: the connection logic was reworked around the XL7 head unit, and LAN / phone-hotspot is now the primary (and user-facing) wireless path. Behaviour and setup are intentionally different from upstream.

The app runs on your phone. It starts a local Android Auto session and sends it to the head unit, over a USB cable or wirelessly over the same Wi-Fi network / the phone's own hotspot. Touches on the car screen go back to Android Auto.


## Screenshots

<p align="center">
  <img src="docs/screenshots/android-auto-xl7-head-unit.jpg" alt="Android Auto navigation and music on the Suzuki XL7 head unit, with AA-Bridge XL7 connected over hotspot on the phone" height="480" />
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

Download the latest [AA-Bridge-XL7.apk](https://github.com/aditianurulhuda-beep/AA-Bridge-XL7/releases/latest/download/AA-Bridge-XL7.apk). Android asks once to allow installs from your browser or chat app. The app checks this repository for updates by itself.

See the [Releases page](https://github.com/aditianurulhuda-beep/AA-Bridge-XL7/releases) for the changelog and older builds.

## Setup

The app walks you through this the first time:

1. Allow notifications, location and the microphone.
2. Turn on Android Auto developer mode: open Android Auto settings and tap Version 10 times.
3. Start Android Auto's server: tap ⋮, then Start head unit server.
4. Connect to the head unit:
   - **Cable:** plug the phone into the car's USB port, then choose AA-Bridge XL7 and Always.
   - **Wireless (LAN / hotspot):** connect the phone and the head unit to the same Wi-Fi network, or turn on the phone's hotspot, then tap **Connect over same Wi-Fi network**. Keep the car screen on its phone-link page.

## Every drive

- **Cable:** plug in. Android Auto opens on the car screen by itself.
- **Wireless:** tap **Connect over same Wi-Fi network** on the Home screen. It finds the head unit and connects. You can close the app after that.

Plugging in the cable while connected wirelessly switches over without restarting Android Auto. Music, navigation voice and calls play through the phone's Bluetooth to the car, so keep the phone paired with the car.

Steering-wheel next/previous are Bluetooth AVRCP keys, not part of CarbitLink. If Android Auto takes over the phone's media session after projecting, those keys stop reaching your music app. Settings → Android Auto → **Keep phone music in control** makes AA-Bridge XL7 stop advertising its media playback/browser channels so the music app keeps media control. AA's own on-screen media controls are unavailable when this is on.

## Wireless over LAN / hotspot

The XL7 head unit has no usable Wi-Fi Direct menu, but it answers when the phone and the head unit are on the **same ordinary Wi-Fi network** — a home router, **the phone's own hotspot**, or a MiFi. Use **Connect over same Wi-Fi network** on the Home screen:

1. Connect the phone and the head unit to the same Wi-Fi network (or turn on the phone hotspot).
2. Open the car's CarbitLink / Easy Connection screen and leave it there.
3. Tap **Connect without a cable** in AA-Bridge XL7.

The app finds the head unit by mDNS (`_EasyConn._tcp.`) or by probing the local subnet for the CarbitLink hello port, sends the same hello used by Wi-Fi Direct, and waits for the car to connect back on the mirror ports. When the phone itself is the hotspot, it uses its own `wlan`/`ap` address as the network gateway instead of the cellular one. The head unit's address is discovered every time, so this keeps working when the network changes. A dropped link opens a fresh session and retries rather than stopping on the first Wi-Fi blip. The mode is remembered.

**Auto-start (optional):** in Settings → Connection, enable "Auto-start when head unit detected". When enabled, AA-Bridge XL7 starts the link automatically once the phone and the head unit are on the same network (Wi-Fi router, or the phone's hotspot after the head unit joins it). No manual tap required.

If it cannot find your car, send the logs from Developer tools and include the head unit model and the network in use.

## If something goes wrong

- **"Android Auto needs a tap":** Android Auto's server stops when the phone restarts. Tap the notification, then ⋮ and Start head unit server.
- **Stuck on "Starting…":** go to Settings → Apps → Android Auto → Force stop, then start the server again.
- **Can't find your car:** make sure the car screen is on and showing the phone-link page, Wi-Fi is on, and the phone is close by.
- **The QDLink app opens instead:** go to Settings → Apps → QDLink → Open by default, clear it, then plug in again and choose AA-Bridge XL7.

## Known limits

- Android Auto's developer mode is not an official feature, so an Android Auto update can break it.
- This build is tuned for the Suzuki XL7; other head units are not guaranteed to work.
- QDLink (Neusoft) cable support is still in the code for other head units, but this build is tuned for the XL7 / CarbitLink path.

## Building

Needs JDK 17 and the Android SDK.

```bash
export JAVA_HOME=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home  # macOS Homebrew
export ANDROID_HOME=$HOME/Library/Android/sdk
./gradlew assembleDebug
```

**Rule: debug builds must be unique.** The Gradle config names every APK `AA-Bridge-<short-commit-sha>.apk` (e.g. `AA-Bridge-0727b2af.apk`) so a freshly built debug APK never overwrites an older one when copied to testers or to `~/Downloads/aa-bridge`. Do not rename it to a static name — testers need to know which commit they are testing, and old builds must not be clobbered.

**Rule: release builds must be signed.** Release signing requires `keystore.properties` in the project root, with four keys: `storeFile` (path to the release `.jks`), `storePassword`, `keyAlias`, `keyPassword`. Both `keystore.properties` and the release `.jks` (`aabridge-xl7-release.jks`) are gitignored and must never be committed — only `app/debug.keystore` is committed (for debug-only, shared signature). If `keystore.properties` is missing, release builds are unsigned. The signed release APK lands at `app/build/outputs/apk/release/app-release.apk` (generic AGP name) and is published to GitHub Releases as `AA-Bridge-XL7.apk` for a stable download URL. Note: configuration cache is enabled, so the file's presence is captured when the cache is stored — if you add `keystore.properties` after an unsigned build, clear the cache (`./gradlew --configuration-cache-clear assembleRelease`) or the next build stays unsigned.

```bash
# Release build (requires keystore.properties present)
./gradlew assembleRelease
```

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

Android Auto is a trademark of Google LLC. AA-Bridge XL7 is not affiliated with Google, Suzuki, or the makers of CarbitLink / QDLink.
# CI trigger
