package com.rassul.budget.ui

import android.content.res.Configuration
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.os.Bundle
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.rassul.budget.MainActivity
import com.rassul.budget.core.ledger.Debts
import com.rassul.budget.core.model.Fx
import com.rassul.budget.core.model.Book
import com.rassul.budget.core.model.BookError
import com.rassul.budget.core.model.Kind
import com.rassul.budget.core.money.Calculator
import com.rassul.budget.core.money.Currency
import com.rassul.budget.core.money.Money
import java.time.LocalDate

/** Сумма выражением без разделителей тысяч — для поля калькулятора. */
fun expression(units: Long, c: Currency): String = Money.show(units, c).replace(",", "")

/** Индекс переключателя формы: 0 — расход, 1 — доход, [MOVE] — перевод, [DEBT] — долг. */
internal const val MOVE = 2
internal const val DEBT = 3

/** Начальное состояние формы: новая операция, копия или правка. */
private fun initForm(a: MainActivity, st: Bundle) {
    if (st.containsKey("wallet")) return
    val book = a.app.book
    val today = a.today
    val id = st.getLong("id")
    val source = book.txns[if (id != 0L) id else st.getLong("copy")]
    val move = source?.transferId?.let { book.transfer(it) }
    val usable = book.ordered().filter { !it.archived }
    val selected = book.wallets[a.prefs.getLong("opsWallet", -1)]?.takeIf { !it.archived }
    val from = move?.out?.walletId ?: source?.walletId ?: selected?.id
        ?: usable.firstOrNull { it.id == a.prefs.getLong("lastWallet", -1) }?.id ?: usable.firstOrNull()?.id ?: 0
    st.putLong("wallet", from)
    st.putLong("date", (if (id != 0L) source!!.date else today).toEpochDay())
    st.putString("note", source?.note ?: "")
    source?.person?.let { person ->
        val (x, c) = Debts.entered(book, source)
        st.putInt("kind", DEBT)
        st.putString("name", person)
        st.putBoolean("back", book.categories[source.categoryId]?.systemKey == Book.BACK_KEY)
        st.putString("entry", c.code)
        st.putString("expr", expression(x, c))
        return
    }
    fun put(key: String, x: Long, walletId: Long) =
        st.putString(key, expression(Math.abs(x), book.wallets[walletId]?.currency ?: book.mainCurrency()))
    if (move != null) {
        st.putInt("kind", MOVE)
        move.out?.let { put("expr", it.amount, it.walletId) }
        move.into?.let { put("expr2", it.amount, it.walletId); st.putLong("to", it.walletId) }
        move.fee?.let { put("fee", it.amount, it.walletId); st.putBoolean("more", true) }
        // сохранённая сумма зачисления не пересчитывается; у копии — по сегодняшнему курсу
        if (id != 0L) move.into?.let { st.putString("manual", book.currencyOf(it).code) }
        return
    }
    val orig = source?.orig
    if (source != null) {
        // правка помнит валюту ввода; копия без неё — как новая операция, следует за кошельком
        val entry = orig?.currency ?: book.currencyOf(source)
        if (orig != null || id != 0L) st.putString("entry", entry.code)
        st.putString("expr", expression(orig?.amount ?: Math.abs(source.amount), entry))
    }
    st.putLong("cat", source?.categoryId ?: 0)
    st.putLong("seenCat", st.getLong("cat"))
    st.putBoolean("excl", source?.excludeReport ?: false)
    st.putBoolean("more", source?.excludeReport ?: false)
    if (st.getInt("kind") < MOVE) st.putInt("kind", if (book.categories[st.getLong("cat")]?.kind == Kind.INCOME) 1 else 0)
}

fun formScreen(a: MainActivity, st: Bundle): Screen {
    initForm(a, st)
    return when (st.getInt("kind")) {
        MOVE -> TransferScreen(a, st)
        DEBT -> DebtFormScreen(a, st)
        else -> EditScreen(a, st)
    }
}

/** Общее для форм: переключатель, калькулятор, заметка, дата, ошибки. Всё введённое — в [st]. */
abstract class FormScreen(a: MainActivity, st: Bundle) : Screen(a, st) {
    protected val id get() = st.getLong("id")
    protected val wallet get() = book.wallets[st.getLong("wallet")]
    protected val date: LocalDate get() = LocalDate.ofEpochDay(st.getLong("date"))

