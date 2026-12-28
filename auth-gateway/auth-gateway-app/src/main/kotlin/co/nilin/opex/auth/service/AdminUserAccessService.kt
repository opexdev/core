package co.nilin.opex.auth.service

import co.nilin.opex.auth.model.AccessCatalogResponse
import co.nilin.opex.auth.model.PermissionCatalog
import co.nilin.opex.auth.model.RoleCatalogEntry
import co.nilin.opex.auth.model.UpdateUserPermissionsRequest
import co.nilin.opex.auth.model.UserAccessResponse
import co.nilin.opex.auth.proxy.KeycloakProxy
import co.nilin.opex.common.OpexError
import co.nilin.opex.common.security.Permissions
import co.nilin.opex.common.security.TokenVersionStore
import co.nilin.opex.common.security.perm
import co.nilin.opex.common.utils.LoggerDelegate
import kotlinx.coroutines.runBlocking
import org.springframework.boot.context.event.ApplicationReadyEvent
import org.springframework.context.event.EventListener
import org.springframework.security.core.Authentication
import org.springframework.stereotype.Service

/**
 * Per-user access overrides kept as Keycloak user attributes and applied by the
 * role-attributes-mapper: effective = role permissions + extra_permissions - revoked_permissions.
 */
@Service
class AdminUserAccessService(
    private val keycloakProxy: KeycloakProxy,
    private val tokenVersionStore: TokenVersionStore
) {
    private val logger by LoggerDelegate()

    companion object {
        const val EXTRA_ATTRIBUTE = "extra_permissions"
        const val REVOKED_ATTRIBUTE = "revoked_permissions"

        /** Roles an admin with admin_role:write may hand out. Level roles follow KYC and are never set here. */
        fun isAssignableRole(role: String) =
            role == "super-admin" || role.startsWith("admin-") || role.startsWith("svc-")
    }

    /** Without these declared in the realm user profile, Keycloak silently drops the overrides on save. */
    @EventListener(ApplicationReadyEvent::class)
    fun declareOverrideAttributes() {
        try {
            runBlocking { keycloakProxy.ensureUserProfileAttributes(listOf(EXTRA_ATTRIBUTE, REVOKED_ATTRIBUTE)) }
        } catch (e: Exception) {
            logger.error("Could not declare {} / {} in the Keycloak user profile; permission overrides will not persist", EXTRA_ATTRIBUTE, REVOKED_ATTRIBUTE, e)
        }
    }

    suspend fun getAccess(uuid: String): UserAccessResponse {
        keycloakProxy.findUserByUuid(uuid) ?: throw OpexError.UserNotFound.exception()
        val roles = keycloakProxy.getRealmRoleNames(uuid).sorted()
        val extra = keycloakProxy.getAttributeValues(uuid, EXTRA_ATTRIBUTE)
        val revoked = keycloakProxy.getAttributeValues(uuid, REVOKED_ATTRIBUTE)

        return UserAccessResponse(
            roles = roles,
            permissions = effectivePermissions(uuid, extra, revoked),
            extraPermissions = extra,
            revokedPermissions = revoked
        )
    }
    suspend fun getRoles(uuid: String): List<String> = keycloakProxy.getEffectiveRoleNames(uuid)

    suspend fun getPermissions(uuid: String): List<String> {
        val overrides = keycloakProxy.getAttributeValuesOrNull(uuid, listOf(EXTRA_ATTRIBUTE, REVOKED_ATTRIBUTE))
            ?: throw OpexError.UserNotFound.exception()
        return effectivePermissions(uuid, overrides.getValue(EXTRA_ATTRIBUTE), overrides.getValue(REVOKED_ATTRIBUTE))
    }

    suspend fun getCatalog(): AccessCatalogResponse {
        val roles = keycloakProxy.listRealmRoleNames()
            .filter { isAssignableRole(it) }
            .sorted()
            .map { RoleCatalogEntry(it, keycloakProxy.getRealmRolePermissions(it).sorted()) }

        return AccessCatalogResponse(
            roles = roles,
            permissions = PermissionCatalog(
                user = Permissions.User.all.sorted(),
                admin = Permissions.Admin.all.sorted(),
                service = Permissions.Service.all.sorted()
            )
        )
    }

    /**
     * Mirrors what the token ends up carrying: the permissions of every role the user holds (composites
     * included), plus the extra ones, minus the revoked ones. The `all` wildcard is expanded last, like
     * [co.nilin.opex.common.security.JwtAuthorities] does, so revoking a single admin permission from a
     * super-admin has no effect.
     */
    private suspend fun effectivePermissions(
        uuid: String,
        extra: List<String>,
        revoked: List<String>
    ): List<String> {
        val granted = keycloakProxy.getEffectiveRolePermissions(uuid).toMutableSet()
        granted.addAll(extra)
        granted.removeAll(revoked.toSet())
        if (Permissions.ALL in granted) granted.addAll(Permissions.Admin.all)
        return granted.sorted()
    }

    suspend fun updatePermissions(
        uuid: String,
        request: UpdateUserPermissionsRequest,
        admin: Authentication
    ): UserAccessResponse {
        ensureNotSelf(uuid, admin)
        val extra = request.extraPermissions.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        val revoked = request.revokedPermissions.map { it.trim() }.filter { it.isNotEmpty() }.distinct()

        val overlap = extra.intersect(revoked.toSet())
        if (overlap.isNotEmpty())
            throw OpexError.InvalidRequestBody.exception("Permissions both granted and revoked: $overlap")

        // Dropping an entry changes access as much as adding one: clearing a revoked permission grants it back
        val before = getAccess(uuid)
        val added = (extra - before.extraPermissions.toSet()) + (revoked - before.revokedPermissions.toSet())
        val removed = (before.extraPermissions - extra.toSet()) + (before.revokedPermissions - revoked.toSet())
        added.forEach { ensureAssignablePermission(it) }
        (added + removed).forEach { ensureMayChange(it, admin) }

        keycloakProxy.setAttributeValues(uuid, mapOf(EXTRA_ATTRIBUTE to extra, REVOKED_ATTRIBUTE to revoked))
        val storedExtra = keycloakProxy.getAttributeValues(uuid, EXTRA_ATTRIBUTE)
        val storedRevoked = keycloakProxy.getAttributeValues(uuid, REVOKED_ATTRIBUTE)
        if (storedExtra.toSet() != extra.toSet() || storedRevoked.toSet() != revoked.toSet()) {
            logger.error("Keycloak did not store permission overrides of user {} (attributes not declared in the user profile?)", uuid)
            throw OpexError.InternalServerError.exception("Permission overrides were not stored")
        }

        logger.info(
            "Admin {} changed permissions of user {}: extra {} -> {}, revoked {} -> {}",
            admin.name, uuid, before.extraPermissions, extra, before.revokedPermissions, revoked
        )

        // Current tokens of the user are rejected from now on; the client renews them without a new login
        tokenVersionStore.bumpUser(uuid)

        return getAccess(uuid)
    }

    suspend fun addRole(uuid: String, role: String, admin: Authentication): UserAccessResponse {
        ensureNotSelf(uuid, admin)
        ensureAssignable(role)
        keycloakProxy.findUserByUuid(uuid) ?: throw OpexError.UserNotFound.exception()
        keycloakProxy.addRealmRole(uuid, role)
        tokenVersionStore.bumpUser(uuid)
        logger.info("Admin {} added role {} to user {}", admin.name, role, uuid)
        return getAccess(uuid)
    }

    suspend fun removeRole(uuid: String, role: String, admin: Authentication): UserAccessResponse {
        ensureNotSelf(uuid, admin)
        ensureAssignable(role)
        keycloakProxy.findUserByUuid(uuid) ?: throw OpexError.UserNotFound.exception()
        keycloakProxy.removeRealmRole(uuid, role)
        tokenVersionStore.bumpUser(uuid)
        logger.info("Admin {} removed role {} from user {}", admin.name, role, uuid)
        return getAccess(uuid)
    }

    /** After changing which permissions a role carries in Keycloak: every token issued until now becomes stale. */
    suspend fun invalidateAllTokens(admin: Authentication) {
        tokenVersionStore.bumpAll()
        logger.info("Admin {} invalidated the tokens of all users", admin.name)
    }

    private fun ensureAssignablePermission(permission: String) {
        if (!Permissions.isUserPermission(permission) && !Permissions.isAdminPermission(permission) && permission != Permissions.ALL)
            throw OpexError.InvalidRequestBody.exception("Unknown or non-assignable permission: $permission")
    }

    private fun ensureMayChange(permission: String, admin: Authentication) {
        if (!Permissions.isUserPermission(permission) && !admin.hasAuthority(perm(Permissions.Admin.ROLE_WRITE)))
            throw OpexError.PermissionDenied.exception("Changing $permission requires ${Permissions.Admin.ROLE_WRITE}")
    }

    private fun ensureAssignable(role: String) {
        if (!isAssignableRole(role))
            throw OpexError.InvalidRequestBody.exception("Role $role cannot be assigned here")
    }

    private fun ensureNotSelf(uuid: String, admin: Authentication) {
        if (uuid == admin.name)
            throw OpexError.Forbidden.exception("Admins cannot change their own access")
    }

    private fun Authentication.hasAuthority(authority: String) = authorities.any { it.authority == authority }
}
