package com.rassul.budget.ui

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.rassul.budget.MainActivity
import com.rassul.budget.core.ledger.Report
import com.rassul.budget.core.model.Kind
import com.rassul.budget.core.model.Wallet
import com.rassul.budget.core.money.Money
import com.rassul.budget.core.period.Period
import kotlin.math.cos
import kotlin.math.sin

/** Общая шапка отчётов: назад, название или кошелёк, вид периода, вкладки. */
abstract class ReportBase(a: MainActivity, st: Bundle) : PeriodScreen(a, st) {
    protected val wallet: Wallet? by lazy { opsWallet() }
    protected val cur by lazy { wallet?.currency ?: book.mainCurrency() }
    private val first by lazy { firstDate(wallet) }
    protected fun data(p: Period) = Report.build(book.view(wallet?.id), wallet?.id, p, today, cur.exp)

    protected fun money(x: Long, symbol: Boolean = false) = Money.show(x, cur, symbol)
    protected fun next(name: String, fill: Bundle.() -> Unit = {}) = a.push(name) { putInt("tab", tab); fill() }

    protected fun frame(title: String?, body: (Int, Period) -> LinearLayout): View {
        val calendar = a.iconBtn("date", "Вид периода: ${periodName(type)}") { choosePeriod() }
        val bar = if (title != null) a.topBar(title, { a.pop() }, calendar) else FrameLayout(a).apply {
            minimumHeight = a.dp(60)
            addView(pill(wallet), FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER))
            addView(a.iconBtn("back", "Назад") { a.pop() }, FrameLayout.LayoutParams(a.dp(48), a.dp(48), Gravity.START or Gravity.CENTER_VERTICAL))
            addView(calendar, FrameLayout.LayoutParams(a.dp(48), a.dp(48), Gravity.END or Gravity.CENTER_VERTICAL))
        }
        return periods(bar, wallet, first, balance = title == null) { k, state -> scroll(body(k, period(first, k)), state = state) }
    }

    protected fun empty(text: String) = a.tv(text, 15f, C.SUB).apply { gravity = Gravity.CENTER; setPadding(a.dp(16), a.dp(28), a.dp(16), a.dp(28)) }
}

class ReportScreen(a: MainActivity, st: Bundle) : ReportBase(a, st) {
    override fun view(): View = frame(null) { k, period ->
        val data = data(period)
        val c = a.col().apply { setPadding(a.dp(14), underJump(k, 18), a.dp(14), a.dp(24)) }
        fun pair(name: String, value: Long) = c.addView(a.row().apply {
            addView(a.tv(name, 15f, C.SUB), lp(0, WRAP, 1f))
            addView(a.tv(money(value), 17f))
            setPadding(0, 0, a.dp(4), 0)
        }, lp())
        pair("Начальный остаток", data.opening)
        pair("Конечный баланс", data.closing)
        if (data.outside != 0L) pair("Не вошло в отчёт", data.outside)
        c.addView(profit(data), lp().margins(a, t = 18))
        c.addView(categories(data), lp().margins(a, t = 14))
        c
    }

    private fun profit(data: Report.Data): View = a.card().apply {
        setPadding(a.dp(14), a.dp(6), a.dp(14), a.dp(20))
        addView(a.row().apply {
            addView(a.tv("Чистая прибыль", 18f, bold = true).apply { isAccessibilityHeading = true }, lp(0, WRAP, 1f))
            addView(a.link("Подробнее") { next("profit") })
        }, lp())
        val p = data.profit
        addView(a.tv((if (p > 0) "+ " else "") + money(p), 16f, if (p < 0) C.RED else C.GREEN, true), lp())
        val max = maxOf(data.income, data.expense)
        for ((name, x, color) in listOf(Triple("Доход", data.income, C.BLUE), Triple("Расход", data.expense, C.RED))) {
            addView(a.tv(money(x), 16f, color), lp().margins(a, t = 16, b = 4))
            addView(HBar(a, name, if (max == 0L) 0f else (x.toDouble() / max).toFloat(), color), lp(MATCH, WRAP))
        }
    }

