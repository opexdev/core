package co.nilin.opex.api.core.inout

import java.math.BigDecimal
import java.time.LocalDateTime

data class ActionLimitResponse(
    val id: Long,
    val userId: String,
    val action: LimitAction,
    val period: LimitPeriod,
    val value: BigDecimal,
    val valueCurrency: String,
    val enabled: Boolean,
    val validFrom: LocalDateTime?,
    val validUntil: LocalDateTime?,
    val description: String?,
    val createdBy: String,
    val updatedBy: String,
    val createDate: LocalDateTime,
    val lastUpdateDate: LocalDateTime
)
