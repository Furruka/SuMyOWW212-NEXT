package com.sumy.oww212.ui.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReleaseRouteTest {
    private val mirror = "https://mirror.ghproxy.com/"
    private val apkUrl = "https://github.com/Furruka/SuMyOWW212-NEXT/releases/download/v2.2.2-NEXT/app.apk"
    private val release = LatestVersionInfo(122, apkUrl, "release notes")

    @Test
    fun failedCustomMirrorFallsBackToDirectDownload() {
        val attempted = mutableListOf<String>()
        val result = checkLatestRelease(mirror) { url ->
            attempted += url
            if (url == GITHUB_RELEASES_URL) release
            else LatestVersionInfo(errorMessage = "unreachable mirror")
        }

        assertEquals(listOf(mirror + GITHUB_RELEASES_URL, GITHUB_RELEASES_URL), attempted)
        assertEquals(apkUrl, result.downloadUrl)
        assertEquals(release, result)
    }

    @Test
    fun successfulCustomMirrorAlsoRoutesTheDownload() {
        val result = checkLatestRelease(mirror) { release }
        assertEquals(mirror + apkUrl, result.downloadUrl)
        assertEquals(release.versionCode, result.versionCode)
        assertEquals(release.changelog, result.changelog)
        assertNull(result.errorMessage)
    }

    @Test
    fun failedCustomAndDirectRequestsUseBackupForTheDownload() {
        val attempted = mutableListOf<String>()
        val result = checkLatestRelease(mirror) { url ->
            attempted += url
            if (url.startsWith(BACKUP_RELEASE_PROXY)) release
            else LatestVersionInfo(errorMessage = "connection failed")
        }

        assertEquals(3, attempted.size)
        assertEquals(BACKUP_RELEASE_PROXY + apkUrl, result.downloadUrl)
    }

    @Test
    fun normalizesCustomProxyAndDoesNotRetryTheSameRoute() {
        assertEquals(
            listOf(ReleaseRoute(BACKUP_RELEASE_PROXY), ReleaseRoute()),
            releaseRoutes(" https://ghproxy.net "),
        )
        assertEquals(mirror, releaseRoutes(mirror.trimEnd('/')).first().proxyPrefix)
    }

    @Test
    fun malformedSavedProxyDoesNotPreventDirectChecks() {
        for (proxy in listOf("", "bad proxy", "http://mirror.invalid", "https://mirror.invalid/?query=x")) {
            assertEquals(ReleaseRoute(), releaseRoutes(proxy).first())
        }
    }

    @Test
    fun keepsAnAlreadyProxiedDownloadUrlUnchanged() {
        val result = checkLatestRelease(mirror) { release.copy(downloadUrl = mirror + apkUrl) }
        assertEquals(mirror + apkUrl, result.downloadUrl)
    }

    @Test
    fun returnsTheLastFailureWhenEveryRouteFails() {
        val result = checkLatestRelease(mirror) { url -> LatestVersionInfo(errorMessage = url) }
        assertEquals(0, result.versionCode)
        assertEquals("", result.downloadUrl)
        assertEquals(BACKUP_RELEASE_PROXY + GITHUB_RELEASES_URL, result.errorMessage)
    }
}
