package co.nilin.opex.auth.controller

import co.nilin.opex.auth.proxy.KeycloakProxy
import co.nilin.opex.common.OpexError
import co.nilin.opex.auth.service.AdminUserAccessService
import io.swagger.v3.oas.annotations.Hidden
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@Hidden
@RestController
@RequestMapping("/internal/user")
class InternalUserAccessController(
    private val accessService: AdminUserAccessService,
    private val keycloakProxy: KeycloakProxy
) {
    data class TransferRecipient(val uuid: String, val firstName: String?, val lastName: String?)

    @GetMapping("/recipient/{username}")
    suspend fun findRecipient(@PathVariable username: String): TransferRecipient {
        val user = keycloakProxy.findByInternalId(username) ?: throw OpexError.UserNotFound.exception()
        return TransferRecipient(user.id, user.firstName, user.lastName)
    }

    @GetMapping("/{uuid}/permissions")
    suspend fun getPermissions(@PathVariable uuid: String): List<String> {
        return accessService.getPermissions(uuid)
    }
}
