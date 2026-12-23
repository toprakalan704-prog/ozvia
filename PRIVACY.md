# Ozvia privacy policy

Last updated: 23 December 2026

Ozvia is an Android app made by Toprak ("Prime"), a solo developer in Turkey. This policy covers the Ozvia app only.

## The short version

Ozvia does not collect, store or send any of your data to me or to anyone else. No account is needed, and there are no ads and no analytics. VPN mode and the home cloud are optional, use servers **you** choose, and are off until you set them up.

## What Ozvia does with your traffic

### Bypass mode

Ozvia uses Android's VPN feature (`VpnService`) to handle your phone's internet traffic **on the phone itself**. It changes how the first packets of a connection are split, so that network filters can't read which site you're opening. The traffic then goes directly to the website or app server, the same as without Ozvia.

- Bypass does **not** send your traffic through any server.
- Bypass does **not** hide your IP address, encrypt your traffic or make you anonymous.
- Ozvia does **not** read the content of your connections. Most of it is encrypted (HTTPS), and Ozvia doesn't decrypt anything.

### VPN mode

If you add a WireGuard configuration and choose VPN, your traffic is encrypted and sent to the server named in that file. I don't run any such server and can't see that traffic. Whoever runs the server can see which addresses you connect to, and their own privacy policy applies. DNS lookups go to the DNS server named in the file.

## DNS

To find a site's address in Bypass mode, Ozvia sends DNS lookups to the provider you choose in the app: Cloudflare, Quad9, Google, AdGuard, Mullvad, Cloudflare Family, or a custom server you enter. Encrypted DNS (DoH or DoT) is the default; plain DNS is only used if you pick it. That provider sees which domain names you look up, as your normal DNS provider would, and their own privacy policy applies. You can change it at any time.

## Other requests the app makes itself

- **Finder**, only when you tap Run: a TLS handshake and an HTTP `HEAD` request to each site in your own list, to see which method works on your network.
- **Account and home cloud**, only if you set it up: your Ozvia settings, including the ISP names you picked, and your email go to the server addresses you enter. Google, Microsoft or an email code is used to sign in. Whoever runs that server can see the settings you save there, including your app list and block lists. You can delete them in the app. Your internet traffic and your VPN configuration never go through it.
- Nothing else: no update checks, no telemetry, no crash uploads.

## Data kept on your phone

- Your settings (method, DNS choice, app list, ISP names, toggles). The mobile carrier's name is read from the SIM to pick the right method; it isn't sent anywhere unless you save your settings to your home cloud.
- Your VPN configuration, if you add one. It holds a private key, so it is encrypted with a key kept in Android's keystore.
- An activity log of recent events, such as "connected" or "method changed". It stays on the phone, is never uploaded, and you can clear it in Settings. A DNS query log exists but is off unless you turn it on.
- If the app crashes, a crash report is saved on the phone. Home shows it on the next launch; you can share it yourself or dismiss it. Nothing is sent automatically.

Ozvia turns off Android backups (`allowBackup="false"`), so none of this is copied to cloud backups.

## Permissions and why

| Permission | Why |
|---|---|
| Local network | So casting, printers and other devices at home keep working while Ozvia is on |
| Internet, network state | To pass your traffic through and notice network changes |
| VPN (`BIND_VPN_SERVICE`) | Android's way to let Ozvia handle traffic, in both modes |
| Foreground service, notifications | Keeps Ozvia running and shows live speed in the notification |
| Run at startup | Only if you turn on "Start on boot" |

## Children

Ozvia collects nothing from anyone, including children.

## Changes

If this policy ever changes, the new version will be in the app and at https://ozvia-vert.vercel.app/privacy, with a new date at the top.

## Contact

Contact details will be added with the first release.
