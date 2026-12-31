package com.rassul.budget.core

import com.rassul.budget.core.importer.Importer
import com.rassul.budget.core.ledger.Ledger
import com.rassul.budget.core.ledger.Overview
import com.rassul.budget.core.ledger.Report
import com.rassul.budget.core.model.*
import com.rassul.budget.core.money.Currency
import com.rassul.budget.core.money.Money
import com.rassul.budget.core.period.Period
import com.rassul.budget.core.period.PeriodType
import com.rassul.budget.core.schema.Schema
import org.junit.Assert.*
import org.junit.Test
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import kotlin.random.Random

/** Таблицы и инварианты docs/math.md, раздел 11. Курсы и суммы выдуманы. */
class FxTest {
    private fun c(s: String) = Currency.of(s)
    private fun d(s: String) = LocalDate.parse("2027-$s")
    private val T = d("03-10")
    private val march = Period.of(PeriodType.MONTH, T)
    private fun rates(vararg q: Pair<String, String>) = q.filter { it.first != "EUR" }.fold(Book().setMain(Fx.EUR)) { b, (k, v) -> b.setRate(c(k), v, T) }
    private fun Book.cat(name: String) = categories.values.first { it.name == name }.id
    private fun Book.bal(w: Long, day: LocalDate = T) = Ledger.balance(listOf(wallets.getValue(w)), txns.values, day, T)
    private fun fails(part: String, f: () -> Unit) { val e = assertThrows(BookError::class.java) { f() }; assertTrue(e.message, e.message!!.contains(part)) }
    /** Кошельки Е (1, EUR) и К (2, KZT), категории Еда (3) и Зарплата (4). */
    private fun two(vararg q: Pair<String, String> = arrayOf("KZT" to "500")) = rates(*q).addWallet("Е", Fx.EUR, 50000).addWallet("К", c("KZT"), 10000000)
        .addCategory(Kind.EXPENSE, "Еда").addCategory(Kind.INCOME, "Зарплата")

    @Test fun conversionTable() {
        fun conv(x: Long, a: String, qa: String, b: String, qb: String) = Fx.convert(rates(a to qa, b to qb), x, c(a), c(b))
        assertEquals(665543L, conv(1299, "USD", "1,08", "KZT", "553,338"))
        assertEquals(181L, conv(100000, "KZT", "553.338", "EUR", "1"))
        assertEquals(9259L, conv(10000, "USD", "1.08", "EUR", "1"))
        for (s in listOf(1L, -1L)) assertEquals(3 * s, conv(2 * s, "EUR", "1", "USD", "1.25"))
        for ((x, y) in listOf(249L to 0L, 250L to 1L, -250L to -1L)) assertEquals(y, conv(x, "KZT", "500", "EUR", "1"))
        assertEquals(514005L, conv(1500, "JPY", "160", "KZT", "548.272"))
        assertEquals(3333L, conv(1000, "USD", "1.05", "KWD", "0.35"))
        assertEquals(5533380000000000L, conv(Money.MAX, "EUR", "1", "KZT", "553.338"))
        assertEquals(7L, Fx.convert(Book(), 7, c("USD"), c("USD"))); assertNull(Fx.convert(rates(), 7, c("USD"), Fx.EUR))
        assertEquals("512.35", Fx.shown(rates("USD" to "1.08", "KZT" to "553.338"), c("USD"), c("KZT")))
        assertEquals("0.925926", Fx.shown(rates("USD" to "1.08"), c("USD"), Fx.EUR))
        fails("проверьте курс") { conv(Money.MAX, "EUR", "1", "KZT", "999999999") }
    }

