package com.rassul.budget.core

import com.rassul.budget.core.importer.Importer
import com.rassul.budget.core.ledger.*
import com.rassul.budget.core.model.*
import com.rassul.budget.core.money.Currency
import com.rassul.budget.core.money.Money
import com.rassul.budget.core.period.Period
import com.rassul.budget.core.period.PeriodType
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import kotlin.random.Random

/** Таблицы и правила docs/math.md, разделы 12–15. Все данные выдуманы. */
class PlansTest {
    private val EUR = Fx.EUR; private val KZT = Currency.of("KZT"); private val USD = Currency.of("USD")
    private fun d(s: String) = LocalDate.parse(s)
    private val T = d("2027-04-10")
    private val april = Period.of(PeriodType.MONTH, T)
    private fun fails(part: String, f: () -> Unit) { val e = assertThrows(BookError::class.java) { f() }; assertTrue(e.message, e.message!!.contains(part)) }
    private fun Book.cat(key: String) = categories.values.first { it.systemKey == key || it.name == key }.id
    private fun Book.bal(w: Long) = Ledger.balance(listOf(wallets.getValue(w)), txns.values, T, T)
    private fun Book.report(w: Long?) = Report.build(view(w), w, april, T, 2)
    private fun Book.pie(p: Report.Pie) = p.slices.map { Triple(categories[it.categoryId]!!.name, it.amount, it.percent) }
    /** Кошельки 1 (EUR) и 2 (KZT, q = 500), категории 3 Еда, 4 Кафе (в Еде), 5 Транспорт, 6 Зарплата. */
    private fun base() = Book().setMain(EUR).setRate(KZT, "500", T).addWallet("Е", EUR, 0).addWallet("К", KZT, 0).addCategory(Kind.EXPENSE, "Еда")
        .addCategory(Kind.EXPENSE, "Кафе", 3).addCategory(Kind.EXPENSE, "Транспорт").addCategory(Kind.INCOME, "Зарплата")

    // --- 12. Вид операции в отчёте ---
    @Test fun kindsExample() {
        var b = Book().setMain(EUR).addWallet("A", EUR, 100000).addWallet("B", EUR, 0).addWallet("C", EUR, 50000, excludeTotal = true).addWallet("D", EUR, 0).addCategory(Kind.EXPENSE, "Еда")
        b = b.addTxn(1, 5, 20000, T).putTransfer(1, 2, 30000, 30000, 0, T).putTransfer(1, 3, 40000, 40000, 500, T).putTransfer(3, 2, 15000, 15000, 0, T)
            .putTransfer(1, 4, 5000, 5000, 0, T).deleteWallet(4).addTxn(1, 5, 2000, T, excludeReport = true)
        b = b.adjustBalance(1, b.bal(1) - 1000, T)
        fun check(x: Book, w: Long?, vararg want: Long) = x.report(w).let { assertEquals(want.toList(), listOf(it.opening, it.income, it.expense, it.profit, it.outside, it.closing)) }
        check(b, null, 100000, 15000, 65500, -50500, -3000, 46500)
        check(b, 1, 100000, 0, 95500, -95500, -3000, 1500)
        check(b, 2, 0, 45000, 0, 45000, 0, 45000)
        check(b.editWallet(b.wallets[3]!!.copy(excludeTotal = false)), null, 150000, 0, 25500, -25500, -3000, 121500)
        val r = b.report(null)
        assertEquals(listOf(Triple("Перевод", 45000L, "69%"), Triple("Еда", 20000L, "31%"), Triple("Комиссия за перевод", 500L, "1%")), b.pie(r.expensePie))
        assertEquals(listOf(Triple("Перевод", 15000L, "100%")), b.pie(r.incomePie))
        assertEquals(65500L, Overview.top(b, null, PeriodType.MONTH, T).total)
        Overview.trend(b, null, T, 2).let { assertEquals(15000L to 65500L, it.income.current.last() to it.expense.current.last()) }
        // Приведённая сумма 0, но вид берётся из исходной книги.
        val z = base().putTransfer(1, 2, 1, 200, 0, T).deleteWallet(1).setMain(EUR); val v = z.view(null); val t = v.txns.values.single()
        assertEquals(0L, t.amount); assertEquals(Kind.INCOME, Ledger.kinds(v, null)(t)); assertEquals(listOf(t), Report.operations(v, null, april, Kind.INCOME, T))
    }

