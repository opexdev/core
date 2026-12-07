package co.nilin.opex.api.ports.opex.controller

import co.nilin.opex.api.core.inout.auth.AccessCatalogResponse
import co.nilin.opex.api.core.spi.AuthProxy
import co.nilin.opex.api.ports.opex.util.jwtAuthentication
import co.nilin.opex.api.ports.opex.util.tokenValue
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.media.Content
import io.swagger.v3.oas.annotations.media.Schema
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.security.SecurityRequirement
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.security.core.annotation.CurrentSecurityContext
import org.springframework.security.core.context.SecurityContext
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/opex/v1/admin/access")
@Tag(name = "Access Control Admin", description = "The roles and permissions an admin may hand out, and invalidation of issued tokens after they change.")
class AccessControlAdminController(private val authProxy: AuthProxy) {

    @GetMapping(produces = [MediaType.APPLICATION_JSON_VALUE])
    @Operation(
        summary = "Get the access catalog",
        description = """GET /opex/v1/admin/access.
Security: Bearer admin-token required. Required authority: PERM_admin_user_access:read.
Response: `roles` lists every realm role an admin may assign, each with the permissions it carries, and `permissions` lists every permission that exists, split into user, admin and service.
Roles whose name is not super-admin, admin-* or svc-* are left out, because level roles follow KYC and are never assigned by hand.""",
        security = [SecurityRequirement(name = "bearerAuth")],
        responses = [
            ApiResponse(
                responseCode = "200",
                description = "Successful response.",
                content = [Content(mediaType = "application/json", schema = Schema(implementation = AccessCatalogResponse::class))]
            ),
            ApiResponse(responseCode = "401", description = "Unauthorized. Bearer token is missing, invalid, or expired. Error body: code 1003, or 5025 when the token is outdated.", content = [Content()]),
            ApiResponse(responseCode = "403", description = "Forbidden. Required permission is missing. Error body: code 5027.", content = [Content()])
        ]
    )
    suspend fun getAccessCatalog(
        @Parameter(hidden = true) @CurrentSecurityContext securityContext: SecurityContext
    ): AccessCatalogResponse {
        return authProxy.getAccessCatalog(securityContext.jwtAuthentication().tokenValue())
    }

    @PostMapping("/invalidate-tokens")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(
        summary = "Invalidate every issued token",
        description = """POST /opex/v1/admin/access/invalidate-tokens.
Security: Bearer admin-token required. Required authority: PERM_admin_role:write.
Call it after changing the permissions of a role in Keycloak. Every token issued until now becomes outdated (error 5025) and clients renew them with the new permissions; nobody is logged out.
All active clients renew at about the same time, so expect a load spike on Keycloak; prefer a quiet hour.""",
        security = [SecurityRequirement(name = "bearerAuth")]
    )
    suspend fun invalidateTokens(
        @Parameter(hidden = true) @CurrentSecurityContext securityContext: SecurityContext
    ) {
        authProxy.invalidateAllTokens(securityContext.jwtAuthentication().tokenValue())
    }
}
