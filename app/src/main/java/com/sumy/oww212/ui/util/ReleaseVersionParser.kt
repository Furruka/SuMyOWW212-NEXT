package com.sumy.oww212.ui.util

internal data class ReleaseAsset(
    val name: String,
    val downloadUrl: String,
)

internal data class ReleaseCandidate(
    val draft: Boolean,
    val changelog: String,
    val assets: List<ReleaseAsset>,
)

private val apkVersionPattern = Regex("""v(.+?)_([0-9]+)-.*[.]apk$""")

internal fun latestApkRelease(releases: Iterable<ReleaseCandidate>): LatestVersionInfo =
    releases.asSequence()
        .filterNot(ReleaseCandidate::draft)
        .flatMap { release ->
            release.assets.asSequence().mapNotNull { asset ->
                if (!asset.name.endsWith(".apk", ignoreCase = true)) return@mapNotNull null
                val match = apkVersionPattern.find(asset.name) ?: return@mapNotNull null
                val versionCode = match.groupValues[2].toIntOrNull() ?: return@mapNotNull null
                if (asset.downloadUrl.isBlank()) return@mapNotNull null
                LatestVersionInfo(versionCode, asset.downloadUrl, release.changelog)
            }
        }
        .maxByOrNull(LatestVersionInfo::versionCode)
        ?: LatestVersionInfo()
