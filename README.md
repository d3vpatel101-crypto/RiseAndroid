# RiseAndroid

Offline-first Android habit tracker built with Kotlin, Jetpack Compose, Room, WorkManager and an App Widget.

## Build

- JDK 17
- Android SDK Platform 35 and Build Tools 35.0.0
- Run `./gradlew assembleDebug` (Windows: `gradlew.bat assembleDebug`).

The checked-in `gradlew` scripts bootstrap the pinned Gradle 8.11.1 distribution from the official Gradle distribution host when it is not already cached. The Android CI workflow installs the SDK, builds the debug APK, uploads it as an Actions artifact, and publishes it to GitHub Releases when a `v*` tag is pushed.
