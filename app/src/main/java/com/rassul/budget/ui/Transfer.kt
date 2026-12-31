package com.rassul.budget.ui

import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import com.rassul.budget.MainActivity
import com.rassul.budget.core.model.BookError
import com.rassul.budget.core.model.Fx
import com.rassul.budget.core.model.Wallet
import com.rassul.budget.core.money.Calculator
import com.rassul.budget.core.money.Money

/**
 * Поля перевода: «wallet» → «to», суммы «expr» (списать), «expr2» (зачислить, при разных валютах) и «fee».
 * «manual» — код валюты, в которой сумму зачисления ввели сами; пока его нет, она считается по курсу.
 * Общее для перевода и регулярной операции.
 */
abstract class MoveForm(a: MainActivity, st: Bundle) : FormScreen(a, st) {
    protected open val moving get() = true
    protected val to get() = book.wallets[st.getLong("to")]
    protected val cross get() = wallet != null && to != null && wallet!!.currency != to!!.currency
    protected val manual get() = st.getString("manual") != null && st.getString("manual") == to?.currency?.code

    override fun currency(key: String) = if (!moving) entry else (if (key == "expr2") to else wallet)?.currency ?: book.mainCurrency()

    private fun usable(keep: Long) = book.ordered().filter { !it.archived || it.id == keep }

    /** Два кошелька и суммы; false — второго кошелька нет, вместо полей показано приглашение. */
    protected fun moveFields(form: LinearLayout): Boolean {
        if (to == null || st.getLong("to") == st.getLong("wallet"))
            st.putLong("to", usable(0).firstOrNull { it.id != st.getLong("wallet") }?.id ?: 0)
        val from = wallet
        val target = to
        if (from == null || target == null) {
            form.addView(a.tv("Для перевода нужен второй кошелёк", 16f, C.SUB).apply { gravity = Gravity.CENTER; setPadding(a.dp(16), a.dp(28), a.dp(16), a.dp(16)) }, lp())
            form.addView(a.button("Добавить кошелёк") { a.push("wallet") }, lp().margins(a, 16, 0, 16, 16))
            return false
        }
        fun walletRow(label: String, key: String, w: Wallet) = labelRow("purse", label, w.name) { choose(label, key) }
        form.addView(a.row().apply {
            addView(a.col().apply {
                addView(walletRow("С кошелька", "wallet", from), lp())
                addView(walletRow("На кошелёк", "to", target), lp())
            }, lp(0, WRAP, 1f))
            addView(a.iconBtn("updown", "Поменять кошельки местами", C.GREEN) {
                st.putLong("wallet", target.id); st.putLong("to", from.id); st.remove("manual"); a.render()
            }, lp(a.dp(48), a.dp(48)).margins(a, r = 4))
        }, lp())
        form.addView(error("from"))
        form.addView(error("to"))

        form.addView(amountRow("expr", badge(from.currency), if (cross) "Списать" else "Сумма"), lp())
        form.addView(error("amount"))
        if (cross) form.addView(amountRow("expr2", badge(target.currency), "Зачислится"), lp())
        return true
    }

    protected fun feeBox(): View = a.col().apply {
        setBackgroundColor(C.CARD)
        addView(amountRow("fee", badge(walletCurrency), "Комиссия", 22f), lp())
        addView(error("fee"))
    }

    private fun choose(title: String, key: String) {
        val current = st.getLong(key)
        a.sheet(title, usable(current).map { w ->
            Item(w.name, walletIcon(w), Money.show(totalBalance(w.id), w.currency, symbol = true), w.id == current) {
                val other = if (key == "to") "wallet" else "to"
                if (st.getLong(other) == w.id) st.putLong(other, current) // выбрали второй кошелёк — меняются местами
                st.putLong(key, w.id)
                st.remove("pad")
                a.render()
            }
        })
    }

    private val units get() = (eval("expr") as? Calculator.Ok)?.units

