// SPDX-License-Identifier: Apache-2.0

package gg.neighbor.musedive.storage

import android.content.Context
import gg.neighbor.musedive.AppPrefs
import gg.neighbor.musedive.core.command.AuditEntry
import gg.neighbor.musedive.core.command.AuditExporter
import gg.neighbor.musedive.core.command.AuditRetention
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Stores privacy-safe audit logs on device as JSON Lines with configurable retention (SPEC 4.5). */
@OptIn(ExperimentalCoroutinesApi::class)
class AuditLogStore(
    context: Context,
    private val prefs: AppPrefs,
    private val nowEpochMs: () -> Long = { System.currentTimeMillis() },
) {
    private val file = File(context.filesDir, FILE_NAME)
    private val lock = Any()
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    private val _entries = MutableStateFlow<List<AuditEntry>>(emptyList())
    val entries: StateFlow<List<AuditEntry>> = _entries.asStateFlow()

    init {
        reloadAndPrune()
    }

    fun append(entry: AuditEntry) {
        val pruned = synchronized(lock) {
            val retention = prefs.auditRetentionDays.value
            val next = AuditRetention.prune(listOf(entry) + _entries.value, nowEpochMs(), retention)
            _entries.value = next
            next
        }
        ioScope.launch { persist(pruned) }
    }

    fun reloadAndPrune() = synchronized(lock) {
        val loaded = if (file.exists()) {
            runCatching {
                file.readLines(Charsets.UTF_8).mapNotNull(AuditExporter::parseJsonLine)
            }.getOrDefault(emptyList())
        } else {
            emptyList()
        }
        val sorted = loaded.sortedByDescending { it.atEpochMs }
        val pruned = AuditRetention.prune(sorted, nowEpochMs(), prefs.auditRetentionDays.value)
        _entries.value = pruned
        if (pruned.size != loaded.size) persist(pruned)
    }

    fun clear() = synchronized(lock) {
        _entries.value = emptyList()
        runCatching { if (file.exists()) file.delete() }
    }

    fun exportJsonLines(): String = AuditExporter.toJsonLines(_entries.value)

    fun exportCsv(): String = AuditExporter.toCsv(_entries.value)

    private fun persist(list: List<AuditEntry>) = synchronized(lock) {
        runCatching {
            file.parentFile?.mkdirs()
            val content = AuditExporter.toJsonLines(list)
            file.writeText(content, Charsets.UTF_8)
        }
    }

    private companion object {
        const val FILE_NAME = "audit_log.jsonl"
    }
}
