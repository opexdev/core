package co.nilin.opex.api.core.inout.auth

import co.nilin.opex.api.core.inout.OTPType

data class ProvisionUserRequest(
    val firstName: String,
    val lastName: String,
    val email: String? = null,
    val mobile: String? = null,
    val otpConfig: OTPType? = null,
    val password: String? = null,
    val mustChangePassword: Boolean? = null
)

data class ProvisionUserResponse(
    val uuid: String,
    val otpConfig: OTPType,
    val mustChangePassword: Boolean,
    val passwordSet: Boolean
)

data class SendCredentialsResponse(val emailSent: Boolean)

data class UpdateUserSecurityRequest(
    val otpConfig: OTPType? = null,
    val mustChangePassword: Boolean? = null
)

data class UserSecurityResponse(
    val otpConfig: OTPType,
    val mustChangePassword: Boolean
)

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
