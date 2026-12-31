package co.nilin.opex.api.ports.opex.data

import java.math.BigDecimal

data class KlinesResponse(
    val bars: List<Bar>,
    val meta: Meta
) {
    data class Bar(
        val time: Long,
        val open: BigDecimal,
        val high: BigDecimal,
        val low: BigDecimal,
        val close: BigDecimal,
        val volume: BigDecimal
    )

    data class Meta(val noData: Boolean)
}
