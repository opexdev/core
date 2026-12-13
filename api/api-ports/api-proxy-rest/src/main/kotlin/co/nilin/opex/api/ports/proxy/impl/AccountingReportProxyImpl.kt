package co.nilin.opex.api.ports.proxy.impl

import co.nilin.opex.api.core.inout.*
import co.nilin.opex.api.core.spi.AccountingReportProxy
import co.nilin.opex.api.ports.proxy.data.ExternalOperationCommandBody
import co.nilin.opex.common.OpexError
import co.nilin.opex.common.utils.LoggerDelegate
import kotlinx.coroutines.reactive.awaitFirstOrElse
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.beans.factory.annotation.Value
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.stereotype.Component
import org.springframework.web.reactive.function.client.WebClient
import org.springframework.web.reactive.function.client.bodyToMono
import org.springframework.web.util.UriBuilder
import reactor.core.publisher.Mono
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

@Component
class AccountingReportProxyImpl(
    @Qualifier("accountingReportWebClient") private val webClient: WebClient
) : AccountingReportProxy {

    private val logger by LoggerDelegate()

    @Value("\${app.accounting-report.url}")
    private lateinit var baseUrl: String

    companion object {
        private const val EXCEL_MEDIA_TYPE = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        private const val INVALID_STATEMENT_FILTER =
            "Invalid filter: from must not be after to, at most 366 days; limit 1 to 5000; offset not negative; timezone like Asia/Tehran"

        /** accounting-report reads times as ISO local date-time in UTC. */
        private val UTC_DATE_TIME: DateTimeFormatter =
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS").withZone(ZoneOffset.UTC)

        private fun Long.toUtcDateTime(): String = UTC_DATE_TIME.format(Instant.ofEpochMilli(this))
    }

    override suspend fun getSummary(token: String, request: AccountingReportRequest): AccountingReportSummaryResponse {
        return webClient.get()
            .uri("$baseUrl/api/v1/accounting-report/summary") { reportParams(it, request).build() }
            .accept(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .retrieve()
            .onStatus({ it.isError }, { it.createException() })
            .bodyToMono<AccountingReportSummaryResponse>()
            .awaitFirstOrElse { throw OpexError.BadRequest.exception("Failed to get accounting report summary") }
    }

    override suspend fun getReport(token: String, request: AccountingReportRequest): AccountingReportResponse {
        return webClient.get()
            .uri("$baseUrl/api/v1/accounting-report/report") { reportParams(it, request).build() }
            .accept(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .retrieve()
            .onStatus({ it.isError }, { it.createException() })
            .bodyToMono<AccountingReportResponse>()
            .awaitFirstOrElse { throw OpexError.BadRequest.exception("Failed to get accounting report") }
    }

    override suspend fun getExcel(
        token: String,
        level: AccountingReportLevel,
        request: AccountingReportRequest
    ): AccountingReportFile {
        return webClient.get()
            .uri("$baseUrl/api/v1/accounting-report/excel") {
                it.queryParam("level", level.name)
                reportParams(it, request).build()
            }
            .accept(MediaType.parseMediaType(EXCEL_MEDIA_TYPE), MediaType.APPLICATION_JSON)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .exchangeToMono { response ->
                if (response.statusCode().isError) {
                    response.createException().flatMap { Mono.error(it) }
                } else {
                    response.toEntity(ByteArray::class.java)
                }
            }
            .map { entity ->
                AccountingReportFile(
                    fileName = entity.headers.contentDisposition.filename
                        ?: "accounting-report_${level.name.lowercase()}.xlsx",
                    content = entity.body ?: ByteArray(0)
                )
            }
            .awaitFirstOrElse { throw OpexError.BadRequest.exception("Failed to get accounting report excel") }
    }

    override suspend fun createExternalOperation(token: String, request: ExternalOperationRequest): ExternalOperationResult {
        return webClient.post()
            .uri("$baseUrl/admin/v1/external-operations")
            .accept(MediaType.APPLICATION_JSON)
            .contentType(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .bodyValue(ExternalOperationCommandBody.of(request, request.occurredAt.toUtcDateTime()))
            .retrieve()
            .onStatus({ it.isError }, { it.createException() })
            .bodyToMono<ExternalOperationResult>()
            .awaitFirstOrElse { throw OpexError.BadRequest.exception("Failed to create external operation") }
    }

    override suspend fun getExternalOperations(
        token: String,
        request: ExternalOperationListRequest
    ): List<ExternalOperation> {
        return webClient.get()
            .uri("$baseUrl/admin/v1/external-operations") {
                request.from?.let { from -> it.queryParam("from", from.toUtcDateTime()) }
                request.to?.let { to -> it.queryParam("to", to.toUtcDateTime()) }
                if (!request.platform.isNullOrEmpty()) it.queryParam("platform", request.platform!!.joinToString(","))
                if (!request.type.isNullOrEmpty()) it.queryParam("type", request.type!!.joinToString(",") { t -> t.name })
                if (!request.currency.isNullOrEmpty()) it.queryParam("currency", request.currency!!.joinToString(","))
                if (!request.status.isNullOrEmpty()) it.queryParam("status", request.status!!.joinToString(",") { s -> s.name })
                request.relatedOperationId?.let { id -> it.queryParam("relatedOperationId", id) }
                it.queryParam("ascendingByTime", request.ascendingByTime)
                it.queryParam("limit", request.limit)
                it.queryParam("offset", request.offset)
                it.build()
            }
            .accept(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .retrieve()
            .onStatus({ it.isError }, { it.createException() })
            .bodyToMono<List<ExternalOperation>>()
            .awaitFirstOrElse { throw OpexError.BadRequest.exception("Failed to get external operations") }
    }

    override suspend fun getExternalOperation(token: String, uuid: String): ExternalOperation {
        return webClient.get()
            .uri("$baseUrl/admin/v1/external-operations/$uuid")
            .accept(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .retrieve()
            .onStatus({ it.isError }, { it.createException() })
            .bodyToMono<ExternalOperation>()
            .awaitFirstOrElse { throw OpexError.BadRequest.exception("Failed to get external operation $uuid") }
    }

    override suspend fun approveExternalOperation(token: String, uuid: String): ExternalOperation {
        return webClient.post()
            .uri("$baseUrl/admin/v1/external-operations/$uuid/approve")
            .accept(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .retrieve()
            .onStatus({ it.isError }, { it.createException() })
            .bodyToMono<ExternalOperation>()
            .awaitFirstOrElse { throw OpexError.BadRequest.exception("Failed to approve external operation $uuid") }
    }

    override suspend fun reverseExternalOperation(token: String, uuid: String, reason: String): ExternalOperation {
        return webClient.post()
            .uri("$baseUrl/admin/v1/external-operations/$uuid/reverse")
            .accept(MediaType.APPLICATION_JSON)
            .contentType(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .bodyValue(ReverseExternalOperationRequest(reason))
            .retrieve()
            .onStatus({ it.isError }, { it.createException() })
            .bodyToMono<ExternalOperation>()
            .awaitFirstOrElse { throw OpexError.BadRequest.exception("Failed to reverse external operation $uuid") }
    }

    override suspend fun getWalletDailyBalances(token: String, request: WalletStatementRequest): List<WalletDailyBalance> {
        return webClient.get()
            .uri("$baseUrl/api/v1/accounting-report/wallets/daily") { statementParams(it, request).build() }
            .accept(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .retrieve()
            .onStatus({ it == HttpStatus.BAD_REQUEST }, { Mono.error(OpexError.BadRequest.exception(INVALID_STATEMENT_FILTER)) })
            .onStatus({ it.isError }, { it.createException() })
            .bodyToMono<List<WalletDailyBalance>>()
            .awaitFirstOrElse { throw OpexError.BadRequest.exception("Failed to get wallet daily balances") }
    }

    override suspend fun getWalletDailyTotals(token: String, request: WalletStatementRequest): List<WalletDailyTotal> {
        return webClient.get()
            .uri("$baseUrl/api/v1/accounting-report/wallets/daily/totals") { statementParams(it, request).build() }
            .accept(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .retrieve()
            .onStatus({ it == HttpStatus.BAD_REQUEST }, { Mono.error(OpexError.BadRequest.exception(INVALID_STATEMENT_FILTER)) })
            .onStatus({ it.isError }, { it.createException() })
            .bodyToMono<List<WalletDailyTotal>>()
            .awaitFirstOrElse { throw OpexError.BadRequest.exception("Failed to get wallet daily totals") }
    }

    override suspend fun getWalletMovements(token: String, request: WalletStatementRequest): List<WalletStatementMovement> {
        return webClient.get()
            .uri("$baseUrl/api/v1/accounting-report/wallets/movements") { statementParams(it, request).build() }
            .accept(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .retrieve()
            .onStatus({ it == HttpStatus.BAD_REQUEST }, { Mono.error(OpexError.BadRequest.exception(INVALID_STATEMENT_FILTER)) })
            .onStatus({ it.isError }, { it.createException() })
            .bodyToMono<List<WalletStatementMovement>>()
            .awaitFirstOrElse { throw OpexError.BadRequest.exception("Failed to get wallet movements") }
    }

    private fun statementParams(builder: UriBuilder, request: WalletStatementRequest): UriBuilder {
        builder.queryParam("limit", request.limit).queryParam("offset", request.offset)
        request.from?.let { builder.queryParam("from", it) }
        request.to?.let { builder.queryParam("to", it) }
        request.timezone?.let { builder.queryParam("timezone", it) }
        request.uuid?.let { builder.queryParam("uuid", it) }
        request.walletId?.let { builder.queryParam("walletId", it) }
        if (request.currency.isNotEmpty()) builder.queryParam("currency", request.currency.joinToString(","))
        if (request.walletType.isNotEmpty()) builder.queryParam("walletType", request.walletType.joinToString(","))
        if (request.ownerKind.isNotEmpty()) builder.queryParam("ownerKind", request.ownerKind.joinToString(",") { it.name })
        return builder
    }

    private fun reportParams(builder: UriBuilder, request: AccountingReportRequest): UriBuilder {
        request.from?.let { builder.queryParam("from", it.toUtcDateTime()) }
        request.to?.let { builder.queryParam("to", it.toUtcDateTime()) }
        request.uuid?.let { builder.queryParam("uuid", it) }
        if (!request.currency.isNullOrEmpty()) builder.queryParam("currency", request.currency!!.joinToString(","))
        if (!request.ownerLevel.isNullOrEmpty()) builder.queryParam("ownerLevel", request.ownerLevel!!.joinToString(","))
        return builder
    }
}
