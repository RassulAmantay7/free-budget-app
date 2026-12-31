package com.rassul.budget.core.ledger

import com.rassul.budget.core.model.Book
import com.rassul.budget.core.model.Category
import com.rassul.budget.core.model.Kind
import com.rassul.budget.core.model.Txn
import com.rassul.budget.core.model.Wallet
import com.rassul.budget.core.period.Period
import java.time.LocalDate

/** Остатки и история. Правила и обозначения: docs/math.md, раздел 4. */
object Ledger {
    /** [endBalance] = null для дней после сегодняшнего. */
    class Day(val date: LocalDate, val txns: List<Txn>, val net: Long, val endBalance: Long?)
    class CategorySum(val categoryId: Long, val amount: Long, val count: Int)

    /** Приток/отток — все движения; доход/расход — только отчётные. Отток и расход положительны. */
    class History(
        val period: Period, val opening: Long, val inflow: Long, val outflow: Long, val closing: Long,
        val income: Long, val expense: Long, val days: List<Day>, val byCategory: List<CategorySum>,
    )

    /** Набор кошельков: один выбранный либо все, кроме архивных и исключённых из итога. */
    fun scope(book: Book, walletId: Long?): List<Wallet> =
        if (walletId != null) listOfNotNull(book.wallets[walletId])
        else book.wallets.values.filter { !it.archived && !it.excludeTotal }

    /** E(d) = S0 + Σ x (дата ≤ min(d, сегодня)). */
    fun balance(scope: List<Wallet>, txns: Collection<Txn>, d: LocalDate, today: LocalDate): Long {
        oneCurrency(scope)
        val ids = scope.mapTo(HashSet()) { it.id }
        val lim = minOf(d, today)
        var s = 0L
        for (w in scope) s = Math.addExact(s, w.initial)
        for (t in txns) if (t.walletId in ids && t.date <= lim) s = Math.addExact(s, t.amount)
        return s
    }

    /**
     * Вид операции в отчёте набора (docs/math.md, 12). Перевод с кошелька вне набора — доход, на него — расход,
     * внутри набора — TRANSFER. Знак берётся из исходной книги: приведённая сумма бывает нулевой.
     */
    fun kinds(book: Book, walletId: Long?): (Txn) -> Kind? {
        val ids = scope(book, walletId).mapTo(HashSet()) { it.id }
        val seen = HashSet<Long>(); val inside = HashSet<Long>()
        for (t in book.txns.values) if (t.transferId != null && t.walletId in ids && book.categories[t.categoryId]?.kind == Kind.TRANSFER)
            if (!seen.add(t.transferId)) inside += t.transferId
        val raw = (book.source ?: book).txns
        return { t ->
            val k = book.categories[t.categoryId]?.kind
            if (k != Kind.TRANSFER || t.transferId in inside) k else if ((raw[t.id] ?: t).amount > 0) Kind.INCOME else Kind.EXPENSE
        }
    }

    fun history(book: Book, walletId: Long?, p: Period, today: LocalDate): History {
        val scope = scope(book, walletId)
        val ids = scope.mapTo(HashSet()) { it.id }
        val opening = balance(scope, book.txns.values, p.from.minusDays(1), today)
        val list = book.txns.values.filter { it.walletId in ids && it.date >= p.from && it.date <= p.to }
        var inflow = 0L; var outflow = 0L; var income = 0L; var expense = 0L
        fun move(x: Long) { if (x > 0) inflow = Math.addExact(inflow, x) else outflow = Math.subtractExact(outflow, x) }
        // Перевод внутри набора — одно движение: остаётся только курсовая разница (docs/math.md, 11.3).
        val inside = HashMap<Long, Long>()
        val kind = kinds(book, walletId)
        for (t in list) {
            if (t.date > today) continue
            if (t.transferId != null && book.categories[t.categoryId]?.kind == Kind.TRANSFER) inside.merge(t.transferId, t.amount, Math::addExact)
            else move(t.amount)
            if (t.excludeReport) continue
            when (kind(t)) {
                Kind.INCOME -> income = Math.addExact(income, t.amount)
                Kind.EXPENSE -> expense = Math.subtractExact(expense, t.amount)
                else -> {}
            }
        }
        inside.values.forEach(::move)
        var run = opening
        val days = list.groupBy { it.date }.toSortedMap().map { (date, ts) ->
            val net = ts.fold(0L) { a, t -> Math.addExact(a, t.amount) }
            if (date <= today) run = Math.addExact(run, net)
            Day(date, ts.sortedByDescending { it.seq }, net, if (date <= today) run else null)
        }.reversed()
        val cats = Overview.byCategory(list.filter { it.date <= today }).map { CategorySum(it.categoryId, it.amount, it.txns.size) }
        return History(p, opening, inflow, outflow, Math.subtractExact(Math.addExact(opening, inflow), outflow), income, expense, days, cats)
    }

    fun categoryPath(book: Book, c: Category): String =
        c.parentId?.let { book.categories[it]?.name + " · " + c.name } ?: c.name

    internal fun oneCurrency(scope: List<Wallet>) =
        require(scope.map { it.currency }.distinct().size <= 1) { "Набор кошельков в разных валютах: нужен Book.view" }
}
