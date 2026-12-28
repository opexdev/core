package co.nilin.opex.profile.core.data.limitation

import java.math.BigDecimal

data class DefaultActionLimit(
    val id: Long,
    val userLevel: String,
    val action: LimitAction,
    val name: String,
    val period: LimitPeriod,
    val value: BigDecimal
)
