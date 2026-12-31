package com.rassul.budget.ui

import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.rassul.budget.MainActivity
import com.rassul.budget.core.ledger.Ledger
import com.rassul.budget.core.model.Book
import com.rassul.budget.core.model.Category
import com.rassul.budget.core.model.Kind
import com.rassul.budget.core.model.Txn
import com.rassul.budget.core.model.Wallet
import com.rassul.budget.core.money.Currency
import com.rassul.budget.core.money.Money

/** Экран. Строится заново при каждом render(); всё, что должно пережить это, лежит в [st]. */
abstract class Screen(val a: MainActivity, val st: Bundle) {
    val book: Book get() = a.app.book
    val today get() = a.today
    open val background: Int get() = C.BG
    abstract fun view(): View
    open fun onBack() = false
    open fun onFile(code: Int, uri: Uri) {}

    /** Колонка с прокруткой; положение прокрутки запоминается в [state]. Не шире 600 dp. */
    fun scroll(column: LinearLayout, limit: Boolean = true, state: Bundle = st): ScrollView {
        var restore = state.getInt("sy")
        // положение восстанавливается до первой отрисовки: кадра с верхом страницы нет
        val view = object : ScrollView(a) {
            override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
                super.onLayout(changed, l, t, r, b)
                if (restore > 0) { val y = restore; restore = 0; scrollTo(0, y) }
            }
        }
        view.isFillViewport = true
        view.isVerticalScrollBarEnabled = false
        val wide = limit && a.resources.configuration.screenWidthDp > 600
        view.addView(FrameLayout(a).apply {
            setPadding(0, 0, 0, fabSpace)
            addView(column, FrameLayout.LayoutParams(if (wide) a.dp(600) else MATCH, WRAP, android.view.Gravity.CENTER_HORIZONTAL))
        })
        view.setOnScrollChangeListener { _, _, sy, _, _ -> state.putInt("sy", sy) }
        return view
    }

    /** Место под круглую «+», чтобы она не закрывала последнюю строку. */
    val fabSpace: Int get() = if (st.getString("r") in MainActivity.TABS) a.dp(80) else 0

    /** Шапка и прокручиваемое тело под ней. */
    fun page(bar: View, body: LinearLayout): View = a.col().apply {
        addView(bar, lp())
        addView(scroll(body), lp(MATCH, 0, 1f))
    }
}

fun createScreen(a: MainActivity, st: Bundle): Screen = when (st.getString("r")) {
    "home" -> HomeScreen(a, st)
    "ops" -> OpsScreen(a, st)
    "wallets" -> WalletsScreen(a, st)
    "profile" -> ProfileScreen(a, st)
    "first" -> FirstScreen(a, st)
    "edit" -> formScreen(a, st)
    "txn" -> TxnScreen(a, st)
    "search" -> SearchScreen(a, st)
    "catops" -> CategoryOpsScreen(a, st)
    "report" -> ReportScreen(a, st)
    "profit" -> ProfitScreen(a, st)
    "catreport" -> CategoryReportScreen(a, st)
    "cats" -> CategoriesScreen(a, st)
    "cat" -> CategoryScreen(a, st)
    "icons" -> IconPickerScreen(a, st)
    "wallet" -> WalletScreen(a, st)
    "adjust" -> AdjustScreen(a, st)
    "import" -> ImportScreen(a, st)
    "preview" -> PreviewScreen(a, st)
    "backup" -> BackupScreen(a, st)
    "rates" -> RatesScreen(a, st)
    "about" -> AboutScreen(a, st)
    "budgets" -> BudgetsScreen(a, st)
    "budget" -> BudgetScreen(a, st)
    "rules" -> RulesScreen(a, st)
    "rule" -> RuleScreen(a, st)
    "reminders" -> RemindersScreen(a, st)
    "reminder" -> ReminderScreen(a, st)
    "debts" -> DebtsScreen(a, st)
    "debt" -> DebtScreen(a, st)
    else -> HomeScreen(a, st)
}

// --- Общее для экранов (расчёты — только из core) ---

/** Валюта общего итога. */
fun Book.mainCurrency(): Currency = main

