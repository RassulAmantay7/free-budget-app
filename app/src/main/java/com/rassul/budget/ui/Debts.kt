package com.rassul.budget.ui

import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import com.rassul.budget.MainActivity
import com.rassul.budget.core.ledger.Debts
import com.rassul.budget.core.model.Book
import com.rassul.budget.core.model.BookError
import com.rassul.budget.core.model.foldName
import com.rassul.budget.core.money.Calculator
import com.rassul.budget.core.money.Currency
import com.rassul.budget.core.money.Money

private fun money(x: Long, c: Currency) = Money.show(x, c, symbol = true)

private fun status(d: Debts.Debt) = when {
    d.left > 0 -> money(d.left, d.currency)
    d.lent == 0L && d.returned == 0L -> "Ещё не выдан"
    d.left == 0L -> "Возвращён"
    else -> "Переплата ${money(-d.left, d.currency)}"
}

private fun Screen.lend(name: String? = null, c: Currency? = null, back: Boolean = false) = a.push("edit") {
    putInt("kind", DEBT)
    putBoolean("back", back)
    name?.let { putString("name", it) }
    c?.let { putString("entry", it.code) }
}

/** «Профиль» → «Должники»: кто и сколько мне должен. */
class DebtsScreen(a: MainActivity, st: Bundle) : Screen(a, st) {
    override fun view(): View {
        val list = Debts.list(book, today)
        val body = a.col()
        if (list.isEmpty()) body.addView(emptyState("Здесь будет список тех, кому вы дали в долг.", "Дать в долг") { lend() }, lp())
        else {
            val owed = list.filter { it.left > 0 }.groupBy { it.currency }
            body.addView(a.col().apply {
                setBackgroundColor(C.CARD)
                setPadding(a.dp(16), a.dp(14), a.dp(16), a.dp(14))
                addView(a.tv("Вам должны", 14f, C.SUB))
                if (owed.isEmpty()) addView(a.tv("Всё вернули", 26f, bold = true))
                for ((c, ds) in owed) addView(a.tv(money(ds.sumOf { it.left }, c), 30f, bold = true))
            }, lp().margins(a, b = 8))
        }
        for (d in list) body.addView(a.row().apply {
            setBackgroundColor(C.CARD)
            minimumHeight = a.dp(64)
            setPadding(a.dp(16), a.dp(10), a.dp(16), a.dp(10))
            val open = d.left != 0L
            addView(a.tv(d.name, 16f, if (open) C.TEXT else C.SUB), lp(0, WRAP, 1f))
            addView(a.tv(status(d), 16f, if (open) C.TEXT else C.SUB, open).apply { gravity = Gravity.END }, lp(WRAP, WRAP).margins(a, l = 12))
            click { a.push("debt") { putString("name", d.name); putString("cur", d.currency.code) } }
        }, lp().margins(a, b = 1))
        return page(a.topBar("Должники", { a.pop() }, a.iconBtn("plus", "Дать в долг") { lend() }), body)
    }
}

/** Долг одного человека в одной валюте: остаток и история. */
class DebtScreen(a: MainActivity, st: Bundle) : Screen(a, st) {
    override fun view(): View {
        val name = st.getString("name")!!
        val cur = Currency.of(st.getString("cur")!!)
        val d = Debts.list(book, today).firstOrNull { it.currency == cur && foldName(it.name) == foldName(name) }
        val body = a.col()
        if (d == null) body.addView(a.tv("Операций этого долга больше нет", 15f, C.SUB).apply { gravity = Gravity.CENTER; setPadding(0, a.dp(48), 0, 0) }, lp())
        else {
            body.addView(a.col().apply {
                setBackgroundColor(C.CARD)
                setPadding(a.dp(16), a.dp(14), a.dp(16), a.dp(16))
                addView(a.tv(d.name, 20f, bold = true))
                if (d.left > 0) addView(a.tv("Должен вам", 13f, C.SUB), lp().margins(a, t = 8))
                addView(a.tv(status(d), 32f, bold = true))
                addView(a.tv("Выдано ${money(d.lent, cur)} · вернули ${money(d.returned, cur)}", 14f, C.SUB))
                if (Debts.returnable(book, d.name, cur, today, today) > 0) addView(a.button("Вернул") { lend(d.name, cur, true) }, lp().margins(a, t = 14))
                addView(a.button("Дать ещё", false) { lend(d.name, cur) }, lp().margins(a, t = 10))
            }, lp().margins(a, b = 8))
            for (t in d.txns) body.addView(a.row().apply {
                val back = book.categories[t.categoryId]?.systemKey == Book.BACK_KEY
                val what = if (back) "Вернули долг" else "Дал в долг"
                val sum = (if (back) "+" else "−") + money(Debts.entered(book, t).first, cur)
                setBackgroundColor(C.CARD)
                minimumHeight = a.dp(64)
                setPadding(a.dp(16), a.dp(10), a.dp(16), a.dp(10))
                addView(a.col().apply {
                    addView(a.tv(what, 16f))
                    addView(a.tv(listOfNotNull(t.date.long(), book.wallets[t.walletId]?.name, t.note.ifEmpty { null }).joinToString(" · "), 14f, C.SUB))
                }, lp(0, WRAP, 1f))
                addView(a.tv(sum, 16f, if (back) C.BLUE else C.RED), lp(WRAP, WRAP).margins(a, l = 8))
                click { a.push("txn") { putLong("id", t.id) } }
            }, lp().margins(a, b = 1))
        }
        return page(a.topBar("Долг", { a.pop() }), body)
    }
}