    @Test fun parseAndSeed() {
        for ((s, v) in listOf("553,338" to "553.338", "1 000.50" to "1000.5", "5." to "5", "100" to "100", "999999999.12345678" to "999999999.12345678", "0.00000001" to "0.00000001"))
            assertEquals(v, Fx.parse(s)?.toPlainString())
        for (s in listOf("", "0", "0,000", "-1", "+1", "1e3", ".5", "1.2.3", "abc", "1234567890", "0.123456789")) assertNull(s, Fx.parse(s))
        fails("больше нуля") { rates("USD" to "0") }; fails("евро") { Book().setRate(Fx.EUR, "2", T) }
        val b = Fx.seed(Book().addWallet("Иены", c("JPY"), 0).addWallet("Т", c("KZT"), 0))
        assertEquals(setOf("EUR", "USD", "KZT", "CNY", "JPY"), b.rates.values.map { it.currency.code }.toSet())
        assertEquals(listOf("JPY"), b.rates.values.filter { it.main }.map { it.currency.code }); assertEquals("JPY", b.main.code)
        val q = b.rates.values.associate { it.currency.code to it.perEur }
        assertEquals("1", q["EUR"]); assertNull(q["JPY"])
        assertEquals(BigDecimal("483.98").divide(BigDecimal("456.76"), 8, RoundingMode.HALF_UP), BigDecimal(q["USD"]))
        assertEquals(BigDecimal("483.98").divide(BigDecimal("68.53"), 8, RoundingMode.HALF_UP), BigDecimal(q["CNY"]))
        // база версии 0.4: юаня не было, свои курсы и основная валюта остаются
        val old = b.setRate(c("USD"), "1.5", T).let { x -> x.copy(rates = x.rates.filterValues { it.currency.code != "CNY" }) }
        val up = Fx.seed(old); assertEquals(old.rates, up.rates.filterValues { it.currency.code != "CNY" }); assertEquals(b.rates.size, up.rates.size); assertEquals("JPY", up.main.code)
        assertSame(b, Fx.seed(b)); assertEquals(Fx.EUR, Fx.seed(Book()).main)
        assertEquals("KZT", Fx.seed(Book()).addWallet("Т", c("KZT"), 0).addWallet("Е", Fx.EUR, 0).main.code)
        assertEquals(Schema.VERSION, Schema.steps.size)
    }

    @Test fun example1() {
        val b = rates().addWallet("A", Fx.EUR, 0).addWallet("B", Fx.EUR, 0).putTransfer(1, 2, 100000, 100000, 1000, T)
        assertEquals(-101000L, b.bal(1)); assertEquals(100000L, b.bal(2))
        val h = Ledger.history(b.view(null), null, march, T)
        assertEquals(listOf(0L, 1000L, 1000L, 0L), listOf(h.inflow, h.outflow, h.expense, h.income))
    }

    @Test fun example2() {
        var b = two().addCategory(Kind.EXPENSE, "Транспорт").addTxn(2, 3, 1234567, d("03-02"))
        b = b.putTransfer(1, 2, 10000, 4900000, 150, d("03-05")).addTxn(1, 3, 2500, d("03-07")).addTxn(2, 3, 333333, d("03-08"))
            .addTxn(2, b.cat("Транспорт"), 12345, d("03-09")).addTxn(2, 4, 7500000, d("03-09")).addTxn(2, 3, 240, T)
        val v = b.view(null)
        assertTrue(b.total.missing.isEmpty()); assertEquals(20000L, v.wallets[2]!!.initial)
        var e = 10000000L
        val rows = b.txns.values.filter { it.walletId == 2L }.sortedWith(compareBy({ it.date }, { it.seq })).map { t ->
            e += t.amount
            listOf(t.date.dayOfMonth.toLong(), t.amount, e, Fx.convert(b, e, c("KZT"), Fx.EUR)!!, v.txns[t.id]!!.amount)
        }
        assertEquals(listOf(listOf(2L, -1234567L, 8765433L, 17531L, -2469L), listOf(5L, 4900000L, 13665433L, 27331L, 9800L),
            listOf(8L, -333333L, 13332100L, 26664L, -667L), listOf(9L, -12345L, 13319755L, 26640L, -24L),
            listOf(9L, 7500000L, 20819755L, 41640L, 15000L), listOf(10L, -240L, 20819515L, 41639L, -1L)), rows)
        assertEquals(-25L, Fx.convert(b, -12345, c("KZT"), Fx.EUR)); assertEquals(0L, Fx.convert(b, -240, c("KZT"), Fx.EUR))
        for ((w, want) in listOf(null to listOf(70000L, 15000L, 6011L, 78989L, 9189L, -200L), 1L to listOf(50000L, 0L, 12650L, 37350L, -12650L, 0L),
            2L to listOf(10000000L, 12400000L, 1580485L, 20819515L, 10819515L, 0L))) {
            val h = Ledger.history(b.view(w), w, march, T); val r = Report.build(b.view(w), w, march, T, 2)
            assertEquals(want, listOf(h.opening, h.inflow, h.outflow, h.closing, r.profit, r.outside))
        }
        assertEquals(mapOf("Еда" to -5637L, "Транспорт" to -24L, "Комиссия за перевод" to -150L, "Зарплата" to 15000L, "Перевод" to -200L),
            Ledger.history(v, null, march, T).byCategory.associate { b.categories[it.categoryId]!!.name to it.amount })
    }

