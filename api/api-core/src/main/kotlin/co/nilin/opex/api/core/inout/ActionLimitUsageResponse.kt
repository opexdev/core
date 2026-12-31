package co.nilin.opex.api.core.inout

import java.math.BigDecimal

data class ActionLimitUsageResponse(
    val rule: ActionLimitRule,
    val used: BigDecimal?,
    val remaining: BigDecimal?
)
