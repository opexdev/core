package co.nilin.opex.eventlog.ports.postgres.model

import org.springframework.data.relational.core.mapping.Column
import java.math.BigDecimal
import java.time.LocalDateTime

data class RichTradeSummaryModel(
    val period: LocalDateTime?,
    @Column("owner_level")
    val ownerLevel: String,
    /** TAKER or MAKER: the participant this row counts the trade for. */
    val role: String,
    val symbol: String,
    @Column("base_currency")
    val baseCurrency: String,
    @Column("quote_currency")
    val quoteCurrency: String,
    @Column("trade_count")
    val tradeCount: Long,
    @Column("base_volume")
    val baseVolume: BigDecimal,
    @Column("quote_volume")
    val quoteVolume: BigDecimal
)