    @Test fun kindsIdentityRandom() {
        val r = Random(12); val cur = listOf(EUR, KZT, USD) // у USD курса нет
        repeat(1500) {
            var b = Book().setMain(EUR).setRate(KZT, "${r.nextInt(1, 900)}.${r.nextInt(10, 99)}", T)
            for (w in 1..5) b = b.addWallet("К$w", cur[minOf(r.nextInt(8) / 3, 2)], r.nextLong(-9000, 9000), excludeTotal = r.nextInt(4) == 0)
            b = b.setMain(if (r.nextInt(4) == 0) KZT else EUR).addCategory(Kind.EXPENSE, "Р").addCategory(Kind.INCOME, "Д")
            repeat(r.nextInt(20)) {
                val day = T.plusDays(r.nextLong(-20, 3)); val x = r.nextLong(1, 5000); val w = r.nextLong(1, 6); val z = (w + r.nextLong(0, 4)) % 5 + 1
                b = if (r.nextBoolean()) b.addTxn(w, r.nextLong(6, 8), x, day, excludeReport = r.nextInt(5) == 0)
                    else b.putTransfer(w, z, x, if (b.wallets[w]!!.currency == b.wallets[z]!!.currency) x else r.nextLong(1, 5000), r.nextLong(0, 3), day)
            }
            b = b.adjustBalance(3, r.nextLong(-999, 999), T)
            if (r.nextInt(3) == 0) b = b.editWallet(b.wallets[2]!!.copy(archived = true))
            if (r.nextInt(3) == 0) b = b.deleteWallet(1)
            for (w in listOf(null) + b.wallets.keys) {
                val v = b.view(w); val ids = if (w != null) setOf(w) else b.wallets.values.filter { !it.archived && !it.excludeTotal && it.currency != USD }.map { it.id }.toSet()
                val ts = v.txns.values.filter { it.walletId in ids && it.date in april.from..T }
                fun kind(t: Txn) = b.categories[t.categoryId]!!.kind
                val inner = ts.filter { t -> kind(t) == Kind.TRANSFER && b.txns.values.any { it.id != t.id && it.transferId == t.transferId && kind(it) == Kind.TRANSFER && it.walletId in ids } }
                val out = ts.filter { it in inner || it.excludeReport || kind(it) == Kind.ADJUST }
                val (inc, exp) = (ts - out.toSet()).partition { b.txns[it.id]!!.amount > 0 }
                val rep = Report.build(v, w, april, T, 2)
                assertEquals(listOf(inc.sumOf { it.amount }, -exp.sumOf { it.amount }, out.sumOf { it.amount }), listOf(rep.income, rep.expense, rep.outside))
                assertEquals(rep.closing - rep.opening, rep.profit + rep.outside); if (w != null) assertTrue(inner.isEmpty())
                assertEquals(rep.income to rep.expense, rep.buckets.sumOf { it.income } to rep.buckets.sumOf { it.expense })
                assertEquals(rep.income to rep.expense, rep.incomePie.total to rep.expensePie.total)
                assertEquals(exp.map { it.id }.toSet(), Report.operations(v, w, april, Kind.EXPENSE, T).map { it.id }.toSet())
                assertEquals(rep.expense, Overview.top(v, w, PeriodType.MONTH, T).total)
                Overview.trend(v, w, T, 2).let { assertEquals(rep.income to rep.expense, it.income.current.last() to it.expense.current.last()) }
            }
        }
    }

