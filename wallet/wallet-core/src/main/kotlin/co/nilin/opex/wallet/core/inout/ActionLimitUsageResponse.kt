package co.nilin.opex.wallet.core.inout

import co.nilin.opex.wallet.core.model.ActionLimitRule
import java.math.BigDecimal

data class ActionLimitUsageResponse(val rule: ActionLimitRule, val used: BigDecimal?, val remaining: BigDecimal?)
