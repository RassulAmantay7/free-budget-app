package com.rassul.budget.core

import com.rassul.budget.core.importer.Importer
import com.rassul.budget.core.ledger.Ledger
import com.rassul.budget.core.model.*
import com.rassul.budget.core.money.Calculator
import com.rassul.budget.core.money.Currency
import com.rassul.budget.core.money.Money
import com.rassul.budget.core.period.Period
import com.rassul.budget.core.period.PeriodType
import org.junit.Assert.*
import org.junit.Test
import java.math.BigDecimal
import java.math.BigInteger
import java.math.RoundingMode
import java.time.LocalDate
import java.util.Random

/** Сверка кода с docs/math.md (T8): риски, не закрытые другими тестами. Данные выдуманы. */
class AuditTest {
    private val T = LocalDate.parse("2027-03-10")
    private val eur = Currency.of("EUR")
    private fun row(sum: String, note: String = "кофе", cat: String = "Кафе", w: String = "Нал", date: String = "2027-01-05", cur: String = "EUR") =
        "$date;${if (sum.startsWith("-")) "expense" else "income"};$cat;$sum;$cur;$w;$note"
    private fun parse(vararg l: String) = Importer.parse(("Date;Type;Category;Amount;Currency;Wallet;Note\n" + l.joinToString("\n")).toByteArray())
    private fun Book.plan(vararg l: String, force: Set<Int> = emptySet()) = Importer.plan(this, parse(*l), force)
    private fun Book.imp(vararg l: String, force: Set<Int> = emptySet()) = Importer.apply(plan(*l, force = force), "f", "", emptyMap(), T)
    private fun counts(a: Int, d: Int, p: Importer.Plan) = assertEquals("добавлено/дублей", a to d, p.added to p.duplicates)
    private fun Book.sum(t: Txn, units: Long) = editTxn(t.id, t.walletId, t.categoryId, units, t.date, t.note, t.excludeReport)

    // --- Раздел 6 ---

    /** Очередность записей: неправленая, удалённая, правленая. Порядок id нарочно обратный. */
    @Test fun recordPriority() {
        val b = Book().imp(row("-12"), row("-12"), row("-12"))
        val (first, second, third) = b.txns.values.sortedBy { it.id }
        val x = b.sum(first, 1300).deleteTxns(setOf(second.id))
        // Одна строка берёт неправленую: правленая остаётся в предупреждении.
        assertEquals(listOf(first.id), x.plan(row("-12")).missing.map { it.id })
        // Две строки: неправленая и удалённая, правленая свободна для прохода 2.
        val p = x.plan(row("-12"), row("-13"), row("-12"))
        counts(0, 3, p); assertTrue(p.missing.isEmpty())
        // Без неправленой: удалённая раньше правленой.
        counts(0, 2, x.deleteTxns(setOf(third.id)).plan(row("-12"), row("-13")))
    }

    /** Проход 1 идёт раньше прохода 2 по всему файлу, а не построчно. */
    @Test fun firstPassForWholeFile() {
        var b = Book().imp(row("-12"), row("-13"))
        val t12 = b.txns.values.first { it.amount == -1200L }
        b = b.sum(t12, 1300)
        // Обе операции теперь 13, но исходные ключи 12 и 13 найдены: ничего не добавлено.
        counts(0, 2, b.plan(row("-13"), row("-12"))); counts(1, 2, b.plan(row("-13"), row("-13"), row("-13")))
    }

    @Test fun secondPassRecordsAndReimport() {
        val m = Book().addWallet("Нал", eur, 0).addCategory(Kind.EXPENSE, "Кафе").addTxn(1, 2, 1200, LocalDate.parse("2027-01-05"), "кофе")
        val b = m.imp(row("-12"))
        val k = b.keys.values.single(); assertFalse(k.added); assertEquals(m.txns.keys.single(), k.txnId)
        // Проход 1 новых записей не создаёт.
        assertEquals(1, b.imp(row("-12")).keys.size)
        // Ручная операция исправлена после признания дублем: исходный ключ всё ещё находит её.
        counts(0, 1, b.sum(b.txns.values.single(), 1500).plan(row("-12")))
        // Отмена не трогает ручную операцию.
        assertEquals(m.txns, Importer.revert(b, b.imports.keys.single()).txns)
    }

