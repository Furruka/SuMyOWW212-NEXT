package com.sumy.oww212.root

import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** A remembered identity, not proof that the device-side grant was synchronized. */
data class GrantRecord(
    val uid: Int,
    val packageName: String,
    val grantedAt: Long = System.currentTimeMillis(),
)

data class AuditRecord(
    val id: Long,
    val timestamp: Long,
    val uid: Int,
    val packageName: String,
    val allowed: Boolean,
)

internal interface GrantBackend {
    fun readRecords(): List<GrantRecord>
    fun packagesForUid(uid: Int): Set<String>
    suspend fun writeDeviceGrants(records: List<GrantRecord>): Boolean
    fun saveRecords(records: List<GrantRecord>): Boolean
}

internal class GrantSyncException(message: String) : IllegalStateException(message)

/**
 * One transaction lock covers dialog grants, switches, and invalid-identity cleanup.
 * Storage is changed only after the device acknowledges the same policy. A failed
 * cleanup remains pending in storage and is retried by the next read/sync.
 *
 * This validates identities when the manager runs; the legacy UID-only root
 * transport is not an execution-time package identity/security boundary.
 */
internal class GrantCoordinator(private val nowMillis: () -> Long = System::currentTimeMillis) {
    private val lock = Mutex()

    suspend fun snapshot(backend: GrantBackend): Set<Int> = lock.withLock {
        val current = backend.readRecords()
        val valid = validRecords(backend, current)
        if (valid != current) commit(backend, current, valid)
        valid.mapTo(linkedSetOf()) { it.uid }
    }

    suspend fun synchronize(backend: GrantBackend): Set<Int> = lock.withLock {
        val current = backend.readRecords()
        val valid = validRecords(backend, current)
        commit(backend, current, valid)
        valid.mapTo(linkedSetOf()) { it.uid }
    }

    suspend fun setGranted(
        backend: GrantBackend,
        uid: Int,
        packageName: String,
        granted: Boolean,
    ): Boolean = lock.withLock {
        val current = backend.readRecords()
        val valid = validRecords(backend, current)
        if (granted && !matchesIdentity(backend, uid, packageName)) {
            // Still revoke stale records before rejecting a raced/uninstalled app.
            if (valid != current) commit(backend, current, valid)
            return@withLock false
        }
        val existing = valid.firstOrNull { it.uid == uid && it.packageName == packageName }
        val target = valid.filterNot { it.uid == uid }.toMutableList()
        if (granted) target += existing ?: GrantRecord(uid, packageName, nowMillis())
        commit(backend, current, target)
        true
    }

    private fun validRecords(backend: GrantBackend, records: List<GrantRecord>): List<GrantRecord> =
        records.filter { matchesIdentity(backend, it.uid, it.packageName) }.distinctBy { it.uid }

    private fun matchesIdentity(backend: GrantBackend, uid: Int, packageName: String): Boolean = when {
        !SuCallerPolicy.isEligible(uid) -> false
        uid == SuCallerPolicy.SHELL_UID -> packageName == SuCallerPolicy.SHELL_PACKAGE
        packageName.isBlank() -> false
        else -> packageName in backend.packagesForUid(uid)
    }

    private suspend fun commit(backend: GrantBackend, current: List<GrantRecord>, target: List<GrantRecord>) = withContext(NonCancellable) {
        // Once the bounded device write starts, finish persistence/rollback even
        // if the dialog or page coroutine is cancelled in the meantime.
        if (!backend.writeDeviceGrants(target)) {
            throw GrantSyncException("授权同步失败；设备端状态未确认，请重试。")
        }
        val saved = runCatching { backend.saveRecords(target) }.getOrDefault(false)
        if (!saved) {
            // SharedPreferences.commit() can publish an in-memory value before
            // reporting a disk failure, so restore storage as well as the device.
            val storageRestored = runCatching { backend.saveRecords(current) }.getOrDefault(false)
            // Never leave a newly allowed UID enabled after failing to remember
            // its identity. If validation itself fails, revoke rather than add
            // any unverified identity during rollback.
            val rollback = runCatching { validRecords(backend, current) }.getOrDefault(emptyList())
            val rolledBack = runCatching { backend.writeDeviceGrants(rollback) }.getOrDefault(false)
            throw GrantSyncException(when {
                !rolledBack -> "授权记录保存失败；设备端回滚未确认，请重试。"
                !storageRestored -> "授权记录保存失败；设备授权已回退，本地记录恢复未确认，请重试。"
                else -> "授权记录保存失败；已回退设备授权，请重试。"
            })
        }
    }
}
