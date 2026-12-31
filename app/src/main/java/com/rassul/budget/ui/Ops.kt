package com.rassul.budget.ui

import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import com.rassul.budget.MainActivity
import com.rassul.budget.core.ledger.Ledger
import com.rassul.budget.core.ledger.Overview
import com.rassul.budget.core.ledger.Report
import com.rassul.budget.core.model.Kind
import com.rassul.budget.core.model.Txn
import com.rassul.budget.core.model.Wallet
import com.rassul.budget.core.model.foldName
import com.rassul.budget.core.money.Calculator
import com.rassul.budget.core.money.Money
import com.rassul.budget.core.period.Period
import com.rassul.budget.core.period.PeriodType
import java.time.LocalDate

/** Кошелёк, выбранный на «Операциях»; null — «Итого». */
fun Screen.opsWallet(): Wallet? = book.wallets[a.prefs.getLong("opsWallet", -1)]

/** Общее для «Операций» и отчётов: кошелёк, вид периода и лента вкладок. Выбор у них один и тот же. */
abstract class PeriodScreen(a: MainActivity, st: Bundle) : Screen(a, st) {
    protected val type get() = PeriodType.valueOf(a.prefs.getString("opsType", "MONTH")!!)
    protected val byCat get() = a.prefs.getBoolean("opsByCat", false)
    /** Вкладка: 0 — текущий период, −1 — прошлый, 1 — будущее. */
    protected val tab get() = st.getInt("tab")

    protected fun custom() = Period.custom(
        LocalDate.ofEpochDay(a.prefs.getLong("opsFrom", today.toEpochDay())),
        LocalDate.ofEpochDay(a.prefs.getLong("opsTo", today.toEpochDay())),
    )

    /** Период выбранной вкладки (кроме «будущего»). */
    protected fun period(first: LocalDate?, k: Int): Period = when (type) {
        PeriodType.ALL -> Period.all(first, today)
        PeriodType.CUSTOM -> custom()
        else -> Period.of(type, today).shift(minOf(k, 0).toLong())!!
    }

    protected fun firstDate(wallet: Wallet?): LocalDate? {
        val v = book.view(wallet?.id)
        val ids = Ledger.scope(v, wallet?.id).mapTo(HashSet()) { it.id }
        return v.txns.values.asSequence().filter { it.walletId in ids }.minOfOrNull { it.date }
    }

    protected fun pill(wallet: Wallet?): View = a.row().apply {
        background = a.shape(C.PRESS, 24)
        setPadding(a.dp(8), a.dp(4), a.dp(10), a.dp(4))
        minimumHeight = a.dp(48)
        addView(a.image(walletIcon(wallet, 24)), lp(WRAP, WRAP).margins(a, r = 8))
        addView(a.tv(wallet?.name ?: "Итого", 15.5f, bold = true).oneLine().apply { maxWidth = a.dp(150) })
        addView(a.image(IconDrawable("updown", C.SUB, a.dp(16))), lp(WRAP, WRAP).margins(a, l = 6))
        contentDescription = "Кошелёк: ${wallet?.name ?: "Итого"}. Выбрать"
        click(24) { chooseWallet(wallet) }
    }

    private var pager: Pager? = null
    private var shown: List<Int> = emptyList()