    private fun categories(data: Report.Data): View = a.card().apply {
        setPadding(a.dp(14), a.dp(14), a.dp(14), a.dp(4))
        addView(a.tv("Отчёт по категориям", 16f, bold = true).apply { isAccessibilityHeading = true }, lp())
        val kinds = listOf(Triple(Kind.INCOME, data.incomePie, C.BLUE), Triple(Kind.EXPENSE, data.expensePie, C.RED))
        addView(a.row().apply {
            kinds.forEachIndexed { i, (kind, pie, color) ->
                addView(a.row().apply {
                    background = a.shape(C.PRESS, 12)
                    setPadding(a.dp(14), a.dp(8), a.dp(6), a.dp(8))
                    addView(a.col().apply {
                        addView(a.tv(if (kind == Kind.INCOME) "Доход" else "Расход", 15f, C.SUB))
                        addView(a.tv(money(pie.total), 16f, color, true).oneLine())
                    }, lp(0, WRAP, 1f))
                    addView(a.image(IconDrawable("right", C.SUB, a.dp(20))))
                    click(12) { next("catreport") { putInt("kind", i) } }
                }, lp(0, WRAP, 1f).margins(a, l = if (i == 0) 0 else 7, r = if (i == 0) 7 else 0))
            }
        }, lp().margins(a, t = 22))
        addView(a.row().apply {
            kinds.forEachIndexed { i, (kind, pie, _) ->
                addView(PieView(a, this@ReportScreen, pie, if (kind == Kind.INCOME) "Доход" else "Расход").click(12) { next("catreport") { putInt("kind", i) } }, lp(0, a.dp(210), 1f))
            }
        }, lp().margins(a, t = 6))
        addView(a.line(), lp(MATCH, maxOf(1, a.dp(1))))
        addView(a.row().apply {
            minimumHeight = a.dp(52)
            addView(a.image(IconDrawable("box", C.GREEN, a.dp(22))), lp(WRAP, WRAP).margins(a, r = 14))
            addView(a.tv("Посмотреть отчёт по категориям", 15.5f, C.GREEN), lp(0, WRAP, 1f))
            addView(a.image(IconDrawable("right", C.GREEN, a.dp(20))))
            click(8) { next("catreport") { putInt("kind", 1) } }
        }, lp())
    }
}

/** «Подробнее»: столбцы дохода и расхода по отрезкам периода. */
class ProfitScreen(a: MainActivity, st: Bundle) : ReportBase(a, st) {
    private fun name(b: Report.Bucket) = when {
        b.from == b.to -> b.from.dm()
        b.from.monthValue == 1 && b.to.monthValue == 12 && b.from.year == b.to.year -> "${b.from.year}"
        b.from.monthValue == b.to.monthValue && b.to.dayOfMonth - b.from.dayOfMonth > 6 -> "%02d/%d".format(b.from.monthValue, b.from.year)
        else -> "${b.from.dm()} - ${b.to.dm()}"
    }

    override fun view(): View = frame("Обзор") { _, period ->
        val data = data(period)
        val c = a.col().apply { setBackgroundColor(C.CARD); setPadding(0, a.dp(28), 0, a.dp(24)) }
        c.addView(a.tv("Чистая прибыль", 15.5f, C.SUB).apply { setPadding(a.dp(15), 0, a.dp(15), 0) })
        c.addView(a.tv(money(data.profit), 17f, bold = true).apply { setPadding(a.dp(15), 0, a.dp(15), 0) })
        val list = data.buckets
        if (data.ticks.isEmpty()) c.addView(empty("За этот период доходов и расходов нет"), lp())
        else c.addView(ProfitChart(a, list, list.map(::name), data.ticks, money(0, true).substringBefore("0")), lp(MATCH, a.dp(212)).margins(a, t = 14))
        for (b in list) {
            c.addView(a.line())
            c.addView(a.row().apply {
                gravity = Gravity.TOP
                setPadding(a.dp(15), a.dp(9), a.dp(18), a.dp(9))
                addView(a.tv(name(b), 15.5f, C.SUB), lp(0, WRAP, 1f))
                addView(a.col().apply {
                    for ((x, color) in listOf(b.income to C.BLUE, b.expense to C.RED, b.profit to C.TEXT)) addView(a.tv(money(x), 15.5f, color, true).apply { gravity = Gravity.END }, lp())
                }, lp(WRAP, WRAP))
                contentDescription = "${name(b)}: доход ${money(b.income)}, расход ${money(b.expense)}, прибыль ${money(b.profit)}"
            }, lp())
        }
        c
    }
}

