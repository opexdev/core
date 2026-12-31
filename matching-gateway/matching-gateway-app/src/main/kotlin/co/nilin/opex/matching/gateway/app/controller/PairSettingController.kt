package co.nilin.opex.matching.gateway.app.controller

import co.nilin.opex.common.OpexError
import co.nilin.opex.matching.gateway.ports.postgres.dto.NewestPair
import co.nilin.opex.matching.gateway.ports.postgres.dto.PairSetting
import co.nilin.opex.matching.gateway.ports.postgres.service.PairSettingService
import org.springframework.security.core.annotation.CurrentSecurityContext
import org.springframework.security.core.context.SecurityContext
import org.springframework.web.bind.annotation.*
import java.math.BigDecimal

@RestController
@RequestMapping("/pair-setting")
class PairSettingController(private val pairSettingService: PairSettingService) {

    @GetMapping("/{pair}")
    suspend fun getPairSetting(@PathVariable pair: String): PairSetting {
        return pairSettingService.load(pair)
    }

    @GetMapping
    suspend fun getPairSettings(): List<PairSetting> {
        return pairSettingService.loadAll()
    }

    @PostMapping("/newest")
    suspend fun getNewestPairs(
        @RequestParam(required = false) quote: String?,
        @RequestParam limit: Int,
        @RequestBody pairs: Set<String>,
    ): List<NewestPair> {
        if (limit !in 1..1000) throw OpexError.BadRequest.exception("Invalid ranking limit")
        return pairSettingService.loadNewest(pairs, quote, limit)
    }

    @PutMapping
    suspend fun updatePairSetting(
        @RequestBody pairSetting: PairSetting,
        @CurrentSecurityContext securityContext: SecurityContext
    ): PairSetting {
        return pairSettingService.update(pairSetting, securityContext.authentication.name)
    }
}