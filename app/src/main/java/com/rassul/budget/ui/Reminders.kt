package com.rassul.budget.ui

import android.app.TimePickerDialog
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import com.rassul.budget.MainActivity
import com.rassul.budget.core.ledger.Alerts
import com.rassul.budget.core.ledger.Reminders
import com.rassul.budget.core.model.BookError
import com.rassul.budget.core.model.Reminder
import com.rassul.budget.core.model.RepeatUnit
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

private fun clock(minute: Int) = "%02d:%02d".format(minute / 60, minute % 60)

private fun Screen.pickTime(minute: Int, f: (Int) -> Unit) =
    TimePickerDialog(a, { _, h, m -> f(h * 60 + m) }, minute / 60, minute % 60, true).show()

private fun repeat(k: Int, unit: RepeatUnit) = if (k == 0) "Один раз" else every(k, unit)

/** «Профиль» → «Напоминания»: свои напоминания и предупреждения приложения. */
class RemindersScreen(a: MainActivity, st: Bundle) : Screen(a, st) {
    private val now = Instant.now()
    private val zone = ZoneId.systemDefault()

    override fun view(): View {
        val body = a.col().apply { setPadding(a.dp(14), a.dp(14), a.dp(14), a.dp(24)) }
        val notices = a.app.notices
        val list = book.reminders.values.sortedWith(compareBy({ Reminders.next(it, now, zone) == null }, { Reminders.next(it, now, zone) }, { it.id }))
        if (!notices.allowed && (list.any { it.on } || notices.percent > 0 || notices.days > 0)) body.addView(a.card().apply {
            setPadding(a.dp(16), a.dp(12), a.dp(16), a.dp(4))
            addView(a.tv("Телефон не показывает уведомления приложения. Напоминания будут видны только в приложении, на «Обзоре».", 15f, C.AMBER))
            addView(a.link("Включить уведомления") { a.askNotices() }, lp(WRAP, WRAP))
        }, lp().margins(a, b = 12))

        body.addView(a.card().apply {
            setPadding(0, a.dp(12), 0, a.dp(16))
            addView(head("Мои напоминания"))
            if (list.isEmpty()) addView(a.tv("Напишите, о чём и когда напомнить: например, «Передать показания счётчика» каждое 20-е число.", 14f, C.SUB)
                .apply { setPadding(a.dp(16), a.dp(4), a.dp(16), 0) })
            for (r in list) addView(item(r), lp())
            addView(a.button("Добавить напоминание") { a.push("reminder") }, lp().margins(a, 16, 12, 16, 0))
        }, lp().margins(a, b = 12))

        body.addView(a.card().apply {
            setPadding(0, a.dp(12), 0, a.dp(12))
            addView(head("Предупреждать"))
            val p = notices.percent
            addView(choice("О бюджете", if (p == 0) "Выключено" else if (p == 100) "Когда потрачен весь" else "Когда потрачено $p %") {
                a.sheet("Предупредить о бюджете", listOf(Item("Не предупреждать", checked = p == 0) { set { notices.percent = 0 } }) +
                    Alerts.PERCENTS.map { Item(if (it == 100) "Когда потрачен весь" else "Когда потрачено $it %", checked = it == p) { set(true) { notices.percent = it } } })
            }, lp())
            val d = notices.days
            addView(choice("О регулярной оплате", if (d == 0) "Выключено" else "За ${plural(d, "день", "дня", "дней")}") {
                a.sheet("Предупредить об оплате", listOf(Item("Не предупреждать", checked = d == 0) { set { notices.days = 0 } }) +
                    Alerts.DAYS.map { Item("За ${plural(it, "день", "дня", "дней")}", checked = it == d) { set(true) { notices.days = it } } })
            }, lp())
            if (p > 0 || d > 0) addView(choice("Время предупреждений", clock(notices.minute)) { pickTime(notices.minute) { m -> set { notices.minute = m } } }, lp())
        }, lp())
        return page(a.topBar("Напоминания", { a.pop() }), body)
    }

    private fun set(on: Boolean = false, f: () -> Unit) { f(); a.render(); if (on && !a.prefs.getBoolean("askedNotices", false)) a.askNotices() }

    private fun head(text: String) = a.tv(text, 17f, bold = true).apply { isAccessibilityHeading = true; setPadding(a.dp(16), 0, a.dp(16), a.dp(4)) }

    private fun choice(label: String, value: String, f: () -> Unit): View = a.row().apply {
        minimumHeight = a.dp(60)
        setPadding(a.dp(16), a.dp(6), a.dp(16), a.dp(6))
        addView(a.col().apply { addView(a.tv(label, 16f)); addView(a.tv(value, 14f, C.SUB)) }, lp(0, WRAP, 1f))
        addView(a.image(IconDrawable("right", C.SUB, a.dp(18))))
        click { f() }
    }

