# Ozvia

**Local · Private · Free.** An Android app that gets you past DPI (deep packet inspection) filtering, entirely on your phone. Formerly NexShield.

There is no Ozvia server, no account, no ads, no payments and no analytics. Your traffic never goes through anyone else's computer.

> Ozvia is **not** a VPN service. It doesn't hide your IP address or location and doesn't encrypt traffic beyond what apps already do. Android shows a key icon only because Ozvia uses Android's local VPN feature.

## What it does

- **Local tunnel.** Uses Android's `VpnService`, but nothing is sent to a remote server. Each TCP connection is re-opened from the phone and its first packets are reshaped so filters can't read them.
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

- Get past blocks that drop traffic by IP address.
- Work if Android's "Private DNS" overrides it. Set Private DNS to Off or Automatic.

## Requirements

Android 17 only (API 37).

## Install

The easiest way is [Obtainium](https://github.com/ImranR98/Obtainium): add this repository's link and you'll get updates straight from the releases. You can also download the APK from Releases or from [ozvia-vert.vercel.app](https://ozvia-vert.vercel.app).

### Verify the download

Each release lists the APK's SHA-256 and the signing certificate fingerprint. Check both:

```
sha256sum ozvia-<version>.apk
apksigner verify --print-certs ozvia-<version>.apk
```

Signing certificate SHA-256: `published with the first release`

## Build

```
./gradlew testDebugUnitTest assembleDebug
```

Release builds are only signed with the real key, via environment variables. See [SIGNING.md](SIGNING.md). `.github/workflows/ci.yml` builds and tests every push; `release.yml` makes a **draft** release when a `v*` tag is pushed.

## Privacy and security

[PRIVACY.md](PRIVACY.md) · [SECURITY.md](SECURITY.md) · [CHANGELOG.md](CHANGELOG.md)

## Made by

Toprak (Prime), Turkey.
