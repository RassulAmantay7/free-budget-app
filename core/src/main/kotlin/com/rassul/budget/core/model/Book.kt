package com.rassul.budget.core.model

import com.rassul.budget.core.ledger.Ledger
import com.rassul.budget.core.money.Currency
import com.rassul.budget.core.money.Money
import com.rassul.budget.core.period.Period
import java.time.LocalDate

/**
 * Неизменяемый снимок всех данных. Каждое действие возвращает новый снимок, а :app записывает
 * разницу ([diff]) одной транзакцией. Поэтому правила живут только здесь и проверяются без телефона,
 * а «Отменить» — это запись прежнего снимка.
 */
data class Book(
    val wallets: Map<Long, Wallet> = emptyMap(),
    val categories: Map<Long, Category> = emptyMap(),
    val txns: Map<Long, Txn> = emptyMap(),
    val imports: Map<Long, ImportBatch> = emptyMap(),
    val adjusts: Map<Long, ImportAdjust> = emptyMap(),
    val keys: Map<Long, ImportKey> = emptyMap(),
    val aliases: Map<Long, ImportAlias> = emptyMap(),
    val nextId: Long = 1,
) {
    // --- Кошельки ---
    fun addWallet(name: String, currency: Currency, initial: Long, icon: String = "wallet", color: Int = 0, excludeTotal: Boolean = false): Book {
        checkAmount(initial)
        val w = Wallet(nextId, walletName(name, null), currency, initial, icon, color, excludeTotal, sort = wallets.size)
        return copy(wallets = wallets + (w.id to w), nextId = nextId + 1)
    }

    fun editWallet(w: Wallet): Book {
        val old = wallets[w.id] ?: throw BookError("Кошелёк не найден")
        checkAmount(w.initial)
        if (w.currency != old.currency && txns.values.any { it.walletId == w.id })
            throw BookError("Валюту нельзя сменить: в кошельке уже есть операции")
        return copy(wallets = wallets + (w.id to w.copy(name = walletName(w.name, w.id))))
    }

    fun deleteWallet(id: Long): Book = copy(
        wallets = wallets - id, txns = txns.filterValues { it.walletId != id },
        keys = keys.filterValues { it.walletId != id }, adjusts = adjusts.filterValues { it.walletId != id },
        aliases = aliases.filterValues { it.kind != null || it.targetId != id },
    )

    private fun walletName(name: String, self: Long?): String {
        val n = name.trim()
        if (n.isEmpty()) throw BookError("Введите название кошелька")
        if (wallets.values.any { it.id != self && foldName(it.name) == foldName(n) }) throw BookError("Кошелёк «$n» уже есть")
        return n
    }

    // --- Категории ---
    fun addCategory(kind: Kind, name: String, parentId: Long? = null, icon: String = "other", color: Int = 0, systemKey: String? = null): Book {
        val c = Category(nextId, kind, name.trim(), parentId, icon, color, categories.size, systemKey)
        checkCategory(c)
        return copy(categories = categories + (c.id to c), nextId = nextId + 1)
    }

    fun editCategory(c: Category): Book {
        val old = categories[c.id] ?: throw BookError("Категория не найдена")
        if (old.systemKey != null) throw BookError("Служебную категорию изменить нельзя")
        if (old.kind != c.kind) throw BookError("Вид категории изменить нельзя")
        val n = c.copy(name = c.name.trim(), systemKey = null)
        checkCategory(n)
        return copy(categories = categories + (n.id to n))
    }

    private fun checkCategory(c: Category) {
        if (c.name.isEmpty()) throw BookError("Введите название категории")
        if (categories.values.any { it.id != c.id && it.kind == c.kind && it.parentId == c.parentId && foldName(it.name) == foldName(c.name) })
            throw BookError("Категория «${c.name}» уже есть")
        val pid = c.parentId ?: return
        val p = categories[pid] ?: throw BookError("Родительская категория не найдена")
        if (pid == c.id || p.parentId != null || categories.values.any { it.parentId == c.id })
            throw BookError("Вложенность — не больше двух уровней")
        if (p.kind != c.kind) throw BookError("Подкатегория должна быть того же вида, что и родительская")
    }

    /** Операции категории [from] (и её подкатегорий) переходят в [to], сама [from] удаляется. */
    fun mergeCategory(from: Long, to: Long): Book {
        val a = removable(from)
        val b = categories[to] ?: throw BookError("Категория не найдена")
        if (a.kind != b.kind) throw BookError("Объединять можно только категории одного вида")
        val gone = subtree(from)
        if (to in gone) throw BookError("Выберите другую категорию")
        return copy(
            categories = categories - gone,
            txns = txns.mapValues { (_, t) -> if (t.categoryId in gone) t.copy(categoryId = to) else t },
            aliases = aliases.mapValues { (_, a) -> if (a.kind != null && a.targetId in gone) a.copy(targetId = to) else a },
        )
    }

    fun deleteCategoryWithTxns(id: Long): Book {
        removable(id)
        val gone = subtree(id)
        return deleteTxns(txns.values.filter { it.categoryId in gone }.map { it.id }.toSet()).copy(categories = categories - gone, aliases = aliases.filterValues { it.kind == null || it.targetId !in gone })
    }

    private fun removable(id: Long): Category {
        val c = categories[id] ?: throw BookError("Категория не найдена")
        if (c.systemKey != null) throw BookError("Служебную категорию удалить нельзя")
        return c
    }

    private fun subtree(id: Long) = categories.values.filter { it.id == id || it.parentId == id }.map { it.id }.toSet()

    // --- Операции ---
    /** [units] — положительная сумма; знак ставится по виду категории. */
    fun addTxn(walletId: Long, categoryId: Long, units: Long, date: LocalDate, note: String = "", excludeReport: Boolean = false): Book {
        val t = Txn(nextId, walletId, categoryId, signed(categoryId, units), date, nextSeq(), note.trim(), excludeReport)
        checkTxn(t)
        return copy(txns = txns + (t.id to t), nextId = nextId + 1)
    }

    fun editTxn(id: Long, walletId: Long, categoryId: Long, units: Long, date: LocalDate, note: String, excludeReport: Boolean): Book {
        val old = txns[id] ?: throw BookError("Операция не найдена")
        if (categories[old.categoryId]?.kind == Kind.ADJUST) throw BookError("Корректировку можно только удалить")
        val t = old.copy(walletId = walletId, categoryId = categoryId, amount = signed(categoryId, units), date = date,
            seq = if (date == old.date) old.seq else nextSeq(), note = note.trim(), excludeReport = excludeReport)
        checkTxn(t)
        return copy(txns = txns + (id to t))
    }

    private fun signed(categoryId: Long, units: Long): Long {
        if (units <= 0) throw BookError("Сумма должна быть больше нуля")
        return when (categories[categoryId]?.kind) {
            Kind.INCOME -> units
            Kind.EXPENSE -> -units
            else -> throw BookError("Выберите категорию")
        }
    }

    private fun checkTxn(t: Txn) {
        if (t.walletId !in wallets) throw BookError("Выберите кошелёк")
        checkAmount(t.amount)
        if (t.date !in Period.MIN_DATE..Period.MAX_DATE) throw BookError("Дата вне допустимых пределов")
    }

    /** Ключи импорта остаются, чтобы удалённая операция не вернулась при повторном импорте. */
    fun deleteTxns(ids: Set<Long>): Book = if (ids.isEmpty()) this else copy(
        txns = txns - ids,
        keys = keys.mapValues { (_, k) -> if (k.txnId != null && k.txnId in ids) k.copy(txnId = null) else k },
    )

    /** Корректировка до фактического остатка (docs/math.md, раздел 5). Остаток уже верен → тот же снимок. */
    fun adjustBalance(walletId: Long, actual: Long, today: LocalDate): Book {
        val w = wallets[walletId] ?: throw BookError("Кошелёк не найден")
        checkAmount(actual)
        val x = Math.subtractExact(actual, Ledger.balance(listOf(w), txns.values, today, today))
        if (x == 0L) return this
        checkAmount(x)
        val sys = categories.values.firstOrNull { it.systemKey == ADJUST_KEY }
        val b = if (sys != null) this else addCategory(Kind.ADJUST, "Корректировка", icon = "adjust", systemKey = ADJUST_KEY)
        val cat = sys?.id ?: nextId
        val t = Txn(b.nextId, walletId, cat, x, today, b.nextSeq())
        return b.copy(txns = b.txns + (t.id to t), nextId = b.nextId + 1)
    }

    fun nextSeq(): Long = (txns.values.maxOfOrNull { it.seq } ?: 0L) + 1

    private fun checkAmount(x: Long) { if (!Money.inRange(x)) throw BookError("Слишком большая сумма") }

    companion object { const val ADJUST_KEY = "adjust" }
}

/** Изменения одной таблицы между снимками. */
class TableDiff<T>(val upsert: List<T>, val delete: List<Long>) { val isEmpty get() = upsert.isEmpty() && delete.isEmpty() }

object BookDiff {
    fun <T> table(old: Map<Long, T>, new: Map<Long, T>): TableDiff<T> =
        if (old === new) TableDiff(emptyList(), emptyList())
        else TableDiff(new.filter { (id, v) -> old[id] != v }.values.toList(), old.keys.filter { it !in new })
}
