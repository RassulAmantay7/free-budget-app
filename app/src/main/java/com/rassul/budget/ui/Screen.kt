package com.rassul.budget.ui

import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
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

    /** Колонка с прокруткой; положение прокрутки запоминается. Не шире 600 dp. */
    fun scroll(column: LinearLayout, limit: Boolean = true): ScrollView = ScrollView(a).apply {
        isFillViewport = true
        isVerticalScrollBarEnabled = false
        val wide = limit && a.resources.configuration.screenWidthDp > 600
        addView(FrameLayout(a).apply {
            addView(column, FrameLayout.LayoutParams(if (wide) a.dp(600) else MATCH, WRAP, android.view.Gravity.CENTER_HORIZONTAL))
        })
        val y = st.getInt("sy")
        if (y > 0) post { scrollTo(0, y) }
        setOnScrollChangeListener { _, _, sy, _, _ -> st.putInt("sy", sy) }
    }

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
    "edit" -> EditScreen(a, st)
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
    "about" -> AboutScreen(a, st)
    else -> HomeScreen(a, st)
}

// --- Общее для экранов (расчёты — только из core) ---

/** Валюта общего итога. */
fun Book.mainCurrency(): Currency =
    (Ledger.scope(this, null).firstOrNull() ?: wallets.values.minByOrNull { it.sort })?.currency ?: Currency.of("EUR")

fun Book.currencyOf(t: Txn): Currency = wallets[t.walletId]?.currency ?: mainCurrency()

/** Общий итог возможен только в одной валюте (до сборки 4). */
fun Book.mixedTotal(): Boolean = Ledger.scope(this, null).map { it.currency }.distinct().size > 1

fun Book.ordered(): List<Wallet> = wallets.values.sortedWith(compareBy<Wallet> { it.sort }.thenBy { it.id })

fun Screen.balanceOf(scope: List<Wallet>): Long = Ledger.balance(scope, book.txns.values, today, today)

fun Screen.catIcon(c: Category?, size: Int = 34, badge: Boolean = false) =
    CircleIcon(c?.icon ?: "other", Icons.color(c?.color ?: 0, c?.id ?: 0), a.dp(size), badge)

fun Screen.walletIcon(w: Wallet?, size: Int = 34) =
    if (w == null) CircleIcon("globe", 0xFF3D7F6A.toInt(), a.dp(size)) else CircleIcon(w.icon, if (w.color != 0) w.color else 0xFF34495A.toInt(), a.dp(size))

fun Book.kindOf(t: Txn): Kind? = categories[t.categoryId]?.kind

/** Сумма без знака: смысл несут категория и цвет, для TalkBack вид называется словом. */
fun unsigned(x: Long, c: Currency, symbol: Boolean = false) = Money.show(x, c, symbol = symbol).removePrefix("-")

fun amountColor(x: Long) = if (x < 0) C.RED else C.BLUE
