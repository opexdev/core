package co.nilin.opex.price.ports.postgres.model

import org.springframework.data.relational.core.mapping.Column
import java.math.BigDecimal
import java.time.LocalDateTime

data class PriceAtModel(
    val idx: Long,
    val symbol: String,
    val price: BigDecimal?,
    @Column("created_date") val createdDate: LocalDateTime?,
    val source: String?
)