    // --- 13. Бюджет ---
    @Test fun budgetTable() {
        fun row(l: Long, s: Long, n: Int, day: Int, pct: String, lv: Budgets.Level, vararg want: Long) = Budgets.State(l, s, 1, n, day).let {
            assertEquals(pct, it.percent); assertEquals(lv, it.level); assertEquals(want.toList(), listOf(it.left, it.over, it.perDay, it.forecast, it.advice)) }
        row(10000000, 4000000, 30, 10, "40%", Budgets.Level.OK, 6000000, 0, 400000, 12000000, 285714)
        row(5000000, 3749999, 30, 10, "74%", Budgets.Level.OK, 1250001, 0, 375000, 11249997, 59523)
        row(5000000, 3750000, 30, 10, "75%", Budgets.Level.NEAR, 1250000, 0, 375000, 11250000, 59523)
        row(5000000, 5200000, 30, 10, "104%", Budgets.Level.OVER, 0, 200000, 520000, 15600000, 0)
        row(100000, 33333, 31, 7, "33%", Budgets.Level.OK, 66667, 0, 4762, 147618, 2666)
        row(100000, 33333, 31, 31, "33%", Budgets.Level.OK, 66667, 0, 1075, 33333, 66667)
        row(100, 100, 30, 10, "100%", Budgets.Level.OVER, 0, 0, 10, 300, 0)
        row(Money.MAX, Money.MAX, 366, 1, "100%", Budgets.Level.OVER, 0, 0, Money.MAX, Money.MAX * 366, 0)
        assertEquals("<1%", Budgets.State(1000, 9, 1, 30, 10).percent)
        Budgets.State(1000, 0, 0, 30, 10).let { assertEquals("0%", it.percent); assertEquals(Budgets.Level.EMPTY, it.level) }
    }

    private fun Book.budget(cat: Long?, amount: Long, w: Long? = 1, c: Currency = EUR, p: PeriodType = PeriodType.MONTH) = putBudget(Budget(0, cat, w, p, amount, c))

    @Test fun budgetSpentAndSummary() {
        val b = base().budget(4, 30000).budget(5, 20000).budget(3, 50000).addTxn(1, 3, 35000, T).addTxn(1, 4, 25000, d("2027-04-01")).addTxn(1, 5, 5000, T)
            .addTxn(1, 3, 1, d("2027-04-11")).addTxn(1, 3, 2, d("2027-03-31")).addTxn(1, 3, 4, T, excludeReport = true).addTxn(2, 3, 500, T).addTxn(1, 6, 9, T)
        val g = Budgets.group(b, 1, PeriodType.MONTH, T)
        assertEquals(listOf(3L to 60000L, 4L to 25000L, 5L to 5000L), g.cards.map { it.budget.categoryId to it.state!!.spent })
        g.total!!.let { assertEquals(listOf(70000L, 65000L, 5000L, 0L), listOf(it.limit, it.spent, it.left, it.over)); assertEquals(listOf(30, 10, 21), listOf(it.days, it.passed, it.remaining)) }
        assertEquals(1, g.exceeded); assertEquals(listOf(PeriodType.MONTH), Budgets.periods(b, 1)); assertTrue(Budgets.periods(b, null).isEmpty())
        // «Все расходы» один в сводке; комиссия и выдача долга входят, «Перевод» и корректировка — нет.
        val a = b.budget(null, 100000).putTransfer(1, 2, 700, 350000, 30, T).putDebt(null, false, "Анна", 1, 200, EUR, T, T).let { it.adjustBalance(1, 0, T) }
        val h = Budgets.group(a, 1, PeriodType.MONTH, T)
        assertNull(h.cards[0].budget.categoryId); assertEquals(100000L to 65230L, h.total!!.limit to h.total!!.spent)
        // «Итого»: приведённый снимок, лимит в другой валюте, неделя от воскресенья.
        val t = b.budget(null, 5000000, null, KZT).budget(5, 249, null, KZT).budget(3, 7, null, USD).budget(4, 100, null, p = PeriodType.WEEK)
        val m = Budgets.group(t, null, PeriodType.MONTH, T)
        assertEquals(listOf(10000L, null, null), m.cards.map { it.state?.limit }); assertEquals(65001L, m.total!!.spent)
        assertTrue(m.cards.single { it.budget.categoryId == 3L }.problem!!.contains("Укажите курс")); assertTrue(m.cards.single { it.budget.categoryId == 5L }.problem!!.contains("равна нулю"))
        assertEquals(d("2027-04-04"), Budgets.group(t, null, PeriodType.WEEK, T, 7).period.from)
        assertTrue(Budgets.group(b.budget(5, Money.MAX, null, KZT).setRate(KZT, "0.00001", T), null, PeriodType.MONTH, T).cards.single().problem!!.contains("Слишком большая"))
        assertNull(Budgets.group(base(), 1, PeriodType.YEAR, T).total)
    }

