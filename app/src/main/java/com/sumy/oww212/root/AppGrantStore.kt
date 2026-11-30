package com.sumy.oww212.root

import android.content.Context
import android.content.SharedPreferences

/**
 * 超级用户授权表：记录哪些应用的 uid 被允许通过 su 通道拿到 root。
 *
 * 存在 App 私有 SharedPreferences 里，随 App 卸载/清除数据一起消失。
 * 将来接上 su 转发器时，把这里的 uid 集合同步成设备侧白名单即可
 * （r.sh 那类脚本只认 uid，不认包名）。
 */
object AppGrantStore {

    private const val PREFS = "superuser"
    private const val KEY_UIDS = "granted_uids"

    private fun prefs(ctx: Context): SharedPreferences =
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** 已授权的 uid 集合。 */
    fun grantedUids(ctx: Context): Set<Int> =
        prefs(ctx).getStringSet(KEY_UIDS, emptySet())
            ?.mapNotNull { it.toIntOrNull() }
            ?.toSet()
            ?: emptySet()

    fun isGranted(ctx: Context, uid: Int): Boolean = uid in grantedUids(ctx)

    fun setGranted(ctx: Context, uid: Int, granted: Boolean) {
        val cur = grantedUids(ctx).toMutableSet()
        if (granted) cur.add(uid) else cur.remove(uid)
        replaceGrants(ctx, cur)
    }

    fun replaceGrants(ctx: Context, uids: Set<Int>) {
        prefs(ctx).edit()
            .putStringSet(KEY_UIDS, uids.map { it.toString() }.toSet())
            .apply()
    }
}
