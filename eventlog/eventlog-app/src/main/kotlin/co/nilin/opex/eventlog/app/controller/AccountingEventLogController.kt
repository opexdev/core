package co.nilin.opex.eventlog.app.controller

import co.nilin.opex.eventlog.app.service.AccountingMovementQueryService
import co.nilin.opex.eventlog.core.accounting.AccountingMovementFilter
import co.nilin.opex.eventlog.core.accounting.AccountingMovementSummary
import co.nilin.opex.eventlog.core.accounting.AccountingTransactionEvent
import co.nilin.opex.eventlog.core.accounting.AccountingTransactionType
import co.nilin.opex.eventlog.core.accounting.MovementDetail
import co.nilin.opex.eventlog.core.accounting.MovementSide
import co.nilin.opex.eventlog.core.accounting.MovementView
import co.nilin.opex.eventlog.core.accounting.OwnerLevelReader
import co.nilin.opex.eventlog.core.accounting.SummaryBucket
import co.nilin.opex.eventlog.core.accounting.SummaryInterval
import co.nilin.opex.eventlog.core.accounting.OwnerKind
import co.nilin.opex.eventlog.core.accounting.WalletBalance
import co.nilin.opex.eventlog.core.accounting.WalletBalanceQuery
import co.nilin.opex.eventlog.core.accounting.WalletBalanceReader
import co.nilin.opex.eventlog.core.accounting.WalletDailyBalance
import co.nilin.opex.eventlog.core.accounting.WalletDailyTotal
import co.nilin.opex.eventlog.core.accounting.WalletMovement
import co.nilin.opex.eventlog.core.accounting.WalletStatementQuery
import co.nilin.opex.eventlog.core.accounting.WalletStatementReader
import co.nilin.opex.eventlog.core.funding.FundingQuery
import co.nilin.opex.eventlog.core.funding.FundingQueryReader
import co.nilin.opex.eventlog.core.funding.FundingRecord
import co.nilin.opex.eventlog.core.funding.FundingSummary
import co.nilin.opex.eventlog.core.swap.SwapMarketPrice
import co.nilin.opex.eventlog.core.swap.SwapQuery
import co.nilin.opex.eventlog.core.swap.SwapQueryReader
import co.nilin.opex.eventlog.core.swap.SwapRecord
import co.nilin.opex.eventlog.core.swap.SwapSummary
import co.nilin.opex.eventlog.core.trade.RichTradeQuery
import co.nilin.opex.eventlog.core.trade.RichTradeQueryReader
import co.nilin.opex.eventlog.core.trade.RichTradeRecord
import co.nilin.opex.eventlog.core.trade.RichTradeSummary
import org.springframework.format.annotation.DateTimeFormat
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.server.ResponseStatusException
import java.math.BigDecimal
import java.time.DateTimeException
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

