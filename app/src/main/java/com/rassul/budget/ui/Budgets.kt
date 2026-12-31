package com.rassul.budget.ui

import android.graphics.Canvas
import android.graphics.Paint
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import com.rassul.budget.MainActivity
import com.rassul.budget.core.ledger.Budgets
import com.rassul.budget.core.model.BookError
import com.rassul.budget.core.model.Budget
import com.rassul.budget.core.money.Calculator
import com.rassul.budget.core.money.Currency
import com.rassul.budget.core.money.Money
import com.rassul.budget.core.period.PeriodType

private fun thisPeriod(p: PeriodType) = when (p) {
    PeriodType.WEEK -> "Эта неделя"
    PeriodType.QUARTER -> "Этот квартал"
    PeriodType.YEAR -> "Этот год"
    else -> "Этот месяц"
}

private fun levelColor(l: Budgets.Level) = when (l) {
    Budgets.Level.EMPTY -> C.SUB
    Budgets.Level.OK -> C.GREEN
    Budgets.Level.NEAR -> 0xFFF28C28.toInt()
    Budgets.Level.OVER -> C.RED
}

private fun part(s: Budgets.State) = (s.spent.toDouble() / s.limit).toFloat().coerceIn(0f, 1f)

private fun Screen.budgetName(b: Budget) = b.categoryId?.let { book.categories[it]?.name ?: "?" } ?: "Все расходы"

private fun Screen.budgetIcon(b: Budget, size: Int = 40) = b.categoryId?.let { catIcon(book.categories[it], size) } ?: walletIcon(null, size)

private fun Screen.money(x: Long, c: Currency) = Money.show(x, c, symbol = true)

/** «Осталось X» или «Перерасход X»: смысл несёт слово, цвет только помогает. */
private fun Screen.rest(s: Budgets.State, c: Currency) =
    a.tv(if (s.over > 0) "Перерасход ${money(s.over, c)}" else "Осталось ${money(s.left, c)}", 14f, if (s.over > 0) C.RED else C.SUB)

/** Полоса расхода с отметкой «Сегодня». */
private class BudgetBar(a: MainActivity, val s: Budgets.State) : View(a) {
    private val d = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = C.TEXT
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 12f, resources.displayMetrics)
    }

    init { contentDescription = "Потрачено ${s.percent}, прошло дней ${s.passed} из ${s.days}" }

    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(MeasureSpec.getSize(w), (18 * d + text.textSize * 1.8f).toInt())

    override fun onDraw(c: Canvas) {
        val h = 8 * d
        val top = 4 * d
        fun bar(width: Float, color: Int) { paint.color = color; c.drawRoundRect(0f, top, width, top + h, h / 2, h / 2, paint) }
        bar(width.toFloat(), C.PRESS)
        if (s.spent > 0) bar(maxOf(h, width * part(s)), levelColor(s.level))
        val x = (width * s.passed / s.days.toFloat()).coerceIn(d, width - d)
        paint.color = C.TEXT
        c.drawRect(x - d, 0f, x + d, top + h + 4 * d, paint)
        val w = text.measureText("Сегодня") + 12 * d
        val left = (x - w / 2).coerceIn(0f, width - w)
        paint.color = C.PRESS
        c.drawRoundRect(left, top + h + 5 * d, left + w, height.toFloat(), 4 * d, 4 * d, paint)
        c.drawText("Сегодня", left + 6 * d, top + h + 5 * d + text.textSize * 1.15f, text)
    }
}

/** Полукруг с долей расхода. */
private class Gauge(a: MainActivity, val s: Budgets.State) : View(a) {
    private val d = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeWidth = 10 * d }

    init { contentDescription = "Потрачено ${s.percent} бюджета" }

    override fun onDraw(c: Canvas) {
        val m = paint.strokeWidth / 2
        val r = minOf(width / 2f, height.toFloat()) - m
        val cx = width / 2f
        val cy = height - m
        paint.color = C.PRESS
        c.drawArc(cx - r, cy - r, cx + r, cy + r, 180f, 180f, false, paint)
        if (s.spent <= 0) return
        paint.color = levelColor(s.level)
        c.drawArc(cx - r, cy - r, cx + r, cy + r, 180f, 180f * part(s), false, paint)
    }
}

/** Вкладка «Бюджеты». */
class BudgetsScreen(a: MainActivity, st: Bundle) : Screen(a, st) {
    private val walletId get() = st.getLong("w").takeIf { it in book.wallets }

