package com.sumy.oww212.root

/** Only atomically published requests are actionable; never consume req.*.tmp. */
internal object SuRequestFiles {
    private val publishedName = Regex("req[.][0-9]+[.][0-9]+[.][0-9]+")
    fun isPublished(name: String?): Boolean = name != null && publishedName.matches(name)
}
