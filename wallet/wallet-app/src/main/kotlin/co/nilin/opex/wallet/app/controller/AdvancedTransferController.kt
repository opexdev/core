package co.nilin.opex.wallet.app.controller

import co.nilin.opex.common.OpexError
import co.nilin.opex.wallet.app.dto.ReservedTransferResponse
import co.nilin.opex.wallet.app.dto.TransferPreEvaluateResponse
import co.nilin.opex.wallet.app.dto.TransferReserveRequest
import co.nilin.opex.wallet.app.dto.UserSwapTransactionRequest
import co.nilin.opex.wallet.app.dto.UserTransactionRequest
import co.nilin.opex.wallet.app.service.TransferService
import co.nilin.opex.wallet.core.inout.SwapResponse
import co.nilin.opex.wallet.core.inout.TransferResult
import co.nilin.opex.wallet.core.model.WalletType
import co.nilin.opex.wallet.core.spi.ReservedTransferManager
import io.swagger.annotations.ApiResponse
import io.swagger.annotations.Example
import io.swagger.annotations.ExampleProperty
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.security.core.annotation.CurrentSecurityContext
import org.springframework.security.core.context.SecurityContext
import org.springframework.web.bind.annotation.*
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

@RestController
class AdvancedTransferController {

    @Autowired
    lateinit var transferService: TransferService

    @Autowired
    lateinit var reservedTransferManager: ReservedTransferManager

    @GetMapping("/v3/amount/{amount}_{symbol}/{destSymbol}")
    @ApiResponse(
        message = "OK",
        code = 200,
        examples = Example(
            ExampleProperty(
                value = "{ \"destAmount\": \"111\"}",
                mediaType = "application/json"
            )
        )
    )
    suspend fun calculateDestinationAmount(
        @PathVariable symbol: String,
        @PathVariable amount: BigDecimal,
        @PathVariable destSymbol: String,
    ): TransferPreEvaluateResponse {
        return TransferPreEvaluateResponse(transferService.calculateDestinationAmount(symbol, amount, destSymbol))
    }

    @GetMapping("/v3/amount/{symbol}/{amount}_{destSymbol}")
    @ApiResponse(
        message = "OK",
        code = 200,
        examples = Example(
            ExampleProperty(
                value = "{ \"destAmount\": \"111\"}",
                mediaType = "application/json"
            )
        )
    )
    suspend fun calculateSourceAmount(
        @PathVariable symbol: String,
        @PathVariable amount: BigDecimal,
        @PathVariable destSymbol: String,
    ): TransferPreEvaluateResponse {
        return TransferPreEvaluateResponse(transferService.calculateSourceAmount(symbol, amount, destSymbol))
    }

    @PostMapping("/v3/transfer/reserve")
    @ApiResponse(
        message = "OK",
        code = 200,
        examples = Example(
            ExampleProperty(
                value = "{ \"reserveUuid\": \"214234\"," +
                        "  \"guaranteedDestAmount\": \"1000\"}",
                mediaType = "application/json"
            )
        )
    )
    suspend fun reserve(
        @RequestBody request: TransferReserveRequest,
        @CurrentSecurityContext securityContext: SecurityContext?
    ): ReservedTransferResponse {
        val userUuid = securityContext?.authentication?.takeIf { it.isAuthenticated }?.name
            ?: throw OpexError.Forbidden.exception()
        if (request.senderUuid != userUuid || request.receiverUuid != userUuid) {
            throw OpexError.Forbidden.exception()
        }

        return transferService.reserveTransfer(
            request.sourceAmount,
            request.sourceSymbol,
            request.destSymbol,
            userUuid,
            WalletType.MAIN,
            userUuid,
            WalletType.MAIN
        )
    }

    @PostMapping("/v3/transfer/{reserveUuid}")
    @ApiResponse(
        message = "OK",
        code = 200,
        examples = Example(
            ExampleProperty(
                value = "{}",
                mediaType = "application/json"
            )
        )
    )
    suspend fun finalizeTransfer(
        @PathVariable reserveUuid: String,
        @RequestParam description: String?,
        @RequestParam transferRef: String?,
        @CurrentSecurityContext securityContext: SecurityContext?
    ): TransferResult {
        return transferService.advanceTransfer(
            reserveUuid,
            description,
            transferRef,
            securityContext?.authentication?.name
        ).transferResult
    }

    @PostMapping("/v1/swap/history")
    @ApiResponse(
        message = "OK",
        code = 200,
        examples = Example(
            ExampleProperty(
                value = "{}",
                mediaType = "application/json"
            )
        )
    )
    suspend fun getSwapHistory(
        @CurrentSecurityContext securityContext: SecurityContext,
        @RequestBody request: UserSwapTransactionRequest

    ): List<SwapResponse>? {
        return with(request) {
            reservedTransferManager.findByCriteria(
                securityContext.authentication.name,
                sourceSymbol,
                destSymbol,
                startTime?.let {
                    LocalDateTime.ofInstant(
                        Instant.ofEpochMilli(it),
                        ZoneId.systemDefault()
                    )
                },
                endTime?.let {
                    LocalDateTime.ofInstant(
                        Instant.ofEpochMilli(it),
                        ZoneId.systemDefault()
                    )
                },
                limit ?: 10,
                offset ?: 0,
                ascendingByTime,
                status
            )
        }
    }

    @PostMapping("/v1/swap/history/count")
    suspend fun getSwapHistoryCount(
        @CurrentSecurityContext securityContext: SecurityContext,
        @RequestBody request: UserSwapTransactionRequest

    ): Long {
        return with(request) {
            reservedTransferManager.countByCriteria(
                securityContext.authentication.name,
                sourceSymbol,
                destSymbol,
                startTime?.let {
                    LocalDateTime.ofInstant(
                        Instant.ofEpochMilli(it),
                        ZoneId.systemDefault()
                    )
                },
                endTime?.let {
                    LocalDateTime.ofInstant(
                        Instant.ofEpochMilli(it),
                        ZoneId.systemDefault()
                    )
                },
                status
            )
        }
    }

}