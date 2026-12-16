# AA-Bridge XL7 — Optimization Analysis

*Generated from codebase review on 2026-12-16; status table refreshed again the same day after PRs #26–#33 and verified against the tree at `main` 5077a0a (including corrections where the original draft misstated code that already existed, §1.1/§5.2). §3 additionally updated for the AGP 8.7.3 / Kotlin 2.0.21 / Gradle 8.10.2 tooling upgrade. The HomeScreen extraction has since merged (PR #38, `main` d1d9f25) and is verified in the tree (423 lines). Two further items — the `LanLink` probe pool reduction (§1.3) and pausing `WirelessLink` scanning while backgrounded (§2.2) — were evaluated and rejected by the owner on 2026-12-16; they are recorded as deliberately not done below so they are not re-proposed. The remaining open items were likewise re-triaged the same day: only the `StateFlow` migration (§4.3), the retained testing items (§4.2), and the threat-model doc (§6) stay open as planned work; everything else is marked rejected/deferred in place.*

---

## Executive Summary

The codebase is well-structured for a forked project with clear separation of concerns (USB/Wi-Fi transport, Android Auto session, video pipeline, UI). However, several optimization opportunities exist across **performance**, **maintainability**, **battery life**, **build speed**, and **developer experience**.

---

## Status — updated 2026-12-16

| Item | Status | Where |
|------|--------|-------|
| `AaVideoDecoder` callback-based input (P0) | **Done** — `#27`, `MediaCodec.Callback.onInputBufferAvailable`, no polling left | `aa/AaVideoDecoder.kt` |
| Split CI into parallel jobs (P1) | **Done** — `#26`; plus a `build` fan-in gate job | `.github/workflows/android-ci.yml` |
| `KEY_REPEAT_PREVIOUS_FRAME_AFTER` 100 ms → 500 ms | **Done** — `#28`, named constant `REPEAT_PREVIOUS_FRAME_AFTER_US` | `video/CarVideoEncoder.kt` |
| `WirelessLink` rescan exponential backoff | **Done** — `#28`, 8 s → 16 s → 32 s, reset on peer | `wireless/WirelessLink.kt` |
| `LanLink` subnet probe 8 → 4 threads | **Rejected (owner, 2026-12-16)** — deliberately not done: halving the pool roughly doubles worst-case probe time (254 / 4 × 400 ms ≈ 25.4 s vs the 20 s latch cap), so tail-of-subnet hosts would go unprobed on the mDNS-failure fallback path, for a negligible battery saving. Pool stays at 8 | `wireless/LanLink.kt:135` |
| Pause `WirelessLink` scanning while backgrounded (§2.2) | **Rejected (owner, 2026-12-16)** — deliberately not done: discovery is owned by the foreground service, and "tap Connect, lock the phone, car connects itself" is the core flow; pausing on background would stall it until the app is reopened, for a small battery saving (rescan already backs off to 32 s) | `wireless/WirelessLink.kt:79-86` |
| Share single `NsdManager` discovery (§1.3) | **Rejected (telaah, 2026-12-16)** — `lanMode` is exclusive per attempt (`restartLanScan` XOR `restartWirelessScan`), so the two discoveries never run concurrently and sharing saves nothing | `service/WirelessSessionController.kt` |
| Dynamic `KEY_I_FRAME_INTERVAL` (§1.1) | **Rejected (telaah, 2026-12-16)** — fixed 3 s retained: no measurable user benefit (static frames already handled by the 500 ms repeat), scene-change detection adds frame analysis, and live `setParameters` support varies by OEM codec | `video/CarVideoEncoder.kt:56` |
| Callback chain → coroutines `Channel`/`Flow` (§4.3) | **Rejected (telaah, 2026-12-16)** — the `AaSessionController → AaSessionProbe → AaTlsChannel → AaFraming` chain is the session critical path; refactor risk with hardware-only validation and no user benefit | `link/AaSessionController.kt` |
| Gradle `parallel` + `caching` + configuration cache | **Done** — `#32`, all enabled; tooling upgraded (AGP 8.7.3 / Kotlin 2.0.21 + built-in Compose plugin / Gradle 8.10.2); remote HTTP build cache wired in settings (activates via `BUILD_CACHE_URL`, dormant until a cache server is configured); CI gains a separate `~/.android/build-cache` cache and an offline-resolution job | `gradle.properties:4-6`, `settings.gradle.kts`, `.github/workflows/android-ci.yml` |
| Cache Robolectric `android-all` in CI | **Done** — `#31`, `~/.m2/repository/org/robolectric` cached in the Unit Tests job | `.github/workflows/android-ci.yml:72-80` |
| Extract `HomeScreen` (~1358 lines) | **Done** — split into `HomePolling.kt`, `HomeAutoStart.kt`, `PrereqFlowState.kt`, `HomeRing.kt`, `HomeModeTiles.kt`, `HomeActions.kt`, `HomeConnection.kt`; `HomeScreen.kt` now holds only the `HomeScreen` composable (423 lines) | `ui/HomeScreen.kt` (+ the seven files above) |
| Background mDNS cache for wireless | **Done, different approach** — `#33`: `CarAddressCache` (address scoped to its network) + `NetworkWatcher` re-resolves on address change only while a LAN session streams; no continuous background discovery (battery) | `wireless/CarAddressCache.kt`, `wireless/NetworkWatcher.kt` |
| Dynamic bitrate adaptation | **Done (already in code; doc previously misstated it as fixed)** — push-mode lag lowers bitrate ×0.7 and restores it | `link/MirrorFramePump.kt:208-213`, `video/CarVideoEncoder.kt:34` |
| `StateFlow` migration (`ConnectionStateHolder`) | **Done** — `#41`, `MutableStateFlow` + `update{}`/`snapshot` API, four consumers migrated (`UsbLinkForegroundService`, `ConnectionDiagnosticsActivity`, `AutoClose`, `HomePolling` via `LinkEnvironment.connectionState`) | `connection/ConnectionState.kt` |
| FGS microphone type only during an active AA session (§2.1) | **Done** — declared when the AA session comes up, dropped when it ends; standby, wireless search and the USB diagnostics never declare it | `service/UsbLinkForegroundService.kt`, `aa/AaSessionProbe.kt` |
| Home polling: server backoff + event-driven connectivity (§2.2) | **Done** — server poll backs off 2 s → 10 s after 30 s waiting; hotspot/Bluetooth/Wi-Fi/mode refresh from `NetworkCallback` + AP/Bluetooth state broadcasts, no polling | `ui/HomePolling.kt` |
| `DiagnosticLogger` ring buffer (§2.3) | **Done** — last 500 written lines kept in memory (`recentLines()`), cleared with the log; no UI consumer yet | `diagnostics/DiagnosticLogger.kt` |

