package com.rassul.budget.core

import com.rassul.budget.core.money.Calculator
import com.rassul.budget.core.money.Calculator.Error.*
import com.rassul.budget.core.money.Currency
import com.rassul.budget.core.money.Money
import org.junit.Assert.assertEquals
import org.junit.Test
import java.math.BigInteger

/** Контрольные примеры docs/math.md, разделы 1 и 2. */
class MoneyTest {
    private val eur = Currency.of("EUR")
    private fun ok(s: String, v: Long, signed: Boolean = false, e: Int = 2) = assertEquals(s, Calculator.Ok(v), Calculator.eval(s, e, signed))
    private fun bad(s: String, e: Calculator.Error) = assertEquals(s, Calculator.Bad(e), Calculator.eval(s, 2))

    @Test fun rounding() {
        fun r(n: Long, d: Long, e: Int) = Money.round(BigInteger.valueOf(n), BigInteger.valueOf(d), e).toLong()
        assertEquals(1, r(5, 1000, 2)); assertEquals(-1, r(-5, 1000, 2)); assertEquals(235, r(2345, 1000, 2))
        assertEquals(-235, r(-2345, 1000, 2)); assertEquals(100, r(10049999, 10000000, 2)); assertEquals(33, r(100, 3, 0))
    }

    @Test fun format() {
        assertEquals("−0,50", Money.format(-50, eur)); assertEquals("0,05", Money.format(5, eur))
        assertEquals("1\u00A0550,00", Money.format(155000, eur)); assertEquals("1\u00A0234\u00A0567", Money.format(1234567, Currency.of("JPY")))
        assertEquals("+0,001", Money.format(1, Currency.of("KWD"), plus = true))
    }

    @Test fun plain() {
        for (x in listOf(0L, 5, -5, 100, -12345, Money.MAX)) assertEquals(x, Money.parsePlain(Money.plain(x, 2), 2))
        assertEquals(null, Money.parsePlain("1.234", 2)); assertEquals(1230L, Money.parsePlain("12.300", 2))
        assertEquals(null, Money.parsePlain("1,2", 2)); assertEquals(null, Money.parsePlain("100000000000.01", 2))
    }

    @Test fun calculator() {
        ok("1200+350", 155000); ok("2+3×4", 1400); ok("100−20÷4×2", 9000); ok("10÷3", 333); ok("10÷3×3", 1000); ok("20÷3", 667)
        ok("1,005×3", 302); ok("1÷3×0,015", 1); ok("1÷3÷3×15×9×0,005", 8); ok("−5+10", 500); ok(",5", 50); ok("12,", 1200)
        ok("1 200,50", 120050); ok("100000000000", Money.MAX); ok("10000000000000", Money.MAX, e = 0); assertEquals(0, Currency.of("RWF").exp); ok("5−10", -500, true); ok("0", 0, true)
        bad("100000000000,01", TOO_BIG); bad("0,004", ZERO); bad("0÷5", ZERO); bad("5−10", NEGATIVE)
        bad("5÷0", DIV_ZERO); bad("5÷0,00", DIV_ZERO); bad("", EMPTY); bad(" ", EMPTY); bad("1200+", INCOMPLETE); bad("−", INCOMPLETE)
        bad("5×−3", SYNTAX); bad("1.234,56", SYNTAX); bad("5÷(0)", SYNTAX); bad(".", SYNTAX)
    }
}
