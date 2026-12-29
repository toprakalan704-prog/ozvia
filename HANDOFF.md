# Ozvia Handoff (`polish/finish-v1`)

Branch: `polish/finish-v1` (branched cleanly from `main` @ `bb3e6a1`).  
Target platform: **Android 17 only** (`minSdk 37`, `compileSdk 37`, `targetSdk 37`; Windows 11 26H2 reserved for a later version).  
*(Note: Pre-existing uncommitted files on `step1/prep-and-fixes` were preserved losslessly in `git stash` as `stash@{0}: preserve-step1-prep-and-fixes-wip`; nothing was deleted.)*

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
- **DPI Main-Label Split Fix & Default Auto-finder Sites (`Desync.kt`, `Settings.kt`, `EngineTest.kt`, `FinderTest.kt`)**:
  - Ported `mainLabel` from `claude/ozvia-windows:windows/engine/desync.go` so TLS SNI (`SNI_MIDDLE`, `SNI_START`, `TLS_RECORD_SPLIT` second TCP cut) and HTTP `Host` splits cut inside the registrable main label rather than the middle of the full hostname (so `clientsettingscdn.roblox.com` splits inside `roblox` instead of leaving `roblox.com` intact, and 2-letter ccTLDs like `.com.tr` and `.co.uk` split inside the site name).
  - Added `roblox.com` to default Auto-finder test sites (`Settings.probeSites`).
  - Ported `mainLabel` + split-inside-main-label tests for long/short/ccTLD/HTTP hostnames (`EngineTest.kt`) and added a default `probeSites` test (`FinderTest.kt`).
- **Test Fix (`CloudServerTest.kt`)**:
  - Fixed a pre-existing Windows JVM double-quote stripping bug in `CloudServerTest` by launching the local Node test server from a temporary `.mjs` file instead of `node -e`.

---

## Visible Button & Feature Audit (Zero Fake Features)

Every visible button, toggle, tab, and dialog across Home, Bypass, DNS, Blocking, VPN, Apps, Settings, Activity Log, Account & Home Cloud, and Onboarding was audited against `OzviaVpnService.kt` and the ViewModel:
- **Zero unimplemented or placeholder buttons found**: every control is wired to real persisted settings, live `OzviaVpnService` TUN rebuilds (`appliedSignature` live reconfiguration for per-app rules, DNS, blocking, and bypass methods), real WireGuard `.conf` import/clipboard validation, real Auto-finder probing, or real Home Cloud server checks.

---

## Real Running-App Proof & Verification

### 1. Screen Recording (`docs/video/`)
- **Ozvia on Android 17 emulator** ([docs/video/ozvia-android-demo.mp4](docs/video/ozvia-android-demo.mp4)): **`66.0s`** (`8.05 MB`, `540×1200` H.264) — live capture in Ozvia's own navy/emerald identity showing fresh 3-step Onboarding (picking Türk Telekom + enabling Ad & tracker blocking), Connect (`Bypass is on`, `tun0` verified UP), **opening `https://example.com` and `iana.org` live in Chrome while connected with the VPN key active**, returning to Home showing live throughput (`↓ 483 KB/s` spike, `Data: 517.1 KB`, `Active: 5`, `Adjusted: 4`, `Blocked: 19`), Apps tab, Bypass tab, VPN tab, Settings, and clean Disconnect (`Bypass is off`).

### 2. Real Live Network Traffic Proof (ON vs OFF on Android 17)
- **While Ozvia Bypass is ON**:
  - Kernel TUN interface verified active via `ip addr show tun0`: `tun0: <POINTOPOINT,UP,LOWER_UP> mtu 1500` with `inet 10.111.222.1/30` and `inet6 fd6e:7368::1/126`.
  - Opened `https://example.com` in Chrome while `tun0` was up → loaded cleanly and captured visually in [docs/screenshots/emu-site-through-ozvia.png](docs/screenshots/emu-site-through-ozvia.png) (Android VPN key icon + Ozvia shield active in the status bar above `example.com`).
  - `/proc/net/dev` verified real packet & byte counters incrementing across `tun0` during the Chrome request (jumped from `1,459 B RX / 2,050 B TX` to `3,741 B RX / 14,254 B TX`).
  - Ozvia Home UI live counters verified incrementing on both Dark (`↓ 483 KB/s`, `Data: 517.1 KB`, `Active: 5`, `Adjusted: 4`, `Blocked: 19`) and Light (`Data: 44.0 KB`, `Active: 2`, `Adjusted: 2`, `Blocked: 17`) with live speed graph spikes.
- **After Ozvia Disconnect (OFF)**:
  - `ip addr show tun0` confirmed clean teardown (`Device "tun0" does not exist.`).
  - Opened `https://www.iana.org/help/example-domains` in Chrome + `ping example.com` (`0%` packet loss, `14.4 ms`) → normal internet access worked immediately with Ozvia off.

