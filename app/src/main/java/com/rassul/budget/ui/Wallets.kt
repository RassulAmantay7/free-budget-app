package com.rassul.budget.ui

import android.net.Uri
import android.os.Bundle
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import com.rassul.budget.MainActivity
import com.rassul.budget.core.model.BookError
import com.rassul.budget.core.model.DefaultCategories
import com.rassul.budget.core.model.Fx
import com.rassul.budget.core.model.Wallet
import com.rassul.budget.core.money.Calculator
import com.rassul.budget.core.money.Currency
import com.rassul.budget.core.money.Money

/** Клавиатура с цифрами, минусом и запятой. */
const val SIGNED = InputType.TYPE_CLASS_PHONE

class WalletsScreen(a: MainActivity, st: Bundle) : Screen(a, st) {
    override fun view(): View {
        val body = a.col()
        val total = a.tv("", 17f, bold = true)
        val counted = a.tv("", 13f, C.SUB)
        val missing = a.col()
        // меняется только итог и подписи под ним: список не перестраивается и не прыгает
        fun update() {
            total.text = Money.show(totalBalance(), book.mainCurrency(), symbol = true)
            val note = countedNote()
            counted.text = note ?: ""
            counted.visibility = if (note == null) View.GONE else View.VISIBLE
            missing.removeAllViews()
            missingNote()?.let { missing.addView(it, lp()) }
        }
        // на узком экране или крупном шрифте сумма уходит под название
        val narrow = a.resources.configuration.run { screenWidthDp < 400 || fontScale > 1.1f }
        fun row(w: Wallet) = a.row().apply {
            setBackgroundColor(C.CARD)
            minimumHeight = a.dp(68)
            setPadding(a.dp(16), a.dp(8), a.dp(if (w.archived) 16 else 8), a.dp(8))
            addView(a.image(walletIcon(w, 36)), lp(WRAP, WRAP).margins(a, r = if (narrow) 12 else 16))
            val x = totalBalance(w.id)
            val name = a.tv(w.name, 16f, bold = true).apply { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END }
            val sums = a.col().apply {
                gravity = if (narrow) Gravity.START else Gravity.END
                addView(a.tv(Money.show(x, w.currency, symbol = true), 16f, if (x < 0) C.RED else C.TEXT), lp(WRAP, WRAP))
                inMain(x, w.currency)?.let { addView(a.tv("≈ $it", 13f, C.SUB), lp(WRAP, WRAP)) }
            }
            if (narrow) addView(a.col().apply { addView(name); addView(sums, lp()) }, lp(0, WRAP, 1f))
            else {
                addView(name, lp(0, WRAP, 1f))
                addView(sums, lp(WRAP, WRAP).margins(a, l = 8))
            }
            if (!w.archived) {
                var switching = false
                lateinit var switch: android.widget.Switch
                switch = a.toggle("", !w.excludeTotal) { on ->
                    if (switching) return@toggle
                    try {
                        a.app.change { b -> b.editWallet(b.wallets.getValue(w.id).copy(excludeTotal = !on)) }
                    } catch (e: BookError) {
                        switching = true; switch.isChecked = !on; switching = false
                        a.message(e.message!!)
                    }
                    update()
                }
                switch.contentDescription = "Учитывать „${w.name}“ в итоге"
                switch.minWidth = a.dp(52)
                switch.gravity = Gravity.CENTER
                addView(switch, lp(WRAP, a.dp(56)).margins(a, l = 8))
            }
            click { a.push("wallet") { putLong("id", w.id) } }
        }
        body.addView(a.row().apply {
            setBackgroundColor(C.CARD)
            minimumHeight = a.dp(68)
            setPadding(a.dp(16), a.dp(8), a.dp(16), a.dp(8))
            addView(a.image(walletIcon(null, 36)), lp(WRAP, WRAP).margins(a, r = 16))
            addView(a.col().apply {
                addView(a.tv("Итого", 16f, bold = true))
                addView(counted)
            }, lp(0, WRAP, 1f))
            addView(total)
        }, lp().margins(a, t = 12))
        body.addView(missing, lp().margins(a, 16, 0, 16, 0))
        update()
        body.addView(a.link("Перевод между кошельками") { a.push("edit") { putInt("kind", 2) } }, lp().margins(a, 16, 4, 16, 8))
        val (archived, active) = book.ordered().partition { it.archived }
        active.forEach { body.addView(row(it), lp()); body.addView(a.line(68)) }
        if (archived.isNotEmpty()) {
            body.addView(a.tv("В архиве", 14f, C.SUB, true).apply { setPadding(a.dp(16), a.dp(20), a.dp(16), a.dp(8)); isAccessibilityHeading = true }, lp())
            archived.forEach { body.addView(row(it), lp()); body.addView(a.line(68)) }
        }
        body.addView(a.button("Добавить кошелёк", false) { a.push("wallet") }, lp().margins(a, 16, 20, 16, 24))
        return page(a.topBar("Кошельки", null), body)
    }
}

