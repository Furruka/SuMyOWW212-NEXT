# Building and releasing

## Local build

Use JDK 21 and Android SDK Platform 37 with Build Tools 37.0.0:

    ./gradlew :app:testDebugUnitTest :app:lintRelease
    ./gradlew :app:assembleRelease

The output is under app/build/outputs/apk/release/. The build does not produce a release signature unless signing properties are supplied through the Gradle user configuration.

## Signing

Copy the property names from sign.example.properties into the Gradle user properties file outside this repository:

    KEYSTORE_FILE=/absolute/path/to/release.jks
    KEYSTORE_PASSWORD=...
    KEY_ALIAS=release
    KEY_PASSWORD=...

Never commit a keystore, password, local.properties, or generated APK.

## Release checklist

- Confirm the device and firmware support statement.
- Run unit tests, release lint, and the release build.
- Inspect the APK package name, version, permissions, and signing certificate.
- Verify the GitHub Releases endpoint and APK filename parser.
- Record real-device validation separately from build-only validation.