    /**
     * Шапка (полоса [bar], баланс, вкладки) и под ней листатель периодов. Листание меняет только выбранную вкладку:
     * шапка не перестраивается, у каждого периода своё место прокрутки.
     */
    protected fun periods(bar: View, wallet: Wallet?, first: LocalDate?, balance: Boolean = true, future: Boolean = false, make: (Int, Bundle) -> View): View {
        val items = items(first, future)
        val start = items.indexOfFirst { it.first == tab }.takeIf { it >= 0 } ?: items.indexOfFirst { it.first == 0 }
        st.putInt("tab", items[start].first)
        shown = items.map { it.first }

        val strip = Strip(items.map { it.second }, start) { pager?.go(it) }
        val jump = FrameLayout(a).apply {
            addView(View(a).apply { background = a.shape(0xCC3A3A3C.toInt(), 20) }, FrameLayout.LayoutParams(a.dp(40), a.dp(40), Gravity.CENTER))
            addView(a.image(IconDrawable("ffwd", C.TEXT, a.dp(20))), FrameLayout.LayoutParams(a.dp(20), a.dp(20), Gravity.CENTER))
            contentDescription = "К текущему периоду"
            visibility = if (items[start].first < 0) View.VISIBLE else View.GONE
            click(24) { toCurrent() }
        }
        val pages = Pager(a, items.size, start, { i ->
            val k = items[i].first
            make(k, st.getBundle("p:$k") ?: Bundle().also { st.putBundle("p:$k", it) })
        }) { i ->
            st.putInt("tab", items[i].first)
            strip.select(i)
            jump.visibility = if (items[i].first < 0) View.VISIBLE else View.GONE
        }
        pager = pages

        return a.col().apply {
            addView(a.col().apply {
                setBackgroundColor(C.CARD)
                addView(bar, lp())
                if (balance) {
                    addView(a.tv("Баланс", 13f, C.SUB).apply { gravity = Gravity.CENTER }, lp())
                    addView(a.tv(Money.show(totalBalance(wallet?.id), wallet?.currency ?: book.mainCurrency(), symbol = true), 19f, bold = true).apply { gravity = Gravity.CENTER }, lp())
                }
                addView(strip, lp())
                addView(a.line())
            }, lp())
            addView(FrameLayout(a).apply {
                addView(pages, FrameLayout.LayoutParams(MATCH, MATCH))
                addView(jump, FrameLayout.LayoutParams(a.dp(48), a.dp(48), Gravity.TOP or Gravity.END).apply { setMargins(0, a.dp(4), a.dp(8), 0) })
            }, lp(MATCH, 0, 1f))
        }
    }

    protected fun toCurrent() { pager?.go(shown.indexOf(0)) }

    /** Отступ сверху на прошлых периодах, чтобы кнопка «К текущему» не закрывала суммы. */
    protected fun underJump(k: Int, dp: Int) = a.dp(if (k < 0) maxOf(dp, 56) else dp)

    /** Лента вкладок: выбранная — по центру, переключение перекрашивает и прокручивает. */
    private inner class Strip(names: List<String>, private var selected: Int, onClick: (Int) -> Unit) : HorizontalScrollView(a) {
        private val row = a.row().apply { gravity = Gravity.CENTER_HORIZONTAL }

        init {
            isHorizontalScrollBarEnabled = false
            isFillViewport = true
            names.forEachIndexed { i, text ->
                row.addView(a.col().apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                    minimumWidth = a.dp(140)
                    addView(a.tv(text, 14f, C.SUB, true).apply {
                        gravity = Gravity.CENTER; minHeight = a.dp(45); setPadding(a.dp(22), 0, a.dp(22), 0)
                    }, lp(WRAP, WRAP))
                    addView(View(a), lp(a.dp(100), a.dp(3)))
                    click { onClick(i) }
                }, lp(WRAP, WRAP))
            }
            addView(row)
            mark(selected, true)
            addOnLayoutChangeListener { _, l, _, r, _, ol, _, or, _ -> if (r - l != or - ol) scrollTo(center(selected), 0) }
        }

        private fun mark(i: Int, on: Boolean) {
            val cell = row.getChildAt(i) as LinearLayout
            cell.isSelected = on
            (cell.getChildAt(0) as android.widget.TextView).setTextColor(if (on) C.TEXT else C.SUB)
            cell.getChildAt(1).setBackgroundColor(if (on) C.TEXT else 0)
        }

        private fun center(i: Int) = row.getChildAt(i).let { it.left + it.width / 2 - width / 2 }

