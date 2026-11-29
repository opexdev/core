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
}
