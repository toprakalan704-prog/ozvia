# Home Cloud

Your own optional cloud for **Ozvia** and **Cutvia**. It runs on your PC and laptop and works for people you invite.
Ozvia saves its settings here. Cutvia saves projects: the edits and file names, never the videos.
Both apps work fully without it. It never carries anyone's internet traffic; for that, see [HOME-VPN](../docs/HOME-VPN.md).

1. Double-click `start.bat`. The first run makes `config.json`.
2. Put your email and your friends' emails in `invited`, and fill in at least one sign-in:
   - Google: an OAuth **Web application** client in Google Cloud Console, with redirect URI `https://YOUR-ADDRESS/auth/google/callback`
   - Microsoft: an app registration for **personal Microsoft accounts only** (platform: Web), with redirect URI `https://YOUR-ADDRESS/auth/microsoft/callback`
   - Email: a Resend key and a sender address on a domain you verified there
3. Start it again. Copy the same `config.json` to the second PC, so one login works on both.
4. Set `publicUrl` to that PC's own tunnel address (this is the one line that differs per PC, so add both redirect URIs).
5. Make it reachable: install Tailscale, sign in, then open `share.bat` while the server is on. It shows your public address. Close that window to turn the address off. A Cloudflare Tunnel to `http://127.0.0.1:8787` works too. Don't open a router port.

6. Optional: `always-on.bat` starts both when you sign in to Windows and stops the PC from sleeping while it's plugged in. `always-off.bat` undoes it.

`config.json` and `data/` are private and ignored by Git. Never share them.

Tests: `node --test`

In the apps, enter the address of each PC, sign in, then save or restore:

- Ozvia: Settings > Account and home cloud
- Cutvia Mobile: the account card on Home
- Cutvia Studio: Help > Account and home cloud. On the server PC itself, `http://127.0.0.1:8787` works too.

Each PC shows up under its Windows name. The two apps never see each other's data.
