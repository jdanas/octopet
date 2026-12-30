# Octo-pet

A pet that lives on your GitHub contributions, for **iOS** and **Android**, built with **Kotlin Multiplatform** and **Compose Multiplatform**.

Your GitHub contributions hatch the egg and grow the pet. Commits earn XP, and your history unlocks badges.

## Features

- **GitHub sign-in.** You enter a short code on GitHub instead of pasting a token. The token is kept in the Keychain on iOS. On Android it is encrypted with the Android Keystore and left out of backups.
- **Demo mode.** Look around with sample data before connecting GitHub.
- **Mystery egg.** Each account gets one of 8 colors at sign-up. The pet grows through 5 stages (egg, sprout, hatchling, fledgling, elder) on the contributions you make after signing up.
- **A pet that reacts.** Tap it, pet it or wake it up. It eats new contributions and celebrates goals and level-ups.
- **Commit XP and levels.** Commits on default branches are scored by kind and size. Earned XP is saved per account and never goes down.
- **Goals and badges.** Track weekly contributions, streaks, and monthly PRs, issues and reviews. The 12 badges come from your whole GitHub history.

## Repository layout

```text
.
├── android/
│   ├── shared/      # Kotlin Multiplatform + Compose Multiplatform UI, data, fonts, and tests
│   └── app/         # Android host application (MainActivity + Android resources)
├── ios/             # SwiftUI wrapper and Xcode project hosting Shared.framework
├── prototype/       # Original interactive HTML/JSX design prototype
└── .github/         # CI workflow building and testing Android and iOS
```

## Getting started

### Prerequisites

- **Java 17+** (CI uses Temurin JDK 21; on macOS: `brew install openjdk@21`)
- **Android**: Android SDK (compileSdk 37.1, minSdk 26)
- **iOS**: macOS with Xcode 26 or 27 (see [ios/README.md](ios/README.md) for device installation steps)

### Android

Build the debug app and run the JVM unit tests:

```sh
cd android
./gradlew :app:assembleDebug :shared:testAndroidHostTest
```

Run the Android device tests (requires a running emulator or connected phone):

```sh
cd android
./gradlew :shared:connectedAndroidDeviceTest
```

In GitHub Actions, the `android` job builds and uploads an installable debug APK under `android-debug-apk` (kept for 14 days) on pull requests, pushes to `main`, and manual `workflow_dispatch` runs. The `android-device` job runs these tests on an Android emulator and uploads the launch and screen screenshots, test reports, and crash log under the `android-device` workflow artifact.

#### Release build for Google Play

Build a release APK and Android App Bundle with R8 shrinking enabled:

```sh
cd android
./gradlew :app:assembleRelease :app:bundleRelease
```

The outputs are `android/app/build/outputs/apk/release/app-release.apk` and `android/app/build/outputs/bundle/release/app-release.aab`.

Gradle chooses the release signing key in this order:

1. Environment variables `UPLOAD_KEYSTORE_FILE` and `UPLOAD_KEYSTORE_PASSWORD` (alias `upload`), used by CI. Set both variables or neither; setting only one fails the build.
2. Fallback `android/keystore.properties` for local signed builds:

   ```properties
   storeFile=/path/to/octopet-upload.jks
   storePassword=…
   keyAlias=upload
   keyPassword=…
   ```

3. Debug key when neither source is present, so pull request checks can build and install release outputs without secrets. Google Play refuses debug-signed uploads.

Do not commit keystores or `keystore.properties` files. `.gitignore` excludes `*.jks`, `*.keystore`, `*.p12`, `*.pfx`, and `keystore.properties`.

For Google Play uploads, run the **Android release** workflow (`.github/workflows/android-release.yml`) by hand from `main`. That workflow runs in the `play-internal` GitHub environment, decodes `UPLOAD_KEYSTORE_BASE64`, signs `:app:bundleRelease` with `UPLOAD_KEYSTORE_PASSWORD`, checks the bundle certificate against `UPLOAD_CERT_SHA256`, verifies 64-bit native library alignment, and uploads the AAB as a workflow artifact.

Before every Google Play upload, raise `appVersionCode` by 1 in `android/gradle.properties` in a pull request. Google Play never allows reusing a version code. `versionName` stays in `android/app/build.gradle.kts`.

### iOS

Run the shared Kotlin & Compose UI tests on the iOS Simulator:

```sh
cd android
./gradlew :shared:iosSimulatorArm64Test
```

Build the iOS app from the command line (simulator):

```sh
xcodebuild -project ios/Octopet.xcodeproj -scheme Octopet -configuration Debug \
  -destination 'generic/platform=iOS Simulator' -derivedDataPath ios/build build
```

For installing onto a physical iPhone via Xcode, see [ios/README.md](ios/README.md).

## Typography & licenses

The app bundles **Space Grotesk** and **JetBrains Mono** via Compose Multiplatform resources under `android/shared/src/commonMain/composeResources/font/`. Both typefaces are licensed under the SIL Open Font License 1.1; see `android/shared/licenses/`.
