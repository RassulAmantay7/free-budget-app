package com.rassul.budget.ui

import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import com.rassul.budget.MainActivity
import com.rassul.budget.core.ledger.Repeats
import com.rassul.budget.core.model.BookError
import com.rassul.budget.core.model.Kind
import com.rassul.budget.core.model.RepeatUnit
import com.rassul.budget.core.model.Rule
import com.rassul.budget.core.money.Calculator
import com.rassul.budget.core.money.Money
import java.time.LocalDate

private val ON_DAYS = listOf("понедельникам", "вторникам", "средам", "четвергам", "пятницам", "субботам", "воскресеньям")

/** «Каждый месяц» / «Раз в 3 месяца». */
internal fun every(k: Int, unit: RepeatUnit): String = if (k == 1) when (unit) {
    RepeatUnit.DAY -> "Каждый день"
    RepeatUnit.WEEK -> "Каждую неделю"
    RepeatUnit.MONTH -> "Каждый месяц"
    RepeatUnit.YEAR -> "Каждый год"
} else "Раз в " + when (unit) {
    RepeatUnit.DAY -> plural(k, "день", "дня", "дней")
    RepeatUnit.WEEK -> plural(k, "неделю", "недели", "недель")
    RepeatUnit.MONTH -> plural(k, "месяц", "месяца", "месяцев")
    RepeatUnit.YEAR -> plural(k, "год", "года", "лет")
}

/** «Каждый месяц, 15-го», «Каждую неделю, по средам». */
fun schedule(r: Rule): String = every(r.every, r.unit) + when (r.unit) {
    RepeatUnit.DAY -> ""
    RepeatUnit.WEEK -> ", по ${ON_DAYS[r.start.dayOfWeek.value - 1]}"
    RepeatUnit.MONTH -> ", ${r.start.dayOfMonth}-го"
    RepeatUnit.YEAR -> ", ${r.start.dayOfMonth} ${monthGenitive(r.start)}"
}

/** «Профиль» → «Регулярные операции». */
class RulesScreen(a: MainActivity, st: Bundle) : Screen(a, st) {
    override fun view(): View {
        // пробный запуск без сохранения: что мешает правилам
        val issues = Repeats.run(book, today).issues.associateBy { it.ruleId }
        val body = a.col()
        val list = book.rules.values.sortedWith(compareBy({ Repeats.next(it) == null }, { Repeats.next(it) }, { it.id }))
        if (list.isEmpty()) body.addView(emptyState("Аренда, подписки, зарплата — то, что повторяется, запишется само в свой день.", "Добавить", ::add), lp())
        for (r in list) body.addView(item(r, issues[r.id]), lp().margins(a, b = 1))
        val bar = a.topBar("Регулярные операции", { a.pop() }, a.iconBtn("plus", "Добавить регулярную операцию", f = ::add))
        (bar.getChildAt(1) as android.widget.TextView).maxLines = 2 // при крупном шрифте название не обрезается
        return page(bar, body)
    }

    private fun add() = a.push("rule")

    private fun item(r: Rule, issue: Repeats.Issue?): View = a.row().apply {
        val next = Repeats.next(r)
        val cat = book.categories[r.categoryId]
        val title = if (r.toWalletId == null) cat?.name ?: "?" else "Перевод ${book.wallets[r.walletId]?.name} → ${book.wallets[r.toWalletId]?.name}"
        setBackgroundColor(C.CARD)
        setPadding(a.dp(16), a.dp(12), a.dp(16), a.dp(12))
        gravity = Gravity.TOP
        addView(a.image(if (r.toWalletId == null) catIcon(cat) else CircleIcon("transfer", Art.all.getValue("transfer").color, a.dp(34))), lp(a.dp(34), a.dp(34)).margins(a, r = 16))
        addView(a.col().apply {
            val color = if (next == null) C.SUB else C.TEXT
            addView(a.tv(title, 16f, color, true))
            val sign = if (r.toWalletId != null) "" else if (cat?.kind == Kind.INCOME) "+" else "−"
            addView(a.tv(sign + Money.show(r.amount, r.currency, symbol = true), 16f,
                if (next == null || r.toWalletId != null) color else if (cat?.kind == Kind.INCOME) C.BLUE else C.RED))
            addView(a.tv(schedule(r), 14f, C.SUB))
            addView(a.tv(next?.let { "Следующая: ${it.long()}" } ?: "Закончена", 14f, C.SUB))
            if (issue != null) addView(a.tv(issue.message, 14f, C.AMBER))
            if (issue != null && issue.ask > 0) addView(a.link("Создать: ${ops(issue.ask)}", C.AMBER) {
                a.app.change { Repeats.run(it, today, setOf(r.id)).book }; a.render()
            }.apply { gravity = Gravity.CENTER_VERTICAL }, lp(WRAP, WRAP))
        }, lp(0, WRAP, 1f))
        click { a.push("rule") { putLong("id", r.id) } }
    }
}

