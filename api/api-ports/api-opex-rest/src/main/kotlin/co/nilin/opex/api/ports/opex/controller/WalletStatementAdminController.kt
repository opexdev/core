package co.nilin.opex.api.ports.opex.controller

import co.nilin.opex.api.core.inout.WalletDailyBalance
import co.nilin.opex.api.core.inout.WalletDailyTotal
import co.nilin.opex.api.core.inout.WalletOwnerKind
import co.nilin.opex.api.core.inout.WalletStatementMovement
import co.nilin.opex.api.core.inout.WalletStatementRequest
import co.nilin.opex.api.core.spi.AccountingReportProxy
import co.nilin.opex.api.ports.opex.util.jwtAuthentication
import co.nilin.opex.api.ports.opex.util.tokenValue
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.media.ArraySchema
import io.swagger.v3.oas.annotations.media.Content
import io.swagger.v3.oas.annotations.media.Schema
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.security.SecurityRequirement
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.format.annotation.DateTimeFormat
import org.springframework.http.MediaType
import org.springframework.security.core.annotation.CurrentSecurityContext
import org.springframework.security.core.context.SecurityContext
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.time.LocalDate

@RestController
@RequestMapping("/opex/v1/admin/accounting-report/wallets")
@Tag(
    name = "Wallet Statement Admin",
    description = "Balance of every wallet (customers, admins and system) per day, and the movements that explain it."
)
class WalletStatementAdminController(
    private val accountingReportProxy: AccountingReportProxy
) {

    @GetMapping("/daily", produces = [MediaType.APPLICATION_JSON_VALUE])
    @Operation(
        summary = "Wallet balances per day",
        description = """GET /opex/v1/admin/accounting-report/wallets/daily.
Security: Bearer admin-token required. Required authority: PERM_admin_accounting_report:read.
Behavior: One row per wallet and day: opening balance, total in, total out, closing balance and the closing value in USDT and IRT at the end of that day (now, for today). Ordered by day, owner, currency and wallet. A wallet appears from its first movement on; a day without movement carries the balance over (movements = 0).
opening + in - out = closing; a difference other than 0 means the balance was changed outside a recorded transfer.
ownerKind: ADMIN is the owner who pays manual deposits and receives manual withdrawals; an admin who never made one is shown as CUSTOMER.
Filters (all optional):
- from, to: calendar days, yyyy-MM-dd, in timezone, both inclusive, at most 366 days. Default: today.
- timezone: default Asia/Tehran.
- uuid, walletId: one owner, one wallet.
- currency, walletType (MAIN, EXCHANGE = locked in orders, CASHOUT = waiting for withdrawal), ownerKind (CUSTOMER, ADMIN, SYSTEM): repeatable or comma-separated.
- limit (1 to 5000, default 500), offset: paging; the last page has fewer rows than limit.""",
        security = [SecurityRequirement(name = "bearerAuth")],
        responses = [
            ApiResponse(
                responseCode = "200",
                description = "Successful response.",
                content = [Content(
                    mediaType = "application/json",
                    array = ArraySchema(schema = Schema(implementation = WalletDailyBalance::class))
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
    suspend fun getDailyBalances(
        @Parameter(hidden = true)
        @CurrentSecurityContext securityContext: SecurityContext,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) from: LocalDate?,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) to: LocalDate?,
        @RequestParam(required = false) timezone: String?,
        @RequestParam(required = false) uuid: String?,
        @RequestParam(required = false) currency: List<String>?,
        @RequestParam(required = false) walletType: List<String>?,
        @RequestParam(required = false) ownerKind: List<WalletOwnerKind>?,
        @RequestParam(required = false) walletId: String?,
        @RequestParam(required = false, defaultValue = "500") limit: Int,
        @RequestParam(required = false, defaultValue = "0") offset: Int
    ): List<WalletDailyBalance> {
        return accountingReportProxy.getWalletDailyBalances(
            securityContext.jwtAuthentication().tokenValue(),
            WalletStatementRequest(
                from, to, timezone, uuid, currency.orEmpty(), walletType.orEmpty(), ownerKind.orEmpty(), walletId, limit, offset
            )
        )
    }

    @GetMapping("/daily/totals", produces = [MediaType.APPLICATION_JSON_VALUE])
    @Operation(
        summary = "Daily totals for customers, admins and system",
        description = """GET /opex/v1/admin/accounting-report/wallets/daily/totals.
Security: Bearer admin-token required. Required authority: PERM_admin_accounting_report:read.
Behavior: The rows of /wallets/daily added up: one row per day, owner kind (CUSTOMER, ADMIN, SYSTEM) and currency, with the closing value in USDT and IRT at the end of that day (now, for today). wallets is how many wallets are in the row.
totalIn and totalOut include moves inside the group (an order lock, a trade between two customers); change = closing - opening is what the group really gained or lost. Wallets that never moved are not included.
Filters: the same as /wallets/daily. Not paged.
""",
        security = [SecurityRequirement(name = "bearerAuth")],
        responses = [
            ApiResponse(
                responseCode = "200",
                description = "Successful response.",
                content = [Content(
                    mediaType = "application/json",
                    array = ArraySchema(schema = Schema(implementation = WalletDailyTotal::class))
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
    suspend fun getDailyTotals(
        @Parameter(hidden = true)
        @CurrentSecurityContext securityContext: SecurityContext,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) from: LocalDate?,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) to: LocalDate?,
        @RequestParam(required = false) timezone: String?,
        @RequestParam(required = false) uuid: String?,
        @RequestParam(required = false) currency: List<String>?,
        @RequestParam(required = false) walletType: List<String>?,
        @RequestParam(required = false) ownerKind: List<WalletOwnerKind>?,
        @RequestParam(required = false) walletId: String?
    ): List<WalletDailyTotal> {
        return accountingReportProxy.getWalletDailyTotals(
            securityContext.jwtAuthentication().tokenValue(),
            WalletStatementRequest(
                from, to, timezone, uuid, currency.orEmpty(), walletType.orEmpty(), ownerKind.orEmpty(), walletId
            )
        )
    }

    @GetMapping("/movements", produces = [MediaType.APPLICATION_JSON_VALUE])
    @Operation(
        summary = "Wallet movements",
        description = """GET /opex/v1/admin/accounting-report/wallets/movements.
Security: Bearer admin-token required. Required authority: PERM_admin_accounting_report:read.
Behavior: The movements behind the daily balances, oldest first. Every transfer gives two rows, one for each wallet, so a manual deposit is an "out" row of the admin and an "in" row of the customer. Each row has the action, its id and reference, in, out, the balance before and after, the value of the balance after it, and the other side of the transfer.
action: DEPOSIT, MANUAL_DEPOSIT, REWARD, WITHDRAWAL_REQUESTED, WITHDRAWAL_ACCEPTED, WITHDRAWAL_REJECTED, WITHDRAWAL_CANCELED, WITHDRAWAL_BY_ADMIN_REQUESTED, WITHDRAWAL_BY_ADMIN_ACCEPTED, WITHDRAWAL_BY_ADMIN_REJECTED, WITHDRAWAL_BY_ADMIN_CANCELED, MANUAL_WITHDRAWAL, SWAP, SWAP_BY_ADMIN, TRADE, TRADE_FEE, ORDER_LOCKED, ORDER_UNLOCKED, UNCATEGORIZED, or the wallet's own transfer category.
actionId is the same for every movement of one action and equals the id in the accounting report; it is empty for order locks.
Filters: the same as /wallets/daily.
date is epoch millis (UTC).""",
        security = [SecurityRequirement(name = "bearerAuth")],
        responses = [
            ApiResponse(
                responseCode = "200",
                description = "Successful response.",
                content = [Content(
                    mediaType = "application/json",
                    array = ArraySchema(schema = Schema(implementation = WalletStatementMovement::class))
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
    suspend fun getMovements(
        @Parameter(hidden = true)
        @CurrentSecurityContext securityContext: SecurityContext,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) from: LocalDate?,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) to: LocalDate?,
        @RequestParam(required = false) timezone: String?,
        @RequestParam(required = false) uuid: String?,
        @RequestParam(required = false) currency: List<String>?,
        @RequestParam(required = false) walletType: List<String>?,
        @RequestParam(required = false) ownerKind: List<WalletOwnerKind>?,
        @RequestParam(required = false) walletId: String?,
        @RequestParam(required = false, defaultValue = "500") limit: Int,
        @RequestParam(required = false, defaultValue = "0") offset: Int
    ): List<WalletStatementMovement> {
        return accountingReportProxy.getWalletMovements(
            securityContext.jwtAuthentication().tokenValue(),
            WalletStatementRequest(
                from, to, timezone, uuid, currency.orEmpty(), walletType.orEmpty(), ownerKind.orEmpty(), walletId, limit, offset
            )
        )
    }
}
