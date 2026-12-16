# AA-Bridge XL7 — Threat Model

*Records the security posture that `docs/OPTIMIZATION_ANALYSIS.md` §6 assumed
but never wrote down. Status as of 2026-12-16.*

## Scope and trust boundaries

AA-Bridge XL7 runs an Android Auto session on the phone and mirrors it to a
Suzuki XL7 head unit over USB or a local Wi-Fi/hotspot LAN. It is a
single-user, single-car bridge, not a network service:

- **Trusted peers only.** The USB accessory path and the same-subnet LAN path
  are the whole attack surface. The mirror channels (`10920` data, `10921`
  control, `10922` PXC, plus the `10930` CarbitLink hello port) listen on the
  phone's USB/Wi-Fi interfaces; there is no internet-facing listener, no
  account, and no cloud component.
- **The car is the counterparty, not the adversary.** The head unit speaks
  CarbitLink/mirror protocols that this app implements to interoperate; a
  hostile head unit is out of scope (it already controls the car's display
  and would be noticed physically).

## Accepted risks (by design)

| Area | Posture |
|---|---|
| Mirror channels | Cleartext TCP (`10920`/`10921`/`10922`) on USB/LAN only. Acceptable on a trusted local network; do not expose these ports beyond the car link — nothing in the app does. |
| Android Auto TLS | Implementation/client certificates are the aasdk assets in `app/src/main/assets/aa/` (see `PROVENANCE.md` there). They are **not** pinned or rotated by this app (telaah, 2026-12-16): a wrong pin breaks head-unit compatibility, and pinning certs that upstream rotates would be worse. |
| Debug signing | Debug builds are signed with the committed `app/debug.keystore` shared signature, intentionally: all testers must install/update the same signature chain (`INSTALL_FAILED_UPDATE_INCOMPATIBLE` otherwise). Anyone with the repo can build a same-signature debug APK — acceptable for a tester-distributed debug channel; production installs must use the release key. |
| Release signing | `keystore.properties` + `aabridge-xl7-release.jks` are gitignored and never committed. CI refuses to build a tag release without them (`.github/workflows/release.yml`, "Guard release signing on tag push"). |
| Exported components | `MainActivity` is exported (launcher + `USB_ACCESSORY_ATTACHED` entry). The QS tile service is exported because the system binds it across uids. Everything else — including `StandbyTrampolineActivity` and the foreground service — is `exported=false`. |
| Location / microphone permissions | The foreground service's `location` type is declared only for wireless scanning (SDK ≤ S_V2 gate + runtime permission), and `microphone` only while an AA session is actually up (see `OPTIMIZATION_ANALYSIS.md` §2.1). `android:allowBackup="false"` keeps app data out of cloud backup. |

## Out of scope

- Protecting against other apps on the same phone (the platform sandbox,
  permission model, and `allowBackup=false` are the mitigations).
- Protecting against a hostile device on the same LAN joining the CarbitLink
  hello/mirror ports. On the home/hotspot networks this app targets, network
  membership is the trust boundary; a hostile LAN peer is a network-owner
  problem, not an app bug.
- Supply-chain integrity of Google Play / F-Droid style distribution — this
  app is sideloaded (release APK from GitHub releases, in-app update check).
