package com.rassul.budget.ui

import android.os.Bundle
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import com.rassul.budget.MainActivity
import com.rassul.budget.core.ledger.Ledger
import com.rassul.budget.core.model.BookError
import com.rassul.budget.core.model.DefaultCategories
import com.rassul.budget.core.model.Wallet
import com.rassul.budget.core.money.Calculator
import com.rassul.budget.core.money.Currency
import com.rassul.budget.core.money.Money

/** Клавиатура с цифрами, минусом и запятой. */
const val SIGNED = InputType.TYPE_CLASS_PHONE

class WalletsScreen(a: MainActivity, st: Bundle) : Screen(a, st) {
    override fun view(): View {
        val body = a.col()
        val total = Ledger.scope(book, null)
        fun row(w: Wallet) = a.row().apply {
            setBackgroundColor(C.CARD)
            minimumHeight = a.dp(68)
            setPadding(a.dp(16), a.dp(8), a.dp(16), a.dp(8))
            addView(a.image(walletIcon(w, 36)), lp(WRAP, WRAP).margins(a, r = 16))
            addView(a.col().apply {
                addView(a.tv(w.name, 16f, bold = true).oneLine())
                if (w.excludeTotal) addView(a.tv("Не входит в итог", 12.5f, C.SUB))
            }, lp(0, WRAP, 1f))
            val x = balanceOf(listOf(w))
            addView(a.tv(Money.show(x, w.currency, symbol = true), 16f, if (x < 0) C.RED else C.TEXT), lp(WRAP, WRAP).margins(a, l = 8))
            click { a.push("wallet") { putLong("id", w.id) } }
        }
        body.addView(a.row().apply {
            setBackgroundColor(C.CARD)
            minimumHeight = a.dp(68)
            setPadding(a.dp(16), a.dp(8), a.dp(16), a.dp(8))
            addView(a.image(walletIcon(null, 36)), lp(WRAP, WRAP).margins(a, r = 16))
            addView(a.tv("Итого", 16f, bold = true), lp(0, WRAP, 1f))
            addView(a.tv(Money.show(balanceOf(total), book.mainCurrency(), symbol = true), 17f, bold = true))
        }, lp().margins(a, t = 12, b = 12))
        val (archived, active) = book.ordered().partition { it.archived }
        active.forEach { body.addView(row(it), lp()); body.addView(a.line(68)) }
        if (archived.isNotEmpty()) {
            body.addView(a.tv("В архиве", 14f, C.SUB, true).apply { setPadding(a.dp(16), a.dp(20), a.dp(16), a.dp(8)); isAccessibilityHeading = true }, lp())
            archived.forEach { body.addView(row(it), lp()); body.addView(a.line(68)) }
        }
        body.addView(a.button("Добавить кошелёк", false) { a.push("wallet") }, lp().margins(a, 16, 20, 16, 24))
        return page(a.topBar("Кошельки", null), body)
    }
}

class WalletScreen(a: MainActivity, st: Bundle) : Screen(a, st) {
    private val id get() = st.getLong("id")

    private fun init() {
        if (st.containsKey("name")) return
        val w = book.wallets[id]
        st.putString("name", w?.name ?: "")
        st.putString("initial", w?.let { expression(it.initial, it.currency) } ?: "0")
        st.putBoolean("excl", w?.excludeTotal ?: false)
        st.putBoolean("arch", w?.archived ?: false)
    }