    @Test fun budgetRules() {
        val b = base().budget(3, 100)
        fails("уже есть") { b.budget(3, 5) }; fails("больше нуля") { b.budget(5, 0) }; fails("Слишком большая") { b.budget(5, Money.MAX + 1) }
        fails("категорию расходов") { b.budget(6, 5) }; fails("период") { b.budget(5, 5, p = PeriodType.DAY) }; fails("кошелёк") { b.budget(5, 5, 99) }
        assertEquals(3, b.budget(3, 5, null).budget(3, 5, p = PeriodType.WEEK).budgets.size)
        val id = b.budgets.keys.single(); assertEquals(7L, b.putBudget(b.budgets[id]!!.copy(amount = 7)).budgets.values.single().amount)
        assertTrue(b.deleteBudget(id).budgets.isEmpty()); assertTrue(b.deleteWallet(1).budgets.isEmpty())
    }

    // --- 14. Повтор ---
    private fun rule(start: String, unit: RepeatUnit = RepeatUnit.MONTH, every: Int = 1, cat: Long? = 3, w: Long = 1, c: Currency = EUR, x: Long = 100, end: String? = null) =
        Rule(0, w, cat, x, c, every, unit, d(start), end?.let(::d))
    private fun Book.only() = rules.values.single()
    private fun Book.dates() = txns.values.map { it.date.toString() }.sorted()

    @Test fun ruleDates() {
        fun row(r: Rule, vararg want: Pair<Int, String>) { for ((k, s) in want) assertEquals(d(s), Repeats.date(r, k)) }
        row(rule("2027-01-31"), 0 to "2027-01-31", 1 to "2027-02-28", 2 to "2027-03-31", 3 to "2027-04-30", 4 to "2027-05-31", 13 to "2028-02-29")
        row(rule("2028-02-29", RepeatUnit.YEAR), 1 to "2029-02-28", 2 to "2030-02-28", 3 to "2031-02-28", 4 to "2032-02-29")
        row(rule("2026-11-30", every = 3), 1 to "2027-02-28", 2 to "2027-05-30", 3 to "2027-08-30"); row(rule("2027-01-01", RepeatUnit.WEEK, 2), 2 to "2027-01-29")
        assertNull(Repeats.next(rule("2100-12-31").copy(done = 1))); assertNotNull(Repeats.next(rule("2027-01-31", end = "2027-02-28").copy(done = 1)))
        fun daily(t: String) = base().putRule(rule("2027-01-01", RepeatUnit.DAY), d("2027-01-01")).let { it to Repeats.run(it, d(t)) }
        daily("2028-02-04").second.let { assertEquals(400, it.created); assertTrue(it.issues.isEmpty()) }
        val (b, r) = daily("2028-02-05"); assertEquals(0 to 401, r.created to r.issues.single().ask); assertSame(b, r.book)
        assertEquals(401, Repeats.run(b, d("2028-02-05"), b.rules.keys).created)
    }