/** Создание и правка регулярной операции: расход, доход или перевод. */
class RuleScreen(a: MainActivity, st: Bundle) : MoveForm(a, st) {
    private val old get() = book.rules[id]
    override val moving get() = st.getInt("kind") == MOVE

    private fun init() {
        if (st.containsKey("every")) return
        val r = old
        val usable = book.ordered().filter { !it.archived }
        st.putLong("wallet", r?.walletId ?: usable.firstOrNull { it.id == a.prefs.getLong("lastWallet", -1) }?.id ?: usable.firstOrNull()?.id ?: 0)
        st.putInt("every", r?.every ?: 1)
        st.putString("unit", (r?.unit ?: RepeatUnit.MONTH).name)
        val date = r?.let { Repeats.next(it) ?: it.start } ?: today
        st.putLong("date", date.toEpochDay())
        st.putLong("date0", date.toEpochDay())
        if (r == null) return
        st.putLong("end", r.end?.toEpochDay() ?: 0)
        st.putString("note", r.note)
        st.putBoolean("excl", r.excludeReport)
        st.putBoolean("more", r.excludeReport || r.fee > 0)
        st.putString("expr", expression(r.amount, r.currency))
        val target = r.toWalletId
        if (target == null) {
            st.putLong("cat", r.categoryId!!); st.putLong("seenCat", r.categoryId!!)
            st.putString("entry", r.currency.code)
        } else {
            st.putInt("kind", MOVE)
            st.putLong("to", target)
            if (r.fee > 0) st.putString("fee", expression(r.fee, r.currency))
            val c = book.wallets.getValue(target).currency
            r.into?.let { st.putString("expr2", expression(it, c)); st.putString("manual", c.code) }
        }
    }

    private val unit get() = RepeatUnit.valueOf(st.getString("unit")!!)
    private val end get() = st.getLong("end").takeIf { it != 0L }?.let(LocalDate::ofEpochDay)

    /** Расписание, которое будет записано: пока дату и повтор не трогали, остаются прежние начало и счётчик. */
    private fun plan(): Rule {
        val r = old
        val k = st.getInt("every")
        val same = r != null && st.getLong("date") == st.getLong("date0") && k == r.every && unit == r.unit
        return Rule(id, st.getLong("wallet"), null, 0, book.mainCurrency(), k, unit, if (same) r!!.start else date, end, done = if (same) r!!.done else 0)
    }

    override fun view(): View {
        if (id != 0L && old == null) return a.col().apply {
            addView(a.topBar("Регулярная операция", { a.pop() }), lp())
            addView(a.tv("Регулярной операции больше нет", 15f, C.SUB).apply { gravity = Gravity.CENTER; setPadding(0, a.dp(48), 0, 0) }, lp())
        }
        init()
        if (!moving) syncCategory()
        val form = card()
        form.addView(segments(listOf("Расход", "Доход", "Перевод"), st.getInt("kind")) {
            st.putInt("kind", it)
            st.remove("pad")
            if (it < MOVE) dropCategory(it)
            a.render()
        }, lp())
        val actions = if (id == 0L) emptyArray() else arrayOf<View>(a.iconBtn("trash", "Удалить") {
            a.ask("Удалить регулярную операцию?", "Записанные операции останутся.", "Удалить") {
                removeWithUndo("Регулярная операция удалена") { it.deleteRule(id) }
            }
        })
        val bar = title("Новая регулярная", "Регулярная операция", *actions)
        if (!moving) {
            walletRow(form)
            moneyRow(form)
            categoryRow(form) { a.push("cats") { putBoolean("pick", true); putInt("kind", st.getInt("kind")) } }
        } else if (!moveFields(form)) return a.col().apply {
            addView(bar, lp())
            addView(form, lp().margins(a, t = 12))
        }
        form.addView(noteRow(), lp())
        return layout(bar, form, dated = false) { column ->
            column.addView(repeatCard(), lp().margins(a, t = 12))
            details(column) { if (moving) feeBox() else excludeToggle() }
        }
    }

