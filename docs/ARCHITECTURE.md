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

The manager serializes grant changes and stale-identity cleanup, checks the remembered package against the current UID mapping, and requires device acknowledgment before reporting a policy update as successful. A failed synchronization keeps the remembered state for retry and surfaces an unconfirmed-state error. This is a manager-side consistency check, not an execution-time package boundary: the legacy privileged transport and device grants still operate on UIDs. Cleanup happens when the manager reads or changes policy, so it does not eliminate UID-reuse windows while the manager is inactive or turn the legacy channel into application isolation.

## Support boundary

The runtime checks the target model, firmware, kernel, battery, memory, and existing hook state before attempting the device-specific path. These checks reduce accidental misuse; they do not prove that a device is safe or that the workflow will succeed.

OWW212 may use the CVE shell bootstrap. OWW211 uses Shizuku and rejects legacy uid2000 TCP
fallbacks; a post-escalation TCP connection must verify uid0. Both paths retain the matching A.142
firmware and kernel checks. The hidden-API setting guard synchronously journals the original value,
checks every write, and restores in a non-cancellable finally block. Recovery is attempted on app
startup, but cannot execute while the process is dead or guarantee boot after power loss. See
[recovery instructions](RECOVERY.md) for the authorized-ADB repair path.
