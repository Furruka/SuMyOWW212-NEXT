# Architecture and trust boundaries

## Application layers

- ui/: Miuix and Material interfaces and view models.
- data/: local settings storage.
- permission/: Android permission and system-setting state.
- root/: shell transports, root status, grants, and device-specific escalation.
- assets/ and jniLibs/: device-specific runtime material used by the escalation path.

## Trust boundaries

The application accepts release-note content from GitHub and renders it in a constrained WebView. External navigation is opened outside the WebView, and remote resources are limited to GitHub hosts and a bounded response size.

The root workflow crosses several privileged boundaries: Android permissions, Shizuku or the local shell channel, native bootstrap libraries, bundled scripts, and a device-specific daemon. Changes in any of these areas need security review and real-device validation.

Settings and grant state are stored locally. Automatic Android backup is disabled so privileged state is not copied to another device.

## Support boundary

The runtime checks the target model, firmware, kernel, battery, memory, and existing hook state before attempting the device-specific path. These checks reduce accidental misuse; they do not prove that a device is safe or that the workflow will succeed.