    @Test fun forceAddBothPasses() {
        val m = Book().addWallet("Нал", eur, 0).addCategory(Kind.EXPENSE, "Кафе").addTxn(1, 2, 1200, LocalDate.parse("2027-01-05"), "кофе")
        val b = m.imp(row("-12"), force = setOf(2))
        assertEquals(2, b.txns.size); assertTrue(b.keys.values.single().added); assertNotEquals(m.txns.keys.single(), b.keys.values.single().txnId)
        counts(0, 2, b.plan(row("-12"), row("-12"))) // запись + свободная ручная
        val f = b.plan(row("-12"), row("-12"), force = setOf(3)); counts(1, 1, f)
        assertEquals(3, Importer.apply(f, "f", "", emptyMap(), T).txns.size)
    }

    @Test fun keyFieldsDoNotMix() {
        val b = Book().imp(row("-12", "a|3:b", "К"), row("-12", "б", "К|1:а"))
        counts(1, 0, b.plan(row("-12", "b", "К|5:a"))); counts(1, 0, b.plan(row("-12", "A|3:b", "К")))
        counts(0, 1, b.plan(row("-12", "  a|3:b ", "К")))
        // й составное и готовое — один ключ (NFC).
        val n = Book().imp(row("-1", "чай")); counts(0, 1, n.plan(row("-1", "чаи\u0306")))
        // Доход и расход с одним названием — разные категории.
        assertEquals(2, Book().plan(row("-5", cat = "Прочее"), row("5", cat = "Прочее")).newCategories.size)
    }

    @Test fun missingScope() {
        val b = Book().imp(row("-1", "а", date = "2027-01-01"), row("-2", "б", date = "2027-01-15"), row("-3", "в", date = "2027-02-20"), row("-4", "г", w = "Карта"))
            .let { it.addTxn(it.wallets.keys.first(), it.categories.keys.first(), 900, LocalDate.parse("2027-01-10"), "ручная") }
        val p = b.plan(row("-1", "а", date = "2027-01-01"), row("-9", "новая", date = "2027-01-31"))
        assertEquals(listOf("б"), p.missing.map { it.note })
    }

    /** Объединение, удаление категории и перенос в другой кошелёк не возвращают строки при повторе. */
    @Test fun keysSurviveCategoryChanges() {
        val f = arrayOf(row("-12"), row("-7", "такси", "Такси"), row("-3", "x", "Еда"))
        val b = Book().imp(*f)
        fun cat(n: String) = b.categories.values.first { it.name == n }.id
        counts(0, 3, b.mergeCategory(cat("Кафе"), cat("Еда")).plan(*f))
        val d = b.deleteCategoryWithTxns(cat("Кафе")); assertEquals(2, d.txns.size); assertEquals(1, d.keys.values.count { it.txnId == null })
        counts(0, 3, d.plan(*f))
        val w = b.addWallet("Карта", eur, 0); val card = w.wallets.keys.last(); val t = w.txns.values.first()
        val moved = w.editTxn(t.id, card, t.categoryId, 1200, t.date, t.note, false)
        counts(0, 3, moved.plan(*f)); counts(0, 3, moved.deleteWallet(card).plan(*f))
    }

    @Test fun orderInsideDay() {
        val b = Book().imp(row("-1", "верх"), row("-2", "середина"), row("-3", "низ"))
        fun Book.day() = Ledger.history(this, null, Period.of(PeriodType.DAY, LocalDate.parse("2027-01-05")), T).days.single().txns.map { it.note }
        assertEquals(listOf("верх", "середина", "низ"), b.day())
        val mid = b.txns.values.first { it.note == "середина" }
        assertEquals(listOf("верх", "середина", "низ"), b.sum(mid, 999).day())
        val other = b.editTxn(mid.id, mid.walletId, mid.categoryId, 200, T, mid.note, false)
        val back = other.editTxn(mid.id, mid.walletId, mid.categoryId, 200, mid.date, mid.note, false)
        assertEquals(listOf("середина", "верх", "низ"), back.day())
        assertEquals(b.txns.size, b.imp(row("-4", "новая")).txns.values.map { it.seq }.toSet().size - 1)
    }

    // --- Раздел 8 ---

