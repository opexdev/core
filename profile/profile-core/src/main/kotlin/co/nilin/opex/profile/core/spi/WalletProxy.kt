package co.nilin.opex.profile.core.spi

import co.nilin.opex.profile.core.data.limitation.ActionLimitRule
import co.nilin.opex.profile.core.data.limitation.ActionLimitUsageResponse
import co.nilin.opex.profile.core.data.limitation.ResetActionLimitUsageRequest

interface WalletProxy {
    suspend fun getActionLimitUsage(userId: String, rules: List<ActionLimitRule>): List<ActionLimitUsageResponse>
    suspend fun resetActionLimitUsage(userId: String, resetBy: String, request: ResetActionLimitUsageRequest)
}
