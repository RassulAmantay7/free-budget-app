package com.rassul.budget.core

import com.rassul.budget.core.ledger.Ledger
import com.rassul.budget.core.ledger.Overview
import com.rassul.budget.core.ledger.Report
import com.rassul.budget.core.model.*
import com.rassul.budget.core.money.Currency
import com.rassul.budget.core.money.Money
import com.rassul.budget.core.period.Period
import com.rassul.budget.core.period.PeriodType
import org.junit.Assert.*
import org.junit.Test
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.YearMonth
import kotlin.random.Random

/** Сверка docs/math.md, разделы 9 и 10, с независимым прямым расчётом. Данные выдуманные. */
class OverviewAuditTest {
    private fun d(s: String) = LocalDate.parse(s)
    private val todays = listOf("2028-02-29", "2028-03-31", "2027-02-28", "2027-01-01", "2027-12-31", "2028-05-10").map(::d)

    /** Кошельки: 1, 2 обычные, 3 архивный, 4 исключён из итога. Категории: 5–12 расход (8 и 9 — дети 5), 13–14 доход, 15 корректировка. */
    private fun random(r: Random, today: LocalDate): Book {
        val c = Currency.of("EUR")
        val w = (1L..4L).associateWith { Wallet(it, "К$it", c, r.nextLong(-5000, 5000), archived = it == 3L, excludeTotal = it == 4L) }
        val cats = (5L..15L).associateWith { Category(it, if (it <= 12) Kind.EXPENSE else if (it <= 14) Kind.INCOME else Kind.ADJUST, "Кат$it", if (it == 8L || it == 9L) 5 else null) }
        val span = listOf(20L, 60L, 150L, 900L).random(r)
        val tx = (1L..r.nextLong(0, 90)).associate { i ->
            val cat = r.nextLong(5, 16)
            val x = r.nextLong(1, 6) * listOf(1L, 100L, 33333L).random(r) // мало значений: равные суммы не редкость
            (100 + i) to Txn(100 + i, r.nextLong(1, 5), cat, if (cat <= 12 || cat == 15L && r.nextBoolean()) -x else x,
                today.plusDays(r.nextLong(-span, 15)), i, excludeReport = r.nextInt(6) == 0)
        }
        return Book(w, cats, tx, nextId = 1000)
    }
    private fun inScope(t: Txn, w: Long?) = if (w == null) t.walletId <= 2 else t.walletId == w
    private fun group(c: Long) = if (c == 8L || c == 9L) 5L else c
    private fun pct(s: Long, e: Long): String {
        val p = BigDecimal(s * 100).divide(BigDecimal(e), 0, RoundingMode.HALF_UP).toInt()
        return if (p == 0) "<1%" else if (p == 100 && s < e) ">99%" else "$p%"
    }
    /** Порядок 9.2: сумма, дата и seq последней операции, id. */
    private fun ranked(ts: List<Txn>) = ts.map { group(it.categoryId) }.distinct().map { g -> g to ts.filter { group(it.categoryId) == g } }
        .sortedWith { a, b ->
            val last = { l: List<Txn> -> l.maxWith(compareBy<Txn> { it.date }.thenBy { it.seq }) }
            val x = Math.abs(a.second.sumOf { it.amount }); val y = Math.abs(b.second.sumOf { it.amount })
            if (x != y) y.compareTo(x) else if (last(a.second).date != last(b.second).date) last(b.second).date.compareTo(last(a.second).date) else last(b.second).seq.compareTo(last(a.second).seq)
        }.map { (g, l) -> g to Math.abs(l.sumOf { it.amount }) }

