package co.nilin.opex.profile.core.spi

interface UserAccessProxy {
    suspend fun getRoles(uuid: String): List<String>
    suspend fun getPermissions(uuid: String): Set<String>
}
