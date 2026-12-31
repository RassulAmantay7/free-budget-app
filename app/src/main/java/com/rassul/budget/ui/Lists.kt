package com.rassul.budget.ui

import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import com.rassul.budget.core.model.Txn
import com.rassul.budget.core.money.Currency
import com.rassul.budget.core.money.Money
import java.time.LocalDate
import java.time.YearMonth

/** Строки списка операций. */
sealed class Line {
    object Gap : Line()
    class Note(val text: String) : Line()
    class Custom(val make: () -> View) : Line()
    class Day(val date: LocalDate, val net: Long) : Line()
    class Month(val month: YearMonth, val net: Long) : Line()
    class Group(val categoryId: Long, val amount: Long, val count: Int) : Line()
    /** [mode]: 0 — в блоке дня/месяца, 1 — под категорией, 2 — в поиске (дата в подписи). */
    class Op(val t: Txn, val mode: Int) : Line()
}

/** Список с переиспользованием строк: тысячи операций не раздуваются разом. */
/** [cur] — валюта итогов в заголовках. */
fun Screen.txnList(lines: List<Line>, cur: Currency, state: Bundle = st): ListView = ListView(a).apply {
    divider = null
    selector = a.shape(0, 0)
    isVerticalScrollBarEnabled = true
    adapter = LineAdapter(this@txnList, lines, cur)
    clipToPadding = false
    setPadding(0, 0, 0, fabSpace)
    setSelectionFromTop(state.getInt("pos"), state.getInt("off"))
    setOnScrollListener(object : AbsListView.OnScrollListener {
        override fun onScrollStateChanged(v: AbsListView, state: Int) {}
        override fun onScroll(v: AbsListView, first: Int, visible: Int, total: Int) {
            val top = v.getChildAt(0) ?: return
            state.putInt("pos", first)
            state.putInt("off", top.top - v.paddingTop)
        }
    })
}

private class Holder(val icon: ImageView?, val title: TextView, val sub: TextView, val right: TextView)

private class LineAdapter(val s: Screen, val lines: List<Line>, val cur: Currency) : BaseAdapter() {
    private val a = s.a
    private val book = s.book

    override fun getCount() = lines.size
    override fun getItem(i: Int) = lines[i]
    override fun getItemId(i: Int) = i.toLong()
    override fun getViewTypeCount() = 5
    override fun getItemViewType(i: Int) = when (lines[i]) {
        is Line.Op -> 0
        is Line.Group -> 1
        is Line.Day -> 2
        is Line.Month -> 3
        is Line.Gap -> 4
        else -> android.widget.Adapter.IGNORE_ITEM_VIEW_TYPE
    }

    override fun areAllItemsEnabled() = false
    override fun isEnabled(i: Int) = false

    override fun getView(i: Int, old: View?, parent: ViewGroup): View = when (val l = lines[i]) {
        is Line.Gap -> old ?: View(a).apply { minimumHeight = a.dp(18); setBackgroundColor(C.BG) }
        is Line.Note -> a.tv(l.text, 15f, C.SUB).apply {
            gravity = Gravity.CENTER
            setPadding(a.dp(24), a.dp(32), a.dp(24), a.dp(32))
        }
        is Line.Custom -> l.make()
        is Line.Day -> header(old, "%02d".format(l.date.dayOfMonth), l.date.weekday(s.today),
            "${monthGenitive(l.date)} ${l.date.year}", l.net)
        is Line.Month -> header(old, l.month.short(), "", "${l.month.year}", l.net)
        is Line.Group -> group(old, l)
        is Line.Op -> op(old, l)
    }

