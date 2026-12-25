# Ozvia

**Local · Private · Free.** An Android 17 app with two modes: **Bypass** gets you past DPI (deep packet inspection) filtering on the phone itself, and **VPN** connects to your own WireGuard server. Formerly NexShield.

There are no Ozvia servers, ads, payments or analytics. An account is optional and lives on [your own PC](cloud/README.md).

> Bypass doesn't hide your IP address and doesn't encrypt traffic beyond what apps already do. VPN mode encrypts your traffic up to the server **you** add; Ozvia doesn't sell or provide servers. Neither mode makes you anonymous.

## What it does

- **VPN mode.** Import a WireGuard `.conf` file or paste it. The official WireGuard engine runs inside Ozvia, so the tile, start on boot, Always-on and per-app rules all work with it. The config is encrypted with a key from Android's keystore. To use your own PC as the server, see [docs/HOME-VPN.md](docs/HOME-VPN.md).
- **Your ISP.** Filters differ per provider, so Ozvia keeps one method for each: pick your Wi-Fi's provider, and the mobile carrier is read from the SIM. It switches when your network does.
- **Local tunnel (Bypass).** Uses Android's `VpnService`, but nothing is sent to a remote server. Each TCP connection is re-opened from the phone and its first packets are reshaped so filters can't read them.
- **Desync methods.** Split, Disorder (low TTL), OOB, TLS record split, TLS record + split or Chunks, with the split at the SNI, an offset or the host. HTTP host tricks too.
- **Presets:** Balanced, Light, Strong, Chunks and DNS only.
- **Finder** tries each method against sites you list and picks the one that works best.
- **Encrypted DNS** (DoH or DoT) with Cloudflare, Quad9, Google, AdGuard (and Family), Mullvad (and ad-block), Cloudflare Family, or a custom server. Built-in providers are reached at known server IPs and their certificates are checked against the provider's hostname.
- **Blocking:** a built-in ad and tracker list, your own block and allow lists, and an option to block QUIC so apps fall back to TCP, where desync works.
- **Per-app rules:** tunnel every app except the ones you pick, or only the ones you pick.
- **UDP and IPv6 are relayed**, not dropped, so calls and games keep working.
- **Live dashboard**, Quick Settings tile, start on boot, Always-on VPN support, light and dark themes.
- **Local crash report**, shown on the next launch. Nothing is sent automatically.

## What it can't do

- In Bypass mode, get past blocks that drop traffic by IP address. VPN mode can, if your server isn't blocked.
- Run Bypass and VPN at the same time. Android allows one VPN.
- Work if Android's "Private DNS" overrides it. Set Private DNS to Off or Automatic.

## Requirements

Android 17 only (API 37).

## Install

The easiest way is [Obtainium](https://github.com/ImranR98/Obtainium): add `https://github.com/toprakalan704-prog/ozvia-releases` and you'll get updates straight from the public releases. You can also download the APK from [ozvia-releases](https://github.com/toprakalan704-prog/ozvia-releases/releases) or from [ozvia-vert.vercel.app](https://ozvia-vert.vercel.app). Source may be private; the APKs stay public on that releases repo.

### Verify the download

Each release lists the APK's SHA-256 and the signing certificate fingerprint. Check both:

```
sha256sum ozvia-<version>.apk
apksigner verify --print-certs ozvia-<version>.apk
```

Current Android 17 APK (`Ozvia-0.5.0.apk`):

- SHA-256: `3edf88fcf238b6b8d07eaa3b5a54684167b41f5716f36289d2e26ddfcc557efc`
- Signing certificate SHA-256: `95cd3fd82cca1975e7da47af05336682ee761c0e5260a717d02fd367cb384a1a` (Android Debug until the release keystore is configured)

## Build

```
./gradlew testDebugUnitTest assembleDebug
```

Release builds are only signed with the real key, via environment variables. See [SIGNING.md](SIGNING.md). `.github/workflows/ci.yml` builds and tests every push; `release.yml` makes a **draft** release when a `v*` tag is pushed.

## Privacy and security

[PRIVACY.md](PRIVACY.md) · [SECURITY.md](SECURITY.md) · [CHANGELOG.md](CHANGELOG.md)

## Made by

Toprak (Prime), Turkey.
