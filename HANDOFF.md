# Ozvia Handoff (`polish/finish-v1`)

Branch: `polish/finish-v1` (branched cleanly from `main` @ `bb3e6a1`).  
Target platform: **Android 17 only** (`minSdk 37`, `compileSdk 37`, `targetSdk 37`; Windows 11 26H2 reserved for a later version).  
*(Note: Pre-existing uncommitted files on `step1/prep-and-fixes` were preserved losslessly in `git stash` as `stash@{0}: preserve-step1-prep-and-fixes-wip`; nothing was deleted.)*

---

## New: Ozvia for Windows (`claude/ozvia-windows`)

`windows/` is a new, separate Go app (see `windows/README.md`). Nothing in the Android app changed.

**To fix in the Android app:** `DesyncEngine.splitPoint` cuts at the middle of the *whole* host name. For long names
(`clientsettingscdn.roblox.com`) that leaves `roblox.com` in one piece, so a filter that looks for it still sees it.
The Windows engine cuts inside the main label instead (`mainLabel` in `windows/engine/desync.go`, with tests). Port that and its tests.

---

## Done

Every screen was audited and finished without weakening any security, certificate, WireGuard, or DNS check:

- **Home (`HomeScreen.kt`)**:
  - Fixed bottom stat tiles (`Adjusted`, `Blocked`) being cut off by the bottom navigation bar — all 4 stat tiles now sit cleanly above the bottom bar at standard scale, at 1.3× big text, and even when the error banner is visible.
  - Added layered connect animation (spring scale press bounce, expanding emerald ripple wave on connect, smooth color transitions) and tactile haptics on tap and state transitions.
  - Replaced raw DPI jargon (`Record + Split`, `Reshaped`) with plain language (`Balanced`, `Adjusted`, `Same IP address`) while placing full technical details (exact packet method, DNS protocol, QUIC setting, network profile, and honest privacy note) one tap away via `ⓘ Details` or the `Style` chip.
  - Added actionable error recovery controls (`Try again` + `Activity log`) when starting fails.
- **Apps (`AppsScreen.kt`)**:
  - Fixed the endless spinner by separating fast package metadata discovery from lazy per-row icon decoding (`AppsDirectoryCache` + `produceState`), wrapped in `runCatching` with explicit `Loading` / `Loaded` / `Error` states and a `Try again` action.
  - Replaced the bare spinner with pulsing skeleton rows (`SkeletonListRow`), added helpful empty/no-match `StateCard` actions (`Clear search` / `Show system apps` / `Refresh list`), and added a `"How per-app rules work"` guide card eliminating dead space.
- **VPN (`VpnScreen.kt`)**:
  - Eliminated empty space with a clear 3-step `"How to set it up"` WireGuard guide and an honest `"Bypass vs VPN — honest facts"` comparison card.
  - Added loading state during `.conf` import and a dismissible error banner.
- **Account & Home Cloud (`CloudScreen.kt`, `Icons.kt`)**:
  - Added the official 4-color Google "G" vector mark (`BrandIcons.GoogleG`) on `Continue with Google` and the official 4-square Microsoft mark (`MicrosoftLogoIcon`) on `Continue with Microsoft`.
  - Added button loading indicators, styled status/error cards, and an informative empty state card.
- **First-Run Onboarding (`MainActivity.kt`)**:
  - Complete 3-step interactive setup (Step 1: Plain overview + Honest privacy note → Step 2: Optional Wi-Fi ISP chips, Encrypted DNS picker, and Ad & tracker blocking toggle → Step 3: Android VPN slot + Private DNS tips), with Skip/Back/Continue and step indicators.
- **Bypass, Logs, Settings & System Bars (`ShieldScreen.kt`, `MoreScreens.kt`, `Components.kt`, `Desync.kt`, `MainActivity.kt`)**:
  - Plain labels up front on Bypass & Auto-finder with technical details (`Record + Split`, `Disorder`, byte offsets, TTL, HTTP host tweaks) cleanly expandable one tap away.
  - Polished empty states on Logs (`StateCard`), tactile haptics across controls, and explicit `SystemBarStyle` Dark/Light status-bar icon contrast sync.
  - Kept honest privacy copy everywhere: **Bypass does not hide your IP address, and neither Bypass nor VPN makes you anonymous.**
- **Test Fix (`CloudServerTest.kt`)**:
  - Fixed a pre-existing Windows JVM double-quote stripping bug in `CloudServerTest` by launching the local Node test server from a temporary `.mjs` file instead of `node -e`.

---

## Visible Button & Feature Audit (Zero Fake Features)

Every visible button, toggle, tab, and dialog across Home, Bypass, DNS, Blocking, VPN, Apps, Settings, Activity Log, Account & Home Cloud, and Onboarding was audited against `OzviaVpnService.kt` and the ViewModel:
- **Zero unimplemented or placeholder buttons found**: every control is wired to real persisted settings, live `OzviaVpnService` TUN rebuilds (`appliedSignature` live reconfiguration for per-app rules, DNS, blocking, and bypass methods), real WireGuard `.conf` import/clipboard validation, real Auto-finder probing, or real Home Cloud server checks.