    private fun header(old: View?, big: String, top: String, bottom: String, net: Long): View {
        val v = old ?: a.col().apply {
            setBackgroundColor(C.CARD)
            val row = a.row().apply { minimumHeight = a.dp(60); setPadding(a.dp(16), a.dp(6), a.dp(19), a.dp(6)) }
            val title = a.tv("", 32f).apply { includeFontPadding = false }
            val col = a.col()
            val t = a.tv("", 13f, C.TEXT)
            val b = a.tv("", 12f, C.SUB)
            col.addView(t)
            col.addView(b)
            val right = a.tv("", 16f, bold = true)
            row.addView(title, lp(WRAP, WRAP).margins(a, r = 14))
            row.addView(col, lp(0, WRAP, 1f))
            row.addView(right)
            addView(row, lp())
            addView(a.line(16, 16))
            tag = arrayOf(title, t, b, right)
        }
        @Suppress("UNCHECKED_CAST")
        val h = v.tag as Array<TextView>
        h[0].text = big
        h[1].text = top
        h[1].visibility = if (top.isEmpty()) View.GONE else View.VISIBLE
        h[2].text = bottom
        h[3].text = Money.show(net, cur)
        v.isAccessibilityHeading = true
        return v
    }

    private fun row(iconSize: Int): Pair<LinearLayout, Holder> {
        val row = a.row().apply { setBackgroundColor(C.CARD); setPadding(a.dp(17), a.dp(10), a.dp(19), a.dp(10)) }
        val icon = ImageView(a)
        val col = a.col()
        val title = a.tv("", 16f).oneLine()
        val sub = a.tv("", 14f, C.SUB).oneLine()
        col.addView(title)
        col.addView(sub)
        val right = a.tv("", 16f)
        row.addView(icon, lp(a.dp(iconSize), a.dp(iconSize)).margins(a, r = 17))
        row.addView(col, lp(0, WRAP, 1f))
        row.addView(right, lp(WRAP, WRAP).margins(a, l = 8))
        return row to Holder(icon, title, sub, right)
    }

    private fun group(old: View?, l: Line.Group): View {
        val v = old ?: a.col().apply {
            val (r, h) = row(34)
            r.minimumHeight = a.dp(64)
            h.sub.textSize = 12.5f
            addView(r, lp())
            addView(a.line(1, 0))
            tag = h
        }
        val h = v.tag as Holder
        val cat = book.categories[l.categoryId]
        h.icon!!.setImageDrawable(s.catIcon(cat))
        h.title.text = cat?.name ?: "?"
        h.sub.text = ops(l.count)
        h.right.text = Money.show(l.amount, cur)
        return v
    }

    private fun op(old: View?, l: Line.Op): View {
        val v = old ?: row(34).let { (r, h) -> r.tag = h; r.foreground = a.ripple(); r }
        val h = v.tag as Holder
        val t = l.t
        val cat = book.categories[t.categoryId]
        val look = s.look(t, cur)
        val nested = l.mode == 1
        h.icon!!.visibility = if (nested) View.INVISIBLE else View.VISIBLE
        if (!nested) h.icon.setImageDrawable(s.catIcon(cat, badge = true))
        v.minimumHeight = a.dp(if (nested) 58 else 64)
        if (nested) {
            h.title.text = "%02d %s %d, %s".format(t.date.dayOfMonth, monthGenitive(t.date), t.date.year, t.date.weekday(s.today))
            h.title.textSize = 14.5f
            h.title.maxLines = 2
        } else h.title.text = look.title
        val note = t.note.replace('\n', ' ')
        val sub = listOfNotNull(t.date.long().takeIf { l.mode == 2 }, look.route, note.ifEmpty { null }).joinToString(" · ")
        h.sub.text = sub
        h.sub.visibility = if (sub.isEmpty()) View.GONE else View.VISIBLE
        h.right.text = look.money
        h.right.setTextColor(look.color)
        v.contentDescription = listOfNotNull(look.title, look.route, look.word, look.money, t.date.long(), note.ifEmpty { null }).joinToString(", ")
        v.isFocusable = false
        v.setOnClickListener { a.push("txn") { putLong("id", t.id) } }
        return v
    }
}
