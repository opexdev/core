package co.nilin.opex.profile.core.data.limitation

import java.math.BigDecimal

data class ActionLimitUsageResponse(
    val rule: ActionLimitRule,
    val used: BigDecimal?,
    val remaining: BigDecimal?
)
