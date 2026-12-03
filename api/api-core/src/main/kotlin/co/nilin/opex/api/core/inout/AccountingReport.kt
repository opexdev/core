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
    val totalIrt: BigDecimal?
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
    /** Value the system received minus value it gave, each at its market rate. */
    val systemMarginUsdt: BigDecimal?,
    val systemMarginIrt: BigDecimal?
)

data class AccountingFundingRow(
    val id: String,
    val requestedAt: LocalDateTime?,
    val doneAt: LocalDateTime,
    val userUuid: String,
    val userType: String,
    val method: String?,
    val network: String?,
    val fromOwnerUuid: String?,
    val toOwnerUuid: String?,
    val currency: String,
    val amount: BigDecimal,
    val fee: BigDecimal,
    val netAmount: BigDecimal,
    val value: AccountingValuation,
    val reference: String?,
    val doneByAdmin: String?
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
    val parentId: String?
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
    val averagePrice: BigDecimal,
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
    val feeIncomeUsdt: BigDecimal,
    val feeIncomeIrt: BigDecimal,
    val swapVolumeUsdt: BigDecimal,
    val swapMarginUsdt: BigDecimal,
    val swapMarginIrt: BigDecimal,
    val depositsUsdt: BigDecimal,
    val withdrawalsUsdt: BigDecimal,
    val netDepositsUsdt: BigDecimal,
    val rewardsPaidUsdt: BigDecimal,
    val externalOperations: Long,
    /** Rows on any sheet without a price (their values are empty). */
    val unpricedRows: Long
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
    val withdrawalsByCurrency: List<AccountingCurrencyTotal>
)

data class AccountingReportSummaryResponse(
    val overview: AccountingReportOverview,
    val tradesByMarket: List<AccountingMarketTotal>,
    val depositsByCurrency: List<AccountingCurrencyTotal>,
    val withdrawalsByCurrency: List<AccountingCurrencyTotal>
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
