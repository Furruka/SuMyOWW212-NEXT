package com.sumy.oww212.ui.util

import com.sumy.oww212.sumyApp
import okhttp3.Request

fun checkNewVersion(): LatestVersionInfo {
    if (!isNetworkAvailable(sumyApp)) return LatestVersionInfo()
    val url = "https://api.github.com/repos/Furruka/SuMyOWW212-NEXT/releases?per_page=20"
    val defaultValue = LatestVersionInfo()
    runCatching {
        sumyApp.okhttpClient.newCall(Request.Builder().url(url).build()).execute()
            .use { response ->
                if (!response.isSuccessful) return defaultValue
                val body = response.body?.string() ?: return defaultValue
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
                return latestApkRelease(candidates)
            }
    }
    return defaultValue
}
