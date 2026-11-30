# Contributing

Thank you for helping improve SuMyOWW212. Please keep changes focused and explain the device and firmware context for every behavior change.

## Before opening a pull request

- Read the project scope and security boundaries in README.md and SECURITY.md.
- Run ./gradlew :app:testDebugUnitTest :app:lintRelease.
- If Android behavior changed, include the device model, firmware build, Android version, and whether the check was run on a real watch or only in a build environment.
- Do not attach private logs, device dumps, signing material, or generated APKs.

## Changes involving root or native code

Payloads, native libraries, daemon authentication, shell transport, permissions, update endpoints, and bundled APKs require extra review. Describe the trust boundary, the failure mode, and how the change was checked. Do not include a user's private identifiers or credentials in an issue or pull request.

## Pull requests

Use a clear title, keep unrelated formatting changes out of the diff, and update public documentation when behavior or support boundaries change. Maintainers may request a device-level reproduction before merging changes that affect the root workflow.
