package co.nilin.opex.wallet.core.spi

data class TransferRecipient(val uuid: String, val firstName: String?, val lastName: String?)

interface UserAccessProxy {
    suspend fun findRecipient(token: String, username: String): TransferRecipient

    suspend fun getPermissions(uuid: String): Set<String>
}
