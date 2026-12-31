package co.nilin.opex.wallet.ports.postgres.model

import co.nilin.opex.wallet.core.model.LimitAction
import org.springframework.data.annotation.Id
import org.springframework.data.relational.core.mapping.Table
import java.math.BigDecimal
import java.time.LocalDateTime

@Table("action_limit_usage")
data class ActionLimitUsageModel(
    @Id val id: Long?,
    val actorUuid: String,
    val action: LimitAction,
    val operationId: String,
    val currency: String,
    val amount: BigDecimal,
    val quoteCurrency: String,
    val conversionRate: BigDecimal?,
    val createdAt: LocalDateTime
)
