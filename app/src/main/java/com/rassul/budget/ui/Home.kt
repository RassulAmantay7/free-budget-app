package com.rassul.budget.ui

import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.os.Bundle
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.LinearLayout
import com.rassul.budget.MainActivity
import com.rassul.budget.core.ledger.Ledger
import com.rassul.budget.core.ledger.Overview
import com.rassul.budget.core.model.Kind
import com.rassul.budget.core.money.Currency
import com.rassul.budget.core.money.Money
import com.rassul.budget.core.period.Period
import com.rassul.budget.core.period.PeriodType

private const val HIDDEN = "••••"

class HomeScreen(a: MainActivity, st: Bundle) : Screen(a, st) {
    private val hide get() = a.prefs.getBoolean("hide", false)
    private val cur by lazy { book.mainCurrency() }

    private fun money(x: Long, symbol: Boolean = false) = if (hide) HIDDEN else Money.show(x, cur, symbol = symbol)

    /** Отчёт по всем кошелькам за текущий месяц. */
    private fun openMonthReport(screen: String) {
        a.prefs.edit().putLong("opsWallet", -1).putString("opsType", if (screen == "catreport" && st.getInt("week") == 1) "WEEK" else "MONTH").apply()
        a.push(screen)
    }

    override fun view(): View {
        val c = a.col().apply { setPadding(a.dp(14), a.dp(6), a.dp(14), a.dp(24)) }
        header(c)
        notices(c)
        walletsCard(c)
        section(c, "Отчёт за этот месяц", "Отчёты") { openMonthReport("report") }
        report(c)
        top(c)
        recent(c)
        return scroll(c)
    }

    private fun header(c: LinearLayout) {
        val total = totalBalance()
        val line = a.row()
        val left = a.col()
        left.addView(a.row().apply {
            addView(a.tv(money(total, true), 26f, bold = true).apply { contentDescription = if (hide) "Сумма скрыта" else "Общий баланс $text" })
            addView(a.iconBtn(if (hide) "eyeoff" else "eye", if (hide) "Показать суммы" else "Скрыть суммы") {
                a.prefs.edit().putBoolean("hide", !hide).apply()
                a.render()
            })
        })
        left.addView(a.tv("Общий баланс", 14f, C.SUB))
        line.addView(left, lp(0, WRAP, 1f))
        line.addView(a.iconBtn("search", "Поиск") { a.tab("ops"); a.push("search") })
        val note = missingNote()
        val counted = countedNote()
        c.addView(line, lp().margins(a, 4, 0, 0, if (note == null && counted == null) 18 else 0))
        counted?.let {
            c.addView(a.link(it, C.SUB) { a.tab("wallets") }.apply { gravity = Gravity.CENTER_VERTICAL },
                lp(WRAP, WRAP).margins(a, 4, 0, 0, if (note == null) 4 else 0))
        }
        note?.let { c.addView(it, lp().margins(a, 4, 0, 0, 10)) }
    }

    /** Наступившие напоминания и предупреждения; без них карточки нет. */
    private fun notices(c: LinearLayout) {
        val list = a.app.notices.list(hide = hide)
        if (list.isEmpty()) return
        a.app.notices.shown(list)
        val card = a.card()
        card.addView(a.row().apply {
            setPadding(a.dp(14), 0, a.dp(8), 0)
            addView(a.tv("Напоминания", 17f, bold = true).apply { isAccessibilityHeading = true }, lp(0, WRAP, 1f))
            addView(a.link("Настроить") { a.push("reminders") }.apply { setPadding(a.dp(6), 0, a.dp(6), 0) })
        }, lp())
        for (n in list) {
            card.addView(a.line(14))
            card.addView(a.row().apply {
                minimumHeight = a.dp(60)
                setPadding(a.dp(16), a.dp(8), a.dp(8), a.dp(8))
                addView(a.col().apply {
                    addView(a.tv(n.title, 15.5f, bold = true).apply { maxLines = 3; ellipsize = android.text.TextUtils.TruncateAt.END })
                    addView(a.tv(n.text, 14f, if (n.key == "copy") C.AMBER else C.SUB))
                }, lp(0, WRAP, 1f))
                if (n.key != "copy") addView(a.link("Готово") { a.app.notices.done(n); a.render() }.apply {
                    setPadding(a.dp(8), 0, a.dp(8), 0); contentDescription = "Готово: ${n.title}"
                })
                click(14) { a.push(n.route) { putLong("id", n.id) } }
            }, lp())
        }
        c.addView(card, lp().margins(a, b = 12))
    }