/** Сумма кошелька другой валюты в основной; null — та же валюта или нет курса. */
private fun Screen.inMain(x: Long, c: Currency): String? {
    val main = book.mainCurrency()
    if (c == main) return null
    val v = try { Fx.convert(book, x, c, main) } catch (e: BookError) { null }
    return v?.let { Money.show(it, main, symbol = true) }
}

private const val PICK_PHOTO = 41

/** Значки для новых кошельков по кругу — разные по цвету и рисунку. */
private val NEW_ICONS = listOf("wallet", "card", "banknotes", "piggy", "handcoin", "bank", "safe", "coins")

class WalletScreen(a: MainActivity, st: Bundle) : Screen(a, st) {
    private val id get() = st.getLong("id")

    override fun onFile(code: Int, uri: Uri) {
        if (code != PICK_PHOTO) return
        val resolver = a.contentResolver
        a.background("Загружаю фото…", { Photos.encode(resolver, uri) }) { st.putString("photo", it); a.render() }
    }

    private fun iconBlock(old: Wallet?): View = a.col().apply {
        gravity = Gravity.CENTER_HORIZONTAL
        val photo = st.getString("photo")
        val shown = if (photo != null) CircleIcon("wallet", C.PRESS, a.dp(88), photo = Photos.bitmap(photo))
        else walletIcon(Wallet(0, "", book.mainCurrency(), 0, st.getString("icon")!!, st.getInt("color")), 88)
        addView(a.image(shown), lp(a.dp(88), a.dp(88)))
        addView(a.tv("Изменить значок", 15f, C.GREEN, true).apply { gravity = Gravity.CENTER; minHeight = a.dp(40) }, lp(WRAP, WRAP))
        contentDescription = "Изменить значок"
        click(12) {
            a.sheet("Значок", listOf(
                Item("Выбрать рисунок", IconDrawable("box", C.TEXT, a.dp(24))) { a.push("icons") },
                Item("Фото из галереи", IconDrawable("import", C.TEXT, a.dp(24))) { a.pickPhoto(PICK_PHOTO) },
            ))
        }
    }

    private fun init() {
        if (st.containsKey("name")) return
        val w = book.wallets[id]
        st.putString("name", w?.name ?: "")
        st.putString("cur", (w?.currency ?: book.mainCurrency()).code)
        st.putString("initial", w?.let { expression(it.initial, it.currency) } ?: "0")
        st.putBoolean("excl", w?.excludeTotal ?: false)
        st.putBoolean("arch", w?.archived ?: false)
        val used = book.wallets.values.mapTo(HashSet()) { it.icon }
        val icon = w?.icon ?: NEW_ICONS.firstOrNull { it !in used } ?: NEW_ICONS[book.wallets.size % NEW_ICONS.size]
        st.putString("icon", icon)
        st.putInt("color", w?.color ?: Art.all.getValue(icon).color)
    }

