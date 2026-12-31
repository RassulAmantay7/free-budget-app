package com.rassul.budget.ui

import android.content.res.Configuration
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.rassul.budget.MainActivity
import com.rassul.budget.core.model.BookError
import com.rassul.budget.core.model.Kind
import com.rassul.budget.core.model.Txn
import com.rassul.budget.core.money.Calculator
import com.rassul.budget.core.money.Currency
import com.rassul.budget.core.money.Money
import java.time.LocalDate

/** Просмотр одной операции. */
class TxnScreen(a: MainActivity, st: Bundle) : Screen(a, st) {
    override fun view(): View {
        val t = book.txns[st.getLong("id")] ?: return a.col().apply {
            addView(a.topBar("Операция", { a.pop() }), lp())
            addView(a.tv("Операции больше нет", 15f, C.SUB).apply { gravity = Gravity.CENTER; setPadding(0, a.dp(48), 0, 0) }, lp())
        }
        val cat = book.categories[t.categoryId]
        val wallet = book.wallets[t.walletId]
        val adjust = cat?.kind == Kind.ADJUST
        val actions = ArrayList<View>()
        if (!adjust) {
            actions += a.iconBtn("copy", "Копировать") { a.push("edit") { putLong("copy", t.id) } }
            actions += a.iconBtn("edit", "Изменить") { a.push("edit") { putLong("id", t.id) } }
        }
        actions += a.iconBtn("trash", "Удалить") { delete(t) }

        val body = a.col().apply { setBackgroundColor(C.CARD); setPadding(a.dp(20), a.dp(16), a.dp(20), a.dp(20)) }
        fun row(icon: View, content: View) = a.row().apply {
            minimumHeight = a.dp(52)
            addView(icon, lp(a.dp(40), a.dp(40)).margins(a, r = 16))
            addView(content, lp(0, WRAP, 1f))
        }
        fun small(name: String) = a.image(IconDrawable(name, C.SUB, a.dp(24))).apply { scaleType = android.widget.ImageView.ScaleType.CENTER }
        body.addView(row(a.image(catIcon(cat, 40)), a.col().apply {
            addView(a.tv(cat?.let { com.rassul.budget.core.ledger.Ledger.categoryPath(book, it) } ?: "?", 20f, bold = true))
            addView(a.tv(if (t.amount < 0) "Расход" else "Доход", 13f, C.SUB))
        }), lp())
        body.addView(a.tv(unsigned(t.amount, book.currencyOf(t), true), 32f, amountColor(t.amount), true).apply { setPadding(a.dp(56), a.dp(4), 0, a.dp(8)) }, lp())
        if (t.note.isNotEmpty()) body.addView(row(small("note"), a.tv(t.note).apply { setTextIsSelectable(true) }), lp())
        body.addView(row(small("date"), a.tv("${t.date.long()}, ${t.date.weekday(today)}")), lp())
        body.addView(row(a.image(walletIcon(wallet, 28)).apply { scaleType = android.widget.ImageView.ScaleType.CENTER }, a.tv(wallet?.name ?: "?")), lp())
        if (t.excludeReport) body.addView(row(small("eyeoff"), a.tv("Не учитывается в отчёте")), lp())
        if (adjust) body.addView(a.tv("Корректировку остатка можно только удалить.", 13f, C.SUB).apply { setPadding(0, a.dp(8), 0, 0) }, lp())
        return page(a.topBar("Операция", { a.pop() }, *actions.toTypedArray()), body)
    }

    private fun delete(t: Txn) {
        val old = book
        val after = a.app.change { it.deleteTxns(setOf(t.id)) }
        a.pop()
        a.snackbar("Операция удалена", "Отменить") {
            try {
                a.app.change { if (it === after) old else throw BookError("Отменить уже нельзя: после удаления были другие изменения") }
                a.render()
            } catch (e: BookError) { a.message(e.message!!) }
        }
    }
}

/** Сумма выражением без разделителей тысяч — для поля калькулятора. */
fun expression(units: Long, c: Currency): String = Money.show(units, c).replace(",", "")

/** Ввод и правка операции. */
class EditScreen(a: MainActivity, st: Bundle) : Screen(a, st) {
    private val id get() = st.getLong("id")
    override val background get() = C.BG

