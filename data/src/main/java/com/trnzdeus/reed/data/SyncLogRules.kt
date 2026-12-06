package com.trnzdeus.reed.data

/**
 * W10 (docs/plan-sync-reports.md): the rules of sync problem reports and the detailed sync log, kept apart from the
 * database so they can be tested on the Mac.
 */

/** What the reader chose in the report panel. */
enum class SyncReportChoice(val code: String, val label: String) {
    AHEAD("ahead", "HIGHLIGHT AHEAD"),
    BEHIND("behind", "HIGHLIGHT BEHIND"),
    WRONG_TEXT("wrong_text", "WRONG TEXT"),
    OTHER("other", "SOMETHING ELSE");

    companion object {
        fun of(code: String): SyncReportChoice = entries.firstOrNull { it.code == code } ?: OTHER
    }
}

/** A report's status (shown in Settings in mono). TRYING = the fix on the phone hasn't ended yet. */
enum class SyncReportStatus(val code: String, val label: String) {
    TRYING("trying", "TRYING A FIX"),
    FIXED("fixed", "FIXED ON PHONE"),
    STILL_WRONG("still_wrong", "STILL WRONG"),
    EXPORTED("exported", "EXPORTED");

    companion object {
        fun of(code: String): SyncReportStatus = entries.firstOrNull { it.code == code } ?: STILL_WRONG
    }
}

/** How a fix on the phone ended. */
enum class SyncReportOutcome(val code: String) {
    /** The chapter was re-paired and/or re-synced and something changed. */
    CHANGED("changed"),
    /** Re-listening changed nothing and the re-sync gave the same timings. */
    NOTHING("nothing"),
    /** The chapter couldn't be re-synced (no audio, a failure). */
    FAILED("failed"),
}

/** The steps a fix can try, in order (saved comma-separated in the report's "tried"). */
enum class SyncFixStep(val code: String) { LISTEN("listen"), REPAIR("repair"), RESYNC("resync"), TAP("tap") }

/** The kinds of detailed log entries (design.md "Detailed logging"). */
enum class SyncLogKind(val code: String) {
    PAIRING("pairing"),
    STATUS("status"),
    JUMP("jump"),
    CHAPTER_TAP("chapter_tap"),
    CORRECTION("correction"),
    PLAYBACK("playback"),
    OUTPUT("output"),
    VERSIONS("versions"),
    FIX("fix"),
    TIMING("timing"),
    LOGGING("logging"),
}

/**
 * One detailed log entry: a kind and named NUMBERS only. The type has no place for text, so no book text can get into
 * the log (keys are fixed names in Reed's code, checked by [KEY]).
 */
class SyncLogEvent(val kind: SyncLogKind, values: Map<String, Number?>) {
    val values: Map<String, Number> = values.filterValues { it != null }.mapValues { it.value!! }

    init {
        for (k in this.values.keys) require(KEY.matches(k)) { "log keys are short code names, not text: $k" }
    }

    /** "key=value;key=value", in the order given. Whole numbers without a decimal point. */
    fun encode(): String = values.entries.joinToString(";") { (k, v) -> "$k=${number(v)}" }

    companion object {
        val KEY = Regex("[a-z][a-z0-9_]{0,23}")

        fun of(kind: SyncLogKind, vararg values: Pair<String, Number?>) = SyncLogEvent(kind, linkedMapOf(*values))

        private fun number(v: Number): String = when (v) {
            is Float, is Double -> {
                val d = v.toDouble()
                if (d.isNaN() || d.isInfinite()) "0" else if (d == Math.rint(d) && kotlin.math.abs(d) < 1e15) d.toLong().toString()
                else String.format(java.util.Locale.ROOT, "%.4f", d).trimEnd('0').trimEnd('.')
            }
            else -> v.toLong().toString()
        }

        /** Reads [encode]'s text back (for the export and the tests). */
        fun decode(data: String): Map<String, Double> =
            if (data.isEmpty()) emptyMap()
            else data.split(';').associate { part -> part.substringBefore('=') to part.substringAfter('=').toDouble() }
    }
}

