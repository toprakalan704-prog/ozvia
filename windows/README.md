# Ozvia for Windows (0.1.0, test build)

Opens Roblox and Roblox Studio on networks that cut connections by site name. One file, no installer,
no driver, no admin rights, no account. It is not a VPN: the IP address stays the same.

## How it works
1. **Encrypted DNS** (Cloudflare, Google, then Quad9) finds the real address.
2. A small proxy on `127.0.0.1` cuts the first message inside the site's name. The server reads the same message; certificates are never touched.
3. **Studio** is started with `HTTPS_PROXY` pointing at that proxy. Local addresses stay direct, so Rojo and Studio plugin servers keep working.
4. **Browsers** (optional, needed for sign-in) get a Windows proxy script for `roblox.com`, `rbxcdn.com` and `rbx.com` only. It is removed on quit, and at the next start after a crash. If another program already set a proxy, Ozvia leaves it alone.

On start it tests six Roblox addresses three times each, first without help, then with each method, and says so when only a VPN can help.
Game traffic (UDP) is direct and not changed.

`Ozvia.exe --studio` turns it on and opens Studio in one go. Studio must be closed first: a Studio opened any other way does not use Ozvia.

## Build and test
`./build.sh` writes `dist/Ozvia.exe`. No packages are downloaded; it uses Go's standard library only.
`os_windows_test.go` changes the current user's proxy script for a moment, so run `go test .` on Windows only when no other proxy is in use.
The icon file `ozvia_windows_amd64.syso` comes from `res/` (`windres -O coff -o ../ozvia_windows_amd64.syso ozvia.rc`).

## Not done
- First real run on 29 Dec 2026 in Turkey: Roblox addresses opened with splitting on and Studio loaded a place. The laptop may have been on phone USB tethering, so the home Wi-Fi still needs its own test. Other providers, long sessions and game traffic are not tested yet.
- Not signed, so SmartScreen warns. No tray icon, no updates, no VPN mode, no other sites.
