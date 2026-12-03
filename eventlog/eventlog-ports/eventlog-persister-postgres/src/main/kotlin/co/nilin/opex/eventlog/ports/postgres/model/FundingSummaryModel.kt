package co.nilin.opex.eventlog.ports.postgres.model

import org.springframework.data.relational.core.mapping.Column
import java.math.BigDecimal
import java.time.LocalDateTime

data class FundingSummaryModel(
    val period: LocalDateTime?,
    @Column("owner_level")
    val ownerLevel: String,
    val currency: String,
    val status: String,
    @Column("operation_count")
    val operationCount: Long,
    @Column("total_amount")
    val totalAmount: BigDecimal,
    @Column("total_fee")
    val totalFee: BigDecimal
)