object SyncLogRules {
    /** Detailed logging turns itself off after this long. */
    const val LOGGING_DAYS = 14
    const val LOGGING_MS = LOGGING_DAYS * 24L * 60 * 60 * 1000

    /** At most this much log per book; the oldest entries go first. */
    const val CAP_BYTES = 20L * 1024 * 1024

    /** When over the cap, drop the oldest entries until the log is down to this share of it. */
    const val TRIM_TO = 0.9

    /** About how much room one entry takes in the database (row overhead + its text). */
    fun entryBytes(kind: String, data: String): Int = 48 + kind.length + data.length

    /** Is logging on at [now] for a switch ending at [untilMs]? */
    fun isOn(untilMs: Long?, now: Long): Boolean = untilMs != null && now < untilMs

    /**
     * Which of the oldest entries to drop: [oldest] = (id, bytes) from the oldest on, [total] = the book's log size now.
     * Returns the last id to delete (everything up to it goes), or null when nothing needs to go.
     */
    fun trimUpTo(oldest: List<Pair<Long, Int>>, total: Long, cap: Long = CAP_BYTES, trimTo: Double = TRIM_TO): Long? {
        if (total <= cap) return null
        val target = (cap * trimTo).toLong()
        var left = total
        var last: Long? = null
        for ((id, bytes) in oldest) {
            if (left <= target) break
            left -= bytes
            last = id
        }
        return last
    }

    /** How a fix ended: something changed (re-paired, or starts moved), nothing changed, or the re-sync failed. */
    fun outcomeOf(repaired: Boolean, startsMoved: Int?, resyncFailed: Boolean): SyncReportOutcome = when {
        repaired || (startsMoved ?: 0) > 0 -> SyncReportOutcome.CHANGED
        resyncFailed -> SyncReportOutcome.FAILED
        else -> SyncReportOutcome.NOTHING
    }

    /** What the toast at the end of a fix offers (design.md "Try a fix" step 4–5). */
    enum class FixToast { OFFER_TAP, OFFER_STILL_WRONG, NOTHING_TO_FIX, FAILED }

    fun toastFor(choice: SyncReportChoice, outcome: SyncReportOutcome): FixToast = when (outcome) {
        SyncReportOutcome.CHANGED ->
            if (choice == SyncReportChoice.AHEAD || choice == SyncReportChoice.BEHIND) FixToast.OFFER_TAP else FixToast.OFFER_STILL_WRONG
        SyncReportOutcome.NOTHING -> FixToast.NOTHING_TO_FIX
        SyncReportOutcome.FAILED -> FixToast.FAILED
    }

    /** The status after the fix's toast: no tap = fixed; "Still wrong" or nothing to fix = still wrong. */
    fun statusAfterFix(outcome: SyncReportOutcome, stillWrongTapped: Boolean): SyncReportStatus = when {
        stillWrongTapped -> SyncReportStatus.STILL_WRONG
        outcome == SyncReportOutcome.CHANGED -> SyncReportStatus.FIXED
        else -> SyncReportStatus.STILL_WRONG
    }

    /** After an export: every exported report is EXPORTED, except those fixed on the phone. */
    fun statusAfterExport(status: SyncReportStatus): SyncReportStatus =
        if (status == SyncReportStatus.FIXED) SyncReportStatus.FIXED else SyncReportStatus.EXPORTED

    /** The export's file name for a day ("2026-12-06"). */
    fun exportName(day: String): String = "reed-sync-reports-$day.zip"

    /** How many starts moved by more than [thresholdMs] between two syncs of a chapter (by sentence). */
    fun startsMoved(before: Map<Long, Long>, after: Map<Long, Long>, thresholdMs: Long = 50): Int =
        (before.keys + after.keys).count { key ->
            val b = before[key]; val a = after[key]
            b == null || a == null || kotlin.math.abs(a - b) > thresholdMs
        }
}
