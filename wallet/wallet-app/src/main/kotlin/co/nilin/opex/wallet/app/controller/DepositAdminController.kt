package co.nilin.opex.wallet.app.controller

import co.nilin.opex.wallet.app.dto.AdminSearchDepositRequest
import co.nilin.opex.wallet.app.dto.ManualTransferRequest
import co.nilin.opex.wallet.app.dto.TerminalLocalizationResponse
import co.nilin.opex.wallet.app.service.DepositService
import co.nilin.opex.wallet.app.utils.getActionLimitUserLevel
import co.nilin.opex.wallet.core.inout.*
import co.nilin.opex.wallet.core.spi.GatewayTerminalManager
import co.nilin.opex.wallet.core.spi.TerminalManager
import io.swagger.annotations.ApiResponse
import io.swagger.annotations.Example
import io.swagger.annotations.ExampleProperty
import org.springframework.security.core.annotation.CurrentSecurityContext
import org.springframework.security.core.context.SecurityContext
import org.springframework.web.bind.annotation.*
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.*

@RestController
@RequestMapping("/admin/deposit")

class DepositAdminController(
    private val depositService: DepositService,
    private val terminalManager: TerminalManager,
    private val gatewayTerminalManager: GatewayTerminalManager
) {


    @PostMapping("/manually/{amount}_{symbol}/{receiverUuid}")
    @ApiResponse(
        message = "OK",
        code = 200,
        examples = Example(
            ExampleProperty(
                value = "{ }",
                mediaType = "application/json"
            )
        )
    )
    suspend fun depositManually(
        @PathVariable("symbol") symbol: String,
        @PathVariable("receiverUuid") receiverUuid: String,
        @PathVariable("amount") amount: BigDecimal,
        @RequestBody request: ManualTransferRequest,
        @CurrentSecurityContext securityContext: SecurityContext
    ): TransferResult? {
        return depositService.depositManually(
            symbol, receiverUuid,
            securityContext.authentication.name, amount, request, securityContext.getActionLimitUserLevel()
        )
    }

    @Deprecated("endpoint changed")
    @PostMapping("/search")
    suspend fun search(
        @RequestParam offset: Int,
        @RequestParam size: Int,
        @RequestBody body: AdminSearchDepositRequest
    ): List<DepositAdminResponse> {
        return depositService.searchDeposit(
            body.uuid,
            body.currency,
            body.sourceAddress,
            body.transactionRef,
            body.startTime?.let {
                LocalDateTime.ofInstant(Instant.ofEpochMilli(body.startTime), ZoneId.systemDefault())
            },
            body.endTime?.let {
                LocalDateTime.ofInstant(Instant.ofEpochMilli(body.endTime), ZoneId.systemDefault())
            },
            body.status,
            offset,
            size,
            body.ascendingByTime,
        )
    }

    @PostMapping("/history")
    suspend fun getDepositHistory(
        @RequestParam offset: Int,
        @RequestParam size: Int,
        @RequestBody body: AdminSearchDepositRequest
    ): List<DepositAdminResponse> {
        return depositService.searchDeposit(
            body.uuid,
            body.currency,
            body.sourceAddress,
            body.transactionRef,
            body.startTime?.let {
                LocalDateTime.ofInstant(Instant.ofEpochMilli(body.startTime), ZoneId.systemDefault())
            },
            body.endTime?.let {
                LocalDateTime.ofInstant(Instant.ofEpochMilli(body.endTime), ZoneId.systemDefault())
            },
            body.status,
            offset,
            size,
            body.ascendingByTime,
        )
    }


    @PostMapping("/terminal")
    suspend fun registerTerminal(
        @RequestBody body: TerminalCommand,
        @CurrentSecurityContext securityContext: SecurityContext
    ): TerminalCommand? {
        return terminalManager.save(
            body.apply { uuid = UUID.randomUUID().toString() },
            securityContext.authentication.name
        )
    }


    @PutMapping("/terminal/{uuid}")
    suspend fun updateTerminal(
        @PathVariable("uuid") terminalUuid: String,
        @RequestBody body: TerminalCommand,
        @CurrentSecurityContext securityContext: SecurityContext
    ): TerminalCommand? {
        return terminalManager.update(body.apply { uuid = terminalUuid }, securityContext.authentication.name)
    }


    @DeleteMapping("/terminal/{uuid}")
    suspend fun deleteTerminal(
        @PathVariable("uuid") terminalUuid: String,
        @CurrentSecurityContext securityContext: SecurityContext,
    ) {
        terminalManager.delete(terminalUuid, securityContext.authentication.name)
    }

    @GetMapping("/terminal")
    suspend fun getTerminal(
    ): List<TerminalCommand>? {
        return terminalManager.fetchTerminal()
    }

    @GetMapping("/terminal/{uuid}")
    suspend fun getTerminal(
        @PathVariable("uuid") terminalUuid: String,
    ): TerminalCommand? {
        return terminalManager.fetchTerminal(terminalUuid)
    }

    @GetMapping("/terminal/{uuid}/gateway")
    suspend fun getGatewayTerminal(
        @PathVariable("uuid") terminalUuid: String,
    ): List<CurrencyGatewayCommand>? {
        return gatewayTerminalManager.getAssignedGatewayToTerminal(terminalUuid)
    }

    @PostMapping("/terminal/{uuid}/localization")
    suspend fun saveTerminalLocalization(
        @PathVariable("uuid") terminalUuid: String,
        @RequestBody terminalLocalizations: List<TerminalLocalizationCommand>,
        @CurrentSecurityContext securityContext: SecurityContext
    ): TerminalLocalizationResponse {
        val terminalLocalizations = terminalManager.saveTerminalLocalizations(terminalUuid, terminalLocalizations, securityContext.authentication.name)
        return TerminalLocalizationResponse(terminalUuid, terminalLocalizations)
    }

    @GetMapping("/terminal/{uuid}/localization")
    suspend fun getTerminalLocalization(
        @PathVariable("uuid") terminalUuid: String
    ): TerminalLocalizationResponse {
        val terminalLocalizations = terminalManager.fetchTerminalLocalizations(terminalUuid)
        return TerminalLocalizationResponse(terminalUuid, terminalLocalizations)
    }

    @DeleteMapping("/terminal/localization/{id}")
    suspend fun deleteTerminalLocalization(
        @PathVariable("id") id: Long,
        @CurrentSecurityContext securityContext: SecurityContext,
    ) {
        terminalManager.deleteTerminalLocalizations(id, securityContext.authentication.name)
    }
}
