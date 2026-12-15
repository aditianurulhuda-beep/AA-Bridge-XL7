# AA-Bridge XL7 — Optimization Analysis

*Generated from codebase review on 2026-12-16; status table refreshed the same day after PRs #26–#29.*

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
| Remove `@Synchronized` from `AaTlsChannel.wrap/unwrap` (P0) | **Rejected** — an `SSLEngine` is *not* safe for concurrent `wrap`/`unwrap`; the lock is required. Do not retry. | `aa/AaTlsChannel.kt:156-161` |
| `LanLink` subnet probe 8 → 4 threads | Not started | `wireless/LanLink.kt:135` |
| Gradle `parallel` + `caching` | Not started | `gradle.properties` |
| Extract `HomeScreen` (~1358 lines) | Not started | `ui/HomeScreen.kt` |
| Background mDNS cache, dynamic bitrate, `StateFlow` migration | Not started | see §5, §4.3 |

Sections below keep their original analysis; treat "Current" values marked ✅ as already changed.

---

## 1. Performance & Latency Optimizations

### 1.1 Video Pipeline — Critical Path

| Area | Current | Optimization | Impact |
|------|---------|--------------|--------|
| **Encoder** | `CarVideoEncoder` uses `MediaCodec` async callback with `KEY_REPEAT_PREVIOUS_FRAME_AFTER=500ms` (was 100ms) | Tune `KEY_I_FRAME_INTERVAL` dynamically (3s → 1-2s when scene changes detected); expose low-latency hints (`KEY_PRIORITY`, `KEY_OPERATING_RATE`) with fallback (already has fallback path) | Lower latency, fewer stalls |
| **Decoder** | `AaVideoDecoder` already uses `MediaCodec.Callback.onInputBufferAvailable` (no polling) | — | Done in `#27` |
| **Frame Pump** | `MirrorFramePump` pulls frames on car request (pull mode) | Add push-mode option for steady 30/60fps when car supports it; current pull mode causes encoder idle → keyframe bursts | Consistent framerate |
| **Surface Swaps** | `CarDisplay.attach()` recreates VirtualDisplay on every CONFIG_CAPTURE | Reuse VirtualDisplay + Presentation when resolution unchanged (already partially done in `onCaptureConfig`) | Eliminate frame drops during periodic config refresh |

**Quick wins:**
- `CarVideoEncoder.kt` — ✅ done (`#28`): `KEY_REPEAT_PREVIOUS_FRAME_AFTER` is now 500 ms for static UI (maps)
- `AaVideoDecoder.kt` — ✅ done (`#27`): input is callback-based, no poll timeout left
- `CarSession.kt:298-301` — Already skips encoder rebuild when config unchanged; verify `CaptureConfig` equality works correctly (data class?)

### 1.2 Android Auto Session (TLS/Protobuf)

| Area | Current | Optimization | Impact |
|------|---------|--------------|--------|
| **TLS Wrap/Unwrap** | `AaTlsChannel.wrap()`/`unwrap()` synchronized on channel instance; single `SSLEngine` | **Keep the lock.** `SSLEngine` is not thread-safe for concurrent `wrap`/`unwrap`; parallelising needs one engine per direction (new handshake) — not worth it | Correctness |
| **Frame Logging** | `AaTlsChannel.receiveMessage()` logs every non-video frame synchronously to disk via `DiagnosticLogger` | Already guards video/audio/mic channels (lines 132-135); extend to sensor/input channels; batch log writes (already uses single-thread executor) | Prevents frame drops under load |
| **Protobuf Parsing** | `AaProtobuf` hand-rolled parser; `AaServiceDiscovery.build()` writes protobuf manually | Consider `Wire` or `Protobuf Java Lite` for schema safety; current approach is fast but fragile | Maintainability, fewer wire bugs |

### 1.3 Wireless Discovery (LAN/Wi-Fi Direct)

