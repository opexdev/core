package co.nilin.opex.wallet.core.inout

import java.math.BigDecimal

data class ImpersonateWithdrawCommand(
    val userUuid: String,
    val currency: String,
    val amount: BigDecimal,
    val fee: BigDecimal,
    val destAddress: String,
    val destNote: String?,
    val gatewayUuid: String,
    val applicator: String,
)