Sections below keep their original analysis; treat "Current" values marked ✅ as already changed.

---

## 1. Performance & Latency Optimizations

### 1.1 Video Pipeline — Critical Path

| Area | Current | Optimization | Impact |
|------|---------|--------------|--------|
| **Encoder** | `CarVideoEncoder` uses `MediaCodec` async callback with `KEY_REPEAT_PREVIOUS_FRAME_AFTER=500ms` (was 100ms); `KEY_I_FRAME_INTERVAL` is fixed at 3 s; `KEY_LOW_LATENCY=1` is set | Dynamic `KEY_I_FRAME_INTERVAL` (3s → 1-2s on scene change) **rejected (telaah, 2026-12-16)** — no measurable benefit over the fixed 3 s + 500 ms repeat, and live parameter changes are OEM-dependent. Do **not** re-add `KEY_PRIORITY`/`KEY_OPERATING_RATE`: 1.2.0 shipped them, two users' encoders then never produced a frame and the car hung on initializing (`CarVideoEncoder.kt:67-68`) | Lower latency, fewer stalls |
| **Decoder** | `AaVideoDecoder` already uses `MediaCodec.Callback.onInputBufferAvailable` (no polling) | — | Done in `#27` |
| **Frame Pump** | Both modes already exist: pull (car requests frames, `wantFps == 0`) and push (car streams, backlog/bitrate handling) | — | Done (already in code; doc previously described pull-only) |
| **Surface Swaps** | `CarDisplay.attach()` reuses the VirtualDisplay (`resize()` + new surface) when one exists; `CarSession.onCaptureConfig` skips the encoder rebuild entirely when the `CaptureConfig` (a `data class`) and bitrate are unchanged | — | Done (already in code) |

