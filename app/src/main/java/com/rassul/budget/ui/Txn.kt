package com.rassul.budget.ui

import android.os.Bundle
import android.view.Gravity
import android.view.View
import com.rassul.budget.MainActivity
import com.rassul.budget.core.ledger.Ledger
import com.rassul.budget.core.model.Book
import com.rassul.budget.core.model.BookError
import com.rassul.budget.core.model.Category
import com.rassul.budget.core.model.Kind
import com.rassul.budget.core.model.Txn
import com.rassul.budget.core.money.Money
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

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
        val move = t.transferId?.let { book.transfer(it) }
        val actions = ArrayList<View>()
        if (!adjust && move?.whole != false) {
            if (t.person == null) actions += a.iconBtn("copy", "Копировать") { a.push("edit") { putLong("copy", t.id) } }
            actions += a.iconBtn("edit", "Изменить") { a.push("edit") { putLong("id", t.id) } }
        }
        actions += a.iconBtn("trash", "Удалить") { delete(t) }

        val body = a.col().apply { setBackgroundColor(C.CARD); setPadding(a.dp(20), a.dp(16), a.dp(20), a.dp(20)) }
        fun row(icon: View, content: View) = body.addView(a.row().apply {
            minimumHeight = a.dp(52)
            addView(icon, lp(a.dp(40), a.dp(40)).margins(a, r = 16))
            addView(content, lp(0, WRAP, 1f))
        }, lp())
        fun small(name: String) = a.image(IconDrawable(name, C.SUB, a.dp(24))).apply { scaleType = android.widget.ImageView.ScaleType.CENTER }
        fun pair(name: String, value: String) = body.addView(a.col().apply {
            setPadding(a.dp(56), a.dp(4), 0, a.dp(8))
            addView(a.tv(name, 13f, C.SUB))
            addView(a.tv(value, 17f))
        }, lp())
        fun head(c: Category?, title: String, sub: String) = row(a.image(catIcon(c, 40)), a.col().apply {
            addView(a.tv(title, 20f, bold = true))
            addView(a.tv(sub, 13f, C.SUB))
        })
        fun big(text: String, color: Int) = body.addView(a.tv(text, 32f, color, true).apply { setPadding(a.dp(56), a.dp(4), 0, a.dp(8)) }, lp())
        fun money(x: Txn) = unsigned(x.amount, book.currencyOf(x), true)
        fun note() { if (t.note.isNotEmpty()) row(small("note"), a.tv(t.note).apply { setTextIsSelectable(true) }) }
        fun date() = row(small("date"), a.tv("${t.date.long()}, ${t.date.weekday(today)}"))
        fun regular() {
            val rule = t.ruleId ?: return
            if (rule !in book.rules) row(small("updown"), a.tv("Регулярная операция"))
            else body.addView(a.link("Регулярная операция") { a.push("rule") { putLong("id", rule) } }
                .apply { gravity = Gravity.CENTER_VERTICAL; setPadding(a.dp(56), 0, 0, 0) }, lp())
        }

        if (move != null) {
            val out = move.out
            val into = move.into
            head(book.categories[(out ?: into)?.categoryId ?: t.categoryId], "Перевод", book.transferRoute(t.transferId!!))
            (out ?: into)?.let { big(money(it), C.TEXT) }
            fun name(x: Txn?) = x?.let { book.wallets[it.walletId]?.name } ?: "кошелёк удалён"
            pair("Откуда", name(out))
            pair("Куда", name(into))
            out?.let { pair("Списано", money(it)) }
            into?.let { pair("Зачислено", money(it)) }
            if (out != null && into != null) {
                val from = book.currencyOf(out)
                val to = book.currencyOf(into)
                if (from != to) pair("Курс перевода", rateText(from, to, BigDecimal.valueOf(into.amount, to.exp)
                    .divide(BigDecimal.valueOf(-out.amount, from.exp), MathContext(6, RoundingMode.HALF_UP)).stripTrailingZeros().toPlainString()))
            }
            move.fee?.let { pair("Комиссия", money(it)) }
            date()
            note()
            regular()
        } else {
            if (t.person != null) head(cat, t.person!!, if (t.amount < 0) "Дал в долг" else "Вернули долг")
            else head(cat, cat?.let { Ledger.categoryPath(book, it) } ?: "?", if (t.amount < 0) "Расход" else "Доход")
            big(money(t), amountColor(t.amount))
            t.orig?.let { o ->
                val c = book.currencyOf(t)
                body.addView(a.tv("Введено: ${Money.show(o.amount, o.currency, symbol = true)} по курсу ${rateText(o.currency, c, o.rate)}", 14f, C.SUB)
                    .apply { setPadding(a.dp(56), 0, 0, a.dp(8)) }, lp())
            }
            note()
            date()
            row(a.image(walletIcon(wallet, 28)).apply { scaleType = android.widget.ImageView.ScaleType.CENTER }, a.tv(wallet?.name ?: "?"))
            if (t.excludeReport) row(small("eyeoff"), a.tv("Не учитывается в отчёте"))
            regular()
            if (adjust) body.addView(a.tv("Корректировку остатка можно только удалить.", 13f, C.SUB).apply { setPadding(0, a.dp(8), 0, 0) }, lp())
        }
        return page(a.topBar(if (move != null) "Перевод" else "Операция", { a.pop() }, *actions.toTypedArray()), body)
    }

    private fun delete(t: Txn) =
        removeWithUndo(if (t.transferId != null) "Перевод удалён" else "Операция удалена") { it.deleteTxns(setOf(t.id)) }
}

/** Удалить, уйти с экрана и предложить «Отменить»: отмена — это запись прежнего снимка. */
fun Screen.removeWithUndo(text: String, remove: (Book) -> Book) {
    val old = book
    val after = a.app.change(remove)
    a.pop()
    a.snackbar(text, "Отменить") {
        try {
            a.app.change { if (it === after) old else throw BookError("Отменить уже нельзя: после удаления были другие изменения") }
            a.render()
        } catch (e: BookError) { a.message(e.message!!) }
    }
}

/** Пустой экран: короткое объяснение и кнопка. */
fun Screen.emptyState(text: String, button: String, f: () -> Unit): View = a.col().apply {
    gravity = Gravity.CENTER_HORIZONTAL
    setPadding(a.dp(24), a.dp(48), a.dp(24), a.dp(24))
    addView(a.tv(text, 15f, C.SUB).apply { gravity = Gravity.CENTER }, lp().margins(a, b = 20))
    addView(a.button(button, f = f), lp(WRAP, WRAP))
}
