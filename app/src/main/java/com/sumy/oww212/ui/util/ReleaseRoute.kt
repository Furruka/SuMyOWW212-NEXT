package com.sumy.oww212.ui.util

import java.net.URI

internal const val GITHUB_RELEASES_URL =
    "https://api.github.com/repos/Furruka/SuMyOWW212-NEXT/releases?per_page=20"
internal const val BACKUP_RELEASE_PROXY = "https://ghproxy.net/"

internal data class ReleaseRoute(val proxyPrefix: String = "") {
    val apiUrl: String get() = proxyPrefix + GITHUB_RELEASES_URL

    fun downloadUrl(original: String): String =
        if (proxyPrefix.isEmpty() || original.startsWith(proxyPrefix)) original
        else proxyPrefix + original
}

internal fun releaseRoutes(customProxy: String): List<ReleaseRoute> = buildList {
    normalizedProxyPrefix(customProxy)?.let { add(ReleaseRoute(it)) }
    add(ReleaseRoute())
    add(ReleaseRoute(BACKUP_RELEASE_PROXY))
}.distinct()

internal fun checkLatestRelease(
    customProxy: String,
    fetch: (String) -> LatestVersionInfo,
): LatestVersionInfo {
    var lastError = "检查更新失败"
    for (route in releaseRoutes(customProxy)) {
        val result = fetch(route.apiUrl)
        if (result.versionCode > 0) {
            // The APK must follow the route that actually worked, not the saved preference.
            return result.copy(downloadUrl = route.downloadUrl(result.downloadUrl))
        }
        if (!result.errorMessage.isNullOrBlank()) lastError = result.errorMessage
    }
    return LatestVersionInfo(errorMessage = lastError)
}

private fun normalizedProxyPrefix(value: String): String? {
    val trimmed = value.trim()
    val uri = runCatching { URI(trimmed) }.getOrNull() ?: return null
    if (!uri.scheme.equals("https", ignoreCase = true) || uri.host.isNullOrBlank() ||
        uri.rawUserInfo != null || uri.rawQuery != null || uri.rawFragment != null
    ) return null
    return trimmed.trimEnd('/') + "/"
}
