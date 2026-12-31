package com.rassul.budget.core.ledger

import com.rassul.budget.core.model.Book
import com.rassul.budget.core.model.Txn
import com.rassul.budget.core.model.foldName
import com.rassul.budget.core.money.Currency
import java.time.LocalDate

/** Кто и сколько мне должен. Правила: docs/math.md, раздел 15. */
object Debts {
    /** [left] < 0 — вернули больше, чем было выдано. [txns] — новые сверху, включая будущие. */
    class Debt(val name: String, val currency: Currency, val lent: Long, val returned: Long, val txns: List<Txn>) { val left get() = Math.subtractExact(lent, returned) }

    /** Сумма, как её ввели: в валюте долга, без знака. */
    fun entered(book: Book, t: Txn): Pair<Long, Currency> = t.orig?.let { it.amount to it.currency } ?: (Math.abs(t.amount) to book.wallets.getValue(t.walletId).currency)

    private fun back(book: Book, t: Txn) = book.categories[t.categoryId]?.systemKey == Book.BACK_KEY

    /** Долги по людям и валютам: сначала невозвращённые, внутри — с самой новой операцией. */
    fun list(book: Book, today: LocalDate): List<Debt> {
        val all = book.txns.values.filter { it.person != null }.sortedWith(Overview.NEWEST)
        val names = HashMap<String, String>()
        for (t in all) names.putIfAbsent(foldName(t.person!!), t.person)
        return all.groupBy { foldName(it.person!!) to entered(book, it).second }.map { (k, ts) ->
            fun sum(b: Boolean) = ts.filter { it.date <= today && back(book, it) == b }.fold(0L) { a, t -> Math.addExact(a, entered(book, t).first) }
            Debt(names.getValue(k.first), k.second, sum(false), sum(true), ts)
        }.sortedBy { it.left == 0L }
    }

    /** Сколько ещё можно вернуть датой [date]: выданное к этому дню минус все прочие возвраты, в том числе будущие. */
    fun returnable(book: Book, person: String, c: Currency, date: LocalDate, today: LocalDate, except: Long? = null): Long {
        var s = 0L
        for (t in book.txns.values) {
            if (t.person == null || t.id == except || foldName(t.person) != foldName(person)) continue
            val (x, cur) = entered(book, t)
            if (cur != c) continue
            if (back(book, t)) s = Math.subtractExact(s, x) else if (t.date <= maxOf(today, date)) s = Math.addExact(s, x)
        }
        return s
    }
}
