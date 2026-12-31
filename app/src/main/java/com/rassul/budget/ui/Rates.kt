package com.rassul.budget.ui

import android.os.Bundle
import android.text.InputType
import android.view.View
import com.rassul.budget.MainActivity
import com.rassul.budget.core.model.BookError
import com.rassul.budget.core.model.Fx
import com.rassul.budget.core.money.Currency
import java.time.LocalDate

/** «Валюты и курсы»: основная валюта и курсы к евро. Введённое и не сохранённое лежит в [st]. */
class RatesScreen(a: MainActivity, st: Bundle) : Screen(a, st) {
    override fun view(): View {
        val body = a.col().apply { setPadding(a.dp(14), a.dp(14), a.dp(14), a.dp(24)) }
        fun card() = a.card().apply { setPadding(a.dp(16), a.dp(12), a.dp(16), a.dp(16)) }.also { body.addView(it, lp().margins(a, b = 12)) }
        fun head(box: android.widget.LinearLayout, text: String) = box.addView(a.tv(text, 16f, bold = true).apply { isAccessibilityHeading = true }, lp().margins(a, b = 8))
        fun note(box: android.widget.LinearLayout, text: String) = box.addView(a.tv(text, 13f, C.SUB), lp().margins(a, t = 8))

        val main = book.mainCurrency()
        val mains = (Fx.CHOICE + main).distinct()
        card().let { box ->
            head(box, "Основная валюта")
            box.addView(a.chips(mains.map { it.code }, mains.indexOf(main)) { i -> a.app.change { it.setMain(mains[i]) }; a.render() }, lp())
            note(box, "В ней считается общий итог и отчёты.")
        }

        val list = (Fx.CHOICE + book.rates.values.map { it.currency }).distinct().filter { it != Fx.EUR }
        val box = card()
        head(box, "Курсы")
        val fields = LinkedHashMap<Currency, Field>()
        for (c in list) {
            val rate = book.rates.values.firstOrNull { it.currency == c }
            val key = "q:${c.code}"
            val field = Field(a, "1 € = … ${symbol(c)}", st.getString(key) ?: rate?.perEur ?: "", InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL) { st.putString(key, it) }
            box.addView(field.view, lp())
            fields[c] = field
            box.addView(a.tv(updated(rate?.perEur, rate?.updated ?: ""), 13f, C.SUB), lp().margins(a, b = 12))
        }
        val usd = Currency.of("USD")
        val kzt = Currency.of("KZT")
        Fx.shown(book, usd, kzt)?.let { box.addView(a.tv("1 $ ≈ $it ₸", 16f)) }
        box.addView(a.button("Сохранить курсы") {
            // сначала проверка всех полей, запись — только если ошибок нет
            var next = book
            var bad = false
            for ((c, f) in fields) {
                val text = st.getString("q:${c.code}") ?: continue
                if (text.isBlank() && book.rates.values.none { it.currency == c && it.perEur != null }) continue
                try { next = next.setRate(c, text, today); f.error(null) } catch (e: BookError) { f.error(e.message); bad = true }
            }
            if (bad) return@button
            a.app.change { next }
            fields.keys.forEach { st.remove("q:${it.code}") }
            a.render()
            a.snackbar("Курсы сохранены")
        }, lp().margins(a, t = 12))
        note(box, "Приложение не выходит в интернет, поэтому курс меняется вручную. Новый курс не меняет записанные операции, но общий итог и отчёты пересчитаются.")
        return page(a.topBar("Валюты и курсы", { a.pop() }), body)
    }

    private fun updated(q: String?, date: String) = when {
        q == null -> "Курс не задан"
        date == "2027-01-01" -> "Официальный курс Нацбанка Казахстана на 01.01.2027"
        date.isEmpty() -> "Дата курса не указана"
        else -> "Курс от ${LocalDate.parse(date).slash()}"
    }
}
