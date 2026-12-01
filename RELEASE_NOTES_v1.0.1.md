# AA-Bridge XL7 v1.0.1 — Release Notes

**Build date:** 2026-12-01  
**Version code:** 2  
**Version name:** 1.0.1  
**Base commit:** v1.0.0 (3f27362)

---

## 🐛 Bug Fixes

### Wireless Auto-Reconnect (commit 58ef3ed)
- **Fixed hotspot settings intent** — now correctly opens *Hotspot & tethering* settings (`ACTION_WIFI_AP`) instead of generic Wi-Fi settings.
- **Added wireless auto-reconnect** — on sudden LAN disconnect (`Connection reset`), the app retries up to **3 times with exponential backoff**, but only while Wi-Fi/hotspot is still enabled.
- **Added "Connection lost" reconnect dialog** — shown when wireless session drops, letting the user retry or cancel.
- **New helper methods** in `AppSettings`: `isWifiEnabled()`, `isLanReady()` — used to gate LAN start/retry.
- **Pre-check before LAN start** — shows a dialog if Wi-Fi/hotspot is off instead of failing silently.

### Release Build UX (commit 8c02c60)
- **"Send logs" action hidden behind About screen** in release builds — reduces clutter for end users.

### Build & Compilation (commits 0727b2a, 98a215b)
- **Fixed compilation errors** that only surfaced in debug builds.
- **Debug APK naming** — each debug build now named `AA-Bridge-<8-char-sha>.apk` (e.g., `AA-Bridge-a46ec9eb.apk`) so testers can identify exact commit; debug builds never overwrite each other.

---

## 🧹 Code Quality
- **Removed dead code** and synced README with actual build behavior (commit 7728c34).
- **Documentation updates**: release signing requirement, debug APK naming rule (commits 43eb966, 3f27362).

---

## 📦 What's Unchanged
- Android Auto head-unit certificates (`app/src/main/assets/aa/`) — untouched per project policy.
- Debug keystore (`app/debug.keystore`) — same shared key, intentional.
- Release signing artifacts (`keystore.properties`, `aabridge-xl7-release.jks`) — still gitignored, not in repo.

---

## 🔧 For Developers
```bash
# Build release (requires keystore.properties + aabridge-xl7-release.jks locally)
./gradlew assembleRelease
# Output: app/build/outputs/apk/release/app-release.apk
```

```bash
# Build debug (unique name per commit)
./gradlew assembleDebug
# Output: app/build/outputs/apk/debug/AA-Bridge-<sha>.apk
```

---

## 📋 Full Commit Log (v1.0.0 → v1.0.1)
```
3f27362 Exclude AGENTS.md from git and apply latest changes
43eb966 Doc: rule that release builds must be signed
26445e1 Doc: rule that debug builds must have unique names
98a215b Name debug APK per commit (AA-Bridge-<sha>.apk)
0727b2a Fix compilation errors revealed by debug build
8c02c60 Hide Send logs behind About in release builds
58ef3ed Fix hotspot settings intent and add wireless auto-reconnect
7728c34 Remove dead code and sync README with build behavior
```