package co.nilin.opex.api.core.spi

import co.nilin.opex.api.core.inout.*

interface AccountingReportProxy {

    suspend fun getSummary(token: String, request: AccountingReportRequest): AccountingReportSummaryResponse

    suspend fun getReport(token: String, request: AccountingReportRequest): AccountingReportResponse

    suspend fun getExcel(token: String, level: AccountingReportLevel, request: AccountingReportRequest): AccountingReportFile

    suspend fun createExternalOperation(token: String, request: ExternalOperationRequest): ExternalOperationResult

    suspend fun getExternalOperations(token: String, request: ExternalOperationListRequest): List<ExternalOperation>

    suspend fun getExternalOperation(token: String, uuid: String): ExternalOperation

    suspend fun approveExternalOperation(token: String, uuid: String): ExternalOperation

    suspend fun reverseExternalOperation(token: String, uuid: String, reason: String): ExternalOperation

    /** Balance of every wallet per day. */
    suspend fun getWalletDailyBalances(token: String, request: WalletStatementRequest): List<WalletDailyBalance>

    /** The daily balances added up for customers, admins and the system; limit and offset are not used. */
    suspend fun getWalletDailyTotals(token: String, request: WalletStatementRequest): List<WalletDailyTotal>

    /** The movements behind the daily balances. */
    suspend fun getWalletMovements(token: String, request: WalletStatementRequest): List<WalletStatementMovement>
}