        fun select(i: Int) {
            mark(selected, false)
            selected = i
            mark(i, true)
            smoothScrollTo(center(i), 0)
        }
    }

    protected fun chooseWallet(selected: Wallet?) {
        fun pick(id: Long) { a.prefs.edit().putLong("opsWallet", id).apply(); reset(); a.render() }
        val total = Money.show(totalBalance(), book.mainCurrency(), symbol = true)
        a.sheet("Кошелёк", listOf(Item("Итого", walletIcon(null), total, selected == null) { pick(-1) }) +
            book.ordered().filter { !it.archived || it.id == selected?.id }.map { w ->
                Item(w.name, walletIcon(w), Money.show(totalBalance(w.id), w.currency, symbol = true), w.id == selected?.id) { pick(w.id) }
            })
    }

    protected fun periodName(t: PeriodType) = when (t) {
        PeriodType.DAY -> "День"
        PeriodType.WEEK -> "Неделя"
        PeriodType.MONTH -> "Месяц"
        PeriodType.QUARTER -> "Квартал"
        PeriodType.YEAR -> "Год"
        PeriodType.ALL -> "Всё время"
        PeriodType.CUSTOM -> "Свой период"
    }

    private fun setType(t: PeriodType) {
        a.prefs.edit().putString("opsType", t.name).apply()
        st.putInt("tab", 0); reset(); a.render()
    }

    protected fun choosePeriod() = a.sheet("Период", PeriodType.entries.map { t ->
        Item(periodName(t), checked = t == type) {
            if (t != PeriodType.CUSTOM) setType(t)
            else {
                a.message2("Выберите первый день периода") {
                    a.pickDate(custom().from) { from ->
                        a.message2("Теперь последний день") {
                            a.pickDate(maxOf(from, custom().to)) { to ->
                                a.prefs.edit().putLong("opsFrom", minOf(from, to).toEpochDay()).putLong("opsTo", maxOf(from, to).toEpochDay()).apply()
                                setType(PeriodType.CUSTOM)
                            }
                        }
                    }
                }
            }
        }
    })

    protected fun reset() { st.keySet().filter { it.startsWith("p:") }.forEach(st::remove) }

    private fun label(t: PeriodType, k: Int, p: Period): String {
        val near = when (t) {
            PeriodType.DAY -> "СЕГОДНЯ" to "ВЧЕРА"
            PeriodType.WEEK -> "НА ЭТОЙ НЕДЕЛЕ" to "НА ПРОШЛОЙ НЕДЕЛЕ"
            PeriodType.MONTH -> "В ЭТОМ МЕСЯЦЕ" to "В ПРОШЛОМ МЕСЯЦЕ"
            PeriodType.QUARTER -> "В ЭТОМ КВАРТАЛЕ" to "В ПРОШЛОМ КВАРТАЛЕ"
            else -> "В ЭТОМ ГОДУ" to "В ПРОШЛОМ ГОДУ"
        }
        return when {
            k == 0 -> near.first
            k == -1 -> near.second
            t == PeriodType.DAY -> p.from.slash()
            t == PeriodType.WEEK -> "${p.from.dm()} – ${p.to.dm()}"
            t == PeriodType.MONTH -> "${p.from.monthValue}/${p.from.year}"
            t == PeriodType.QUARTER -> "${(p.from.monthValue - 1) / 3 + 1} КВ. ${p.from.year}"
            else -> "${p.from.year}"
        }
    }

    private fun items(first: LocalDate?, future: Boolean): List<Pair<Int, String>> {
        val t = type
        val items = ArrayList<Pair<Int, String>>()
        if (t == PeriodType.ALL) items += 0 to "ВСЕ ОПЕРАЦИИ"
        else if (t == PeriodType.CUSTOM) items += custom().let { 0 to "${it.from.slash()} – ${it.to.slash()}" }
        else {
            val now = Period.of(t, today)
            // не больше 120 прошлых вкладок; более старое — через «Всё время» или «Свой период»
            var k = 0
            var p = now
            while (k > -120 && (k > -1 || (first != null && p.from > first))) {
                k--
                p = now.shift(k.toLong())!!
                items += k to label(t, k, p)
            }
            items.reverse()
            items += 0 to label(t, 0, now)
        }
        if (future) items += 1 to "ПЛАНЫ НА БУДУЩЕЕ"
        return items
    }
}

