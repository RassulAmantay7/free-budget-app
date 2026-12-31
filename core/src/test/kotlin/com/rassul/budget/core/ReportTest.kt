package com.rassul.budget.core

import com.rassul.budget.core.ledger.Report
import com.rassul.budget.core.model.*
import com.rassul.budget.core.money.Currency
import com.rassul.budget.core.period.Period
import com.rassul.budget.core.period.PeriodType
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

/** Контрольные примеры docs/math.md, раздел 10. Данные выдуманные. */
class ReportTest {
    private fun d(s: String) = LocalDate.parse(s)
    private fun month(s: String) = Period.of(PeriodType.MONTH, d(s))

    @Test fun may() {
        val today = d("2027-05-19")
        var b = Book().addWallet("Тест", Currency.of("EUR"), 50000).addCategory(Kind.EXPENSE, "Р").addCategory(Kind.INCOME, "Д")
        fun add(s: String, x: Long, ex: Boolean = false) { b = b.addTxn(1, if (x < 0) 2 else 3, Math.abs(x), d("2027-$s"), excludeReport = ex) }
        add("04-28", -8000); add("05-01", 130000); add("05-03", -60000); add("05-09", -25000); add("05-12", -15000); add("05-12", 20000)
        add("05-14", -7000, true); add("05-19", -5000); add("05-25", -9000)
        b = b.addCategory(Kind.ADJUST, "Корректировка", systemKey = Book.ADJUST_KEY)
        val t = Txn(b.nextId, 1, b.nextId - 1, -3000, d("2027-05-18"), b.nextSeq())
        b = b.copy(txns = b.txns + (t.id to t), nextId = b.nextId + 1)
        val r = Report.build(b, null, month("2027-05-19"), today, 2)
        assertEquals(listOf(42000L, 77000L, 150000L, 105000L, 45000L, -10000L), listOf(r.opening, r.closing, r.income, r.expense, r.profit, r.outside))
        assertEquals(listOf("1-2 130000/0", "3-9 0/85000", "10-16 20000/15000", "17-23 0/5000"),
            r.buckets.map { "${it.from.dayOfMonth}-${it.to.dayOfMonth} ${it.income}/${it.expense}" })
        assertEquals(listOf("1.2 K", "800", "400", "0", "400", "800"), r.ticks.map { it.label })
        assertEquals(-80000L, r.ticks.last().value)
        assertEquals(0, Report.build(b, null, month("2027-07-01"), today, 2).buckets.size)
    }

    @Test fun pie() {
        fun of(vararg x: Long): Report.Pie {
            var b = Book().addWallet("Тест", Currency.of("EUR"), 0)
            for ((i, v) in x.withIndex()) { val id = b.nextId; b = b.addCategory(Kind.EXPENSE, "К$i").addTxn(1, id, v, d("2027-05-01")) }
            return Report.pie(b, b.txns.values.toList())
        }
        val p = of(5300, 40000, 21000, 13500, 9400, 7200, 3600)
        assertEquals("40000 40%, 21000 21%, 13500 14%, 9400 9%, 7200 7%, 8900 9%", p.slices.joinToString { "${it.amount} ${it.percent}" })
        assertNull(p.slices.last().categoryId)
        assertEquals("41% 22% 14% 10% 7% 5%", of(40000, 21000, 13500, 9400, 7200, 5300).slices.joinToString(" ") { it.percent })
        assertEquals(0, of().slices.size)
    }

    @Test fun split() {
        fun s(p: Period, dow: Int = 1) = Report.split(p, dow).joinToString { "%02d–%02d".format(it.first.dayOfMonth, it.second.dayOfMonth) }
        assertEquals("01–06, 07–13, 14–20, 21–27, 28–31", s(month("2026-12-31")))
        assertEquals("01–05, 06–12, 13–19, 20–26, 27–31", s(month("2026-12-31"), 7))
        fun n(z: String) = Report.split(Period.custom(d("2027-01-10"), d(z))).size
        assertEquals(listOf(14, 3, 14, 4, 24, 3), listOf("2027-01-23", "2027-01-24", "2027-04-11", "2027-04-12", "2028-12-31", "2029-01-01").map(::n))
        assertEquals(listOf(1, 7, 3, 12), listOf(PeriodType.DAY, PeriodType.WEEK, PeriodType.QUARTER, PeriodType.YEAR).map { Report.split(Period.of(it, d("2027-05-19"))).size })
    }

    @Test fun ticks() {
        fun l(a: Long, b: Long) = Report.ticks(a, b, 2).joinToString("/") { it.label }
        assertEquals("1.25 K/1 K/750/500/250/0", l(130000, 0)); assertEquals("0/150/300/450/600/750", l(0, 85000)); assertEquals("4/2/0", l(500, 101)); assertEquals("", l(0, 0))
    }
}