### 3. Full-Size Dark & Light Screenshots (`docs/screenshots/`)
- **Live Site Open Proof**: `emu-site-through-ozvia.png` (Chrome displaying `https://example.com` with Android VPN key + Ozvia shield active).
- **Onboarding**: `emu-welcome-step1.png`, `emu-welcome-step2.png`, `emu-welcome-step3.png`.
- **Dark mode (all connected)**: `emu-home-dark.png` (`↓ 483 KB/s`, `517.1 KB`, `Adjusted: 4`, `Blocked: 19`), `emu-bypass-dark.png`, `emu-vpn-dark.png`, `emu-apps-dark.png`, `emu-settings-dark.png`, `emu-cloud-dark.png`.
- **Light mode (all connected)**: `emu-home-light.png` / `emu-home.png` (`Data: 44.0 KB`, `Adjusted: 2`, `Blocked: 17`), `emu-bypass-light.png` / `emu-bypass.png`, `emu-vpn-light.png` / `emu-vpn.png`, `emu-apps-light.png` / `emu-apps.png`, `emu-settings-light.png`, `emu-cloud-light.png`.
- **Website (PC & Phone)**: `site-pc.png` (`1440×900`), `site-phone.png` (`390×844`).

### 4. Automated Tests & Website Audit
- **Long & Short Hostname Check on Android 17 (`emulator-5554`)**:
  - Verified fresh default Auto-finder sites display `youtube.com`, `discord.com`, `roblox.com`, `wikipedia.org`, `twitter.com`.
  - With Ozvia Bypass (`Balanced` / `Record + Split`, `tun0` UP on `10.111.222.1/30`), verified both short (`example.com`, `x.com`, `t.co`, `roblox.com`) and long/multi-part TLD (`clientsettingscdn.roblox.com/v2/settings/application/PCDesktopClient`, `www.roblox.com`, `www.bbc.co.uk`, `www.hurriyet.com.tr`, `en.wikipedia.org`, `www.iana.org`) hostnames open in Chrome (`20.5 MB` RX / `1.5 MB` TX across `tun0`, `298` adjusted connections, `0` problems logged, and `TCP clientsettingscdn.roblox.com:443 · tls record split` recorded in Activity log).
- **Gradle (`testDebugUnitTest`, `assembleDebug`, `lintDebug`)**: **PASS** (`90/90` unit & Robolectric tests passing across Light, Dark, 1.3×, and 1.6× font scales; `lintDebug` 0 errors).
- **Ozvia Website (`site/`)**:
  - Updated `site/home-bypass.webp` and `site/isp.webp` from our verified polished Android 17 captures so the website preview no longer shows the old cut-off bottom stats or `"Record + Split"` jargon.
  - Copy verified honest across both EN and TR (explicitly states Bypass keeps your IP visible, neither mode makes you anonymous, Android 17 only, debug cert note).
  - `node --test site/release.test.mjs`: **6/6 PASS**.
  - Headless Edge CDP audit across `/` and `/privacy` at PC (`1440×900`) and mobile (`390×844`) widths: **0 px horizontal overflow**, **0 overlapping controls**, **10/10 local assets/APK HTTP 200**, GitHub Releases link **HTTP 200**, Bypass ↔ VPN interactive switch and EN ↔ TR language toggle verified on both widths.

---

## Half Done / Limitations

- **Physical phone (`R5GYC1NG5FR`, `SM_S731B`)**:
  - Recorded old build (`dev.ozvia.app`, `0.5.0`, `versionCode=50`, `CN=Android Debug`, SHA-256 `95cd3fd82cca1975e7da47af05336682ee761c0e5260a717d02fd367cb384a1a`), uninstalled ONLY that package per Teto's approval, and installed the new debug build (`0.5.0`, `versionCode=50`, SHA-256 `e2b0b4884716231001e35e6c3e4439642298230434813f5fc1852421ce0e6dcd`).
  - The phone screen was asleep/locked and then disconnected from ADB before Ozvia could be opened on the unlocked screen for real phone screenshots. Nothing else on the phone was opened, modified, or uninstalled.
- **Windows Ozvia client**: Left untouched per instructions ("Android 17 only, and Windows 11 26H2 only for a later Windows version").

---

## Waiting for Teto

1. **Unlocked phone screenshots**: Both new debug builds are installed on `R5GYC1NG5FR`; plug the phone back in unlocked if you want me to open Ozvia on-device, capture real phone screenshots, and verify live hardware traffic.
2. **Merge / Release / Deploy / App ID**: Pushed only to `polish/finish-v1` (never `main`). No release, website deploy, merge, or `applicationId` change (`dev.ozvia.app`) was performed, and signing keys were never opened.