---

## Real Running-App Proof & Verification

### 1. Screen Recording (`docs/video/`)
- **Ozvia on Android 17 emulator** ([docs/video/ozvia-android-demo.mp4](docs/video/ozvia-android-demo.mp4)): **`66.4s`** (`2.54 MB`, `540×1200` H.264) — live capture of fresh 3-step Onboarding (picking Türk Telekom + enabling Ad & tracker blocking), Home + 1-tap `ⓘ Details` modal, Connect with Android permission prompt + live green connect ring (`Bypass is on`), live HTTPS page load in Chrome while connected, Apps tab (instant 20-app list, zero endless spinner, toggling an app rule), Bypass tab, VPN tab, Settings & Home Cloud, and clean Disconnect (`Bypass is off`).

### 2. Real Live Network Traffic Proof (ON vs OFF on Android 17)
- **While Ozvia Bypass is ON**:
  - Kernel TUN interface verified active via `ip addr show tun0`: `tun0: <POINTOPOINT,UP,LOWER_UP> mtu 1500` with `inet 10.111.222.1/30` and `inet6 fd6e:7368::1/126`.
  - Opened `https://example.com` in Chrome on the emulator while connected → page loaded cleanly (`"Example Domain"` verified in live UI dump).
  - `/proc/net/dev` verified real packet & byte counters incrementing across `tun0` during the Chrome request (jumped from `80 B RX / 616 B TX` to `5,053 B RX / 9,897 B TX`; earlier multi-site session reached `157,580 B RX / 40,668 B TX`).
  - Ozvia Home UI live counters verified incrementing (`Data: 155.0 KB`, `Active: 6`, `Adjusted: 6`, `Blocked: 15` with live speed graph spike).
- **After Ozvia Disconnect (OFF)**:
  - `ip addr show tun0` confirmed clean teardown (`Device "tun0" does not exist.`).
  - Opened `https://www.iana.org/help/example-domains` in Chrome + `ping example.com` (`0%` packet loss) → normal internet access worked immediately with Ozvia off.

### 3. Full-Size Dark & Light Screenshots (`docs/screenshots/`)
- **Onboarding**: `emu-welcome-step1.png`, `emu-welcome-step2.png`, `emu-welcome-step3.png`.
- **Dark mode**: `emu-home-dark.png` (connected with live stats), `emu-bypass-dark.png`, `emu-vpn-dark.png`, `emu-apps-dark.png`, `emu-settings-dark.png`, `emu-cloud-dark.png`.
- **Light mode**: `emu-home-light.png` / `emu-home.png` (connected with live stats), `emu-bypass-light.png` / `emu-bypass.png`, `emu-vpn-light.png` / `emu-vpn.png`, `emu-apps-light.png` / `emu-apps.png`, `emu-settings-light.png`, `emu-cloud-light.png`.
- **Website (PC & Phone)**: `site-pc.png` (`1440×900`), `site-phone.png` (`390×844`).

### 4. Automated Tests & Website Audit
- **Gradle (`testDebugUnitTest`, `assembleDebug`, `lintDebug`)**: **PASS** (`86/86` unit & Robolectric tests passing across Light, Dark, 1.3×, and 1.6× font scales).
- **Ozvia Website (`site/`)**:
  - Updated `site/home-bypass.webp` and `site/isp.webp` from our verified polished Android 17 captures so the website preview no longer shows the old cut-off bottom stats or `"Record + Split"` jargon.
  - Copy verified honest across both EN and TR (explicitly states Bypass keeps your IP visible, neither mode makes you anonymous, Android 17 only, debug cert note).
  - `node --test site/release.test.mjs`: **6/6 PASS**.
  - Headless Edge CDP audit across `/` and `/privacy` at PC (`1440×900`) and mobile (`390×844`) widths: **0 px horizontal overflow**, **0 overlapping controls**, **10/10 local assets/APK HTTP 200**, GitHub Releases link **HTTP 200**, Bypass ↔ VPN interactive switch and EN ↔ TR language toggle verified on both widths.

---

## Half Done / Limitations

- **Physical phone (`R5GYC1NG5FR`) install**: Left untouched as instructed after earlier `INSTALL_FAILED_UPDATE_INCOMPATIBLE` (different debug keystore `ca43460e` on the existing phone install). Nothing on the phone was uninstalled or modified.
- **Windows Ozvia client**: Left untouched per instructions ("Android 17 only, and Windows 11 26H2 only for a later Windows version").

---

## Waiting for Teto

1. **Phone install & App ID**: Your phone (`R5GYC1NG5FR`) and package ID (`dev.ozvia.app`) were left untouched for your decision.
2. **Merge / Release / Deploy**: Pushed only to `polish/finish-v1` (never `main`). No release, website deploy, or merge was performed, and signing keys were never opened.
