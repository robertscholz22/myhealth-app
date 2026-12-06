package com.myhealth.domain.backup

/** One file in an automatic-backup folder (Plan 08, Task 8.3). */
data class BackupFileEntry(
    val name: String,
    val modifiedAtMillis: Long,
)

/**
 * Pure KMP retention & overdue policy for automatic local backups (Plan 08, Task 8.3).
 * Only touches files strictly matching `myhealth-auto-*.json` so user files in the same folder
 * are never deleted.
 */
object AutoBackupRetention {

    const val PREFIX: String = "myhealth-auto-"
    const val SUFFIX: String = ".json"
    const val DEFAULT_KEEP_COUNT: Int = 4
    const val OVERDUE_DAYS: Long = 30L
    private const val DAY_MILLIS: Long = 86_400_000L

    fun isAutoBackupFile(name: String): Boolean =
        name.startsWith(PREFIX) && name.endsWith(SUFFIX) && name.length > PREFIX.length + SUFFIX.length

    fun fileNameForDay(isoDate: String): String = "$PREFIX$isoDate$SUFFIX"

    /** Returns the older auto-backup entries that exceed [keepCount], oldest first. Never touches non-MyHealth files. */
    fun filesToPrune(entries: List<BackupFileEntry>, keepCount: Int = DEFAULT_KEEP_COUNT): List<BackupFileEntry> {
        val safeKeep = keepCount.coerceAtLeast(1)
        val managed = entries
            .filter { isAutoBackupFile(it.name) }
            .sortedByDescending { it.modifiedAtMillis }
        if (managed.size <= safeKeep) return emptyList()
        return managed.drop(safeKeep).sortedBy { it.modifiedAtMillis }
    }

    fun isBackupOverdue(lastBackupAtMillis: Long?, nowMillis: Long, thresholdDays: Long = OVERDUE_DAYS): Boolean {
        if (lastBackupAtMillis == null || lastBackupAtMillis <= 0L) return true
        return (nowMillis - lastBackupAtMillis) > thresholdDays * DAY_MILLIS
    }
}
