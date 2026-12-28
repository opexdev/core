package co.nilin.opex.api.core.inout

data class ResetActionLimitUsageRequest(val action: LimitAction, val period: LimitPeriod)