    /** Категория и кошелёк первого импорта нужны второму: исчезают только после отмены обоих. */
    @Test fun revertSweepsEarlierCancelled() {
        for (order in listOf(0, 1)) {
            var b = Book().imp(row("-12")); b = b.imp(row("-12"), row("-7", "ещё"))
            val ids = b.imports.keys.toList().let { if (order == 0) it else it.reversed() }
            val one = Importer.revert(b, ids[0])
            assertEquals(1, one.wallets.size); assertEquals(1, one.categories.size); assertEquals(1, one.txns.size)
            assertSame(one, Importer.revert(one, ids[0]))
            val two = Importer.revert(one, ids[1])
            assertTrue(two.wallets.isEmpty() && two.categories.isEmpty() && two.txns.isEmpty() && two.keys.isEmpty())
        }
    }

    @Test fun revertKeepsWhatIsUsed() {
        val b0 = Book().imp(row("-12"), row("-7", "такси", "Такси")); val i = b0.imports.keys.single()
        val cafe = b0.categories.values.first { it.name == "Кафе" }.id
        val w = b0.wallets.keys.single()
        // Своя подкатегория держит родителя, хотя операций в нём нет.
        val r = Importer.revert(b0.addCategory(Kind.EXPENSE, "Кофейни", cafe), i)
        assertEquals(setOf("Кафе", "Кофейни"), r.categories.values.map { it.name }.toSet()); assertTrue(r.wallets.isEmpty())
        // Дочерняя категория импорта удаляется вместе с опустевшим родителем.
        val taxi = b0.categories.values.first { it.name == "Такси" }
        assertTrue(Importer.revert(b0.editCategory(taxi.copy(parentId = cafe)), i).categories.isEmpty())
        // Ненулевой начальный остаток держит кошелёк.
        assertEquals(500L, Importer.revert(b0.editWallet(b0.wallets.getValue(w).copy(initial = 500)), i).wallets.getValue(w).initial)
        // Ручная операция держит кошелёк и категорию, правленая операция импорта удаляется.
        val m = b0.addTxn(w, cafe, 100, T).let { x -> x.sum(x.txns.values.first(), 5555) }
        Importer.revert(m, i).let { x -> assertEquals(listOf(-100L), x.txns.values.map { it.amount }); assertEquals(setOf(cafe), x.categories.keys); assertEquals(1, x.wallets.size) }
    }

    /** Поправки складываются в любом порядке, ручная правка S0 остаётся сдвигом. */
    @Test fun revertAdjusts() {
        var b = Book().addWallet("Нал", eur, 1000)
        fun step(sum: String, fact: Long) { b = Importer.apply(b.plan(row(sum, sum)), "f", "", mapOf(1L to fact), T) }
        step("-5", 7000); step("-6", 100); b = b.editWallet(b.wallets.getValue(1).let { it.copy(initial = it.initial + 33) })
        for (ids in listOf(b.imports.keys.toList(), b.imports.keys.reversed()))
            assertEquals(1033L, ids.fold(b) { x, i -> Importer.revert(x, i) }.wallets.getValue(1).initial)
    }

    // --- Разделы 1, 2 ---

    @Test fun roundMatchesHalfUp() {
        val r = Random(3)
        repeat(20000) {
            val n = BigInteger(40, r).let { if (r.nextBoolean()) it.negate() else it }; val d = BigInteger.valueOf(1L + r.nextInt(2000)); val e = r.nextInt(4)
            val want = BigDecimal(n).multiply(BigDecimal.TEN.pow(e)).divide(BigDecimal(d), 0, RoundingMode.HALF_UP).toBigInteger()
            assertEquals("$n/$d e=$e", want, Money.round(n, d, e))
        }
    }

    @Test fun moneyEdges() {
        val jpy = Currency.of("JPY"); val kwd = Currency.of("KWD")
        assertEquals("−92\u00A0233\u00A0720\u00A0368\u00A0547\u00A0758,08", Money.format(Long.MIN_VALUE, eur))
        assertEquals("0", Money.format(0, jpy)); assertEquals("−0,001", Money.format(-1, kwd)); assertEquals("999,99", Money.format(99999, eur))
        for (e in listOf(0, 2, 3)) for (x in listOf(0L, 1, -1, 999, -1000, Money.MAX, -Money.MAX)) assertEquals(x, Money.parsePlain(Money.plain(x, e), e))
        for (s in listOf("", "-", "+1", ".5", "1.", " 1", "1e3", "--1", "9".repeat(18), "9".repeat(40), "0.001")) assertNull(s, Money.parsePlain(s, 2))
        assertEquals(500L, Money.parsePlain("5.000", 2)); assertNull(Money.parsePlain("5.1", 0))
    }

