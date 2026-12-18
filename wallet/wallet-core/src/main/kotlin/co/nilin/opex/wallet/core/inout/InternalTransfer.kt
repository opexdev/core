package co.nilin.opex.wallet.core.inout

data class RecipientName(val firstName: String?, val lastName: String?)

data class InternalAddressRequest(val address: String, val network: String, val memo: String? = null)