    private fun section(c: LinearLayout, title: String, link: String? = null, f: () -> Unit = {}) {
        c.addView(a.row().apply {
            addView(a.tv(title, 15f, C.SUB, true).apply { isAccessibilityHeading = true; setPadding(0, 0, a.dp(8), 0) }, lp(0, WRAP, 1f))
            if (link != null) addView(a.link(link, f = f))
        }, lp().margins(a, 0, 10, 0, 2).apply { height = WRAP })
        if (link == null) (c.getChildAt(c.childCount - 1) as LinearLayout).minimumHeight = a.dp(40)
    }

    private fun walletsCard(c: LinearLayout) {
        val card = a.card()
        card.addView(a.row().apply {
            setPadding(a.dp(14), 0, a.dp(8), 0)
            addView(a.tv("Мои кошельки", 17f, bold = true), lp(0, WRAP, 1f))
            addView(a.link("Посмотреть все") { a.tab("wallets") }.apply { setPadding(a.dp(6), 0, a.dp(6), 0) })
        }, lp())
        card.addView(a.line(14))
        val list = book.ordered().filter { !it.archived }.take(3)
        if (list.isEmpty()) card.addView(a.tv("Все кошельки в архиве", 14f, C.SUB).apply { setPadding(a.dp(14), a.dp(16), a.dp(14), a.dp(16)) })
        for (w in list) card.addView(a.row().apply {
            minimumHeight = a.dp(60)
            setPadding(a.dp(16), a.dp(8), a.dp(16), a.dp(8))
            addView(a.image(walletIcon(w)), lp(WRAP, WRAP).margins(a, r = 13))
            addView(a.tv(w.name, 15.5f, bold = true).oneLine(), lp(0, WRAP, 1f))
            addView(a.tv(if (hide) HIDDEN else Money.show(totalBalance(w.id), w.currency, symbol = true), 15.5f, bold = true))
            click(14) { a.prefs.edit().putLong("opsWallet", w.id).apply(); a.tab("ops") }
        }, lp())
        c.addView(card, lp())
    }

    // считаются один раз на снимок: экран перестраивается при любом изменении данных
    private val trend by lazy { Overview.trend(book.view(null), null, today, cur.exp) }
    private val tops = HashMap<PeriodType, Overview.Top>()

    /** Карточка отчёта: вкладки, стрелки и точки остаются на месте, меняется только содержимое. */
    private fun report(c: LinearLayout) {
        val card = a.card().apply { setPadding(a.dp(14), a.dp(6), a.dp(14), a.dp(4)) }
        val middle = a.col()
        val tabs = a.row()
        val lines = ArrayList<View>()
        val title = a.tv("", 16f, C.GREEN).apply { gravity = Gravity.CENTER }
        val dots = List(2) { View(a) }
        lateinit var prev: View
        lateinit var next: View

        lateinit var update: () -> Unit
        val flip: (Int) -> Unit = { p -> if (p in 0..1 && p != st.getInt("page")) { st.putInt("page", p); update() } }
        update = {
            val kind = st.getInt("kind")
            val page = st.getInt("page")
            for (i in 0..1) {
                val on = i == kind
                tabs.getChildAt(i).isSelected = on
                lines[i].setBackgroundColor(if (on) (if (i == 0) C.RED else C.BLUE) else C.SUB)
                lines[i].layoutParams = lines[i].layoutParams.apply { height = a.dp(if (on) 2 else 1) }
                dots[i].background = a.shape(if (i == page) C.TEXT else 0xFF66666A.toInt(), 4)
            }
            prev.alpha = if (page == 0) 0.4f else 1f
            next.alpha = if (page == 1) 0.4f else 1f
            title.text = if (page == 0) "Динамика за месяц" else "Сравнение с прошлым месяцем"
            // высота не уменьшается — страница под карточкой не прыгает
            middle.minimumHeight = maxOf(middle.minimumHeight, middle.height)
            middle.removeAllViews()
            chart(middle, kind == 0, page, flip)
        }

        for ((i, pair) in listOf("Всего потрачено" to trend.expense, "Всего получено" to trend.income).withIndex()) {
            tabs.addView(a.col().apply {
                gravity = Gravity.CENTER_HORIZONTAL
                addView(a.tv(pair.first, 15f, C.SUB).apply { gravity = Gravity.CENTER; setPadding(0, a.dp(8), 0, 0) })
                addView(a.tv(money(pair.second.current.last()), 17f, if (i == 0) C.RED else C.BLUE, true).apply { gravity = Gravity.CENTER; setPadding(0, 0, 0, a.dp(8)) })
                addView(View(a).also { lines.add(it) }, lp(MATCH, a.dp(1)))
                click { st.putInt("kind", i); update() }
            }, lp(0, MATCH, 1f))
        }
        card.addView(tabs, lp())
        card.addView(middle, lp())
        card.addView(a.row().apply {
            prev = a.iconBtn("left", "Предыдущий график", C.GREEN) { flip(0) }
            next = a.iconBtn("right", "Следующий график", C.GREEN) { flip(1) }
            addView(prev)
            addView(title, lp(0, WRAP, 1f))
            addView(next)
        }, lp())
        card.addView(a.row().apply {
            gravity = Gravity.CENTER
            dots.forEach { addView(it, lp(a.dp(7), a.dp(7)).margins(a, 5, 0, 5, 0)) }
            setPadding(0, 0, 0, a.dp(10))
        }, lp())
        update()
        c.addView(card, lp())
    }

