# Refactor Plan

Status: implemented on branch `refactor/plan-p0-p3` (P0–P3 + Tests plan,
one commit per slice; pending PR review and on-device validation for
the P2 hardware paths). Baseline: `main` at v1.5.0 (`0e023bd`) plus
PR #11. Scope: `:app` only (single module).

Completion notes / accepted deviations:

- P1.2 optional step 2 (splitting system probes out of `AppSettings`)
  deferred per the plan itself.
- P1.3 prereq unification preserves each entry point's historical
  semantics (`homePrereqsReady`, `qsTilePrereqsReady`,
  `standbyNetworkReady`); whether the QS tile should also require a
  network remains a product decision, unchanged.
- P3 build: `androidComponents.onVariants` migration deferred — the
  pinned AGP 8.5.2 `VariantOutput` API has no `outputFileName`
  (verified against the gradle-api jar), so the byte-identical
  `AA-Bridge-<8-char-sha>.apk` name cannot be kept that way yet;
  noted in `app/build.gradle.kts`. Version catalog considered and
  not adopted (single module; churn > benefit). Detekt
  `ImportOrdering` not enabled (optional in the plan); FQN cleanup
  applied to files touched by this refactor only.
- P3 `ss/` screenshots moved to `docs/screenshots/`;
  `scripts/release.sh` documented as the release-train exception to
  PR-only and gained dirty-tree/main/existing-tag guards.
- Detekt baselines regenerated together at each structural move
  (P0 standalone chore commit, then with P1.5/P2.2/P2.3/P2.4/P3),
  following the repo mechanism for signature-bound debt.
