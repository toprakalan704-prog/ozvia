# Signing Ozvia without putting secrets in Git

## 1. Make the release key (once)

In Android Studio: Build › Generate Signed App Bundle or APK › APK › Create new… Save it as `ozvia-release.jks` **outside** the project folder. Write down the keystore password, the alias and the key password.

Back up the `.jks` and the passwords in two places (for example a USB stick and a password manager). If you lose them, you can never ship an update that installs over the old app.

## 2. Tell Gradle to read the key from environment variables

In `app/build.gradle.kts`:

```kotlin
android {
    signingConfigs {
        create("release") {
            val ks = System.getenv("OZVIA_KEYSTORE")
            if (ks != null) {
                storeFile = file(ks)
                storePassword = System.getenv("OZVIA_KEYSTORE_PASS")
                keyAlias = System.getenv("OZVIA_KEY_ALIAS")
                keyPassword = System.getenv("OZVIA_KEY_PASS")
            }
        }
    }
    buildTypes {
        release {
            signingConfig = signingConfigs.getByName("release")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
}
```

On your PC, set those four variables before building, or keep building signed APKs from Android Studio's menu.

## 3. Let GitHub build releases

Add the four secrets listed at the top of `.github/workflows/release.yml`. After that, a release is just:

```
git tag v0.4.0
git push origin v0.4.0
```

GitHub builds the APK, runs the unit tests, signs it, and publishes a release with the APK, its SHA-256 and the certificate fingerprint. Obtainium users get the update automatically.

## 4. Update the website

The website reads the latest APK from `https://github.com/toprakalan704-prog/ozvia-releases`. After a public release is published there, redeploy the site if the fallback values in `site/app.js` should match. Keep `OZVIA_RELEASES_TOKEN` in this repo's Actions secrets so `release.yml` can publish the APK to that public repo.