    @Test fun smallExpensesDoNotVanish() {
        var b = rates("KZT" to "500").addWallet("Е", Fx.EUR, 0).addWallet("К", c("KZT"), 0).addCategory(Kind.EXPENSE, "Еда").addCategory(Kind.EXPENSE, "Чай")
        b = b.addTxn(2, 4, 200, T)
        assertTrue(Report.build(b.view(null), null, march, T, 2).expensePie.slices.isEmpty())
        assertTrue(Overview.top(b.view(null), null, PeriodType.MONTH, T).items.isEmpty())
        repeat(4) { b = b.addTxn(2, 3, 200, T) }
        assertEquals(listOf(0L, -1L, 0L, -1L, 0L), b.view(null).txns.values.sortedBy { it.seq }.map { it.amount })
        assertEquals(listOf("100%", "<1%"), Report.build(b.view(null), null, march, T, 2).expensePie.slices.map { it.percent })
    }

    @Test fun transferEditAndDelete() {
        val b0 = two(); val b = b0.putTransfer(1, 2, 10000, 4900000, 0, T, "а")
        val g = b.txns.values.first().transferId!!; val t = b.transfer(g)
        assertTrue(t.whole); assertNull(t.fee); assertEquals(2, b.txns.size)
        val f = b.putTransfer(1, 2, 20000, 4900000, 150, T, "б", g); val u = f.transfer(g) // комиссия добавлена
        assertEquals(listOf(t.out!!.id, t.into!!.id, t.out!!.seq, t.into!!.seq), listOf(u.out!!.id, u.into!!.id, u.out!!.seq, u.into!!.seq))
        assertEquals(listOf(-20000L, 4900000L, -150L), listOf(u.out!!.amount, u.into!!.amount, u.fee!!.amount)); assertEquals(29850L, f.bal(1))
        assertEquals(u.fee!!.id, f.putTransfer(1, 2, 20000, 4900000, 200, T, "", g).transfer(g).fee!!.id)
        val n = f.putTransfer(2, 1, 500, 1, 0, d("03-01"), "", g); val k = n.transfer(g) // комиссия убрана, стороны поменялись
        assertEquals(2, n.txns.size); assertNull(k.fee); assertEquals(listOf(2L, 1L), listOf(k.out!!.walletId, k.into!!.walletId))
        assertEquals(listOf(t.out!!.id, t.into!!.id), listOf(k.out!!.id, k.into!!.id)); assertEquals(b.setRate(c("KZT"), "400", T).txns, b.txns)
        for (id in f.txns.keys) { assertEquals(3, f.withPairs(setOf(id)).size); assertTrue(f.deleteTxns(setOf(id)).txns.isEmpty()) }
        val gone = f.deleteWallet(2)
        assertEquals(29850L, gone.bal(1)); assertFalse(gone.transfer(g).whole); assertNotNull(gone.transfer(g).fee)
        fails("удалён") { gone.addWallet("К2", c("KZT"), 0).let { it.putTransfer(1, it.nextId - 1, 1, 1, 0, T, "", g) } }
        assertEquals(1, f.deleteWallet(1).txns.size); assertEquals(f.bal(2), f.deleteWallet(1).bal(2)); assertTrue(gone.deleteTxns(setOf(u.out!!.id)).txns.isEmpty())
        fails("целиком") { f.editTxn(u.fee!!.id, 1, 3, 100, T, "", false) }
    }

    @Test fun transferLimits() {
        val b = two().addWallet("Е2", Fx.EUR, 0)
        fails("разных") { b.putTransfer(1, 1, 1, 1, 0, T) }; fails("больше нуля") { b.putTransfer(1, 2, 0, 1, 0, T) }; fails("больше нуля") { b.putTransfer(1, 2, 1, 0, 0, T) }
        fails("отрицательной") { b.putTransfer(1, 2, 1, 1, -1, T) }; fails("совпадать") { b.putTransfer(1, 5, 2, 1, 0, T) }; fails("Выберите") { b.putTransfer(1, 9, 1, 1, 0, T) }
        for ((x, y, z) in listOf(Triple(Money.MAX + 1, 1L, 0L), Triple(1L, Money.MAX + 1, 0L), Triple(1L, 1L, Money.MAX + 1))) fails("Слишком большая") { b.putTransfer(1, 2, x, y, z, T) }
        assertEquals(3, b.putTransfer(1, 2, Money.MAX, Money.MAX, Money.MAX, T).txns.size)
        val own = b.putTransfer(1, 2, 1, 1, 1, T); fails("Выберите другую категорию") { own.addTxn(1, own.cat("Перевод"), 1, T) }
    }