    override fun view(): View {
        val wallet = book.wallets[walletId]
        val periods = Budgets.periods(book, walletId)
        val period = periods.firstOrNull { it.name == st.getString("period") }
            ?: periods.firstOrNull { it == PeriodType.MONTH } ?: periods.firstOrNull()
        val body = a.col()
        if (period == null) body.addView(emptyState("Задайте, сколько можно тратить на категорию за неделю, месяц, квартал или год.", "Создать бюджет", ::create), lp())
        else {
            val g = Budgets.group(book, walletId, period, today)
            body.addView(summary(g), lp().margins(a, t = 8, b = 8))
            for (c in g.cards) body.addView(budgetRow(c, g.currency), lp().margins(a, b = 1))
        }
        val bar = a.topBar("Бюджеты", a.below()?.let { { a.pop() } }, pill())
        return a.col().apply {
            addView(bar, lp())
            if (period != null) addView(tabs(periods, period), lp())
            addView(scroll(body), lp(MATCH, 0, 1f))
        }
    }

    private fun create() = a.push("budget") { putLong("w", walletId ?: 0) }

    private fun pill(): View = a.row().apply {
        val wallet = book.wallets[walletId]
        background = a.shape(C.PRESS, 24)
        setPadding(a.dp(8), a.dp(4), a.dp(10), a.dp(4))
        minimumHeight = a.dp(48)
        addView(a.image(walletIcon(wallet, 24)), lp(WRAP, WRAP).margins(a, r = 8))
        addView(a.tv(wallet?.name ?: "Итого", 15f, bold = true).oneLine().apply { maxWidth = a.dp(120) })
        addView(a.image(IconDrawable("updown", C.SUB, a.dp(16))), lp(WRAP, WRAP).margins(a, l = 6))
        contentDescription = "Кошелёк: ${wallet?.name ?: "Итого"}. Выбрать"
        click(24) {
            fun pick(id: Long) { st.putLong("w", id); st.remove("sy"); a.render() }
            a.sheet("Кошелёк", listOf(Item("Итого", walletIcon(null), checked = wallet == null) { pick(0) }) +
                book.ordered().filter { !it.archived || it.id == wallet?.id }.map { w ->
                    Item(w.name, walletIcon(w), checked = w.id == wallet?.id) { pick(w.id) }
                })
        }
    }

    private fun tabs(periods: List<PeriodType>, current: PeriodType): View = HorizontalScrollView(a).apply {
        setBackgroundColor(C.CARD)
        isHorizontalScrollBarEnabled = false
        addView(a.row().apply {
            for (p in periods) addView(a.col().apply {
                val on = p == current
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(a.dp(16), 0, a.dp(16), 0)
                addView(a.tv(thisPeriod(p), 15f, if (on) C.TEXT else C.SUB, true).apply { gravity = Gravity.CENTER; minHeight = a.dp(45) }, lp(WRAP, WRAP))
                addView(View(a).apply { if (on) background = a.shape(C.TEXT, 2) }, lp(MATCH, a.dp(3)))
                isSelected = on
                contentDescription = thisPeriod(p)
                click { st.putString("period", p.name); st.remove("sy"); a.render() }
            }, lp(WRAP, WRAP))
        })
    }