@RestController
@RequestMapping("/internal/eventlog/accounting")
class AccountingEventLogController(
    private val accountingMovementQueryService: AccountingMovementQueryService,
    private val fundingQueryReader: FundingQueryReader,
    private val swapQueryReader: SwapQueryReader,
    private val richTradeQueryReader: RichTradeQueryReader,
    private val ownerLevelReader: OwnerLevelReader,
    private val walletBalanceReader: WalletBalanceReader,
    private val walletStatementReader: WalletStatementReader
) {

    companion object {
        private const val MAX_LIMIT = 5_000
        private const val DEFAULT_TIMEZONE = "Asia/Tehran"
        private const val MAX_DAYS = 366L
    }

    /**
     * Wallet movements with optional filters; every omitted filter means "all".
     * from (exclusive) / to (inclusive) are compared with occurredAt as stored (server local time).
     * uuid matches sender or receiver; side is then relative to that user (IN, OUT, INTERNAL).
     * view=RAW (default): every stored movement, paged with nextCursor. view=OPERATION: the
     * de-duplicated operation feed, bounded (no cursor; see truncated).
     */
    @GetMapping("/movements")
    suspend fun getMovements(
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) from: LocalDateTime?,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) to: LocalDateTime?,
        @RequestParam(required = false) uuid: String?,
        @RequestParam(required = false) side: List<String>?,
        @RequestParam(required = false) type: List<String>?,
        @RequestParam(required = false) transferCategory: List<String>?,
        @RequestParam(required = false) currency: List<String>?,
        @RequestParam(required = false) walletType: List<String>?,
        @RequestParam(required = false) ownerLevel: List<String>?,
        @RequestParam(required = false) operationId: String?,
        @RequestParam(required = false) source: String?,
        @RequestParam(required = false, defaultValue = "RAW") view: String,
        @RequestParam(required = false) cursor: String?,
        @RequestParam(required = false) size: Int?
    ): AccountingMovementResponse = badRequestOnInvalidInput {
        val filter = movementFilter(
            from, to, uuid, side, type, transferCategory, currency, walletType, ownerLevel, operationId, source
        )
        val resolvedView = parseEnum<MovementView>("view", view)
        val page = accountingMovementQueryService.find(filter, resolvedView, cursor, size)
        AccountingMovementResponse(
            view = resolvedView.name,
            items = page.items.map { AccountingMovementItem(it.id, it.side, it.transaction.toResponseItem(), it.detail) },
            nextCursor = page.nextCursor,
            truncated = page.truncated
        )
    }

    /**
     * Count and total amount per currency, type and side for the same filters as /movements (RAW movements).
     * interval (HOUR, DAY) adds a time bucket per row, aligned to timezone (default Asia/Tehran).
     */
    @GetMapping("/movements/summary")
    suspend fun getMovementSummary(
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) from: LocalDateTime?,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) to: LocalDateTime?,
        @RequestParam(required = false) uuid: String?,
        @RequestParam(required = false) side: List<String>?,
        @RequestParam(required = false) type: List<String>?,
        @RequestParam(required = false) transferCategory: List<String>?,
        @RequestParam(required = false) currency: List<String>?,
        @RequestParam(required = false) walletType: List<String>?,
        @RequestParam(required = false) ownerLevel: List<String>?,
        @RequestParam(required = false) operationId: String?,
        @RequestParam(required = false) source: String?,
        @RequestParam(required = false) interval: String?,
        @RequestParam(required = false, defaultValue = DEFAULT_TIMEZONE) timezone: String
    ): SummaryResponse<AccountingMovementSummary> = badRequestOnInvalidInput {
        val filter = movementFilter(
            from, to, uuid, side, type, transferCategory, currency, walletType, ownerLevel, operationId, source
        )
        val bucket = summaryBucket(interval, timezone)
        SummaryResponse(bucket, accountingMovementQueryService.summarize(filter, bucket))
    }

    /** Opening balance, money in, money out and closing balance per wallet for the range; wallets that never moved are absent. */
    @GetMapping("/balances")
    suspend fun getBalances(
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) from: LocalDateTime?,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) to: LocalDateTime?,
        @RequestParam(required = false) uuid: String?,
        @RequestParam(required = false) currency: List<String>?,
        @RequestParam(required = false) ownerLevel: List<String>?,
        @RequestParam(required = false, defaultValue = "500") limit: Int,
        @RequestParam(required = false, defaultValue = "0") offset: Int
    ): List<WalletBalance> = badRequestOnInvalidInput {
        validatePaging(from, to, offset)
        walletBalanceReader.find(
            WalletBalanceQuery(
                from = from,
                to = to,
                uuid = uuid.blankToNull(),
                currencies = currency.cleaned().map { it.uppercase() }.toSet(),
                ownerLevels = ownerLevel.cleaned().map { it.uppercase() }.toSet(),
                limit = limit.coerceIn(1, MAX_LIMIT),
                offset = offset
            )
        )
    }

    /**
     * One row per wallet and day with opening balance, money in, money out and closing balance.
     * from / to are calendar days in timezone, both inclusive (at most 366 days; to is cut at today).
     * Rows start at the wallet's first movement; a day without movement carries the balance over (movements = 0).
     */
    @GetMapping("/balances/daily")
    suspend fun getDailyBalances(
        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) from: LocalDate,
        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) to: LocalDate,
        @RequestParam(required = false, defaultValue = DEFAULT_TIMEZONE) timezone: String,
        @RequestParam(required = false) uuid: String?,
        @RequestParam(required = false) currency: List<String>?,
        @RequestParam(required = false) walletType: List<String>?,
        @RequestParam(required = false) ownerLevel: List<String>?,
        @RequestParam(required = false) ownerKind: List<String>?,
        @RequestParam(required = false) walletId: String?,
        @RequestParam(required = false, defaultValue = "500") limit: Int,
        @RequestParam(required = false, defaultValue = "0") offset: Int
    ): List<WalletDailyBalance> = badRequestOnInvalidInput {
        walletStatementReader.dailyBalances(
            statementQuery(from, to, timezone, uuid, currency, walletType, ownerLevel, ownerKind, walletId, limit, offset)
        )
    }

    /** /balances/daily added up per day, owner kind (CUSTOMER, ADMIN, SYSTEM) and currency; same filters, not paged. */
    @GetMapping("/balances/daily/totals")
    suspend fun getDailyTotals(
        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) from: LocalDate,
        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) to: LocalDate,
        @RequestParam(required = false, defaultValue = DEFAULT_TIMEZONE) timezone: String,
        @RequestParam(required = false) uuid: String?,
        @RequestParam(required = false) currency: List<String>?,
        @RequestParam(required = false) walletType: List<String>?,
        @RequestParam(required = false) ownerLevel: List<String>?,
        @RequestParam(required = false) ownerKind: List<String>?,
        @RequestParam(required = false) walletId: String?
    ): List<WalletDailyTotal> = badRequestOnInvalidInput {
        walletStatementReader.dailyTotals(
            statementQuery(from, to, timezone, uuid, currency, walletType, ownerLevel, ownerKind, walletId, MAX_LIMIT, 0)
        )
    }

    /** Movements behind /balances/daily, one row per wallet side, oldest first, with the balance before and after. */
    @GetMapping("/balances/movements")
    suspend fun getBalanceMovements(
        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) from: LocalDate,
        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) to: LocalDate,
        @RequestParam(required = false, defaultValue = DEFAULT_TIMEZONE) timezone: String,
        @RequestParam(required = false) uuid: String?,
        @RequestParam(required = false) currency: List<String>?,
        @RequestParam(required = false) walletType: List<String>?,
        @RequestParam(required = false) ownerLevel: List<String>?,
        @RequestParam(required = false) ownerKind: List<String>?,
        @RequestParam(required = false) walletId: String?,
        @RequestParam(required = false) type: List<String>?,
        @RequestParam(required = false, defaultValue = "500") limit: Int,
        @RequestParam(required = false, defaultValue = "0") offset: Int
    ): List<WalletMovement> = badRequestOnInvalidInput {
        walletStatementReader.movements(
            statementQuery(from, to, timezone, uuid, currency, walletType, ownerLevel, ownerKind, walletId, limit, offset),
            type.cleaned().map { parseEnum<AccountingTransactionType>("type", it) }.toSet()
        )
    }

    /** Deposit lifecycle snapshots; with operationId, the full status history of one deposit. */
    @GetMapping("/deposits")
    suspend fun getDeposits(
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) from: LocalDateTime?,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) to: LocalDateTime?,
        @RequestParam(required = false) uuid: String?,
        @RequestParam(required = false) status: List<String>?,
        @RequestParam(required = false) currency: List<String>?,
        @RequestParam(required = false) ownerLevel: List<String>?,
        @RequestParam(required = false) operationId: String?,
        @RequestParam(required = false, defaultValue = "false") ascendingByTime: Boolean,
        @RequestParam(required = false, defaultValue = "500") limit: Int,
        @RequestParam(required = false, defaultValue = "0") offset: Int
    ): List<FundingItem> = badRequestOnInvalidInput {
        withOwnerLevels(
            fundingQueryReader.find(
                fundingQuery("DEPOSIT", from, to, uuid, status, currency, ownerLevel, operationId, ascendingByTime, limit, offset)
            )
        )
    }

    /** Withdrawal lifecycle snapshots; with operationId, the full status history of one withdrawal. */
    @GetMapping("/withdrawals")
    suspend fun getWithdrawals(
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) from: LocalDateTime?,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) to: LocalDateTime?,
        @RequestParam(required = false) uuid: String?,
        @RequestParam(required = false) status: List<String>?,
        @RequestParam(required = false) currency: List<String>?,
        @RequestParam(required = false) ownerLevel: List<String>?,
        @RequestParam(required = false) operationId: String?,
        @RequestParam(required = false, defaultValue = "false") ascendingByTime: Boolean,
        @RequestParam(required = false, defaultValue = "500") limit: Int,
        @RequestParam(required = false, defaultValue = "0") offset: Int
    ): List<FundingItem> = badRequestOnInvalidInput {
        withOwnerLevels(
            fundingQueryReader.find(
                fundingQuery("WITHDRAW", from, to, uuid, status, currency, ownerLevel, operationId, ascendingByTime, limit, offset)
            )
        )
    }

    /** Completed OTC swaps; uuid matches the customer or the recipient. */
    @GetMapping("/swaps")
    suspend fun getSwaps(
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) from: LocalDateTime?,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) to: LocalDateTime?,
        @RequestParam(required = false) uuid: String?,
        @RequestParam(required = false) currency: List<String>?,
        @RequestParam(required = false) ownerLevel: List<String>?,
        @RequestParam(required = false, defaultValue = "false") ascendingByTime: Boolean,
        @RequestParam(required = false, defaultValue = "500") limit: Int,
        @RequestParam(required = false, defaultValue = "0") offset: Int
    ): List<SwapItem> = badRequestOnInvalidInput {
        validatePaging(from, to, offset)
        val swaps = swapQueryReader.find(
            SwapQuery(
                from = from,
                to = to,
                uuid = uuid.blankToNull(),
                currencies = currency.cleaned().map { it.uppercase() }.toSet(),
                ownerLevels = ownerLevel.cleaned().map { it.uppercase() }.toSet(),
                ascendingByTime = ascendingByTime,
                limit = limit.coerceIn(1, MAX_LIMIT),
                offset = offset
            )
        )
        val levels = ownerLevelReader.levelsOf(swaps.map { it.uuid })
        val marketPrices = swapQueryReader.marketPrices(swaps.map { it.txId })
        swaps.map { SwapItem(it, levels[it.uuid] ?: OwnerLevelReader.UNKNOWN, marketPrices[it.txId]) }
    }

    /** Trade executions; uuid matches the taker or the maker. */
    @GetMapping("/trades")
    suspend fun getTrades(
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) from: LocalDateTime?,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) to: LocalDateTime?,
        @RequestParam(required = false) uuid: String?,
        @RequestParam(required = false) symbol: List<String>?,
        @RequestParam(required = false) ownerLevel: List<String>?,
        @RequestParam(required = false, defaultValue = "false") ascendingByTime: Boolean,
        @RequestParam(required = false, defaultValue = "500") limit: Int,
        @RequestParam(required = false, defaultValue = "0") offset: Int
    ): List<TradeItem> = badRequestOnInvalidInput {
        validatePaging(from, to, offset)
        val trades = richTradeQueryReader.find(
            RichTradeQuery(
                from = from,
                to = to,
                uuid = uuid.blankToNull(),
                symbols = symbol.cleaned().map { it.uppercase() }.toSet(),
                ownerLevels = ownerLevel.cleaned().map { it.uppercase() }.toSet(),
                ascendingByTime = ascendingByTime,
                limit = limit.coerceIn(1, MAX_LIMIT),
                offset = offset
            )
        )
        val levels = ownerLevelReader.levelsOf(trades.flatMap { listOf(it.takerUuid, it.makerUuid) })
        trades.map { TradeItem.of(it, levels) }
    }

    /** Deposit snapshots per currency and status (and per period with interval). */
    @GetMapping("/deposits/summary")
    suspend fun getDepositSummary(
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) from: LocalDateTime?,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) to: LocalDateTime?,
        @RequestParam(required = false) uuid: String?,
        @RequestParam(required = false) status: List<String>?,
        @RequestParam(required = false) currency: List<String>?,
        @RequestParam(required = false) ownerLevel: List<String>?,
        @RequestParam(required = false) interval: String?,
        @RequestParam(required = false, defaultValue = DEFAULT_TIMEZONE) timezone: String
    ): SummaryResponse<FundingSummary> = badRequestOnInvalidInput {
        val bucket = summaryBucket(interval, timezone)
        val query = fundingQuery("DEPOSIT", from, to, uuid, status, currency, ownerLevel, null, false, MAX_LIMIT, 0)
        SummaryResponse(bucket, fundingQueryReader.summarize(query, bucket))
    }

    /** Withdrawal snapshots per currency and status (and per period with interval). */
    @GetMapping("/withdrawals/summary")
    suspend fun getWithdrawalSummary(
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) from: LocalDateTime?,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) to: LocalDateTime?,
        @RequestParam(required = false) uuid: String?,
        @RequestParam(required = false) status: List<String>?,
        @RequestParam(required = false) currency: List<String>?,
        @RequestParam(required = false) ownerLevel: List<String>?,
        @RequestParam(required = false) interval: String?,
        @RequestParam(required = false, defaultValue = DEFAULT_TIMEZONE) timezone: String
    ): SummaryResponse<FundingSummary> = badRequestOnInvalidInput {
        val bucket = summaryBucket(interval, timezone)
        val query = fundingQuery("WITHDRAW", from, to, uuid, status, currency, ownerLevel, null, false, MAX_LIMIT, 0)
        SummaryResponse(bucket, fundingQueryReader.summarize(query, bucket))
    }

    /** Swaps per currency pair (and per period with interval). */
    @GetMapping("/swaps/summary")
    suspend fun getSwapSummary(
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) from: LocalDateTime?,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) to: LocalDateTime?,
        @RequestParam(required = false) uuid: String?,
        @RequestParam(required = false) currency: List<String>?,
        @RequestParam(required = false) ownerLevel: List<String>?,
        @RequestParam(required = false) interval: String?,
        @RequestParam(required = false, defaultValue = DEFAULT_TIMEZONE) timezone: String
    ): SummaryResponse<SwapSummary> = badRequestOnInvalidInput {
        validatePaging(from, to, 0)
        val bucket = summaryBucket(interval, timezone)
        val query = SwapQuery(
            from = from,
            to = to,
            uuid = uuid.blankToNull(),
            currencies = currency.cleaned().map { it.uppercase() }.toSet(),
                ownerLevels = ownerLevel.cleaned().map { it.uppercase() }.toSet()
        )
        SummaryResponse(bucket, swapQueryReader.summarize(query, bucket))
    }

    /** Trades per symbol with base and quote volume (and per period with interval). */
    @GetMapping("/trades/summary")
    suspend fun getTradeSummary(
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) from: LocalDateTime?,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) to: LocalDateTime?,
        @RequestParam(required = false) uuid: String?,
        @RequestParam(required = false) symbol: List<String>?,
        @RequestParam(required = false) ownerLevel: List<String>?,
        @RequestParam(required = false) interval: String?,
        @RequestParam(required = false, defaultValue = DEFAULT_TIMEZONE) timezone: String
    ): SummaryResponse<RichTradeSummary> = badRequestOnInvalidInput {
        validatePaging(from, to, 0)
        val bucket = summaryBucket(interval, timezone)
        val query = RichTradeQuery(
            from = from,
            to = to,
            uuid = uuid.blankToNull(),
            symbols = symbol.cleaned().map { it.uppercase() }.toSet(),
                ownerLevels = ownerLevel.cleaned().map { it.uppercase() }.toSet()
        )
        SummaryResponse(bucket, richTradeQueryReader.summarize(query, bucket))
    }

    private fun statementQuery(
        from: LocalDate,
        to: LocalDate,
        timezone: String,
        uuid: String?,
        currency: List<String>?,
        walletType: List<String>?,
        ownerLevel: List<String>?,
        ownerKind: List<String>?,
        walletId: String?,
        limit: Int,
        offset: Int
    ): WalletStatementQuery {
        val zone = zoneOf(timezone)
        require(!from.isAfter(to)) { "from must not be after to" }
        require(from.plusDays(MAX_DAYS).isAfter(to)) { "The range must be at most $MAX_DAYS days" }
        require(offset >= 0) { "offset must not be negative" }
        return WalletStatementQuery(
            fromDay = from,
            toDay = minOf(to, LocalDate.now(zone)),
            zone = zone,
            uuid = uuid.blankToNull(),
            currencies = currency.cleaned().map { it.uppercase() }.toSet(),
            walletTypes = walletType.cleaned().map { it.uppercase() }.toSet(),
            ownerLevels = ownerLevel.cleaned().map { it.uppercase() }.toSet(),
            ownerKinds = ownerKind.cleaned().map { parseEnum<OwnerKind>("ownerKind", it) }.toSet(),
            walletId = walletId.blankToNull(),
            limit = limit.coerceIn(1, MAX_LIMIT),
            offset = offset
        )
    }

    private fun zoneOf(timezone: String): ZoneId = try {
        ZoneId.of(timezone.trim())
    } catch (ex: DateTimeException) {
        throw IllegalArgumentException("Invalid timezone '$timezone'")
    }

    private fun summaryBucket(interval: String?, timezone: String): SummaryBucket {
        return SummaryBucket(
            interval = interval.blankToNull()?.let { parseEnum<SummaryInterval>("interval", it) },
            zone = zoneOf(timezone)
        )
    }

    private suspend fun withOwnerLevels(records: List<FundingRecord>): List<FundingItem> {
        val levels = ownerLevelReader.levelsOf(records.map { it.userId })
        return records.map { FundingItem(it, levels[it.userId] ?: OwnerLevelReader.UNKNOWN) }
    }

    private fun fundingQuery(
        type: String,
        from: LocalDateTime?,
        to: LocalDateTime?,
        uuid: String?,
        status: List<String>?,
        currency: List<String>?,
        ownerLevel: List<String>?,
        operationId: String?,
        ascendingByTime: Boolean,
        limit: Int,
        offset: Int
    ): FundingQuery {
        validatePaging(from, to, offset)
        return FundingQuery(
            type = type,
            from = from,
            to = to,
            uuid = uuid.blankToNull(),
            statuses = status.cleaned().map { it.uppercase() }.toSet(),
            currencies = currency.cleaned().map { it.uppercase() }.toSet(),
            operationId = operationId.blankToNull(),
            ownerLevels = ownerLevel.cleaned().map { it.uppercase() }.toSet(),
            ascendingByTime = ascendingByTime,
            limit = limit.coerceIn(1, MAX_LIMIT),
            offset = offset
        )
    }

    private fun validatePaging(from: LocalDateTime?, to: LocalDateTime?, offset: Int) {
        require(from == null || to == null || from.isBefore(to)) { "from must be before to" }
        require(offset >= 0) { "offset must not be negative" }
    }

    private fun String?.blankToNull(): String? = this?.trim()?.takeIf { it.isNotEmpty() }

    private fun movementFilter(
        from: LocalDateTime?,
        to: LocalDateTime?,
        uuid: String?,
        side: List<String>?,
        type: List<String>?,
        transferCategory: List<String>?,
        currency: List<String>?,
        walletType: List<String>?,
        ownerLevel: List<String>?,
        operationId: String?,
        source: String?
    ) = AccountingMovementFilter(
        from = from,
        to = to,
        uuid = uuid?.trim()?.takeIf { it.isNotEmpty() },
        sides = side.cleaned().map { parseEnum<MovementSide>("side", it) }.toSet(),
        types = type.cleaned().map { parseEnum<AccountingTransactionType>("type", it) }.toSet(),
        transferCategories = transferCategory.cleaned().map { it.uppercase() }.toSet(),
        currencies = currency.cleaned().map { it.uppercase() }.toSet(),
        walletTypes = walletType.cleaned().map { it.uppercase() }.toSet(),
        ownerLevels = ownerLevel.cleaned().map { it.uppercase() }.toSet(),
        operationId = operationId?.trim()?.takeIf { it.isNotEmpty() },
        source = source?.trim()?.takeIf { it.isNotEmpty() }
    )

    private fun List<String>?.cleaned(): List<String> =
        orEmpty().flatMap { it.split(",") }.map { it.trim() }.filter { it.isNotEmpty() }

    private inline fun <reified E : Enum<E>> parseEnum(name: String, value: String): E =
        enumValues<E>().firstOrNull { it.name == value.trim().uppercase() }
            ?: throw IllegalArgumentException(
                "Invalid $name '$value'. Allowed: ${enumValues<E>().joinToString { it.name }}"
            )

    private inline fun <T> badRequestOnInvalidInput(block: () -> T): T = try {
        block()
    } catch (ex: IllegalArgumentException) {
        throw ResponseStatusException(HttpStatus.BAD_REQUEST, ex.message, ex)
    }

    private fun AccountingTransactionEvent.toResponseItem(): AccountingEventLogItem {
        return AccountingEventLogItem(
            txId = txId,
            eventId = eventId,
            userId = userId,
            type = type.name,
            symbol = symbol,
            asset = asset,
            amount = amount,
            fee = fee,
            feeAsset = feeAsset,
            principalAmount = principalAmount,
            grossAmount = grossAmount,
            withdrawStatus = withdrawStatus,
            transferCategory = transferCategory,
            operationId = operationId,
            businessReference = businessReference,
            walletTransactionRef = walletTransactionRef,
            recordRole = recordRole,
            senderPartyId = senderPartyId,
            receiverPartyId = receiverPartyId,
            senderWalletId = senderWalletId,
            receiverWalletId = receiverWalletId,
            senderWalletType = senderWalletType,
            receiverWalletType = receiverWalletType,
            perspectivePartyId = perspectivePartyId,
            counterpartyReferenceId = counterpartyReferenceId,
            relatedTransactionId = relatedTransactionId,
            sourceAsset = sourceAsset,
            sourceAmount = sourceAmount,
            destinationAsset = destinationAsset,
            destinationAmount = destinationAmount,
            originalTradeId = originalTradeId,
            baseAsset = baseAsset,
            quoteAsset = quoteAsset,
            quoteAmount = quoteAmount,
            tradeSide = tradeSide,
            participantRole = participantRole,
            orderReference = orderReference,
            counterpartyOrderReference = counterpartyOrderReference,
            financialActionId = financialActionId,
            relatedFinancialActionId = relatedFinancialActionId,
            feeActionId = feeActionId,
            expectedFee = expectedFee,
            expectedFeeAsset = expectedFeeAsset,
            source = source,
            referenceId = referenceId,
            side = side,
            price = price,
            quantity = quantity,
            operationCreatedAt = operationCreatedAt,
            lifecycleTransitionAt = lifecycleTransitionAt,
            completedAt = completedAt,
            occurredAt = occurredAt,
            transferMethod = transferMethod,
            applicator = applicator,
            depositStatus = depositStatus,
            operationType = operationType,
            senderBalanceBefore = senderBalanceBefore,
            senderBalanceAfter = senderBalanceAfter,
            receiverBalanceBefore = receiverBalanceBefore,
            receiverBalanceAfter = receiverBalanceAfter,
            senderOwnerLevel = senderOwnerLevel,
            receiverOwnerLevel = receiverOwnerLevel
        )
    }
}

