package co.nilin.opex.wallet.core.spi

import java.math.BigDecimal

fun interface ActionLimitPriceProvider {
    suspend fun getConversionRate(currency: String, quoteCurrency: String): BigDecimal?
}