    @Test fun ruleRunAndEdit() {
        val b1 = Repeats.run(base().putRule(rule("2027-01-31"), d("2027-01-31")), d("2027-01-31")).book; assertEquals(1, b1.only().done)
        val e = b1.putRule(b1.only().copy(amount = 250, done = 77), d("2027-02-10")); assertEquals(1, e.only().done); assertEquals(d("2027-02-28"), Repeats.next(e.only()))
        val run = Repeats.run(e, d("2027-04-30")); assertEquals(3, run.created); assertEquals(0, Repeats.run(run.book, d("2027-04-30")).created)
        assertEquals(listOf("2027-01-31", "2027-02-28", "2027-03-31", "2027-04-30"), run.book.dates()); assertEquals(listOf(-100L, -250L, -250L, -250L), run.book.txns.values.map { it.amount })
        assertTrue(run.book.txns.values.all { it.ruleId == e.only().id }); assertEquals(0, Repeats.run(run.book.deleteTxns(run.book.txns.keys), d("2027-04-30")).created)
        // Расписание: новая дата не раньше сегодня и позже последней созданной.
        val x = run.book; val r = x.only()
        fails("уже прошла") { x.putRule(r.copy(start = d("2027-05-01")), d("2027-05-02")) }; fails("уже создана") { x.putRule(r.copy(start = d("2027-04-30")), d("2027-04-30")) }
        x.putRule(r.copy(start = d("2027-05-05"), unit = RepeatUnit.WEEK), d("2027-04-30")).let { assertEquals(0, it.only().done); assertEquals(x.txns, it.txns); assertEquals(1, Repeats.run(it, d("2027-05-05")).created) }
        // Продление: прошедшие даты не создаются, сегодняшняя создаётся.
        val s = Repeats.run(base().putRule(rule("2027-01-31", end = "2027-02-28"), d("2027-01-31")), d("2027-05-31")).book; assertEquals(2, s.txns.size); assertNull(Repeats.next(s.only()))
        val p = s.putRule(s.only().copy(end = null), d("2027-05-31")); assertEquals(4, p.only().done); assertEquals(d("2027-05-31"), Repeats.next(p.only())); assertEquals(1, Repeats.run(p, d("2027-05-31")).created)
        assertTrue(x.deleteRule(r.id).rules.isEmpty()); assertEquals(x.txns, x.deleteRule(r.id).txns)
    }

    @Test fun ruleErrorsAndTransfers() {
        // Правило без курса стоит, второе работает; после ввода курса создаётся всё пропущенное.
        val b = base().addWallet("Д", USD, 0).putRule(rule("2027-04-01", RepeatUnit.WEEK, w = 7), T).putRule(rule("2027-04-01", RepeatUnit.WEEK), T)
        val r = Repeats.run(b, T); assertEquals(2, r.created); assertTrue(r.issues.single().message.contains("Укажите курс")); assertEquals(listOf(0, 2), r.book.rules.values.map { it.done })
        val f = Repeats.run(r.book.setRate(USD, "1.25", T), T); assertEquals(2, f.created); assertTrue(f.issues.isEmpty()); assertEquals(-250L, f.book.bal(7))
        fails("регулярная") { b.editWallet(b.wallets[7]!!.copy(currency = EUR)) }
        // Перевод: сумма по курсу дня или введённая, комиссия.
        val t = base().putRule(rule("2027-04-10", cat = null).copy(toWalletId = 2, fee = 5), T)
        val a = Repeats.run(t.setRate(KZT, "400", T), T).book; assertEquals(-105L to 40000L, a.bal(1) to a.bal(2)); assertEquals(3, a.txns.values.count { it.ruleId == t.only().id })
        assertEquals(777L, Repeats.run(t.putRule(t.only().copy(into = 777), T), T).book.bal(2))
        val z = base().putRule(rule("2027-04-10", cat = null, w = 2, c = KZT).copy(toWalletId = 1), T); assertTrue(Repeats.run(z, T).issues.single().message.contains("равна нулю"))
        assertTrue(t.deleteWallet(2).rules.isEmpty()); assertTrue(t.deleteWallet(1).rules.isEmpty()); assertNull(t.addWallet("Е2", EUR, 0).let { x -> x.putRule(x.only().copy(toWalletId = x.nextId - 1, into = 9), T) }.only().into)
        val l = base().putDebt(null, false, "Анна", 1, 5, EUR, T, T)
        fails("другую категорию") { l.putRule(rule("2027-04-10", cat = l.cat(Book.LEND_KEY)), T) }; fails("999") { l.putRule(rule("2027-04-10", every = 1000), T) }
        fails("999") { l.putRule(rule("2027-04-10", every = 0), T) }; fails("раньше начала") { l.putRule(rule("2027-04-10", end = "2027-04-09"), T) }
        fails("больше нуля") { l.putRule(rule("2027-04-10", x = 0), T) }; fails("разных") { l.putRule(rule("2027-04-10").copy(toWalletId = 1), T) }; fails("пределов") { l.putRule(rule("2101-01-01"), T) }
    }

