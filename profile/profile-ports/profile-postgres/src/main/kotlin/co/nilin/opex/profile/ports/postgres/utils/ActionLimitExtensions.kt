package co.nilin.opex.profile.ports.postgres.utils

import co.nilin.opex.profile.core.data.limitation.ActionLimitRequest
import co.nilin.opex.profile.core.data.limitation.ActionLimitResponse
import co.nilin.opex.profile.core.data.limitation.ActionLimitRule
import co.nilin.opex.profile.ports.postgres.model.entity.ActionLimitModel
import co.nilin.opex.profile.ports.postgres.model.history.ActionLimitHistory
import java.time.LocalDateTime

fun ActionLimitModel.toActionLimitRule() = ActionLimitRule(
    id = requireNotNull(id),
    action = action,
    period = period,
    value = value,
    valueCurrency = valueCurrency,
)

fun ActionLimitModel.toActionLimitResponse() = ActionLimitResponse(
    id = requireNotNull(id),
    userId = userId,
    action = action,
    period = period,
    value = value,
    valueCurrency = valueCurrency,
    enabled = enabled,
    validFrom = validFrom,
    validUntil = validUntil,
    description = description,
    createdBy = createdBy,
    updatedBy = updatedBy,
    createDate = createDate,
    lastUpdateDate = lastUpdateDate
)

fun ActionLimitHistory.toActionLimitResponse() = ActionLimitResponse(
    id = id,
    userId = userId,
    action = action,
    period = period,
    value = value,
    valueCurrency = valueCurrency,
    enabled = enabled,
    validFrom = validFrom,
    validUntil = validUntil,
    description = description,
    createdBy = createdBy,
    updatedBy = updatedBy,
    createDate = createDate,
    lastUpdateDate = lastUpdateDate
)

fun ActionLimitRequest.toActionLimitModel(
    userId: String,
    actorUuid: String,
    previous: ActionLimitResponse?,
    now: LocalDateTime = LocalDateTime.now()
) = ActionLimitModel(
    id = previous?.id,
    userId = userId,
    action = action,
    period = period,
    value = value,
    valueCurrency = valueCurrency,
    enabled = enabled,
    validFrom = validFrom,
    validUntil = validUntil,
    description = description,
    createdBy = previous?.createdBy ?: actorUuid,
    updatedBy = actorUuid,
    createDate = previous?.createDate ?: now,
    lastUpdateDate = now
)
