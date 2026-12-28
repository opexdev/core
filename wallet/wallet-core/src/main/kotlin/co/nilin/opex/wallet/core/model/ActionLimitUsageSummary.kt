package co.nilin.opex.wallet.core.model

import java.math.BigDecimal

data class ActionLimitUsageSummary(val used: BigDecimal, val missingRate: Boolean)