    @Test fun mergeAndDeleteCategory() {
        // Бюджет подкатегории создан раньше бюджета самой Еды: переходит бюджет Еды.
        val b = base().budget(4, 11).budget(3, 22).budget(3, 33, p = PeriodType.WEEK).budget(5, 44, p = PeriodType.WEEK).budget(null, 55).putRule(rule("2027-04-10", cat = 4), T).addTxn(1, 4, 9, T)
        val m = b.mergeCategory(3, 5)
        assertEquals(setOf(Triple(5L, PeriodType.MONTH, 22L), Triple(5L, PeriodType.WEEK, 44L), Triple(null, PeriodType.MONTH, 55L)), m.budgets.values.map { Triple(it.categoryId, it.period, it.amount) }.toSet())
        assertEquals(5L, m.only().categoryId); assertEquals(5L, m.txns.values.single().categoryId); assertTrue(m.budgets.all { it.key == it.value.id })
        val x = b.deleteCategoryWithTxns(3); assertTrue(x.rules.isEmpty()); assertTrue(x.txns.isEmpty()); assertEquals(listOf(44L, 55L), x.budgets.values.map { it.amount })
    }

    // --- 15. Долги ---
    private fun Book.lend(x: Long, who: String = "Анна", c: Currency = EUR, w: Long = 1, day: LocalDate = T) = putDebt(null, false, who, w, x, c, day, T)
    private fun Book.back(x: Long, who: String = "Анна", c: Currency = EUR, w: Long = 1, day: LocalDate = T) = putDebt(null, true, who, w, x, c, day, T)
    private fun Book.debts() = Debts.list(this, T).map { Triple(it.name, it.currency, it.left) }

    @Test fun debtTable() {
        val b = base().lend(5000000).back(2000000); assertEquals(3000000L, b.debts().single().third)
        fails("осталось") { b.back(3500000) }; assertEquals(0L, b.back(3000000).debts().single().third)
        val f = b.back(2000000, day = T.plusDays(1)); assertEquals(3000000L, f.debts().single().third); fails("осталось") { f.back(1000001) }; f.back(1000000)
        // Будущая выдача: вернуть можно не раньше её даты.
        val u = base().lend(100, day = T.plusDays(5)); fails("ничего не должен") { u.back(100) }; u.back(100, day = T.plusDays(5))
        val n = base().lend(10000, " анна ").lend(5000).lend(700000, c = KZT, w = 2)
        assertEquals(setOf(Triple("Анна", EUR, 15000L), Triple("Анна", KZT, 700000L)), n.debts().toSet()); fails("ничего не должен") { n.back(1, c = USD) }
        val o = base().lend(10000).back(6000); val id = o.txns.values.first { it.amount < 0 }.id
        assertEquals(-2000L, o.putDebt(id, false, "Анна", 1, 4000, EUR, T, T).debts().single().third)
        val k = base().setMain(KZT).setRate(USD, "1", T).setRate(KZT, "450", T).lend(10000, c = USD, w = 2).setRate(KZT, "500", T).back(10000, c = USD, w = 2)
        assertEquals(0L, k.debts().single().third); k.report(2).let { assertEquals(listOf(4500000L, 5000000L, 500000L), listOf(it.expense, it.income, it.profit)) }
    }