    override fun view(): View {
        init()
        val old = book.wallets[id]
        val cur = Currency.of(st.getString("cur")!!)
        val body = a.col().apply { setBackgroundColor(C.CARD); setPadding(a.dp(16), a.dp(12), a.dp(16), a.dp(24)) }
        body.addView(iconBlock(old), lp(WRAP, WRAP).apply { gravity = Gravity.CENTER_HORIZONTAL })
        val name = Field(a, "Название", st.getString("name")!!, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES) { st.putString("name", it) }
        body.addView(name.view, lp())
        if (old != null && book.txns.values.any { it.walletId == id }) {
            body.addView(a.tv("Валюта: ${cur.code}", 16f), lp().margins(a, t = 12))
            body.addView(a.tv("Сменить нельзя: в кошельке уже есть операции.", 13f, C.SUB), lp().margins(a, b = 8))
        } else {
            val codes = (Fx.CHOICE + listOfNotNull(old?.currency) + cur).distinct()
            body.addView(a.tv("Валюта", 13f, C.SUB), lp().margins(a, t = 8, b = 4))
            body.addView(a.chips(codes.map { it.code }, codes.indexOf(cur)) { st.putString("cur", codes[it].code); a.render() }, lp().margins(a, b = 8))
        }

        lateinit var save: android.widget.TextView
        lateinit var initial: Field
        fun check(): Long? = when (val r = Calculator.eval(st.getString("initial")!!, cur.exp, signed = true)) {
            is Calculator.Ok -> { initial.error(null); save.enable(true); r.units }
            is Calculator.Bad -> { initial.error(Calculator.message(r.error, cur)); save.enable(false); null }
        }
        initial = Field(a, "Начальный остаток, ${cur.code} (может быть отрицательным)", st.getString("initial")!!, SIGNED) { st.putString("initial", it); check() }
        body.addView(initial.view, lp())

        fun toggle(text: String, key: String) = body.addView(a.toggle(text, st.getBoolean(key)) { st.putBoolean(key, it) }, lp())
        body.addView(a.toggle("Учитывать в общем балансе", !st.getBoolean("excl")) { st.putBoolean("excl", !it) }, lp())
        if (old != null) toggle("В архиве", "arch")

        save = a.button("Сохранить") {
            val units = check() ?: return@button
            val n = st.getString("name")!!
            val excl = st.getBoolean("excl")
            try {
                val icon = st.getString("icon")!!
                val color = st.getInt("color")
                val photo = st.getString("photo")
                a.app.change { b ->
                    val saved = if (old == null) b.addWallet(n, cur, units, icon, color, excl)
                    else b.editWallet(old.copy(name = n, currency = cur, initial = units, icon = icon, color = color, excludeTotal = excl, archived = st.getBoolean("arch")))
                    if (photo == null) saved else saved.setWalletPhoto(old?.id ?: b.nextId, photo)
                }
            } catch (e: BookError) { name.error(e.message); return@button }
            a.pop()
        }
        body.addView(save, lp().margins(a, t = 16))
        check()
        if (old != null) {
            body.addView(a.button("Исправить остаток", false) { a.push("adjust") { putLong("id", id) } }, lp().margins(a, t = 12))
            body.addView(a.button("Удалить кошелёк", false, C.RED) {
                val n = book.txns.values.count { it.walletId == id }
                a.ask("Удалить «${old.name}»?", "Вместе с кошельком будет удалено: ${ops(n)}. Отменить это нельзя. " +
                    "Если кошелёк просто больше не нужен, отправьте его в архив.", "Удалить") {
                    a.app.change { it.deleteWallet(id) }
                    a.pop()
                }
            }, lp().margins(a, t = 12))
        }
        return page(a.topBar(if (old == null) "Новый кошелёк" else "Кошелёк", { a.pop() }), body)
    }
}

/** «Исправить остаток»: разница записывается служебной операцией «Корректировка». */
class AdjustScreen(a: MainActivity, st: Bundle) : Screen(a, st) {
    override fun view(): View {
        val w = book.wallets[st.getLong("id")] ?: return a.col().apply { addView(a.topBar("Остаток", { a.pop() })) }
        val body = a.col().apply { setBackgroundColor(C.CARD); setPadding(a.dp(16), a.dp(12), a.dp(16), a.dp(24)) }
        body.addView(a.tv("${w.name}: сейчас по учёту " + Money.show(totalBalance(w.id), w.currency, symbol = true)), lp().margins(a, b = 12))
        lateinit var save: android.widget.TextView
        lateinit var field: Field
        fun check(touched: Boolean): Long? {
            val s = st.getString("fact", "")
            val r = Calculator.eval(s, w.currency.exp, signed = true)
            save.enable(r is Calculator.Ok)
            field.error(if (r is Calculator.Bad && (touched || s.isNotEmpty())) Calculator.message(r.error, w.currency) else null)
            return (r as? Calculator.Ok)?.units
        }
        field = Field(a, "Фактический остаток, ${w.currency.code}", st.getString("fact", ""), SIGNED) { st.putString("fact", it); check(true) }
        body.addView(field.view, lp())
        body.addView(a.tv("Разница будет записана сегодняшней операцией «Корректировка». В доходы и расходы отчёта она не входит.", 13f, C.SUB), lp().margins(a, t = 8))
        save = a.button("Исправить") {
            val units = check(true) ?: return@button
            try { a.app.change { it.adjustBalance(w.id, units, today) } } catch (e: BookError) { field.error(e.message); return@button }
            a.pop()
        }
        body.addView(save, lp().margins(a, t = 16))
        check(false)
        return page(a.topBar("Исправить остаток", { a.pop() }), body)
    }
}

