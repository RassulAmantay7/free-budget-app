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
    private lateinit var amountRow: View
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
        st.putBoolean("pad", false)
        st.putLong("seenCat", st.getLong("cat"))
        st.putInt("kind", if (book.categories[st.getLong("cat")]?.kind == Kind.INCOME) 1 else 0)
    }

    private val kind get() = if (st.getInt("kind") == 1) Kind.INCOME else Kind.EXPENSE

    /** Вид операции следует за выбранной категорией; после выбора при пустой сумме открывается калькулятор. */
    private fun syncCategory() {
        val c = book.categories[st.getLong("cat")] ?: return
        st.putInt("kind", if (c.kind == Kind.INCOME) 1 else 0)
        if (st.getLong("seenCat") != c.id) {
            st.putLong("seenCat", c.id)
            if (st.getString("expr", "").isEmpty()) st.putBoolean("pad", true)
        }
    }

    private val wallet get() = book.wallets[st.getLong("wallet")]
    private val cur get() = wallet?.currency ?: book.mainCurrency()
    private val date get() = LocalDate.ofEpochDay(st.getLong("date"))

    override fun view(): View {
        init()
        syncCategory()
        val land = a.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val bar = a.topBar(if (id == 0L) "Добавить операцию" else "Изменить операцию", { a.pop() }, close = true)

        // размеры строк сняты с образца экрана (411 dp по ширине)
        val form = a.col().apply { background = a.shape(C.CARD, 6); setPadding(0, a.dp(2), 0, a.dp(2)) }
        fun row(height: Int, icon: View, content: View, desc: String?, f: (() -> Unit)?): LinearLayout = a.row().apply {
            minimumHeight = a.dp(height)
            setPadding(a.dp(8), 0, a.dp(16), 0)
            addView(icon, lp(a.dp(40), WRAP).margins(a, r = 17))
            addView(content, lp(0, WRAP, 1f))
            if (f != null) {
                contentDescription = desc
                click { f() }
            }
        }
        fun error(key: String) = a.tv("", 13f, C.RED).also {
            it.setPadding(a.dp(65), 0, a.dp(16), a.dp(4))
            it.visibility = View.GONE
            it.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            errors[key] = it
        }
        fun center(d: android.graphics.drawable.Drawable) = a.image(d).apply { scaleType = android.widget.ImageView.ScaleType.CENTER }

        form.addView(segments(), lp())

        val w = wallet
        form.addView(row(52, center(IconDrawable("purse", C.TEXT, a.dp(24))), a.tv(w?.name ?: "Выберите кошелёк", 16f), "Кошелёк: ${w?.name ?: "не выбран"}") {
            a.sheet("Кошелёк", book.ordered().filter { !it.archived || it.id == w?.id }.map { x ->
                Item(x.name, walletIcon(x), x.currency.code, x.id == w?.id) { st.putLong("wallet", x.id); a.render() }
            })
        }, lp())
        form.addView(error("wallet"))

        amount = a.tv("", 34f, bold = true).apply { gravity = Gravity.CENTER_VERTICAL; minHeight = a.dp(52) }
        amountInfo = a.tv("", 13f, C.SUB).apply { accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }
        val code = a.tv(cur.code, 13f, C.SUB, true).apply { gravity = Gravity.CENTER; minHeight = a.dp(22); background = a.shape(C.PRESS, 6) }
        amountRow = row(68, code, a.col().apply { addView(amount); addView(amountInfo) }, null, null).apply { click { setPad(true) } }
        form.addView(amountRow, lp())
        form.addView(error("amount"))

        val cat = book.categories[st.getLong("cat")]
        form.addView(row(64, center(if (cat != null) catIcon(cat, 32) else CircleIcon("", 0xFFCCCCCC.toInt(), a.dp(32)).blank()),
            a.tv(cat?.name ?: "Выберите категорию", 22f, if (cat == null) C.SUB else C.TEXT),
            "Категория: ${cat?.name ?: "не выбрана"}") {
            a.push("cats") { putBoolean("pick", true); putInt("kind", st.getInt("kind")) }
        }, lp())
        form.addView(error("category"))

        val note = a.input(st.getString("note", ""), "Написать заметку", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_MULTI_LINE) { st.putString("note", it) }
        note.background = null
        note.setPadding(0, a.dp(8), 0, a.dp(8))
        note.setOnFocusChangeListener { _, has -> if (has) setPad(false) }
        form.addView(row(60, center(IconDrawable("note", C.TEXT, a.dp(22))), note, null, null), lp())

        form.addView(dateRow(), lp())
        form.addView(error("date"))

        val formColumn = a.col().apply {
            setPadding(0, a.dp(12), 0, a.dp(8))
            addView(form, lp())
            if (st.getBoolean("more")) addView(a.toggle("Не учитывать в отчёте", st.getBoolean("excl")) { st.putBoolean("excl", it) }.apply {
                setBackgroundColor(C.CARD); setPadding(a.dp(16), 0, a.dp(16), 0)
            }, lp().margins(a, t = 12))
            else addView(a.link("ДОБАВИТЬ ДЕТАЛИ") { st.putBoolean("more", true); a.render() }.apply { contentDescription = "Добавить детали" }, lp().margins(a, t = 6))
            addView(error("other"))
        }

        save = a.button("Сохранить") { save() }
        val saveBar = a.col().apply {
            setBackgroundColor(C.CARD)
            setPadding(a.dp(21), a.dp(6), a.dp(21), a.dp(6))
            addView(save, lp())
        }
        val pad = keypad(land)
        padView = pad

        val root = a.col()
        root.addView(bar, lp())
        val content = scroll(formColumn, limit = !land)
        if (land) {
            // сбоку калькулятор на всю высоту, «Сохранить» остаётся под формой
            val left = a.col().apply { addView(content, lp(MATCH, 0, 1f)); addView(saveBar, lp()) }
            root.addView(LinearLayout(a).apply {
                addView(left, lp(0, MATCH, 1f))
                addView(pad, lp(0, MATCH, 1f))
            }, lp(MATCH, 0, 1f))
        } else {
            root.addView(content, lp(MATCH, 0, 1f))
            root.addView(pad, lp())
            root.addView(saveBar, lp())
        }
        showPad()
        refresh()
        return root
    }

    /** Переключатель «Расход | Доход»: пилюля 34 dp в области касания 48 dp. */
    private fun segments(): View {
        val r = a.dp(17).toFloat()
        fun inset(d: android.graphics.drawable.Drawable) = android.graphics.drawable.InsetDrawable(d, 0, a.dp(7), 0, a.dp(7))
        val box = a.row().apply { setPadding(a.dp(16), 0, a.dp(16), 0) }
        listOf("Расход", "Доход").forEachIndexed { i, text ->
            val on = i == st.getInt("kind")
            val shape = android.graphics.drawable.GradientDrawable().apply {
                setColor(if (on) C.GREEN_DIM else C.CARD)
                setStroke(a.dp(1), 0xFF3A3A3E.toInt())
                cornerRadii = if (i == 0) floatArrayOf(r, r, 0f, 0f, 0f, 0f, r, r) else floatArrayOf(0f, 0f, r, r, r, r, 0f, 0f)
            }
            box.addView(a.tv(text, 15f, C.TEXT, on).apply {
                gravity = Gravity.CENTER
                minHeight = a.dp(48)
                background = inset(shape)
                setPadding(0, 0, 0, 0)
                isSelected = on
                click(17) {
                    st.putInt("kind", i)
                    if (book.categories[st.getLong("cat")]?.kind != kind) { st.putLong("cat", 0); st.putLong("seenCat", 0) }
                    a.render()
                }
            }, lp(0, WRAP, 1f))
        }
        return box
    }

    private fun dateRow(): View = a.row().apply {
        fun setDate(d: LocalDate) { st.putLong("date", d.toEpochDay()); a.render() }
        minimumHeight = a.dp(56)
        setPadding(a.dp(8), 0, a.dp(2), 0)
        addView(a.image(IconDrawable("date", C.TEXT, a.dp(22))).apply { scaleType = android.widget.ImageView.ScaleType.CENTER }, lp(a.dp(40), WRAP).margins(a, r = 10))
        fun step(icon: String, desc: String, days: Long) = android.widget.FrameLayout(a).apply {
            addView(View(a).apply { background = a.shape(C.PRESS, 16) }, android.widget.FrameLayout.LayoutParams(a.dp(30), a.dp(30), Gravity.CENTER))
            addView(a.image(IconDrawable(icon, C.GREEN, a.dp(18))), android.widget.FrameLayout.LayoutParams(a.dp(18), a.dp(18), Gravity.CENTER))
            contentDescription = desc
            click(24) { setDate(date.plusDays(days)) }
        }
        addView(step("left", "Предыдущий день", -1), lp(a.dp(48), a.dp(48)))
        addView(a.tv("${date.dow()}, ${date.slash()}", 16f, C.GREEN).apply {
            gravity = Gravity.CENTER
            minHeight = a.dp(48)
            setPadding(a.dp(4), a.dp(6), a.dp(4), a.dp(6))
            background = android.graphics.drawable.InsetDrawable(a.shape(C.PRESS, 18), 0, a.dp(8), 0, a.dp(8))
            setPadding(a.dp(4), a.dp(6), a.dp(4), a.dp(6))
            contentDescription = "Дата: ${date.long()}. Открыть календарь"
            click(18) { a.pickDate(date, ::setDate) }
        }, lp(0, WRAP, 1f).margins(a, 4, 0, 4, 0))
        addView(step("right", "Следующий день", 1), lp(a.dp(48), a.dp(48)))
    }

    private fun setPad(on: Boolean) {
        if (on) reveal()
        if (st.getBoolean("pad") == on) return
        st.putBoolean("pad", on)
        if (on) a.getSystemService(android.view.inputmethod.InputMethodManager::class.java)?.hideSoftInputFromWindow(a.window.decorView.windowToken, 0)
        if (on) a.currentFocus?.clearFocus()
        showPad() // без перерисовки: иначе поле заметки потеряло бы фокус
    }

    /** Калькулятор уменьшает область формы — сумма должна остаться на виду. */
    private fun reveal() {
        amountRow.post { amountRow.requestRectangleOnScreen(android.graphics.Rect(0, 0, amountRow.width, amountRow.height), true) }
    }

    private fun showPad() {
        padView.visibility = if (st.getBoolean("pad")) View.VISIBLE else View.GONE
        if (st.getBoolean("pad")) reveal()
    }

    /** «Назад» сначала убирает калькулятор. */
    override fun onBack(): Boolean {
        if (!st.getBoolean("pad")) return false
        setPad(false)
        return true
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
        amount.text = e.ifEmpty { "0" }
        amount.setTextColor(if (e.isEmpty()) C.GREEN else if (kind == Kind.INCOME) C.BLUE else C.RED)
        amount.contentDescription = "Сумма ${e.ifEmpty { "не введена" }}"
        val calc = e.any { it in "+−×÷" }
        val info: String? = when (result) {
            is Calculator.Ok -> if (calc) "= " + Money.show(result.units, cur) else null
            is Calculator.Bad -> if (e.isEmpty()) null else Calculator.message(result.error, cur)
        }
        amountInfo.text = info ?: ""
        amountInfo.visibility = if (info == null) View.GONE else View.VISIBLE
        amountInfo.setTextColor(if (result is Calculator.Bad) C.RED else C.SUB)
        val ok = result is Calculator.Ok && book.categories[st.getLong("cat")] != null && wallet != null
        // серая, пока сохранить нельзя, зелёная — когда можно
        save.isEnabled = ok
        save.background = a.shape(if (ok) C.GREEN else C.PRESS, 24)
        save.setTextColor(if (ok) C.ON_GREEN else C.SUB)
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