    private fun summary(g: Budgets.Group): View = a.col().apply {
        setBackgroundColor(C.CARD)
        setPadding(a.dp(16), a.dp(20), a.dp(16), a.dp(16))
        gravity = Gravity.CENTER_HORIZONTAL
        val s = g.total
        if (s != null) {
            val over = s.over > 0
            addView(FrameLayout(a).apply {
                addView(Gauge(a, s), FrameLayout.LayoutParams(MATCH, MATCH))
                addView(a.col().apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                    setPadding(a.dp(28), 0, a.dp(28), 0)
                    addView(a.tv(if (over) "Перерасход" else "Можно потратить", 14f, C.SUB).apply { gravity = Gravity.CENTER }, lp())
                    addView(a.tv(money(if (over) s.over else s.left, g.currency), 32f, if (over) C.RED else C.TEXT, true).apply {
                        gravity = Gravity.CENTER
                        maxLines = 1
                        setAutoSizeTextTypeUniformWithConfiguration(14, 32, 1, TypedValue.COMPLEX_UNIT_SP)
                    }, lp(MATCH, a.dp(56)))
                }, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM))
            }, lp(a.dp(280), a.dp(145)))
            addView(a.row().apply {
                isBaselineAligned = false
                fun cell(value: String?, label: String) {
                    if (childCount > 0) addView(View(a).apply { setBackgroundColor(C.PRESS) }, lp(a.dp(2), a.dp(40)))
                    addView(a.col().apply {
                        value?.let { addView(a.tv(it, 16f).apply { gravity = Gravity.CENTER }, lp()) }
                        addView(a.tv(label, 13f, if (value == null) C.TEXT else C.SUB).apply { gravity = Gravity.CENTER }, lp())
                    }, lp(0, WRAP, 1f))
                }
                cell(Money.show(s.limit, g.currency), "Общий бюджет")
                cell(Money.show(s.spent, g.currency), "Всего потрачено")
                if (s.remaining == 1) cell(null, "Последний день") else cell("${s.remaining}", "Осталось дней")
            }, lp().margins(a, t = 12))
        }
        addView(a.button("Создать бюджет", f = ::create), lp(WRAP, WRAP).margins(a, t = 14))
        if (g.exceeded > 0) addView(a.tv("Превышено бюджетов: ${g.exceeded}", 14f, C.RED), lp(WRAP, WRAP).margins(a, t = 10))
    }

    private fun budgetRow(card: Budgets.Card, cur: Currency): View = a.row().apply {
        val b = card.budget
        val s = card.state
        setBackgroundColor(C.CARD)
        setPadding(a.dp(16), a.dp(12), a.dp(16), a.dp(12))
        gravity = Gravity.TOP
        addView(a.image(budgetIcon(b)), lp(a.dp(40), a.dp(40)).margins(a, r = 14))
        addView(a.col().apply {
            addView(a.row().apply {
                addView(a.tv(budgetName(b), 16f, bold = true).oneLine(), lp(0, WRAP, 1f))
                addView(a.tv(if (s != null) money(s.limit, cur) else money(b.amount, b.currency), 16f), lp(WRAP, WRAP).margins(a, l = 8))
            }, lp())
            if (s == null) addView(a.link(card.problem!!, C.AMBER) { a.push("rates") }.apply { gravity = Gravity.CENTER_VERTICAL }, lp())
            else {
                addView(a.row().apply {
                    addView(a.tv(s.percent, 14f, C.SUB), lp(0, WRAP, 1f))
                    addView(rest(s, cur), lp(WRAP, WRAP).margins(a, l = 8))
                }, lp())
                addView(BudgetBar(a, s), lp().margins(a, t = 2))
            }
        }, lp(0, WRAP, 1f))
        click { a.push("budget") { putLong("id", b.id) } }
    }
}

/** Просмотр бюджета (есть «id» и нет «edit») и его создание или правка. */
class BudgetScreen(a: MainActivity, st: Bundle) : FormScreen(a, st) {
    private val old get() = book.budgets[id]

    private fun init() {
        if (st.containsKey("period")) return
        val b = old
        st.putLong("wallet", b?.walletId ?: st.getLong("w"))
        st.putString("period", (b?.period ?: PeriodType.MONTH).name)
        if (b != null) {
            st.putLong("cat", b.categoryId ?: 0)
            st.putLong("seenCat", b.categoryId ?: 0)
            st.putString("expr", expression(b.amount, b.currency))
        }
    }

    /** Сумма правится в своей валюте; у нового — валюта кошелька или основная. */
    override fun currency(key: String) = old?.currency ?: book.wallets[st.getLong("wallet")]?.currency ?: book.mainCurrency()

    override fun view(): View {
        if (id != 0L && !st.getBoolean("edit")) return details()
        init()
        val chosen = st.containsKey("cat")
        val cat = book.categories[st.getLong("cat")]
        if (chosen && st.getLong("seenCat", -1) != st.getLong("cat")) {
            st.putLong("seenCat", st.getLong("cat"))
            if (expr("expr").isEmpty()) st.putString("pad", "expr")
        }
        val form = card()
        val name = if (!chosen) "Выберите категорию" else cat?.name ?: "Все расходы"
        val icon = if (!chosen) CircleIcon("", 0xFFCCCCCC.toInt(), a.dp(32)).blank() else cat?.let { catIcon(it, 32) } ?: walletIcon(null, 32)
        form.addView(row(64, center(icon), a.tv(name, 22f, if (chosen) C.TEXT else C.SUB), "Категория: ${if (chosen) name else "не выбрана"}") {
            a.push("cats") { putBoolean("pick", true); putBoolean("only", true) }
        }, lp())
        form.addView(error("category"))
        form.addView(amountRow("expr", badge(currency("expr"))), lp())
        form.addView(error("amount"))
        val w = book.wallets[st.getLong("wallet")]
        form.addView(labelRow("purse", "Кошелёк", w?.name ?: "Итого") {
            fun pick(id: Long) { st.putLong("wallet", id); a.render() }
            a.sheet("Кошелёк", listOf(Item("Итого", walletIcon(null), checked = w == null) { pick(0) }) +
                book.ordered().filter { !it.archived || it.id == w?.id }.map { x -> Item(x.name, walletIcon(x), checked = x.id == w?.id) { pick(x.id) } })
        }, lp())
        form.addView(error("wallet"))
        val period = PeriodType.valueOf(st.getString("period")!!)
        form.addView(segments(listOf("Неделя", "Месяц", "Квартал", "Год"), Budgets.PERIODS.indexOf(period)) {
            st.putString("period", Budgets.PERIODS[it].name); a.render()
        }, lp())
        val every = listOf("каждую неделю", "каждый месяц", "каждый квартал", "каждый год")[Budgets.PERIODS.indexOf(period)]
        form.addView(a.tv("Повторяется $every", 13f, C.SUB).apply { gravity = Gravity.CENTER; setPadding(0, 0, 0, a.dp(10)) }, lp())
        form.addView(error("period"))
        return layout(title("Новый бюджет", "Изменить бюджет"), form, dated = false) {}
    }

