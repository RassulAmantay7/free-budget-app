package com.rassul.budget.core.ledger

import com.rassul.budget.core.model.Book
import com.rassul.budget.core.model.Kind
import com.rassul.budget.core.model.Txn
import com.rassul.budget.core.period.Period
import com.rassul.budget.core.period.PeriodType
import java.math.BigInteger
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** Отчёт за период. Правила и обозначения: docs/math.md, раздел 10. */
object Report {
    /** [categoryId] = null — «Остальное». */
    class Slice(val categoryId: Long?, val amount: Long, val percent: String)
    class Pie(val total: Long, val slices: List<Slice>)
    class Bucket(val from: LocalDate, val to: LocalDate, val income: Long, val expense: Long) { val profit get() = Math.subtractExact(income, expense) }
    /** Деления сверху вниз: значение со знаком (вниз — отрицательное) и подпись по модулю. */
    class Tick(val value: Long, val label: String)
    class Data(
        val opening: Long, val closing: Long, val income: Long, val expense: Long,
        /** Корректировки и исключённые операции: на столько прибыль отличается от разницы остатков. */ val outside: Long,
        val incomePie: Pie, val expensePie: Pie, val buckets: List<Bucket>, val ticks: List<Tick>,
    ) { val profit get() = Math.subtractExact(income, expense) }

    fun build(book: Book, walletId: Long?, p: Period, today: LocalDate, exp: Int, firstDow: Int = 1): Data {
        val h = Ledger.history(book, walletId, p, today)
        val kinds = Ledger.kinds(book, walletId)
        val inc = select(h, kinds, Kind.INCOME); val out = select(h, kinds, Kind.EXPENSE)
        val buckets = split(p, firstDow).filter { it.first <= today }.map { (a, z) ->
            Bucket(a, z, Overview.sum(inc.filter { it.date in a..z }), -Overview.sum(out.filter { it.date in a..z }))
        }
        val profit = Math.subtractExact(h.income, h.expense)
        val outside = Math.subtractExact(Math.subtractExact(h.closing, h.opening), profit)
        return Data(h.opening, h.closing, h.income, h.expense, outside, pie(book, inc), pie(book, out), buckets,
            ticks(buckets.maxOfOrNull { it.income } ?: 0, buckets.maxOfOrNull { it.expense } ?: 0, exp))
    }

    /** Отчётные операции одного вида за период, не позже сегодня (docs/math.md, 9). */
    fun operations(book: Book, walletId: Long?, p: Period, kind: Kind, today: LocalDate): List<Txn> =
        select(Ledger.history(book, walletId, p, today), Ledger.kinds(book, walletId), kind)

    private fun select(h: Ledger.History, kinds: (Txn) -> Kind?, kind: Kind) = h.days.filter { it.endBalance != null }.flatMap { it.txns }
        .filter { !it.excludeReport && kinds(it) == kind }

    /** Доли по родительским категориям; больше [limit] групп — последние сливаются в «Остальное» (docs/math.md, 10.2). */
    fun pie(book: Book, txns: List<Txn>, limit: Int = 6): Pie {
        val total = Math.abs(Overview.sum(txns))
        val groups = Overview.byCategory(txns) { book.categories[it.categoryId]?.parentId ?: it.categoryId }.sortedByDescending { Math.abs(it.amount) }
        fun slice(id: Long?, x: Long) = Slice(id, Math.abs(x), Overview.percent(Math.abs(x), total))
        if (total == 0L) return Pie(0, emptyList())
        if (groups.size <= limit) return Pie(total, groups.map { slice(it.categoryId, it.amount) })
        val head = groups.take(limit - 1)
        return Pie(total, head.map { slice(it.categoryId, it.amount) } + slice(null, groups.drop(limit - 1).fold(0L) { a, g -> Math.addExact(a, g.amount) }))
    }

    /** Разбивка периода на отрезки, обрезанные его границами (docs/math.md, 10.3). */
    fun split(p: Period, firstDow: Int = 1): List<Pair<LocalDate, LocalDate>> {
        val days = ChronoUnit.DAYS.between(p.from, p.to) + 1
        val months = (p.to.year - p.from.year) * 12 + p.to.monthValue - p.from.monthValue + 1
        val part = when (p.type) {
            PeriodType.DAY, PeriodType.WEEK -> PeriodType.DAY
            PeriodType.MONTH -> PeriodType.WEEK
            PeriodType.QUARTER, PeriodType.YEAR -> PeriodType.MONTH
            else -> if (days <= 14) PeriodType.DAY else if (days <= 92) PeriodType.WEEK else if (months <= 24) PeriodType.MONTH else PeriodType.YEAR
        }
        val out = ArrayList<Pair<LocalDate, LocalDate>>()
        var a = p.from
        while (a <= p.to) {
            val z = minOf(Period.of(part, a, firstDow).to, p.to)
            out += a to z
            a = z.plusDays(1)
        }
        return out
    }

    /** Двусторонняя шкала: доход вверх, расход вниз (docs/math.md, 10.4). */
    fun ticks(up: Long, down: Long, exp: Int): List<Tick> {
        if (up == 0L && down == 0L) return emptyList()
        val h = Overview.step(BigInteger.valueOf(up) + BigInteger.valueOf(down), 6, exp)
        val unit = h * BigInteger.TEN.pow(exp)
        val top = (BigInteger.valueOf(up) / unit).toInt(); val low = (BigInteger.valueOf(down) / unit).toInt()
        return (top downTo -low).map { Tick((unit * BigInteger.valueOf(it.toLong())).longValueExact(), Overview.label(h * BigInteger.valueOf(Math.abs(it).toLong()))) }
    }
}
