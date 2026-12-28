package co.nilin.opex.wallet.core.model

import java.math.BigDecimal

data class ActionLimitRule(
    val id: Long,
    val action: LimitAction,
    val period: LimitPeriod,
    val value: BigDecimal,
    val valueCurrency: String,
)