    private class Amount(val row: View, val box: View, val value: TextView, val info: TextView)
    private val amounts = HashMap<String, Amount>()
    private val errors = HashMap<String, TextView>()
    private var save: TextView? = null
    private var padView: View? = null

    protected val walletCurrency get() = wallet?.currency ?: book.mainCurrency()
    /** Валюта суммы: выбранная или, пока не выбирали, валюта кошелька. */
    protected val entry get() = st.getString("entry")?.let(Currency::of) ?: walletCurrency

    /** Валюта поля суммы [key]. */
    protected open fun currency(key: String): Currency = entry
    /** Перерисовать суммы и доступность «Сохранить». */
    protected abstract fun refresh()
    /** Записать в базу; BookError показывается у поля [errorKey]. */
    protected abstract fun submit()
    protected open fun errorKey(message: String) = when {
        "курс" in message || "сумм" in message.lowercase() -> "amount"
        "кошел" in message.lowercase() -> "wallet"
        "категор" in message.lowercase() -> "category"
        "Дата" in message -> "date"
        else -> "other"
    }
    /** Что сделать после удачной записи. */
    protected open fun done() {
        a.prefs.edit().putLong("lastWallet", st.getLong("wallet")).apply()
        a.pop()
    }
    /** Поле заполнено программой: первая цифра заменяет предложенное. */
    protected open fun suggested(key: String) = false
    protected open fun typed(key: String) {}

    protected fun title(new: String, edit: String, vararg actions: View) = a.topBar(if (id == 0L) new else edit, { a.pop() }, *actions, close = true)

    protected fun card() = a.col().apply { background = a.shape(C.CARD, 6); setPadding(0, a.dp(2), 0, a.dp(2)) }

    // размеры строк сняты с образца экрана (411 dp по ширине)
    protected fun row(height: Int, icon: View, content: View, desc: String? = null, f: (() -> Unit)? = null): LinearLayout = a.row().apply {
        minimumHeight = a.dp(height)
        setPadding(a.dp(8), 0, a.dp(16), 0)
        addView(icon, lp(a.dp(40), WRAP).margins(a, r = 17))
        addView(content, lp(0, WRAP, 1f))
        if (f != null) {
            contentDescription = desc
            click { f() }
        }
    }

    protected fun center(d: Drawable) = a.image(d).apply { scaleType = ImageView.ScaleType.CENTER }

    protected fun error(key: String) = a.tv("", 13f, C.RED).also {
        it.setPadding(a.dp(65), 0, a.dp(16), a.dp(4))
        it.visibility = View.GONE
        it.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        errors[key] = it
    }

