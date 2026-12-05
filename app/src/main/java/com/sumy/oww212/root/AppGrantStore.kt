package com.sumy.oww212.root

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/** Persistence only. RootManager/GrantCoordinator owns validation and transactions. */
object AppGrantStore {

    private const val PREFS = "superuser"
    private const val KEY_UIDS = "granted_uids"
    private const val KEY_RECORDS_V2 = "grants_v2"

    private fun prefs(ctx: Context): SharedPreferences =
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Read records without mutating policy; migration is committed by the coordinator. */
    @Synchronized
    internal fun grantRecords(ctx: Context): List<GrantRecord> {
        val p = prefs(ctx)
        val json = p.getString(KEY_RECORDS_V2, null)
        if (json != null) {
            val records = runCatching {
                val array = JSONArray(json)
                buildList {
                    for (i in 0 until array.length()) {
                        val obj = array.getJSONObject(i)
                        val uid = obj.getInt("uid")
                        val pkg = obj.getString("packageName")
                        val time = obj.optLong("grantedAt", System.currentTimeMillis())
                        require(uid >= 0 && pkg.isNotBlank())
                        add(GrantRecord(uid, pkg, time))
                    }
                }
            }.getOrElse { throw GrantSyncException("授权记录无法读取；未覆盖原有记录。") }
            return records
        }

        // 旧格式迁移
        val legacyUids = p.getStringSet(KEY_UIDS, emptySet())
            ?.mapNotNull { it.toIntOrNull() }
            ?.toSet()
            ?: emptySet()

        if (legacyUids.isEmpty()) return emptyList()

        if (!RootManager.hasPackageListPermission(ctx) &&
            legacyUids.any { it != SuCallerPolicy.SHELL_UID && it != android.os.Process.myUid() }) {
            throw GrantSyncException("无法迁移授权记录；请先恢复应用列表权限。")
        }
        val pm = ctx.packageManager
        val migrated = legacyUids.map { uid ->
            val pkg = if (uid == SuCallerPolicy.SHELL_UID) {
                SuCallerPolicy.SHELL_PACKAGE
            } else {
                pm.getPackagesForUid(uid)?.firstOrNull()
            }
            // Retain an invalid sentinel until the coordinator acknowledges its
            // device-side removal; reading legacy preferences must not erase it.
            GrantRecord(uid, pkg.orEmpty())
        }
        return migrated
    }

    @Synchronized
    internal fun saveRecords(ctx: Context, records: List<GrantRecord>): Boolean {
        val array = JSONArray()
        records.forEach { r ->
            array.put(
                JSONObject()
                    .put("uid", r.uid)
                    .put("packageName", r.packageName)
                    .put("grantedAt", r.grantedAt)
            )
        }
        val uidsSet = records.map { it.uid.toString() }.toSet()
        return prefs(ctx).edit()
            .putString(KEY_RECORDS_V2, array.toString())
            .putStringSet(KEY_UIDS, uidsSet)
            .commit()
    }

}

/**
 * 授权审计日志存储。保留最近 50 条记录。
 */
object AppAuditStore {
    private const val PREFS = "superuser_audit"
    private const val KEY_LOGS = "audit_logs_v1"
    private const val MAX_LOGS = 50

    private fun prefs(ctx: Context): SharedPreferences =
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    @Synchronized
    fun record(ctx: Context, uid: Int, packageName: String, allowed: Boolean) {
        val list = recentRecords(ctx).toMutableList()
        val entry = AuditRecord(
            id = System.currentTimeMillis(),
            timestamp = System.currentTimeMillis(),
            uid = uid,
            packageName = packageName.ifBlank { "UID $uid" },
            allowed = allowed,
        )
        list.add(0, entry)
        val trimmed = if (list.size > MAX_LOGS) list.take(MAX_LOGS) else list
        val array = JSONArray()
        trimmed.forEach { item ->
            array.put(
                JSONObject()
                    .put("id", item.id)
                    .put("timestamp", item.timestamp)
                    .put("uid", item.uid)
                    .put("packageName", item.packageName)
                    .put("allowed", item.allowed)
            )
        }
        prefs(ctx).edit().putString(KEY_LOGS, array.toString()).apply()
    }

    @Synchronized
    fun recentRecords(ctx: Context): List<AuditRecord> {
        val json = prefs(ctx).getString(KEY_LOGS, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(json)
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    add(
                        AuditRecord(
                            id = obj.optLong("id", 0L),
                            timestamp = obj.optLong("timestamp", 0L),
                            uid = obj.optInt("uid", -1),
                            packageName = obj.optString("packageName"),
                            allowed = obj.optBoolean("allowed", false),
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    @Synchronized
    fun clear(ctx: Context) {
        prefs(ctx).edit().remove(KEY_LOGS).apply()
    }
}