data class AccountingMovementResponse(
    val view: String,
    val items: List<AccountingMovementItem>,
    /** Pass back as cursor to get the next page; null when there are no more rows. */
    val nextCursor: String?,
    val truncated: Boolean
)

data class AccountingMovementItem(
    val id: Long?,
    /** Side relative to the requested uuid, or the stored side when no uuid was given. */
    val side: String?,
    val transaction: AccountingEventLogItem,
    /** Trade side, swap rate and parent date from the operation this movement belongs to. */
    val detail: MovementDetail?
)

/** A trade with its buyer and seller (BID side buys, ASK side sells) and their owner levels. */
data class TradeItem(
    val trade: RichTradeRecord,
    val buyerUuid: String,
    val buyerOwnerLevel: String,
    val sellerUuid: String,
    val sellerOwnerLevel: String,
    /** BUYER or SELLER: which side was the taker. */
    val takerSide: String
) {
    companion object {
        fun of(trade: RichTradeRecord, levels: Map<String, String>): TradeItem {
            val takerBuys = trade.takerDirection.equals("BID", ignoreCase = true)
            val buyer = if (takerBuys) trade.takerUuid else trade.makerUuid
            val seller = if (takerBuys) trade.makerUuid else trade.takerUuid
            return TradeItem(
                trade = trade,
                buyerUuid = buyer,
                buyerOwnerLevel = levels[buyer] ?: OwnerLevelReader.UNKNOWN,
                sellerUuid = seller,
                sellerOwnerLevel = levels[seller] ?: OwnerLevelReader.UNKNOWN,
                takerSide = if (takerBuys) "BUYER" else "SELLER"
            )
        }
    }
}

