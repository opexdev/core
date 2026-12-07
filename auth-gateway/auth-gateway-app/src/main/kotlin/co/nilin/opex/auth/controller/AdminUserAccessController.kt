package co.nilin.opex.auth.controller

import co.nilin.opex.auth.model.UpdateUserPermissionsRequest
import co.nilin.opex.auth.model.UserAccessResponse
import co.nilin.opex.auth.service.AdminUserAccessService
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.security.SecurityRequirement
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.security.core.annotation.CurrentSecurityContext
import org.springframework.security.core.context.SecurityContext
import org.springframework.web.bind.annotation.*

@RestController
@RequestMapping("/v1/admin/user/{uuid}/access")
@Tag(name = "User Access Admin", description = "Roles and per-user permission overrides.")
class AdminUserAccessController(private val accessService: AdminUserAccessService) {

    @GetMapping
    @Operation(
        summary = "Get user access",
        description = """GET /v1/admin/user/{uuid}/access.
Security: Bearer admin-token required. Required authority: PERM_admin_user_access:read.
Response: the user's realm roles and permission overrides. Effective permissions = role permissions + extraPermissions - revokedPermissions.""",
        security = [SecurityRequirement(name = "bearerAuth")]
    )
    suspend fun getAccess(@PathVariable uuid: String): UserAccessResponse {
        return accessService.getAccess(uuid)
    }

    @PutMapping("/permissions")
    @Operation(
        summary = "Replace user permission overrides",
        description = """PUT /v1/admin/user/{uuid}/access/permissions.
Security: Bearer admin-token required. Required authority: PERM_admin_user_access:write; admin permissions in the lists also need PERM_admin_role:write.
Behavior: replaces both lists. A permission cannot be in both. Admins cannot change their own access. The user's current tokens become outdated (error 5025) and the client renews them.""",
        security = [SecurityRequirement(name = "bearerAuth")]
    )
    suspend fun updatePermissions(
        @PathVariable uuid: String,
        @RequestBody request: UpdateUserPermissionsRequest,
        @Parameter(hidden = true) @CurrentSecurityContext securityContext: SecurityContext
    ): UserAccessResponse {
        return accessService.updatePermissions(uuid, request, securityContext.authentication)
    }

    @PutMapping("/roles/{role}")
    @Operation(
        summary = "Add an admin or service role",
        description = """PUT /v1/admin/user/{uuid}/access/roles/{role}.
Security: Bearer admin-token required. Required authority: PERM_admin_role:write.
Allowed roles: super-admin, admin-*, svc-*. Level roles follow KYC and are not set here.""",
        security = [SecurityRequirement(name = "bearerAuth")]
    )
    suspend fun addRole(
        @PathVariable uuid: String,
        @PathVariable role: String,
        @Parameter(hidden = true) @CurrentSecurityContext securityContext: SecurityContext
    ): UserAccessResponse {
        return accessService.addRole(uuid, role, securityContext.authentication)
    }

    @DeleteMapping("/roles/{role}")
    @Operation(
        summary = "Remove an admin or service role",
        description = """DELETE /v1/admin/user/{uuid}/access/roles/{role}.
Security: Bearer admin-token required. Required authority: PERM_admin_role:write.
Behavior: the user's current tokens become outdated (error 5025) and the client renews them.""",
        security = [SecurityRequirement(name = "bearerAuth")]
    )
    suspend fun removeRole(
        @PathVariable uuid: String,
        @PathVariable role: String,
        @Parameter(hidden = true) @CurrentSecurityContext securityContext: SecurityContext
    ): UserAccessResponse {
        return accessService.removeRole(uuid, role, securityContext.authentication)
    }
}
