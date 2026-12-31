package co.nilin.opex.wallet.core.inout

import co.nilin.opex.wallet.core.model.LimitAction
import java.math.BigDecimal

data class ActionLimitCommand(
    val actorUuid: String,
    val action: LimitAction,
    val amount: BigDecimal,
    val currency: String,
    val userLevel: String? = null
)