class OpsScreen(a: MainActivity, st: Bundle) : PeriodScreen(a, st) {
    override fun view(): View {
        val wallet = opsWallet()
        val first = firstDate(wallet)
        return periods(bar(wallet), wallet, first, future = true) { k, state ->
            txnList(lines(wallet, first, k), wallet?.currency ?: book.mainCurrency(), state)
        }
    }

    private fun bar(wallet: Wallet?): View = FrameLayout(a).apply {
        addView(pill(wallet), FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER))
        addView(a.row().apply {
            addView(a.iconBtn("search", "Поиск") { a.push("search") })
            addView(a.iconBtn("more", "Меню") { menu(wallet) })
        }, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.END or Gravity.CENTER_VERTICAL))
        minimumHeight = a.dp(60)
    }

    private fun menu(wallet: Wallet?) {
        val items = mutableListOf(
            Item("Период", IconDrawable("date", C.TEXT, a.dp(24)), periodName(type)) { choosePeriod() },
            Item(if (byCat) "Показать по операциям" else "Показать по категориям", IconDrawable(if (byCat) "note" else "box", C.TEXT, a.dp(24))) {
                a.prefs.edit().putBoolean("opsByCat", !byCat).apply(); reset(); a.render()
            },
            Item("Сегодня", IconDrawable("check", C.TEXT, a.dp(24))) { toCurrent() },
        )
        if (wallet != null) items += Item("Исправить остаток", IconDrawable("adjust", C.TEXT, a.dp(24))) { a.push("adjust") { putLong("id", wallet.id) } }
        a.sheet("Операции", items)
    }

    private fun lines(wallet: Wallet?, first: LocalDate?, k: Int): List<Line> {
        val future = k == 1
        val period = if (future) Period.custom(minOf(today.plusDays(1), Period.MAX_DATE), Period.MAX_DATE) else period(first, k)
        val h = Ledger.history(book.view(wallet?.id), wallet?.id, period, today)
        val days = if (future) h.days else h.days.filter { it.date <= today }
        val txns = days.flatMap { it.txns }
        val out = ArrayList<Line>(txns.size + days.size * 2 + 4)
        if (future) out += Line.Note("Операции с датой позже сегодняшней. В остаток они пока не входят.")
        else out += Line.Custom { summary(h.inflow, h.outflow, Overview.sum(txns), wallet, k) }

        fun gap() { out += Line.Gap }
        if (txns.isEmpty()) {
            gap()
            out += Line.Note(if (book.txns.isEmpty()) "Операций пока нет. Нажмите «+», чтобы добавить первую." else "За этот период операций нет")
        } else if (byCat) {
            for (g in Overview.byCategory(txns)) {
                gap()
                out += Line.Group(g.categoryId, g.amount, g.txns.size)
                g.txns.forEach { out += Line.Op(it, 1) }
            }
        } else if (period.type == PeriodType.ALL || period.type == PeriodType.YEAR) {
            for (m in Overview.byMonth(txns)) {
                gap()
                out += Line.Month(m.month, m.net)
                m.txns.forEach { out += Line.Op(it, 2) }
            }
        } else for (d in days) {
            gap()
            out += Line.Day(d.date, d.net)
            d.txns.forEach { out += Line.Op(it, 0) }
        }
        return out
    }

    private fun summary(inflow: Long, outflow: Long, net: Long, wallet: Wallet?, k: Int): View = a.col().apply {
        val cur = wallet?.currency ?: book.mainCurrency()
        setBackgroundColor(C.CARD)
        setPadding(a.dp(16), underJump(k, 24), a.dp(19), a.dp(16))
        fun pair(name: String, value: Long, color: Int) = a.row().apply {
            addView(a.tv(name, 16f, C.SUB), lp(0, WRAP, 1f))
            addView(a.tv(Money.show(value, cur), 16f, color))
        }
        addView(pair("Доходы", inflow, C.BLUE), lp())
        addView(pair("Расходы", outflow, C.RED), lp())
        addView(View(a).apply { setBackgroundColor(C.PRESS) }, lp(a.dp(142), a.dp(1)).margins(a, t = 3, b = 3).apply { gravity = Gravity.END })
        addView(a.tv(Money.show(net, cur), 16f, bold = true).apply { gravity = Gravity.END; contentDescription = "Разница $text" }, lp())
        addView(a.tv("Просмотр отчёта за этот период", 14.5f, C.GREEN, true).apply {
            gravity = Gravity.CENTER
            minHeight = a.dp(48)
            setPadding(a.dp(18), a.dp(8), a.dp(18), a.dp(8))
            background = a.shape(C.GREEN_DIM, 24)
            click(24) { a.push("report") { putInt("tab", k) } }
        }, lp(WRAP, WRAP).margins(a, t = 14).apply { gravity = Gravity.CENTER_HORIZONTAL })
    }
}