    @Test fun calculatorErrorOrder() {
        fun ev(s: String, signed: Boolean = false, e: Int = 2) = Calculator.eval(s, e, signed).let { if (it is Calculator.Bad) it.error.name else (it as Calculator.Ok).units.toString() }
        val cases = listOf("5÷0+" to "INCOMPLETE", "5÷0+a" to "SYNTAX", "0÷0" to "DIV_ZERO", "5÷0,001" to "500000", "+5" to "SYNTAX", "5++3" to "SYNTAX",
            "−5" to "NEGATIVE", "−0,004" to "ZERO", "−0,005" to "NEGATIVE", "0,005" to "1", "99999999999999" to "TOO_BIG", "0,123456789" to "SYNTAX",
            "9999999999999×9999999999999÷9999999999999÷9999999999999" to "100", "5×0÷5" to "ZERO", "1\u00A0000\u202F000" to "100000000", "2×3−4÷2+1" to "500", "1+".repeat(50) to "INCOMPLETE",
            "1+".repeat(50) + "1" to "SYNTAX")
        for ((s, w) in cases) assertEquals(s, w, ev(s))
        assertEquals("-1", ev("−0,005", true)); assertEquals("0", ev("−0,004", true)); assertEquals("TOO_BIG", ev("−100000000000,01", true)); assertEquals("DIV_ZERO", ev("0÷0", true))
    }

    // --- Разделы 4, 5 ---

    /** Инвариант 6 на случайных операциях, в том числе для будущих периодов. */
    @Test fun historyInvariant() {
        val r = Random(11)
        repeat(300) {
            var b = Book().addWallet("А", eur, r.nextInt(1000) - 500L).addWallet("Б", eur, 77).addWallet("В", eur, 9999, excludeTotal = true)
                .addCategory(Kind.EXPENSE, "р").addCategory(Kind.INCOME, "д")
            repeat(r.nextInt(25)) { b = b.addTxn(1L + r.nextInt(3), 4L + r.nextInt(2), 1L + r.nextInt(500), T.plusDays(r.nextInt(120) - 60L), excludeReport = r.nextInt(4) == 0) }
            b = b.adjustBalance(1, r.nextInt(1000).toLong(), T)
            for (w in listOf(null, 1L, 3L)) {
                var p = Period.of(PeriodType.MONTH, T).shift(-3)!!; var prev: Long? = null
                val w0 = Ledger.scope(b, w).sumOf { it.initial }
                repeat(7) {
                    val h = Ledger.history(b, w, p, T)
                    assertEquals(prev ?: w0, h.opening); assertEquals(h.closing - h.opening, h.inflow - h.outflow)
                    assertEquals(Ledger.balance(Ledger.scope(b, w), b.txns.values, p.to, T), h.closing)
                    for (d in h.days) assertEquals(if (d.date > T) null else Ledger.balance(Ledger.scope(b, w), b.txns.values, d.date, T), d.endBalance)
                    assertEquals(h.closing - h.opening, h.byCategory.sumOf { it.amount })
                    prev = h.closing; p = p.shift(1)!!
                }
            }
        }
    }

    @Test fun adjustEdges() {
        val b = Book().addWallet("А", eur, 0).addCategory(Kind.EXPENSE, "р").addTxn(1, 2, 100, T.plusDays(1))
        val a = b.adjustBalance(1, 5000, T) // будущий расход не учитывается
        assertEquals(5000L, a.txns.values.last().amount); assertEquals(0L, Ledger.history(a, 1, Period.of(PeriodType.DAY, T), T).income)
        fun fails(f: () -> Unit) { try { f() } catch (e: BookError) { return }; fail("Ожидалась ошибка") }
        fails { b.adjustBalance(1, Money.MAX + 1, T) }; fails { b.adjustBalance(1, Long.MIN_VALUE, T) }
        fails { Book().addWallet("А", eur, -Money.MAX).adjustBalance(1, 1, T) } // |x| > 10^13
        val adj = a.txns.values.last(); fails { a.editTxn(adj.id, 1, 2, 5, T, "", false) }
        fails { b.addTxn(1, 2, 0, T) }; fails { b.addTxn(1, 2, 5, LocalDate.of(2101, 1, 1)) }; fails { b.addTxn(9, 2, 5, T) }
        fails { b.adjustBalance(1, 5, T).let { it.addTxn(1, it.categories.keys.last(), 5, T) } }
    }
}
