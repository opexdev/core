package co.nilin.opex.api.core.inout

import java.math.BigDecimal
import java.time.LocalDateTime

// ---------------------------------------------------------------- accounting report (premium accounting-report)
// All dates are UTC; the API returns them as epoch millis.

/** Value of an amount at its own moment. Null rate/value = no price for the currency at that moment. */
data class AccountingValuation(
    /** USDT per one unit of the currency. */
    val usdtRate: BigDecimal?,
    /** IRT per one USDT. */
    val usdtIrtRate: BigDecimal?,
    val usdtValue: BigDecimal?,
    val irtValue: BigDecimal?
)

data class AccountingTradeRow(
    val tradeId: String,
    val date: LocalDateTime,
    val market: String,
    val baseCurrency: String,
    val quoteCurrency: String,
    val buyerUuid: String,
    val buyerType: String,
    val sellerUuid: String,
    val sellerType: String,
    /** BUYER or SELLER. */
    val takerSide: String,
    val amount: BigDecimal,
    val price: BigDecimal,
    val total: BigDecimal,
    val baseUsdtRate: BigDecimal?,
    val quoteUsdtRate: BigDecimal?,
    val usdtIrtRate: BigDecimal?,
    val totalUsdt: BigDecimal?,
    val totalIrt: BigDecimal?,
    /** Buyer and seller are the same user; left out of trade volume. */
    val selfTrade: Boolean = false
)

data class AccountingFeeRow(
    val feeId: String,
    val parentType: String?,
    val parentId: String?,
    val date: LocalDateTime,
    val market: String?,
    val paidByUuid: String?,
    val paidByType: String,
    /** BUYER or SELLER for trade fees. */
    val payerRole: String?,
    /** TAKER or MAKER for trade fees. */
    val liquidityRole: String? = null,
    val receivedByUuid: String?,
    val currency: String,
    val amount: BigDecimal,
    val value: AccountingValuation
)

data class AccountingSwapRow(
    val swapId: String,
    val date: LocalDateTime,
    val customerUuid: String,
    val customerType: String,
    val fromCurrency: String,
    val fromAmount: BigDecimal,
    val toCurrency: String,
    val toAmount: BigDecimal,
    /** To per one From. */
    val swapRate: BigDecimal,
    val fromUsdtRate: BigDecimal?,
    val toUsdtRate: BigDecimal?,
    val usdtIrtRate: BigDecimal?,
    val fromUsdt: BigDecimal?,
    val toUsdt: BigDecimal?,
    val fromIrt: BigDecimal?,
    val toIrt: BigDecimal?,
    /**
     * How both sides are valued: MARKET (last trade before the swap); for a pair that never traded PRICE_MANAGEMENT,
     * or SWAP_RATE (the swap's own wallet rate) when there was no price there either.
     */
    val priceSource: String? = null,
    /** What the customer gave minus what the customer received: positive = the exchange earned. */
    val profitUsdt: BigDecimal? = null,
    val profitIrt: BigDecimal? = null,
    /** The pair the two prices below are quoted in, e.g. USDT/IRT = IRT per one USDT. */
    val priceMarket: String? = null,
    /** The price this swap was really done at (OTC). */
    val otcPrice: BigDecimal? = null,
    /** Last trade on our exchange before the swap; null when there was none. */
    val marketPrice: BigDecimal? = null,
    val marketPriceAt: LocalDateTime? = null,
    /** Distance between the OTC and the market price: positive = in the exchange's favour. */
    val marginPrice: BigDecimal? = null,
    /** The margin as a percentage of the market price. */
    val marginPercent: BigDecimal? = null
)

data class AccountingFundingRow(
    val id: String,
    val requestedAt: LocalDateTime?,
    val doneAt: LocalDateTime,
    val userUuid: String,
    val userType: String,
    /** Readable kind: manual by admin, user requested, user deposit (on-chain / off-chain). */
    val kind: String? = null,
    val transferCategory: String? = null,
    val method: String?,
    val network: String?,
    val gatewayId: String? = null,
    val fromOwnerUuid: String?,
    /** Wallet type or address the money came from. */
    val source: String? = null,
    val toOwnerUuid: String?,
    /** Wallet type or address the money went to. */
    val receiver: String? = null,
    val currency: String,
    val amount: BigDecimal,
    val fee: BigDecimal,
    val netAmount: BigDecimal,
    val value: AccountingValuation,
    val reference: String?,
    val counterpartyReference: String? = null,
    val note: String? = null,
    val doneByAdmin: String?,
    /** The admin who completed it is the customer. */
    val doneBySameUser: Boolean = false,
    /** What the fee was worth when it was done; on withdrawals it is income. */
    val feeValue: AccountingValuation? = null
)

