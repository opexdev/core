package co.nilin.opex.api.core.spi

import co.nilin.opex.api.core.inout.*
import java.math.BigDecimal

interface MatchingGatewayProxy {

    suspend fun createNewOrder(
        uuid: String?,
        pair: String,
        price: BigDecimal,
        quantity: BigDecimal,
        direction: OrderDirection,
        matchConstraint: MatchConstraint?,
        orderType: MatchingOrderType,
        userLevel: String,
        token: String?
    ): OrderSubmitResult?

    suspend fun cancelOrder(
        ouid: String,
        uuid: String,
        orderId: Long,
        symbol: String,
        token: String?
    ): OrderSubmitResult?

    suspend fun getPairSettings(): List<PairSetting>
    suspend fun getNewestPairs(pairs: Set<String>, quote: String?, limit: Int): List<NewestPair>
}