package co.nilin.opex.eventlog.ports.postgres.model

import org.springframework.data.relational.core.mapping.Column
import java.math.BigDecimal
import java.time.LocalDateTime

data class SwapSummaryModel(
    val period: LocalDateTime?,
    @Column("owner_level")
    val ownerLevel: String,
    @Column("source_currency")
    val sourceCurrency: String,
    @Column("dest_currency")
    val destCurrency: String,
    @Column("swap_count")
    val swapCount: Long,
    @Column("total_source_amount")
    val totalSourceAmount: BigDecimal,
    @Column("total_dest_amount")
    val totalDestAmount: BigDecimal
)
