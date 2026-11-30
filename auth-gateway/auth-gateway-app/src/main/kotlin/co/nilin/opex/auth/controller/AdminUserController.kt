package co.nilin.opex.auth.controller

import co.nilin.opex.auth.model.ProvisionUserRequest
import co.nilin.opex.auth.model.ProvisionUserResponse
import co.nilin.opex.auth.model.SendCredentialsResponse
import co.nilin.opex.auth.model.SetPasswordRequest
import co.nilin.opex.auth.model.UpdateUserSecurityRequest
import co.nilin.opex.auth.model.UserSecurityResponse
import co.nilin.opex.auth.service.AdminUserService
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.media.Content
import io.swagger.v3.oas.annotations.media.Schema
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.security.SecurityRequirement
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.security.core.annotation.CurrentSecurityContext
import org.springframework.security.core.context.SecurityContext
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/v1/admin/user")
@Tag(name = "User Admin", description = "Admin user provisioning operations.")
class AdminUserController(private val adminUserService: AdminUserService) {

    @PostMapping("/legal-representative")
    @Operation(
        summary = "Create legal representative",
        description = """POST /v1/admin/user/legal-representative.
Security: Bearer admin-token required. Required authority: ROLE_admin.
Validation: `firstName` and `lastName` are required, and at least one of `email` and `mobile`.
Allowed values: otpConfig: SMS, EMAIL, NONE. TOTP is refused because the user has no authenticator yet.
Defaults: `otpConfig` falls back to the contact the account is opened with, SMS when a mobile is given and EMAIL otherwise. An explicit choice is refused when the user could not receive it.
Password: with `password` the given value is stored, nothing is emailed, and `mustChangePassword` is the admin's choice (default false). Without `password` one is generated and emailed, which needs an email address and always forces a password change, so `mustChangePassword` false is refused.
Behavior: Creates an enabled Keycloak user and publishes the user-created event with personType LEGAL so the profile and wallet are provisioned. When no password was given, call the credentials endpoint afterwards to generate and deliver one.
Response: the user `uuid`, the effective `otpConfig` and `mustChangePassword`, and `passwordSet`, which is true when the given password was stored.""",
        security = [SecurityRequirement(name = "bearerAuth")],
        responses = [
            ApiResponse(
                responseCode = "200",
                description = "Successful response.",
                content = [Content(mediaType = "application/json", schema = Schema(implementation = ProvisionUserResponse::class))]
            ),
            ApiResponse(
                responseCode = "400",
                description = "A required field is missing, no contact was given, the OTP method is not usable, or the password rules were broken.",
                content = [Content()]
            ),
            ApiResponse(responseCode = "409", description = "A user with this email already exists.", content = [Content()])
        ]
    )
    suspend fun createLegalRepresentative(
        @RequestBody request: ProvisionUserRequest,
        @Parameter(hidden = true) @CurrentSecurityContext securityContext: SecurityContext
    ): ProvisionUserResponse {
        return adminUserService.createLegalRepresentative(request, securityContext.authentication.name)
    }

    @PostMapping("/natural")
    @Operation(
        summary = "Create natural user",
        description = """POST /v1/admin/user/natural.
Security: Bearer admin-token required. Required authority: ROLE_admin.
Validation: `firstName` and `lastName` are required, and at least one of `email` and `mobile`.
Allowed values: otpConfig: SMS, EMAIL, NONE. TOTP is refused because the user has no authenticator yet.
Defaults: `otpConfig` falls back to the contact the account is opened with, SMS when a mobile is given and EMAIL otherwise. An explicit choice is refused when the user could not receive it.
Password: with `password` the given value is stored, nothing is emailed, and `mustChangePassword` is the admin's choice (default false). Without `password` one is generated and emailed, which needs an email address and always forces a password change, so `mustChangePassword` false is refused.
Behavior: Creates an enabled Keycloak user and publishes the user-created event with personType NATURAL so the profile and wallet are provisioned. When no password was given, call the credentials endpoint afterwards to generate and deliver one.
Response: the user `uuid`, the effective `otpConfig` and `mustChangePassword`, and `passwordSet`, which is true when the given password was stored.""",
        security = [SecurityRequirement(name = "bearerAuth")],
        responses = [
            ApiResponse(
                responseCode = "200",
                description = "Successful response.",
                content = [Content(mediaType = "application/json", schema = Schema(implementation = ProvisionUserResponse::class))]
            ),
            ApiResponse(
                responseCode = "400",
                description = "A required field is missing, no contact was given, the OTP method is not usable, or the password rules were broken.",
                content = [Content()]
            ),
            ApiResponse(responseCode = "409", description = "A user with this email already exists.", content = [Content()])
        ]
    )
    suspend fun createNaturalUser(
        @RequestBody request: ProvisionUserRequest,
        @Parameter(hidden = true) @CurrentSecurityContext securityContext: SecurityContext
    ): ProvisionUserResponse {
        return adminUserService.createNaturalUser(request, securityContext.authentication.name)
    }

