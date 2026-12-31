package com.rassul.budget.core

import com.rassul.budget.core.importer.Csv
import com.rassul.budget.core.importer.Importer
import com.rassul.budget.core.ledger.Ledger
import com.rassul.budget.core.model.*
import com.rassul.budget.core.money.Currency
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.util.Random

/** Примеры и инварианты docs/math.md, разделы 6–8. Данные выдуманы. */
class ImporterTest {
    private val T = LocalDate.parse("2027-03-10")
    private val head = "Date;Type;Category;Amount;Currency;Wallet;Note\r\n"
    private val coffee = "2027-01-05;expense;Кафе;-12.00;EUR;Нал;кофе"
    private val lunch = "2027-01-05;expense;Кафе;-9.50;EUR;Нал;обед"
    private val taxi = "2027-01-06;expense;Такси;-7;EUR;Нал;"
    private fun parse(vararg l: String) = Importer.parse(("\uFEFF" + head + l.joinToString("\r\n")).toByteArray())
    private fun Book.imp(vararg l: String): Pair<Book, Importer.Plan> = Importer.plan(this, parse(*l)).let { Importer.apply(it, "f", "", emptyMap(), T) to it }
    private fun counts(a: Int, d: Int, p: Importer.Plan) { assertEquals("добавлено", a, p.added); assertEquals("дублей", d, p.duplicates) }
    private fun Book.bal() = Ledger.balance(wallets.values.toList(), txns.values, T, T)
    private fun Book.coffeeTxn() = txns.values.first { it.note == "кофе" && it.amount == -1200L }
    private fun Book.to1300(t: Txn) = editTxn(t.id, t.walletId, t.categoryId, 1300, t.date, t.note, false)

    @Test fun sameAndWiderFiles() {
        var (b, p) = Book().imp(coffee, coffee); counts(2, 0, p)
        b.imp(coffee, coffee).let { counts(0, 2, it.second); b = it.first }
        b.imp(coffee, coffee, coffee).let { counts(1, 2, it.second); b = it.first }
        b.imp(coffee, coffee).let { counts(0, 2, it.second); b = it.first }
        assertEquals(3, b.txns.size)
        // Обе одинаковые операции из разных импортов удалены — не возвращаются.
        val gone = b.deleteTxns(b.txns.keys)
        counts(0, 3, gone.imp(coffee, coffee, coffee).second)
    }

    @Test fun example7() {
        val b0 = Book().addWallet("Нал", Currency.of("EUR"), 0).addCategory(Kind.EXPENSE, "Кафе").addTxn(1, 2, 1200, LocalDate.parse("2027-01-05"), "кофе")
        val lines = arrayOf(coffee, coffee) + Array(7) { "2027-02-0${it + 1};expense;Еда;-${it + 1}.10;EUR;Нал;" } + "2026-13-32;expense;Еда;-1;EUR;Нал;"
        val (b, p) = b0.imp(*lines); counts(8, 1, p); assertEquals(1, p.skipped.size); assertEquals(11, p.skipped[0].line)
        assertEquals(9, b.txns.size)
        val (_, q) = b.imp(*lines); counts(0, 9, q); assertEquals(1, q.skipped.size)
    }

    @Test fun editedAndDeleted() {
        val (b, _) = Book().imp(coffee, coffee, lunch)
        val ed = b.to1300(b.coffeeTxn())
        counts(0, 3, ed.imp(coffee, coffee, lunch).second)
        val (e2, p) = ed.imp(coffee.replace("12.00", "13.00"), coffee, lunch); counts(0, 3, p); assertEquals(3, e2.txns.size)
        assertTrue(p.missing.isEmpty())
        counts(0, 3, b.deleteTxns(setOf(b.coffeeTxn().id)).imp(coffee, coffee, lunch).second)
        val manual = Book().addWallet("Нал", Currency.of("EUR"), 0).addCategory(Kind.EXPENSE, "Кафе").addTxn(1, 2, 1200, LocalDate.parse("2027-01-05"), "кофе")
        val (m, mp) = manual.imp(coffee); counts(0, 1, mp)
        counts(0, 1, m.deleteTxns(m.txns.keys).imp(coffee).second)
        // Исправлено только в Money Lover: старая операция названа в предупреждении.
        val only = b.imp(coffee.replace("12.00", "13.00"), coffee, lunch).second
        counts(1, 2, only); assertEquals(1, only.missing.size)
    }

