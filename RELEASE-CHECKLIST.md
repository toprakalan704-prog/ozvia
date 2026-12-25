# Ozvia 0.4 release checklist

## Status (21 Dec 2026)

Done in the repo: rename to `dev.ozvia.app` (0.4.0, versionCode 40), new icons and logo, merged theme, failure-count fix wired in, boot receiver not exported, release signing from environment only, CI on every push, draft-only release workflow, privacy policy corrected against the code.

Still open: **release key + GitHub secrets (sections 2 and 3 of SIGNING.md)**, device testing (section 5), and porting anything from 0.3.7 that isn't in the 0.3.1 source this repo was built from (DNS over TCP, local-network permission, Android 17 target).

---

# Original checklist (from the 0.3.7 APK audit)

Everything below comes from auditing `NexShield-Test-0.3.7.apk` plus the redesign. The items marked **must** come before anyone outside your family installs it.

## 1. Rename (must)

In `app/build.gradle.kts`:

```kotlin
android {
    namespace = "dev.ozvia.app"
    defaultConfig {
        applicationId = "dev.ozvia.app"
        versionCode = 40
        versionName = "0.4.0"
    }
}
```

- In Android Studio, right-click the `dev.nexshield.app` package › Refactor › Rename › `dev.ozvia.app`. Do the same for `NexShieldApplication` → `OzviaApplication`, `ShieldVpnService` → `OzviaVpnService`, `ShieldTileService` → `OzviaTileService`.
- Delete the old `app_name` string; `strings_brand.xml` from this kit replaces it.
- Replace the launcher icons with the files in `res/mipmap-anydpi-v26` and `res/drawable` from this kit. Delete the old `mipmap-*` PNGs so the old shield doesn't linger.
- Use `R.drawable.ic_stat_ozvia` for the notification small icon and the Quick Settings tile.
- Replace the shield on Home and the splash screen with `OzviaLogo()` / `OzviaMark()` (in `ui/OzviaMark.kt`).
- Search the whole project for "NexShield", "nexshield" and "Shield" and fix what's left.

Because the applicationId changes, Android treats Ozvia as a new app. Uninstall the NexShield test build first.

## 2. Sign it properly (must)

0.3.7 is signed with the **Android Debug** certificate. That means:

- IzzyOnDroid and Obtainium users see an unverifiable "Android Debug" signer.
- Every build from a different PC has a different key, so updates fail with "App not installed".
- People who check the certificate see "Android Debug", which looks unfinished.

Fix: follow `SIGNING.md` (new keystore, kept out of Git, used by the GitHub release workflow).

- Use a strong password and **back up the `.jks` file and both passwords somewhere safe**, outside the project folder (a USB stick plus a password manager). If you lose them, you can never update Ozvia under the same identity.
- Never commit the keystore to GitHub. Add `*.jks` and `keystore.properties` to `.gitignore`.
- Publish the certificate's SHA-256 fingerprint in the README (`apksigner verify --print-certs`).

## 3. Engine bugs

- **"Some requests failed" false alarm (must).** Wire in `engine/FailureClassifier.kt` as its header explains, then run `FailureClassifierTest`.
- **Placeholder DNS URL.** The APK contains `https://dns.example/dns-query`. If that's only placeholder text in the custom DNS field, it's fine. If it can ever be used as a real resolver, remove it: it would silently break DNS.
- **"Include only" with 0 apps** currently routes every app. Block that toggle until at least one app is chosen, or show "Pick at least one app".

## 4. Release build hygiene

```kotlin
buildTypes {
    release {
        isMinifyEnabled = true
        isShrinkResources = true
        proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
    }
}
```

- Make sure no `Log.d`/`Log.v` calls print hostnames or IPs in release builds. Strip them with R8 or wrap them in `if (BuildConfig.DEBUG)`.
- Keep `allowBackup="false"` and the data extraction rules. They're already right in 0.3.7.
- Already fine in 0.3.7, keep it that way: the VPN service is protected by `BIND_VPN_SERVICE`, the boot receiver isn't exported, and the app has no analytics or tracking libraries.

## 5. Test on the S25 FE before shipping

- [ ] Each preset changes behaviour (watch the activity log while switching)
- [ ] Block QUIC: YouTube still plays (it falls back to TCP)
- [ ] Kill switch + Start on boot after a real reboot
- [ ] Wi-Fi ↔ mobile data switch while connected
- [ ] Battery: an hour connected, then check Settings › Battery
- [ ] Home warning stays hidden during normal browsing and appears when you block a site on purpose

## 6. Publish (GitHub + Vercel, no Play Store)

- Push this project to a GitHub repo called `ozvia`. Public is best for trust; at minimum make the networking code public.
- Add the four signing secrets, then tag `v0.4.0`. `.github/workflows/release.yml` builds, signs and publishes the release with its SHA-256.
- The download site lives on Vercel (`site/`). After the first release, fill in `RELEASE` in `site/app.js` and redeploy.
- Tell people to install with **Obtainium** pointed at `https://github.com/toprakalan704-prog/ozvia-releases`: they get updates straight from the public releases, even if the source repo is private.
- Optional, later: submit to **IzzyOnDroid**. It picks up APKs from GitHub Releases and adds another independent place to get Ozvia.
- Check `PRIVACY.md` against the real code before going public, especially the DNS providers and the "Local network" permission reason. It has to be exactly true.