**Quick wins:**
- `CarVideoEncoder.kt` — ✅ done (`#28`): `KEY_REPEAT_PREVIOUS_FRAME_AFTER` is now 500 ms for static UI (maps)
- `AaVideoDecoder.kt` — ✅ done (`#27`): input is callback-based, no poll timeout left
- `CarSession.kt` (`onCaptureConfig`) — ✅ verified done: skips encoder rebuild when config unchanged; `CaptureConfig` is a `data class` (`link/MirrorChannels.kt:9`), so equality is structural

### 1.2 Android Auto Session (TLS/Protobuf)

| Area | Current | Optimization | Impact |
|------|---------|--------------|--------|
| **TLS Wrap/Unwrap** | `AaTlsChannel.wrap()`/`unwrap()` synchronized on channel instance; single `SSLEngine` | **Keep the lock.** `SSLEngine` is not thread-safe for concurrent `wrap`/`unwrap`; parallelising needs one engine per direction (new handshake) — not worth it | Correctness |
| **Frame Logging** | `AaTlsChannel.receiveMessage()` already guards video, media-audio and microphone channels (`aa/AaTlsChannel.kt:132-134`); remaining channels still log per frame via `DiagnosticLogger`'s single-thread executor (flush on queue empty) | Extend the guard to sensor/input channels if they ever become high-volume; no batching change needed | Prevents frame drops under load |
| **Protobuf Parsing** | `AaProtobuf` hand-rolled parser; `AaServiceDiscovery.build()` writes protobuf manually | **Deferred (telaah, 2026-12-16)** — `Wire`/`Protobuf Java Lite` migration not worth it near-term: parser is small (108 lines), discovery build is a once-per-session cold path covered by `Aa*Test`, and migration means reverse-engineering the aasdk schema with real head-unit wire-compat risk. Revisit only if wire bugs recur | — |
| **Audio over CarbitLink wire** | CarbitLink's wire protocol carries no audio packets; AA audio already reaches the car over its own Bluetooth (`AaAudioPlayer` prefers a connected A2DP device when BT-preferred, phone speaker as forced fallback) | **Blocked — do not retry from this app.** The head unit's CarbitLink client has no audio path in its mirror protocol (native CarbitLink likewise pairs Bluetooth A2DP separately). Revisit only if a capture of native CarbitLink traffic proves the head unit accepts audio packets | Blocked upstream |

### 1.3 Wireless Discovery (LAN/Wi-Fi Direct)

| Area | Current | Optimization | Impact |
|------|---------|--------------|--------|
| **mDNS** | `LanLink` + `WirelessLink` each run independent `NsdManager` discovery (separate listeners). Since `#33`, a LAN session's streamed address is cached scoped to its network (`CarAddressCache`) and re-resolved on address change (`NetworkWatcher`) | **Rejected (telaah, 2026-12-16)**: sharing one `NsdManager` saves nothing — `lanMode` picks exactly one path per attempt, so the discoveries never overlap. Continuous background discovery deliberately not used (battery) | — |
| **Subnet Probe** | `LanLink.probeSubnet()` spawns 8 threads × 254 addresses = 2032 sockets with 400ms timeout | **Rejected (owner, 2026-12-16)**: reducing parallelism to 4 doubles worst-case probe time past the 20 s latch cap (254 / 4 × 400 ms ≈ 25.4 s), leaving tail-of-subnet hosts unprobed on the mDNS-failure fallback, for negligible battery saving. `isReachable()` pre-filter also not pursued (ICMP often blocked, adds sequential delay). Stop-early via `AtomicBoolean` already in place | — |
| **Wi-Fi Direct** | `WirelessLink` rescans with exponential backoff 8 s → 16 s → 32 s (`RESCAN_MS`/`RESCAN_MAX_MS`), reset on peer | **Rejected (owner, 2026-12-16)**: pausing scanning while backgrounded breaks the core flow (tap Connect → lock phone → car connects via the foreground service) for a small battery saving; discovery is service-owned, not UI-owned. See §2.2 | — |

---

## 2. Battery & Resource Optimizations

### 2.1 Foreground Service Lifecycle

- `UsbLinkForegroundService` declares `connectedDevice|microphone|location` in the manifest (`AndroidManifest.xml:96`). At runtime the location type is conditional (wireless + SDK ≤ S_V2 + permission granted, `UsbLinkForegroundService.startForegroundSession`)
- **Optimization**: ✅ Done — the microphone type is declared only while an AA session is up. `AaSessionProbe` reports its connection-active flips (before any media channel can open), the service reconciles by calling `startForeground` again, and the type is dropped when the session ends; standby, wireless search and the USB diagnostics never declare it. A session start only includes the type from API 33 (where the C2D type is exempt from the already-running requirement); below that it waits for the first AA-session redeclare, so a start can never lose the connectedDevice/location base to a microphone refusal, and a refused redeclare keeps the previous types instead of failing
- **Location**: Only needed for Wi-Fi scanning (Android 12+ uses it at runtime via the permission check above)

