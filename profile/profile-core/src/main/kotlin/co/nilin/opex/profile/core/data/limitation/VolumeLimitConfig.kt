package co.nilin.opex.profile.core.data.limitation

import java.math.BigDecimal

data class VolumeLimitConfig(
    val name: String,
    val dailyMaxAmount: BigDecimal?,
    val weeklyMaxAmount: BigDecimal?,
    val monthlyMaxAmount: BigDecimal?,
    val userLevel: String
)