    @Test fun foreignEntryAndMove() {
        val b = two().addTxn(2, 3, 1000, T, entry = Fx.EUR); val t = b.txns.values.single()
        assertEquals(-500000L, t.amount); assertEquals(Original(1000, Fx.EUR, "500"), t.orig)
        val r = b.setRate(c("KZT"), "400", T); assertEquals(b.txns, r.txns)
        val same = r.editTxn(t.id, 2, 4, 1000, d("03-01"), "з", true, Fx.EUR).txns[t.id]!!
        assertEquals(500000L, same.amount); assertEquals(t.orig, same.orig)
        assertEquals(-440000L, r.editTxn(t.id, 2, 3, 1100, T, "", false, Fx.EUR).txns[t.id]!!.amount)
        val home = r.editTxn(t.id, 1, 3, 1000, T, "", false, Fx.EUR).txns[t.id]!!; assertEquals(-1000L, home.amount); assertNull(home.orig)
        val plain = two().addTxn(1, 3, 1000, T); val moved = plain.editTxn(5, 2, 3, 1000, T, "", false, Fx.EUR).txns[5]!!
        assertEquals(-500000L, moved.amount); assertEquals(1000L, moved.orig!!.amount)
        fails("равна нулю") { two().addTxn(1, 3, 249, T, entry = c("KZT")) }; fails("Укажите курс") { two().addTxn(1, 3, 100, T, entry = c("USD")) }
        fails("Слишком большая") { two().addTxn(2, 3, Money.MAX / 10, T, entry = Fx.EUR) }; fails("больше нуля") { two().addTxn(2, 3, 0, T, entry = Fx.EUR) }
    }

    @Test fun walletWithoutRateIsLeftOut() {
        val b = two().addWallet("Д", c("USD"), 777).putTransfer(1, 5, 100, 200, 0, T)
        assertEquals(listOf("Д"), b.total.missing.map { it.name }); assertEquals(listOf(1L, 2L), Ledger.scope(b.view(null), null).map { it.id })
        val h = Ledger.history(b.view(null), null, march, T); assertEquals(listOf(70000L, 0L, 100L), listOf(h.opening, h.inflow, h.outflow))
        assertEquals(977L, Ledger.history(b.view(5), 5, march, T).closing)
        val big = two().addWallet("Б", c("JPY"), Money.MAX).setRate(c("JPY"), "0.00001", T); assertEquals(listOf("Б"), big.total.missing.map { it.name })
    }

    @Test fun importWithTransfers() {
        fun parse(vararg l: String) = Importer.parse(("Date;Type;Category;Amount;Currency;Wallet;Note\n" + l.joinToString("\n")).toByteArray())
        val file = arrayOf("2027-03-01;expense;Кафе;-12.00;EUR;Нал;кофе", "2027-03-02;income;Зарплата;50;EUR;Нал;")
        val i = Importer.plan(two(), parse(*file)).let { Importer.apply(it, "f", "", emptyMap(), T) }
        val nal = i.wallets.values.first { it.name == "Нал" }.id
        val b = i.putTransfer(nal, 2, 1000, 500000, 10, T)
        val p = Importer.plan(b, parse(*file)); assertEquals(0, p.added); assertEquals(2, p.duplicates); assertTrue(p.missing.isEmpty())
        assertEquals(b.txns, Importer.apply(p, "f", "", emptyMap(), T).txns)
        // Категория из файла названа как служебная: импорт заводит свою.
        val s = Importer.plan(b, parse("2027-03-03;expense;Комиссия за перевод;-1;EUR;Нал;", "2027-03-03;expense;Перевод;-2;EUR;Нал;"))
        assertEquals(2, s.added); assertTrue(s.newCategories.all { it.systemKey == null }); assertEquals(2, s.newCategories.size)
        val back = Importer.revert(b, b.imports.keys.first())
        assertEquals(b.txns.filterValues { it.transferId != null }, back.txns); assertEquals(-1010L, back.bal(nal)); assertEquals(b.bal(2), back.bal(2))
        assertTrue(back.transfer(back.txns.values.first().transferId!!).whole)
    }

