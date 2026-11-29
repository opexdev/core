package co.nilin.opex.eventlog.core.accounting

/** Latest known wallet owner level per uuid (SYSTEM, NATURAL, LEGAL, ...), learned from wallet movements. */
interface OwnerLevelReader {
    /** Upper-case level per uuid; uuids never seen in a movement are absent. */
    suspend fun levelsOf(uuids: Collection<String>): Map<String, String>

    companion object {
        const val UNKNOWN = "UNKNOWN"
    }
}
