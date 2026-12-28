package co.nilin.opex.profile.core.data.limitation

import java.math.BigDecimal
import java.time.LocalDateTime

data class ActionLimitRequest(
    val action: LimitAction,
    val period: LimitPeriod,
    val value: BigDecimal,
    val valueCurrency: String,
    val enabled: Boolean = true,
    val validFrom: LocalDateTime? = null,
    val validUntil: LocalDateTime? = null,
    val description: String? = null
)
