package com.rassul.budget.core.money

import java.math.BigInteger

/** Валюта: код и число знаков после запятой (ISO 4217, таблица A.1). */
data class Currency(val code: String, val exp: Int) {
    companion object {
        private val ZERO = setOf("JPY", "KRW", "VND", "CLP", "ISK", "PYG", "UGX", "XAF", "XOF", "XPF", "RWF", "VUV", "BIF", "DJF", "GNF", "KMF")
        private val THREE = setOf("KWD", "BHD", "OMR", "JOD", "TND", "IQD", "LYD")
        fun of(code: String): Currency {
            require(Regex("[A-Z]{3}").matches(code)) { "Код валюты — три латинские буквы" }
            return Currency(code, if (code in ZERO) 0 else if (code in THREE) 3 else 2)
        }
    }
}

/** Деньги — Long в минимальных единицах. Правила: docs/math.md, раздел 1. */
object Money {
    /** Предел модуля одной суммы: 10^13 минимальных единиц (docs/math.md, раздел 1). */
    const val MAX = 10_000_000_000_000L
    private val SYMBOL = mapOf("EUR" to "€", "USD" to "$", "KZT" to "₸", "CNY" to "¥", "RUB" to "₽", "GBP" to "£")

    fun inRange(x: Long) = x in -MAX..MAX

    /** Округление дроби n/d до минимальных единиц, половина от нуля (HALF_UP; docs/math.md, раздел 2, п. 4). */
    fun round(n: BigInteger, d: BigInteger, exp: Int): BigInteger {
        require(d.signum() > 0)
        val two = BigInteger.TWO
        val q = (two * n.abs() * BigInteger.TEN.pow(exp) + d) / (two * d)
        return if (n.signum() < 0) q.negate() else q
    }

    /** «1 550,00»; знак выводится отдельно, поэтому −50 → «−0,50», а не «0,50». */
    fun format(x: Long, c: Currency, plus: Boolean = false, symbol: Boolean = false): String {
        val digits = BigInteger.valueOf(x).abs().toString().padStart(c.exp + 1, '0')
        val whole = digits.dropLast(c.exp).reversed().chunked(3).joinToString("\u00A0").reversed()
        val sign = if (x < 0) "−" else if (plus && x > 0) "+" else ""
        return sign + whole + (if (c.exp > 0) "," + digits.takeLast(c.exp) else "") +
            if (symbol) "\u00A0" + (SYMBOL[c.code] ?: c.code) else ""
    }

    /** Запись как в Money Lover: «1,526.14», «365», «30.3»; с валютой — «€ 812.07», «-€ 5». Точное значение, без округления. */
    fun show(x: Long, c: Currency, symbol: Boolean = false): String {
        val d = BigInteger.valueOf(x).abs().toString().padStart(c.exp + 1, '0')
        val whole = d.dropLast(c.exp).reversed().chunked(3).joinToString(",").reversed()
        val frac = d.takeLast(c.exp).trimEnd('0')
        return (if (x < 0) "-" else "") + (if (symbol) (SYMBOL[c.code] ?: c.code) + "\u00A0" else "") + whole + if (frac.isEmpty()) "" else ".$frac"
    }

    /** Машинная запись суммы («-12.50») в единицы. Лишние значащие знаки — null, без округления. */
    fun parsePlain(s: String, exp: Int): Long? {
        val m = Regex("(-?)(\\d{1,18})(?:\\.(\\d+))?").matchEntire(s) ?: return null
        val frac = m.groupValues[3].trimEnd('0')
        if (frac.length > exp) return null
        val v = BigInteger(m.groupValues[2] + frac.padEnd(exp, '0'))
        if (v > BigInteger.valueOf(MAX)) return null
        return if (m.groupValues[1] == "-") -v.toLong() else v.toLong()
    }

    /** Обратная к [parsePlain] запись для CSV. */
    fun plain(x: Long, exp: Int): String {
        val d = BigInteger.valueOf(x).abs().toString().padStart(exp + 1, '0')
        return (if (x < 0) "-" else "") + d.dropLast(exp) + if (exp > 0) "." + d.takeLast(exp) else ""
    }
}