    private fun chart(card: LinearLayout, expense: Boolean, page: Int, flip: (Int) -> Unit) {
        val color = if (expense) C.RED else C.BLUE
        val line = if (expense) trend.expense else trend.income
        if (page == 0) {
            val scale = line.scale
            if (scale == null) card.addView(a.tv("Операций за месяц нет", 15f, C.SUB).apply { gravity = Gravity.CENTER }, lp(MATCH, a.dp(190)))
            else {
                card.addView(TrendChart(a, trend.month.atDay(1), line, scale, color, cur, hide, st, today.dayOfMonth, flip), lp(MATCH, a.dp(210)))
                val wide = a.resources.configuration.run { fontScale <= 1.05f && screenWidthDp >= 390 }
                val legend = if (wide) a.row().apply { gravity = Gravity.CENTER } else a.col().apply { gravity = Gravity.CENTER_HORIZONTAL }
                fun key(col: Int, text: String) = a.row().apply {
                    gravity = Gravity.CENTER
                    addView(View(a).apply { background = a.shape(col, 6) }, lp(a.dp(11), a.dp(11)).margins(a, 8, 0, 6, 0))
                    addView(a.tv(text, 13f, C.SUB))
                }
                legend.addView(key(color, "Этот месяц"), lp(WRAP, WRAP))
                if (line.average != null) legend.addView(key(C.SUB, when (trend.months) {
                    1 -> "Среднее за прошлый месяц"
                    else -> "Среднее за ${trend.months} прошлых месяца"
                }), lp(WRAP, WRAP))
                card.addView(legend, lp().margins(a, t = 4))
            }
        } else {
            val month = Period.of(PeriodType.MONTH, today)
            val values = listOf(month.shift(-1)!!, month).map { p ->
                Ledger.history(book.view(null), null, p, today).let { if (expense) it.expense else it.income }
            }
            card.addView(Bars(a, values, listOf("Прошлый месяц", "Этот месяц"), values.map { money(it) }, color, flip), lp(MATCH, a.dp(230)))
        }
    }

    private fun top(c: LinearLayout) {
        section(c, "Наибольшие расходы", "Подробнее") { openMonthReport("catreport") }
        val card = a.card().apply { setPadding(a.dp(14), a.dp(14), a.dp(14), a.dp(8)) }
        val list = a.col()
        fun fill() {
            val type = if (st.getInt("week") == 0) PeriodType.MONTH else PeriodType.WEEK
            val top = tops.getOrPut(type) { Overview.top(book.view(null), null, type, today) }
            list.minimumHeight = maxOf(list.minimumHeight, list.height)
            list.removeAllViews()
            if (top.items.isEmpty()) list.addView(a.tv("Расходов за период нет", 15f, C.SUB).apply { gravity = Gravity.CENTER; setPadding(0, a.dp(20), 0, a.dp(20)) }, lp())
            for (i in top.items) {
                val cat = book.categories[i.categoryId]
                list.addView(a.row().apply {
                    minimumHeight = a.dp(58)
                    addView(a.image(catIcon(cat)), lp(WRAP, WRAP).margins(a, r = 17))
                    addView(a.col().apply {
                        addView(a.tv(cat?.name ?: "?").oneLine())
                        addView(a.tv(money(i.amount, true), 13f, C.SUB))
                    }, lp(0, WRAP, 1f))
                    addView(a.tv(i.percent, 16f, C.RED))
                    click(8) { openCategory(i.categoryId, Kind.EXPENSE, Period.of(type, today), null) }
                }, lp())
            }
        }
        card.addView(a.chips(listOf("Неделя", "Месяц"), if (st.getInt("week") == 0) 1 else 0, live = true) { st.putInt("week", 1 - it); fill() }, lp().margins(a, b = 8))
        card.addView(list, lp())
        fill()
        c.addView(card, lp())
    }

