package com.rassul.budget.core.ledger

import com.rassul.budget.core.model.Book
import com.rassul.budget.core.model.Kind
import com.rassul.budget.core.model.Txn
import com.rassul.budget.core.money.Money
import com.rassul.budget.core.period.Period
import com.rassul.budget.core.period.PeriodType
import java.math.BigInteger
import java.time.LocalDate
import java.time.YearMonth

/** Расчёты экранов «Обзор» и «Операции». Правила и обозначения: docs/math.md, раздел 9. */
object Overview {
    /** [current] — по дням 1…сегодня, [average] — по всем дням месяца или null, если прошлых месяцев нет. */
    class Line(val current: List<Long>, val average: List<Long>?, val scale: Scale?)
    class Trend(val month: YearMonth, val expense: Line, val income: Line, /** Сколько прошлых месяцев в среднем, 0…3. */ val months: Int)

    /** Метки шкалы: 0, h, 2h, 3h, 4h в минимальных единицах и готовые подписи. */
    class Scale(val ticks: List<Long>, val labels: List<String>) { val top get() = ticks.last() }

    class TopItem(val categoryId: Long, val amount: Long, val percent: String)
    class Top(val total: Long, val items: List<TopItem>)
    class MonthGroup(val month: YearMonth, val net: Long, val txns: List<Txn>)
    class CategoryGroup(val categoryId: Long, val amount: Long, val txns: List<Txn>)

    /** Новые сверху: дата, затем порядок внутри дня. */
    val NEWEST: Comparator<Txn> = compareByDescending<Txn> { it.date }.thenByDescending { it.seq }

    /** Накопленные расход и доход месяца и среднее прошлых месяцев (docs/math.md, 9.1). */
    fun trend(book: Book, walletId: Long?, today: LocalDate, exp: Int): Trend {
        val ids = Ledger.scope(book, walletId).also(Ledger::oneCurrency).mapTo(HashSet()) { it.id }
        val seen = book.txns.values.filter { it.walletId in ids && it.date <= today }
        val kindOf = Ledger.kinds(book, walletId)
        val now = YearMonth.from(today)
        val first = seen.minOfOrNull { it.date }?.let { YearMonth.from(it) }
        val past = (1L..3L).map { now.minusMonths(it) }.filter { first != null && it >= first }
        fun line(kind: Kind): Line {
            val byMonth = seen.filter { !it.excludeReport && kindOf(it) == kind }.groupBy { YearMonth.from(it.date) }
            fun cumulative(m: YearMonth, upTo: Int): List<Long> {
                val day = LongArray(32)
                for (t in byMonth[m].orEmpty()) day[t.date.dayOfMonth] = Math.addExact(day[t.date.dayOfMonth], if (kind == Kind.EXPENSE) Math.negateExact(t.amount) else t.amount)
                var s = 0L
                return (1..upTo).map { s = Math.addExact(s, day[it]); s } // в коротком месяце лишние дни повторяют его итог
            }
            val cur = cumulative(now, today.dayOfMonth)
            val avg = if (past.isEmpty()) null else past.map { cumulative(it, now.lengthOfMonth()) }.let { ms ->
                (0 until now.lengthOfMonth()).map { k ->
                    Money.round(ms.fold(BigInteger.ZERO) { a, m -> a + BigInteger.valueOf(m[k]) }, BigInteger.valueOf(ms.size.toLong()), 0).longValueExact()
                }
            }
            return Line(cur, avg, scale(maxOf(cur.max(), avg?.max() ?: 0L), exp))
        }
        return Trend(now, line(Kind.EXPENSE), line(Kind.INCOME), past.size)
    }

    private val STEPS = listOf("10", "15", "20", "25", "30", "40", "50", "60", "80").map { BigInteger(it) }