    @Test fun trendAndTopMatchDirectCount() {
        val r = Random(9)
        repeat(1500) {
            val today = todays.random(r); val b = random(r, today); val w = listOf(null, 1L, 3L, 4L).random(r)
            val all = b.txns.values.filter { inScope(it, w) && it.date <= today }
            val t = Overview.trend(b, w, today, 2)
            val past = (1L..3L).map { YearMonth.from(today).minusMonths(it) }.filter { m -> all.any { YearMonth.from(it.date) <= m } }
            assertEquals(past.size, t.months)
            for ((kind, line) in listOf(Kind.EXPENSE to t.expense, Kind.INCOME to t.income)) {
                fun c(m: YearMonth, k: Int) = all.filter { !it.excludeReport && b.categories[it.categoryId]!!.kind == kind && YearMonth.from(it.date) == m && it.date.dayOfMonth <= k }.sumOf { Math.abs(it.amount) }
                assertEquals((1..today.dayOfMonth).map { c(YearMonth.from(today), it) }, line.current)
                assertEquals(if (past.isEmpty()) null else (1..today.lengthOfMonth()).map { k ->
                    BigDecimal(past.sumOf { c(it, k) }).divide(BigDecimal(past.size), 0, RoundingMode.HALF_UP).toLong() }, line.average)
                val m = maxOf(line.current.max(), line.average?.max() ?: 0)
                assertEquals(m == 0L, line.scale == null)
            }
            for (type in listOf(PeriodType.WEEK, PeriodType.MONTH)) {
                val from = if (type == PeriodType.MONTH) today.withDayOfMonth(1) else today.minusDays(today.dayOfWeek.value - 1L)
                val ts = all.filter { it.date >= from && !it.excludeReport && it.categoryId <= 12 }
                val e = ts.sumOf { -it.amount }
                val top = Overview.top(b, w, type, today)
                assertEquals(e, top.total)
                assertEquals(ranked(ts).take(3).map { (g, s) -> "$g $s ${pct(s, e)}" }, top.items.map { "${it.categoryId} ${it.amount} ${it.percent}" })
            }
            assertEquals(Ledger.balance(Ledger.scope(b, w), b.txns.values, today, today),
                Ledger.scope(b, w).sumOf { it.initial } + Overview.byMonth(all).sumOf { it.net })
            assertEquals(all.sumOf { it.amount }, Overview.byCategory(all).sumOf { it.amount })
        }
    }

    @Test fun reportMatchesDirectCount() {
        val r = Random(10)
        repeat(2500) {
            val today = todays.random(r); val b = random(r, today); val w = listOf(null, 2L, 3L, 4L).random(r)
            val type = PeriodType.values().random(r)
            val a = today.plusDays(r.nextLong(-800, 20))
            val p = when (type) {
                PeriodType.ALL -> Period.all(b.txns.values.minOfOrNull { it.date }, today)
                PeriodType.CUSTOM -> Period.custom(a, a.plusDays(listOf(0L, 13, 14, 91, 92, 400, 900).random(r)))
                else -> Period.of(type, a)
            }
            val dow = r.nextInt(1, 8)
            val own = b.txns.values.filter { inScope(it, w) && it.date <= today }
            val ts = own.filter { it.date in p.from..p.to }
            fun rep(k: Kind, x: List<Txn> = ts) = x.filter { !it.excludeReport && b.categories[it.categoryId]!!.kind == k }
            val x = Report.build(b, w, p, today, 2, dow)
            val start = Ledger.scope(b, w).sumOf { it.initial }
            assertEquals(start + own.filter { it.date < p.from }.sumOf { it.amount }, x.opening)
            assertEquals(start + own.filter { it.date <= p.to }.sumOf { it.amount }, x.closing)
            assertEquals(rep(Kind.INCOME).sumOf { it.amount }, x.income); assertEquals(-rep(Kind.EXPENSE).sumOf { it.amount }, x.expense)
            assertEquals(ts.filter { it.excludeReport || it.categoryId == 15L }.sumOf { it.amount }, x.outside)
            assertEquals(x.closing - x.opening, x.profit + x.outside)
            assertEquals(x.income, x.buckets.sumOf { it.income }); assertEquals(x.expense, x.buckets.sumOf { it.expense })
            for ((kind, pie) in listOf(Kind.INCOME to x.incomePie, Kind.EXPENSE to x.expensePie)) {
                val want = ranked(rep(kind)); val e = want.sumOf { it.second }
                val cut = if (want.size <= 6) want else want.take(5) + (null to want.drop(5).sumOf { it.second })
                assertEquals(cut.map { (g, s) -> "$g $s ${pct(s, e)}" }, pie.slices.map { "${it.categoryId} ${it.amount} ${it.percent}" })
                assertEquals(e, pie.total); assertEquals(rep(kind).toSet(), Report.operations(b, w, p, kind, today).toSet())
            }
            // отрезки покрывают период без дыр и наложений
            val s = Report.split(p, dow)
            assertEquals(p.from, s.first().first); assertEquals(p.to, s.last().second)
            s.zipWithNext { u, v -> assertEquals(u.second.plusDays(1), v.first) }
            assertEquals(s.count { it.first <= today }, x.buckets.size)
        }
    }