    override fun refresh() {
        if (id != 0L && !st.getBoolean("edit")) return
        show("expr", "Сумма", C.TEXT, calcInfo("expr"))
        saveEnabled(eval("expr") is Calculator.Ok && st.containsKey("cat"))
    }

    override fun submit() {
        val units = (eval("expr") as? Calculator.Ok)?.units ?: throw BookError("Введите сумму")
        if (!st.containsKey("cat")) throw BookError("Выберите категорию")
        val b = Budget(id, st.getLong("cat").takeIf { it != 0L }, st.getLong("wallet").takeIf { it != 0L },
            PeriodType.valueOf(st.getString("period")!!), units, currency("expr"))
        a.app.change { it.putBudget(b) }
    }

    override fun errorKey(message: String) = if ("Такой бюджет" in message) "period" else super.errorKey(message)

    override fun done() {
        // список открывается там, где виден сохранённый бюджет
        if (id == 0L) a.below()?.apply { putLong("w", st.getLong("wallet")); putString("period", st.getString("period")) }
        a.pop()
    }

    private fun details(): View {
        val b = old ?: return a.col().apply {
            addView(a.topBar("Бюджет", { a.pop() }), lp())
            addView(a.tv("Бюджета больше нет", 15f, C.SUB).apply { gravity = Gravity.CENTER; setPadding(0, a.dp(48), 0, 0) }, lp())
        }
        val g = Budgets.group(book, b.walletId, b.period, today)
        val card = g.cards.first { it.budget.id == b.id }
        val cur = g.currency
        val head = a.col().apply {
            setBackgroundColor(C.CARD)
            setPadding(a.dp(16), a.dp(14), a.dp(16), a.dp(14))
            addView(a.row().apply {
                addView(a.image(budgetIcon(b)), lp(a.dp(40), a.dp(40)).margins(a, r = 14))
                addView(a.col().apply {
                    addView(a.tv(budgetName(b), 20f, bold = true))
                    addView(a.tv("${thisPeriod(b.period)} · ${book.wallets[b.walletId]?.name ?: "Итого"}", 13f, C.SUB))
                }, lp(0, WRAP, 1f))
            }, lp())
            val s = card.state
            if (s == null) addView(a.link(card.problem!!, C.AMBER) { a.push("rates") }.apply { gravity = Gravity.CENTER_VERTICAL }, lp())
            else {
                addView(a.tv(if (s.over > 0) "Перерасход ${money(s.over, cur)}" else "Осталось ${money(s.left, cur)}", 26f, if (s.over > 0) C.RED else C.TEXT, true), lp().margins(a, t = 12))
                addView(a.tv("Потрачено ${money(s.spent, cur)} из ${money(s.limit, cur)} · ${s.percent}", 14f, C.SUB), lp().margins(a, b = 6))
                addView(BudgetBar(a, s), lp())
                fun pair(name: String, value: Long) = addView(a.row().apply {
                    addView(a.tv(name, 14f, C.SUB), lp(0, WRAP, 1f))
                    addView(a.tv(money(value, cur), 16f), lp(WRAP, WRAP).margins(a, l = 8))
                }, lp().margins(a, t = 8))
                pair("В среднем в день", s.perDay)
                pair("Можно в день", s.advice)
                pair("Прогноз к концу периода", s.forecast)
            }
        }
        val lines = listOf(Line.Custom { head }, Line.Gap) +
            if (card.txns.isEmpty()) listOf(Line.Note("Расходов за этот период нет")) else card.txns.map { Line.Op(it, 2) }
        return a.col().apply {
            addView(a.topBar("Бюджет", { a.pop() },
                a.iconBtn("edit", "Изменить") { a.push("budget") { putLong("id", b.id); putBoolean("edit", true) } },
                a.iconBtn("trash", "Удалить") { removeWithUndo("Бюджет удалён") { it.deleteBudget(b.id) } }), lp())
            addView(txnList(lines, cur), lp(MATCH, 0, 1f))
        }
    }
}
