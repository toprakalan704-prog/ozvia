# Ozvia Handoff (`polish/finish-v1`)

Branch: `polish/finish-v1` (branched cleanly from `main` @ `bb3e6a1`).  
Target platform: **Android 17 only** (`minSdk 37`, `compileSdk 37`, `targetSdk 37`).  
*(Note: Pre-existing uncommitted files on `step1/prep-and-fixes` were preserved losslessly in `git stash` as `stash@{0}: preserve-step1-prep-and-fixes-wip`; nothing was deleted.)*

---

## Done

Every screen was audited and finished without weakening any security, certificate, WireGuard, or DNS check:

- **Home (`HomeScreen.kt`)**:
  - Fixed bottom stat tiles (`Adjusted`, `Blocked`) being cut off by the bottom navigation bar — all 4 stat tiles now sit cleanly above the bottom bar at standard scale, at 1.3× big text, and even when the error action card is visible.
  - Added layered connect animation (spring scale press bounce, expanding emerald ripple wave on connect, smooth color transitions) and tactile haptics on tap and state transitions.
  - Replaced raw DPI jargon (`Record + Split`, `Reshaped`) with plain language (`Balanced`, `Adjusted`, `Same IP address`) while putting full technical details (exact packet method, DNS protocol, QUIC toggle, network profile, and honest privacy note) one tap away via the `ⓘ Details` pill or `Style` chip.
  - Added actionable error recovery controls (`Try again` + `Activity log`) when starting fails.
- **Apps (`AppsScreen.kt`)**:
  - Fixed the endless spinner by separating fast package metadata discovery from lazy per-row icon decoding (`AppsDirectoryCache` + `produceState`), wrapped in `runCatching` with explicit `Loading` / `Loaded` / `Error` states and a `Try again` action.
  - Replaced the bare loading spinner with pulsing skeleton rows (`SkeletonListRow`), added helpful empty/no-match `StateCard` actions (`Clear search` / `Show system apps` / `Refresh list`), and added a `"How per-app rules work"` guide card eliminating dead empty space.
- **VPN (`VpnScreen.kt`)**:
  - Eliminated empty space on the VPN screen with a clear 3-step `"How to set it up"` WireGuard guide and an honest `"Bypass vs VPN — honest facts"` comparison card.
  - Added loading state during `.conf` import and a dismissible error banner.
- **Account & Home Cloud (`CloudScreen.kt`, `Icons.kt`)**:
  - Added the official 4-color Google "G" vector mark (`BrandIcons.GoogleG`) on `Continue with Google` and the official 4-square Microsoft mark (`MicrosoftLogoIcon`) on `Continue with Microsoft`.
  - Added button loading indicators, styled status/error cards, and an informative empty state card.
- **First-Run Onboarding (`MainActivity.kt`)**:
  - Replaced the single static welcome page with a complete 3-step interactive setup (Step 1: Plain overview + Honest privacy note → Step 2: Optional Wi-Fi ISP chips, Encrypted DNS picker, and Ad & tracker blocking toggle → Step 3: Android VPN slot + Private DNS tips), with Skip/Back/Continue and step indicators.
- **Bypass, Logs, Settings & System Bars (`ShieldScreen.kt`, `MoreScreens.kt`, `Components.kt`, `Desync.kt`, `MainActivity.kt`)**:
  - Plain labels up front on Bypass & Auto-finder with technical details (`Record + Split`, `Disorder`, byte offsets, TTL, HTTP host tweaks) cleanly expandable one tap away.
  - Polished empty states on Logs (`StateCard`), tactile haptics across switches, segmented controls, cards, buttons, and bottom tabs, and explicit `SystemBarStyle` Dark/Light status-bar icon contrast sync.
  - Kept honest privacy copy everywhere: **Bypass does not hide your IP address, and neither Bypass nor VPN makes you anonymous.**
- **Test Fix (`CloudServerTest.kt`)**:
  - Fixed a pre-existing Windows JVM double-quote stripping bug in `CloudServerTest` by launching the local Node test server from a temporary `.mjs` file instead of `node -e`.

---

## Verification

- **Gradle (`testDebugUnitTest`, `assembleDebug`, `lintDebug`)**: **PASS** (`86/86` tests passing, including `AppFlowTest`, `CloudServerTest`, `EngineTest`, `DnsTcpTest`, `FinderTest`, `TcpRelayTest`, `VpnTest`, and `ScreensRenderTest` across normal, Light, Dark, 1.3×, and 1.6× font scales).
- **Android 17 Emulator (`android17_test`, API 37)**: Installed `app-debug.apk` cleanly and walked through all 3 onboarding steps, Home (Light & Dark), Bypass, VPN (Light & Dark), Apps (Light & Dark — loaded 20 installed apps immediately with real icons, zero spinner), and Settings with **zero crashes**. Real screenshots saved in `docs/screenshots/emu-*.png` alongside updated Robolectric screen renders in `docs/screens/`.
- **Physical Phone (`R5GYC1NG5FR`, Android 17)**:
  - `adb -s R5GYC1NG5FR install -r app/build/outputs/apk/debug/app-debug.apk` failed with `INSTALL_FAILED_UPDATE_INCOMPATIBLE` because the pre-existing `dev.ozvia.app` debug build on the phone was signed with a different debug keystore (`ca43460e`).
  - Stopped immediately — did **not** uninstall anything or touch anything else on the phone.

---

## Half Done / Limitations

- **Physical phone live tunnel smoke test**: Blocked only by the debug keystore signature mismatch on `R5GYC1NG5FR`.
- **Windows Ozvia client**: Left untouched per instructions ("Android 17 only, and Windows 11 26H2 only for a later Windows version").

---

## Waiting for Teto

1. **Phone debug install**: If you want to test this debug build on `R5GYC1NG5FR`, uninstall the previous debug install of `dev.ozvia.app` on the phone (or supply the matching keystore) and let me know so I can install and smoke-test Bypass/VPN live on hardware.
2. **Merge / Release**: Branch is pushed only to `polish/finish-v1` (never `main`). No release, deploy, merge, or `applicationId` change was performed.