    @Test fun debtRules() {
        val b = base().lend(1000).back(400); val ret = b.txns.values.first { it.amount > 0 }
        assertEquals(0L, b.putDebt(ret.id, true, "АННА", 1, 1000, EUR, T, T).debts().single().third); fails("осталось") { b.putDebt(ret.id, true, "Анна", 1, 1001, EUR, T, T) }
        // Возврат в кошелёк другой валюты и из архивного: долг в валюте ввода.
        val z = b.back(600, w = 2).let { it.editWallet(it.wallets[1]!!.copy(archived = true)) }; assertEquals(0L, z.debts().single().third); assertEquals(300000L, z.bal(2))
        assertEquals(listOf(Triple("Анна", EUR, -600L)), z.deleteWallet(1).debts())
        fails("Введите имя") { b.lend(1, "  ") }; fails("Вид долга") { b.putDebt(ret.id, false, "Анна", 1, 1, EUR, T, T) }; fails("больше нуля") { b.lend(0) }; fails("больше нуля") { b.back(0) }
        fails("на своём экране") { b.editTxn(ret.id, 1, 6, 1, T, "", false) }; fails("другую категорию") { b.addTxn(1, b.cat(Book.LEND_KEY), 1, T) }
        fails("служебную") { b.mergeCategory(3, b.cat(Book.LEND_KEY)) }; fails("служебную") { b.addCategory(Kind.EXPENSE, "Друзья", b.cat(Book.LEND_KEY)) }
    }

    // --- Картинки и отмена импорта ---
    @Test fun photos() {
        val a = base().setWalletPhoto(1, "AAAA"); assertEquals("AAAA", a.photoOf(a.wallets[1]!!)!!.data)
        val b = a.setWalletPhoto(1, "BBBB").setWalletPhoto(2, "CCCC"); assertEquals(listOf("BBBB", "CCCC"), b.photos.values.map { it.data })
        assertEquals(listOf("CCCC"), b.editWallet(b.wallets[1]!!.copy(icon = "wallet")).photos.values.map { it.data }); assertEquals(1, b.deleteWallet(2).photos.size)
        fails("слишком большая") { a.setWalletPhoto(1, "A".repeat(400_001)) }; fails("не найден") { a.setWalletPhoto(99, "A") }
    }

    @Test fun revertKeepsPlanned() {
        val file = "Date;Type;Category;Amount;Currency;Wallet;Note\n2027-04-01;expense;Сад;-1;EUR;Нал;\n2027-04-01;expense;Дом;-2;EUR;Нал;\n2027-04-01;expense;Лес;-3;EUR;Банк;"
        val i = Importer.apply(Importer.plan(base(), Importer.parse(file.toByteArray())), "f", "", emptyMap(), T)
        val nal = i.wallets.values.first { it.name == "Нал" }.id; val bank = i.wallets.values.first { it.name == "Банк" }.id
        val r = Importer.revert(i.budget(i.cat("Сад"), 5).putRule(rule("2027-04-10", cat = i.cat("Дом"), w = nal), T).setWalletPhoto(bank, "AAAA"), i.imports.keys.single())
        assertTrue(r.txns.isEmpty()); assertEquals(setOf("Сад", "Дом"), r.categories.values.map { it.name }.toSet() - base().categories.values.map { it.name }.toSet())
        assertTrue(nal in r.wallets); assertFalse(bank in r.wallets); assertTrue("картинка удалённого кошелька", r.photos.isEmpty()); assertEquals(1, Repeats.run(r, T).created)
    }
}