/** «Дал в долг» и «Вернул»: «name» — имя, «back» — возврат; валюта долга — «entry». */
class DebtFormScreen(a: MainActivity, st: Bundle) : FormScreen(a, st) {
    private val back get() = st.getBoolean("back")
    private val person get() = st.getString("name", "")

    override fun suggested(key: String) = back && id == 0L && !st.getBoolean("typed")
    override fun typed(key: String) { st.putBoolean("typed", true) }

    override fun view(): View {
        // при возврате предлагается весь остаток
        if (back && id == 0L && !st.containsKey("expr")) {
            val left = Debts.returnable(book, person, entry, today, today)
            st.putString("expr", if (left > 0) expression(left, entry) else "")
        }
        val form = card()
        if (id == 0L && !back) form.addView(kindSegments(), lp())
        if (back) form.addView(row(60, center(IconDrawable("profile", C.TEXT, a.dp(22))), a.col().apply {
            addView(a.tv("Кто вернул", 13f, C.SUB))
            addView(a.tv(person, 20f, bold = true))
        }), lp())
        else nameRows(form)
        form.addView(error("name"))
        moneyRow(form, pick = !back)
        walletRow(form)
        val bar = title(if (back) "Вернули долг" else "Дать в долг", "Изменить долг")
        return layout(bar, form) {}
    }

    private fun nameRows(form: LinearLayout) {
        val known = Debts.list(book, today).map { it.name }.distinctBy(::foldName)
        val tiles = a.row().apply { setPadding(a.dp(65), 0, a.dp(8), 0) }
        val strip = HorizontalScrollView(a).apply { isHorizontalScrollBarEnabled = false; addView(tiles) }
        val field = a.input(person, "Кому: имя", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS) { st.putString("name", it) }
        field.filters = arrayOf(android.text.InputFilter.LengthFilter(60))
        fun suggest() {
            val q = foldName(person)
            tiles.removeAllViews()
            for (n in known.filter { q in foldName(it) && foldName(it) != q }.take(8)) tiles.addView(a.tv(n, 14f).apply {
                gravity = Gravity.CENTER
                minHeight = a.dp(48)
                setPadding(a.dp(14), 0, a.dp(14), 0)
                background = android.graphics.drawable.InsetDrawable(a.shape(C.PRESS, 16), 0, a.dp(6), 0, a.dp(6))
                setPadding(a.dp(14), 0, a.dp(14), 0)
                contentDescription = "Имя: $n"
                click(16) { field.setText(n); field.setSelection(field.length()) }
            }, lp(WRAP, WRAP).margins(a, r = 8))
            strip.visibility = if (tiles.childCount == 0) View.GONE else View.VISIBLE
        }
        field.watch { suggest() }
        field.setOnFocusChangeListener { _, has -> if (has) closePad() }
        suggest()
        form.addView(row(56, center(IconDrawable("profile", C.TEXT, a.dp(22))), field), lp())
        form.addView(strip, lp())
    }

    override fun refresh() {
        val result = eval("expr")
        val units = (result as? Calculator.Ok)?.units
        show("expr", "Сумма", if (back) C.BLUE else C.RED, calcInfo("expr", result), converted(units))
        saveEnabled(units != null && wallet != null)
    }

    override fun submit() {
        val units = (eval("expr") as? Calculator.Ok)?.units ?: throw BookError("Введите сумму")
        val w = st.getLong("wallet")
        val note = st.getString("note", "")
        val c = entry
        a.app.change { it.putDebt(id.takeIf { x -> x != 0L }, back, person, w, units, c, date, today, note, it.txns[id]?.excludeReport ?: false) }
    }

    override fun errorKey(message: String) = when {
        "имя" in message || "ничего не должен" in message -> "name"
        else -> super.errorKey(message)
    }
}
