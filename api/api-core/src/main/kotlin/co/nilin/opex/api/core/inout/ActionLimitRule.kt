package co.nilin.opex.api.core.inout

import java.math.BigDecimal

data class ActionLimitRule(
    val id: Long,
    val action: LimitAction,
    val period: LimitPeriod,
    val value: BigDecimal,
    val valueCurrency: String,
)
