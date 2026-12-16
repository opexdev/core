package co.nilin.opex.eventlog.core.accounting

import java.time.ZoneId

/** Time bucket size for summaries. Larger periods (Jalali week/month/year) are rolled up from DAY by the caller. */
enum class SummaryInterval(val sqlUnit: String) {
    HOUR("hour"),
    DAY("day")
}

/**
 * How summary rows are grouped in time. Without [interval] there is a single bucket (period = null).
 * Buckets start at hour/day boundaries in [zone] (default Asia/Tehran), so a Tehran day is not split at UTC midnight.
 */
data class SummaryBucket(
    val interval: SummaryInterval? = null,
    val zone: ZoneId = ZoneId.of("Asia/Tehran")
)