### 2.2 Wake Locks & Polling

| Component | Poll Interval | Optimization |
|-----------|---------------|--------------|
| `HomePolling.rememberServerRunning` | `CarSession.SERVER_POLL_MS` (2s) while the server is up or newly waited-for; loop is `RESUMED`-gated via `repeatOnLifecycle` | ✅ Backoff done: after 30s of waiting for the AA server the poll interval backs off to 10s (`serverPollIntervalMs`); it returns to 2s as soon as the server is seen |
| `HomePolling.rememberConnectivityState` | Event-driven, no polling | ✅ Done: `ConnectivityManager.NetworkCallback` (default + Wi-Fi registrations) for station changes, plus `WIFI_AP_STATE_CHANGED` and `BluetoothAdapter.ACTION_STATE_CHANGED` broadcasts for the two inputs callbacks cannot see (the AP toggle never surfaces as a client network). Any event refreshes all four inputs. Registrations live with the composition, so changes while backgrounded are reflected on return |
| `WirelessLink.rescan` | ✅ backoff 8 s → 16 s → 32 s (`#28`), reset on peer | **Rejected (owner, 2026-12-16)**: no background pause — scanning is service-owned and must continue with the phone locked (the primary connect flow); the battery saving does not justify stalling discovery until the app is reopened |
| `AaSessionController.watchdogTick` | 5s | Already adaptive stall threshold; good |

### 2.3 Diagnostic Logging

- `DiagnosticLogger` writes every log line to disk via single-thread executor (flushes when the queue empties)
- **Optimization**:
  - ✅ In-memory ring buffer (last 500 written lines, file order) for immediate UI display — `DiagnosticLogger.recentLines()`, cleared together with `clearAll()`. No UI consumes it yet — **deferred (telaah, 2026-12-16)**: build a consumer only when a debug screen actually needs it
  - Batch flush every 1s or 4KB (already flushes on queue empty)
  - Compress old logs automatically (already zips on share)

---

## 3. Build & CI Optimizations

### 3.1 Gradle Configuration

```kotlin
// build.gradle.kts (root) — current
plugins {
    id("com.android.application") version "8.7.3" apply false
    id("org.jetbrains.kotlin.android") version "2.0.21" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.0.21" apply false
    id("io.gitlab.arturbosch.detekt") version "1.23.8" apply false
}
```

| Optimization | Current | Target | Effort |
|--------------|---------|--------|--------|
| **AGP** | ✅ 8.7.3 | Done | Medium (test) |
| **Kotlin** | ✅ 2.0.21 (Compose Compiler built into the Kotlin plugin via `org.jetbrains.kotlin.plugin.compose`; Compose BOM bumped 2024.06 → 2024.09.03 to match) | Done | Medium (Compose compat) |
| **Gradle** | ✅ 8.10.2 (wrapper) | Done | Low |
| **Configuration Cache** | ✅ Enabled (`org.gradle.configuration-cache=true`, `#32`) | Done — note the release-signing caveat in README (adding `keystore.properties` after an unsigned build needs `--configuration-cache-clear`) | Medium (fix mutable state) |
| **Parallel Execution** | ✅ Explicit `org.gradle.parallel=true` (`#32`) | Done | Low |
| **Build Cache** | ✅ Local (`org.gradle.caching=true`, `#32`); Gradle actions cache in CI; remote HTTP build cache wired in `settings.gradle.kts` (`BUILD_CACHE_URL`/`BUILD_CACHE_PUSH` env or `-PbuildCacheRemoteUrl`, push off by default) | Remote cache activates once a cache server URL is configured (repo variable `BUILD_CACHE_URL` in CI); no server provisioned yet | Medium |

### 3.2 CI Pipeline (`.github/workflows/android-ci.yml`)

✅ **Done** (`#26`, plus a `build` fan-in gate in `#29`): five parallel jobs —
`Assemble Debug`, `Unit Tests` (`testDebugUnitTest`), `Lint`, `Detekt (Dead Code)`,
`Offline Resolution` —
and a `build` job that fails unless every one of them succeeded.

