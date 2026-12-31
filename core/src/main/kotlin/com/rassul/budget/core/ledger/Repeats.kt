package com.rassul.budget.core.ledger

import com.rassul.budget.core.model.Book
import com.rassul.budget.core.model.BookError
import com.rassul.budget.core.model.RepeatUnit
import com.rassul.budget.core.model.Rule
import com.rassul.budget.core.period.Period
import java.time.LocalDate

/** Даты и создание регулярных операций. Правила: docs/math.md, раздел 14. */
object Repeats {
    /** Больше дат за один запуск — вероятно, сбита дата телефона: сначала спросить. */
    const val ASK = 400

    /** Почему правило не выполнено. [ask] — сколько операций ждут разрешения. */
    class Issue(val ruleId: Long, val message: String, val ask: Int = 0)
    class Result(val book: Book, val created: Int, val issues: List<Issue>)

    /** Дата № k от исходной: 31-е число не «съезжает» после февраля. */
    fun date(r: Rule, k: Int): LocalDate = step(r.start, r.every, r.unit, k)

    internal fun step(start: LocalDate, every: Int, unit: RepeatUnit, k: Int): LocalDate = (k.toLong() * every).let {
        when (unit) {
            RepeatUnit.DAY -> start.plusDays(it)
            RepeatUnit.WEEK -> start.plusWeeks(it)
            RepeatUnit.MONTH -> start.plusMonths(it)
            RepeatUnit.YEAR -> start.plusYears(it)
        }
    }

    private fun last(r: Rule) = minOf(r.end ?: Period.MAX_DATE, Period.MAX_DATE)

    /** Следующая дата или null, если правило закончено. */
    fun next(r: Rule): LocalDate? = date(r, r.done).takeIf { it <= last(r) }

    /** Сколько дат правила раньше [d]. */
    fun countBefore(r: Rule, d: LocalDate): Int { var k = 0; while (date(r, k).let { it < d && it <= last(r) }) k++; return k }

    /** Сколько операций создаст правило, если запустить его [today]. */
    fun due(r: Rule, today: LocalDate): Int = maxOf(0, countBefore(r, today.plusDays(1)) - r.done)

    /** Создаёт все наступившие операции. [allowed] — правила, для которых пользователь разрешил больше [ASK] дат. */
    fun run(book: Book, today: LocalDate, allowed: Set<Long> = emptySet()): Result {
        var b = book; var created = 0
        val issues = ArrayList<Issue>()
        for (id in book.rules.keys) {
            val n = due(b.rules.getValue(id), today)
            if (n > ASK && id !in allowed) { issues += Issue(id, "Создать операций: $n? Проверьте дату на телефоне", n); continue }
            try {
                repeat(n) { val r = b.rules.getValue(id); b = b.perform(r, date(r, r.done)); created++ }
            } catch (e: BookError) { issues += Issue(id, e.message!!) }
        }
        return Result(b, created, issues)
    }
}
