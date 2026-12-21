# Ozvia

**Local · Private · Free.** An Android app that gets you past network filters (DPI), entirely on your phone.

Ozvia changes how the first packets of each connection are split so that filters can't read which site you're opening. There's no server, no account, no ads and no analytics, and your traffic never goes through anyone else's computer.

> Ozvia is **not** a VPN service. It doesn't hide your IP address or make you anonymous. Android shows a key icon only because Ozvia uses Android's local VPN feature.

## Features

- **Find what works here:** tests each method against the sites you choose and picks the one that works on your network.
- **Presets:** Balanced, Light and more, each with a plain-language description.
- **Per-app control:** include only some apps, or exclude some.
- **Encrypted DNS:** Cloudflare, Google or Quad9 over HTTPS.
- **Live speed** in the notification, a Quick Settings tile, and start on boot.
- One UI-style design, light and dark.

## Requirements

Android 17 or later.

## Privacy

See [PRIVACY.md](PRIVACY.md). In short: nothing leaves your phone except your normal traffic and the DNS lookups you choose.

## Verify the download

Every release lists the APK's SHA-256 checksum and signing certificate fingerprint. Before installing, check that they match:

```
sha256sum ozvia-<version>.apk
apksigner verify --print-certs ozvia-<version>.apk
```

Signing certificate SHA-256: `[PASTE YOUR RELEASE CERT FINGERPRINT]`

## Reporting a security problem

See [SECURITY.md](SECURITY.md).

## Made by

Toprak (Prime), Turkey.
