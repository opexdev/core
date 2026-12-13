package co.nilin.opex.wallet.app.dto

import java.math.BigDecimal

data class ImpersonateWithdrawRequest(
    val userUuid: String,
    val currency: String,
    val amount: BigDecimal,
    val fee: BigDecimal,
    val destAddress: String,
    val destNote: String? = null,
    val gatewayUuid: String,
)