- P2.1: bare OS error strings from AdbTransport's read loop (e.g.
  "Broken pipe") now classify as `IO_FAILURE` and are service-retryable;
  the old substring check required read/write-failed wording there.
  Bounded by existing attempt caps; accepted deviation (also noted in
  `TransportEnd`'s KDoc), found in review.
- P2 slices are unit/Robolectric-verified only; AA audio/video,
  USB/LAN transport behaviour still needs on-device validation
  against a real XL7 head unit before merge.

## Goals

- Cut repeated UI boilerplate (Settings rows, polling loops, cards).
- Remove stringly-typed preference boundaries that already have enums.
- Make the largest files (`HomeScreen`, `AaSessionProbe`, `CarSession`,
  `UsbLinkForegroundService`) changeable one concern at a time.
- Strengthen UI tests so refactors have a safety net.

## Non-goals

- No protocol/behaviour changes. Stored preference strings stay
  byte-identical for installed users.
- No DI framework, no architecture rewrite. Extend existing seams
  (`LinkEnvironment`, pure decision functions in `HomePrereqs`).
- No opportunistic edits to hardware-only paths without on-device
  validation (see "Do not touch").

## Size snapshot (main source)

| Lines | File |
|---|---|
| 1,060 | `service/UsbLinkForegroundService.kt` |
| 1,027 | `ui/HomeScreen.kt` |
| 936 | `ui/SettingsScreen.kt` |
| 844 | `aa/AaSessionProbe.kt` |
| 793 | `link/CarSession.kt` |
| 782 | `link/QdTransport.kt` |
| 492 | `aa/AaServiceDiscovery.kt` |
| 475 | `settings/AppSettings.kt` |

Longest functions: `AaSessionProbe.attemptOnce` (473 lines),
`HomeScreen` composable (403), `AaServiceDiscovery.build` (171),
`MainActivity.onCreate` (137), `SetupScreen` (108), `StatusRing` (109).

---

## P0 — Safe quick wins (one PR)

Mechanical deletions/cleanups with near-zero behaviour risk:

1. Delete dead APIs kept alive only by tests:
   `AppSettings.lanMode()` (AppSettings.kt:75),
   `linkMode`/`setLinkMode` (:340-344, key `"lan_mode"`),
   `PreferenceKeys.WIRELESS_LAN_MODE`, their test fragment in
   `AppSettingsTest`, and write-only `MainActivity.carLaunchPending`
   (assignments only, never read). Runtime truth is
   `LanNetworkModeDetector`.
2. Inline trivial one-line wrappers: `phaseAfterFailedAttempt()`
   (always `FAILED`), `HomeScreen.retryLan` (== `startLan`),
   standby register/unregister pass-throughs.
3. Import cleanup in touched files (duplicate imports in
   `DashParts.kt`/`SettingsScreen.kt`); fix per file, no big-bang.
4. Point `CarProfiles.PROFILE_KEYS` at `PreferenceKeys` constants and
   move literal keys (`"connection_mode_override"`, `"lan_mode"`) into
   `PreferenceKeys`; use the `edit {}` helper everywhere.
5. Key `remember(initial)` on `AdvancedSwitchRow`/`AdvancedNumberRow`
   so rows re-sync if prefs change underneath (interim before P1.2).
6. Build: compute `gitSha()` once; combine CI's three `--no-daemon`
   invocations into one; add test/lint gate to `release.yml` before
   publishing.
7. Regenerate all three detekt baselines together in a standalone
   chore commit (stale entries already reference deleted files).

## P1 — UI structure (low-medium risk)

### P1.1 SettingsScreen: one generic dropdown + switch rows

Six dropdown rows re-implement the same
`ListItem + "▼" + radio list` pattern: `ConnectionModeRow` (351),
`CarOrientationRow` (429), `AudioRouteRow` (499), `UiOrientationRow`
(577), `ResolutionModeRow` (706), `FillModeRow` (828). Evidence:
`Text("▼")` at 365/449/514/593/715/841;
`ListItemDefaults.colors(Transparent)` 17 times;
`AudioRouteOption` (559) and `UiOrientationOption` (626) are the same
composable differing only by type.

Plan:

- Add `EnumSettingRow<T>(titleRes, summaryRes, options, value, onSelect)`
  and migrate all six rows; delete the two `*Option` helpers.
- Make switch/number rows fully hoisted the way `DpiAutoRow` already is
  (parent owns state for resolution/DPI at 778-799 — extend that
  pattern). This also fixes stale row state after
  `CarProfiles.loadProfile` rewrites prefs (called at
  `SettingsScreen.kt:891`).
- Add `rememberPrefState(get, set)` to collapse the 10+
  `remember { mutableStateOf(AppSettings…) }` sites.
- Interim XS: `remember(initial)` keys (P0.5) if the generic row is
  deferred.

Gate: `SettingsVideoVisibilityTest`, `SmokeUITest`, manual Settings
walkthrough (incl. CarProfiles load).

### P1.2 Typed preference boundaries (keep stored values identical)

Only `AaAudioRoute` is typed end-to-end. `ResolutionMode`,
`CarOrientation`, `AaFillMode` have enums, but setters take `String`
and the UI round-trips through `.name.lowercase()` / raw literals
(SettingsScreen:779, 792, 831, 721). `UiOrientation` and
connection-mode override have no enum; the orientation `when` is
duplicated in `MainActivity:316-322` and `SettingsScreen:930-935`.
`CarSession.sessionMode: String` duplicates the `CarLink` enum concept
(persisted values already disagree: `"usb"` in prod vs `"cable"` in
test).

Plan:

- Add `ConnectionMode { AUTO, USB, WIRELESS }` and
  `UiOrientation { AUTO, LANDSCAPE, PORTRAIT }`.
- Change the four `String` setters to take the existing enums and
  serialize inside `AppSettings` (exactly how `aaAudioRoute` maps at
  :261-267). Stored strings stay byte-identical.
- Reuse `CarLink` for `sessionMode`; delete the duplicated
  orientation `when`.
- Optional step 2 (only when touching callers): split system probes
  out of `AppSettings` (hotspot reflection :278-355, radio checks and
  settings intents :364-398/:462-474, RAM heuristic :400-415, locale
  :417-460). Wide mechanical churn — defer.

Gate: `AppSettingsTest`, `CarProfilesTest`, settings UI tests.

### P1.3 HomeScreen: extract hooks, share layout

`HomeScreen` (201-603) does six jobs: server polling (118-136),
connection subscription (138-148), network-callback auto-start
(258-287), hotspot receiver (289-311), 5s connectivity poll
(318-326), prereq RESUMED flow (344-397), mock-mode machine, ring-tap
logic, plus duplicated portrait/landscape blocks (524-541 vs
576-600; `ModeTilesUi` built twice at 525/577; hint text twice at
533/584). Gateway IP formatting is duplicated verbatim at 272 and
410. There is also a state write during composition
(`hotspotHint = false`, :400-402) and direct singleton calls bypassing
the `LinkEnvironment` seam (which only covers 2 of ~6 dependencies).

Plan:

- `rememberPolling(intervalMs, lifecycle)` replacing the four UI
  polling loops (server, connectivity, search ticker, SetupScreen);
  deduplicate `SERVER_POLL_MS` (HomeScreen:91, CarSession:735).
- `rememberConnectivityState()`, `rememberAutoStartOnNetwork()`,
  `rememberPrereqFlow()` hooks, keeping decisions in the pure
  `HomePrereqs` functions (:61-86).
- One shared `HomeControls(...)` for both orientations.
- `WifiGateway.format(Int)` helper (also dedupes with
  `LanLink.fromInt`).
- `StateRing` as a `(mode, iconRes, labelRes)` table + single call;
  delete the three empty `HomeActions` branches.
- Prereq unification: "ready" is currently defined three ways
  (Home :227-231, QS tile `QsLinkTileService:70-73`, standby watcher
  `UsbLinkForegroundService:1041-1055`). Extend the pure prereq model
  with named variants preserving semantics; one product decision
  needed (should the QS tile also require network?).

Gate: onboarding/prereq Robolectric flow tests; manual landscape +
portrait check (DisposableEffect keys and the fresh-read race comment
at :347-362 are load-bearing).

Cheap first step: extract gateway formatting and the stringly
`connectionMode` resolver (:220-224).

### P1.4 MainActivity: WhatsNew dialog + back navigation

The `setContent` block (97-199) writes state during composition
(:109-112), calls `ChangelogRepository.current()` twice, duplicates
`setChangelogLastSeenVersion` in both buttons, and encodes back
behaviour as `screen` + `fromSettings` with CHANGELOG always going
HOME. The block is also written entirely in fully-qualified names.

Plan: extract `WhatsNewDialog(note, onSeen, onViewAll)` with normal
imports, and a pure `backDestination(fromSettings, screen)` with
characterization tests (cover About/Changelog back too — currently
untested) before any navigation-stack redesign.

### P1.5 AaServiceDiscovery: pure config resolution

`configFromSettings` (167-255) reads ~10 prefs, the `CarScreenInfo`
static, and `displayMetrics`; tests only cover `autoMargin`/`build`.
Extract a pure `resolveConfig(snapshot, carSize, phoneMetrics, preview)`
with a thin settings-reading wrapper — the companion-pure-function
pattern already used by `CarSession`/`UsbLinkForegroundService`.
`build()` (298-468) can then split per-service builders.

---

## P2 — Protocol/session structure (device validation required)

One concern per PR, each validated on a real head unit.

### P2.1 Typed transport-end reasons (do before other protocol work)

Reconnect decisions currently match English substrings in free-form
reason strings: `CarSession.isCarPowerCycleDrop` (:744-748),
`"stopped by user"` (:761-763 matching the literal at :202),
`UsbLinkForegroundService.isTransportIoFailure` (:785-787) matching
`"read failed"`/`"write failed"` produced in `AdbTransport:141,268`
and `SocketTransport:134,157` (AdbTransport:137-140 documents the
dependency). Renaming a log string silently changes reconnect
behaviour.

Plan: add `TransportEnd` (USER_STOP / IO_FAILURE / CAR_CLOSED /
WATCHDOG…) carried alongside `reason: String` through
`CarTransport.stop`/`onClosed`/`onEnded`; classifiers switch on the
enum, strings remain for logs first.

### P2.2 AaSessionProbe dispatchers

`attemptOnce()` spans 333-805. Channel dispatch (466-714: open,
media setup/start/data, codec config, audio sink, video focus, mic,
input binding, sensor) and control dispatch (716-786: discovery,
ping, shutdown, audio/nav focus) become
`handleChannelMessage`/`handleControlMessage` with one private
function per branch. `Writer().int(1, 0).build()` repeats at
504/691/707 → `statusOk()` helper. Local `sendNightIfChanged`
(439-453) becomes a small `NightModeSender` class following the
existing `AaAvAckManager`/`AaTouchSender` pattern. Reuse the
`FakeAaChannelSender` seam for tests.

### P2.3 CarSession collaborators

Split by responsibility: transport lifecycle/reconnect (78-221) stays;
extract `AaSessionController` (open/poll/watchdog, owns `openingAa`,
`watchdogRestartStreak`, `autoLaunchedAa`) and `MirrorFramePump`
(queue/starvation/`onEncodedFrame` 669-722). Hoist scattered fields
(declared mid-class at :256, :270, :316-317, :362, :567, :629) to the
top; consolidate three main-looper `Handler` fields (:316, :362,
:629) plus two inline allocations (:166, :216) into one.

### P2.4 UsbLinkForegroundService collaborators

Largest file, mixes cable lifecycle, wireless, notification/
wakelock/standby; holds duplicate constants (`STANDBY_COOLDOWN_MS` at
:999 and :1058). Wireless duplication to collapse first:
`LanLink(...).also { scan() }` built at 457/588/625/700 and rescan
fallbacks at 590/627/703 → one `restartScan()`; `CarSession`
construction duplicated between cable (293-307) and wireless
(467-472).

Plan: (1) move `StandbyWatcher` to its own file + extract the
notification builder (pure-ish, testable); (2) extract a
`WirelessSessionController` (discovery/hello/timeout/reconnect)
owned by the service, which keeps foreground/wakelock/lifecycle.

---

## P3 — Small cleanups (bundle opportunistically)

- **Error handling**: 117 `runCatching` sites; `logSwallowedFailure`
  used only 7 times. Add `closeQuietly()` for `AutoCloseable?`
  (dozens of close/unregister sites) and standardize HomeScreen's
  three mixed styles (try/catch, `getOrDefault`, `onFailure{Log.w}`).
- **Colours/constants**: `Dash.Tile` and `Dash.GlowTeal` are the same
  hex; alert red `0xFFEF4444` lives as `RING_RED` and inline again.
  Add `Dash.Alert`; move one-off hexes (0xFF9A9388, 0xFF34444A,
  0xFF56656B, 0xFF1A0F02) into `Dash`.
- **Cross-screen chrome**: move `SubScreen`/`SectionHeader`/
  `DashGroup` out of SettingsScreen into `DashParts` (consumed by
  About/Help/Changelog); give SetupScreen a no-back-button variant
  instead of re-implementing the scaffold; unify the three
  "grouped card" implementations (DashGroup/HelpCard/StepCard);
  dedupe the wordmark (`BrandBar` vs `DashTopBar`); remove unused
  `LazyColumn` imports in ChangelogScreen.
- **Fully-qualified names**: ~270 inline FQN occurrences in main
  sources (worst: CarSession 44, MainActivity 37, HomeScreen 31).
  Fix per file when touched; optionally enable detekt formatting
  `ImportOrdering` with a one-time baseline regen. Note baseline IDs
  embed FQ signatures, so regen must accompany the cleanup.
- **Interface/IP helpers**: wlan/ap IPv4 enumeration triplicated
  (`LanNetworkModeDetector`, `LanLink.localAddress`,
  `AppSettings.detectHotspotViaInterfaces` — the third omits the
  link-local filter) plus a fourth allowlist in
  `SocketTransport.accepts`. Extract pure helpers over a
  `(name, addresses)` snapshot, preserving per-caller filters first.
- **Build**: migrate `applicationVariants`/`ApkVariantOutputImpl` to
  `androidComponents.onVariants` keeping the
  `AA-Bridge-<8-char-sha>.apk` name byte-identical; consider a
  version catalog (do not bundle a Kotlin/AGP/compileSdk upgrade).
- **Repo hygiene**: tracked WhatsApp screenshots under `ss/` (move
  to `docs/screenshots/` or untrack + ignore — owner decision);
  `scripts/release.sh` pushes main+tag directly, contradicting the
  PR-only rule — document as release-train exception or fix the
  script and add dirty-tree/existing-tag guards; fix stale doc
  references (`SettingsActivity`, `root_preferences.xml`,
  `MainActivity.readLanguage()`).

## Tests plan

- Shared setup: `FlowTestSeed`/`FakeLinkEnvironment` are used by only
  2 of 6 UI test classes and duplicate init/teardown boilerplate →
  base class or JUnit rule; one `setThemedContent {}` helper and a
  shared fake `Activity` (SmokeUITest repeats the full block 6 times
  and bypasses the seed, relying on port 5277 being busy/free).
- Seed the fake link environment in `SmokeUITest` and
  `HomeModeTilesTest` so Robolectric tests stop probing the real
  port-5277 server; assert via `UiTags`/resources instead of
  hardcoded English strings (repo convention, UiTags.kt:3-6).
- Strengthen weak assertions: SmokeUITest (titles only),
  `LanguageSwitchTest` (two tests are subsets of the third),
  `ChangelogRepositoryTest` (non-null version is tautological),
  `QdTransport.watchdog` test (assert the distinct branch messages,
  not just null/not-null), `HomeModeTilesTest` click (assert an
  effect, not just no-crash).
- Add coverage *through* the P2 extractions (CarSession frame pump,
  service instance logic) rather than around the god classes.

---

## Sequencing

1. **P0 quick wins** (single PR).
2. **P1 structural UI/prefs** (one slice per PR): EnumSettingRow →
   typed prefs → HomeScreen hooks → WhatsNew/back →
   `StandbyWatcher` file split → interface helpers.
3. **P2 protocol** (device-validated, one concern per PR):
   `TransportEnd` → AaSessionProbe dispatchers → CarSession
   collaborators → wireless controller.

Every slice closes with: `./gradlew test detektMain assembleDebug`
(plus manual head-unit validation for P2 and the settings/home
changes in P1).

## Do not touch

- Certificates in `app/src/main/assets/aa/` (provenance-locked),
  committed `app/debug.keystore` (shared debug signature), debug APK
  naming `AA-Bridge-<8-char-sha>.apk`, release signing via gitignored
  `keystore.properties`/`*.jks`.
- Detekt-baselined protocol loops (`AaSessionProbe.attemptOnce`,
  `AaTlsChannel.unwrap`, `AaTlsHandshake.handshake`,
  `AdbTransport.readLoop/handlePacket`, QdTransport readers): their
  locking/ordering comments are load-bearing; extract per-channel
  only, with device tests — never wholesale "cleanup".
- Hardware-only paths (AA audio/video, `video/*`, `WirelessLink`,
  `UsbAccessoryConnection`, diagnostics probes, debug-only
  `AaTlsReceiver`/`AaVersionProbe` entry points) — no JVM safety net.
- The QDLink path (`QdTransport` 782 lines holds `QdFrames`, `QdBin`,
  `QdReader`, `QdTransport`): a mechanical file split is safe but low
  priority; QDLink is not the XL7 focus.
- Global singleton holders (`ConnectionStateHolder`, `AaReconnectBus`,
  `SocketTransport` counters, `CarScreenInfo`): deliberate
  single-session architecture — extend `LinkEnvironment`-style seams
  incrementally, no DI-framework migration.
- Crash-avoidance wrappers (blank-screen fallback in `MainActivity`,
  startup `runCatching` in `CarAALinkApplication`): intentional
  OEM-skin defenses, not swallowed-error sloppiness.
- Legacy View diagnostic activities (`DeveloperToolsActivity`,
  `ConnectionDiagnosticsActivity`): migrate to Compose only if
  already touching them.
- Persisted preference string values: any enum-ification must keep
  them byte-identical for installed users.
