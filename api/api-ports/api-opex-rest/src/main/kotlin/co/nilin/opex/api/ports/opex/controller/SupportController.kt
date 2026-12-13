package co.nilin.opex.api.ports.opex.controller

import co.nilin.opex.api.core.inout.MessageDto
import co.nilin.opex.api.core.inout.RateTicketRequest
import co.nilin.opex.api.core.inout.TicketDetailDto
import co.nilin.opex.api.core.inout.TicketListResponse
import co.nilin.opex.api.core.inout.TicketSubjectsResponse
import co.nilin.opex.api.core.spi.StorageProxy
import co.nilin.opex.api.core.spi.SupportProxy
import co.nilin.opex.api.ports.opex.service.OwnerNameResolver
import co.nilin.opex.api.ports.opex.util.jwtAuthentication
import co.nilin.opex.api.ports.opex.util.tokenValue
import co.nilin.opex.api.ports.opex.util.withSenderNames
import co.nilin.opex.common.data.UserLanguage
import co.nilin.opex.common.utils.LanguageUtils.getUserLanguage
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.media.Content
import io.swagger.v3.oas.annotations.media.Schema
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.security.SecurityRequirement
import io.swagger.v3.oas.annotations.tags.Tag
import kotlinx.coroutines.reactor.awaitSingleOrNull
import org.springframework.beans.factory.annotation.Value
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.http.codec.multipart.FilePart
import org.springframework.security.core.annotation.CurrentSecurityContext
import org.springframework.security.core.context.SecurityContext
import org.springframework.web.bind.annotation.*
import reactor.core.publisher.Flux