/** Все категории за период с долями; нажатие открывает операции. */
class CategoryReportScreen(a: MainActivity, st: Bundle) : ReportBase(a, st) {
    override fun view(): View = frame("Отчёт по категориям") { k, period ->
        val data = data(period)
        val c = a.col().apply { setBackgroundColor(C.CARD); setPadding(a.dp(14), underJump(k, 14), a.dp(14), a.dp(24)) }
        if (!st.containsKey("kind")) st.putInt("kind", 1)
        val kind = if (st.getInt("kind") == 0) Kind.INCOME else Kind.EXPENSE
        c.addView(a.chips(listOf("Доход", "Расход"), st.getInt("kind")) { st.putInt("kind", it); a.render() }, lp())
        val pie = if (kind == Kind.INCOME) data.incomePie else data.expensePie
        val color = if (kind == Kind.INCOME) C.BLUE else C.RED
        c.addView(a.tv(money(pie.total, true), 20f, color, true).apply { gravity = Gravity.CENTER }, lp().margins(a, t = 14))
        if (pie.total == 0L) c.addView(empty(if (kind == Kind.INCOME) "Доходов за период нет" else "Расходов за период нет"), lp())
        else {
            c.addView(PieView(a, this, pie, if (kind == Kind.INCOME) "Доход" else "Расход"), lp(MATCH, a.dp(230)))
            for (s in Report.pie(book, Report.operations(book.view(wallet?.id), wallet?.id, period, kind, today), Int.MAX_VALUE).slices) {
                val cat = book.categories[s.categoryId]
                c.addView(a.row().apply {
                    minimumHeight = a.dp(58)
                    addView(a.image(catIcon(cat)), lp(WRAP, WRAP).margins(a, r = 17))
                    addView(a.col().apply {
                        addView(a.tv(cat?.name ?: "?").oneLine())
                        addView(a.tv(s.percent, 13f, C.SUB))
                    }, lp(0, WRAP, 1f))
                    addView(a.tv(money(s.amount), 16f, color))
                    click(8) { openCategory(s.categoryId!!, kind, period, wallet) }
                }, lp())
            }
        }
        c
    }
}

/** Полоса с подписью внутри; подпись видна и у короткой полосы. */
private class HBar(a: MainActivity, val name: String, val part: Float, val color: Int) : View(a) {
    private val d = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 13f * d * resources.configuration.fontScale }
    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(MeasureSpec.getSize(w), (paint.textSize * 1.4f).toInt())
    override fun onDraw(c: Canvas) {
        paint.color = color
        c.drawRoundRect(0f, 0f, width * part, height.toFloat(), 3 * d, 3 * d, paint)
        paint.color = C.TEXT
        c.drawText(name, 7 * d, height / 2f - (paint.ascent() + paint.descent()) / 2, paint)
    }
}

private val PIE = listOf(0xFF2F5268, 0xFF36C6A8, 0xFF12A5EC, 0xFFF2C12E, 0xFFF8492F, 0xFFF79068).map { it.toInt() }