    override fun view(): View {
        init()
        val old = book.wallets[id]
        val cur = old?.currency ?: book.mainCurrency()
        val body = a.col().apply { setBackgroundColor(C.CARD); setPadding(a.dp(16), a.dp(12), a.dp(16), a.dp(24)) }
        val name = Field(a, "Название", st.getString("name")!!, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES) { st.putString("name", it) }
        body.addView(name.view, lp())
        body.addView(a.tv("Валюта: ${cur.code}", 16f), lp().margins(a, t = 12))
        body.addView(a.tv("Пока все кошельки ведутся в одной валюте. Разные валюты появятся в сборке 4.", 13f, C.SUB), lp().margins(a, b = 8))

        lateinit var save: android.widget.TextView
        lateinit var initial: Field
        fun check(): Long? = when (val r = Calculator.eval(st.getString("initial")!!, cur.exp, signed = true)) {
            is Calculator.Ok -> { initial.error(null); save.enable(true); r.units }
            is Calculator.Bad -> { initial.error(Calculator.message(r.error, cur)); save.enable(false); null }
        }
        initial = Field(a, "Начальный остаток, ${cur.code} (может быть отрицательным)", st.getString("initial")!!, SIGNED) { st.putString("initial", it); check() }
        body.addView(initial.view, lp())

        fun toggle(text: String, key: String) = body.addView(a.toggle(text, st.getBoolean(key)) { st.putBoolean(key, it) }, lp())
        toggle("Не учитывать в общем итоге", "excl")
        if (old != null) toggle("В архиве", "arch")

        save = a.button("Сохранить") {
            val units = check() ?: return@button
            val n = st.getString("name")!!
            val excl = st.getBoolean("excl")
            try {
                a.app.change { b ->
                    val next = if (old == null) b.addWallet(n, cur, units, excludeTotal = excl)
                    else b.editWallet(old.copy(name = n, initial = units, excludeTotal = excl, archived = st.getBoolean("arch")))
                    if (next.mixedTotal()) throw BookError("В этом кошельке другая валюта (${cur.code}), в общий итог его пока включить нельзя")
                    next
                }
            } catch (e: BookError) { name.error(e.message); return@button }
            a.pop()
        }
        body.addView(save, lp().margins(a, t = 16))
        check()
        if (old != null) {
            body.addView(a.button("Исправить остаток", false) { a.push("adjust") { putLong("id", id) } }, lp().margins(a, t = 12))
            body.addView(a.button("Удалить кошелёк", false, C.RED) {
                val n = book.txns.values.count { it.walletId == id }
                a.ask("Удалить «${old.name}»?", "Вместе с кошельком будет удалено: ${ops(n)}. Отменить это нельзя. " +
                    "Если кошелёк просто больше не нужен, отправьте его в архив.", "Удалить") {
                    a.app.change { it.deleteWallet(id) }
                    a.pop()
                }
            }, lp().margins(a, t = 12))
        }
        return page(a.topBar(if (old == null) "Новый кошелёк" else "Кошелёк", { a.pop() }), body)
    }
}

/** «Исправить остаток»: разница записывается служебной операцией «Корректировка». */
class AdjustScreen(a: MainActivity, st: Bundle) : Screen(a, st) {
    override fun view(): View {
        val w = book.wallets[st.getLong("id")] ?: return a.col().apply { addView(a.topBar("Остаток", { a.pop() })) }
        val body = a.col().apply { setBackgroundColor(C.CARD); setPadding(a.dp(16), a.dp(12), a.dp(16), a.dp(24)) }
        body.addView(a.tv("${w.name}: сейчас по учёту " + Money.show(balanceOf(listOf(w)), w.currency, symbol = true)), lp().margins(a, b = 12))
        lateinit var save: android.widget.TextView
        lateinit var field: Field
        fun check(touched: Boolean): Long? {
            val s = st.getString("fact", "")
            val r = Calculator.eval(s, w.currency.exp, signed = true)
            save.enable(r is Calculator.Ok)
            field.error(if (r is Calculator.Bad && (touched || s.isNotEmpty())) Calculator.message(r.error, w.currency) else null)
            return (r as? Calculator.Ok)?.units
        }
        field = Field(a, "Фактический остаток, ${w.currency.code}", st.getString("fact", ""), SIGNED) { st.putString("fact", it); check(true) }
        body.addView(field.view, lp())
        body.addView(a.tv("Разница будет записана сегодняшней операцией «Корректировка». В доходы и расходы отчёта она не входит.", 13f, C.SUB), lp().margins(a, t = 8))
        save = a.button("Исправить") {
            val units = check(true) ?: return@button
            try { a.app.change { it.adjustBalance(w.id, units, today) } } catch (e: BookError) { field.error(e.message); return@button }
            a.pop()
        }
        body.addView(save, lp().margins(a, t = 16))
        check(false)
        return page(a.topBar("Исправить остаток", { a.pop() }), body)
    }
}