| Area | Current | Optimization | Impact |
|------|---------|--------------|--------|
| **mDNS** | `LanLink` + `WirelessLink` each run independent `NsdManager` discovery | Share single `NsdManager` discovery across both paths; cache resolved services | Faster reconnect, less battery |
| **Subnet Probe** | `LanLink.probeSubnet()` spawns 8 threads × 254 addresses = 2032 sockets with 400ms timeout | Reduce parallelism to 4; use `InetAddress.isReachable()` pre-filter; stop early when car found (already does via `AtomicBoolean`) | Faster scan on slow networks |
| **Wi-Fi Direct** | `WirelessLink` rescans with exponential backoff 8 s → 16 s → 32 s (`RESCAN_MS`/`RESCAN_MAX_MS`), reset on peer | Pause scanning when app backgrounded | Battery |

---

## 2. Battery & Resource Optimizations

### 2.1 Foreground Service Lifecycle

- `UsbLinkForegroundService` runs `connectedDevice|microphone|location` types continuously
- **Optimization**: Stop microphone/location foreground types when not in AA session (only needed during active AA)
- **Location**: Only needed for Wi-Fi scanning (Android 12+); request `ACCESS_FINE_LOCATION` at runtime, not manifest

### 2.2 Wake Locks & Polling

| Component | Poll Interval | Optimization |
|-----------|---------------|--------------|
| `HomeScreen.rememberPolling` (server) | 2s (`CarSession.SERVER_POLL_MS`) | Back off to 10s after 30s of WAITING; use `ConnectivityManager.NetworkCallback` for Wi-Fi changes instead of polling |
| `HomeScreen.rememberConnectivityState` | 5s | Already event-driven for hotspot (BroadcastReceiver); add `ConnectivityManager.NetworkCallback` for Wi-Fi |
| `WirelessLink.rescan` | ✅ backoff 8 s → 16 s → 32 s (`#28`) | Reset on peer; pause when app backgrounded |
| `AaSessionController.watchdogTick` | 5s | Already adaptive stall threshold; good |

### 2.3 Diagnostic Logging

- `DiagnosticLogger` writes every log line to disk via single-thread executor
- **Optimization**: 
  - Add in-memory ring buffer (last 500 lines) for immediate UI display
  - Batch flush every 1s or 4KB (already flushes on queue empty)
  - Compress old logs automatically (already zips on share)

---

## 3. Build & CI Optimizations

### 3.1 Gradle Configuration

```kotlin
// build.gradle.kts (root) — current
plugins {
    id("com.android.application") version "8.5.2" apply false
    id("org.jetbrains.kotlin.android") version "1.9.24" apply false
    id("io.gitlab.arturbosch.detekt") version "1.23.6" apply false
}
```

| Optimization | Current | Target | Effort |
|--------------|---------|--------|--------|
| **AGP** | 8.5.2 | 8.7+ | Medium (test) |
| **Kotlin** | 1.9.24 | 2.0+ | Medium (Compose compat) |
| **Gradle** | 8.9 (wrapper) | 8.10+ | Low |
| **Configuration Cache** | Not enabled | Enable | Medium (fix mutable state) |
| **Parallel Execution** | Default | Explicit `org.gradle.parallel=true` | Low |
| **Build Cache** | Gradle actions cache only | Local + remote build cache | Medium |

### 3.2 CI Pipeline (`.github/workflows/android-ci.yml`)

✅ **Done** (`#26`, plus a `build` fan-in gate in `#29`): four parallel jobs —
`Assemble Debug`, `Unit Tests` (`testDebugUnitTest`), `Lint`, `Detekt (Dead Code)` —
and a `build` job that fails unless every one of them succeeded.

