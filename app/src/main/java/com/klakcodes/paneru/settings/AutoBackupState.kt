package com.klakcodes.paneru.settings

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Automatic backups: the folder they go in (a tree Uri Paneru holds read and write permission on) and how
 * the last ones went. Times are epoch millis, 0 for never. Kept in ReadingStore.
 */
data class AutoBackupState(
    val folderUri: String? = null,
    val folderName: String? = null,
    /** The last backup written, automatic or "Back up now". */
    val lastBackupAt: Long = 0,
    /** What that backup held (see BackupFiles.fingerprint), so an unchanged library isn't backed up again. */
    val lastFingerprint: String? = null,
    /** The last scheduled run that found nothing new to back up. */
    val lastCheckedAt: Long = 0,
    val lastFailureAt: Long = 0,
    /** Why the last attempt failed, in words for the reader. */
    val lastFailure: String? = null,
    /** Failed attempts in a row. */
    val failures: Int = 0,
    /** The notification about failing backups has been shown for this run of failures. */
    val failureNotified: Boolean = false,
) {
    /** The last attempt failed (nothing has worked since). */
    val isFailing: Boolean get() = lastFailure != null && lastFailureAt >= lastBackupAt

    /** Failed attempts in a row before the one quiet notification. */
    val shouldNotify: Boolean get() = failures >= FAILURES_BEFORE_NOTIFYING && !failureNotified

    fun succeeded(at: Long, fingerprint: String) =
        copy(lastBackupAt = at, lastFingerprint = fingerprint, lastFailure = null, lastFailureAt = 0, failures = 0, failureNotified = false)

    fun failed(at: Long, why: String) = copy(lastFailureAt = at, lastFailure = why, failures = failures + 1)

    companion object {
        const val FAILURES_BEFORE_NOTIFYING = 3
    }
}

/** How the Settings screen describes automatic backups. Pure, so the wording is JVM-tested. */
object BackupStatusText {

    /** "today 09:12", "yesterday 21:40", "3 Dec 09:12", or "3 Dec 2025 09:12" for another year. */
    fun time(at: Long, now: Long, zone: ZoneId = ZoneId.systemDefault()): String {
        val then = Instant.ofEpochMilli(at).atZone(zone)
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val clock = then.format(DateTimeFormatter.ofPattern("HH:mm", Locale.UK))
        val day = then.toLocalDate()
        return when {
            day == today -> "today $clock"
            day == today.minusDays(1) -> "yesterday $clock"
            day.year == today.year -> "${day.format(DAY_MONTH)} $clock"
            else -> "${day.format(DAY_MONTH_YEAR)} $clock"
        }
    }

    /** The status lines under "Back up now". */
    fun describe(state: AutoBackupState, now: Long, zone: ZoneId = ZoneId.systemDefault()): List<String> = buildList {
        when {
            state.isFailing -> add("Couldn't back up: ${state.lastFailure}")
            state.lastBackupAt > 0 -> add("Last backup: ${time(state.lastBackupAt, now, zone)}")
            else -> add("No backups yet.")
        }
        if (state.isFailing && state.lastBackupAt > 0) add("Last good backup: ${time(state.lastBackupAt, now, zone)}")
        if (!state.isFailing && state.lastCheckedAt > state.lastBackupAt) {
            add("Checked ${time(state.lastCheckedAt, now, zone)}: nothing had changed.")
        }
    }

    private val DAY_MONTH = DateTimeFormatter.ofPattern("d MMM", Locale.UK)
    private val DAY_MONTH_YEAR = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.UK)
}
