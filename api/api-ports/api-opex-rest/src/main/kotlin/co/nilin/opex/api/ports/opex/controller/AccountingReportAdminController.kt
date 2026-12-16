package co.nilin.opex.api.ports.opex.controller

import co.nilin.opex.api.core.inout.*
import co.nilin.opex.api.core.spi.AccountingReportProxy
import co.nilin.opex.api.ports.opex.util.jwtAuthentication
import co.nilin.opex.api.ports.opex.util.tokenValue
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.media.ArraySchema
import io.swagger.v3.oas.annotations.media.Content
import io.swagger.v3.oas.annotations.media.ExampleObject
import io.swagger.v3.oas.annotations.media.Schema
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.security.SecurityRequirement
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.http.ContentDisposition
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.security.core.annotation.CurrentSecurityContext
import org.springframework.security.core.context.SecurityContext
import org.springframework.web.bind.annotation.*
import io.swagger.v3.oas.annotations.parameters.RequestBody as SwaggerRequestBody

@RestController
@RequestMapping("/opex/v1/admin/accounting-report")
@Tag(
    name = "Accounting Report Admin",
    description = "Accounting reports (trades, fees, swaps, deposits, withdrawals, rewards, uncategorized transfers, external operations and totals) and the external operations ledger."
)
class AccountingReportAdminController(
    private val accountingReportProxy: AccountingReportProxy
) {

    companion object {
        private const val EXCEL_MEDIA_TYPE = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
    }

    // ------------------------------------------------------------------ reports

    @GetMapping("/summary", produces = [MediaType.APPLICATION_JSON_VALUE])
    @Operation(
        summary = "Report summary",
        description = """GET /opex/v1/admin/accounting-report/summary.
Security: Bearer admin-token required. Required authority: PERM_admin_accounting_report:read.
Behavior: Totals for dashboards: overview (trade volume, fee income, swap volume, deposits, withdrawals, net deposits, rewards paid, number of external operations, rows without a price), trades by market, deposits and withdrawals by currency. Only completed (DONE) deposits and withdrawals and APPROVED external operations are counted.
Filters (all optional; empty means no restriction):
- from, to: epoch millis (UTC). from is exclusive, to is inclusive. Any range is allowed (a day, a month, 3 or 6 months, or custom).
- uuid: only actions of this user.
- currency: repeatable or comma-separated, e.g. USDT,IRT. Trades match on base or quote currency.
- ownerLevel: wallet owner type, repeatable or comma-separated, e.g. SYSTEM, ADMIN, LEGAL, NATURAL.
Values: every action is valued in USDT and IRT at its own moment with prices from price-management. USDT values are rounded to 8 decimals and IRT to whole rials. Empty values mean no price for that currency at that moment.
Dates in the response are epoch millis (UTC); the UI converts them.""",
        security = [SecurityRequirement(name = "bearerAuth")],
        responses = [
            ApiResponse(
                responseCode = "200",
                description = "Successful response.",
                content = [Content(mediaType = "application/json", schema = Schema(implementation = AccountingReportSummaryResponse::class))]
            ),
            ApiResponse(
                responseCode = "401",
                description = "Unauthorized. Bearer token is missing, invalid, or expired. No response body.",
                content = [Content()]
            ),
            ApiResponse(
                responseCode = "403",
                description = "Forbidden. Required authority is missing: PERM_admin_accounting_report:read. Error body: code 5027.",
                content = [Content()]
            )
        ]
    )
    suspend fun getSummary(
        @Parameter(hidden = true)
        @CurrentSecurityContext securityContext: SecurityContext,
        @Parameter(name = "from", description = "Start of the range, epoch millis (UTC), exclusive.", required = false)
        @RequestParam(required = false) from: Long?,
        @Parameter(name = "to", description = "End of the range, epoch millis (UTC), inclusive.", required = false)
        @RequestParam(required = false) to: Long?,
        @Parameter(name = "uuid", description = "Only actions of this user.", required = false)
        @RequestParam(required = false) uuid: String?,
        @Parameter(name = "currency", description = "Currencies, repeatable or comma-separated, e.g. USDT,IRT.", required = false)
        @RequestParam(required = false) currency: List<String>?,
        @Parameter(name = "ownerLevel", description = "Wallet owner types, repeatable or comma-separated, e.g. SYSTEM,LEGAL,NATURAL.", required = false)
        @RequestParam(required = false) ownerLevel: List<String>?
    ): AccountingReportSummaryResponse {
        return accountingReportProxy.getSummary(
            securityContext.jwtAuthentication().tokenValue(),
            reportRequest(from, to, uuid, currency, ownerLevel)
        )
    }

    @GetMapping("/report", produces = [MediaType.APPLICATION_JSON_VALUE])
    @Operation(
        summary = "Full report",
        description = """GET /opex/v1/admin/accounting-report/report.
Security: Bearer admin-token required. Required authority: PERM_admin_accounting_report:read.
Behavior: Every row of every sheet of the Excel report, one row per action, plus the totals:
- trades: one row per trade with buyer, seller, owner types, taker side (BUYER or SELLER), amount, price, total, base and quote rates in USDT, USDT/IRT rate and total value.
- fees: one row per fee; parentId is the trade id, payerRole is BUYER or SELLER.
- swaps: one row per OTC swap as it happened (e.g. BTC to ETH); both sides are valued at the market price (last trade before the swap), so from value - to value = profit.
- deposits, withdrawals: completed (DONE) only. Reward payouts are in rewards, not deposits.
- rewards: rewards and referral payouts; parentType REWARD_CLAIM with the reward claim reference, or OPERATION.
- uncategorized: wallet transfers without a category, to review.
- externalOperations: APPROVED external operations with value and fee value.
- tradesByMarket, depositsByCurrency, withdrawalsByCurrency, overview: totals.
Long ranges can take a while and return large responses; prefer /summary for dashboards.
Filters (all optional; empty means no restriction):
- from, to: epoch millis (UTC). from is exclusive, to is inclusive. Any range is allowed (a day, a month, 3 or 6 months, or custom).
- uuid: only actions of this user.
- currency: repeatable or comma-separated, e.g. USDT,IRT. Trades match on base or quote currency.
- ownerLevel: wallet owner type, repeatable or comma-separated, e.g. SYSTEM, ADMIN, LEGAL, NATURAL.
Values: every action is valued in USDT and IRT at its own moment with prices from price-management. USDT values are rounded to 8 decimals and IRT to whole rials. Empty values mean no price for that currency at that moment.
Dates in the response are epoch millis (UTC); the UI converts them.""",
        security = [SecurityRequirement(name = "bearerAuth")],
        responses = [
            ApiResponse(
                responseCode = "200",
                description = "Successful response.",
                content = [Content(mediaType = "application/json", schema = Schema(implementation = AccountingReportResponse::class))]
            ),
            ApiResponse(
                responseCode = "401",
                description = "Unauthorized. Bearer token is missing, invalid, or expired. No response body.",
                content = [Content()]
            ),
            ApiResponse(
                responseCode = "403",
                description = "Forbidden. Required authority is missing: PERM_admin_accounting_report:read. Error body: code 5027.",
                content = [Content()]
            )
        ]
    )
    suspend fun getReport(
        @Parameter(hidden = true)
        @CurrentSecurityContext securityContext: SecurityContext,
        @Parameter(name = "from", description = "Start of the range, epoch millis (UTC), exclusive.", required = false)
        @RequestParam(required = false) from: Long?,
        @Parameter(name = "to", description = "End of the range, epoch millis (UTC), inclusive.", required = false)
        @RequestParam(required = false) to: Long?,
        @Parameter(name = "uuid", description = "Only actions of this user.", required = false)
        @RequestParam(required = false) uuid: String?,
        @Parameter(name = "currency", description = "Currencies, repeatable or comma-separated, e.g. USDT,IRT.", required = false)
        @RequestParam(required = false) currency: List<String>?,
        @Parameter(name = "ownerLevel", description = "Wallet owner types, repeatable or comma-separated, e.g. SYSTEM,LEGAL,NATURAL.", required = false)
        @RequestParam(required = false) ownerLevel: List<String>?
    ): AccountingReportResponse {
        return accountingReportProxy.getReport(
            securityContext.jwtAuthentication().tokenValue(),
            reportRequest(from, to, uuid, currency, ownerLevel)
        )
    }

    @GetMapping("/excel")
    @Operation(
        summary = "Download Excel report",
        description = """GET /opex/v1/admin/accounting-report/excel.
Security: Bearer admin-token required. Required authority: PERM_admin_accounting_report:read.
Behavior: Returns the report as an .xlsx file (Content-Disposition: attachment). Each sheet starts with a one-line explanation, then the header row. Dates are UTC (yyyy-MM-dd HH:mm:ss).
Sheets by level:
- ACCOUNTANT (default): Overview, Trades, Fees, Swaps, Deposits, Withdrawals, Rewards & referrals, Uncategorized, External operations, Trades by market, Swaps by currency, Deposits by currency, Withdrawals by currency.
- ADMIN: every ACCOUNTANT sheet plus "External - needs attention" (external operations PENDING approval or REVERSED).
- MANAGER: Overview, Trades by market, Swaps by currency, Deposits by currency, Withdrawals by currency.
Allowed values:
- level: ACCOUNTANT, ADMIN, MANAGER.
Filters (all optional; empty means no restriction):
- from, to: epoch millis (UTC). from is exclusive, to is inclusive. Any range is allowed (a day, a month, 3 or 6 months, or custom).
- uuid: only actions of this user.
- currency: repeatable or comma-separated, e.g. USDT,IRT. Trades match on base or quote currency.
- ownerLevel: wallet owner type, repeatable or comma-separated, e.g. SYSTEM, ADMIN, LEGAL, NATURAL.
Values: every action is valued in USDT and IRT at its own moment with prices from price-management. USDT values are rounded to 8 decimals and IRT to whole rials. Empty values mean no price for that currency at that moment.
Dates in the response are epoch millis (UTC); the UI converts them.""",
        security = [SecurityRequirement(name = "bearerAuth")],
        responses = [
            ApiResponse(
                responseCode = "200",
                description = "Successful response. The .xlsx file bytes.",
                content = [Content(
                    mediaType = EXCEL_MEDIA_TYPE,
                    schema = Schema(type = "string", format = "binary")
                )]
            ),
            ApiResponse(
                responseCode = "401",
                description = "Unauthorized. Bearer token is missing, invalid, or expired. No response body.",
                content = [Content()]
            ),
            ApiResponse(
                responseCode = "403",
                description = "Forbidden. Required authority is missing: PERM_admin_accounting_report:read. Error body: code 5027.",
                content = [Content()]
            )
        ]
    )
    suspend fun getExcel(
        @Parameter(hidden = true)
        @CurrentSecurityContext securityContext: SecurityContext,
        @Parameter(name = "level", description = "Who the file is for. Allowed values: ACCOUNTANT, ADMIN, MANAGER.", required = false)
        @RequestParam(required = false, defaultValue = "ACCOUNTANT") level: AccountingReportLevel,
        @Parameter(name = "from", description = "Start of the range, epoch millis (UTC), exclusive.", required = false)
        @RequestParam(required = false) from: Long?,
        @Parameter(name = "to", description = "End of the range, epoch millis (UTC), inclusive.", required = false)
        @RequestParam(required = false) to: Long?,
        @Parameter(name = "uuid", description = "Only actions of this user.", required = false)
        @RequestParam(required = false) uuid: String?,
        @Parameter(name = "currency", description = "Currencies, repeatable or comma-separated, e.g. USDT,IRT.", required = false)
        @RequestParam(required = false) currency: List<String>?,
        @Parameter(name = "ownerLevel", description = "Wallet owner types, repeatable or comma-separated, e.g. SYSTEM,LEGAL,NATURAL.", required = false)
        @RequestParam(required = false) ownerLevel: List<String>?
    ): ResponseEntity<ByteArray> {
        val file = accountingReportProxy.getExcel(
            securityContext.jwtAuthentication().tokenValue(),
            level,
            reportRequest(from, to, uuid, currency, ownerLevel)
        )
        return ResponseEntity.ok()
            .header(
                HttpHeaders.CONTENT_DISPOSITION,
                ContentDisposition.attachment().filename(file.fileName).build().toString()
            )
            .contentType(MediaType.parseMediaType(EXCEL_MEDIA_TYPE))
            .body(file.content)
    }

    // ------------------------------------------------------------------ external operations

    @PostMapping(
        "/external-operations",
        consumes = [MediaType.APPLICATION_JSON_VALUE],
        produces = [MediaType.APPLICATION_JSON_VALUE]
    )
    @Operation(
        summary = "Record external operation",
        description = """POST /opex/v1/admin/accounting-report/external-operations.
Security: Bearer admin-token required. Required authority: PERM_admin_external_operation:write.
Behavior: Records something we did outside our exchange (another exchange, a bank, a blockchain transfer) as PENDING. A different admin must approve it before it appears in reports. Nothing is edited in place: to correct a mistake, reverse it and record it again.
Validation:
- platform, currency: required, stored upper case (e.g. WALLEX, NOBITEX, BANK_MELLAT, TREASURY_HOT_WALLET).
- amount: required, greater than zero. fee: zero or more (default 0).
- BUY and SELL need quoteCurrency (different from currency) and price or total, both positive; the missing one is calculated. DEPOSIT, WITHDRAW and TRANSFER must not have quoteCurrency, price or total.
- feeCurrency: optional; defaults to the bought currency for BUY (e.g. USDT when buying USDT), the received quote currency for SELL, otherwise currency (e.g. IRT when withdrawing IRT).
- occurredAt: required, epoch millis (UTC), not in the future.
Response: the operation and non-blocking warnings, e.g. amount x price differs from total by more than 0.01%.
Allowed values:
- type: BUY, SELL, DEPOSIT, WITHDRAW, TRANSFER.""",
        security = [SecurityRequirement(name = "bearerAuth")],
        requestBody = SwaggerRequestBody(
            required = true,
            description = "ExternalOperationRequest.",
            content = [
                Content(
                    mediaType = "application/json",
                    schema = Schema(implementation = ExternalOperationRequest::class),
                    examples = [
                        ExampleObject(
                            name = "Buy USDT on Wallex",
                            summary = "BUY: 20,000 USDT at 289,000 IRT, fee in USDT",
                            value = """
{
  "platform": "WALLEX",
  "account": "treasury",
  "type": "BUY",
  "currency": "USDT",
  "amount": 20000,
  "quoteCurrency": "IRT",
  "price": 289000,
  "total": 5780000000,
  "fee": 10,
  "feeCurrency": "USDT",
  "externalReference": "wallex-order-123456",
  "note": "Treasury top-up",
  "occurredAt": 1779260400000
}
                            """
                        ),
                        ExampleObject(
                            name = "Transfer to treasury",
                            summary = "TRANSFER: USDT from Wallex to our treasury wallet",
                            value = """
{
  "platform": "WALLEX",
  "type": "TRANSFER",
  "currency": "USDT",
  "amount": 19990,
  "fee": 1,
  "network": "TRC20",
  "destinationAddress": "1234567890-098765432",
  "txHash": "a1b2c3d4e5f6",
  "occurredAt": 1779264000000
}
                            """
                        )
                    ]
                )
            ]
        ),
        responses = [
            ApiResponse(
                responseCode = "200",
                description = "Successful response.",
                content = [Content(mediaType = "application/json", schema = Schema(implementation = ExternalOperationResult::class))]
            ),
            ApiResponse(
                responseCode = "401",
                description = "Unauthorized. Bearer token is missing, invalid, or expired. No response body.",
                content = [Content()]
            ),
            ApiResponse(
                responseCode = "403",
                description = "Forbidden. Required authority is missing: PERM_admin_external_operation:write. Error body: code 5027.",
                content = [Content()]
            )
        ]
    )
    suspend fun createExternalOperation(
        @Parameter(hidden = true)
        @CurrentSecurityContext securityContext: SecurityContext,
        @RequestBody request: ExternalOperationRequest
    ): ExternalOperationResult {
        return accountingReportProxy.createExternalOperation(securityContext.jwtAuthentication().tokenValue(), request)
    }

    @GetMapping("/external-operations", produces = [MediaType.APPLICATION_JSON_VALUE])
    @Operation(
        summary = "List external operations",
        description = """GET /opex/v1/admin/accounting-report/external-operations.
Security: Bearer admin-token required. Required authority: PERM_admin_external_operation:read.
Behavior: External operations of any status, newest first unless ascendingByTime=true, paginated by offset/limit (limit up to 5000). from (exclusive) and to (inclusive) are epoch millis (UTC) compared with occurredAt. currency matches the operation currency or its quote currency.
Allowed values:
- type: BUY, SELL, DEPOSIT, WITHDRAW, TRANSFER.
- status: PENDING, APPROVED, REVERSED.""",
        security = [SecurityRequirement(name = "bearerAuth")],
        responses = [
            ApiResponse(
                responseCode = "200",
                description = "Successful response.",
                content = [Content(mediaType = "application/json", array = ArraySchema(schema = Schema(implementation = ExternalOperation::class)))]
            ),
            ApiResponse(
                responseCode = "401",
                description = "Unauthorized. Bearer token is missing, invalid, or expired. No response body.",
                content = [Content()]
            ),
            ApiResponse(
                responseCode = "403",
                description = "Forbidden. Required authority is missing: PERM_admin_external_operation:read. Error body: code 5027.",
                content = [Content()]
            )
        ]
    )
    suspend fun getExternalOperations(
        @Parameter(hidden = true)
        @CurrentSecurityContext securityContext: SecurityContext,
        @Parameter(name = "from", description = "Start of the range, epoch millis (UTC), exclusive.", required = false)
        @RequestParam(required = false) from: Long?,
        @Parameter(name = "to", description = "End of the range, epoch millis (UTC), inclusive.", required = false)
        @RequestParam(required = false) to: Long?,
        @Parameter(name = "platform", description = "Platforms, repeatable or comma-separated, e.g. WALLEX,NOBITEX.", required = false)
        @RequestParam(required = false) platform: List<String>?,
        @Parameter(name = "type", description = "Types. Allowed values: BUY, SELL, DEPOSIT, WITHDRAW, TRANSFER.", required = false)
        @RequestParam(required = false) type: List<ExternalOperationType>?,
        @Parameter(name = "currency", description = "Currencies, repeatable or comma-separated.", required = false)
        @RequestParam(required = false) currency: List<String>?,
        @Parameter(name = "status", description = "Statuses. Allowed values: PENDING, APPROVED, REVERSED.", required = false)
        @RequestParam(required = false) status: List<ExternalOperationStatus>?,
        @Parameter(name = "relatedOperationId", description = "Internal operation id the external operation covers.", required = false)
        @RequestParam(required = false) relatedOperationId: String?,
        @Parameter(name = "ascendingByTime", description = "Oldest first when true.", required = false)
        @RequestParam(defaultValue = "false") ascendingByTime: Boolean,
        @Parameter(name = "limit", description = "Page size (1 to 5000).", required = false)
        @RequestParam(defaultValue = "500") limit: Int,
        @Parameter(name = "offset", description = "Pagination offset.", required = false)
        @RequestParam(defaultValue = "0") offset: Int
    ): List<ExternalOperation> {
        return accountingReportProxy.getExternalOperations(
            securityContext.jwtAuthentication().tokenValue(),
            ExternalOperationListRequest(
                from = from,
                to = to,
                platform = platform.cleaned(),
                type = type,
                currency = currency.cleaned(),
                status = status,
                relatedOperationId = relatedOperationId?.trim()?.takeIf { it.isNotEmpty() },
                ascendingByTime = ascendingByTime,
                limit = limit,
                offset = offset
            )
        )
    }

    @GetMapping("/external-operations/{uuid}", produces = [MediaType.APPLICATION_JSON_VALUE])
    @Operation(
        summary = "Get external operation",
        description = """GET /opex/v1/admin/accounting-report/external-operations/{uuid}.
Security: Bearer admin-token required. Required authority: PERM_admin_external_operation:read.""",
        security = [SecurityRequirement(name = "bearerAuth")],
        responses = [
            ApiResponse(
                responseCode = "200",
                description = "Successful response.",
                content = [Content(mediaType = "application/json", schema = Schema(implementation = ExternalOperation::class))]
            ),
            ApiResponse(
                responseCode = "401",
                description = "Unauthorized. Bearer token is missing, invalid, or expired. No response body.",
                content = [Content()]
            ),
            ApiResponse(
                responseCode = "403",
                description = "Forbidden. Required authority is missing: PERM_admin_external_operation:read. Error body: code 5027.",
                content = [Content()]
            )
        ]
    )
    suspend fun getExternalOperation(
        @Parameter(hidden = true)
        @CurrentSecurityContext securityContext: SecurityContext,
        @Parameter(name = "uuid", description = "External operation uuid.", required = true)
        @PathVariable uuid: String
    ): ExternalOperation {
        return accountingReportProxy.getExternalOperation(securityContext.jwtAuthentication().tokenValue(), uuid)
    }

    @PostMapping("/external-operations/{uuid}/approve", produces = [MediaType.APPLICATION_JSON_VALUE])
    @Operation(
        summary = "Approve external operation",
        description = """POST /opex/v1/admin/accounting-report/external-operations/{uuid}/approve.
Security: Bearer admin-token required. Required authority: PERM_admin_external_operation:approve.
Behavior: Moves a PENDING operation to APPROVED; from then on it is included in reports. The admin who recorded the operation cannot approve it. Only PENDING operations can be approved.""",
        security = [SecurityRequirement(name = "bearerAuth")],
        responses = [
            ApiResponse(
                responseCode = "200",
                description = "Successful response.",
                content = [Content(mediaType = "application/json", schema = Schema(implementation = ExternalOperation::class))]
            ),
            ApiResponse(
                responseCode = "401",
                description = "Unauthorized. Bearer token is missing, invalid, or expired. No response body.",
                content = [Content()]
            ),
            ApiResponse(
                responseCode = "403",
                description = "Forbidden. Required authority is missing: PERM_admin_external_operation:approve. Error body: code 5027.",
                content = [Content()]
            )
        ]
    )
    suspend fun approveExternalOperation(
        @Parameter(hidden = true)
        @CurrentSecurityContext securityContext: SecurityContext,
        @Parameter(name = "uuid", description = "External operation uuid.", required = true)
        @PathVariable uuid: String
    ): ExternalOperation {
        return accountingReportProxy.approveExternalOperation(securityContext.jwtAuthentication().tokenValue(), uuid)
    }

    @PostMapping(
        "/external-operations/{uuid}/reverse",
        consumes = [MediaType.APPLICATION_JSON_VALUE],
        produces = [MediaType.APPLICATION_JSON_VALUE]
    )
    @Operation(
        summary = "Reverse external operation",
        description = """POST /opex/v1/admin/accounting-report/external-operations/{uuid}/reverse.
Security: Bearer admin-token required. Required authority: PERM_admin_external_operation:approve.
Behavior: Moves a PENDING or APPROVED operation to REVERSED; it is kept for audit and excluded from reports. To correct a mistake, reverse the operation and record a new one.
Validation: reason is required.""",
        security = [SecurityRequirement(name = "bearerAuth")],
        requestBody = SwaggerRequestBody(
            required = true,
            description = "ReverseExternalOperationRequest.",
            content = [
                Content(
                    mediaType = "application/json",
                    schema = Schema(implementation = ReverseExternalOperationRequest::class),
                    examples = [
                        ExampleObject(
                            name = "Wrong amount",
                            value = """
{
  "reason": "Amount recorded as 2000 instead of 20000"
}
                            """
                        )
                    ]
                )
            ]
        ),
        responses = [
            ApiResponse(
                responseCode = "200",
                description = "Successful response.",
                content = [Content(mediaType = "application/json", schema = Schema(implementation = ExternalOperation::class))]
            ),
            ApiResponse(
                responseCode = "401",
                description = "Unauthorized. Bearer token is missing, invalid, or expired. No response body.",
                content = [Content()]
            ),
            ApiResponse(
                responseCode = "403",
                description = "Forbidden. Required authority is missing: PERM_admin_external_operation:approve. Error body: code 5027.",
                content = [Content()]
            )
        ]
    )
    suspend fun reverseExternalOperation(
        @Parameter(hidden = true)
        @CurrentSecurityContext securityContext: SecurityContext,
        @Parameter(name = "uuid", description = "External operation uuid.", required = true)
        @PathVariable uuid: String,
        @RequestBody request: ReverseExternalOperationRequest
    ): ExternalOperation {
        return accountingReportProxy.reverseExternalOperation(
            securityContext.jwtAuthentication().tokenValue(),
            uuid,
            request.reason
        )
    }

    private fun reportRequest(
        from: Long?,
        to: Long?,
        uuid: String?,
        currency: List<String>?,
        ownerLevel: List<String>?
    ) = AccountingReportRequest(
        from = from,
        to = to,
        uuid = uuid?.trim()?.takeIf { it.isNotEmpty() },
        currency = currency.cleaned(),
        ownerLevel = ownerLevel.cleaned()
    )

    private fun List<String>?.cleaned(): List<String> =
        orEmpty().flatMap { it.split(",") }.map { it.trim().uppercase() }.filter { it.isNotEmpty() }
}