Remaining:
- Use `gradle/actions/setup-gradle@v4` with `configuration-cache: true` (once cache works)
- Cache `~/.android/build-cache` separately from Gradle cache
- Add `./gradlew --offline` for dependency resolution check job
- Note: the `Unit Tests` job downloads Robolectric's `android-all-instrumented` at runtime; a
  transient Maven outage fails the job (`MavenArtifactFetcher` → `IOException`) even when no
  test regressed. Consider pre-seeding that artifact in the Gradle cache.

### 3.3 Dead Code Detection

- `detektMain` runs `UnusedPrivateMember/Property/Parameter/Class` — good
- **Gap**: No unused `internal`/`public` detection; no unused resource detection (lint does this)
- Add `lint` rule `UnusedResources` (already runs via `lint` task)

---

## 4. Code Quality & Maintainability

### 4.1 Large Files (>500 lines) — Candidates for Extraction

| File | Lines | Extraction Candidates |
|------|-------|----------------------|
| `HomeScreen.kt` | 1358 | `HomePrereqsFlow`, `HomeModeTiles`, `HomeRing`, `HomeActions`, `HomeAutoStart` |
| `CarSession.kt` | 426 | `CarSessionReconnect`, `CarSessionVideo`, `CarSessionInput` |
| `AaSessionController.kt` | 360 | `AaWatchdog`, `AaServerPoll`, `AaSurfaceManager` |
| `AaServiceDiscovery.kt` | 419 | `AaResolutionPicker`, `AaConfigBuilder`, `AaMarginCalculator` |
| `AppSettings.kt` | 521 | `VideoSettings`, `AudioSettings`, `NetworkSettings`, `LanguageSettings` |

### 4.2 Testing Gaps

| Area | Current Coverage | Missing |
|------|------------------|---------|
| **Video Pipeline** | Unit tests for encoder/decoder config | Integration test with fake `Surface`/`MediaCodec` |
| **Wireless** | `LanLinkTest`, `WirelessLink` unit tests | End-to-end with fake `NsdManager`/`WifiP2pManager` |
| **AA Session** | Many `Aa*Test` files | Full handshake replay test (recorded pcaps) |
| **UI** | Robolectric + Compose smoke tests | Screenshot tests (Paparazzi/PixelPerfect) |
| **Reconnect Logic** | `CarSessionReconnectTest`, `CarSessionWatchdogTest` | Chaos testing (network drop, car power cycle) |

### 4.3 Architecture Debt

| Pattern | Location | Issue |
|---------|----------|-------|
| **God Object** | `CarSession` (426 lines) | Owns transport, encoder, display, AA controller, reconnect, PXC, features |
| **Shared Mutable State** | `ConnectionStateHolder` (object) | Process-wide singleton; hard to test; use `StateFlow`/`SharedFlow` |
| **Callback Hell** | `AaSessionController` → `AaSessionProbe` → `AaTlsChannel` → `AaFraming` | Deep callback chains; consider coroutines `Channel`/`Flow` |
| **Manual Protobuf** | `AaServiceDiscovery.build()`, `AaDiscoveryServices` | Error-prone; schema drift risk |

---

## 5. Feature & UX Optimizations

### 5.1 Wireless Reliability

- **Current**: LAN discovery runs once per connect; no periodic re-discovery
- **Optimization**: Background mDNS listener (`NsdManager`) that updates car IP cache; seamless handoff when IP changes (DHCP renewal)

### 5.2 Video Quality

- **Current**: Fixed bitrate from settings; AA adaptive bitrate not exposed
- **Optimization**: Implement `CarVideoEncoder.setBitRate()` reaction to network throughput (monitor `MirrorFramePump` queue depth/latency)

### 5.3 Audio

- **Current**: Audio plays on phone only (`phoneMediaAudio = false` default); no car audio path
- **Optimization**: Implement `AaAudioPlayer` → Bluetooth A2DP → car (already has `AaAudioPlayer.kt` stub); expose in settings

### 5.4 Auto-Start Reliability

