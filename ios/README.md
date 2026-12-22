# Octopet for iPhone

The app is the Kotlin code in `android/shared`, shown through Compose Multiplatform. This folder
holds the small Swift wrapper and the Xcode project.

## Install it on your iPhone

You need a Mac with Xcode 26 or 27 and Java 17 or newer (`brew install openjdk@21`).

1. Open `ios/Octopet.xcodeproj` in Xcode.
2. Select the Octopet target, open **Signing & Capabilities** and choose your team. A free Apple
   Account works. If the bundle identifier is taken, change `com.jdanas.octopet` to something else.
3. Plug in the iPhone, pick it as the run destination and press Run. The first build downloads the
   Kotlin toolchain, so it takes several minutes.
4. The first time, the iPhone asks you to turn on Developer Mode (**Settings > Privacy & Security**)
   and to trust your certificate (**Settings > General > VPN & Device Management**).

With a free Apple Account the app stops opening after 7 days. Press Run again to renew it. Your pet
and sign-in are kept.