    @Test fun renamedAndMerged() {
        val (b, _) = Book().imp(coffee, lunch, taxi)
        val w = b.wallets.values.single(); val cafe = b.categories.values.first { it.name == "Кафе" }; val tx = b.categories.values.first { it.name == "Такси" }
        val r = b.editWallet(w.copy(name = "Наличные")).editCategory(cafe.copy(name = "Еда"))
        r.imp(coffee, lunch, taxi).let { (x, p) -> counts(0, 3, p); assertEquals(1, x.wallets.size); assertEquals(2, x.categories.size) }
        r.mergeCategory(tx.id, cafe.id).imp(coffee, lunch, taxi, taxi).let { (x, p) -> counts(1, 3, p); assertEquals(1, x.categories.size) }
        b.deleteCategoryWithTxns(tx.id).imp(coffee, lunch, taxi).let { (x, p) -> counts(0, 3, p); assertEquals(1, x.categories.size) }
    }

    @Test fun oneTxnCoversOneRow() {
        val c13 = coffee.replace("12.00", "13.00")
        val (a, _) = Book().imp(coffee)
        val (b, _) = a.to1300(a.coffeeTxn()).imp(c13)
        for (f in listOf(arrayOf(c13, coffee), arrayOf(coffee, c13))) {
            val (x, p) = b.imp(*f); counts(1, 1, p)
            assertEquals(listOf(-1300L, -1200L), x.txns.values.map { it.amount })
            counts(0, 2, x.imp(*f).second)
        }
    }

    @Test fun missingUsesFileDate() {
        val (b, _) = Book().imp(coffee, lunch); val t = b.coffeeTxn()
        val moved = b.editTxn(t.id, t.walletId, t.categoryId, 1200, LocalDate.parse("2027-02-20"), t.note, false)
        assertEquals(listOf(t.id), moved.imp(lunch).second.missing.map { it.id })
    }

    @Test fun oddCaseNames() {
        val a = "2027-01-05;expense;ΟΔΟΣ;-1;EUR;İ;"; val z = "2027-01-06;expense;οδοσ;-1;EUR;i;"
        val (b, p) = Book().imp(a, z); counts(2, 0, p); assertEquals(2, b.txns.size)
    }

    @Test fun forceAdd() {
        val (b, _) = Book().imp(coffee)
        val p = Importer.plan(b, parse(coffee), setOf(2)); counts(1, 0, p)
        assertEquals(2, Importer.apply(p, "f", "", emptyMap(), T).txns.size)
    }

    @Test fun reconcile() {
        val row = "2027-01-05;expense;Кафе;-9600.00;EUR;Нал;"
        val p = Importer.plan(Book(), parse(row)); val w = p.newWallets.single().id
        assertEquals(-960000L, Importer.check(p, T).single().calculated)
        val b = Importer.apply(p, "f", "", mapOf(w to 4040000L), T)
        assertEquals(5000000L, b.wallets.getValue(w).initial); assertEquals(4040000L, b.bal())
        // Кошелёк обнулился после отмены поправки и удалён вместе с категорией.
        val r = Importer.revert(b, b.imports.keys.single())
        assertTrue(r.txns.isEmpty() && r.wallets.isEmpty() && r.categories.isEmpty() && r.keys.isEmpty() && r.adjusts.isEmpty())
    }

    @Test fun revertThenAgain() {
        val (a, _) = Book().imp(coffee, lunch); val ia = a.imports.keys.single()
        val (b, _) = a.imp(coffee, lunch, taxi)
        val r = Importer.revert(b, ia)
        assertEquals(listOf(-700L), r.txns.values.map { it.amount })
        val (c, p) = r.imp(coffee, lunch, taxi); counts(2, 1, p); assertEquals(3, c.txns.size)
    }

