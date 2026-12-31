package com.rassul.budget.core.money

import java.math.BigInteger

/** Калькулятор поля суммы. Грамматика, точные дроби и порядок проверок: docs/math.md, раздел 2. */
object Calculator {
    enum class Error { EMPTY, ZERO, NEGATIVE, DIV_ZERO, INCOMPLETE, TOO_BIG, SYNTAX }
    sealed interface Result
    data class Ok(val units: Long) : Result
    data class Bad(val error: Error) : Result

    private class Frac(val n: BigInteger, val d: BigInteger) // d > 0

    private class Stop(val error: Error) : RuntimeException(null, null, false, false)

    /** [signed] = true для поля остатка: там допустимы ноль и минус. */
    fun eval(text: String, exp: Int, signed: Boolean = false): Result = try {
        Ok(compute(text, exp, signed))
    } catch (s: Stop) { Bad(s.error) }

    private fun compute(text: String, exp: Int, signed: Boolean): Long {
        val s = buildString {
            for (ch in text) when (ch) {
                ' ', '\u00A0', '\u202F' -> {}
                '−', '–' -> append('-')
                '×', 'х', 'x' -> append('*')
                '÷', ':' -> append('/')
                ',' -> append('.')
                else -> append(ch)
            }
        }
        if (s.isEmpty()) throw Stop(Error.EMPTY)
        if (s.length > 100) throw Stop(Error.SYNTAX)
        var i = 0
        fun number(): Frac {
            val st = i
            while (i < s.length && s[i] in '0'..'9') i++
            val whole = s.substring(st, i)
            var frac = ""
            if (i < s.length && s[i] == '.') {
                i++
                val fs = i
                while (i < s.length && s[i] in '0'..'9') i++
                frac = s.substring(fs, i)
            }
            if (whole.isEmpty() && frac.isEmpty()) throw Stop(if (i == s.length && st == i) Error.INCOMPLETE else Error.SYNTAX)
            // Точный предел проверяется после расчёта; здесь — только защита от огромных чисел.
            if (whole.trimStart('0').length > 14) throw Stop(Error.TOO_BIG)
            if (frac.length > 8) throw Stop(Error.SYNTAX)
            return Frac(BigInteger("0$whole$frac"), BigInteger.TEN.pow(frac.length))
        }
        val neg = s[0] == '-'
        if (neg) i++
        // sum + sign·term; term накапливает × и ÷ слева направо
        var sum = Frac(BigInteger.ZERO, BigInteger.ONE)
        var term = number().let { if (neg) Frac(it.n.negate(), it.d) else it }
        fun add(a: Frac, b: Frac) = Frac(a.n * b.d + b.n * a.d, a.d * b.d)
        var divZero = false
        while (i < s.length) {
            val op = s[i]
            if (op !in "+-*/") throw Stop(Error.SYNTAX)
            i++
            val r = number()
            when (op) {
                '*' -> term = Frac(term.n * r.n, term.d * r.d)
                '/' -> if (r.n.signum() == 0) divZero = true else term = Frac(term.n * r.d, term.d * r.n)
                '+' -> { sum = add(sum, term); term = r }
                else -> { sum = add(sum, term); term = Frac(r.n.negate(), r.d) }
            }
        }
        if (divZero) throw Stop(Error.DIV_ZERO)
        val total = add(sum, term)
        val v = Money.round(total.n, total.d, exp)
        if (v.abs() > BigInteger.valueOf(Money.MAX)) throw Stop(Error.TOO_BIG)
        if (!signed && v.signum() == 0) throw Stop(Error.ZERO)
        if (!signed && v.signum() < 0) throw Stop(Error.NEGATIVE)
        return v.toLong()
    }

    fun message(e: Error, c: Currency): String = when (e) {
        Error.EMPTY -> "Введите сумму"
        Error.ZERO -> "Сумма должна быть не меньше " + Money.format(1, c)
        Error.NEGATIVE -> "Сумма должна быть больше нуля"
        Error.DIV_ZERO -> "На ноль делить нельзя"
        Error.INCOMPLETE -> "Допишите выражение"
        Error.TOO_BIG -> "Слишком большая сумма"
        Error.SYNTAX -> "Проверьте выражение"
    }
}