    private lateinit var amount: TextView
    private lateinit var amountInfo: TextView
    private lateinit var save: TextView
    private lateinit var padView: View
    private lateinit var saveTop: TextView
    private val errors = HashMap<String, TextView>()

    private fun init() {
        if (st.containsKey("wallet")) return
        val source = book.txns[if (id != 0L) id else st.getLong("copy")]
        val usable = book.ordered().filter { !it.archived }
        val last = a.prefs.getLong("lastWallet", -1)
        val selected = opsWallet()?.takeIf { !it.archived }
        st.putLong("wallet", source?.walletId ?: selected?.id ?: usable.firstOrNull { it.id == last }?.id ?: usable.firstOrNull()?.id ?: 0)
        st.putLong("cat", source?.categoryId ?: 0)
        st.putString("expr", source?.let { expression(Math.abs(it.amount), book.currencyOf(it)) } ?: "")
        st.putString("note", source?.note ?: "")
        st.putLong("date", (if (id != 0L) source!!.date else today).toEpochDay())
        st.putBoolean("excl", source?.excludeReport ?: false)
        st.putBoolean("more", source?.excludeReport ?: false)
        st.putBoolean("pad", id == 0L && source == null)
    }

    private val wallet get() = book.wallets[st.getLong("wallet")]
    private val cur get() = wallet?.currency ?: book.mainCurrency()
    private val date get() = LocalDate.ofEpochDay(st.getLong("date"))

    override fun view(): View {
        init()
        val land = a.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        saveTop = a.link("Сохранить") { save() }.apply { setPadding(a.dp(12), 0, a.dp(12), 0) }
        val bar = a.topBar(if (id == 0L) "Новая операция" else "Изменить операцию", { a.pop() }, saveTop, close = true)

        val form = a.col().apply { setBackgroundColor(C.CARD); setPadding(a.dp(16), a.dp(4), a.dp(16), a.dp(16)) }
        fun row(icon: View, content: View, desc: String, f: (() -> Unit)?): LinearLayout = a.row().apply {
            minimumHeight = a.dp(60)
            addView(icon, lp(a.dp(36), a.dp(36)).margins(a, r = 16))
            addView(content, lp(0, WRAP, 1f))
            if (f != null) {
                addView(a.image(IconDrawable("right", C.SUB, a.dp(18))))
                contentDescription = desc
                click(8) { f() }
            }
        }
        fun error(key: String) = a.tv("", 13f, C.RED).also {
            it.setPadding(a.dp(52), 0, 0, a.dp(4))
            it.visibility = View.GONE
            it.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            errors[key] = it
        }
        fun center(d: android.graphics.drawable.Drawable) = a.image(d).apply { scaleType = android.widget.ImageView.ScaleType.CENTER }

        val w = wallet
        form.addView(row(center(walletIcon(w, 30)), a.tv(w?.name ?: "Выберите кошелёк"), "Кошелёк: ${w?.name ?: "не выбран"}") {
            a.sheet("Кошелёк", book.ordered().filter { !it.archived || it.id == w?.id }.map { x ->
                Item(x.name, walletIcon(x), x.currency.code, x.id == w?.id) { st.putLong("wallet", x.id); a.render() }
            })
        }, lp())
        form.addView(error("wallet"))
        form.addView(a.line(52))

        amount = a.tv("", 32f, bold = true).apply { gravity = Gravity.CENTER_VERTICAL; minHeight = a.dp(52) }
        amountInfo = a.tv("", 13f, C.SUB).apply { accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }
        val code = a.tv(cur.code, 13f, C.TEXT, true).apply { gravity = Gravity.CENTER; background = a.shape(C.PRESS, 8) }
        form.addView(row(code, a.col().apply { addView(amount); addView(amountInfo) }, "", null).apply {
            click(8) { setPad(true) }
        }, lp())
        form.addView(error("amount"))
        form.addView(a.line(52))

        val cat = book.categories[st.getLong("cat")]
        form.addView(row(center(if (cat != null) catIcon(cat, 32) else CircleIcon("other", C.PRESS, a.dp(32))),
            a.tv(cat?.name ?: "Выберите категорию", 17f, if (cat == null) C.SUB else C.TEXT),
            "Категория: ${cat?.name ?: "не выбрана"}") {
            a.push("cats") { putBoolean("pick", true); putInt("kind", if (cat?.kind == Kind.INCOME) 1 else 0) }
        }, lp())
        form.addView(error("category"))
        form.addView(a.line(52))

        val note = a.input(st.getString("note", ""), "Заметка", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_MULTI_LINE) { st.putString("note", it) }
        note.setOnFocusChangeListener { _, has -> if (has) setPad(false) }
        form.addView(row(center(IconDrawable("note", C.SUB, a.dp(22))), note, "", null), lp())
        form.addView(a.line(52))

        fun setDate(d: LocalDate) { st.putLong("date", d.toEpochDay()); a.render() }
        form.addView(row(center(IconDrawable("date", C.SUB, a.dp(22))), a.tv("${date.long()}, ${date.weekday(today)}"), "Дата: ${date.long()}. Открыть календарь") {
            a.pickDate(date, ::setDate)
        }, lp())
        form.addView(a.row().apply {
            setPadding(a.dp(52), 0, 0, a.dp(4))
            for ((text, d) in listOf("Сегодня" to today, "Вчера" to today.minusDays(1))) addView(
                a.link(text, if (date == d) C.GREEN else C.SUB) { setDate(d) }.apply { setPadding(a.dp(12), 0, a.dp(12), 0); isSelected = date == d },
                lp(WRAP, WRAP))
        }, lp())
        form.addView(error("date"))
        form.addView(a.line(52))

        if (st.getBoolean("more")) form.addView(a.toggle("Не учитывать в отчёте", st.getBoolean("excl")) { st.putBoolean("excl", it) }, lp())
        else form.addView(a.link("Подробнее") { st.putBoolean("more", true); a.render() }, lp())
        form.addView(error("other"))

        save = a.button("Сохранить") { save() }
        val formColumn = a.col().apply {
            addView(form, lp())
            addView(save, lp().margins(a, 16, 16, 16, 16))
        }
        val pad = keypad(land)
        padView = pad

        val root = a.col()
        root.addView(bar, lp())
        val body = LinearLayout(a).apply { orientation = if (land) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL }
        body.addView(scroll(formColumn, limit = !land), if (land) lp(0, MATCH, 1f) else lp(MATCH, 0, 1f))
        body.addView(pad, if (land) lp(0, MATCH, 1f) else lp())
        root.addView(body, lp(MATCH, 0, 1f))
        showPad()
        refresh()
        return root
    }

