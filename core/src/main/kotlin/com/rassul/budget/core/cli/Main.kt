package com.rassul.budget.core.cli

import com.rassul.budget.core.importer.Importer
import com.rassul.budget.core.ledger.Ledger
import com.rassul.budget.core.model.Book
import com.rassul.budget.core.model.DefaultCategories
import com.rassul.budget.core.money.Money
import com.rassul.budget.core.period.Period
import com.rassul.budget.core.period.PeriodType
import com.rassul.budget.core.schema.Schema
import java.io.File
import java.time.LocalDate

/** Проверка с компьютера: `import файл.csv ГГГГ-ММ-ДД` печатает итоги, `schema` — SQL. */
fun main(args: Array<String>) {
    if (args.firstOrNull() == "schema") { Schema.steps.flatten().forEach { println("$it;") }; return }
    val today = LocalDate.parse(args[2])
    val parsed = Importer.parse(File(args[1]).readBytes())
    val empty = DefaultCategories.install(Book())
    val plan = Importer.plan(empty, parsed)
    val book = Importer.apply(plan, args[1], "", emptyMap(), today)
    println("добавлено ${plan.added}, дублей ${plan.duplicates}, пропущено ${plan.skipped.size}, новых категорий ${plan.newCategories.size}")
    val cur = book.wallets.values.first().currency
    fun show(name: String, p: Period) = Ledger.history(book, null, p, today).let {
        println("$name: доход ${Money.format(it.income, cur)}, расход ${Money.format(it.expense, cur)}, остаток ${Money.format(it.closing, cur)}")
    }
    show("Всё время", Period.all(book.txns.values.minOfOrNull { it.date }, today))
    show("Месяц", Period.of(PeriodType.MONTH, today))
    val again = Importer.plan(book, parsed)
    println("повторно: добавлено ${again.added}, дублей ${again.duplicates}, нет в файле ${again.missing.size}")
    val back = Importer.revert(book, book.imports.keys.first())
    println("после отмены: операций ${back.txns.size}, кошельков ${back.wallets.size}, категорий ${back.categories.size} (было ${empty.categories.size})")
}
