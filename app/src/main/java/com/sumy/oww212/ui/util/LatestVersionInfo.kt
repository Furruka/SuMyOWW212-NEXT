package com.sumy.oww212.ui.util

data class LatestVersionInfo(
    val versionCode: Int = 0,
    val downloadUrl: String = "",
    val changelog: String = "",
    val errorMessage: String? = null,
)
