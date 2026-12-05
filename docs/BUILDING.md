# Building and releasing

## Local build

Use JDK 21 and Android SDK Platform 37 with Build Tools 37.0.0:

    ./gradlew :app:testDebugUnitTest :app:lintRelease
    ./gradlew :app:assembleRelease

The output is under app/build/outputs/apk/release/. Without explicit signing properties, the APK signing plugin falls back to the local Android Debug key. This is suitable for local verification and CI, but it must not silently replace the certificate used by an existing installation.

## Signing

Copy the property names from sign.example.properties into the Gradle user properties file outside this repository:

    KEYSTORE_FILE=/absolute/path/to/release.jks
    KEYSTORE_PASSWORD=...
    KEY_ALIAS=release
    KEY_PASSWORD=...

Never commit a keystore, password, local.properties, or generated APK.

## Automated releases

The release workflow runs for tags starting with `v`. The tag must match `managerVersionName` in `build.gradle.kts`, for example `v2.2.3-NEXT` for version `2.2.3-NEXT`. Tags containing `-NEXT` are published as prereleases. Unit tests, Release lint, the Release build, and signing checks must all pass before any release assets are uploaded.

Configure these repository Actions secrets before pushing a release tag:

| Secret | Value |
| --- | --- |
| `RELEASE_KEYSTORE_BASE64` | Base64-encoded copy of the existing signing keystore |
| `RELEASE_KEYSTORE_PASSWORD` | Keystore password |
| `RELEASE_KEY_ALIAS` | Alias of the existing signing key |
| `RELEASE_KEY_PASSWORD` | Password of that key |

Use the original keystore associated with the installed `v2.2.1-NEXT` APK. The workflow restores it only to the runner's temporary directory, passes its passwords through environment variables, and removes the temporary keystore at the end. It fails if any signing secret is missing; it never generates a replacement key.

Both the keystore certificate and built APK must match the pinned SHA-256 certificate fingerprint from `v2.2.1-NEXT`:

```text
a390fce5ecde10821bbb4c8fc5a34948d963e5838ce1ebc592aefbb619cac9d5
```

This is the original Android Debug certificate used by the existing NEXT builds, not a production release certificate. Keeping the same certificate preserves in-place updates for those installations. A new production signing identity requires a planned migration; changing the pinned fingerprint alone does not make incompatible APKs upgrade-compatible. If the original keystore cannot be recovered, publishing must remain blocked until that migration is decided.

The already-published `v2.2.2-NEXT` APK was signed with a different, newly generated key and cannot cover an installation signed with the `v2.2.1-NEXT` key. A future APK using the pinned original certificate likewise cannot cover that `v2.2.2-NEXT` APK. Do not remove an existing installation to bypass this check without first backing up its data and understanding which settings and grants will be lost.

The workflow uploads the verified APK and `SHA256SUMS`. CI verification does not receive release signing secrets and does not publish its debug-signed build outputs.

## Release checklist

- Confirm the device and firmware support statement.
- Run unit tests, release lint, and the release build.
- Inspect the APK package name, version, permissions, and signing certificate.
- Confirm the certificate matches the installed version that this release is intended to upgrade.
- Verify the GitHub Releases endpoint and APK filename parser.
- Record real-device validation separately from build-only validation.
