package co.nilin.opex.wallet.core.service

import co.nilin.opex.wallet.core.model.LimitPeriod
import com.ibm.icu.util.Calendar
import com.ibm.icu.util.TimeZone
import com.ibm.icu.util.ULocale
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Component
import java.time.DayOfWeek
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.temporal.TemporalAdjusters
import java.util.Locale

@Component
class ActionLimitCalendar(
    @Value("\${app.action-limit.week-start:SATURDAY}") private val weekStart: DayOfWeek = DayOfWeek.SATURDAY,
    @Value("\${app.action-limit.month-calendar:persian}") monthCalendar: String
) {
    private val monthLocale = Locale.Builder().setUnicodeLocaleKeyword("ca", monthCalendar).build()
    private val utc = TimeZone.getTimeZone("UTC")

    init {
        require(monthCalendar.isNotBlank() && Calendar.getInstance(utc, monthLocale).type == ULocale.toLegacyType("ca", monthCalendar)) {
            "Invalid ACTION_LIMIT_MONTH_CALENDAR: $monthCalendar"
        }
    }

    fun getPeriodStart(period: LimitPeriod, time: LocalDateTime): LocalDateTime {
        val date = time.toLocalDate()
        return when (period) {
            LimitPeriod.DAY -> date
            LimitPeriod.WEEK -> date.with(TemporalAdjusters.previousOrSame(weekStart))
            LimitPeriod.MONTH -> {
                val calendar = Calendar.getInstance(utc, monthLocale)
                calendar.timeInMillis = date.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli()
                date.minusDays((calendar.get(Calendar.DAY_OF_MONTH) - 1).toLong())
            }
        }.atStartOfDay()
    }
}