fun Book.currencyOf(t: Txn): Currency = wallets[t.walletId]?.currency ?: main

/** Знак валюты («€», «₸»); для прочих — код. */
fun symbol(c: Currency): String = Money.show(0, c, symbol = true).substringBefore('\u00A0')

fun Book.ordered(): List<Wallet> = wallets.values.sortedWith(compareBy<Wallet> { it.sort }.thenBy { it.id })

/** Остаток на сегодня: кошелька — в его валюте, всех (null) — в основной. */
fun Screen.totalBalance(walletId: Long? = null): Long {
    val v = book.view(walletId)
    return Ledger.balance(Ledger.scope(v, walletId), v.txns.values, today, today)
}

/** Янтарная подпись о кошельках, которые не вошли в общий итог из-за курса; null — все вошли. */
fun Screen.missingNote(): TextView? {
    val list = book.total.missing
    if (list.isEmpty()) return null
    val who = if (list.size == 1) "Не учтён кошелёк " else "Не учтены кошельки "
    return a.link(who + list.joinToString { it.name } + ": укажите курс", C.AMBER) { a.push("rates") }
        .apply { gravity = android.view.Gravity.CENTER_VERTICAL }
}

/** «Карман → Копилка» по строкам перевода. */
fun Book.transferRoute(transferId: Long): String {
    val t = transfer(transferId)
    fun name(x: Txn?) = x?.let { wallets[it.walletId]?.name } ?: "кошелёк удалён"
    return "${name(t.out)} → ${name(t.into)}"
}

/**
 * Как показать операцию в списке. [t] может быть из приведённого снимка: сумма, цвет и слово берутся из настоящей
 * операции; если её валюта не [total], пишется знак валюты. У перевода цвет нейтральный, направление — знаком.
 */
class Look(val title: String, val route: String?, val money: String, val color: Int, val word: String)

fun Screen.look(t: Txn, total: Currency): Look {
    val real = book.txns[t.id] ?: t
    val cat = book.categories[real.categoryId]
    val c = book.currencyOf(real)
    val move = cat?.kind == Kind.TRANSFER && real.transferId != null
    val sum = unsigned(real.amount, c, c != total)
    return if (move) Look("Перевод", book.transferRoute(real.transferId!!), (if (real.amount < 0) "−" else "+") + sum, C.TEXT,
        if (real.amount < 0) "списание" else "зачисление")
    else Look(cat?.name ?: "?", real.person, sum, amountColor(real.amount), if (real.amount < 0) "расход" else "доход")
}

fun Screen.catIcon(c: Category?, size: Int = 34, badge: Boolean = false): CircleIcon {
    // у служебного «Перевода» нет своего цвета — берётся цвет рисунка
    val color = c?.color?.takeIf { it != 0 } ?: Art.all[c?.icon]?.takeIf { c?.systemKey != null }?.color
    return CircleIcon(c?.icon ?: "other", color ?: Icons.color(0, c?.id ?: 0), a.dp(size), badge)
}

fun Screen.walletIcon(w: Wallet?, size: Int = 34) =
    if (w == null) CircleIcon("globe", 0xFF3D7F6A.toInt(), a.dp(size))
    else CircleIcon(w.icon, if (w.color != 0) w.color else 0xFF34495A.toInt(), a.dp(size), photo = book.photoOf(w)?.let { Photos.bitmap(it) })

/** «Учтено счетов: 6 из 8»; null — в общий итог входят все неархивные. */
fun Screen.countedNote(): String? {
    val active = book.wallets.values.filter { !it.archived }
    val missing = book.total.missing.mapTo(HashSet()) { it.id }
    val counted = active.count { !it.excludeTotal && it.id !in missing }
    return if (counted == active.size) null else "Учтено счетов: $counted из ${active.size}"
}

fun Book.kindOf(t: Txn): Kind? = categories[t.categoryId]?.kind

/** Сумма без знака: смысл несут категория и цвет, для TalkBack вид называется словом. */
fun unsigned(x: Long, c: Currency, symbol: Boolean = false) = Money.show(x, c, symbol = symbol).removePrefix("-")

fun amountColor(x: Long) = if (x < 0) C.RED else C.BLUE