- **Current**: `rememberAutoStartOnNetwork` + `rememberAutoStartOnHotspotTurnedOn` in Home only
- **Optimization**: Move to `StandbyWatcher`/`UsbLinkForegroundService` so it works when app closed (already has `StandbyBootReceiver`)

---

## 6. Security Hardening

| Area | Current | Recommendation |
|------|---------|----------------|
| **TLS Certificates** | Hardcoded in `assets/aa/headunit.crt/key` (from aasdk) | Pin cert SHA-256 in code; rotate annually |
| **Network** | Cleartext TCP for mirror channels (10920/10921/10922) | Acceptable (local USB/LAN only); document threat model |
| **Debug APK** | Signed with committed `debug.keystore` | Intentional (shared signature); document |
| **Release Signing** | `keystore.properties` + `.jks` gitignored | Good; add `signingConfig` validation in CI |
| **Exportable Components** | `MainActivity` exported + USB accessory filter | Minimal; `StandbyTrampolineActivity` not exported |

---

## 7. Priority Matrix

| Priority | Item | Effort | Impact | Category | Status |
|----------|------|--------|--------|----------|--------|
| **P0** | Switch `AaVideoDecoder` to callback-based input | Low | High (battery, frame drops) | Performance | ✅ `#27` |
| ~~P0~~ | ~~Remove `@Synchronized` from `AaTlsChannel.wrap/unwrap`~~ | — | — | Performance | ❌ rejected: `SSLEngine` is not thread-safe |
| **P1** | Extract `HomeScreen` into 5+ composables | Medium | High (maintainability) | Code Quality | open |
| **P1** | Enable Gradle Configuration Cache | Medium | High (build speed) | Build | open |
| **P1** | Split CI into parallel jobs | Low | Medium (CI time) | Build | ✅ `#26` |
| **P2** | Add background mDNS cache for wireless | Medium | High (reconnect speed) | Feature | open |
| **P2** | Dynamic bitrate adaptation | Medium | Medium (video quality) | Feature | open |
| **P2** | Migrate `ConnectionStateHolder` to `StateFlow` | Medium | Medium (testability) | Architecture | open |
| **P3** | Protobuf schema (Wire/Protobuf Lite) | High | Low (maintainability) | Code Quality | open |
| **P3** | Audio over Bluetooth to car | High | High (UX) | Feature | open |

---

## 8. Quick Wins

1. ✅ **`AaVideoDecoder.kt`**: callback-based input instead of polling — `#27`
2. **`HomeScreen.kt`**: Extract `ModeAndTiles`, `RingTitleBlock`, `HomeActions` into separate files
3. **`build.gradle.kts`**: Add `org.gradle.parallel=true`, `org.gradle.caching=true` to `gradle.properties`
4. ✅ **`.github/workflows/android-ci.yml`**: 4 parallel jobs — `#26`
5. ✅ **`CarVideoEncoder.kt`**: `KEY_REPEAT_PREVIOUS_FRAME_AFTER` 500 ms — `#28`
6. **`LanLink.kt`**: Reduce subnet probe thread pool from 8 → 4
7. ✅ **`WirelessLink.kt`**: rescan backoff 8 s → 16 s → 32 s — `#28`

---

## 9. Long-Term Strategic Items

| Item | Description | Blocker |
|------|-------------|---------|
| **Kotlin 2.0 + Compose Compiler** | Faster compilation, better diagnostics | AGP 8.7+ required |
| **KMP Shared Logic** | Extract AA protocol, video config to KMP for iOS companion app | Major refactor |
| **Rust TLS/Protobuf** | Memory-safe, faster crypto/protobuf via JNI | High effort, platform-specific |
| **Headless CI Testing** | Run `AaSessionProbe` against recorded pcaps in CI | Test infrastructure |
| **OTA Update Channel** | In-app update with delta patches (current: full APK) | Server infrastructure |

---

## 10. Metrics to Track

Add to `PerfStats` (already exists) and export via diagnostics:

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