    @Test fun badRows() {
        val p = parse(coffee, "2027-02-30;expense;А;-1;EUR;Нал;", "2027-01-01;expense;А;1;EUR;Нал;", "2027-01-01;income;А;0;EUR;Нал;",
            "2027-01-01;income;А;1.234;EUR;Нал;", "2027-01-01;income;А;1;EURO;Нал;", "2027-01-01;income;А;1;EUR;Нал", "2027-01-01;other;А;1;EUR;Нал;")
        assertEquals(1, p.rows.size); assertEquals((3..9).toList(), p.skipped.map { it.line })
        val mixed = Importer.plan(Book(), parse(coffee, "2027-01-01;income;А;1;USD;Нал;")); assertEquals(1, mixed.skipped.size)
        for (bad in listOf(byteArrayOf(), byteArrayOf(-1, -40, -1, 0), "a;b\n1;2".toByteArray()))
            try { Importer.parse(bad); fail() } catch (e: Csv.FormatError) {}
    }

    @Test fun csvQuotes() {
        val r = Csv.parse("a,\"b, \"\"q\"\"\nс\",d\r\n\r\n1,2,3", ',')
        assertEquals(listOf("a", "b, \"q\"\nс", "d"), r[0].fields); assertEquals(4, r[1].line)
        for (s in listOf("x", "a;b", "a\"b", "a\nb")) assertEquals(s, Csv.parse(Csv.field(s, ';') + ";z", ';')[0].fields[0])
    }

    /** Случайные импорты, правки, удаления и отмены. */
    @Test fun invariants() {
        val rnd = Random(7)
        repeat(3000) {
            fun file() = Array(rnd.nextInt(6)) { "2027-01-0${1 + rnd.nextInt(2)};expense;${"АБ"[rnd.nextInt(2)]};-${1 + rnd.nextInt(2)};EUR;Нал;" }
            var b = Book().addWallet("Нал", Currency.of("EUR"), 500).addCategory(Kind.EXPENSE, "А")
            repeat(rnd.nextInt(3)) { b = b.addTxn(1, 2, 100L * (1 + rnd.nextInt(2)), LocalDate.parse("2027-01-01")) }
            val manual = b.txns.keys
            fun mess() { repeat(rnd.nextInt(3)) { b.txns.values.toList().let { l -> if (l.isNotEmpty()) { val t = l[rnd.nextInt(l.size)]
                b = if (rnd.nextBoolean() && t.id !in manual) b.deleteTxns(setOf(t.id)) else b.editTxn(t.id, 1, t.categoryId, 100L * (1 + rnd.nextInt(3)), t.date, "", false) } } } }
            val before = b
            repeat(3) {
                val f = file(); val n = b.txns.size
                val plan = Importer.plan(b, parse(*f))
                val fact = if (rnd.nextBoolean()) mapOf(1L to rnd.nextInt(1000).toLong()) else emptyMap()
                val prev = b
                b = Importer.apply(plan, "f", "", fact, T)
                assertEquals(n + plan.added, b.txns.size); assertEquals(f.size, plan.added + plan.duplicates + plan.skipped.size)
                fact[1L]?.let { assertEquals(it, b.bal()) }
                val back = Importer.revert(b, plan.let { b.imports.keys.last() })
                assertEquals(prev.txns, back.txns); assertEquals(prev.keys, back.keys); assertEquals(prev.wallets, back.wallets); assertEquals(prev.categories, back.categories)
                mess()
                assertEquals(0, Importer.plan(b, parse(*f)).added)
            }
            for (i in b.imports.keys.shuffled(rnd)) b = Importer.revert(b, i)
            assertEquals(manual, b.txns.keys); assertEquals(before.wallets, b.wallets); assertTrue(b.keys.isEmpty())
        }
    }
}
