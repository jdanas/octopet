# Octo-pet

A GitHub contribution companion pet app for **iOS** and **Android**, built with **Kotlin Multiplatform** and **Compose Multiplatform**.

Push code, open pull requests, and keep your streak going to hatch your mystery egg, earn commit XP and levels, hit custom goals, and unlock achievements from your real GitHub history.

## Features

- **GitHub OAuth Device Flow** — sign in without pasting a personal access token; the token is stored in Keychain on iOS and encrypted with Android Keystore in a backup-excluded DataStore on Android.
- **Mystery-box pet & evolution** — each account rolls a deterministic color variant at sign-up and evolves across 5 stages (*Egg → Sprout → Hatchling → Fledgling → Elder*) based on post-signup contributions.
- **Interactive companion & celebrations** — tap, pet, or wake up your Octo-pet with physics-driven animations; it eats new contributions and celebrates reached goals and level-ups.
- **Commit XP & levels** — commits on default branches are scored by kind and size, saved in a persistent per-account ledger so earned XP never goes down.
- **Custom goals & real GitHub badges** — track weekly contributions, streaks, and monthly PRs, issues, and reviews alongside 12 achievements computed from your GitHub account history.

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
