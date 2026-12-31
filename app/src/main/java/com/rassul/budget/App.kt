package com.rassul.budget

import android.app.Application
import com.rassul.budget.core.model.Book
import com.rassul.budget.data.Db

/** Хранит текущий снимок данных. Все изменения идут через [change], запись — до обновления экрана. */
class App : Application() {
    private var db: Db? = null
    private var current: Book? = null

    val base: Db @Synchronized get() = db ?: Db(this).also { db = it }
    val book: Book @Synchronized get() = current ?: base.load().also { current = it }

    @Synchronized fun change(f: (Book) -> Book): Book {
        val old = book
        val new = f(old)
        if (new !== old) { base.save(old, new); current = new }
        return new
    }

    /** После восстановления копии: открыть базу заново. */
    @Synchronized fun reopen() { db?.close(); db = null; current = null }
}
