package com.rassul.budget.ui

import android.app.Activity
import android.app.AlertDialog
import android.app.DatePickerDialog
import android.app.Dialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import java.time.LocalDate
import java.time.YearMonth

/** Цвета — из docs/design.md, одна тёмная тема. */
object C {
    const val BG = 0xFF000000.toInt()
    const val CARD = 0xFF1C1C1E.toInt()
    const val PRESS = 0xFF2C2C2E.toInt()
    const val NAV = 0xFF2A2A2C.toInt()
    const val TEXT = 0xFFFFFFFF.toInt()
    const val SUB = 0xFF9A9AA0.toInt()
    const val BLUE = 0xFF2A9FD6.toInt()
    const val RED = 0xFFF25B5B.toInt()
    const val GREEN = 0xFF2DB84B.toInt()
    const val GREEN_DIM = 0xFF1E2A22.toInt()
    /** Текст на зелёной кнопке: тёмный, белый не проходит по контрасту. */
    const val AMBER = 0xFFFFC857.toInt()
    const val ON_GREEN = 0xFF03150A.toInt()
}

const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()

fun lp(w: Int = MATCH, h: Int = WRAP, weight: Float = 0f) = LinearLayout.LayoutParams(w, h, weight)
fun LinearLayout.LayoutParams.margins(c: Context, l: Int = 0, t: Int = 0, r: Int = 0, b: Int = 0) =
    apply { setMargins(c.dp(l), c.dp(t), c.dp(r), c.dp(b)) }

fun Context.col() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
fun Context.row() = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }

fun Context.tv(text: CharSequence, sp: Float = 15.5f, color: Int = C.TEXT, bold: Boolean = false): TextView = TextView(this).also {
    it.text = text
    it.textSize = sp
    it.setTextColor(color)
    if (bold) it.typeface = Typeface.create(Typeface.DEFAULT, 600, false)
}

fun TextView.oneLine() = apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }

fun Context.shape(color: Int, radius: Int) = GradientDrawable().apply { setColor(color); cornerRadius = dp(radius).toFloat() }

fun Context.ripple(content: Drawable? = null, radius: Int = 0): RippleDrawable =
    RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), content, shape(Color.WHITE, radius))

fun <T : View> T.click(radius: Int = 0, f: () -> Unit): T = apply {
    if (background == null) background = context.ripple(null, radius) else foreground = context.ripple(null, radius)
    isFocusable = true
    setOnClickListener { f() }
}

fun Context.card(radius: Int = 14) = col().apply { background = shape(C.CARD, radius) }

fun Context.line(start: Int = 0, end: Int = 0): View = View(this).apply {
    setBackgroundColor(C.PRESS)
    layoutParams = lp(MATCH, maxOf(1, dp(1))).margins(context, start, 0, end, 0)
}

fun Context.space(h: Int): View = View(this).apply { layoutParams = lp(MATCH, dp(h)) }

fun Context.image(d: Drawable): ImageView = ImageView(this).apply {
    setImageDrawable(d)
    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
}

fun Context.iconBtn(icon: String, desc: String, tint: Int = C.TEXT, f: () -> Unit): ImageView =
    ImageView(this).also {
        it.setImageDrawable(IconDrawable(icon, tint, dp(24)))
        it.scaleType = ImageView.ScaleType.CENTER
        it.contentDescription = desc
        it.layoutParams = lp(dp(48), dp(48))
        it.click(24, f)
    }

/** Текстовая ссылка-кнопка с областью касания не меньше 48 dp. */
fun Context.link(text: String, color: Int = C.GREEN, f: () -> Unit): TextView = tv(text, 15f, color, true).also {
    it.gravity = Gravity.CENTER
    it.minHeight = dp(48)
    it.minWidth = dp(48)
    it.click(8, f)
}

fun Context.button(text: String, primary: Boolean = true, color: Int = C.GREEN, f: () -> Unit): TextView = tv(text, 16f, if (primary) C.ON_GREEN else color, true).also {
    it.gravity = Gravity.CENTER
    it.minHeight = dp(48)
    it.setPadding(dp(16), dp(10), dp(16), dp(10))
    it.background = shape(if (primary) color else C.GREEN_DIM, 24)
    it.click(24, f)
}