/** A swap with its customer's owner level and the market price at that moment (null: no trade before it). */
data class SwapItem(
    val swap: SwapRecord,
    val customerOwnerLevel: String,
    val marketPrice: SwapMarketPrice? = null
)

/** A deposit or withdrawal lifecycle snapshot with its user's owner level. */
data class FundingItem(
    val operation: FundingRecord,
    val ownerLevel: String
)

data class SummaryResponse<T>(
    /** HOUR or DAY when rows are bucketed in time, otherwise null (one bucket, period = null). */
    val interval: String?,
    /** Zone the period values are expressed in. */
    val timezone: String,
    val items: List<T>
) {
    constructor(bucket: SummaryBucket, items: List<T>) : this(bucket.interval?.name, bucket.zone.id, items)
}

data class AccountingEventLogItem(
    val txId: String,
    val eventId: String? = null,
    val userId: String,
    val type: String,
    val symbol: String?,
    val asset: String,
    val amount: java.math.BigDecimal,
    val fee: java.math.BigDecimal?,
    val feeAsset: String?,
    val principalAmount: java.math.BigDecimal?,
    val grossAmount: java.math.BigDecimal?,
    val withdrawStatus: String?,
    val transferCategory: String?,
    val operationId: String?,
    val businessReference: String?,
    val walletTransactionRef: String?,
    val recordRole: String?,
    val senderPartyId: String? = null,
    val receiverPartyId: String? = null,
    val senderWalletId: String? = null,
    val receiverWalletId: String? = null,
    val senderWalletType: String? = null,
    val receiverWalletType: String? = null,
    val perspectivePartyId: String? = null,
    val counterpartyReferenceId: String? = null,
    val relatedTransactionId: String? = null,
    val sourceAsset: String? = null,
    val sourceAmount: BigDecimal? = null,
    val destinationAsset: String? = null,
    val destinationAmount: BigDecimal? = null,
    val originalTradeId: String? = null,
    val baseAsset: String? = null,
    val quoteAsset: String? = null,
    val quoteAmount: BigDecimal? = null,
    val tradeSide: String? = null,
    val participantRole: String? = null,
    val orderReference: String? = null,
    val counterpartyOrderReference: String? = null,
    val financialActionId: String? = null,
    val relatedFinancialActionId: String? = null,
    val feeActionId: String? = null,
    val expectedFee: BigDecimal? = null,
    val expectedFeeAsset: String? = null,
    val source: String,
    val referenceId: String?,
    val side: String?,
    val price: java.math.BigDecimal?,
    val quantity: java.math.BigDecimal?,
    val operationCreatedAt: LocalDateTime?,
    val lifecycleTransitionAt: LocalDateTime?,
    val completedAt: LocalDateTime?,
    val occurredAt: LocalDateTime,
    val transferMethod: String? = null,
    val applicator: String? = null,
    val depositStatus: String? = null,
    val operationType: String? = null,
    val senderBalanceBefore: BigDecimal? = null,
    val senderBalanceAfter: BigDecimal? = null,
    val receiverBalanceBefore: BigDecimal? = null,
    val receiverBalanceAfter: BigDecimal? = null,
    val senderOwnerLevel: String? = null,
    val receiverOwnerLevel: String? = null
)
