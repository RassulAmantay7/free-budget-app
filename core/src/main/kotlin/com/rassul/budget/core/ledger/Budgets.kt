package com.rassul.budget.core.ledger

import com.rassul.budget.core.model.Book
import com.rassul.budget.core.model.BookError
import com.rassul.budget.core.model.Budget
import com.rassul.budget.core.model.Fx
import com.rassul.budget.core.model.Kind
import com.rassul.budget.core.model.Txn
import com.rassul.budget.core.money.Currency
import com.rassul.budget.core.money.Money
import com.rassul.budget.core.period.Period
import com.rassul.budget.core.period.PeriodType
import java.math.BigInteger
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** Бюджеты. Правила и обозначения: docs/math.md, раздел 13; показатели — docs/requirements.md, 4.4. */
object Budgets {
    val PERIODS = listOf(PeriodType.WEEK, PeriodType.MONTH, PeriodType.QUARTER, PeriodType.YEAR)

    enum class Level { EMPTY, OK, NEAR, OVER }

    /** Показатели одного бюджета или сводки; [days] — N, [passed] — D. */
    class State(val limit: Long, val spent: Long, val count: Int, val days: Int, val passed: Int) {
        val left get() = maxOf(0L, Math.subtractExact(limit, spent))
        val over get() = maxOf(0L, Math.subtractExact(spent, limit))
        /** Осталось дней, считая сегодня. */
        val remaining get() = days - passed + 1
        val percent: String get() = big(100).multiply(big(spent)).divide(big(limit)).let { if (it.signum() == 0 && spent > 0) "<1%" else "$it%" }
        val level: Level get() = when {
            count == 0 -> Level.EMPTY
            spent >= limit -> Level.OVER
            big(4) * big(spent) >= big(3) * big(limit) -> Level.NEAR
            else -> Level.OK
        }
        val perDay: Long get() = Money.round(big(spent), big(passed.toLong()), 0).longValueExact()
        val forecast: Long get() = Money.round(big(spent) * big(days.toLong()), big(passed.toLong()), 0).longValueExact()
        val advice: Long get() = left / remaining
        private fun big(x: Long) = BigInteger.valueOf(x)
    }

    /** [state] = null — посчитать нельзя, причина в [problem]. [txns] — операции бюджета из приведённого снимка, новые сверху. */
    class Card(val budget: Budget, val state: State?, val problem: String?, val txns: List<Txn>)

    /** [total] = null — складывать нечего. [exceeded] — сколько бюджетов превышено, включая подкатегории. */
    class Group(val period: Period, val currency: Currency, val total: State?, val exceeded: Int, val cards: List<Card>)

    /** Виды периодов, для которых есть бюджеты этого кошелька («Итого» — null). */
    fun periods(book: Book, walletId: Long?): List<PeriodType> = PERIODS.filter { p -> book.budgets.values.any { it.walletId == walletId && it.period == p } }

    /** [book] — исходный снимок. Карточки: «все расходы» первыми, дальше по порядку категорий. */
    fun group(book: Book, walletId: Long?, type: PeriodType, today: LocalDate, firstDow: Int = 1): Group {
        val v = book.view(walletId)
        val ids = Ledger.scope(v, walletId).mapTo(HashSet()) { it.id }
        val cur = book.wallets[walletId]?.currency ?: book.main
        val p = Period.of(type, today, firstDow)
        val days = (ChronoUnit.DAYS.between(p.from, p.to) + 1).toInt()
        val passed = (ChronoUnit.DAYS.between(p.from, today) + 1).toInt()
        val spent = v.txns.values.filter {
            it.walletId in ids && it.date >= p.from && it.date <= today && !it.excludeReport && v.categories[it.categoryId]?.kind == Kind.EXPENSE
        }.sortedWith(Overview.NEWEST)
        val list = book.budgets.values.filter { it.walletId == walletId && it.period == type }
            .sortedWith(compareBy({ it.categoryId != null }, { book.categories[it.categoryId]?.sort }, { it.id }))
        val cards = list.map { b ->
            val ts = if (b.categoryId == null) spent else spent.filter { it.categoryId == b.categoryId || v.categories[it.categoryId]?.parentId == b.categoryId }
            var problem = "Укажите курс ${b.currency.code} и ${cur.code}"
            val limit = try { Fx.convert(book, b.amount, b.currency, cur) } catch (e: BookError) { problem = e.message!!; null }
            when (limit) {
                null -> Card(b, null, problem, ts)
                0L -> Card(b, null, "Сумма бюджета после пересчёта равна нулю, измените её", ts)
                else -> Card(b, State(limit, Math.negateExact(Overview.sum(ts)), ts.size, days, passed), null, ts)
            }
        }
        // Верхние бюджеты: чтобы не считать расход дважды, подкатегория не складывается вместе с родителем.
        val counted = cards.filter { it.state != null }
        val keys = counted.mapTo(HashSet()) { it.budget.categoryId }
        val top = if (null in keys) counted.filter { it.budget.categoryId == null }
            else counted.filter { c -> book.categories[c.budget.categoryId]?.parentId.let { it == null || it !in keys } }
        val total = if (top.isEmpty()) null else State(top.fold(0L) { a, c -> Math.addExact(a, c.state!!.limit) }, top.fold(0L) { a, c -> Math.addExact(a, c.state!!.spent) },
            top.sumOf { it.state!!.count }, days, passed)
        return Group(p, cur, total, counted.count { it.state!!.over > 0 }, cards)
    }
}