    /** Зачисление по курсу; null — нет курса, суммы или вышел ноль. */
    private fun suggestion(): Long? {
        val x = units ?: return null
        return try { Fx.convert(book, x, wallet!!.currency, to!!.currency)?.takeIf { it > 0 } } catch (e: BookError) { null }
    }

    override fun suggested(key: String) = key == "expr2" && !manual
    override fun typed(key: String) { if (key == "expr2") st.putString("manual", to!!.currency.code) }

    /** Пустая комиссия — ноль; null — ошибка. */
    private fun fee(): Long? = if (expr("fee").isEmpty()) 0L else (eval("fee", true) as? Calculator.Ok)?.units?.takeIf { it >= 0 }

    private fun intoInfo(): Info? {
        val from = wallet!!.currency
        val into = to!!.currency
        val x = suggestion()
        val missing = book.noRate(from, into)
        return when {
            manual -> Info("Введено вручную" + (x?.let { ", по курсу было бы ${Money.show(it, into, symbol = true)}" } ?: ""))
            missing != null -> Info("Укажите курс ${missing.code} или введите сумму →", true) { a.push("rates") }
            x != null -> Info("По курсу ${rateText(from, into, Fx.shown(book, from, into)!!)}")
            units != null -> Info("По курсу сумма не считается: введите её вручную", true)
            else -> null
        }
    }

    /** Перерисовать суммы перевода; true — можно сохранять. */
    protected fun refreshMove(): Boolean {
        if (wallet == null || to == null) return false
        show("expr", if (cross) "Списать" else "Сумма", C.TEXT, calcInfo("expr"))
        var into = units
        if (cross) {
            // стёртая сумма зачисления после закрытия калькулятора снова считается по курсу
            if (expr("expr2").isEmpty() && st.getString("pad") != "expr2") st.remove("manual")
            if (!manual) st.putString("expr2", suggestion()?.let { expression(it, to!!.currency) } ?: "")
            val result = eval("expr2")
            into = (result as? Calculator.Ok)?.units
            show("expr2", "Зачислится", C.TEXT, calcInfo("expr2", result), intoInfo())
        }
        val commission = eval("fee", true)
        val negative = commission is Calculator.Ok && commission.units < 0
        show("fee", "Комиссия", C.RED, if (negative) Info("Комиссия не может быть отрицательной", true) else calcInfo("fee", commission))
        return units != null && into != null && fee() != null
    }

    protected class Sums(val out: Long, val into: Long, val fee: Long)

    protected fun sums(): Sums {
        val out = units ?: throw BookError("Введите сумму")
        val into = if (cross) (eval("expr2") as? Calculator.Ok)?.units ?: throw BookError("Введите сумму зачисления") else out
        return Sums(out, into, fee() ?: throw BookError("Проверьте сумму комиссии"))
    }

    override fun errorKey(message: String) = when {
        "комисси" in message.lowercase() -> "fee"
        "с которого" in message -> "from"
        "на который" in message || "разных" in message -> "to"
        else -> super.errorKey(message)
    }
}

class TransferScreen(a: MainActivity, st: Bundle) : MoveForm(a, st) {
    override fun view(): View {
        val form = card()
        if (id == 0L) form.addView(kindSegments(), lp())
        val bar = title("Добавить перевод", "Изменить перевод")
        if (!moveFields(form)) return a.col().apply {
            addView(bar, lp())
            addView(form, lp().margins(a, t = 12))
        }
        return layout(bar, form) { column -> details(column, ::feeBox) }
    }

    override fun refresh() { if (wallet != null && to != null) saveEnabled(refreshMove()) }

    override fun submit() {
        val s = sums()
        val from = st.getLong("wallet")
        val target = st.getLong("to")
        val note = st.getString("note", "")
        a.app.change { it.putTransfer(from, target, s.out, s.into, s.fee, date, note, it.txns[id]?.transferId) }
    }
}
