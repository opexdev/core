package co.nilin.opex.auth.controller

import co.nilin.opex.auth.model.AccessCatalogResponse
import co.nilin.opex.auth.service.AdminUserAccessService
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.media.Content
import io.swagger.v3.oas.annotations.media.Schema
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.security.SecurityRequirement
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.http.HttpStatus
import org.springframework.security.core.annotation.CurrentSecurityContext
import org.springframework.security.core.context.SecurityContext
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/v1/admin/access")
@Tag(name = "Access Control Admin", description = "The roles and permissions an admin may hand out, and invalidation of issued tokens after they change.")
class AdminAccessControlController(private val accessService: AdminUserAccessService) {

    @GetMapping
    @Operation(
        summary = "Get the access catalog",
        description = """GET /v1/admin/access.
Security: Bearer admin-token required. Required authority: PERM_admin_user_access:read.
Response: `roles` lists every realm role an admin may assign, each with the permissions it carries, and `permissions` lists every permission that exists, split into user, admin and service.
Roles whose name is not super-admin, admin-* or svc-* are left out, because level roles follow KYC and are never assigned by hand.""",
        security = [SecurityRequirement(name = "bearerAuth")],
        responses = [
            ApiResponse(
                responseCode = "200",
                description = "Successful response.",
                content = [Content(mediaType = "application/json", schema = Schema(implementation = AccessCatalogResponse::class))]
            )
        ]
    )
    suspend fun getCatalog(): AccessCatalogResponse {
        return accessService.getCatalog()
    }

    @PostMapping("/invalidate-tokens")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(
        summary = "Invalidate every issued token",
        description = """POST /v1/admin/access/invalidate-tokens.
Security: Bearer admin-token required. Required authority: PERM_admin_role:write.
Call it after changing the permissions of a role in Keycloak. Every token issued until now becomes outdated (error 5025) and clients renew them with the new permissions; nobody is logged out.
All active clients renew at about the same time, so expect a load spike on Keycloak; prefer a quiet hour.""",
        security = [SecurityRequirement(name = "bearerAuth")]
    )
    suspend fun invalidateTokens(@Parameter(hidden = true) @CurrentSecurityContext securityContext: SecurityContext) {
        accessService.invalidateAllTokens(securityContext.authentication)
    }
}
