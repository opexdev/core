package co.nilin.opex.api.ports.opex.controller

import co.nilin.opex.api.core.inout.ApproveNaturalAccountRequest
import co.nilin.opex.api.core.inout.NaturalAccountRegistrationRequest
import co.nilin.opex.api.core.inout.NaturalAccountRegistrationResponse
import co.nilin.opex.api.core.inout.Profile
import co.nilin.opex.api.core.inout.OtpSettings
import co.nilin.opex.api.core.inout.AdminWithdrawOtpRequest
import co.nilin.opex.api.core.inout.auth.SendCredentialsResponse
import co.nilin.opex.api.core.inout.auth.UpdateUserPermissionsRequest
import co.nilin.opex.api.core.inout.auth.UpdateUserSecurityRequest
import co.nilin.opex.api.core.inout.auth.UserAccessResponse
import co.nilin.opex.api.core.inout.auth.UserSecurityResponse
import co.nilin.opex.api.core.spi.AuthProxy
import co.nilin.opex.api.core.spi.ProfileProxy
import co.nilin.opex.api.ports.opex.service.NaturalAccountRegistrationService
import co.nilin.opex.api.ports.opex.util.jwtAuthentication
import co.nilin.opex.api.ports.opex.util.tokenValue
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.media.Content
import io.swagger.v3.oas.annotations.media.Schema
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.security.SecurityRequirement
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.http.MediaType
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
@RequestMapping("/opex/v1/admin/user")
@Tag(name = "User Admin", description = "Admin account provisioning and login settings.")
class UserAdminController(
    private val authProxy: AuthProxy,
    private val profileProxy: ProfileProxy,
    private val naturalAccountRegistrationService: NaturalAccountRegistrationService
) {

    @PostMapping(
        "/natural-account",
        consumes = [MediaType.APPLICATION_JSON_VALUE],
        produces = [MediaType.APPLICATION_JSON_VALUE]
    )
    @Operation(
        summary = "Register natural account",
        description = """POST /opex/v1/admin/user/natural-account.
Security: Bearer admin-token required. Required authority: an admin permission, see SecurityConfig.
Validation: `firstName`, `lastName`, `nationalCode`, `nationality`, `gender` and `birthDate` (epoch millis, in the past) are required, and at least one of `email` and `mobile`. Only `address`, `telephone` and `postalCode` are optional and stored as null when omitted.
Allowed values:
- nationality: IRANIAN, NON_IRANIAN.
- gender: FEMALE, MALE.
- otpConfig: SMS, EMAIL, NONE. TOTP is refused because the user has no authenticator yet; enable it later with the security endpoint.
Defaults: `otpConfig` falls back to the contact the account is opened with, SMS when a mobile is given and EMAIL otherwise. An explicit choice is refused when the user could not receive it.
Password: with `password` the given value is stored, nothing is emailed, and `mustChangePassword` is the admin's choice (default false). Without `password` one is generated and emailed, which needs an email address and always forces a password change, so `mustChangePassword` false is refused.
Behavior: Stores the login method in Profile, creates the Keycloak user with `mustChangePassword`, stores the profile at LEVEL_1, then delivers the password as described above. Unlike a legal account, the profile is not approved here; call the approve endpoint for that.
Status: PROFILE_COMPLETED when both `email` and `mobile` were given, otherwise CREATED, so the UI can send the user to the contact completion step for the missing channel.
Response: the user `uuid`, the stored profile, the security settings and `passwordEmailSent`. That flag is false whenever no email was due, which includes an admin-chosen password. When a generated password was not delivered, call the credentials endpoint rather than retrying the registration.
Rollback: a failure before the password step removes the Keycloak user.""",
        security = [SecurityRequirement(name = "bearerAuth")],
        responses = [
            ApiResponse(
                responseCode = "200",
                description = "Successful response.",
                content = [Content(mediaType = "application/json", schema = Schema(implementation = NaturalAccountRegistrationResponse::class))]
            ),
            ApiResponse(
                responseCode = "400",
                description = "A required field is missing or invalid, otpConfig is TOTP, or the email or mobile already belongs to a profile.",
                content = [Content()]
            ),
            ApiResponse(responseCode = "401", description = "Unauthorized. Bearer token is missing, invalid, or expired. Error body: code 1003, or 5025 when the token is outdated.", content = [Content()]),
            ApiResponse(responseCode = "403", description = "Forbidden. Required admin permission is missing. Error body: code 5027.", content = [Content()]),
            ApiResponse(responseCode = "409", description = "The national code already belongs to a profile, or a user with this email already exists.", content = [Content()])
        ]
    )
    suspend fun registerNaturalAccount(
        @RequestBody request: NaturalAccountRegistrationRequest,
        @Parameter(hidden = true) @CurrentSecurityContext securityContext: SecurityContext
    ): NaturalAccountRegistrationResponse {
        return naturalAccountRegistrationService.register(securityContext.jwtAuthentication().tokenValue(), request)
    }

    @PostMapping(
        "/natural-account/{uuid}/approve",
        consumes = [MediaType.APPLICATION_JSON_VALUE],
        produces = [MediaType.APPLICATION_JSON_VALUE]
    )
    @Operation(
        summary = "Approve natural account",
        description = """POST /opex/v1/admin/user/natural-account/{uuid}/approve.
Security: Bearer admin-token required. Required authority: an admin permission, see SecurityConfig. This path is kept separate from the registration endpoint so it can be narrowed to its own authority later.
Validation: both `mobileIdentityMatch` and `personalIdentityMatch` are optional, because the admin may have run the inquiry by hand or not at all. An omitted one leaves the stored value untouched.
Behavior: Moves the profile to ADMIN_APPROVED and raises the user to LEVEL_2, which registration deliberately does not do. Legal accounts are approved by their own registration and are refused here.
Response: the profile after the approval. The `kycLevel` field still shows the old level until the level-updated event is consumed.""",
        security = [SecurityRequirement(name = "bearerAuth")],
        responses = [
            ApiResponse(
                responseCode = "200",
                description = "Successful response.",
                content = [Content(mediaType = "application/json", schema = Schema(implementation = Profile::class))]
            ),
            ApiResponse(
                responseCode = "400",
                description = "The profile is not a natural person, or it is already approved.",
                content = [Content()]
            ),
            ApiResponse(responseCode = "401", description = "Unauthorized. Bearer token is missing, invalid, or expired. Error body: code 1003, or 5025 when the token is outdated.", content = [Content()]),
            ApiResponse(responseCode = "403", description = "Forbidden. Required admin permission is missing. Error body: code 5027.", content = [Content()]),
            ApiResponse(responseCode = "404", description = "No profile has this user id.", content = [Content()])
        ]
    )
    suspend fun approveNaturalAccount(
        @Parameter(name = "uuid", description = "User id of the natural account.", required = true)
        @PathVariable("uuid") uuid: String,
        @RequestBody request: ApproveNaturalAccountRequest,
        @Parameter(hidden = true) @CurrentSecurityContext securityContext: SecurityContext
    ): Profile {
        return profileProxy.approveNaturalAccount(
            securityContext.jwtAuthentication().tokenValue(), uuid, request
        )
    }

    @GetMapping("/{uuid}/otp-settings")
    @Operation(
        summary = "Get user OTP settings",
        description = "Requires USER_READ. Returns login, active withdrawal methods and selection limits.",
        security = [SecurityRequirement(name = "bearerAuth")],
        responses = [
            ApiResponse(responseCode = "200", description = "User OTP settings.",
                content = [Content(schema = Schema(implementation = OtpSettings::class))]),
            ApiResponse(responseCode = "403", description = "Missing user read permission.", content = [Content()]),
            ApiResponse(responseCode = "404", description = "OTP settings not found.", content = [Content()])
        ]
    )
    suspend fun getUserOtpSettings(
        @PathVariable("uuid") uuid: String,
        @Parameter(hidden = true) @CurrentSecurityContext securityContext: SecurityContext
    ): OtpSettings = profileProxy.getUserOtpSettings(securityContext.jwtAuthentication().tokenValue(), uuid)

    @PutMapping("/{uuid}/otp-settings/withdraw")
    @Operation(
        summary = "Replace a user's withdrawal OTP methods",
        description = """Requires USER_WRITE. Send the complete list, for example {"methods":["SMS","EMAIL"]}.
The selection must meet minMethods and maxMethods. SMS and EMAIL require registered contacts and TOTP requires enrollment.
Applies immediately without a user challenge, cancels pending settings changes and preserves the login method.""",
        security = [SecurityRequirement(name = "bearerAuth")],
        responses = [
            ApiResponse(responseCode = "200", description = "Updated OTP settings.",
                content = [Content(schema = Schema(implementation = OtpSettings::class))]),
            ApiResponse(responseCode = "400", description = "Too few (12011), too many (12012) or duplicate methods (12013), missing mobile/email (12016/12017) or incomplete TOTP setup (12006).", content = [Content()]),
            ApiResponse(responseCode = "409", description = "OTP settings changed (12015). Refresh and retry.", content = [Content()]),
            ApiResponse(responseCode = "403", description = "Missing user write permission.", content = [Content()]),
            ApiResponse(responseCode = "404", description = "OTP settings not found.", content = [Content()])
        ]
    )
    suspend fun updateUserWithdrawSettings(
        @PathVariable("uuid") uuid: String,
        @RequestBody request: AdminWithdrawOtpRequest,
        @Parameter(hidden = true) @CurrentSecurityContext securityContext: SecurityContext
    ): OtpSettings = profileProxy.updateUserWithdrawSettings(securityContext.jwtAuthentication().tokenValue(), uuid, request)

    @GetMapping("/{uuid}/security", produces = [MediaType.APPLICATION_JSON_VALUE])
    @Operation(
        summary = "Get user security settings",
        description = """GET /opex/v1/admin/user/{uuid}/security.
Security: Bearer admin-token required. Required authority: an admin permission, see SecurityConfig.
Behavior: Returns the login method from Profile and the password-change flag from Keycloak. Works for natural and legal users alike.""",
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
        @Parameter(name = "uuid", description = "User id.", required = true)
        @PathVariable("uuid") uuid: String,
        @Parameter(hidden = true) @CurrentSecurityContext securityContext: SecurityContext
    ): UserSecurityResponse {
        return authProxy.getUserSecurity(uuid, securityContext.jwtAuthentication().tokenValue())
    }

    @PutMapping(
        "/{uuid}/security",
        consumes = [MediaType.APPLICATION_JSON_VALUE],
        produces = [MediaType.APPLICATION_JSON_VALUE]
    )
    @Operation(
        summary = "Update user security settings",
        description = """PUT /opex/v1/admin/user/{uuid}/security.
Security: Bearer admin-token required. Required authority: an admin permission, see SecurityConfig.
Validation: at least one of `otpConfig` and `mustChangePassword`; an omitted field is left unchanged.
Allowed values: otpConfig: SMS, EMAIL, TOTP, NONE.
Rules: SMS needs a mobile on the user, EMAIL an email, and TOTP an authenticator the user has already activated.
Response: the settings after the update.""",
        security = [SecurityRequirement(name = "bearerAuth")],
        responses = [
            ApiResponse(
                responseCode = "200",
                description = "Successful response.",
                content = [Content(mediaType = "application/json", schema = Schema(implementation = UserSecurityResponse::class))]
            ),
            ApiResponse(responseCode = "400", description = "Empty request, or the OTP method is not usable for this user.", content = [Content()]),
            ApiResponse(responseCode = "404", description = "User not found.", content = [Content()])
        ]
    )
    suspend fun updateUserSecurity(
        @Parameter(name = "uuid", description = "User id.", required = true)
        @PathVariable("uuid") uuid: String,
        @RequestBody request: UpdateUserSecurityRequest,
        @Parameter(hidden = true) @CurrentSecurityContext securityContext: SecurityContext
    ): UserSecurityResponse {
        return authProxy.updateUserSecurity(uuid, request, securityContext.jwtAuthentication().tokenValue())
    }

    @PostMapping("/{uuid}/credentials", produces = [MediaType.APPLICATION_JSON_VALUE])
    @Operation(
        summary = "Generate and email a password",
        description = """POST /opex/v1/admin/user/{uuid}/credentials.
Security: Bearer admin-token required. Required authority: an admin permission, see SecurityConfig.
Behavior: Generates a new password, stores it and emails it to the user; the password is never returned. Because the user never chose it, the first login asks for a new one. Use it when `passwordEmailSent` was false, for natural and legal accounts alike.""",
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
        @Parameter(name = "uuid", description = "User id.", required = true)
        @PathVariable("uuid") uuid: String,
        @Parameter(hidden = true) @CurrentSecurityContext securityContext: SecurityContext
    ): SendCredentialsResponse {
        return authProxy.sendCredentials(uuid, securityContext.jwtAuthentication().tokenValue())
    }

    @GetMapping("/{uuid}/access", produces = [MediaType.APPLICATION_JSON_VALUE])
    @Operation(
        summary = "Get user access",
        description = """GET /opex/v1/admin/user/{uuid}/access.
Security: Bearer admin-token required. Required authority: PERM_admin_user_access:read.
Response: realm roles and permission overrides. Effective permissions = role permissions + extraPermissions - revokedPermissions.""",
        security = [SecurityRequirement(name = "bearerAuth")]
    )
    suspend fun getUserAccess(
        @PathVariable("uuid") uuid: String,
        @Parameter(hidden = true) @CurrentSecurityContext securityContext: SecurityContext
    ): UserAccessResponse {
        return authProxy.getUserAccess(uuid, securityContext.jwtAuthentication().tokenValue())
    }

    @PutMapping(
        "/{uuid}/access/permissions",
        consumes = [MediaType.APPLICATION_JSON_VALUE],
        produces = [MediaType.APPLICATION_JSON_VALUE]
    )
    @Operation(
        summary = "Replace user permission overrides",
        description = """PUT /opex/v1/admin/user/{uuid}/access/permissions.
Security: Bearer admin-token required. Required authority: PERM_admin_user_access:write; admin permissions in the lists also need PERM_admin_role:write.
Behavior: replaces both lists. A permission cannot be in both. Admins cannot change their own access. Dropping an admin permission from either list also needs PERM_admin_role:write. Tokens the user already holds become outdated (error 5025) and have to be renewed; the user is not logged out.""",
        security = [SecurityRequirement(name = "bearerAuth")]
    )
    suspend fun updateUserPermissions(
        @PathVariable("uuid") uuid: String,
        @RequestBody request: UpdateUserPermissionsRequest,
        @Parameter(hidden = true) @CurrentSecurityContext securityContext: SecurityContext
    ): UserAccessResponse {
        return authProxy.updateUserPermissions(uuid, request, securityContext.jwtAuthentication().tokenValue())
    }

    @PutMapping("/{uuid}/access/roles/{role}", produces = [MediaType.APPLICATION_JSON_VALUE])
    @Operation(
        summary = "Add an admin or service role",
        description = """PUT /opex/v1/admin/user/{uuid}/access/roles/{role}.
Security: Bearer admin-token required. Required authority: PERM_admin_role:write.
Allowed roles: super-admin, admin-*, svc-*.""",
        security = [SecurityRequirement(name = "bearerAuth")]
    )
    suspend fun addUserRole(
        @PathVariable("uuid") uuid: String,
        @PathVariable("role") role: String,
        @Parameter(hidden = true) @CurrentSecurityContext securityContext: SecurityContext
    ): UserAccessResponse {
        return authProxy.addUserRole(uuid, role, securityContext.jwtAuthentication().tokenValue())
    }

    @DeleteMapping("/{uuid}/access/roles/{role}", produces = [MediaType.APPLICATION_JSON_VALUE])
    @Operation(
        summary = "Remove an admin or service role",
        description = """DELETE /opex/v1/admin/user/{uuid}/access/roles/{role}.
Security: Bearer admin-token required. Required authority: PERM_admin_role:write.""",
        security = [SecurityRequirement(name = "bearerAuth")]
    )
    suspend fun removeUserRole(
        @PathVariable("uuid") uuid: String,
        @PathVariable("role") role: String,
        @Parameter(hidden = true) @CurrentSecurityContext securityContext: SecurityContext
    ): UserAccessResponse {
        return authProxy.removeUserRole(uuid, role, securityContext.jwtAuthentication().tokenValue())
    }
}
