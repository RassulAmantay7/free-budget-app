package com.rassul.budget.core.period

import java.time.LocalDate
import java.time.temporal.ChronoUnit

enum class PeriodType { DAY, WEEK, MONTH, QUARTER, YEAR, ALL, CUSTOM }

/** Период с включёнными границами. Правила: docs/math.md, раздел 3. */
data class Period(val type: PeriodType, val from: LocalDate, val to: LocalDate) {
    init { require(from <= to) { "Дата начала позже даты окончания" } }

    /** Соседний период; листаем от начала, иначе 31-е число «съезжает». Для «всего времени» — null. */
    fun shift(n: Long, firstDow: Int = 1): Period? = when (type) {
        PeriodType.DAY -> of(type, from.plusDays(n), firstDow)
        PeriodType.WEEK -> Period(type, from.plusDays(7 * n), to.plusDays(7 * n))
        PeriodType.MONTH -> of(type, from.plusMonths(n), firstDow)
        PeriodType.QUARTER -> of(type, from.plusMonths(3 * n), firstDow)
        PeriodType.YEAR -> of(type, from.plusYears(n), firstDow)
        PeriodType.CUSTOM -> (ChronoUnit.DAYS.between(from, to) + 1).let { Period(type, from.plusDays(it * n), to.plusDays(it * n)) }
        PeriodType.ALL -> null
    }

    companion object {
        val MIN_DATE: LocalDate = LocalDate.of(1900, 1, 1)
        val MAX_DATE: LocalDate = LocalDate.of(2100, 12, 31)

        /** Период, содержащий [d]. [firstDow]: 1 = понедельник … 7 = воскресенье. */
        fun of(type: PeriodType, d: LocalDate, firstDow: Int = 1): Period = when (type) {
            PeriodType.DAY -> Period(type, d, d)
            PeriodType.WEEK -> d.minusDays(((d.dayOfWeek.value - firstDow + 7) % 7).toLong()).let { Period(type, it, it.plusDays(6)) }
            PeriodType.MONTH -> d.withDayOfMonth(1).let { Period(type, it, it.plusMonths(1).minusDays(1)) }
            PeriodType.QUARTER -> LocalDate.of(d.year, (d.monthValue - 1) / 3 * 3 + 1, 1).let { Period(type, it, it.plusMonths(3).minusDays(1)) }
            PeriodType.YEAR -> Period(type, LocalDate.of(d.year, 1, 1), LocalDate.of(d.year, 12, 31))
            else -> error("Для этого вида нужны явные границы")
        }

        fun all(firstTxn: LocalDate?, today: LocalDate) =
            Period(PeriodType.ALL, if (firstTxn != null && firstTxn < today) firstTxn else today, today)

        fun custom(a: LocalDate, z: LocalDate) = Period(PeriodType.CUSTOM, a, z)
    }
}