    /** Код валюты слева от суммы; с [pick] — кнопка выбора. */
    protected fun badge(c: Currency, pick: (() -> Unit)? = null): View = a.col().apply {
        gravity = Gravity.CENTER
        val chip = a.col().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            background = a.shape(C.PRESS, 6)
            setPadding(0, a.dp(2), 0, a.dp(2))
            addView(a.tv(c.code, 13f, if (pick == null) C.SUB else C.TEXT, true).apply { gravity = Gravity.CENTER; maxLines = 1 }, lp())
            if (pick != null) addView(a.image(IconDrawable("updown", C.GREEN, a.dp(14))), lp(a.dp(14), a.dp(14)))
        }
        addView(chip, lp())
        if (pick != null) {
            minimumHeight = a.dp(56)
            contentDescription = "Валюта суммы: ${c.code}. Выбрать"
            click(8, pick)
        }
    }

    /** Строка суммы, по нажатию открывает общий калькулятор; [label] — подпись над суммой. */
    protected fun amountRow(key: String, left: View, label: String? = null, size: Float = 34f): View {
        val value = a.tv("", size, bold = true).apply { gravity = Gravity.CENTER_VERTICAL; minHeight = a.dp(if (size > 30) 52 else 40) }
        val info = a.tv("", 13f, C.SUB).apply { accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }
        val box = a.col().apply {
            setPadding(a.dp(4), if (label == null) 0 else a.dp(4), a.dp(4), 0)
            label?.let { addView(a.tv(it, 13f, C.SUB)) }
            addView(value)
            addView(info, lp())
        }
        val row = row(68, left, box).apply { click { openPad(key) } }
        amounts[key] = Amount(row, box, value, info)
        return row
    }

    protected fun expr(key: String): String = st.getString(key, "")
    protected fun eval(key: String, signed: Boolean = false) = Calculator.eval(expr(key), currency(key).exp, signed)

    /** «= 15» под выражением или ошибка калькулятора; [bad] — красным. */
    protected class Info(val text: String, val bad: Boolean = false, val link: (() -> Unit)? = null)
    protected fun calcInfo(key: String, result: Calculator.Result = eval(key)): Info? = when (result) {
        is Calculator.Ok -> if (expr(key).any { it in "+−×÷" }) Info("= " + Money.show(result.units, currency(key))) else null
        is Calculator.Bad -> if (expr(key).isEmpty()) null else Info(Calculator.message(result.error, currency(key)), true)
    }

    protected fun show(key: String, label: String, color: Int, vararg info: Info?) {
        val v = amounts[key] ?: return
        val e = expr(key)
        v.value.text = e.ifEmpty { "0" }
        v.value.setTextColor(if (e.isEmpty()) C.GREEN else color)
        v.value.contentDescription = "$label ${e.ifEmpty { "не введена" }}"
        val lines = info.filterNotNull()
        v.info.text = lines.joinToString("\n") { it.text }
        v.info.visibility = if (lines.isEmpty()) View.GONE else View.VISIBLE
        v.info.setTextColor(if (lines.any { it.bad }) C.RED else C.SUB)
        val link = lines.firstNotNullOfOrNull { it.link }
        v.info.setOnClickListener(link?.let { f -> View.OnClickListener { f() } })
        v.info.isClickable = link != null
        v.info.minHeight = if (link != null) a.dp(48) else 0
    }

    protected fun noCurrency(c: Currency) = Info("Укажите курс ${c.code} →", true) { a.push("rates") }

    protected fun saveEnabled(ok: Boolean) {
        val button = save ?: return
        // серая, пока сохранить нельзя, зелёная — когда можно
        button.isEnabled = ok
        button.background = a.shape(if (ok) C.GREEN else C.PRESS, 24)
        button.setTextColor(if (ok) C.ON_GREEN else C.SUB)
    }

    protected fun noteRow(): View {
        val note = a.input(st.getString("note", ""), "Написать заметку", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_MULTI_LINE) { st.putString("note", it) }
        note.background = null
        note.setPadding(0, a.dp(8), 0, a.dp(8))
        note.setOnFocusChangeListener { _, has -> if (has) closePad() }
        return row(60, center(IconDrawable("note", C.TEXT, a.dp(22))), note)
    }

    /** «Добавить детали» и то, что под ними. */
    protected fun details(column: LinearLayout, content: () -> View) {
        if (st.getBoolean("more")) column.addView(content(), lp().margins(a, t = 12))
        else column.addView(a.link("ДОБАВИТЬ ДЕТАЛИ") { st.putBoolean("more", true); a.render() }.apply { contentDescription = "Добавить детали" }, lp().margins(a, t = 6))
    }

    /** Переключатель-пилюля: 34 dp в области касания 48 dp. Подписи уменьшаются, если не помещаются. */
    protected fun segments(names: List<String>, selected: Int, onSelect: (Int) -> Unit): View {
        val r = a.dp(17).toFloat()
        val box = a.row().apply { setPadding(a.dp(16), 0, a.dp(16), 0) }
        names.forEachIndexed { i, text ->
            val on = i == selected
            val left = if (i == 0) r else 0f
            val right = if (i == names.lastIndex) r else 0f
            val shape = GradientDrawable().apply {
                setColor(if (on) C.GREEN_DIM else C.CARD)
                setStroke(a.dp(1), 0xFF3A3A3E.toInt())
                cornerRadii = floatArrayOf(left, left, right, right, right, right, left, left)
            }
            box.addView(a.tv(text, 15f, C.TEXT, on).apply {
                gravity = Gravity.CENTER
                maxLines = 1
                setAutoSizeTextTypeUniformWithConfiguration(10, 15, 1, TypedValue.COMPLEX_UNIT_SP)
                background = InsetDrawable(shape, 0, a.dp(7), 0, a.dp(7))
                setPadding(a.dp(3), 0, a.dp(3), 0)
                isSelected = on
                click(17) { onSelect(i) }
            }, lp(0, a.dp(48), 1f))
        }
        return box
    }

    /** «Расход | Доход | Перевод | Долг». При правке расхода и дохода перевод и долг недоступны. */
    protected fun kindSegments(): View {
        val names = listOf("Расход", "Доход", "Перевод", "Долг").let { if (id == 0L) it else it.take(2) }
        return segments(names, st.getInt("kind")) { i ->
            st.putInt("kind", i)
            if (i >= MOVE || st.getString("pad") != "expr") st.remove("pad") // калькулятор суммы остаётся открытым
            if (i < MOVE) dropCategory(i)
            a.render()
        }
    }

    protected fun dropCategory(kind: Int) {
        if (book.categories[st.getLong("cat")]?.kind != (if (kind == 1) Kind.INCOME else Kind.EXPENSE)) {
            st.putLong("cat", 0); st.putLong("seenCat", 0)
        }
    }

    /** Вид операции следует за выбранной категорией; после выбора при пустой сумме открывается калькулятор. */
    protected fun syncCategory() {
        val c = book.categories[st.getLong("cat")] ?: return
        st.putInt("kind", if (c.kind == Kind.INCOME) 1 else 0)
        if (st.getLong("seenCat") != c.id) {
            st.putLong("seenCat", c.id)
            if (expr("expr").isEmpty()) st.putString("pad", "expr")
        }
    }

    protected fun walletRow(form: LinearLayout) {
        val w = wallet
        form.addView(row(52, center(IconDrawable("purse", C.TEXT, a.dp(24))), a.tv(w?.name ?: "Выберите кошелёк", 16f), "Кошелёк: ${w?.name ?: "не выбран"}") {
            a.sheet("Кошелёк", book.ordered().filter { !it.archived || it.id == w?.id }.map { x ->
                Item(x.name, walletIcon(x), x.currency.code, x.id == w?.id) { st.putLong("wallet", x.id); a.render() }
            })
        }, lp())
        form.addView(error("wallet"))
    }

    /** Сумма с выбором валюты; [pick] = false — валюта задана заранее. */
    protected fun moneyRow(form: LinearLayout, pick: Boolean = true) {
        form.addView(amountRow("expr", badge(entry, if (pick) ::chooseCurrency else null)), lp())
        form.addView(error("amount"))
    }

    protected fun categoryRow(form: LinearLayout, open: () -> Unit) {
        val cat = book.categories[st.getLong("cat")]
        form.addView(row(64, center(if (cat != null) catIcon(cat, 32) else CircleIcon("", 0xFFCCCCCC.toInt(), a.dp(32)).blank()),
            a.tv(cat?.name ?: "Выберите категорию", 22f, if (cat == null) C.SUB else C.TEXT),
            "Категория: ${cat?.name ?: "не выбрана"}", open), lp())
        form.addView(error("category"))
    }

    /** Строка «подпись над значением», по нажатию — выбор. */
    protected fun labelRow(icon: String, label: String, value: String, f: () -> Unit) =
        row(60, center(IconDrawable(icon, C.TEXT, a.dp(22))), a.col().apply {
            addView(a.tv(label, 13f, C.SUB))
            addView(a.tv(value, 16f))
        }, "$label: $value", f)

    private fun chooseCurrency() {
        val names = mapOf("EUR" to "Евро", "USD" to "Доллар", "KZT" to "Тенге", "CNY" to "Юань")
        val list = (Fx.CHOICE + walletCurrency + entry).distinct()
        a.sheet("Валюта суммы", list.map { c ->
            Item(listOfNotNull(names[c.code] ?: c.code, symbol(c).takeIf { it != c.code }).joinToString(" "), sub = c.code, checked = c == entry) {
                st.putString("entry", c.code); a.render()
            }
        })
    }

    /** Сколько запишется в кошелёк, если сумма в другой валюте (docs/math.md, 11.4). */
    protected fun converted(units: Long?): Info? {
        val from = entry
        val to = walletCurrency
        if (from == to) return null
        book.noRate(from, to)?.let { return noCurrency(it) }
        if (units == null) return null
        val old = book.txns[id]
        val saved = old?.orig?.takeIf { it.amount == units && it.currency == from && book.wallets[old.walletId]?.currency == to }
        val x = try {
            if (saved != null) Math.abs(old.amount) else Fx.convert(book, units, from, to)!!
        } catch (e: BookError) { return Info(e.message!!, true) }
        val rate = saved?.rate ?: Fx.shown(book, from, to)!!
        return Info("≈ ${Money.show(x, to, symbol = true)} по курсу ${rateText(from, to, rate)}")
    }

    protected fun excludeToggle(): View = a.toggle("Не учитывать в отчёте", st.getBoolean("excl")) { st.putBoolean("excl", it) }.apply {
        setBackgroundColor(C.CARD); setPadding(a.dp(16), 0, a.dp(16), 0)
    }

    private fun dateRow(): View = a.row().apply {
        fun setDate(d: LocalDate) { st.putLong("date", d.toEpochDay()); a.render() }
        minimumHeight = a.dp(56)
        setPadding(a.dp(8), 0, a.dp(2), 0)
        addView(center(IconDrawable("date", C.TEXT, a.dp(22))), lp(a.dp(40), WRAP).margins(a, r = 10))
        fun step(icon: String, desc: String, days: Long) = FrameLayout(a).apply {
            addView(View(a).apply { background = a.shape(C.PRESS, 16) }, FrameLayout.LayoutParams(a.dp(30), a.dp(30), Gravity.CENTER))
            addView(a.image(IconDrawable(icon, C.GREEN, a.dp(18))), FrameLayout.LayoutParams(a.dp(18), a.dp(18), Gravity.CENTER))
            contentDescription = desc
            click(24) { setDate(date.plusDays(days)) }
        }
        addView(step("left", "Предыдущий день", -1), lp(a.dp(48), a.dp(48)))
        addView(a.tv("${date.dow()}, ${date.slash()}", 16f, C.GREEN).apply {
            gravity = Gravity.CENTER
            minHeight = a.dp(48)
            background = InsetDrawable(a.shape(C.PRESS, 18), 0, a.dp(8), 0, a.dp(8))
            setPadding(a.dp(4), a.dp(6), a.dp(4), a.dp(6))
            contentDescription = "Дата: ${date.long()}. Открыть календарь"
            click(18) { a.pickDate(date, ::setDate) }
        }, lp(0, WRAP, 1f).margins(a, 4, 0, 4, 0))
        addView(step("right", "Следующий день", 1), lp(a.dp(48), a.dp(48)))
    }

    /** Экран формы: [form] — карточка (при [dated] сюда добавляются заметка и дата), [extra] — под ней. */
    protected fun layout(bar: View, form: LinearLayout, dated: Boolean = true, extra: (LinearLayout) -> Unit): View {
        val land = a.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        if (dated) {
            form.addView(noteRow(), lp())
            form.addView(dateRow(), lp())
            form.addView(error("date"))
        }
        val column = a.col().apply {
            setPadding(0, a.dp(12), 0, a.dp(8))
            addView(form, lp())
            extra(this)
            addView(error("other"))
        }
        val button = a.button("Сохранить") { save() }
        save = button
        val saveBar = a.col().apply {
            setBackgroundColor(C.CARD)
            setPadding(a.dp(21), a.dp(6), a.dp(21), a.dp(6))
            addView(button, lp())
        }
        val pad = keypad(land)
        padView = pad

        val root = a.col()
        root.addView(bar, lp())
        val content = scroll(column, limit = !land)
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

    protected fun openPad(key: String) {
        if (st.getString("pad") != key) st.putBoolean("fresh", suggested(key))
        st.putString("pad", key)
        a.getSystemService(android.view.inputmethod.InputMethodManager::class.java)?.hideSoftInputFromWindow(a.window.decorView.windowToken, 0)
        a.currentFocus?.clearFocus()
        showPad() // без перерисовки: иначе поле заметки потеряло бы фокус
    }

    protected fun closePad() {
        if (st.getString("pad") == null) return
        st.remove("pad")
        showPad()
        refresh()
    }

    private fun showPad() {
        val key = st.getString("pad")
        padView?.visibility = if (key != null) View.VISIBLE else View.GONE
        // при нескольких суммах видно, какую меняет калькулятор
        for ((k, v) in amounts) v.box.background = if (k == key && amounts.size > 1) a.shape(C.PRESS, 8) else null
        // калькулятор уменьшает область формы — сумма должна остаться на виду
        amounts[key]?.row?.let { r -> r.post { r.requestRectangleOnScreen(android.graphics.Rect(0, 0, r.width, r.height), true) } }
    }

    /** «Назад» сначала убирает калькулятор. */
    override fun onBack(): Boolean {
        if (st.getString("pad") == null) return false
        closePad()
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
        val key = st.getString("pad") ?: return
        if (k == "Готово") return closePad()
        var e = expr(key)
        if (st.getBoolean("fresh") && (k[0].isDigit() || k == ",")) e = ""
        st.putBoolean("fresh", false)
        val signs = "+−-×÷"
        when (k) {
            "C" -> e = ""
            "⌫" -> e = e.dropLast(1)
            "=" -> (Calculator.eval(e, currency(key).exp) as? Calculator.Ok)?.let { e = expression(it.units, currency(key)) }
            "+", "−", "×", "÷" -> if (e.isNotEmpty()) e = (if (e.last() in signs) e.dropLast(1) else e) + k
            "," -> { val number = e.takeLastWhile { it !in signs }; if (',' !in number && '.' !in number) e += if (number.isEmpty()) "0," else "," }
            else -> if (e.length + k.length <= 40) e += if (e.isEmpty() && k == "000") "0" else k
        }
        st.putString(key, e)
        typed(key)
        errors.values.forEach { it.visibility = View.GONE }
        refresh()
    }

    private fun save() {
        try {
            submit()
        } catch (e: BookError) {
            val m = e.message!!
            (errors[errorKey(m)] ?: errors.getValue("other")).apply { text = m; visibility = View.VISIBLE }
            return
        }
        done()
    }
}