Remaining:
- **Deferred (telaah, 2026-12-16)**: provision an HTTP build-cache server and set the `BUILD_CACHE_URL` repository variable only if CI time becomes a proven pain (wiring is in place; push is enabled only on `main` pushes) — owner/infra decision, no code work pending

Done since the first draft of this section:
- ✅ `~/.android/build-cache` is cached separately from the Gradle cache (`actions/cache`, Assemble Debug job)
- ✅ `Offline Resolution` job: primes the cache with an online `:app:dependencies`, then verifies the same resolution with `./gradlew :app:dependencies --offline`; included in the `build` gate
- Configuration cache no longer needs the `setup-gradle` action flag: it is enabled for every build via `gradle.properties` (`#32`)
- The `Unit Tests` job used to download Robolectric's `android-all-instrumented` from Maven at
  runtime, so a transient Maven outage failed the job (`MavenArtifactFetcher` → `IOException`)
  even when no test regressed. ✅ Fixed in `#31`: `~/.m2/repository/org/robolectric` is now cached
  in the job (the Gradle cache alone does not cover that path)

### 3.3 Dead Code Detection

- `detektMain` runs `UnusedPrivateMember/Property/Parameter/Class` — good
- **Gap (accepted, telaah 2026-12-16)**: no unused `internal`/`public` detection planned — `detektMain` private-member coverage plus lint's unused-resource detection are sufficient for this codebase size

---

## 4. Code Quality & Maintainability

### 4.1 Large Files (>500 lines) — Candidates for Extraction

| File | Lines | Extraction Candidates |
|------|-------|----------------------|
| `HomeScreen.kt` | ~~1358~~ → 423 | ✅ Extracted: `PrereqFlowState.kt`, `HomeModeTiles.kt`, `HomeRing.kt`, `HomeActions.kt`, `HomeAutoStart.kt` (plus `HomePolling.kt`, `HomeConnection.kt`) |
| `CarSession.kt` | 426 | No planned extraction — opportunistic only (telaah, 2026-12-16): session-lifecycle core, extraction risk outweighs navigability gain. Candidates if ever touched: `CarSessionReconnect`, `CarSessionVideo`, `CarSessionInput` |
| `AaSessionController.kt` | 360 | No planned extraction — opportunistic only (telaah, 2026-12-16). Candidates if ever touched: `AaWatchdog`, `AaServerPoll`, `AaSurfaceManager` |
| `AaServiceDiscovery.kt` | 419 | No planned extraction — opportunistic only (telaah, 2026-12-16). Candidates if ever touched: `AaResolutionPicker`, `AaConfigBuilder`, `AaMarginCalculator` |
| `AppSettings.kt` | 521 | No planned extraction — opportunistic only (telaah, 2026-12-16); split is mechanical but churns many callers. Candidates if ever touched: `VideoSettings`, `AudioSettings`, `NetworkSettings`, `LanguageSettings` |

### 4.2 Testing Gaps

| Area | Current Coverage | Missing |
|------|------------------|---------|
| **Video Pipeline** | Unit tests for encoder/decoder config | Integration test with fake `Surface`/`MediaCodec` — **not planned (telaah, 2026-12-16)**: high fake-surface effort, uncertain signal over device testing |
| **Wireless** | `LanLinkTest`, `CarAddressCacheTest`, `CarHelloTest`, `InterfaceAddressesTest`, `NearbyDevicesTest`, `LanNetworkModeTest` — no `WirelessLink` tests | End-to-end with fake `NsdManager`/`WifiP2pManager` — **retained as worth it**: the wireless paths are otherwise hardware-only |
| **AA Session** | Many `Aa*Test` files | Full handshake replay test (recorded pcaps) — **retained as worth it**: highest-value gap; catches protocol regressions without a head unit (effort is infra, tracked here and in §9) |
| **UI** | Robolectric + Compose smoke tests | Screenshot tests (Paparazzi/PixelPerfect) — **not planned (telaah, 2026-12-16)**: low value for a utility app with smoke coverage |
| **Reconnect Logic** | `CarSessionReconnectTest`, `CarSessionWatchdogTest` | Chaos testing (network drop, car power cycle) — **not planned (telaah, 2026-12-16)**: device/manual territory; unit coverage above is the retained investment |

### 4.3 Architecture Debt