    @PostMapping("/{uuid}/credentials")
    @Operation(
        summary = "Generate and email a password",
        description = """POST /v1/admin/user/{uuid}/credentials.
Security: Bearer admin-token required. Required authority: ROLE_admin.
Behavior: Generates a random 10-character password, stores it in Keycloak and emails it to the user. The password is never returned, and because the user never chose it the first login asks for a new one.
Response: `emailSent` reports whether delivery succeeded. A false value means the password was set but not delivered.""",
        security = [SecurityRequirement(name = "bearerAuth")],
        responses = [
            ApiResponse(
                responseCode = "200",
                description = "Successful response.",
                content = [Content(mediaType = "application/json", schema = Schema(implementation = SendCredentialsResponse::class))]
            ),
            ApiResponse(responseCode = "400", description = "The user has no email address.", content = [Content()]),
            ApiResponse(responseCode = "404", description = "User not found.", content = [Content()])
        ]
    )
    suspend fun sendCredentials(
        @Parameter(name = "uuid", description = "Keycloak user id.", required = true)
        @PathVariable("uuid") uuid: String,
        @Parameter(hidden = true) @CurrentSecurityContext securityContext: SecurityContext
    ): SendCredentialsResponse {
        return adminUserService.sendCredentials(uuid, securityContext.authentication.name)
    }

    @PutMapping("/{uuid}/password")
    @Operation(
        summary = "Set a password chosen by the admin",
        description = """PUT /v1/admin/user/{uuid}/password.
Security: Bearer admin-token required. Required authority: ROLE_admin.
Validation: `password` must not be blank. The realm password policy still applies.
Behavior: Stores the given password without emailing anything, so the admin has to pass it on themselves. `mustChangePassword` defaults to false, since the admin chose the password deliberately. Use the credentials endpoint instead to generate and mail one.""",
        security = [SecurityRequirement(name = "bearerAuth")],
        responses = [
            ApiResponse(responseCode = "200", description = "Password stored."),
            ApiResponse(responseCode = "400", description = "The password is blank or rejected by the realm policy.", content = [Content()]),
            ApiResponse(responseCode = "404", description = "User not found.", content = [Content()])
        ]
    )
    suspend fun setPassword(
        @Parameter(name = "uuid", description = "Keycloak user id.", required = true)
        @PathVariable("uuid") uuid: String,
        @RequestBody request: SetPasswordRequest,
        @Parameter(hidden = true) @CurrentSecurityContext securityContext: SecurityContext
    ) {
        adminUserService.setPassword(uuid, request, securityContext.authentication.name)
    }

    @GetMapping("/{uuid}/security")
    @Operation(
        summary = "Get user security settings",
        description = """GET /v1/admin/user/{uuid}/security.
Security: Bearer admin-token required. Required authority: ROLE_admin.
Behavior: Returns the Keycloak `otpConfig` and `mustChangePassword` attributes of the user. A missing or unknown otpConfig is reported as NONE.""",
        security = [SecurityRequirement(name = "bearerAuth")],
        responses = [
            ApiResponse(
                responseCode = "200",
                description = "Successful response.",
                content = [Content(mediaType = "application/json", schema = Schema(implementation = UserSecurityResponse::class))]
            ),
            ApiResponse(responseCode = "404", description = "User not found.", content = [Content()])
        ]
    )
    suspend fun getUserSecurity(
        @Parameter(name = "uuid", description = "Keycloak user id.", required = true)
        @PathVariable("uuid") uuid: String
    ): UserSecurityResponse {
        return adminUserService.getUserSecurity(uuid)
    }

    @PutMapping("/{uuid}/security")
    @Operation(
        summary = "Update user security settings",
        description = """PUT /v1/admin/user/{uuid}/security.
Security: Bearer admin-token required. Required authority: ROLE_admin.
Validation: at least one of `otpConfig` and `mustChangePassword` is required; an omitted field is left unchanged.
Allowed values: otpConfig: SMS, EMAIL, TOTP, NONE.
Rules: SMS needs a mobile number on the user, EMAIL an email address, and TOTP an activated authenticator, so an admin cannot lock a user out.
Response: the settings after the update.""",
        security = [SecurityRequirement(name = "bearerAuth")],
        responses = [
            ApiResponse(
                responseCode = "200",
                description = "Successful response.",
                content = [Content(mediaType = "application/json", schema = Schema(implementation = UserSecurityResponse::class))]
            ),
            ApiResponse(responseCode = "400", description = "Empty request, or the chosen OTP method is not usable for this user.", content = [Content()]),
            ApiResponse(responseCode = "404", description = "User not found.", content = [Content()])
        ]
    )
    suspend fun updateUserSecurity(
        @Parameter(name = "uuid", description = "Keycloak user id.", required = true)
        @PathVariable("uuid") uuid: String,
        @RequestBody request: UpdateUserSecurityRequest,
        @Parameter(hidden = true) @CurrentSecurityContext securityContext: SecurityContext
    ): UserSecurityResponse {
        return adminUserService.updateUserSecurity(uuid, request, securityContext.authentication.name)
    }

    @DeleteMapping("/{uuid}")
    @Operation(
        summary = "Delete user",
        description = """DELETE /v1/admin/user/{uuid}.
Security: Bearer admin-token required. Required authority: ROLE_admin.
Behavior: Removes the Keycloak user. Used to compensate a failed provisioning flow.""",
        security = [SecurityRequirement(name = "bearerAuth")],
        responses = [ApiResponse(responseCode = "200", description = "User deleted.")]
    )
    suspend fun deleteUser(
        @Parameter(name = "uuid", description = "Keycloak user id.", required = true)
        @PathVariable("uuid") uuid: String,
        @Parameter(hidden = true) @CurrentSecurityContext securityContext: SecurityContext
    ) {
        adminUserService.deleteUser(uuid, securityContext.authentication.name)
    }
}