    private fun setPad(on: Boolean) {
        if (st.getBoolean("pad") == on) return
        st.putBoolean("pad", on)
        if (on) a.getSystemService(android.view.inputmethod.InputMethodManager::class.java)?.hideSoftInputFromWindow(a.window.decorView.windowToken, 0)
        if (on) a.currentFocus?.clearFocus()
        showPad() // без перерисовки: иначе поле заметки потеряло бы фокус
    }

    /** С калькулятором «Сохранить» остаётся в шапке — нижняя кнопка не отнимает место. */
    private fun showPad() {
        val on = st.getBoolean("pad")
        padView.visibility = if (on) View.VISIBLE else View.GONE
        save.visibility = if (on) View.GONE else View.VISIBLE
    }

    override fun onBack(): Boolean {
        // «Назад» сначала убирает калькулятор, если форма уже заполнялась
        if (st.getBoolean("pad") && st.getString("expr", "").isNotEmpty()) { setPad(false); return true }
        return false
    }

    private fun keypad(land: Boolean): View = a.col().apply {
        setBackgroundColor(C.NAV)
        setPadding(a.dp(4), a.dp(4), a.dp(4), a.dp(4))
        val rows = listOf(listOf("C", "÷", "×", "⌫"), listOf("7", "8", "9", "−"), listOf("4", "5", "6", "+"), listOf("1", "2", "3", "="), listOf("000", "0", ",", "Готово"))
        for (r in rows) addView(a.row().apply {
            for (k in r) {
                val digit = k[0].isDigit() || k == ","
                addView(a.tv(if (k == "⌫") "" else k, if (k == "Готово") 15f else 22f, if (k == "Готово") C.ON_GREEN else C.TEXT).apply {
                    gravity = Gravity.CENTER
                    background = a.shape(if (k == "Готово") C.GREEN else if (digit) 0xFF3A3A3C.toInt() else C.CARD, 8)
                    if (k == "⌫") {
                        foregroundGravity = Gravity.CENTER
                        val icon = IconDrawable("del", C.TEXT, a.dp(24))
                        setCompoundDrawables(null, icon, null, null)
                        setPadding(0, a.dp(12), 0, 0)
                    }
                    contentDescription = mapOf("C" to "Стереть всё", "⌫" to "Стереть знак", "÷" to "Разделить", "×" to "Умножить",
                        "−" to "Минус", "+" to "Плюс", "=" to "Посчитать", "," to "Запятая")[k] ?: k
                    click(8) { press(k) }
                }, lp(0, if (land) MATCH else a.dp(50), 1f).margins(a, 2, 2, 2, 2))
            }
        }, if (land) lp(MATCH, 0, 1f) else lp())
    }