| Pattern | Location | Issue |
|---------|----------|-------|
| **God Object** | `CarSession` (426 lines) | Owns transport, encoder, display, AA controller, reconnect, PXC, features — **no planned split (telaah, 2026-12-16)**; see §4.1 |
| **Shared Mutable State** | `ConnectionStateHolder` (object, **migrated to `MutableStateFlow` in `#41`**) | Process-wide singleton; `StateFlow` now enables testable consumers; `update{}`/`snapshot` API preserved |
| **Callback Hell** | `AaSessionController` → `AaSessionProbe` → `AaTlsChannel` → `AaFraming` | **Rejected (telaah, 2026-12-16)**: session critical path — coroutines `Channel`/`Flow` rewrite has hardware-only validation risk and no user benefit |
| **Manual Protobuf** | `AaServiceDiscovery.build()`, `AaDiscoveryServices` | **Deferred (telaah, 2026-12-16)** — see §1.2; revisit only if wire bugs recur |

---

## 5. Feature & UX Optimizations

### 5.1 Wireless Reliability

- **Current**: ✅ LAN address moves are handled without polling (`#33`). `CarAddressCache` remembers the address a LAN session actually streamed from, scoped to the network signature it was seen on, so a reconnect can try it first; `NetworkWatcher` (`ConnectivityManager.NetworkCallback`, registered only while a LAN session streams, covering both station and hotspot modes) fires when the phone's IPv4 changes, which clears the cache (the old lease's car address is meaningless) and schedules a reconnect through the normal path, falling back to a full scan
- **Deliberately not done**: a continuous background mDNS listener. Discovery stays stopped between events so a long drive costs no mDNS wake-ups — that was the battery concern with keeping a listener alive

### 5.2 Video Quality

- **Current**: ✅ Adaptive bitrate already implemented (this section previously misstated the bitrate as fixed). In push mode `MirrorFramePump` watches backlog age: past half the max lag it cuts the bitrate ×0.7 via `CarVideoEncoder.setBitRate()` (live `codec.setParameters`), and restores the configured bitrate when the link clears
- **Optimization**: None pending for push mode; pull mode has no bitrate reaction (the car drives frame requests there)

### 5.3 Auto-Start Reliability

- **Current**: `rememberAutoStartOnNetwork` + `rememberAutoStartOnHotspotTurnedOn` (in `HomeAutoStart.kt`, called only from `HomeScreen`) — still not moved
- **Optimization**: Move to `StandbyWatcher`/`UsbLinkForegroundService` so it works when app closed (already has `StandbyBootReceiver`) — **deferred (telaah, 2026-12-16)**: `StandbyWatcher` already triggers a LAN search when the network returns (its own idle/cooldown/server/Bluetooth/gateway/budget gates), covering the app-closed case for standby-armed users. The UI auto-start additionally gates on the Compose prereq `READY` state, which a service cannot see. Unifying the two trigger paths is a product decision, not planned optimization work

---

## 6. Security Hardening

| Area | Current | Recommendation |
|------|---------|----------------|
| **TLS Certificates** | Hardcoded in `assets/aa/headunit.crt/key` (from aasdk) | **Not pursued (telaah, 2026-12-16)**: certs come from upstream aasdk — a wrong pin breaks head-unit compatibility, and the LAN/USB-only threat model does not justify it. Annual rotation likewise not planned |
| **Network** | Cleartext TCP for mirror channels (10920/10921/10922) | Acceptable (local USB/LAN only); threat model documented in `docs/THREAT_MODEL.md` |
| **Debug APK** | Signed with committed `debug.keystore` | Intentional (shared signature); document |
| **Release Signing** | `keystore.properties` + `.jks` gitignored | ✅ enforced by the tag-push guard in `.github/workflows/release.yml` |
| **Exportable Components** | `MainActivity` exported + USB accessory filter | Minimal; `StandbyTrampolineActivity` not exported |

---

## 7. Priority Matrix

