package com.rassul.budget.core

import com.rassul.budget.core.ledger.Ledger
import com.rassul.budget.core.ledger.Overview
import com.rassul.budget.core.model.*
import com.rassul.budget.core.money.Currency
import com.rassul.budget.core.money.Money
import com.rassul.budget.core.period.Period
import com.rassul.budget.core.period.PeriodType
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

/** Контрольные примеры docs/math.md, раздел 9. Данные выдуманные. */
class OverviewTest {
    private val eur = Currency.of("EUR")
    private val names = listOf("Еда", "Жильё", "Транспорт", "Связь")
    private fun d(s: String) = LocalDate.parse("2027-$s")
    private fun base(initial: Long = 0): Book {
        var b = Book().addWallet("Тест", eur, initial)
        for (n in names) b = b.addCategory(Kind.EXPENSE, n)
        return b.addCategory(Kind.INCOME, "Зарплата").addCategory(Kind.EXPENSE, "Кафе", 2)
    }
    private fun Book.cat(n: String) = categories.values.first { it.name == n }.id
    private fun Book.add(date: String, units: Long, cat: String = "Еда", excl: Boolean = false) = addTxn(1, cat(cat), units, d(date), excludeReport = excl)

    @Test fun trend() {
        var b = base()
        for ((s, u) in listOf("02-01" to 30000L, "02-28" to 6000L, "03-01" to 30000L, "03-31" to 9000L, "04-01" to 30000L, "04-30" to 5000L, "05-01" to 31000L, "05-10" to 2050L)) b = b.add(s, u)
        b = b.add("05-03", 777, excl = true).add("05-15", 50000).adjustBalance(1, 5, d("05-10"))
        val t = Overview.trend(b, null, d("05-10"), 2)
        assertEquals(3, t.months); assertEquals(10, t.expense.current.size)
        assertEquals(31000L, t.expense.current[0]); assertEquals(33050L, t.expense.current[9])
        val a = t.expense.average!!
        assertEquals(31, a.size)
        assertEquals(listOf(30000L, 30000L, 32000L, 32000L, 33667L, 36667L), listOf(1, 10, 28, 29, 30, 31).map { a[it - 1] })
        assertNull(t.income.scale)
    }

    @Test fun trendForNewUser() {
        val t = Overview.trend(base().add("03-20", 10001).add("04-05", 20000), null, d("05-10"), 2)
        assertEquals(2, t.months)
        assertEquals(listOf(0L, 10000L, 15001L, 15001L), listOf(4, 5, 20, 31).map { t.expense.average!![it - 1] })
        val gap = Overview.trend(base().add("02-05", 9000).add("04-05", 1000), null, d("05-10"), 2)
        assertEquals(3, gap.months); assertEquals(3333L, gap.expense.average!!.last())
        assertNull(Overview.trend(base().add("05-02", 1), null, d("05-10"), 2).expense.average)
        assertNull(Overview.trend(base(), null, d("05-10"), 2).expense.scale)
    }

    @Test fun top() {
        val b = base().add("05-01", 32500, "Жильё").add("05-02", 24000).add("05-09", 8500, "Кафе").add("05-03", 20500, "Транспорт").add("05-04", 14500, "Связь").add("05-20", 9, "Связь")
        val t = Overview.top(b, null, PeriodType.MONTH, d("05-10"))
        assertEquals(100000L, t.total)
        assertEquals(listOf("Еда 32500 33%", "Жильё 32500 33%", "Транспорт 20500 21%"), t.items.map { "${b.categories.getValue(it.categoryId).name} ${it.amount} ${it.percent}" })
        // Неделя 03–09 мая 2027
        assertEquals(43500L, Overview.top(b, null, PeriodType.WEEK, d("05-09")).total)
        assertTrue(Overview.top(base(), null, PeriodType.MONTH, d("05-10")).items.isEmpty())
    }

    @Test fun percent() {
        for ((s, e, p) in listOf(Triple(1L, 3L, "33%"), Triple(1L, 8L, "13%"), Triple(145L, 1000L, "15%"), Triple(5L, 1000L, "1%"), Triple(4L, 1000L, "<1%"),
            Triple(994L, 1000L, "99%"), Triple(995L, 1000L, ">99%"), Triple(1000L, 1000L, "100%"), Triple(0L, 0L, "")))
            assertEquals("$s/$e", p, Overview.percent(s, e))
    }

    @Test fun groups() {
        val b = base(10000).add("03-02", 200000, "Зарплата").add("03-05", 3000).add("03-05", 70000, "Жильё").add("04-20", 70000, "Жильё").add("04-03", 4500)
        val adj = b.categories.size
        val today = d("04-10")
        val c = b.addCategory(Kind.ADJUST, "Корректировка", systemKey = "adjust")
        assertEquals(adj + 1, c.categories.size)
        val t = Txn(c.nextId, 1, c.cat("Корректировка"), -500, d("04-01"), c.nextSeq())
        val x = c.copy(txns = c.txns + (t.id to t), nextId = c.nextId + 1)
        val past = x.txns.values.filter { it.date <= today }
        assertEquals(listOf("2027-04 -5000", "2027-03 127000"), Overview.byMonth(past).map { "${it.month} ${it.net}" })
        assertEquals(132000L, Ledger.balance(Ledger.scope(x, null), x.txns.values, today, today))
        val want = listOf("Еда -7500", "Корректировка -500", "Жильё -70000", "Зарплата 200000")
        assertEquals(want, Overview.byCategory(past).map { "${x.categories.getValue(it.categoryId).name} ${it.amount}" })
        val h = Ledger.history(x, null, Period.all(d("03-02"), today), today)
        assertEquals(want, h.byCategory.map { "${x.categories.getValue(it.categoryId).name} ${it.amount}" })
    }

    @Test fun scale() {
        fun l(m: Long, e: Int = 2) = Overview.scale(m, e)!!.labels.joinToString("/")
        assertEquals("0/400/800/1.2 K/1.6 K", l(147100)); assertEquals("0/400/800/1.2 K/1.6 K", l(160000))
        assertEquals("0/500/1 K/1.5 K/2 K", l(160001)); assertEquals("0/250/500/750/1 K", l(100000))
        assertEquals("0/300/600/900/1.2 K", l(100001)); assertEquals("0/15/30/45/60", l(4001))
        assertEquals("0/1/2/3/4", l(1)); assertEquals("0/1.5 K/3 K/4.5 K/6 K", l(5234, 0))
        for (m in listOf(1L, 999L, 12345L, 9_999_999_999L, Money.MAX * 900)) assertTrue(Overview.scale(m, 2)!!.top >= m)
    }

    @Test fun showLikeMoneyLover() {
        assertEquals("€\u00A0512.07", Money.show(51207, eur, true)); assertEquals("1,234.56", Money.show(123456, eur))
        assertEquals("-365", Money.show(-36500, eur)); assertEquals("30.3", Money.show(3030, eur)); assertEquals("0.05", Money.show(5, eur))
        assertEquals("0", Money.show(0, eur)); assertEquals("-€\u00A05", Money.show(-500, eur, true)); assertEquals("1,234,567", Money.show(1234567, Currency.of("JPY")))
    }
}
