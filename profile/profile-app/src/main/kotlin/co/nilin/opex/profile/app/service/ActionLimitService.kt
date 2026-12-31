package co.nilin.opex.profile.app.service

import co.nilin.opex.common.OpexError
import co.nilin.opex.common.security.Permissions
import co.nilin.opex.common.security.perm
import co.nilin.opex.profile.core.data.limitation.*
import co.nilin.opex.profile.core.spi.ActionLimitPersister
import co.nilin.opex.profile.core.spi.UserAccessProxy
import co.nilin.opex.profile.core.spi.WalletProxy
import org.springframework.beans.factory.annotation.Value
import org.springframework.security.core.Authentication
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
class ActionLimitService(
    private val actionLimitPersister: ActionLimitPersister,
    private val userAccessProxy: UserAccessProxy,
    private val walletProxy: WalletProxy,
    @Value("\${app.withdraw-volume-calculation-currency}") private val quoteCurrency: String
) {
    private fun Authentication.isSuperAdmin() = authorities.any { it.authority == perm(Permissions.ALL) }

    fun getLimitActions(actor: Authentication) = LimitAction.values().filter {
        actor.isSuperAdmin() || !it.adminOnly
    }

    private suspend fun validateUserAccess(actor: Authentication, userId: String) {
        if (actor.isSuperAdmin()) return
        if (actor.name.equals(userId, ignoreCase = true)) throw OpexError.Forbidden.exception()
        val permissions = userAccessProxy.getPermissions(userId)
        val isPrivileged = permissions.any {
            it == Permissions.ALL || Permissions.isAdminPermission(it) || it in Permissions.Service.all
        }
        if (isPrivileged) {
            throw OpexError.Forbidden.exception()
        }
    }

    suspend fun getEffectiveActionLimits(userId: String, action: LimitAction, userLevel: String?): List<ActionLimitRule> =
        resolveActionLimits(userId, userLevel, listOf(action), action)

    private suspend fun resolveActionLimits(
        userId: String, userLevel: String?, actions: List<LimitAction>, action: LimitAction? = null
    ): List<ActionLimitRule> {
        val overrides = actionLimitPersister.findActiveActionLimits(userId, action).filter { it.action in actions }
        val defaults = actionLimitPersister.findDefaultActionLimits(action).filter { it.action in actions }
        if (defaults.isEmpty()) return overrides
        val level = userLevel ?: getActionLimitUserLevel(userAccessProxy.getRoles(userId))
        val overridden = overrides.map { it.action to it.period }.toSet()
        return overrides + defaults.filter { it.userLevel == level && (it.action to it.period) !in overridden }
            .map { ActionLimitRule(it.id, it.action, it.period, value = it.value, valueCurrency = quoteCurrency) }
    }

    private fun getActionLimitUserLevel(roles: List<String>): String =
        listOf("super-admin", "admin", "user-3", "user-2", "user-1").firstOrNull { it in roles } ?: "user-1"

    private fun Authentication.getActionLimitUserLevel(): String? {
        val jwt = (this as? JwtAuthenticationToken)?.token ?: return null
        return getActionLimitUserLevel(jwt.getClaimAsStringList("roles").orEmpty())
    }

    suspend fun getVolumeLimitConfigs(action: LimitAction, actor: Authentication?): List<VolumeLimitConfig> {
        val defaults = actionLimitPersister.findDefaultActionLimits(action).groupBy { it.userLevel }
        val level = actor?.getActionLimitUserLevel()
        val effective = if (actor == null || level == null) null else
            getEffectiveActionLimits(actor.name, action, level)
                .associate { it.period to it.value }
        val levels = if (level != null && !effective.isNullOrEmpty()) defaults.keys + level else defaults.keys

        return levels.map { userLevel ->
            val roleDefaults = defaults[userLevel].orEmpty()
            val values = if (userLevel == level && effective != null) effective
                else roleDefaults.associate { it.period to it.value }
            val name = (roleDefaults.firstOrNull { it.period == LimitPeriod.DAY } ?: roleDefaults.firstOrNull())?.name ?: userLevel
            VolumeLimitConfig(name, values[LimitPeriod.DAY], values[LimitPeriod.WEEK], values[LimitPeriod.MONTH], userLevel)
        }
    }

    private suspend fun getVisibleActionLimits(userId: String, actor: Authentication): List<ActionLimitResponse> {
        val allowed = getLimitActions(actor)
        return actionLimitPersister.findByUserId(userId).filter { it.action in allowed }
    }

    suspend fun getUserActionLimits(userId: String, actor: Authentication): List<ActionLimitResponse> {
        validateUserAccess(actor, userId)
        return getVisibleActionLimits(userId, actor)
    }

    suspend fun getUserActionLimitHistory(
        userId: String,
        actor: Authentication,
        offset: Int,
        size: Int
    ): List<ActionLimitResponse> {
        validateUserAccess(actor, userId)
        if (offset < 0 || size <= 0) throw OpexError.InvalidRequestBody.exception()
        return actionLimitPersister.findHistoryByUserId(userId, getLimitActions(actor), offset, size)
    }

    suspend fun getMyActionLimitUsage(actor: Authentication) = getActionLimitUsage(actor.name, actor)

    suspend fun resetActionLimitUsage(userId: String, actor: Authentication, request: ResetActionLimitUsageRequest) {
        if (request.action !in getLimitActions(actor)) throw OpexError.Forbidden.exception()
        validateUserAccess(actor, userId)
        walletProxy.resetActionLimitUsage(userId, actor.name, request)
    }

    suspend fun getUserActionLimitUsage(userId: String, actor: Authentication): List<ActionLimitUsageResponse> {
        validateUserAccess(actor, userId)
        return getActionLimitUsage(userId, actor)
    }

    private suspend fun getActionLimitUsage(userId: String, actor: Authentication): List<ActionLimitUsageResponse> {
        val level = if (actor.name == userId) actor.getActionLimitUserLevel() else null
        val rules = resolveActionLimits(userId, level, getLimitActions(actor))
        return if (rules.isEmpty()) emptyList() else walletProxy.getActionLimitUsage(userId, rules)
    }

    private suspend fun getEditableActionLimit(id: Long, actor: Authentication): ActionLimitResponse {
        val rule = actionLimitPersister.findByIdForUpdate(id)
            ?: throw OpexError.NoRecordFound.exception()
        if (rule.action !in getLimitActions(actor)) throw OpexError.Forbidden.exception()
        return rule
    }

    @Transactional
    suspend fun saveActionLimit(
        userId: String,
        actor: Authentication,
        request: ActionLimitRequest,
        id: Long? = null
    ): ActionLimitResponse {
        if (request.action !in getLimitActions(actor)) throw OpexError.Forbidden.exception()
        validateUserAccess(actor, userId)
        request.validate(quoteCurrency)
        val old = id?.let { getEditableActionLimit(it, actor) }
        if (old != null && old.userId != userId) throw OpexError.Forbidden.exception()
        return actionLimitPersister.save(userId, actor.name, request, old)
    }

    @Transactional
    suspend fun updateActionLimitStatus(id: Long, actor: Authentication, enabled: Boolean): ActionLimitResponse {
        val row = getEditableActionLimit(id, actor)
        validateUserAccess(actor, row.userId)
        return actionLimitPersister.updateActionLimitStatus(row.id, actor.name, enabled)
    }
}