    /** Наименьший «круглый» шаг в основных единицах, при котором [parts] делений не меньше [max] (docs/math.md, 9.4). */
    internal fun step(max: BigInteger, parts: Long, exp: Int): BigInteger {
        val k = BigInteger.valueOf(parts) * BigInteger.TEN.pow(exp)
        var pow = BigInteger.ONE
        while (true) {
            for (s in STEPS) {
                val (h, rest) = (s * pow).divideAndRemainder(BigInteger.TEN)
                if (rest.signum() == 0 && k * h >= max) return h
            }
            pow *= BigInteger.TEN
        }
    }

    /** Шкала из четырёх делений. null — рисовать нечего. */
    fun scale(max: Long, exp: Int): Scale? {
        if (max <= 0) return null
        val h = step(BigInteger.valueOf(max), 4, exp)
        val ticks = (0L..4L).map { h * BigInteger.valueOf(it) }
        return Scale(ticks.map { (it * BigInteger.TEN.pow(exp)).longValueExact() }, ticks.map { label(it) })
    }

    internal fun label(v: BigInteger): String {
        for ((p, s) in listOf(12 to "T", 9 to "B", 6 to "M", 3 to "K")) if (v >= BigInteger.TEN.pow(p))
            return v.toBigDecimal().movePointLeft(p).stripTrailingZeros().toPlainString() + " " + s
        return v.toString()
    }

    /** Крупнейшие расходы; подкатегории складываются в родителя (docs/math.md, 9.2). */
    fun top(book: Book, walletId: Long?, type: PeriodType, today: LocalDate, count: Int = 3): Top {
        val ids = Ledger.scope(book, walletId).also(Ledger::oneCurrency).mapTo(HashSet()) { it.id }
        val kindOf = Ledger.kinds(book, walletId)
        val p = Period.of(type, today)
        val list = book.txns.values.filter {
            it.walletId in ids && it.date >= p.from && it.date <= today && !it.excludeReport && kindOf(it) == Kind.EXPENSE
        }
        val total = list.fold(0L) { a, t -> Math.subtractExact(a, t.amount) }
        if (total == 0L) return Top(0, emptyList()) // в том числе когда все суммы стали нулём после пересчёта валют
        val groups = byCategory(list) { book.categories[it.categoryId]?.parentId ?: it.categoryId }
        return Top(total, groups.sortedBy { it.amount }.take(count).map { TopItem(it.categoryId, -it.amount, percent(-it.amount, total)) })
    }

    /** Доля [part] в [whole] до целого процента, HALF_UP (docs/math.md, 9.2). */
    fun percent(part: Long, whole: Long): String {
        if (whole <= 0) return ""
        val e = BigInteger.valueOf(whole)
        val p = (BigInteger.valueOf(200) * BigInteger.valueOf(part) + e) / (BigInteger.TWO * e)
        return when {
            p.signum() == 0 -> "<1%" // в том числе группа, ставшая нулём после пересчёта валют
            part < whole && p.toInt() >= 100 -> ">99%"
            else -> "$p%"
        }
    }

    /** Группы в порядке самой новой операции; внутри группы — новые сверху (docs/math.md, 9.3). */
    fun byCategory(txns: Collection<Txn>, key: (Txn) -> Long = { it.categoryId }): List<CategoryGroup> =
        txns.sortedWith(NEWEST).groupBy(key).map { (c, ts) -> CategoryGroup(c, sum(ts), ts) }
            .sortedWith(compareByDescending<CategoryGroup> { it.txns[0].date }.thenByDescending { it.txns[0].seq }.thenBy { it.categoryId })

    /** Группы по месяцам, новые сверху (docs/math.md, 9.3). */
    fun byMonth(txns: Collection<Txn>): List<MonthGroup> =
        txns.sortedWith(NEWEST).groupBy { YearMonth.from(it.date) }.map { (m, ts) -> MonthGroup(m, sum(ts), ts) }

    fun sum(txns: Collection<Txn>): Long = txns.fold(0L) { a, t -> Math.addExact(a, t.amount) }
}
