# SuMyOWW212

SuMyOWW212 is an experimental Android application for the OPPO Watch 3 (OWW212). It combines a dual-style Miuix/Material interface with a device-specific temporary root workflow and basic superuser management.

> Status: device-specific research software. Use only on hardware and firmware covered by the project checks. A successful build does not prove that the root workflow is safe or compatible with every watch.

## Scope

The project targets OPPO Watch 3 software based on Android 11 and kernel 5.4.134. The application contains the device assets and scripts needed by its current workflow, including the CVE-2024-31317 bootstrap path and the DirtyFrag-derived payload path. Those components are sensitive, firmware-dependent, and must be validated on real hardware before a release is advertised.

The application provides:

- Miuix and Material interfaces with light, dark, and system color modes.
- Device and firmware preflight checks before a root attempt.
- Temporary root status, shell access, and per-application grant management.
- Local release-note rendering and GitHub Releases update checks.
- Explicit support boundaries for the permissions required by the workflow.

A reboot clears the temporary state. The project is not intended for Google Play distribution because it uses device-management and privileged permissions that require an out-of-band installation and activation process.

## Supported target

- Device: OPPO Watch 3, model OWW212.
- Android: 11-based firmware validated by the project checks.
- Kernel: 5.4.134 family, with the exact build checked at runtime.

Do not run the application on another device or firmware. The payload assets are not generic Android root tools.

## Build

The repository uses the Gradle Wrapper. Install JDK 21 and Android SDK Platform 37 with Build Tools 37.0.0, then run:

    ./gradlew :app:testDebugUnitTest :app:lintRelease
    ./gradlew :app:assembleRelease

The release APK is written to app/build/outputs/apk/release/. Release signing is configured through Gradle user properties; keep the keystore and passwords outside the repository. See docs/BUILDING.md.

## Security and permissions

The manifest declares MANAGE_EXTERNAL_STORAGE, QUERY_ALL_PACKAGES, WRITE_SECURE_SETTINGS, Shizuku provider access, and network permissions because the application needs them for its device-management workflow. These permissions are deliberately visible in the source and are not a substitute for a security review. See SECURITY.md for reporting guidance and docs/ARCHITECTURE.md for the trust boundaries.

## Repository layout

- app/src/main/java/com/sumy/oww212/: application and UI source.
- app/src/main/assets/: device-specific scripts, payload blocks, and bundled runtime assets.
- app/src/main/jniLibs/: native bootstrap libraries.
- translations/: source translation files kept for reference; only published locales are packaged.
- docs/: public build and architecture documentation.

Internal review notes, device dumps, logs, generated APKs, and local signing material are intentionally excluded from version control.

## Contributing

Read CONTRIBUTING.md before opening a pull request. Changes to payloads, native code, permissions, daemon authentication, or update endpoints require a clear test record and a security review.

## Credits and licensing

The UI is based on open-source Android UI work from KernelSU, Miuix, Jetpack Compose, and Material Design. Some visual components retain upstream attribution comments in the source. The device-specific DirtyFrag assets are attributed to LOkkl's OPPO Watch 3 project at https://github.com/lokkl-LZY/OPPOwatch3-pro-dfroot and are covered by the upstream MIT license recorded in THIRD_PARTY_NOTICES.md.

The project is distributed under the GNU General Public License v3.0. The device-specific DirtyFrag source attribution is covered by the upstream MIT license recorded in THIRD_PARTY_NOTICES.md. See LICENSE.

## Releases

Published builds and release notes are available from https://github.com/Furruka/SuMyOWW212-NEXT/releases.
