package co.nilin.opex.auth.model

data class UserAccessResponse(
    val roles: List<String>,
    /** Everything the user can do: role permissions plus extra, minus revoked, `all` expanded. */
    val permissions: List<String>,
    val extraPermissions: List<String>,
    val revokedPermissions: List<String>
)

data class UpdateUserPermissionsRequest(
    val extraPermissions: List<String> = emptyList(),
    val revokedPermissions: List<String> = emptyList()
)

/** Everything an admin may hand out, so a panel does not have to hardcode the options. */
data class AccessCatalogResponse(
    val roles: List<RoleCatalogEntry>,
    val permissions: PermissionCatalog
)

data class RoleCatalogEntry(
    val name: String,
    /** Permissions the role carries, read from its Keycloak `permissions` attribute. */
    val permissions: List<String>
)

data class PermissionCatalog(
    val user: List<String>,
    val admin: List<String>,
    val service: List<String>
)
