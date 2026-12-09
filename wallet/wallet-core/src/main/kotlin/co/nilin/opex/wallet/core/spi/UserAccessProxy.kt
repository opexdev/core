package co.nilin.opex.wallet.core.spi

interface UserAccessProxy {
    suspend fun getPermissions(uuid: String): Set<String>
}