    private fun repeatCard(): View = card().apply {
        val k = st.getInt("every")
        val presets = listOf(1 to RepeatUnit.WEEK, 1 to RepeatUnit.MONTH, 3 to RepeatUnit.MONTH, 1 to RepeatUnit.YEAR)
        val own = st.getBoolean("own") || k to unit !in presets
        fun choose(n: Int, u: RepeatUnit) { st.putBoolean("own", false); st.putInt("every", n); st.putString("unit", u.name); a.render() }
        addView(labelRow("updown", "Повторять", if (own) "Свой повтор" else every(k, unit)) {
            a.sheet("Повторять", presets.map { (n, u) -> Item(every(n, u), checked = !own && n == k && u == unit) { choose(n, u) } } +
                Item("Свой…", checked = own) { st.putBoolean("own", true); a.render() })
        }, lp())
        if (own) {
            val field = Field(a, "Раз в сколько (от 1 до 999)", if (k == 0) "" else "$k", InputType.TYPE_CLASS_NUMBER) {
                val n = it.toIntOrNull() ?: 0
                if (n != st.getInt("every")) { st.putInt("every", n); preview?.let(::fillPreview) }
            }
            field.edit.filters = arrayOf(android.text.InputFilter.LengthFilter(3))
            addView(field.view, lp().margins(a, 16, 0, 16, 0))
            val units = listOf(RepeatUnit.DAY, RepeatUnit.WEEK, RepeatUnit.MONTH, RepeatUnit.YEAR)
            addView(segments(listOf("Дни", "Недели", "Месяцы", "Годы"), units.indexOf(unit)) {
                st.putString("unit", units[it].name); a.render()
            }, lp())
        }
        addView(error("every"))
        addView(labelRow("date", if (old == null) "Первая оплата" else "Следующая оплата", "${date.dow()}, ${date.long()}") {
            a.pickDate(date) { st.putLong("date", it.toEpochDay()); a.render() }
        }, lp())
        addView(error("date"))
        addView(labelRow("date", "До", end?.long() ?: "Без срока") {
            a.sheet("Повторять до", listOf(
                Item("Без срока", checked = end == null) { st.putLong("end", 0); a.render() },
                Item("Выбрать дату", checked = end != null) { a.pickDate(end ?: date) { st.putLong("end", it.toEpochDay()); a.render() } },
            ))
        }, lp())
        addView(error("end"))
        val box = a.col().apply { setPadding(a.dp(65), a.dp(4), a.dp(16), a.dp(10)) }
        preview = box
        fillPreview(box)
        addView(box, lp())
    }

    private var preview: LinearLayout? = null

    /** Три ближайшие даты и сколько операций запишется сразу. */
    private fun fillPreview(box: LinearLayout) {
        box.removeAllViews()
        val r = plan()
        if (r.every !in 1..999) return
        val due = Repeats.due(r, today)
        if (due > 0 && r.done == 0) box.addView(a.tv("Сразу будет записано операций: $due", 14f, C.AMBER))
        val last = r.end ?: com.rassul.budget.core.period.Period.MAX_DATE
        val next = (r.done + due until r.done + due + 3).map { Repeats.date(r, it) }.filter { it <= last }
        box.addView(a.tv(if (next.isEmpty()) "Дальше оплат нет" else "Дальше: " + next.joinToString("; ") { it.long() }, 14f, C.SUB))
    }

    override fun refresh() {
        if (moving) {
            if (wallet != null && to != null) saveEnabled(refreshMove())
            return
        }
        val result = eval("expr")
        val units = (result as? Calculator.Ok)?.units
        show("expr", "Сумма", if (st.getInt("kind") == 1) C.BLUE else C.RED, calcInfo("expr", result), converted(units))
        saveEnabled(units != null && book.categories[st.getLong("cat")] != null && wallet != null)
    }

    override fun submit() {
        val note = st.getString("note", "")
        val base = plan().copy(note = note)
        val rule = if (moving) {
            val s = sums()
            // зачисление по курсу не запоминается: оно посчитается в день оплаты
            base.copy(amount = s.out, currency = walletCurrency, toWalletId = st.getLong("to"), into = s.into.takeIf { cross && manual }, fee = s.fee)
        } else {
            val units = (eval("expr") as? Calculator.Ok)?.units ?: throw BookError("Введите сумму")
            base.copy(categoryId = st.getLong("cat"), amount = units, currency = entry, excludeReport = st.getBoolean("excl"))
        }
        a.app.change { Repeats.run(it.putRule(rule, today), today).book }
    }

    override fun errorKey(message: String) = when {
        "Повтор" in message -> "every"
        "окончания" in message -> "end"
        "Дата" in message || "дату" in message -> "date"
        else -> super.errorKey(message)
    }
}