/** Первый запуск: кошельков ещё нет. */
class FirstScreen(a: MainActivity, st: Bundle) : Screen(a, st) {
    private fun installCategories() {
        a.app.change { if (it.categories.isEmpty()) DefaultCategories.install(it) else it }
    }

    override fun view(): View {
        val body = a.col().apply { setPadding(a.dp(20), a.dp(32), a.dp(20), a.dp(24)) }
        body.addView(a.image(CircleIcon("wallet", C.GREEN, a.dp(72))), lp(a.dp(72), a.dp(72)).apply { gravity = Gravity.CENTER_HORIZONTAL })
        body.addView(a.tv("Добро пожаловать", 24f, bold = true).apply { gravity = Gravity.CENTER; isAccessibilityHeading = true }, lp().margins(a, t = 16))
        body.addView(a.tv("Создайте первый кошелёк, чтобы вести учёт. Всё хранится только на этом телефоне.", 15f, C.SUB).apply { gravity = Gravity.CENTER }, lp().margins(a, t = 6, b = 16))

        val card = a.card().apply { setPadding(a.dp(16), a.dp(12), a.dp(16), a.dp(16)) }
        val name = Field(a, "Название кошелька", st.getString("name", "Наличные"), InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES) { st.putString("name", it) }
        card.addView(name.view, lp())
        val codes = listOf("EUR", "KZT", "USD", "RUB", "GBP")
        val choice = st.getInt("currency")
        card.addView(a.tv("Валюта", 13f, C.SUB), lp().margins(a, t = 8, b = 4))
        card.addView(a.chips(codes.take(3), choice) { st.putInt("currency", it); a.render() }, lp())
        card.addView(a.chips(codes.drop(3) + "Другая", choice - 3) { st.putInt("currency", it + 3); a.render() }, lp().margins(a, t = 4))

        lateinit var create: android.widget.TextView
        lateinit var initial: Field
        lateinit var code: Field
        fun currency(): Currency? {
            val s = codes.getOrNull(st.getInt("currency")) ?: st.getString("code", "")
            return try { Currency.of(s) } catch (e: IllegalArgumentException) { null }
        }
        fun check(): Long? {
            val c = currency()
            code.error(if (c == null && st.getString("code", "").isNotEmpty()) "Код валюты — три латинские буквы" else null)
            val r = Calculator.eval(st.getString("initial", "0"), c?.exp ?: 2, signed = true)
            initial.error(if (r is Calculator.Bad) Calculator.message(r.error, c ?: Currency.of("EUR")) else null)
            create.enable(c != null && r is Calculator.Ok)
            return (r as? Calculator.Ok)?.units
        }
        code = Field(a, "Код валюты (три латинские буквы)", st.getString("code", ""), InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS) {
            st.putString("code", it.trim().uppercase()); check()
        }
        code.edit.filters = arrayOf(InputFilter.LengthFilter(3), InputFilter.AllCaps())
        if (choice == codes.size) card.addView(code.view, lp().margins(a, t = 8))
        initial = Field(a, "Начальный остаток", st.getString("initial", "0"), SIGNED) { st.putString("initial", it); check() }
        card.addView(initial.view, lp().margins(a, t = 8))
        create = a.button("Начать") {
            val c = currency() ?: return@button
            val units = check() ?: return@button
            try {
                a.app.change { b ->
                    val withCats = if (b.categories.isEmpty()) DefaultCategories.install(b) else b
                    withCats.addWallet(st.getString("name", "Наличные"), c, units)
                }
            } catch (e: BookError) { name.error(e.message); return@button }
            a.tab("home")
        }
        card.addView(create, lp().margins(a, t = 16))
        check()
        body.addView(card, lp())
        body.addView(a.button("Перенести из Money Lover", false) { installCategories(); a.push("import") }, lp().margins(a, t = 16))
        body.addView(a.button("Восстановить копию", false) { a.push("backup") }, lp().margins(a, t = 12))
        return scroll(body)
    }
}
