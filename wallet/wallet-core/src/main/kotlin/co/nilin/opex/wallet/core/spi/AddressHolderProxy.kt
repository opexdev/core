package co.nilin.opex.wallet.core.spi

data class InternalAddress(val internal: Boolean, val uuid: String?)

interface AddressHolderProxy {
    suspend fun findHolder(token: String, address: String, chain: String, memo: String?): InternalAddress
}
