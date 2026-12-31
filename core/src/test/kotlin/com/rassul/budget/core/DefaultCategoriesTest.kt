package com.rassul.budget.core

import com.rassul.budget.core.importer.Importer
import com.rassul.budget.core.model.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class DefaultCategoriesTest {
    private fun Book.cat(n: String, k: Kind = Kind.EXPENSE) = categories.values.filter { it.name == n && it.kind == k }.minByOrNull { if (it.parentId == null) 0 else 1 }!!
    private fun Book.parent(n: String) = cat(n).parentId?.let { categories.getValue(it).name }

    @Test fun installIsStableAndDistinct() {
        val b = DefaultCategories.install(Book())
        assertSame(b, DefaultCategories.refresh(b))
        assertEquals("Развлечения", b.parent("Путешествия"))
        val looks = b.categories.values.map { it.icon }
        assertEquals(looks.size, looks.toSet().size)
        assertEquals(b.categories.size, b.categories.values.map { it.sort }.toSet().size)
    }

    /** Данные сборки 0.1: старые значки, «Путешествия» на верхнем уровне, импортированное без значков. */
    @Test fun upgradesOldBookKeepingOperations() {
        var b = Book().addWallet("Тест", com.rassul.budget.core.money.Currency.of("EUR"), 0)
            .addCategory(Kind.EXPENSE, "Развлечения", null, "fun", 1).addCategory(Kind.EXPENSE, "Путешествия", null, "travel", 2)
            .addCategory(Kind.EXPENSE, "музыка").addCategory(Kind.EXPENSE, "Своя", null, "coffee", 5).addCategory(Kind.EXPENSE, "Покупки", null, "gem", 7)
            .addCategory(Kind.EXPENSE, "Одежда")
        b = b.addTxn(1, b.cat("музыка").id, 500, LocalDate.of(2027, 1, 2))
        val n = DefaultCategories.refresh(b)
        assertEquals(b.txns, n.txns); assertEquals(b.categories.keys, n.categories.keys)
        assertEquals("Развлечения", n.parent("Путешествия")); assertEquals("Развлечения", n.parent("музыка")); assertEquals("Покупки", n.parent("Одежда"))
        assertEquals("vinyl", n.cat("музыка").icon)
        assertEquals("gem" to 7, n.cat("Покупки").let { it.icon to it.color }); assertEquals("coffee" to 5, n.cat("Своя").let { it.icon to it.color })
        assertSame(n, DefaultCategories.refresh(n))
        // Пользователь вынес категорию наверх — повторно не переносим.
        val out = n.editCategory(n.cat("Одежда").copy(parentId = null))
        assertSame(out, DefaultCategories.refresh(out))
    }

    @Test fun keepsOwnSubcategoriesAndNameClash() {
        var b = Book().addCategory(Kind.EXPENSE, "Развлечения", null, "fun", 1).addCategory(Kind.EXPENSE, "Путешествия", null, "travel", 2)
        b = b.addCategory(Kind.EXPENSE, "Билеты", b.cat("Путешествия").id, "coffee", 3)
        val n = DefaultCategories.refresh(b)
        assertNull(n.cat("Путешествия").parentId); assertEquals("suitcase", n.cat("Путешествия").icon)
    }

    @Test fun importPlacesKnownCategories() {
        val csv = "Date;Type;Category;Amount;Currency;Wallet;Note\n2027-01-02;expense;Мед товары;-5;EUR;Т;\n2027-01-02;expense;Редкое;-1;EUR;Т;\n2027-01-03;income;Беру в долг;7;EUR;Т;\n"
        val base = DefaultCategories.install(Book())
        val plan = Importer.plan(base, Importer.parse(csv.toByteArray()))
        val b = Importer.apply(plan, "f", "t", emptyMap(), LocalDate.of(2027, 1, 5))
        assertEquals("Покупки", b.parent("Мед товары")); assertEquals("other", b.cat("Редкое").icon)
        assertEquals("handcoin", b.cat("Беру в долг", Kind.INCOME).icon)
        assertEquals(3, Importer.plan(b, Importer.parse(csv.toByteArray())).duplicates)
        assertEquals(base.categories.keys, Importer.revert(b, plan.run { b.imports.keys.first() }).categories.keys)
    }
}