    private fun press(k: String) {
        var e = st.getString("expr", "")
        val signs = "+−-×÷"
        when (k) {
            "Готово" -> { setPad(false); return }
            "C" -> e = ""
            "⌫" -> e = e.dropLast(1)
            "=" -> (Calculator.eval(e, cur.exp) as? Calculator.Ok)?.let { e = expression(it.units, cur) }
            "+", "−", "×", "÷" -> if (e.isNotEmpty()) e = (if (e.last() in signs) e.dropLast(1) else e) + k
            "," -> { val number = e.takeLastWhile { it !in signs }; if (',' !in number && '.' !in number) e += if (number.isEmpty()) "0," else "," }
            else -> if (e.length + k.length <= 40) e += if (e.isEmpty() && k == "000") "0" else k
        }
        st.putString("expr", e)
        errors.values.forEach { it.visibility = View.GONE }
        refresh()
    }

    /** Показать выражение, результат или ошибку и доступность «Сохранить». */
    private fun refresh() {
        val e = st.getString("expr", "")
        val result = Calculator.eval(e, cur.exp)
        val kind = book.categories[st.getLong("cat")]?.kind
        amount.text = e.ifEmpty { "0" }
        amount.setTextColor(if (e.isEmpty()) C.SUB else if (kind == Kind.INCOME) C.BLUE else if (kind == Kind.EXPENSE) C.RED else C.TEXT)
        amount.contentDescription = "Сумма ${e.ifEmpty { "не введена" }}"
        val calc = e.any { it in "+−×÷" }
        val info: String? = when (result) {
            is Calculator.Ok -> if (calc) "= " + Money.show(result.units, cur) else null
            is Calculator.Bad -> Calculator.message(result.error, cur)
        }
        amountInfo.text = info ?: ""
        amountInfo.visibility = if (info == null) View.GONE else View.VISIBLE
        amountInfo.setTextColor(if (result is Calculator.Bad && e.isNotEmpty()) C.RED else C.SUB)
        val ok = result is Calculator.Ok && kind != null && wallet != null
        save.enable(ok)
        saveTop.enable(ok)
    }

    private fun save() {
        val units = (Calculator.eval(st.getString("expr", ""), cur.exp) as? Calculator.Ok)?.units ?: return
        val w = st.getLong("wallet")
        val c = st.getLong("cat")
        val note = st.getString("note", "")
        val excl = st.getBoolean("excl")
        try {
            a.app.change {
                if (id == 0L) it.addTxn(w, c, units, date, note, excl) else it.editTxn(id, w, c, units, date, note, excl)
            }
        } catch (e: BookError) {
            val m = e.message!!
            val key = when {
                "кошел" in m.lowercase() -> "wallet"
                "категор" in m.lowercase() -> "category"
                "сумм" in m.lowercase() -> "amount"
                "Дата" in m -> "date"
                else -> "other"
            }
            errors.getValue(key).apply { text = m; visibility = View.VISIBLE }
            return
        }
        a.prefs.edit().putLong("lastWallet", w).apply()
        a.pop()
    }
}