data class AccountingRewardRow(
    val actionId: String,
    val date: LocalDateTime,
    val kind: String,
    val receivedByUuid: String?,
    val receivedByType: String,
    val paidByUuid: String?,
    val currency: String,
    val amount: BigDecimal,
    val value: AccountingValuation,
    val parentType: String?,
    val parentId: String?,
    /** The invited user a referral reward was paid for. */
    val referentUuid: String? = null,
    /** The same reward was already paid before for this referent. */
    val repeatedForReferent: Boolean = false,
    /** The referral service did not answer, so the referent is not known. */
    val referentUnavailable: Boolean = false
)

/** One wallet over the period. Opening + in - out = closing; [difference] is what no recorded transfer explains. */
data class AccountingBalanceRow(
    val ownerUuid: String,
    val ownerKind: WalletOwnerKind,
    val ownerType: String,
    val walletType: String?,
    val walletId: String,
    val currency: String,
    val openingBalance: BigDecimal,
    val totalIn: BigDecimal,
    val totalOut: BigDecimal,
    val closingBalance: BigDecimal,
    val difference: BigDecimal,
    val closingValue: AccountingValuation
)

data class AccountingUncategorizedRow(
    val actionId: String,
    val date: LocalDateTime,
    val category: String?,
    val fromUuid: String?,
    val fromType: String,
    val toUuid: String?,
    val toType: String,
    val currency: String,
    val amount: BigDecimal,
    val value: AccountingValuation
)

data class AccountingExternalRow(
    val operation: ExternalOperation,
    val value: AccountingValuation,
    val feeValue: AccountingValuation
)

data class AccountingMarketTotal(
    val market: String,
    val trades: Long,
    val amount: BigDecimal,
    val total: BigDecimal,
    /** Null when the market only had self-trades. */
    val averagePrice: BigDecimal?,
    val volumeUsdt: BigDecimal,
    val volumeIrt: BigDecimal,
    val feesUsdt: BigDecimal,
    val feesIrt: BigDecimal
)

data class AccountingCurrencyTotal(
    val currency: String,
    val count: Long,
    val amount: BigDecimal,
    val fee: BigDecimal,
    val netAmount: BigDecimal,
    val valueUsdt: BigDecimal,
    val valueIrt: BigDecimal
)

data class AccountingReportOverview(
    val from: LocalDateTime?,
    val to: LocalDateTime?,
    val tradeVolumeUsdt: BigDecimal,
    val tradeVolumeIrt: BigDecimal,
    /** Trading fees; the fees kept from withdrawals are below. */
    val feeIncomeUsdt: BigDecimal,
    val feeIncomeIrt: BigDecimal,
    val withdrawalFeeIncomeUsdt: BigDecimal = BigDecimal.ZERO,
    val withdrawalFeeIncomeIrt: BigDecimal = BigDecimal.ZERO,
    val swapVolumeUsdt: BigDecimal,
    /** Customers gave minus customers received over all swaps: positive = the exchange earned. */
    val swapProfitUsdt: BigDecimal = BigDecimal.ZERO,
    val swapProfitIrt: BigDecimal = BigDecimal.ZERO,
    /** Swap profit as a percentage of what the swaps with a market price were worth. */
    val swapMarginPercent: BigDecimal? = null,
    /** Trades where buyer and seller are the same user; not in trade volume. */
    val selfTrades: Long = 0,
    val selfTradeVolumeUsdt: BigDecimal = BigDecimal.ZERO,
    val externalFeesUsdt: BigDecimal = BigDecimal.ZERO,
    /** Trading fees + withdrawal fees + swap profit - rewards paid - external fees. */
    val netResultUsdt: BigDecimal = BigDecimal.ZERO,
    val depositsUsdt: BigDecimal,
    val withdrawalsUsdt: BigDecimal,
    val netDepositsUsdt: BigDecimal,
    val rewardsPaidUsdt: BigDecimal,
    val externalOperations: Long,
    /** Rows on any sheet without a USDT or an IRT value, and external operations whose fee has none. */
    val unpricedRows: Long
)

/** Swaps of one market, by what the customers did with the base currency; gave - received = profit. */
data class AccountingSwapTotal(
    /** base/quote; prices are quote per one base. */
    val market: String,
    /** BOUGHT, SOLD or ALL. */
    val customers: String,
    val swaps: Long,
    /** Base amount; on ALL what we bought minus what we sold (the open amount). */
    val baseAmount: BigDecimal,
    val averageOtcPrice: BigDecimal?,
    val gaveUsdt: BigDecimal,
    val receivedUsdt: BigDecimal,
    val profitUsdt: BigDecimal,
    val gaveIrt: BigDecimal,
    val receivedIrt: BigDecimal,
    val profitIrt: BigDecimal,
    val marginPercent: BigDecimal?,
    /** On ALL only: our average selling price minus our average buying price. */
    val otcPriceDifference: BigDecimal? = null,
    /** On ALL only: amount both bought and sold. */
    val matchedAmount: BigDecimal? = null,
    /** On ALL only: otcPriceDifference x matchedAmount, in the quote currency. */
    val lockedInProfit: BigDecimal? = null
)

