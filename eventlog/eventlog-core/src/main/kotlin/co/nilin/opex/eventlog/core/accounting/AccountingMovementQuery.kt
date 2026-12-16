package co.nilin.opex.eventlog.core.accounting

import co.nilin.opex.eventlog.core.funding.FundingRecord
import co.nilin.opex.eventlog.core.swap.SwapRecord
import co.nilin.opex.eventlog.core.trade.RichTradeRecord
import java.math.BigDecimal
import java.math.MathContext
import java.nio.charset.StandardCharsets
import java.time.LocalDateTime
import java.util.Base64

/** Side of a movement seen from one party. */
enum class MovementSide { IN, OUT, INTERNAL }

/** RAW = every stored movement (paged). OPERATION = the de-duplicated operation feed (bounded, not paged). */
enum class MovementView { RAW, OPERATION }

/**
 * Optional filters for wallet movements. Every null/empty filter means "no restriction".
 * Time range: after from (exclusive) up to to (inclusive), compared with occurredAt as stored
 * (same convention as the wallet deposit history query).
 *
 * With [uuid]: rows where the user is sender or receiver (or the recorded user), and [sides]
 * is the side seen from that user (OUT = sender, IN = receiver, INTERNAL = both).
 * Without [uuid]: [sides] matches the stored side.
 */
data class AccountingMovementFilter(
    val from: LocalDateTime? = null,
    val to: LocalDateTime? = null,
    val uuid: String? = null,
    val sides: Set<MovementSide> = emptySet(),
    val types: Set<AccountingTransactionType> = emptySet(),
    val transferCategories: Set<String> = emptySet(),
    val currencies: Set<String> = emptySet(),
    val walletTypes: Set<String> = emptySet(),
    /** Wallet owner levels (e.g. SYSTEM, NATURAL, LEGAL), upper case; matches when either party has one of them. */
    val ownerLevels: Set<String> = emptySet(),
    val operationId: String? = null,
    val source: String? = null
) {
    init {
        require(from == null || to == null || from.isBefore(to)) { "from must be before to" }
    }
}

/** Keyset position: rows are ordered by (occurredAt, id) ascending. */
data class MovementCursor(val occurredAt: LocalDateTime, val id: Long) {
    fun encode(): String = Base64.getUrlEncoder().withoutPadding()
        .encodeToString("$occurredAt|$id".toByteArray(StandardCharsets.UTF_8))

    companion object {
        fun decode(value: String): MovementCursor {
            val decoded = try {
                String(Base64.getUrlDecoder().decode(value), StandardCharsets.UTF_8)
            } catch (ex: IllegalArgumentException) {
                throw IllegalArgumentException("Invalid cursor")
            }
            val parts = decoded.split("|")
            require(parts.size == 2) { "Invalid cursor" }
            return try {
                MovementCursor(LocalDateTime.parse(parts[0]), parts[1].toLong())
            } catch (ex: Exception) {
                throw IllegalArgumentException("Invalid cursor")
            }
        }
    }
}

data class AccountingMovement(
    /** Database id of the stored movement; null for derived OPERATION-view rows (trades, swaps). */
    val id: Long?,
    /** Side relative to the filter's uuid when given, otherwise the stored side. */
    val side: String?,
    val transaction: AccountingTransactionEvent,
    /** What the movement belongs to (trade side, swap rate, parent date); filled when the parent is known. */
    val detail: MovementDetail? = null
)

/**
 * Context of a movement taken from its parent operation (the trade, swap, deposit or withdrawal with the same
 * operationId).
 */
data class MovementDetail(
    /** BASE/QUOTE of the trade (TRADE and FEE movements) or SOURCE/DEST of the swap (SWAP movements). */
    val market: String? = null,
    /** TRADE settlement only: the matched price, in quote currency per one base unit. */
    val tradePrice: BigDecimal? = null,
    /** TRADE settlement only: BUY or SELL for the sender and for the receiver of this movement. */
    val senderTradeSide: String? = null,
    val receiverTradeSide: String? = null,
    /** SWAP only: the customer, and what the customer received per unit given (destination / source amount). */
    val swapCustomerUuid: String? = null,
    val swapRate: BigDecimal? = null,
    /** Trade time, swap time, or DONE time of the deposit/withdrawal; the movement's own time when there is no parent. */
    val parentDate: LocalDateTime
)

/**
 * Builds [MovementDetail] for a movement from its parent records (null when not found).
 * Trade side: whoever receives the base currency buys, whoever sends it sells (and the reverse for the quote leg).
 * Fees have no side.
 */
