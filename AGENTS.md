# AA-Bridge XL7 — agent instructions

Android app (Kotlin + Jetpack Compose) that runs an Android Auto session on the phone and sends it to a Suzuki XL7 head unit over USB or Wi-Fi / phone-hotspot. Fork of [AA Bridge](https://github.com/alimorgaan/AA-Bridge), retuned for the XL7 / CarbitLink path.

## Prerequisites

- **JDK 17** (`compileOptions`/`kotlinOptions` target 17 in `app/build.gradle.kts`)
- **Android SDK**: `compileSdk 34`, `minSdk 29`. Set `ANDROID_HOME` (e.g. `$HOME/Library/Android/sdk`) or create `local.properties` with `sdk.dir=...` (gitignored).
- Use the Gradle wrapper: `./gradlew` (no global Gradle assumed).

## Developer commands

Build (debug), from repo root:

```bash
export JAVA_HOME=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home  # adjust to your JDK 17
export ANDROID_HOME=$HOME/Library/Android/sdk
./gradlew assembleDebug
```

- Debug APK: `app/build/outputs/apk/debug/AA-Bridge-<8-char-sha>.apk` — named per commit so builds never overwrite each other. **Do not rename to a static name.**
- Debug builds are signed with the committed `app/debug.keystore` (shared signature, intentionally committed). Do not delete or regenerate it — swapping APKs signed with different debug keys fails with `INSTALL_FAILED_UPDATE_INCOMPATIBLE`.

Release:

```bash
./gradlew assembleRelease
```

- Output: `app/build/outputs/apk/release/app-release.apk` (kept as `app-release.apk`, no commit-sha pattern).
- Requires gitignored `keystore.properties` in the project root (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`) plus the gitignored `aabridge-xl7-release.jks`. Never commit either. Missing `keystore.properties` → unsigned release APK.
- `keystore.properties` already exists locally (do not commit changes to it).

Tests (JUnit 4 + Mockito, pure JVM — no device/emulator needed):

```bash
./gradlew test
# one class
./gradlew test --tests "dev.caraalink.aa.AaProtobufTest"
# one method or substring filter
./gradlew test --tests "*Protobuf*"
```

Dead code (unused private members/parameters/classes) — type resolution is required, so the plain `detekt` task is disabled on purpose:

```bash
./gradlew detektMain
```

Config: `config/detekt/detekt.yml`; pre-existing debt is baselined in `config/detekt/baseline*.xml`.

Test sources live under `app/src/test/kotlin/dev/caraalink/`.

## Module layout & entrypoints

- `:app` — the phone app. `namespace = dev.aditixl7`, `applicationId = com.aditianurulhuda.aaxl7`.
  - Entrypoint: `MainActivity` (`singleTask`, exported; also handles `USB_ACCESSORY_ATTACHED` via `accessory_filter.xml`). Hosts Compose screens under `dev.caraalink.ui` (`Screen` enum: SETUP, HOME, SETTINGS, HELP, ABOUT).
  - `CarAALinkApplication` — application class.
  - Connection: `dev.caraalink.usb.UsbAccessoryConnection` (USB accessory), `dev.caraalink.link.*` (transports incl. `QdTransport`, `AdbTransport`, `CarSession`), `dev.caraalink.wireless.*` (LAN/hotspot via `LanLink`, mDNS `_EasyConn._tcp.`).
  - Android Auto session: `dev.caraalink.aa.*` (TLS channel, framing, protobuf, audio/video). Head-unit certificate assets in `app/src/main/assets/aa/` (from aasdk, see `PROVENANCE.md`) — do not modify.
  - Diagnostics: `dev.caraalink.diagnostics.*`.
- `:protocol` — Android library, `namespace = dev.caraalink.protocol`, `CarbitLinkProtocol.kt`. Consumed by `:app` via `implementation(project(":protocol"))`.

CI workflows exist under `.github/workflows/` (`android-ci.yml` for build/test/lint on push & PR; `release.yml` for signed release APKs on tags/releases). No `opencode.json`, no lint/formatter/typecheck configuration beyond AGP defaults.

## Git workflow (local preference)
- Do NOT push after every commit. Accumulate multiple commits locally and push them as a batch when explicitly asked.
- Never force-push to `main`; confirm with the owner before any destructive git operation.

## Session isolation: one worktree per task (mandatory)

Two agent sessions must never share one working tree. Before the first file edit,
create a worktree for the task and work from there:

- Use `worktree_create` (or `git worktree add ../AA-Bridge-<task> -b <type>/<task>`), then
  `session.move` into it. Every command and edit runs from that directory.
- One task = one worktree = one branch. Git refuses to check out the same branch twice,
  and that is intentional: do not work around it.
- Keep the primary checkout on `main` with no uncommitted agent work. If it already
  holds someone else's WIP, leave those files untouched and build around them.
- Copy the gitignored local config into the new worktree: `local.properties`,
  `keystore.properties`, `aabridge-xl7-release.jks`. `AGENTS.md` is tracked, so the
  instructions come along with the checkout; `app/debug.keystore` is committed too,
  so debug builds work without copying anything.
- Never use `git stash` to hand work between sessions: the stash lives in `refs/stash`
  and is shared by every worktree. WIP belongs in a commit on the task branch.
- Read-only investigation may stay in the primary checkout; anything that writes files
  needs its own worktree.
- Verify inside the worktree (`./gradlew test`, `detektMain`, `assembleDebug`) before
  merging, then remove it (`git worktree remove <dir>`) and delete the merged branch.
- Shared hardware is not isolated by worktrees: debug builds all use
  `com.aditianurulhuda.aaxl7.debug` and port 5277 has a single owner per device.
  Coordinate device/emulator tests — one phone or emulator per session.

## Constraints / gotchas

- Debug APK uniqueness rule: APKs are named after the short commit SHA. Testers identify builds by that name — never rename a debug APK to something static.
- Release signing artifacts (`keystore.properties`, `*.jks`) are gitignored and must stay out of commits.
- `gitSha()` runs `git rev-parse` at build time and falls back to `"unknown"` outside a git checkout.
- Manifest declares `android:allowBackup="false"` and queries `com.google.android.projection.gearhead` (Android Auto package visibility for the one-click head-unit-server start).
- Upstream behaviour differs: this build is tuned for the XL7 / CarbitLink LAN path; QDLink cable code exists but is not the focus. See `README.md` for product details.

## Repo conventions worth preserving

- **Changelog language is English only.** Every `notes` entry in `app/src/main/assets/changelog.json` must be written in English — never Indonesian, and never mixed-language — even when the change was discussed or implemented with Indonesian wording. The notes are shown verbatim on the app's Changelog / What's New screen, so keep them English-only whenever adding or editing entries.
- Commit message style: none enforced (no commit lint config).
- No pre-commit config found.