/** Ввод и правка расхода и дохода. */
class EditScreen(a: MainActivity, st: Bundle) : FormScreen(a, st) {
    private val kind get() = if (st.getInt("kind") == 1) Kind.INCOME else Kind.EXPENSE

    override fun view(): View {
        syncCategory()
        val form = card()
        form.addView(kindSegments(), lp())
        walletRow(form)
        moneyRow(form)
        categoryRow(form) { a.push("cats") { putBoolean("pick", true); putInt("kind", st.getInt("kind")) } }
        return layout(title("Добавить операцию", "Изменить операцию"), form) { column ->
            details(column) { excludeToggle() }
        }
    }

    override fun refresh() {
        val result = eval("expr")
        val units = (result as? Calculator.Ok)?.units
        show("expr", "Сумма", if (kind == Kind.INCOME) C.BLUE else C.RED, calcInfo("expr", result), converted(units))
        saveEnabled(units != null && book.categories[st.getLong("cat")] != null && wallet != null)
    }

    override fun submit() {
        val units = (eval("expr") as? Calculator.Ok)?.units ?: throw BookError("Введите сумму")
        val w = st.getLong("wallet")
        val c = st.getLong("cat")
        val note = st.getString("note", "")
        val excl = st.getBoolean("excl")
        val entry = entry
        a.app.change {
            if (id == 0L) it.addTxn(w, c, units, date, note, excl, entry) else it.editTxn(id, w, c, units, date, note, excl, entry)
        }
    }
}

/** Первая из валют без курса. */
fun Book.noRate(vararg list: Currency): Currency? =
    list.firstOrNull { it != Fx.EUR && Fx.shown(this, it, Fx.EUR) == null }

/** «1 $ = 0.943756 €». */
fun rateText(from: Currency, to: Currency, rate: String) = "1 ${symbol(from)} = $rate ${symbol(to)}"
