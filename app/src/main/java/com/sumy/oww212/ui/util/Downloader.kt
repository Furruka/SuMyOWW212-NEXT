package com.sumy.oww212.ui.util

import com.sumy.oww212.BuildConfig
import com.sumy.oww212.sumyApp
import okhttp3.Request

private const val GITHUB_API_URL = "https://api.github.com/repos/Furruka/SuMyOWW212-NEXT/releases?per_page=20"
private const val BACKUP_PROXY_PREFIX = "https://ghproxy.net/"

fun checkNewVersion(): LatestVersionInfo {
    if (!isNetworkAvailable(sumyApp)) return LatestVersionInfo(errorMessage = "网络不可用")

    val prefs = sumyApp.getSharedPreferences("settings", android.content.Context.MODE_PRIVATE)
    val customProxy = prefs.getString("update_proxy", "")?.trim().orEmpty()

    val targetUrls = buildList {
        if (customProxy.isNotBlank()) {
            val prefix = if (customProxy.endsWith("/")) customProxy else "$customProxy/"
            add(prefix + GITHUB_API_URL)
        }
        add(GITHUB_API_URL)
        if (customProxy != BACKUP_PROXY_PREFIX) {
            add(BACKUP_PROXY_PREFIX + GITHUB_API_URL)
        }
    }.distinct()

    var lastError = "检查更新失败"
    for (url in targetUrls) {
        val result = fetchReleases(url)
        if (result.versionCode > 0) {
            val finalDownloadUrl = if (url.startsWith(BACKUP_PROXY_PREFIX) && !result.downloadUrl.startsWith("http://127.0.0.1")) {
                BACKUP_PROXY_PREFIX + result.downloadUrl
            } else if (customProxy.isNotBlank() && !result.downloadUrl.startsWith(customProxy)) {
                val prefix = if (customProxy.endsWith("/")) customProxy else "$customProxy/"
                prefix + result.downloadUrl
            } else {
                result.downloadUrl
            }
            return result.copy(downloadUrl = finalDownloadUrl)
        }
        if (!result.errorMessage.isNullOrBlank()) {
            lastError = result.errorMessage
        }
    }
    return LatestVersionInfo(errorMessage = lastError)
}

private fun fetchReleases(url: String): LatestVersionInfo {
    val request = Request.Builder()
        .url(url)
        .header("User-Agent", "SuMyOWW212/${BuildConfig.VERSION_NAME}")
        .header("Accept", "application/vnd.github.v3+json")
        .build()

    return try {
        sumyApp.okhttpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                return LatestVersionInfo(errorMessage = "HTTP ${response.code}")
            }
            val body = response.body?.string() ?: return LatestVersionInfo(errorMessage = "响应为空")
            val releases = org.json.JSONArray(body)
            val candidates = buildList {
                for (i in 0 until releases.length()) {
                    val release = runCatching { releases.getJSONObject(i) }.getOrNull() ?: continue
                    val assets = runCatching { release.getJSONArray("assets") }.getOrNull() ?: continue
                    val releaseAssets = buildList {
                        for (j in 0 until assets.length()) {
                            val asset = runCatching { assets.getJSONObject(j) }.getOrNull() ?: continue
                            val name = runCatching { asset.getString("name") }.getOrNull() ?: continue
                            val downloadUrl = runCatching {
                                asset.getString("browser_download_url")
                            }.getOrNull() ?: continue
                            add(ReleaseAsset(name = name, downloadUrl = downloadUrl))
                        }
                    }
                    add(
                        ReleaseCandidate(
                            draft = release.optBoolean("draft", false),
                            changelog = release.optString("body"),
                            assets = releaseAssets,
                        ),
                    )
                }
            }
            latestApkRelease(candidates)
        }
    } catch (e: Exception) {
        LatestVersionInfo(errorMessage = e.message ?: "网络连接异常")
    }
}