/** Кольцо с выносками: значок категории и доля. Дуги — из точных сумм (docs/math.md, 10.2). */
private class PieView(val a: MainActivity, val s: Screen, val pie: Report.Pie, name: String) : View(a) {
    private val d = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = C.SUB; textAlign = Paint.Align.CENTER; textSize = 11.5f * d * minOf(resources.configuration.fontScale, 1.2f) }

    init {
        contentDescription = "$name по категориям: " + if (pie.slices.isEmpty()) "нет" else pie.slices.joinToString { "${s.book.categories[it.categoryId]?.name ?: "Остальное"} ${it.percent}" }
    }

    override fun onDraw(c: Canvas) {
        val cx = width / 2f; val cy = height / 2f
        val r = minOf(width, height) * 0.19f
        if (pie.total == 0L) {
            paint.style = Paint.Style.STROKE; paint.strokeWidth = r * 0.5f; paint.color = C.PRESS
            c.drawCircle(cx, cy, r * 0.75f, paint)
            c.drawText("Нет операций", cx, cy + r * 1.6f, text)
            return
        }
        var start = -90f
        // углы середин; соседние выноски раздвигаются, чтобы значки не налезали друг на друга
        val mids = ArrayList<Float>()
        pie.slices.forEachIndexed { i, sl ->
            val sweep = (360.0 * sl.amount / pie.total).toFloat()
            paint.style = Paint.Style.STROKE
            paint.color = PIE[i % PIE.size]
            paint.strokeWidth = r * 0.5f
            c.drawArc(RectF(cx - r * 0.75f, cy - r * 0.75f, cx + r * 0.75f, cy + r * 0.75f), start, sweep, false, paint)
            paint.color = 0x40000000
            paint.strokeWidth = r * 0.17f
            c.drawArc(RectF(cx - r * 0.585f, cy - r * 0.585f, cx + r * 0.585f, cy + r * 0.585f), start, sweep, false, paint)
            mids += start + sweep / 2
            start += sweep
        }
        val far = r * 1.72f; val size = 20 * d
        val gap = Math.toDegrees((size * 1.25f / far).toDouble()).toFloat()
        val place = spread(mids, gap)
        pie.slices.forEachIndexed { i, sl ->
            val m = Math.toRadians(mids[i].toDouble()); val p = Math.toRadians(place[i].toDouble())
            val x = cx + far * cos(p).toFloat(); val y = cy + far * sin(p).toFloat()
            paint.color = C.GREEN; paint.strokeWidth = d
            c.drawLine(cx + r * cos(m).toFloat(), cy + r * sin(m).toFloat(), x, y, paint)
            val icon = if (sl.categoryId == null) CircleIcon("other", 0xFF8A7A3A.toInt(), size.toInt()) else s.catIcon(s.book.categories[sl.categoryId], 20)
            c.save(); c.translate(x - size / 2, y - size / 2); icon.draw(c); c.restore()
            val t = far + size * 1.12f
            val half = text.measureText(sl.percent) / 2
            val tx = cx + t * cos(p).toFloat()
            // сбоку места нет — подпись под значком
            if (tx - half < 0 || tx + half > width || Math.abs(tx - x) < half + size / 2 && Math.abs(sin(p)) < 0.5) c.drawText(sl.percent, x, y + size * 0.6f + text.textSize, text)
            else c.drawText(sl.percent, tx, cy + t * sin(p).toFloat() + text.textSize * 0.35f, text)
        }
    }

    /** Раздвигает углы до [gap] по кругу, сохраняя порядок. */
    private fun spread(src: List<Float>, gap: Float): FloatArray {
        val x = src.toFloatArray()
        if (x.size < 2) return x
        repeat(60) {
            for (i in x.indices) {
                val j = (i + 1) % x.size
                val dist = x[j] + (if (j == 0) 360f else 0f) - x[i]
                if (dist < gap) { val m = (gap - dist) / 2; x[i] -= m; x[j] += m }
            }
        }
        return x
    }
}

/** Доход вверх, расход вниз. Шкала и суммы готовы в Report. */
private class ProfitChart(a: MainActivity, val list: List<Report.Bucket>, val names: List<String>, val ticks: List<Report.Tick>, val sign: String) : View(a) {
    private val d = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = C.SUB; textAlign = Paint.Align.RIGHT; textSize = 10.5f * d * minOf(resources.configuration.fontScale, 1.2f) }
    init { contentDescription = "Столбцы дохода и расхода; суммы — в списке ниже" }

    override fun onDraw(c: Canvas) {
        val left = 16 * d + ticks.maxOf { text.measureText(sign + it.label) } + 6 * d; val right = width - 28 * d
        val top = 12 * d; val bottom = height - text.textSize * 5.2f
        val up = maxOf(list.maxOf { it.income }, 0L).toDouble(); val down = maxOf(list.maxOf { it.expense }, 0L).toDouble()
        fun y(v: Double) = (top + (bottom - top) * (up - v) / (up + down)).toFloat()
        for (t in ticks) {
            paint.color = 0xFF6A6A6E.toInt()
            c.drawRect(left, y(t.value.toDouble()), right, y(t.value.toDouble()) + d * 0.7f, paint)
            c.drawText(sign + t.label, left - 6 * d, y(t.value.toDouble()) + text.textSize * 0.35f, text)
        }
        val step = (right - left) / list.size; val w = minOf(step * 0.85f, 64 * d)
        val every = Math.ceil((text.textSize * 1.3f / step).toDouble()).toInt().coerceAtLeast(1)
        list.forEachIndexed { i, b ->
            val x = left + step * (i + 0.5f)
            paint.color = C.BLUE; c.drawRect(x - w / 2, y(b.income.toDouble()), x + w / 2, y(0.0), paint)
            paint.color = C.RED; c.drawRect(x - w / 2, y(0.0), x + w / 2, y(-b.expense.toDouble()), paint)
            if (i % every == 0) { c.save(); c.rotate(-40f, x, bottom + 14 * d); c.drawText(names[i], x + 14 * d, bottom + 14 * d, text); c.restore() }
        }
    }
}