private fun MainActivity.message2(text: String, next: () -> Unit) {
    android.app.AlertDialog.Builder(this).setMessage(text).setNegativeButton("Отмена", null).setPositiveButton("Выбрать") { _, _ -> next() }.show()
}

/** Отчётные операции категории вместе с подкатегориями за период: из «Наибольших расходов» и отчёта. */
class CategoryOpsScreen(a: MainActivity, st: Bundle) : Screen(a, st) {
    override fun view(): View {
        val cat = st.getLong("cat")
        val period = Period.custom(LocalDate.ofEpochDay(st.getLong("from")), LocalDate.ofEpochDay(st.getLong("to")))
        val wallet = book.wallets[st.getLong("wallet", -1)]
        val cur = wallet?.currency ?: book.mainCurrency()
        val list = Report.operations(book.view(wallet?.id), wallet?.id, period, Kind.valueOf(st.getString("kind", "EXPENSE")), today)
            .filter { it.categoryId == cat || book.categories[it.categoryId]?.parentId == cat }
        val lines = ArrayList<Line>()
        lines += Line.Note("${period.from.slash()} – ${period.to.slash()}\n${ops(list.size)}, " +
            unsigned(Overview.sum(list), cur, symbol = true))
        list.forEach { lines += Line.Op(it, 2) }
        return a.col().apply {
            addView(a.topBar(book.categories[cat]?.name ?: "Категория", { a.pop() }), lp())
            addView(txnList(lines, cur), lp(MATCH, 0, 1f))
        }
    }
}

fun Screen.openCategory(id: Long, kind: Kind, p: Period, wallet: Wallet?) = a.push("catops") {
    putLong("cat", id); putString("kind", kind.name); putLong("from", p.from.toEpochDay()); putLong("to", p.to.toEpochDay()); putLong("wallet", wallet?.id ?: -1)
}

