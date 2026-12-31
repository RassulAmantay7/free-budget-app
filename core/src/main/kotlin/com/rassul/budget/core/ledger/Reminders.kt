package com.rassul.budget.core.ledger

import com.rassul.budget.core.model.Book
import com.rassul.budget.core.model.Budget
import com.rassul.budget.core.model.Reminder
import com.rassul.budget.core.model.Rule
import com.rassul.budget.core.money.Currency
import com.rassul.budget.core.period.Period
import java.math.BigInteger
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/** Моменты напоминаний. Правила: docs/math.md, раздел 16. */
object Reminders {
    /** Момент № k или null, если его нет. Сравниваются именно моменты: местное время при переводе часов повторяется. */
    fun at(r: Reminder, k: Int, zone: ZoneId): Instant? {
        if (r.every == 0 && k > 0) return null
        val d = Repeats.step(r.start, r.every, r.unit, k)
        return if (d > Period.MAX_DATE) null else ZonedDateTime.of(d, LocalTime.of(r.minute / 60, r.minute % 60), zone).toInstant()
    }

    /** Сколько моментов уже было к [now]. */
    fun passed(r: Reminder, now: Instant, zone: ZoneId): Int { var k = 0; while (at(r, k, zone).let { it != null && it <= now }) k++; return k }

    /** Номер наступившего и ещё не обработанного момента; из пропущенных — самый поздний. */
    fun due(r: Reminder, now: Instant, zone: ZoneId): Int? = if (!r.on) null else (passed(r, now, zone) - 1).takeIf { it >= r.seen }

    /** Ближайший будущий момент — для будильника и списка. */
    fun next(r: Reminder, now: Instant, zone: ZoneId): Instant? = if (!r.on) null else at(r, maxOf(passed(r, now, zone), r.seen), zone)
}

/** Предупреждения о бюджетах и оплатах. Правила: docs/math.md, раздел 17. */
object Alerts {
    val PERCENTS = listOf(50, 70, 80, 90, 100)
    val DAYS = listOf(1, 2, 3, 7)

    /** [key] — по нему убранное предупреждение не показывается снова; дата в нём — для очистки старых. */
    class Limit(val key: String, val budget: Budget, val state: Budgets.State, val currency: Currency)
    class Payment(val key: String, val rule: Rule, val date: LocalDate)

    fun limits(book: Book, today: LocalDate, percent: Int): List<Limit> =
        book.budgets.values.map { it.walletId to it.period }.distinct().flatMap { (w, p) ->
            val g = Budgets.group(book, w, p, today)
            g.cards.mapNotNull { c ->
                val s = c.state ?: return@mapNotNull null
                val near = big(100) * big(s.spent) >= big(percent) * big(s.limit)
                if (s.spent <= 0 || s.over == 0L && !near) null
                else Limit("b:${c.budget.id}:$p:${g.period.from}:${if (s.over > 0) "over" else "$percent"}", c.budget, s, g.currency)
            }
        }

    fun payments(book: Book, today: LocalDate, days: Int): List<Payment> = book.rules.values.mapNotNull { r ->
        val k = maxOf(r.done, Repeats.countBefore(r, today.plusDays(1)))
        val d = Repeats.date(r, k)
        if (d > minOf(r.end ?: Period.MAX_DATE, Period.MAX_DATE) || d > today.plusDays(days.toLong())) null else Payment("r:${r.id}:$d", r, d)
    }.sortedBy { it.date }

    private fun big(x: Number) = BigInteger.valueOf(x.toLong())
}

/** Срок автоматической копии: docs/math.md, раздел 18. */
object AutoCopy {
    val DAYS = listOf(1, 7, 30)
    const val KEEP = 5
    fun due(last: LocalDate?, today: LocalDate, days: Int): Boolean = last == null || today < last || today >= last.plusDays(days.toLong())
}