fun TextView.enable(on: Boolean) { isEnabled = on; alpha = if (on) 1f else 0.4f }

fun Context.topBar(title: String, back: (() -> Unit)?, vararg actions: View, close: Boolean = false): LinearLayout = row().apply {
    setBackgroundColor(C.CARD)
    minimumHeight = dp(56)
    setPadding(dp(4), 0, dp(4), 0)
    if (back != null) addView(iconBtn(if (close) "close" else "back", if (close) "Закрыть" else "Назад", f = back))
    addView(tv(title, 19f, bold = true).oneLine().apply { setPadding(dp(if (back == null) 12 else 8), 0, dp(8), 0); isAccessibilityHeading = true }, lp(0, WRAP, 1f))
    actions.forEach { addView(it) }
}

fun EditText.watch(f: (String) -> Unit) = addTextChangedListener(object : TextWatcher {
    override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
    override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
    override fun afterTextChanged(s: Editable) = f(s.toString())
})

fun Context.input(value: String, hint: String, type: Int, onChange: (String) -> Unit): EditText = EditText(this).also {
    it.inputType = type
    it.setText(value)
    it.hint = hint
    it.contentDescription = null
    it.textSize = 16f
    it.setTextColor(C.TEXT)
    it.setHintTextColor(C.SUB)
    it.backgroundTintList = ColorStateList.valueOf(C.SUB)
    it.minHeight = dp(48)
    it.watch(onChange)
}

fun Context.toggle(text: String, value: Boolean, onChange: (Boolean) -> Unit) = Switch(this).also {
    it.text = text
    it.textSize = 15.5f
    it.setTextColor(C.TEXT)
    it.minHeight = dp(56)
    val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
    it.thumbTintList = ColorStateList(states, intArrayOf(C.GREEN, 0xFFD0D0D4.toInt()))
    it.trackTintList = ColorStateList(states, intArrayOf(C.GREEN, 0xFF8A8A90.toInt()))
    it.isChecked = value
    it.setOnCheckedChangeListener { _, v -> onChange(v) }
}

/** Поле с подписью и местом для ошибки под ним. */
class Field(c: Context, label: String, value: String, type: Int, onChange: (String) -> Unit) {
    val view = c.col()
    val edit = c.input(value, "", type, onChange)
    private val err = c.tv("", 13f, C.RED)

    init {
        val name = c.tv(label, 13f, C.SUB)
        edit.id = View.generateViewId()
        name.labelFor = edit.id
        view.addView(name)
        view.addView(edit, lp())
        view.addView(err)
        error(null)
    }

    fun error(msg: String?) {
        err.text = msg ?: ""
        err.visibility = if (msg == null) View.GONE else View.VISIBLE
    }
}

/** [live] — выбор перекрашивается на месте, без перестройки экрана. */
fun Context.chips(options: List<String>, selected: Int, live: Boolean = false, onSelect: (Int) -> Unit): LinearLayout = row().apply {
    background = shape(C.PRESS, 10)
    setPadding(dp(3), dp(3), dp(3), dp(3))
    options.forEachIndexed { i, s ->
        addView(tv(s, 15f, if (i == selected) C.TEXT else C.SUB, i == selected).also {
            it.gravity = Gravity.CENTER
            it.minHeight = dp(42)
            it.background = shape(if (i == selected) 0xFF48484A.toInt() else 0, 8)
            it.isSelected = i == selected
            it.click(8) {
                if (live) for (k in 0 until childCount) (getChildAt(k) as TextView).let { t ->
                    val on = k == i
                    t.background = shape(if (on) 0xFF48484A.toInt() else 0, 8)
                    t.isSelected = on
                    t.setTextColor(if (on) C.TEXT else C.SUB)
                    t.typeface = Typeface.create(Typeface.DEFAULT, if (on) 600 else 400, false)
                }
                onSelect(i)
            }
        }, lp(0, MATCH, 1f))
    }
}

