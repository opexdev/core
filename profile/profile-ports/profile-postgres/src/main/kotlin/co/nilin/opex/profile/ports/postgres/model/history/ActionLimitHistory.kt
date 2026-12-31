package co.nilin.opex.profile.ports.postgres.model.history

import co.nilin.opex.profile.core.data.limitation.*
import org.springframework.data.annotation.Id
import org.springframework.data.relational.core.mapping.Table
import java.math.BigDecimal
import java.time.LocalDateTime

@Table("action_limit_history")
data class ActionLimitHistory(
    @Id val revision: Long?,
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