class SearchScreen(a: MainActivity, st: Bundle) : Screen(a, st) {
    override fun view(): View {
        val wallet = opsWallet()
        val cur = wallet?.currency ?: book.mainCurrency()
        val v = book.view(wallet?.id)
        val ids = Ledger.scope(v, wallet?.id).mapTo(HashSet()) { it.id }
        val names = book.categories.mapValues { foldName(Ledger.categoryPath(book, it.value)) }
        val all: List<Pair<Txn, String>> by lazy {
            v.txns.values.filter { it.walletId in ids }.sortedWith(Overview.NEWEST).map { it to foldName(it.note) }
        }
        val results = FrameLayout(a)
        val root = a.col()
        lateinit var from: Field
        lateinit var to: Field

        fun limit(key: String, field: Field): Long? {
            val s = st.getString(key, "")
            if (s.isBlank()) { field.error(null); return null }
            return when (val r = Calculator.eval(s, cur.exp, signed = true)) {
                is Calculator.Ok -> { field.error(null); r.units }
                is Calculator.Bad -> { field.error(Calculator.message(r.error, cur)); null }
            }
        }
        fun run() {
            val q = foldName(st.getString("q", ""))
            val min = limit("min", from)
            val max = limit("max", to)
            val kind = st.getInt("kind")
            results.removeAllViews()
            if (q.isEmpty() && min == null && max == null && kind == 0) {
                results.addView(a.tv("Введите текст заметки или категории, сумму или выберите вид", 15f, C.SUB).apply {
                    gravity = Gravity.CENTER; setPadding(a.dp(24), a.dp(24), a.dp(24), a.dp(24))
                })
                return
            }
            val found = all.filter { (t, note) ->
                val size = Math.abs(t.amount)
                (q.isEmpty() || q in note || names[t.categoryId]?.contains(q) == true) &&
                    (min == null || size >= min) && (max == null || size <= max) &&
                    (kind == 0 || book.kindOf(t) == if (kind == 1) Kind.EXPENSE else Kind.INCOME)
            }.map { it.first }
            val lines = ArrayList<Line>(found.size + 1)
            // перевод — не доход и не расход
            val moved = found.filter { book.kindOf(it) != Kind.TRANSFER }
            lines += Line.Note(if (found.isEmpty()) "Ничего не найдено" else "Найдено: ${ops(found.size)}\n" +
                "Доходы ${Money.show(Overview.sum(moved.filter { it.amount > 0 }), cur)}, расходы ${unsigned(Overview.sum(moved.filter { it.amount < 0 }), cur)}\n" +
                "Итог ${Money.show(Overview.sum(found), cur, symbol = true)}")
            found.forEach { lines += Line.Op(it, 2) }
            results.addView(txnList(lines, cur))
        }
        val later = Runnable { st.remove("pos"); st.remove("off"); run() }
        fun typed(key: String): (String) -> Unit = { v -> st.putString(key, v); results.removeCallbacks(later); results.postDelayed(later, 250) }

        val form = a.col().apply { setBackgroundColor(C.CARD); setPadding(a.dp(16), a.dp(8), a.dp(16), a.dp(10)) }
        val text = a.input(st.getString("q", ""), "Заметка или категория", InputType.TYPE_CLASS_TEXT, typed("q"))
        form.addView(text, lp())
        val number = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
        from = Field(a, "Сумма от", st.getString("min", ""), number, typed("min"))
        to = Field(a, "Сумма до", st.getString("max", ""), number, typed("max"))
        form.addView(a.row().apply {
            gravity = Gravity.TOP
            addView(from.view, lp(0, WRAP, 1f).margins(a, r = 12))
            addView(to.view, lp(0, WRAP, 1f))
        }, lp())
        lateinit var chips: LinearLayout
        fun makeChips(): LinearLayout = a.chips(listOf("Все", "Расходы", "Доходы"), st.getInt("kind")) {
            st.putInt("kind", it)
            val i = form.indexOfChild(chips)
            form.removeViewAt(i)
            chips = makeChips()
            form.addView(chips, i, lp())
            later.run()
        }
        chips = makeChips()
        form.addView(chips, lp())
        root.addView(a.topBar("Поиск: ${wallet?.name ?: "Итого"}", { a.pop() }), lp())
        // в альбомной ориентации поля рядом с результатами, а не над ними
        val land = a.resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
        val body = LinearLayout(a).apply { orientation = if (land) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL }
        val formScroll = android.widget.ScrollView(a).apply { addView(form) }
        body.addView(formScroll, if (land) lp(0, MATCH, 1f) else lp())
        body.addView(results, if (land) lp(0, MATCH, 1f) else lp(MATCH, 0, 1f))
        root.addView(body, lp(MATCH, 0, 1f))
        run()
        return root
    }
}