    private fun item(r: Reminder): View = a.row().apply {
        minimumHeight = a.dp(64)
        setPadding(a.dp(16), a.dp(8), a.dp(12), a.dp(8))
        val next = Reminders.next(r, now, zone)?.atZone(zone)
        addView(a.col().apply {
            addView(a.tv(r.text, 16f, if (r.on && (next != null || Reminders.due(r, now, zone) != null)) C.TEXT else C.SUB, true).apply { maxLines = 3; ellipsize = android.text.TextUtils.TruncateAt.END })
            addView(a.tv(repeat(r.every, r.unit) + ", " + clock(r.minute), 14f, C.SUB))
            addView(a.tv(when {
                Reminders.due(r, now, zone) != null -> "Наступило"
                !r.on -> "Выключено"
                next == null -> "Прошло"
                else -> "Следующее: ${next.toLocalDate().long()}"
            }, 14f, C.SUB))
        }, lp(0, WRAP, 1f))
        addView(a.toggle("", r.on) { on ->
            // обычное «один раз» в прошлом включить нельзя: открываем форму, чтобы выбрать новое время
            try { a.app.change { it.putReminder(r.copy(on = on), Instant.now(), zone) }; a.render() }
            catch (e: BookError) { a.push("reminder") { putLong("id", r.id) }; a.snackbar(e.message!!) }
        }.apply { contentDescription = "Включить: ${r.text}" }, lp(WRAP, WRAP))
        click { a.push("reminder") { putLong("id", r.id) } }
    }
}

/** Создание и правка напоминания. */
class ReminderScreen(a: MainActivity, st: Bundle) : FormScreen(a, st) {
    private val old get() = book.reminders[id]
    private val unit get() = RepeatUnit.valueOf(st.getString("unit")!!)

    private fun init() {
        if (st.containsKey("every")) return
        val r = old
        val soon = LocalDateTime.now().plusHours(1).truncatedTo(ChronoUnit.HOURS)
        st.putInt("every", r?.every ?: 0)
        st.putString("unit", (r?.unit ?: RepeatUnit.MONTH).name)
        st.putLong("date", (r?.start ?: soon.toLocalDate()).toEpochDay())
        st.putInt("minute", r?.minute ?: (soon.hour * 60))
        st.putString("text", r?.text ?: "")
    }

    override fun view(): View {
        if (id != 0L && old == null) return a.col().apply {
            addView(a.topBar("Напоминание", { a.pop() }), lp())
            addView(a.tv("Напоминания больше нет", 15f, C.SUB).apply { gravity = Gravity.CENTER; setPadding(0, a.dp(48), 0, 0) }, lp())
        }
        init()
        val actions = if (id == 0L) emptyArray() else arrayOf<View>(a.iconBtn("trash", "Удалить") {
            a.ask("Удалить напоминание?", null, "Удалить") { removeWithUndo("Напоминание удалено") { it.deleteReminder(id) } }
        })
        val form = card()
        val text = a.input(st.getString("text", ""), "О чём напомнить", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_MULTI_LINE) { st.putString("text", it); refresh() }
        text.filters = arrayOf(android.text.InputFilter.LengthFilter(200))
        text.background = null
        text.setPadding(0, a.dp(8), 0, a.dp(8))
        form.addView(row(64, center(IconDrawable("bell", C.TEXT, a.dp(22))), text), lp())
        form.addView(error("text"))
        form.addView(labelRow("date", if (st.getInt("every") == 0) "Дата" else "Начиная с", "${date.dow()}, ${date.long()}") {
            a.pickDate(date) { st.putLong("date", it.toEpochDay()); a.render() }
        }, lp())
        form.addView(labelRow("clock", "Время", clock(st.getInt("minute"))) { pickTime(st.getInt("minute")) { st.putInt("minute", it); a.render() } }, lp())
        form.addView(error("date"))
        repeatRows(form)
        return layout(title("Новое напоминание", "Напоминание", *actions), form, dated = false) {}
    }

    private fun repeatRows(form: LinearLayout) {
        val k = st.getInt("every")
        val presets = listOf(0 to unit, 1 to RepeatUnit.DAY, 1 to RepeatUnit.WEEK, 1 to RepeatUnit.MONTH, 1 to RepeatUnit.YEAR)
        val own = st.getBoolean("own") || k > 1
        form.addView(labelRow("updown", "Повторять", if (own) "Свой повтор" else repeat(k, unit)) {
            a.sheet("Повторять", presets.map { (n, u) ->
                Item(repeat(n, u), checked = !own && n == k && (n == 0 || u == unit)) { st.putBoolean("own", false); st.putInt("every", n); st.putString("unit", u.name); a.render() }
            } + Item("Свой…", checked = own) { st.putBoolean("own", true); if (k == 0) st.putInt("every", 2); a.render() })
        }, lp())
        if (own) {
            val field = Field(a, "Раз в сколько (от 1 до 999)", if (k == 0) "" else "$k", InputType.TYPE_CLASS_NUMBER) { st.putInt("every", it.toIntOrNull() ?: 0); st.putBoolean("own", true); refresh() }
            field.edit.filters = arrayOf(android.text.InputFilter.LengthFilter(3))
            form.addView(field.view, lp().margins(a, 16, 0, 16, 0))
            val units = RepeatUnit.entries
            form.addView(segments(listOf("Дни", "Недели", "Месяцы", "Годы"), units.indexOf(unit)) { st.putString("unit", units[it].name); a.render() }, lp())
        }
        form.addView(error("every"))
    }

    override fun refresh() = saveEnabled(st.getString("text", "").isNotBlank() && !(st.getBoolean("own") && st.getInt("every") == 0))

    override fun submit() {
        val r = Reminder(id, st.getString("text", ""), date, st.getInt("minute"), st.getInt("every"), unit)
        a.app.change { it.putReminder(r, Instant.now(), ZoneId.systemDefault()) }
    }

    override fun errorKey(message: String) = when {
        "Повтор" in message -> "every"
        "время" in message || "Дата" in message -> "date"
        "текст" in message || "Напишите" in message -> "text"
        else -> super.errorKey(message)
    }

    override fun done() { a.pop(); if (!a.prefs.getBoolean("askedNotices", false)) a.askNotices() }
}
