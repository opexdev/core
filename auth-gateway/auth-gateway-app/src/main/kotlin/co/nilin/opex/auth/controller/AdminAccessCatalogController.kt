package co.nilin.opex.auth.controller

import co.nilin.opex.auth.model.AccessCatalogResponse
import co.nilin.opex.auth.service.AdminUserAccessService
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.media.Content
import io.swagger.v3.oas.annotations.media.Schema
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.security.SecurityRequirement
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/v1/admin/access")
@Tag(name = "1", description = "The roles and permissions an admin may hand out.")
class AdminAccessCatalogController(private val accessService: AdminUserAccessService) {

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
}
