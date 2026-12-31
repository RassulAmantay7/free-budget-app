package com.rassul.budget.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import com.rassul.budget.core.model.BookError
import com.rassul.budget.core.schema.Schema
import java.io.File

/** Копия — сама база одним файлом. Файл не зашифрован, об этом предупреждает экран (FR-55, FR-56). */
object Backup {
    /** Данные заняты только на время снимка: запись в облако может быть долгой. */
    fun write(context: Context, db: () -> Db, to: Uri) {
        val tmp = File.createTempFile("backup", null, context.cacheDir).apply { delete() }
        try {
            synchronized(context.applicationContext) { db().writableDatabase.execSQL("VACUUM INTO ?", arrayOf(tmp.path)) }
            verify(tmp)
            (context.contentResolver.openOutputStream(to, "wt") ?: throw BookError("Не удалось записать файл")).use { o -> tmp.inputStream().use { it.copyTo(o) } }
        } finally { tmp.delete() }
    }

    /** Проверяет файл и только потом заменяет базу; при сбое возвращает прежнюю. [db] после вызова закрыта. */
    fun restore(context: Context, db: Db, from: Uri) {
        val live = context.getDatabasePath(Db.NAME)
        val tmp = File(live.parentFile, "restore.tmp").apply { delete() }
        val old = File(live.parentFile, "before-restore.db")
        try {
            (context.contentResolver.openInputStream(from) ?: throw BookError("Не удалось открыть файл")).use { i -> tmp.outputStream().use { i.copyTo(it) } }
            verify(tmp)
            // Страховочная копия делается самой SQLite, а не копированием файла: журнал WAL мог быть не слит.
            old.delete()
            db.writableDatabase.execSQL("VACUUM INTO ?", arrayOf(old.path))
            db.close()
            try {
                dropJournals(live)
                if (!tmp.renameTo(live)) throw BookError("Не удалось заменить базу")
                Db(context).use { it.load() } // заодно выполняет миграцию старой копии
            } catch (e: Exception) {
                dropJournals(live)
                old.copyTo(live, overwrite = true)
                throw BookError("Копия не подошла, прежние данные сохранены")
            }
        } finally { tmp.delete(); dropJournals(tmp) }
    }

    private fun dropJournals(f: File) { for (s in listOf("-wal", "-shm", "-journal")) File(f.path + s).delete() }

    private fun verify(f: File) {
        try {
            SQLiteDatabase.openDatabase(f.path, null, SQLiteDatabase.OPEN_READONLY) { throw BookError("Файл копии повреждён") }.use { d ->
                val ok = d.rawQuery("PRAGMA integrity_check", null).use { it.moveToFirst() && it.getString(0) == "ok" }
                val fk = d.rawQuery("PRAGMA foreign_key_check", null).use { !it.moveToFirst() }
                val ours = d.rawQuery("SELECT count(*) FROM sqlite_master WHERE type='table' AND name IN ('wallet','category','txn','meta')", null).use { it.moveToFirst() && it.getInt(0) == 4 }
                if (!ok || !fk || !ours) throw BookError("Это не резервная копия приложения или файл повреждён")
                if (d.version !in 1..Schema.VERSION) throw BookError("Копия сделана в более новой версии приложения. Сначала обновите его")
            }
        } catch (e: BookError) { throw e } catch (e: Exception) { throw BookError("Это не резервная копия приложения или файл повреждён") }
    }
}
