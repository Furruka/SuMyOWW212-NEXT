package com.sumy.oww212.ui.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReleaseVersionParserTest {
    @Test
    fun selectsHighestApkVersionAndAcceptsNextPrereleases() {
        val result = latestApkRelease(
            listOf(
                ReleaseCandidate(
                    draft = false,
                    changelog = "older release",
                    assets = listOf(
                        ReleaseAsset(
                            name = "SuMyOWW212_v2.1.0-NEXT_119-release.apk",
                            downloadUrl = "https://downloads.invalid/119.apk",
                        ),
                    ),
                ),
                ReleaseCandidate(
                    draft = false,
                    changelog = "current prerelease",
                    assets = listOf(
                        ReleaseAsset(
                            name = "SuMyOWW212_v2.2.0-NEXT_120-release.apk",
                            downloadUrl = "https://downloads.invalid/120.apk",
                        ),
                    ),
                ),
            ),
        )

        assertEquals(120, result.versionCode)
        assertEquals("https://downloads.invalid/120.apk", result.downloadUrl)
        assertEquals("current prerelease", result.changelog)
    }

    @Test
    fun ignoresDraftsAndNonApkAssets() {
        val result = latestApkRelease(
            listOf(
                ReleaseCandidate(
                    draft = true,
                    changelog = "draft",
                    assets = listOf(
                        ReleaseAsset("SuMyOWW212_v9.0.0_999-release.apk", "https://downloads.invalid/draft.apk"),
                    ),
                ),
                ReleaseCandidate(
                    draft = false,
                    changelog = "source only",
                    assets = listOf(ReleaseAsset("source.zip", "https://downloads.invalid/source.zip")),
                ),
            ),
        )

        assertEquals(0, result.versionCode)
        assertTrue(result.downloadUrl.isEmpty())
    }
}
