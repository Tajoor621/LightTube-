# LightTube 1.0.0

<img src="docs/assets/lighttube-logo.png" alt="LightTube play and download logo" width="96" height="96">

LightTube includes an Android media utility in Kotlin and an [iOS media player and downloader](ios/README.md) in SwiftUI. This source package implements a subset of the master specification. See [feature status](docs/FEATURES.md) for the remaining acceptance criteria.

| Setting | Value |
|---|---|
| Production application ID | `com.lighttube.app` |
| Version | `1.0.0` (10000) |
| Android SDK | Minimum 21, target and compile 35 |
| Build | Gradle 8.11.1, Android Gradle Plugin 8.9.2, JDK 17 |
| Variants | `dev`, `beta`, `prod`; debug, internal and release |

## Brand assets

The full-color ribbon icon is used for the Android launcher, Home, Settings and iOS app icon. Android retains a simplified vector for themed icons, system splash and playback notifications.

[1024 × 1024 icon PNG](ios/Assets.xcassets/AppIcon.appiconset/Icon.png) · [512 × 512 logo PNG](docs/assets/lighttube-logo.png)

## Download and play

On Android, open a direct HTTPS media link and choose Download original file or Add to playlist. For offline playback, select each completed item in Downloads and choose Add to playlist. Open Playlist and choose Play all or select an entry to play from there, move it or remove it. The Media3 service handles playback while the screen is locked. Restart the playlist to apply edits. Removing a download also removes its saved offline playlist entry.

The [iOS instructions](ios/README.md) cover the corresponding controls and device test checklist. Each platform keeps one playlist on the device. Stream links can expire. Only download files you have permission to save.

## Android build

Install Android SDK Platform 35 and Build Tools 35.0.0, then run from the project root.

```sh
./gradlew :app:assembleDevDebug :app:lintDevDebug :app:assembleProdRelease
```

The same commands run in the **Verify LightTube** GitHub Actions workflow. A successful run attaches the debug APK under **Artifacts**. Use `gradlew.bat` on Windows. The production release uses R8 and resource shrinking. It is unsigned unless `LIGHTTUBE_RELEASE_KEYSTORE`, `LIGHTTUBE_RELEASE_STORE_PASSWORD`, `LIGHTTUBE_RELEASE_KEY_ALIAS` and `LIGHTTUBE_RELEASE_KEY_PASSWORD` are configured together. The internal build uses debug signing and an `.internal` suffix.

## Manifest components

| Feature | Component | Manifest module | Implementation |
|---|---|---|---|
| Application | `LightTubeApplication` | `:app` | AndroidX Multidex bootstrap and saved app-wide appearance |
| Home and utilities | `ExploreActivity` | `:app` | Launch surface and navigation |
| Launcher | `MainExploreAlias` | `:app` | Launcher alias for `ExploreActivity` |
| Link and media sharing | `DeepLinkActivity` | `:app` | Validates incoming HTTPS text and forwards granted media URIs |
| Playback | `VideoPlaybackActivity` | `:feature:player` | Media3 player controls and Android PiP |
| Background playback | `PlayerService` | `:feature:player` | Media3 session and media playback foreground service |
| Private vault | `VaultActivity` | `:feature:vault` | Credential gate, encrypted copies, search and preview |

AndroidX dependencies contribute their own manifest entries during merging. Open the app manifest's **Merged Manifest** view in Android Studio to inspect the result for a particular variant.

## Verification

The [Verify LightTube workflow](https://github.com/Tajoor621/LightTube-/actions/workflows/android.yml) checks the Android build and lint, publishes a signed debug APK, and runs device tests on Android 15, 16 and 17 emulator images. The tests cover launcher navigation, configuration recreation, direct-link routing and local audio playback. Physical devices, OEM-specific behaviour and additional features still require manual verification.

- [Features and acceptance status](docs/FEATURES.md)
- [Link routing](docs/DEEPLINKS.md)
- [Ads and telemetry](docs/ADS.md)
- [Platform and security decisions](docs/COMPLIANCE.md)
