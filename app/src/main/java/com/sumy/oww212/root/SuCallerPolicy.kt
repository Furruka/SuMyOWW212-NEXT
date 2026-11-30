package com.sumy.oww212.root

/** Caller eligibility is separate from the owner's explicit Root grant. */
internal object SuCallerPolicy {
    const val SHELL_UID = 2000
    const val SHELL_PACKAGE = "com.android.shell"
    const val SHELL_LABEL = "ADB Shell"

    fun isEligible(uid: Int): Boolean = uid == SHELL_UID || uid >= 10000

    fun acceptsRequest(uid: Int, ownerUid: Int?): Boolean =
        isEligible(uid) && ownerUid == uid
}
