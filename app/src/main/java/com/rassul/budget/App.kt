package com.rassul.budget

import android.app.Application
import com.rassul.budget.core.ledger.Repeats
import com.rassul.budget.core.model.Book
import com.rassul.budget.core.model.DefaultCategories
import com.rassul.budget.core.model.Fx
import com.rassul.budget.data.Db

/** Хранит текущий снимок данных. Все изменения идут через [change], запись — до обновления экрана. */
class App : Application() {
    private var db: Db? = null
    private var current: Book? = null

    val notices by lazy { Notices(this) }
    val copies by lazy { com.rassul.budget.data.AutoBackup(this) }

    val base: Db @Synchronized get() = db ?: Db(this).also { db = it }
    val book: Book @Synchronized get() = current ?: load().also { current = it }

    /** Категории прежней сборки получают цветные значки и место в дереве, база без курсов — начальные курсы; остальное не меняется. */
    private fun load(): Book {
        val old = base.load()
        val new = Fx.seed(DefaultCategories.refresh(old))
        if (new !== old) base.save(old, new)
        return new
    }

    /** Правила, которые не выполнились при последнем запуске (показывает экран регулярных операций). */
    var ruleIssues: List<Repeats.Issue> = emptyList()
    var ranRules: java.time.LocalDate? = null
        private set
    var askedRules: java.time.LocalDate? = null

    /** Записывает все наступившие регулярные операции. */
    @Synchronized fun runRules(today: java.time.LocalDate, allowed: Set<Long> = emptySet()): Repeats.Result {
        lateinit var result: Repeats.Result
        change { b -> result = Repeats.run(b, today, allowed); if (result.created > 0) result.book else b }
        ranRules = today
        ruleIssues = result.issues
        return result
    }

    @Synchronized fun change(f: (Book) -> Book): Book {
        val old = book
        val new = f(old)
        if (new !== old) { base.save(old, new); current = new }
        if (new.reminders !== old.reminders) notices.schedule()
        return new
    }

    /** После восстановления копии: открыть базу заново. */
    @Synchronized fun reopen() { db?.close(); db = null; current = null; ranRules = null }
}