fun resolveMovementDetail(
    tx: AccountingTransactionEvent,
    trade: RichTradeRecord?,
    swap: SwapRecord?,
    fundingDone: FundingRecord?
): MovementDetail {
    var senderSide: String? = null
    var receiverSide: String? = null
    if (tx.type == AccountingTransactionType.TRADE && trade != null) {
        when (tx.asset.uppercase()) {
            trade.baseAsset.uppercase() -> { senderSide = "SELL"; receiverSide = "BUY" }
            trade.quoteAsset.uppercase() -> { senderSide = "BUY"; receiverSide = "SELL" }
        }
    }
    val swapRate = if (tx.type == AccountingTransactionType.SWAP && swap != null && swap.sourceAmount.signum() > 0)
        swap.destAmount.divide(swap.sourceAmount, MathContext.DECIMAL128) else null
    val parentDate = when {
        trade != null -> trade.tradeDateTime
        swap != null -> swap.createDate
        fundingDone != null -> fundingDone.completedAt ?: fundingDone.lifecycleTransitionAt ?: fundingDone.occurredAt
        else -> tx.occurredAt
    }
    val market = when {
        trade != null && (tx.type == AccountingTransactionType.TRADE || tx.type == AccountingTransactionType.FEE) ->
            "${trade.baseAsset.uppercase()}/${trade.quoteAsset.uppercase()}"
        swapRate != null -> "${swap!!.sourceAsset.uppercase()}/${swap.destAsset.uppercase()}"
        else -> null
    }
    return MovementDetail(
        market = market,
        tradePrice = if (tx.type == AccountingTransactionType.TRADE && trade != null) trade.matchedPrice else null,
        senderTradeSide = senderSide,
        receiverTradeSide = receiverSide,
        swapCustomerUuid = if (swapRate != null) swap!!.uuid else null,
        swapRate = swapRate,
        parentDate = parentDate
    )
}

data class AccountingMovementPage(
    val items: List<AccountingMovement>,
    val nextCursor: String?,
    /** True when the bounded OPERATION view hit its row cap. */
    val truncated: Boolean = false
)

data class AccountingMovementSummary(
    /** Start of the time bucket in the requested zone; null when no interval was requested. */
    val period: LocalDateTime?,
    val currency: String,
    val type: String,
    val side: String?,
    /** Owner levels of sender and receiver, upper case; UNKNOWN for movements logged before levels were captured. */
    val senderOwnerLevel: String,
    val receiverOwnerLevel: String,
    val count: Long,
    val totalAmount: BigDecimal
)

interface AccountingMovementReader {
    /** Rows strictly after [after] in (occurredAt, id) order, ascending, at most [limit]. */
    suspend fun findMovements(
        filter: AccountingMovementFilter,
        after: MovementCursor?,
        limit: Int
    ): List<AccountingMovement>

    /** Count and amount per period, currency, type and side for everything matching [filter]. */
    suspend fun summarize(filter: AccountingMovementFilter, bucket: SummaryBucket): List<AccountingMovementSummary>
}

/** Side of [tx] seen from [uuid]; the stored side when no user is given or the user is not a named party. */
fun resolveMovementSide(tx: AccountingTransactionEvent, uuid: String?): String? {
    if (uuid.isNullOrBlank()) return tx.side
    val isSender = tx.senderPartyId == uuid
    val isReceiver = tx.receiverPartyId == uuid
    return when {
        isSender && isReceiver -> MovementSide.INTERNAL.name
        isSender -> MovementSide.OUT.name
        isReceiver -> MovementSide.IN.name
        else -> tx.side
    }
}

/** In-memory version of the SQL filter; used for the OPERATION view. Must mirror MOVEMENT_FILTER in AccountingTransactionRepository. */
fun AccountingMovementFilter.matches(tx: AccountingTransactionEvent): Boolean {
    if (from != null && !tx.occurredAt.isAfter(from)) return false
    if (to != null && tx.occurredAt.isAfter(to)) return false
    if (!uuid.isNullOrBlank() &&
        tx.senderPartyId != uuid && tx.receiverPartyId != uuid && tx.userId != uuid
    ) return false
    if (sides.isNotEmpty() && sides.none { it.name == resolveMovementSide(tx, uuid) }) return false
    if (types.isNotEmpty() && tx.type !in types) return false
    if (transferCategories.isNotEmpty() && tx.transferCategory !in transferCategories) return false
    if (currencies.isNotEmpty() && tx.asset !in currencies && tx.destinationAsset !in currencies) return false
    if (walletTypes.isNotEmpty()) {
        val walletMatch = if (uuid.isNullOrBlank()) {
            tx.senderWalletType in walletTypes || tx.receiverWalletType in walletTypes
        } else {
            (tx.senderPartyId == uuid && tx.senderWalletType in walletTypes) ||
                (tx.receiverPartyId == uuid && tx.receiverWalletType in walletTypes)
        }
        if (!walletMatch) return false
    }
    if (ownerLevels.isNotEmpty() &&
        tx.senderOwnerLevel?.uppercase() !in ownerLevels && tx.receiverOwnerLevel?.uppercase() !in ownerLevels
    ) return false
    if (!operationId.isNullOrBlank() && tx.operationId != operationId) return false
    if (!source.isNullOrBlank() && tx.source != source) return false
    return true
}
