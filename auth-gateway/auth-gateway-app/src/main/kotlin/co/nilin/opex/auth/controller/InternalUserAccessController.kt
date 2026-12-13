package co.nilin.opex.auth.controller

import co.nilin.opex.auth.service.AdminUserAccessService
import io.swagger.v3.oas.annotations.Hidden
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@Hidden
@RestController
@RequestMapping("/internal/user/{uuid}")
class InternalUserAccessController(private val accessService: AdminUserAccessService) {

    @GetMapping("/permissions")
    suspend fun getPermissions(@PathVariable uuid: String): List<String> {
        return accessService.getPermissions(uuid)
    }
}
