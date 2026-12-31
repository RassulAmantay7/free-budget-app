package com.rassul.budget.core.model

import com.rassul.budget.core.money.Currency
import com.rassul.budget.core.money.Money
import java.math.BigDecimal
import java.math.BigInteger
import java.math.RoundingMode

/** Курсы и пересчёт валют. Правила: docs/math.md, раздел 11. */
object Fx {
    val EUR = Currency.of("EUR")
    /** Валюты, которые предлагаются на выбор. */
    val CHOICE = listOf("EUR", "USD", "KZT", "CNY").map { Currency.of(it) }

    /**
     * Начальные курсы — официальные Национального банка Казахстана на 01.01.2027 (ifin.kz/nbrk):
     * 1 EUR = 483,98 KZT, 1 USD = 456,76 KZT, откуда 1 EUR = 483,98 / 456,76 = 1,05959366 USD.
     * 1 CNY = 68,53 KZT (airpress.kz, курсы Нацбанка на 01.01.2027), откуда 1 EUR = 483,98 / 68,53 = 7,06230848 CNY.
     */
    private val START = mapOf("USD" to "1.05959366", "KZT" to "483.98", "CNY" to "7.06230848")
    private const val START_DATE = "2027-01-01"
    /** Предел пересчитанной величины: больше — почти наверняка ошибка в курсе. С запасом помещается в Long. */
    private val LIMIT = BigInteger.TEN.pow(16)

    /** Номер строки курса выводится из кода валюты. */
    internal fun id(c: Currency): Long = c.code.fold(0L) { a, ch -> a * 26 + (ch - 'A') } + 1

    /** Базе без таблицы курсов (новой или из версии 0.2) даёт валюты [CHOICE] с начальными курсами, прежней — только недостающие. */
    fun seed(book: Book): Book {
        val known = book.rates.values.mapTo(HashSet()) { it.currency }
        var b = book
        val main = book.main
        val all = (CHOICE + if (known.isEmpty()) book.wallets.values.map { it.currency } else emptyList()).distinct() - known
        for (c in all) b = b.copy(rates = b.rates + (id(c) to Rate(id(c), c, if (c == EUR) "1" else START[c.code], if (c.code in START) START_DATE else "", c == main)))
        return b
    }

    /** Курс из ввода: 0 < q, до 9 цифр до запятой и до 8 после; иначе null. */
    fun parse(s: String): BigDecimal? {
        val t = s.filter { it != ' ' && it != '\u00A0' }.replace(',', '.')
        if (!Regex("\\d{1,9}(\\.\\d{0,8})?").matches(t)) return null
        return BigDecimal(t.trimEnd('.')).stripTrailingZeros().takeIf { it.signum() > 0 }
    }

    private fun perEur(book: Book, c: Currency): BigDecimal? = if (c == EUR) BigDecimal.ONE else book.rates.values.firstOrNull { it.currency == c }?.perEur?.let(::BigDecimal)

    /** Точный множитель минимальных единиц: числитель и знаменатель. */
    private fun ratio(book: Book, from: Currency, to: Currency): Pair<BigInteger, BigInteger>? {
        if (from == to) return BigInteger.ONE to BigInteger.ONE
        val a = perEur(book, from) ?: return null
        val b = perEur(book, to) ?: return null
        fun whole(q: BigDecimal) = q.setScale(8, RoundingMode.UNNECESSARY).unscaledValue()
        return whole(b) * BigInteger.TEN.pow(to.exp) to whole(a) * BigInteger.TEN.pow(from.exp)
    }

    private fun apply(x: Long, r: Pair<BigInteger, BigInteger>): Long {
        val v = Money.round(BigInteger.valueOf(x) * r.first, r.second, 0)
        if (v.abs() > LIMIT) throw BookError("Слишком большая сумма, проверьте курс")
        return v.toLong()
    }

    /** conv(x) = HALF_UP(x · q[to] / q[from] · 10^(e_to − e_from)) (docs/math.md, 11.1). null — нет курса. */
    fun convert(book: Book, x: Long, from: Currency, to: Currency): Long? = ratio(book, from, to)?.let { apply(x, it) }

    /** Курс для показа: единиц [to] за 1 [from], 6 значащих цифр. */
    fun shown(book: Book, from: Currency, to: Currency): String? {
        if (from == to) return "1"
        val a = perEur(book, from) ?: return null
        val b = perEur(book, to) ?: return null
        return b.divide(a, java.math.MathContext(6, RoundingMode.HALF_UP)).stripTrailingZeros().toPlainString()
    }

    /** [missing] — кошельки, которые не удалось пересчитать: они в итог не входят. */
    class Total(val book: Book, val currency: Currency, val missing: List<Wallet>)

    /**
     * Копия данных в основной валюте, только для расчёта и показа. Приведённая сумма операции — разность пересчитанных
     * остатков, поэтому остаток каждого кошелька и все суммы сходятся без остатка (docs/math.md, 11.2).
     */
    fun total(book: Book): Total {
        val main = book.main
        val foreign = book.wallets.values.filter { !it.archived && !it.excludeTotal && it.currency != main }
        if (foreign.isEmpty()) return Total(book, main, emptyList())
        val byWallet = book.txns.values.groupBy { it.walletId }
        val wallets = LinkedHashMap(book.wallets); val txns = LinkedHashMap(book.txns); val missing = ArrayList<Wallet>()
        for (w in foreign) {
            val r = ratio(book, w.currency, main)
            val done = r != null && try {
                var e = w.initial
                var c = apply(e, r)
                val start = c
                val moved = byWallet[w.id].orEmpty().sortedWith(compareBy({ it.date }, { it.seq }, { it.id })).map { t ->
                    e = Math.addExact(e, t.amount)
                    val next = apply(e, r)
                    t.copy(amount = next - c).also { c = next }
                }
                for (t in moved) txns[t.id] = t
                wallets[w.id] = w.copy(currency = main, initial = start)
                true
            } catch (_: BookError) { false }
            if (!done) { missing += w; wallets[w.id] = w.copy(excludeTotal = true) }
        }
        return Total(book.copy(wallets = wallets, txns = txns, source = book), main, missing)
    }
}
