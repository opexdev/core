package co.nilin.opex.eventlog.ports.postgres.model

import org.springframework.data.relational.core.mapping.Column
import java.math.BigDecimal
import java.time.LocalDateTime

data class SwapMarketPriceModel(
    @Column("tx_id")
    val txId: String,
    @Column("base_asset")
    val baseAsset: String,
    @Column("quote_asset")
    val quoteAsset: String,
    @Column("matched_price")
    val matchedPrice: BigDecimal,
    @Column("trade_date_time")
    val tradeDateTime: LocalDateTime
)