    private fun recent(c: LinearLayout) {
        section(c, "Недавние операции", "Посмотреть все") { a.tab("ops") }
        val card = a.card().apply { setPadding(a.dp(14), a.dp(8), a.dp(14), a.dp(8)) }
        val v = book.view(null)
        val ids = Ledger.scope(v, null).mapTo(HashSet()) { it.id }
        val list = v.txns.values.asSequence().filter { it.walletId in ids && it.date <= today }.sortedWith(Overview.NEWEST).take(3).toList()
        if (list.isEmpty()) card.addView(a.tv("Операций пока нет. Нажмите «+», чтобы добавить первую.", 15f, C.SUB).apply {
            gravity = Gravity.CENTER; setPadding(0, a.dp(20), 0, a.dp(20))
        }, lp())
        for (t in list) {
            val cat = book.categories[t.categoryId]
            val look = look(t, cur)
            card.addView(a.row().apply {
                minimumHeight = a.dp(60)
                setPadding(0, a.dp(4), 0, a.dp(4))
                addView(a.image(catIcon(cat, badge = true)), lp(WRAP, WRAP).margins(a, r = 17))
                addView(a.col().apply {
                    addView(a.tv(look.title, 16f).oneLine())
                    addView(a.tv(t.date.long(), 13f, C.SUB).oneLine())
                    look.route?.let { addView(a.tv(it, 13f, C.SUB).apply { maxLines = 2 }) }
                }, lp(0, WRAP, 1f))
                addView(a.tv(if (hide) HIDDEN else look.money, 16f, look.color), lp(WRAP, WRAP).margins(a, l = 8))
                contentDescription = listOfNotNull(look.title, look.route, look.word, if (hide) "сумма скрыта" else look.money, t.date.long()).joinToString(", ")
                click(8) { a.push("txn") { putLong("id", t.id) } }
            }, lp())
        }
        c.addView(card, lp())
    }
}

