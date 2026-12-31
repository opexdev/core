package co.nilin.opex.profile.core.data.limitation

import co.nilin.opex.common.OpexError

fun ActionLimitRequest.validate(quoteCurrency: String) {
    fun checkField(valid: Boolean) {
        if (!valid) throw OpexError.InvalidRequestBody.exception()
    }
    checkField(validFrom == null || validUntil == null || validFrom < validUntil)
    checkField(value.signum() >= 0)
    checkField(valueCurrency == quoteCurrency)
}