data class AccountingReportResponse(
    val overview: AccountingReportOverview,
    val trades: List<AccountingTradeRow>,
    val fees: List<AccountingFeeRow>,
    val swaps: List<AccountingSwapRow>,
    val deposits: List<AccountingFundingRow>,
    val withdrawals: List<AccountingFundingRow>,
    val rewards: List<AccountingRewardRow>,
    val uncategorized: List<AccountingUncategorizedRow>,
    val externalOperations: List<AccountingExternalRow>,
    val tradesByMarket: List<AccountingMarketTotal>,
    val depositsByCurrency: List<AccountingCurrencyTotal>,
    val withdrawalsByCurrency: List<AccountingCurrencyTotal>,
    val balances: List<AccountingBalanceRow> = emptyList(),
    val swapTotals: List<AccountingSwapTotal> = emptyList()
)

data class AccountingReportSummaryResponse(
    val overview: AccountingReportOverview,
    val tradesByMarket: List<AccountingMarketTotal>,
    val depositsByCurrency: List<AccountingCurrencyTotal>,
    val withdrawalsByCurrency: List<AccountingCurrencyTotal>,
    val swapTotals: List<AccountingSwapTotal> = emptyList()
)

/** Filters of a report; null/empty means no restriction. Times in epoch millis (UTC): from exclusive, to inclusive. */
data class AccountingReportRequest(
    val from: Long? = null,
    val to: Long? = null,
    val uuid: String? = null,
    val currency: List<String>? = null,
    val ownerLevel: List<String>? = null
)

enum class AccountingReportLevel {
    /** Overview, every action sheet and the totals. */
    ACCOUNTANT,
    /** Everything the accountant gets, plus external operations waiting for approval or reversed. */
    ADMIN,
    /** Overview and totals only. */
    MANAGER
}

// ---------------------------------------------------------------- external operations

enum class ExternalOperationType {
    BUY, SELL, DEPOSIT, WITHDRAW, TRANSFER
}

enum class ExternalOperationStatus {
    PENDING, APPROVED, REVERSED
}

data class ExternalOperation(
    val id: Long?,
    val uuid: String,
    val platform: String,
    val account: String?,
    val type: ExternalOperationType,
    val currency: String,
    val amount: BigDecimal,
    val quoteCurrency: String?,
    val price: BigDecimal?,
    val total: BigDecimal?,
    val fee: BigDecimal,
    val feeCurrency: String,
    val network: String?,
    val sourceAddress: String?,
    val destinationAddress: String?,
    val txHash: String?,
    val externalReference: String?,
    val relatedOperationId: String?,
    val note: String?,
    val occurredAt: LocalDateTime,
    val status: ExternalOperationStatus,
    val createdBy: String,
    val createdAt: LocalDateTime,
    val approvedBy: String?,
    val approvedAt: LocalDateTime?,
    val reversedBy: String?,
    val reversedAt: LocalDateTime?,
    val reverseReason: String?
)

/** A new external operation. occurredAt is epoch millis (UTC). */
data class ExternalOperationRequest(
    val platform: String,
    val account: String? = null,
    val type: ExternalOperationType,
    val currency: String,
    val amount: BigDecimal,
    val quoteCurrency: String? = null,
    val price: BigDecimal? = null,
    val total: BigDecimal? = null,
    val fee: BigDecimal = BigDecimal.ZERO,
    val feeCurrency: String? = null,
    val network: String? = null,
    val sourceAddress: String? = null,
    val destinationAddress: String? = null,
    val txHash: String? = null,
    val externalReference: String? = null,
    val relatedOperationId: String? = null,
    val note: String? = null,
    val occurredAt: Long
)

data class ExternalOperationResult(
    val operation: ExternalOperation,
    /** Non-blocking findings, e.g. amount x price does not match total. */
    val warnings: List<String>
)

/** Filters of the external operations list; times in epoch millis (UTC): from exclusive, to inclusive. */
data class ExternalOperationListRequest(
    val from: Long? = null,
    val to: Long? = null,
    val platform: List<String>? = null,
    val type: List<ExternalOperationType>? = null,
    val currency: List<String>? = null,
    val status: List<ExternalOperationStatus>? = null,
    val relatedOperationId: String? = null,
    val ascendingByTime: Boolean = false,
    val limit: Int = 500,
    val offset: Int = 0
)

data class ReverseExternalOperationRequest(val reason: String)

/** An Excel file returned by the accounting report. */
class AccountingReportFile(val fileName: String, val content: ByteArray)
