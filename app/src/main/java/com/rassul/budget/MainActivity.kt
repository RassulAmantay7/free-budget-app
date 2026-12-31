package com.rassul.budget

import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.widget.TextView
import com.rassul.budget.core.ledger.Ledger
import com.rassul.budget.core.money.Money
import java.time.LocalDate

/** Временный экран: показывает остаток. Настоящие экраны — задача T7, после скриншотов. */
class MainActivity : Activity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val book = (application as App).book
        val today = LocalDate.now()
        setContentView(TextView(this).apply {
            gravity = Gravity.CENTER
            textSize = 20f
            text = book.wallets.values.firstOrNull()?.let {
                "${it.name}: " + Money.format(Ledger.balance(listOf(it), book.txns.values, today, today), it.currency, symbol = true)
            } ?: "Кошельков пока нет"
        })
    }
}
