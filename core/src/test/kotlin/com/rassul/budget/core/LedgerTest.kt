package com.rassul.budget.core

import com.rassul.budget.core.ledger.Ledger
import com.rassul.budget.core.model.*
import com.rassul.budget.core.money.Currency
import com.rassul.budget.core.period.Period
import com.rassul.budget.core.period.PeriodType.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

/** Контрольные примеры docs/math.md, разделы 3–5, и правила правки данных. */
class LedgerTest {
    private fun d(s: String) = LocalDate.parse(s)
    private fun p(a: String, z: String, x: Period?) { assertEquals(d(a), x!!.from); assertEquals(d(z), x.to) }

    @Test fun periods() {
        p("2026-12-28", "2027-01-03", Period.of(WEEK, d("2026-12-31"))); p("2026-12-27", "2027-01-02", Period.of(WEEK, d("2026-12-31"), 7))
        p("2026-12-28", "2027-01-03", Period.of(WEEK, d("2027-01-03"))); p("2027-01-03", "2027-01-09", Period.of(WEEK, d("2027-01-03"), 7))
        p("2027-02-01", "2027-02-28", Period.of(MONTH, d("2027-02-10"))); p("2028-02-01", "2028-02-29", Period.of(MONTH, d("2028-02-29")))
        p("2026-10-01", "2026-12-31", Period.of(QUARTER, d("2026-12-31"))); p("2027-01-01", "2027-03-31", Period.of(QUARTER, d("2026-12-31")).shift(1))
        p("2028-01-01", "2028-12-31", Period.of(YEAR, d("2028-07-01")))
        val c = Period.custom(d("2027-03-10"), d("2027-03-19"))
        p("2027-02-28", "2027-03-09", c.shift(-1)); p("2027-03-20", "2027-03-29", c.shift(1))
        assertNull(Period.all(null, d("2027-01-01")).shift(1))
        p("2027-01-01", "2027-01-31", Period.of(MONTH, d("2027-03-31")).shift(-2))
    }

    private val T = d("2027-03-10")
    private fun sample(): Book {
        var b = Book().addWallet("Кошелёк", Currency.of("EUR"), 100000)
        b = b.addCategory(Kind.INCOME, "Доход").addCategory(Kind.EXPENSE, "Расход")
        val ops = listOf("2027-02-27" to -120000L, "2027-02-28" to 500000L, "2027-03-01" to -35050L, "2027-03-10" to -1L,
            "2027-03-10" to -120000L, "2027-03-10" to 200000L, "2027-03-15" to -10000L, "2027-04-02" to -70000L)
        for ((dt, x) in ops) b = b.addTxn(1, if (x > 0) 2 else 3, kotlin.math.abs(x), d(dt))
        return b
    }

    @Test fun history() {
        val b = sample()
        fun e(s: String) = Ledger.balance(b.wallets.values.toList(), b.txns.values, d(s), T)
        assertEquals(listOf(100000L, -20000L, 480000L, 444950L, 444950L, 524949L, 524949L),
            listOf("2027-02-26", "2027-02-27", "2027-02-28", "2027-03-01", "2027-03-09", "2027-03-10", "2027-03-15").map(::e))
        fun h(p: Period) = Ledger.history(b, 1, p, T).let { listOf(it.opening, it.inflow, it.outflow, it.closing) }
        assertEquals(listOf(100000L, 0, 0, 100000L), h(Period.of(MONTH, d("2027-01-05"))))
        assertEquals(listOf(100000L, 500000, 120000, 480000L), h(Period.of(MONTH, d("2027-02-05"))))
        assertEquals(listOf(480000L, 200000, 155051, 524949L), h(Period.of(MONTH, T)))
        assertEquals(listOf(100000L, 700000, 275051, 524949L), h(Period.custom(d("2027-02-27"), T)))
        assertEquals(listOf(524949L, 0, 0, 524949L), h(Period.of(MONTH, d("2027-04-05"))))
        val m = Ledger.history(b, null, Period.of(MONTH, T), T)
        assertEquals(listOf(d("2027-03-15"), T, d("2027-03-01")), m.days.map { it.date })
        assertEquals(listOf(null, 524949L, 444950L), m.days.map { it.endBalance })
        assertEquals(m.closing - m.opening, m.byCategory.sumOf { it.amount })
        assertEquals(200000L, m.days[1].txns.first().amount) // последняя введённая — сверху
    }

    @Test fun adjust() {
        var b = Book().addWallet("А", Currency.of("EUR"), 100000)
        b = b.adjustBalance(1, 85000, T)
        assertEquals(-15000L, b.txns.values.single().amount)
        assertSame(b, b.adjustBalance(1, 85000, T))
        val h = Ledger.history(b, 1, Period.of(MONTH, T), T)
        assertEquals(0L, h.expense); assertEquals(15000L, h.outflow); assertEquals(85000L, h.closing)
        b = b.adjustBalance(1, -2500, T)
        assertEquals(-2500L, Ledger.history(b, 1, Period.of(MONTH, T), T).closing)
        assertEquals(1, b.categories.size)
    }

    private fun fails(f: () -> Unit) { try { f() } catch (e: BookError) { return }; fail("Ожидалась ошибка") }

    @Test fun rules() {
        val b = sample()
        fails { b.editWallet(b.wallets.getValue(1).copy(currency = Currency.of("USD"))) }
        fails { b.addWallet("кошелёк ", Currency.of("EUR"), 0) }
        fails { b.addCategory(Kind.INCOME, "Под", 3) }
        val c = b.addCategory(Kind.EXPENSE, "Под", 3); val sub = b.nextId
        fails { c.addCategory(Kind.EXPENSE, "Ещё", sub) }
        val m = c.addTxn(1, sub, 500, T).addCategory(Kind.EXPENSE, "Другое"); val other = m.categories.keys.last()
        val merged = m.mergeCategory(3, other)
        assertEquals(m.txns.values.map { it.amount }, merged.txns.values.map { it.amount })
        assertTrue(merged.txns.values.filter { it.amount < 0 }.all { it.categoryId == other })
        assertEquals(setOf(2L, other), merged.categories.keys)
        assertTrue(m.deleteCategoryWithTxns(3).txns.values.all { it.amount > 0 })
        val ex = b.addTxn(1, 3, 700, T, excludeReport = true)
        assertEquals(Ledger.history(b, 1, Period.of(MONTH, T), T).expense, Ledger.history(ex, 1, Period.of(MONTH, T), T).expense)
        val diff = BookDiff.table(b.txns, ex.txns)
        assertEquals(1, diff.upsert.size); assertTrue(diff.delete.isEmpty())
        assertEquals(1, BookDiff.table(ex.txns, b.txns).delete.size)
        assertTrue(DefaultCategories.install(Book()).categories.size > 20)
    }
}
