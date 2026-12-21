# Ozvia privacy policy

Last updated: [DATE]

Ozvia is an Android app made by Toprak ("Prime"), a solo developer in Turkey. This policy covers the Ozvia app only.

## The short version

Ozvia does not collect, store or send any of your data to me or to anyone else. There is no account, no server, no ads and no analytics.

## What Ozvia does with your traffic

Ozvia uses Android's VPN feature (`VpnService`) to handle your phone's internet traffic **on the phone itself**. It changes how the first packets of a connection are split, so that network filters can't read which site you're opening. The traffic then goes directly to the website or app server, the same as without Ozvia.

- Ozvia does **not** send your traffic through any server of mine.
- Ozvia does **not** hide your IP address, encrypt your traffic or make you anonymous. It is not a VPN service.
- Ozvia does **not** read the content of your connections. Most of it is encrypted (HTTPS), and Ozvia doesn't decrypt anything.

## DNS

To find a site's address, Ozvia sends DNS lookups over HTTPS to the provider you choose in Settings: Cloudflare (1.1.1.1), Google (dns.google) or Quad9 (dns.quad9.net). That provider sees which domain names you look up, as your normal DNS provider would. Their own privacy policies apply. You can change the provider at any time.

## Data kept on your phone

- Your settings (method, DNS choice, app list, toggles).
- An activity log of recent events, such as "connected" or "method changed". It stays on the phone, is never uploaded, and you can clear it in Settings.

Ozvia turns off Android backups (`allowBackup="false"`), so none of this is copied to cloud backups.

## Permissions and why

| Permission | Why |
|---|---|
| Internet, network state | To pass your traffic through and notice network changes |
| VPN (`BIND_VPN_SERVICE`) | Android's way to let Ozvia handle traffic on the phone |
| Foreground service, notifications | Keeps Ozvia running and shows live speed in the notification |
| Run at startup | Only if you turn on "Start on boot" |
| Local network | So devices on your Wi-Fi (printers, casting) keep working |

## Children

Ozvia collects nothing from anyone, including children.

## Changes

If this policy ever changes, the new version will be in the app and at https://ozvia-vert.vercel.app/privacy, with a new date at the top.

## Contact

[YOUR EMAIL]