    @Test fun scalesAreSmallestRoundStep() {
        fun round(h: Long): Boolean { var x = h; while (x % 10 == 0L) x /= 10; return x in setOf(1L, 15, 2, 25, 3, 4, 5, 6, 8) }
        fun step(m: Long, parts: Long, unit: Long) = generateSequence(1L) { it + 1 }.first { round(it) && parts * it * unit >= m }
        fun value(l: String): BigDecimal { val q = l.split(" "); return BigDecimal(q[0]).movePointRight(if (q.size == 1) 0 else 3 * (1 + "KMBT".indexOf(q[1]))) }
        val r = Random(11)
        for (exp in listOf(0, 2, 3)) {
            val unit = listOf(1L, 10, 100, 1000)[exp]
            repeat(3000) {
                val m = r.nextLong(1, 1L shl r.nextInt(1, 18)) * if (r.nextBoolean()) unit else 1
                val s = Overview.scale(m, exp)!!
                assertEquals(step(m, 4, unit) * unit, s.ticks[1]); assertEquals(5, s.ticks.size)
                s.ticks.zip(s.labels).forEach { (t, l) -> assertEquals(0, value(l).compareTo(BigDecimal(t).movePointLeft(exp))) }
                val b = r.nextLong(0, m + 1)
                val h = step(m + b, 6, unit) * unit
                val t = Report.ticks(m, b, exp)
                assertEquals((-(b / h)..(m / h)).map { it * h }.reversed(), t.map { it.value }); assertTrue(t.size <= 7)
                t.forEach { assertEquals(0, value(it.label).compareTo(BigDecimal(Math.abs(it.value)).movePointLeft(exp))) }
            }
        }
    }

    @Test fun edges() {
        // 29 февраля: столбцы квартала и года, недели високосного февраля
        assertEquals(d("2028-02-29"), Report.split(Period.of(PeriodType.YEAR, d("2028-07-01")))[1].second)
        assertEquals(d("2028-02-28") to d("2028-02-29"), Report.split(Period.of(PeriodType.MONTH, d("2028-02-29"))).last())
        // неделя через Новый год остаётся одним отрезком
        assertTrue(d("2026-12-28") to d("2027-01-03") in Report.split(Period.custom(d("2026-12-01"), d("2027-01-31"))))
        assertEquals("<1%", Overview.percent(1, Long.MAX_VALUE)); assertEquals(">99%", Overview.percent(Long.MAX_VALUE - 1, Long.MAX_VALUE))
        val big = Txn(1, 1, 1, -Long.MAX_VALUE, d("2027-01-01"), 1)
        assertThrows(ArithmeticException::class.java) { Overview.sum(listOf(big, big.copy(id = 2))) }
        // сто тысяч предельных сумм — шкалы ещё помещаются в Long
        for (exp in listOf(0, 2, 3)) { assertTrue(Overview.scale(Money.MAX * 100_000, exp)!!.top > 0); assertTrue(Report.ticks(Money.MAX * 100_000, Money.MAX * 100_000, exp).isNotEmpty()) }
    }

    @Test fun showIsExact() {
        assertEquals("1.005", Money.show(1005, Currency.of("KWD"))); assertEquals("-0.001", Money.show(-1, Currency.of("KWD"))); assertEquals("1,000", Money.show(1000, Currency.of("JPY")))
        val r = Random(12)
        for (code in listOf("JPY", "EUR", "KWD")) repeat(3000) {
            val c = Currency.of(code); val x = r.nextLong(-Money.MAX, Money.MAX) shr r.nextInt(0, 43)
            assertEquals(0, BigDecimal(Money.show(x, c).replace(",", "")).compareTo(BigDecimal.valueOf(x, c.exp)))
        }
        assertEquals("-92,233,720,368,547,758.08", Money.show(Long.MIN_VALUE, Currency.of("EUR")))
    }
}