/** Накопленные суммы месяца и среднее прошлых месяцев. Координаты — из готовых чисел Overview.Trend. */
private class TrendChart(
    val a: MainActivity, val first: java.time.LocalDate, val line: Overview.Line, val scale: Overview.Scale, val color: Int,
    val cur: Currency, val hide: Boolean, val st: Bundle, val today: Int, val flip: (Int) -> Unit,
) : View(a) {
    private val days = first.lengthOfMonth()
    private val d = resources.displayMetrics.density
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 12f * d * minOf(resources.configuration.fontScale, 1.2f); this.color = C.SUB }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2.2f * d; strokeCap = Paint.Cap.ROUND }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val grid = Paint().apply { this.color = 0xFF5A5A5E.toInt(); style = Paint.Style.STROKE; strokeWidth = d; pathEffect = DashPathEffect(floatArrayOf(6 * d, 5 * d), 0f) }
    private var left = 0f
    private var right = 0f
    private var downX = 0f

    private val gestures = GestureDetector(a, object : GestureDetector.SimpleOnGestureListener() {
        override fun onSingleTapUp(e: MotionEvent): Boolean { select(e.x); performClick(); return true }
    })

    init {
        fun at(list: List<Long>, day: Int) = if (hide) "скрыто" else list.getOrNull(day - 1)?.let { Money.show(it, cur) } ?: "нет"
        contentDescription = "График за месяц. Накоплено на сегодня: ${at(line.current, today)}" +
            (line.average?.let { ". Среднее на эту дату: ${at(it, today)}" } ?: "")
        isFocusable = true
    }

    private fun x(day: Int) = left + (right - left) * (day - 1) / (days - 1).coerceAtLeast(1)
    private fun select(px: Float) {
        val day = (1 + Math.round((px - left) / (right - left) * (days - 1))).coerceIn(1, days)
        st.putInt("day", day)
        invalidate()
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) downX = e.x
        if (e.actionMasked == MotionEvent.ACTION_MOVE && Math.abs(e.x - downX) > 8 * d) {
            parent.requestDisallowInterceptTouchEvent(true)
            select(e.x)
        }
        gestures.onTouchEvent(e)
        return true
    }

    override fun performClick(): Boolean = super.performClick()

    override fun onDraw(c: Canvas) {
        left = 2 * d
        right = width - 44 * d
        val bottom = height - 22 * d
        // над графиком — место под подсказку, оно растёт вместе со шрифтом
        val topY = text.textSize * 3f + 30 * d
        fun y(v: Long) = bottom - (bottom - topY) * (v.toDouble() / scale.top).toFloat()
        scale.ticks.forEachIndexed { i, t ->
            c.drawLine(left, y(t), right, y(t), grid)
            c.drawText(if (hide) "••" else scale.labels[i], right + 7 * d, y(t) + 4 * d, text)
        }
        c.drawLine(right, topY, right, bottom, grid.apply { })
        c.drawText(first.dm(), 0f, height - 5 * d, text)
        val end = first.withDayOfMonth(days).dm()
        c.drawText(end, right - text.measureText(end) / 2, height - 5 * d, text)

        fun path(values: List<Long>) = Path().apply {
            values.forEachIndexed { i, v ->
                if (i == 0) moveTo(x(1), y(v))
                else { val mid = (x(i) + x(i + 1)) / 2; cubicTo(mid, y(values[i - 1]), mid, y(v), x(i + 1), y(v)) }
            }
        }
        line.average?.let { stroke.color = 0xFF8A8A8E.toInt(); c.drawPath(path(it), stroke) }
        val p = path(line.current)
        val area = Path(p).apply { lineTo(x(line.current.size), bottom); lineTo(x(1), bottom); close() }
        fill.shader = LinearGradient(0f, topY, 0f, bottom, (color and 0xFFFFFF) or 0x55000000, color and 0xFFFFFF, Shader.TileMode.CLAMP)
        c.drawPath(area, fill)
        stroke.color = color
        c.drawPath(p, stroke)

        val sel = st.getInt("day", today).coerceIn(1, days)
        val v = line.current.getOrNull(sel - 1)
        val avg = line.average?.getOrNull(sel - 1)
        val dotY = v ?: avg ?: return
        fill.shader = null
        fill.color = C.TEXT
        c.drawCircle(x(sel), y(dotY), 5.5f * d, fill)
        stroke.color = if (v != null) color else C.SUB
        c.drawCircle(x(sel), y(dotY), 5.5f * d, stroke)
        tooltip(c, sel, v, avg)
    }

    private fun tooltip(c: Canvas, day: Int, v: Long?, avg: Long?) {
        fun show(x: Long) = if (hide) HIDDEN else Money.show(x, cur)
        val big = Paint(text).apply { textSize = text.textSize * 1.35f; typeface = android.graphics.Typeface.DEFAULT_BOLD; color = this@TrendChart.color }
        val l1 = first.withDayOfMonth(day).slash() + ": "
        val v1 = v?.let(::show) ?: "—"
        val l2 = avg?.let { "Среднее: " + show(it) }
        val w = maxOf(text.measureText(l1) + big.measureText(v1), l2?.let { text.measureText(it) } ?: 0f) + 20 * d
        val h = big.textSize + (if (l2 != null) text.textSize * 1.6f else 0f) + 14 * d
        // подсказка держится над выбранной точкой и не выходит за края
        val px = (x(day) - w / 2).coerceIn(0f, (width - w).coerceAtLeast(0f))
        val py = 8 * d
        fill.color = 0xFF434346.toInt()
        c.drawRoundRect(RectF(px, py, px + w, py + h), 5 * d, 5 * d, fill)
        val tone = Paint(text).apply { color = 0xFFC7C7CC.toInt() }
        val base = py + 6 * d + big.textSize * 0.85f
        c.drawText(l1, px + 10 * d, base, tone)
        c.drawText(v1, px + 10 * d + text.measureText(l1), base, big)
        if (l2 != null) c.drawText(l2, px + 10 * d, base + text.textSize * 1.6f, tone)
    }
}

/** Два столбца: прошлый и текущий месяц. */
private class Bars(val a: MainActivity, val values: List<Long>, val names: List<String>, val labels: List<String>, val color: Int, val flip: (Int) -> Unit) : View(a) {
    private val d = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; textSize = 13f * d * minOf(resources.configuration.fontScale, 1.2f) }

    init { contentDescription = names.indices.joinToString(". ") { "${names[it]}: ${labels[it]}" } }

    override fun onDraw(c: Canvas) {
        val bottom = height - 28 * d
        val max = maxOf(values.max(), 1L)
        for (i in values.indices) {
            val cx = width * (1 + 2 * i) / 4f
            val h = (bottom - 40 * d) * (maxOf(values[i], 0L).toDouble() / max).toFloat()
            paint.color = if (i == 1) color else 0xFF6C6C70.toInt()
            c.drawRoundRect(cx - 32 * d, bottom - h, cx + 32 * d, bottom, 5 * d, 5 * d, paint)
            paint.color = C.TEXT
            c.drawText(labels[i], cx, bottom - h - 8 * d, paint)
            paint.color = C.SUB
            c.drawText(names[i], cx, height - 8 * d, paint)
        }
    }
}