class Item(val text: String, val icon: Drawable? = null, val sub: String? = null, val checked: Boolean = false, val onClick: () -> Unit)

/** Список выбора снизу. */
fun Activity.sheet(title: String, items: List<Item>): Dialog {
    val d = Dialog(this)
    d.requestWindowFeature(Window.FEATURE_NO_TITLE)
    val box = col().apply {
        background = GradientDrawable().apply {
            setColor(C.CARD)
            val r = dp(18).toFloat()
            cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
        }
        setPadding(0, dp(12), 0, dp(12))
    }
    box.addView(tv(title, 18f, bold = true).apply { setPadding(dp(20), dp(6), dp(20), dp(10)) })
    val list = col()
    for (i in items) list.addView(row().apply {
        minimumHeight = dp(52)
        setPadding(dp(20), dp(6), dp(20), dp(6))
        i.icon?.let { addView(image(it), lp(WRAP, WRAP).margins(context, r = 16)) }
        addView(col().apply {
            addView(tv(i.text))
            i.sub?.let { addView(tv(it, 13f, C.SUB)) }
        }, lp(0, WRAP, 1f))
        if (i.checked) {
            addView(image(IconDrawable("check", C.GREEN, dp(24))))
            isSelected = true
        }
        click { d.dismiss(); i.onClick() }
    })
    box.addView(ScrollView(this).apply { addView(list) })
    d.setContentView(box)
    d.window!!.apply {
        setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        setGravity(Gravity.BOTTOM)
        decorView.setPadding(0, 0, 0, 0)
        setLayout(MATCH, WRAP)
    }
    d.show()
    return d
}

fun Activity.ask(title: String, message: String?, ok: String, onOk: () -> Unit) {
    AlertDialog.Builder(this).setTitle(title).setMessage(message).setNegativeButton("Отмена", null)
        .setPositiveButton(ok) { _, _ -> onOk() }.show()
}

fun Activity.pickDate(initial: LocalDate, onPick: (LocalDate) -> Unit) {
    val d = DatePickerDialog(this, { _, y, m, day -> onPick(LocalDate.of(y, m + 1, day)) }, initial.year, initial.monthValue - 1, initial.dayOfMonth)
    d.show()
}

// --- Даты и числительные по-русски ---
private val GEN = listOf("января", "февраля", "марта", "апреля", "мая", "июня", "июля", "августа", "сентября", "октября", "ноября", "декабря")
private val NOM = listOf("Январь", "Февраль", "Март", "Апрель", "Май", "Июнь", "Июль", "Август", "Сентябрь", "Октябрь", "Ноябрь", "Декабрь")
private val SHORT = listOf("янв.", "февр.", "март", "апр.", "май", "июнь", "июль", "авг.", "сент.", "окт.", "нояб.", "дек.")
private val DOW = listOf("понедельник", "вторник", "среда", "четверг", "пятница", "суббота", "воскресенье")

fun LocalDate.long(): String = "$dayOfMonth ${GEN[monthValue - 1]} $year"
fun LocalDate.weekday(today: LocalDate): String = when (this) {
    today -> "Сегодня"
    today.minusDays(1) -> "Вчера"
    else -> DOW[dayOfWeek.value - 1]
}
fun LocalDate.dow(): String = DOW[dayOfWeek.value - 1]
fun LocalDate.slash(): String = "%02d/%02d/%d".format(dayOfMonth, monthValue, year)
fun LocalDate.dm(): String = "%02d/%02d".format(dayOfMonth, monthValue)
fun YearMonth.short(): String = SHORT[monthValue - 1]
fun monthGenitive(d: LocalDate): String = GEN[d.monthValue - 1]
fun monthName(m: YearMonth): String = NOM[m.monthValue - 1]

fun plural(n: Int, one: String, few: String, many: String): String {
    val a = n % 100
    val b = n % 10
    return "$n " + when {
        a in 11..14 -> many
        b == 1 -> one
        b in 2..4 -> few
        else -> many
    }
}
fun ops(n: Int) = plural(n, "операция", "операции", "операций")
