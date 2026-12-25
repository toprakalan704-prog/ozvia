# Changelog

## 0.5.0 (in progress, not released)

- **New: VPN mode.** Connect to your own WireGuard server. Home has a Bypass / VPN switch and shows when the server last answered.
- **New: Your ISP.** Ozvia keeps one method per internet provider and switches when the network changes.
- New look: white, green, black and dark blue, with the Manrope and Inter fonts. Labels are larger and rows are tighter.
- The home cloud server now also works for Cutvia, with separate data for each app.
- New website in English and Turkish. Its privacy page is made from PRIVACY.md with `python3 scripts/privacy_page.py`.
- The WireGuard licences now ship inside the app.
- **Finder is reliable now.** It tries every site up to five times per method. Some filters block only part of the connections, and one lucky try used to read "Nothing blocked here".
- Home no longer cuts off the method and DNS names when the phone uses larger text.
- Finder is off while the VPN is on, because every method would look fine.
- The website download button installs the Android 17 APK from the public `ozvia-releases` repo.
- Home warns when Android Private DNS is set to a strict hostname.
- "Include only" with no apps picked no longer starts a tunnel that covers every app.

## 0.4.0 (in progress, not released)

- **Renamed to Ozvia** (package `dev.ozvia.app`). Android treats it as a new app; uninstall NexShield test builds first.
- New logo, launcher icon (with themed icon), notification and tile icons. The intro animation now closes the gap in the wall and draws the path through it.
- One UI-style palette: grey pages with flat white cards in light mode, true black in dark mode, one brand green everywhere. New components in `ui/OneUi.kt` for migrating screens.
- **Fixed:** "Some requests failed" appeared on Home after the first failure of any kind. Connections that the app itself cancelled, and IPv6 attempts on networks without IPv6, were counted as failures. They're now counted apart (`FailureClassifier`), and the warning only shows when at least 10 real failures make up over 25% of attempts.
- **New:** My cloud (optional). Save and restore settings on your own PCs, with Google, Microsoft or email sign-in. The server is in `/cloud`.
- **Fixed:** Android 17 blocked the home network (casting, printers, LAN games) while Ozvia was on. It now asks for local network access.
- The welcome screen no longer says ads are blocked by default. It's an option.
- **Fixed:** connections could stall when the phone corrected its clock, or when a server sent data first.
- **Fixed:** DNS over TCP now works. It used to be refused, so large DNS answers could fail. It goes through the same filters and encrypted DNS as normal lookups (`DnsTcpSocket`), without opening a port.
- DNS answers that are too big for the app that asked are marked as truncated, so the app retries over TCP. Plain DNS upstreams do the same.
- Home and the notification say "On" instead of "Protected": Ozvia doesn't hide your IP address or encrypt all traffic.
- A full flow table now counts as "dropped", not "failed".
- The boot receiver is no longer exported.
- Release builds are never signed with the debug key; they're signed with the real key from environment variables or left unsigned.
- CI builds and tests every push; tagged releases are created as drafts.

## 0.3.1 (NexShield)

- Android 17 (API 37) only: minSdk, targetSdk and compileSdk are all 37. Code paths for older versions were removed.
- Toolchain: AGP 9.5.3 with built-in Kotlin, Kotlin 2.5.0, Gradle 9.9.4, Compose BOM 2026.08.00, Robolectric 4.18.1.

## 0.3.0 (NexShield)

- **Fixed:** encrypted DNS (DoH/DoT) could fail its certificate check and leave apps with no internet once the shield was on. The hostname check is now built in.
- **Fixed:** an error on any background thread (TUN reader, relay, DNS, timers) could close the whole app. These errors are now caught, logged, and only close the affected connection.
- **Fixed:** the service no longer restarts itself in a crash loop (START_NOT_STICKY). Starting the foreground service and the tunnel is guarded, and failures show as an error on Home instead of a crash.
- The release build is not shrunk (no R8) until it has been checked on real phones.
- New look: graphite with one mint accent, four tabs (Home, Bypass, Apps, Settings). The activity log is under Settings.
