package co.nilin.opex.wallet.core.inout

import co.nilin.opex.wallet.core.model.LimitAction
import co.nilin.opex.wallet.core.model.LimitPeriod

data class ResetActionLimitUsageRequest(val action: LimitAction, val period: LimitPeriod)
