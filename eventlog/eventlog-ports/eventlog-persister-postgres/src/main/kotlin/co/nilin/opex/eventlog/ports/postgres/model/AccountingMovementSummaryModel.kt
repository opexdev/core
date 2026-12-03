package co.nilin.opex.eventlog.ports.postgres.model

import org.springframework.data.relational.core.mapping.Column
import java.math.BigDecimal
import java.time.LocalDateTime

data class AccountingMovementSummaryModel(
    val period: LocalDateTime?,
    val currency: String,
    val type: String,
    val side: String?,
    @Column("sender_owner_level")
    val senderOwnerLevel: String,
    @Column("receiver_owner_level")
    val receiverOwnerLevel: String,
    @Column("movement_count")
    val movementCount: Long,
    @Column("total_amount")
    val totalAmount: BigDecimal
)