    @Test fun randomInvariants() {
        val r = Random(11); val codes = listOf("EUR", "KZT", "JPY", "KWD", "USD")
        repeat(1200) {
            var b = rates("KZT" to "${r.nextInt(1, 90000)}.${r.nextInt(10, 99)}", "JPY" to "${r.nextInt(1, 300)}", "KWD" to "0.${r.nextInt(1, 99999)}1") // у USD курса нет
            for (w in 1..4) b = b.addWallet("К$w", c(codes.random(r)), r.nextLong(-90000, 90000), excludeTotal = r.nextInt(6) == 0)
            b = b.setMain(c(codes[r.nextInt(4)])).addCategory(Kind.EXPENSE, "Р").addCategory(Kind.INCOME, "Д")
            repeat(r.nextInt(25)) {
                val day = T.plusDays(r.nextLong(-40, 4)); val x = r.nextLong(1, 1L shl r.nextInt(1, 24)); val w = r.nextLong(1, 5)
                b = if (r.nextInt(3) > 0) b.addTxn(w, r.nextLong(5, 7), x, day, excludeReport = r.nextInt(6) == 0) else {
                    val z = w % 4 + 1; b.putTransfer(w, z, x, if (b.wallets[w]!!.currency == b.wallets[z]!!.currency) x else r.nextLong(1, 99999), r.nextLong(0, 3), day) }
            }
            if (r.nextInt(3) == 0) b = b.adjustBalance(1, r.nextLong(-9999, 9999), T)
            val main = b.main; val v = b.view(null); val scope = Ledger.scope(v, null); val ids = scope.map { it.id }.toSet()
            assertEquals(b.wallets.values.filter { !it.excludeTotal && (it.currency.code != "USD") }.map { it.id }.toSet(), ids)
            fun q(k: Currency) = if (k == Fx.EUR) BigDecimal.ONE else BigDecimal(b.rates.values.first { it.currency == k }.perEur)
            fun conv(x: Long, a: Currency) = (BigDecimal(x) * q(main)).movePointRight(main.exp).divide(q(a).movePointRight(a.exp), 0, RoundingMode.HALF_UP).toLong()
            fun total(day: LocalDate) = ids.sumOf { conv(b.bal(it, day), b.wallets[it]!!.currency) }
            for (k in -41L..0L step 3) for (w in ids) assertEquals(conv(b.bal(w, T.plusDays(k)), b.wallets[w]!!.currency), v.bal(w, T.plusDays(k)))
            val own = v.txns.values.filter { it.walletId in ids }
            for (t in own) { val x = b.txns[t.id]!!.amount; assertTrue(x.compareTo(0) * t.amount >= 0); assertTrue(Math.abs(t.amount - conv(x, b.wallets[t.walletId]!!.currency)) <= 1) }
            val past = own.filter { it.date <= T }; val ts = past.filter { it.date >= march.from }
            fun kind(t: Txn) = b.categories[t.categoryId]!!.kind
            val (legs, rest) = ts.partition { kind(it) == Kind.TRANSFER }
            val moves = rest.map { it.amount } + legs.groupBy { it.transferId }.values.map { l -> l.sumOf { it.amount }.also { s ->
                val cur = l.map { b.wallets[it.walletId]!!.currency }.distinct()
                if (l.size == 2 && cur.size == 1) assertTrue(if (cur[0] == main) s == 0L else Math.abs(s) <= 1) } }
            val h = Ledger.history(v, null, march, T); val rep = Report.build(v, null, march, T, main.exp)
            assertEquals(listOf(total(march.from.minusDays(1)), total(T)), listOf(h.opening, h.closing))
            assertEquals(moves.filter { it > 0 }.sum() to -moves.filter { it < 0 }.sum(), h.inflow to h.outflow); assertEquals(h.closing - h.opening, h.inflow - h.outflow)
            // K + X + P: из переводов вне отчёта только те, у которых обе стороны в наборе (раздел 12).
            val p = legs.groupBy { it.transferId }.values.filter { it.size == 2 }.sumOf { l -> l.sumOf { it.amount } }
            assertEquals(rest.filter { it.excludeReport || kind(it) == Kind.ADJUST }.sumOf { it.amount } + p, rep.outside)
            assertEquals(h.closing - h.opening, rep.profit + rep.outside); assertEquals(rep.profit, rep.buckets.sumOf { it.profit })
            assertEquals(total(T), scope.sumOf { it.initial } + Overview.byMonth(past).sumOf { it.net }); assertEquals(past.sumOf { it.amount }, Overview.byCategory(past).sumOf { it.amount })
            b.txns.values.randomOrNull(r)?.let { t -> assertEquals(b.txns.filterValues { it.id != t.id && (t.transferId == null || it.transferId != t.transferId) }, b.deleteTxns(setOf(t.id)).txns) }
            for (w in 2L..4L) assertEquals(b.bal(w), b.deleteWallet(1).bal(w))
            assertEquals(b.txns, b.setRate(c("KZT"), "7", T).txns)
        }
    }
}
