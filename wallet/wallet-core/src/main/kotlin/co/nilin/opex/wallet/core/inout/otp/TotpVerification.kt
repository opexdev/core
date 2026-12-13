package co.nilin.opex.wallet.core.inout.otp

data class TotpVerification(val result: Boolean)

data class TotpStatus(val isEnabled: Boolean, val isActivated: Boolean, val label: String? = null)