@RestController
@RequestMapping("/opex/v1/support")
@Tag(name = "Support", description = "Authenticated user support ticket operations.")
class SupportController(
    private val supportProxy: SupportProxy,
    private val storageProxy: StorageProxy,
    private val ownerNameResolver: OwnerNameResolver,
    @Value("\${app.support.attachments-bucket}")
    private val attachmentsBucket: String
) {

    private suspend fun resolveLanguage(): String =
        UserLanguage.safeValueOf(getUserLanguage().awaitSingleOrNull()).toString()

    @GetMapping("/tickets", produces = [MediaType.APPLICATION_JSON_VALUE])
    @Operation(
        summary = "List tickets",
        description = """GET /opex/v1/support/tickets.
Security: Bearer user-token required. Requires authenticated user JWT.
Behavior: Returns the caller's own tickets, paginated by offset/limit.""",
        security = [SecurityRequirement(name = "bearerAuth")],
        responses = [
            ApiResponse(
                responseCode = "200",
                description = "Successful response.",
                content = [Content(mediaType = "application/json", schema = Schema(implementation = TicketListResponse::class))]
            ),
            ApiResponse(
                responseCode = "401",
                description = "Unauthorized. Bearer token is missing, invalid, or expired. Error body: code 1003, or 5025 when the token is outdated.",
                content = [Content()]
            )
        ]
    )
    suspend fun listTickets(
        @Parameter(hidden = true)
        @CurrentSecurityContext securityContext: SecurityContext,
        @Parameter(name = "offset", description = "Pagination offset.", required = false)
        @RequestParam(defaultValue = "0") offset: Int,
        @Parameter(name = "limit", description = "Page size.", required = false)
        @RequestParam(defaultValue = "20") limit: Int
    ): TicketListResponse {
        return supportProxy.getUserTickets(securityContext.jwtAuthentication().tokenValue(), offset, limit, resolveLanguage())
    }

    @PostMapping("/tickets", consumes = [MediaType.MULTIPART_FORM_DATA_VALUE], produces = [MediaType.APPLICATION_JSON_VALUE])
    @Operation(
        summary = "Create ticket",
        description = """POST /opex/v1/support/tickets.
Security: Bearer user-token required. Requires authenticated user JWT.
Behavior: Multipart create. `subjectCode` and `message` are required. `files` is optional and may contain multiple attachments.""",
        security = [SecurityRequirement(name = "bearerAuth")],
        responses = [
            ApiResponse(
                responseCode = "200",
                description = "Successful response.",
                content = [Content(mediaType = "application/json", schema = Schema(implementation = TicketDetailDto::class))]
            ),
            ApiResponse(
                responseCode = "401",
                description = "Unauthorized. Bearer token is missing, invalid, or expired. Error body: code 1003, or 5025 when the token is outdated.",
                content = [Content()]
            )
        ]
    )
    suspend fun createTicket(
        @Parameter(hidden = true)
        @CurrentSecurityContext securityContext: SecurityContext,
        @Parameter(name = "subjectCode", description = "Support subject code.", required = true)
        @RequestPart("subjectCode") subjectCode: String,
        @Parameter(name = "message", description = "Initial message body.", required = true)
        @RequestPart("message") message: String,
        @Parameter(name = "files", description = "Optional attachments.", required = false)
        @RequestPart(value = "files", required = false) files: Flux<FilePart>
    ): TicketDetailDto {
        val token = securityContext.jwtAuthentication().tokenValue()
        val ticket = supportProxy.createTicket(token, subjectCode, message, files, resolveLanguage())
        return ownerNameResolver.withSenderNames(ticket)
    }

    @GetMapping("/tickets/{ticketNumber}", produces = [MediaType.APPLICATION_JSON_VALUE])
    @Operation(
        summary = "Get ticket",
        description = """GET /opex/v1/support/tickets/{ticketNumber}.
Security: Bearer user-token required. Requires authenticated user JWT.
Behavior: Returns the ticket detail if it belongs to the caller.""",
        security = [SecurityRequirement(name = "bearerAuth")],
        responses = [
            ApiResponse(
                responseCode = "200",
                description = "Successful response.",
                content = [Content(mediaType = "application/json", schema = Schema(implementation = TicketDetailDto::class))]
            ),
            ApiResponse(
                responseCode = "401",
                description = "Unauthorized. Bearer token is missing, invalid, or expired. Error body: code 1003, or 5025 when the token is outdated.",
                content = [Content()]
            )
        ]
    )
    suspend fun getTicket(
        @Parameter(hidden = true)
        @CurrentSecurityContext securityContext: SecurityContext,
        @Parameter(name = "ticketNumber", description = "Ticket number.", required = true)
        @PathVariable ticketNumber: String
    ): TicketDetailDto {
        val token = securityContext.jwtAuthentication().tokenValue()
        val ticket = supportProxy.getTicket(token, ticketNumber, resolveLanguage())
        return ownerNameResolver.withSenderNames(ticket)
    }

    @PostMapping(
        "/tickets/{ticketNumber}/messages",
        consumes = [MediaType.MULTIPART_FORM_DATA_VALUE],
        produces = [MediaType.APPLICATION_JSON_VALUE]
    )
    @Operation(
        summary = "Add message",
        description = """POST /opex/v1/support/tickets/{ticketNumber}/messages.
Security: Bearer user-token required. Requires authenticated user JWT.
Behavior: Multipart reply. `body` is optional when at least one file is attached. `files` is optional and may contain multiple attachments.""",
        security = [SecurityRequirement(name = "bearerAuth")],
        responses = [
            ApiResponse(
                responseCode = "200",
                description = "Successful response.",
                content = [Content(mediaType = "application/json", schema = Schema(implementation = MessageDto::class))]
            ),
            ApiResponse(
                responseCode = "401",
                description = "Unauthorized. Bearer token is missing, invalid, or expired. Error body: code 1003, or 5025 when the token is outdated.",
                content = [Content()]
            )
        ]
    )
    suspend fun addTicketMessage(
        @Parameter(hidden = true)
        @CurrentSecurityContext securityContext: SecurityContext,
        @Parameter(name = "ticketNumber", description = "Ticket number.", required = true)
        @PathVariable ticketNumber: String,
        @Parameter(name = "body", description = "Message body.", required = false)
        @RequestPart(value = "body", required = false) body: String?,
        @Parameter(name = "files", description = "Optional attachments.", required = false)
        @RequestPart(value = "files", required = false) files: Flux<FilePart>
    ): MessageDto {
        val token = securityContext.jwtAuthentication().tokenValue()
        val message = supportProxy.addUserTicketMessage(token, ticketNumber, body, files)
        return ownerNameResolver.withSenderNames(message)
    }

    @PostMapping("/tickets/{ticketNumber}/close", produces = [MediaType.APPLICATION_JSON_VALUE])
    @Operation(
        summary = "Close ticket",
        description = """POST /opex/v1/support/tickets/{ticketNumber}/close.
Security: Bearer user-token required. Requires authenticated user JWT.""",
        security = [SecurityRequirement(name = "bearerAuth")],
        responses = [
            ApiResponse(
                responseCode = "200",
                description = "Successful response.",
                content = [Content(mediaType = "application/json", schema = Schema(implementation = TicketDetailDto::class))]
            ),
            ApiResponse(
                responseCode = "401",
                description = "Unauthorized. Bearer token is missing, invalid, or expired. Error body: code 1003, or 5025 when the token is outdated.",
                content = [Content()]
            )
        ]
    )
    suspend fun closeTicket(
        @Parameter(hidden = true)
        @CurrentSecurityContext securityContext: SecurityContext,
        @Parameter(name = "ticketNumber", description = "Ticket number.", required = true)
        @PathVariable ticketNumber: String
    ): TicketDetailDto {
        val token = securityContext.jwtAuthentication().tokenValue()
        val ticket = supportProxy.closeTicket(token, ticketNumber, resolveLanguage())
        return ownerNameResolver.withSenderNames(ticket)
    }

    @PostMapping("/tickets/{ticketNumber}/rating", produces = [MediaType.APPLICATION_JSON_VALUE])
    @Operation(
        summary = "Rate ticket",
        description = """POST /opex/v1/support/tickets/{ticketNumber}/rating.
Security: Bearer user-token required. Requires authenticated user JWT.
Behavior: Rates a closed ticket once. `rating` must be between 1 and 5.""",
        security = [SecurityRequirement(name = "bearerAuth")],
        responses = [
            ApiResponse(
                responseCode = "200",
                description = "Successful response.",
                content = [Content(mediaType = "application/json", schema = Schema(implementation = TicketDetailDto::class))]
            ),
            ApiResponse(
                responseCode = "401",
                description = "Unauthorized. Bearer token is missing, invalid, or expired. Error body: code 1003, or 5025 when the token is outdated.",
                content = [Content()]
            )
        ]
    )
    suspend fun rateTicket(
        @Parameter(hidden = true)
        @CurrentSecurityContext securityContext: SecurityContext,
        @Parameter(name = "ticketNumber", description = "Ticket number.", required = true)
        @PathVariable ticketNumber: String,
        @RequestBody request: RateTicketRequest
    ): TicketDetailDto {
        val token = securityContext.jwtAuthentication().tokenValue()
        val ticket = supportProxy.rateTicket(token, ticketNumber, request.rating, resolveLanguage())
        return ownerNameResolver.withSenderNames(ticket)
    }

    @GetMapping("/subjects", produces = [MediaType.APPLICATION_JSON_VALUE])
    @Operation(
        summary = "List subjects",
        description = """GET /opex/v1/support/subjects.
Security: Bearer user-token required. Requires authenticated user JWT.
Behavior: Returns the active support subjects for the requested language, defaulting to the caller's language when omitted.""",
        security = [SecurityRequirement(name = "bearerAuth")],
        responses = [
            ApiResponse(
                responseCode = "200",
                description = "Successful response.",
                content = [Content(mediaType = "application/json", schema = Schema(implementation = TicketSubjectsResponse::class))]
            ),
            ApiResponse(
                responseCode = "401",
                description = "Unauthorized. Bearer token is missing, invalid, or expired. Error body: code 1003, or 5025 when the token is outdated.",
                content = [Content()]
            )
        ]
    )
    suspend fun getTicketSubjects(
        @Parameter(hidden = true)
        @CurrentSecurityContext securityContext: SecurityContext,
    ): TicketSubjectsResponse {
        return supportProxy.getTicketSubjects(securityContext.jwtAuthentication().tokenValue(), resolveLanguage())
    }

    @GetMapping("/attachments")
    @Operation(
        summary = "Download attachment",
        description = """GET /opex/v1/support/attachments.
Security: Bearer user-token required. Requires authenticated user JWT.
Behavior: Downloads a ticket attachment identified by key. Returns binary file bytes. The caller must own the attachment or hold the admin permission.""",
        security = [SecurityRequirement(name = "bearerAuth")],
        responses = [
            ApiResponse(
                responseCode = "200",
                description = "Successful response.",
                content = [Content(
                    mediaType = "application/octet-stream",
                    schema = Schema(type = "string", format = "binary")
                )]
            ),
            ApiResponse(
                responseCode = "401",
                description = "Unauthorized. Bearer token is missing, invalid, or expired. Error body: code 1003, or 5025 when the token is outdated.",
                content = [Content()]
            ),
            ApiResponse(
                responseCode = "403",
                description = "Forbidden. Caller does not own the attachment and lacks the admin permission. Error body with code and message.",
                content = [Content()]
            )
        ]
    )
    suspend fun downloadTicketAttachment(
        @Parameter(hidden = true)
        @CurrentSecurityContext securityContext: SecurityContext,
        @Parameter(name = "key", description = "Storage object key.", required = true)
        @RequestParam("key") key: String
    ): ResponseEntity<ByteArray> {
        return storageProxy.ownerDownload(securityContext.jwtAuthentication().tokenValue(), attachmentsBucket, key)
    }
}