| Priority | Item | Effort | Impact | Category | Status |
|----------|------|--------|--------|----------|--------|
| **P0** | Switch `AaVideoDecoder` to callback-based input | Low | High (battery, frame drops) | Performance | ✅ `#27` |
| **P1** | Extract `HomeScreen` into 5+ composables | Medium | High (maintainability) | Code Quality | ✅ done — split into seven files; `HomeScreen.kt` is now 423 lines |
| **P1** | Enable Gradle Configuration Cache | Medium | High (build speed) | Build | ✅ `#32` (with parallel + local build cache) |
| **P1** | Split CI into parallel jobs | Low | Medium (CI time) | Build | ✅ `#26` |
| **P2** | Add background mDNS cache for wireless | Medium | High (reconnect speed) | Feature | ✅ `#33` — via `CarAddressCache` + `NetworkWatcher`, no continuous listener (battery) |
| **P2** | Dynamic bitrate adaptation | Medium | Medium (video quality) | Feature | ✅ already in code (push-mode reaction in `MirrorFramePump`) |
| **P2** | Migrate `ConnectionStateHolder` to `StateFlow` | Medium | Medium (testability) | Architecture | ✅ `#41` |
| **P3** | Protobuf schema (Wire/Protobuf Lite) | High | Low (maintainability) | Code Quality | **deferred (telaah, 2026-12-16)** — see §1.2 |
| **P3** | Audio over Bluetooth to car | High | High (UX) | Feature | ✅ already in code — `AaAudioPlayer` routes to the car's A2DP when BT-preferred (not over the CarbitLink wire) |

---

## 8. Quick Wins

1. ✅ **`AaVideoDecoder.kt`**: callback-based input instead of polling — `#27`
2. ✅ **`HomeScreen.kt`**: Extracted `ModeAndTiles`, `RingTitleBlock`, `HomeActions` (and the polling/auto-start/prereq-flow/ring/connection groups) into separate files — `HomeScreen.kt` is now 423 lines
3. ✅ **`gradle.properties`**: `org.gradle.parallel=true` + `org.gradle.caching=true` (+ configuration cache) — `#32`
4. ✅ **`.github/workflows/android-ci.yml`**: 4 parallel jobs — `#26`
5. ✅ **`CarVideoEncoder.kt`**: `KEY_REPEAT_PREVIOUS_FRAME_AFTER` 500 ms — `#28`
6. ~~**`LanLink.kt`**: Reduce subnet probe thread pool from 8 → 4~~ — **rejected (owner, 2026-12-16)**, see §1.3
7. ✅ **`WirelessLink.kt`**: rescan backoff 8 s → 16 s → 32 s — `#28`

---

## 9. Long-Term Strategic Items

*Out of scope per telaah (2026-12-16): none of these are planned work for this app. They are retained below only as a record of options considered and set aside. The one exception is headless pcap CI testing, which is the same investment as the retained §4.2 handshake-replay item.*

| Item | Description | Blocker |
|------|-------------|---------|
| **Kotlin 2.0 + Compose Compiler** | Faster compilation, better diagnostics | ✅ Done — Kotlin 2.0.21 with the built-in Compose plugin on AGP 8.7.3 (the former AGP 8.7+ blocker is resolved) |
| **KMP Shared Logic** | Extract AA protocol, video config to KMP for iOS companion app | Major refactor |
| **Rust TLS/Protobuf** | Memory-safe, faster crypto/protobuf via JNI | High effort, platform-specific |
| **Headless CI Testing** | Run `AaSessionProbe` against recorded pcaps in CI | Test infrastructure |
| **OTA Update Channel** | In-app update with delta patches (current: full APK) | Server infrastructure |

---

## 10. Metrics to Track

Add to `PerfStats` (already exists) and export via diagnostics:

*Deferred (telaah, 2026-12-16): `PerfStats` already tracks fps/kbps/dropped frames/reconnects/decoder misses and `ConnectionMetrics` tracks attempts/retries/streaming. The unmeasured rows below (touch latency, p99 frame time, battery drain, build time) get instrumentation only if tester reports show a real latency/battery problem — no speculative instrumentation planned.*

| Metric | Current | Target |
|--------|---------|--------|
| **End-to-end touch latency** | Not measured | <100ms |
| **Video frame time (p99)** | Not measured | <33ms (30fps) / <16ms (60fps) |
| **AA handshake time** | Logged | <3s |
| **Wireless discovery time** | Logged | <5s (LAN) / <10s (Wi-Fi Direct) |
| **Reconnect success rate** | Not tracked | >95% |
| **Battery drain (foreground)** | Not measured | <5%/hour |
| **APK size (debug/release)** | ~15MB / ~12MB | <20MB / <15MB |
| **Build time (clean/inc)** | Not tracked | <3min / <30s |

---

*End of analysis. Prioritize P0/P1 items for immediate sprint; schedule P2/P3 for upcoming milestones.*