/** Первый запуск: кошельков ещё нет. */
class FirstScreen(a: MainActivity, st: Bundle) : Screen(a, st) {
    private fun installCategories() {
        a.app.change { if (it.categories.isEmpty()) DefaultCategories.install(it) else it }
    }

    override fun view(): View {
        val body = a.col().apply { setPadding(a.dp(20), a.dp(32), a.dp(20), a.dp(24)) }
        body.addView(a.image(CircleIcon("wallet", C.GREEN, a.dp(72))), lp(a.dp(72), a.dp(72)).apply { gravity = Gravity.CENTER_HORIZONTAL })
        body.addView(a.tv("Добро пожаловать", 24f, bold = true).apply { gravity = Gravity.CENTER; isAccessibilityHeading = true }, lp().margins(a, t = 16))
        body.addView(a.tv("Создайте первый кошелёк, чтобы вести учёт. Всё хранится только на этом телефоне.", 15f, C.SUB).apply { gravity = Gravity.CENTER }, lp().margins(a, t = 6, b = 16))

        val card = a.card().apply { setPadding(a.dp(16), a.dp(12), a.dp(16), a.dp(16)) }
        val name = Field(a, "Название кошелька", st.getString("name", "Наличные"), InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES) { st.putString("name", it) }
        card.addView(name.view, lp())
        val codes = listOf("EUR", "KZT", "USD", "RUB", "GBP")
        val choice = st.getInt("currency")
        card.addView(a.tv("Валюта", 13f, C.SUB), lp().margins(a, t = 8, b = 4))
        card.addView(a.chips(codes.take(3), choice) { st.putInt("currency", it); a.render() }, lp())
        card.addView(a.chips(codes.drop(3) + "Другая", choice - 3) { st.putInt("currency", it + 3); a.render() }, lp().margins(a, t = 4))

        lateinit var create: android.widget.TextView
        lateinit var initial: Field
        lateinit var code: Field
        fun currency(): Currency? {
            val s = codes.getOrNull(st.getInt("currency")) ?: st.getString("code", "")
            return try { Currency.of(s) } catch (e: IllegalArgumentException) { null }
        }
        fun check(): Long? {
            val c = currency()
            code.error(if (c == null && st.getString("code", "").isNotEmpty()) "Код валюты — три латинские буквы" else null)
            val r = Calculator.eval(st.getString("initial", "0"), c?.exp ?: 2, signed = true)
            initial.error(if (r is Calculator.Bad) Calculator.message(r.error, c ?: Currency.of("EUR")) else null)
            create.enable(c != null && r is Calculator.Ok)
            return (r as? Calculator.Ok)?.units
        }
        code = Field(a, "Код валюты (три латинские буквы)", st.getString("code", ""), InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS) {
            st.putString("code", it.trim().uppercase()); check()
        }
        code.edit.filters = arrayOf(InputFilter.LengthFilter(3), InputFilter.AllCaps())
        if (choice == codes.size) card.addView(code.view, lp().margins(a, t = 8))
        initial = Field(a, "Начальный остаток", st.getString("initial", "0"), SIGNED) { st.putString("initial", it); check() }
        card.addView(initial.view, lp().margins(a, t = 8))
        create = a.button("Начать") {
            val c = currency() ?: return@button
            val units = check() ?: return@button
            try {
                a.app.change { b ->
                    val withCats = if (b.categories.isEmpty()) DefaultCategories.install(b) else b
                    withCats.addWallet(st.getString("name", "Наличные"), c, units)
                }
            } catch (e: BookError) { name.error(e.message); return@button }
            a.tab("home")
        }
        card.addView(create, lp().margins(a, t = 16))
        check()
        body.addView(card, lp())
        body.addView(a.button("Перенести из Money Lover", false) { installCategories(); a.push("import") }, lp().margins(a, t = 16))
        body.addView(a.button("Восстановить копию", false) { a.push("backup") }, lp().margins(a, t = 12))
        return scroll(body)
    }
}
