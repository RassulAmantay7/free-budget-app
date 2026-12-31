package com.rassul.budget.data

import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import com.rassul.budget.App
import com.rassul.budget.core.ledger.AutoCopy
import java.time.LocalDate

/**
 * Автоматическая копия (docs/math.md, 18): в папку — новым файлом, хранятся последние [AutoCopy.KEEP];
 * в один выбранный файл (например, в облаке) — поверх прежнего.
 */
class AutoBackup(private val app: App) {
    private val prefs = app.getSharedPreferences("copy", android.content.Context.MODE_PRIVATE)

    val target: Uri? get() = prefs.getString("uri", null)?.let(Uri::parse)
    val folder: Boolean get() = prefs.getBoolean("folder", true)
    val name: String get() = prefs.getString("name", "") ?: ""
    var days: Int
        get() = prefs.getInt("days", 7)
        set(v) = prefs.edit().putInt("days", v).apply()
    val last: LocalDate? get() = prefs.getLong("last", Long.MIN_VALUE).takeIf { it != Long.MIN_VALUE }?.let(LocalDate::ofEpochDay)
    /** Почему не получилась последняя попытка; null — всё в порядке. */
    val error: String? get() = prefs.getString("error", null)

    fun choose(uri: Uri, folder: Boolean, name: String) {
        app.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        if (uri != target) release()
        // список прежних копий относится к прежней папке: там их больше не трогаем
        prefs.edit().putString("uri", uri.toString()).putBoolean("folder", folder).putString("name", name).remove("files").remove("last").remove("error").apply()
    }

    fun off() { release(); prefs.edit().remove("uri").remove("files").remove("last").remove("error").apply() }

    private fun release() {
        val old = target ?: return
        try { app.contentResolver.releasePersistableUriPermission(old, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) } catch (_: SecurityException) {}
    }

    fun due(today: LocalDate) = target != null && AutoCopy.due(last, today, days)

    /** Делает копию, если пора или [force]. Не на главном потоке. Возвращает true, если копия записана. */
    @Synchronized fun run(today: LocalDate, force: Boolean = false): Boolean {
        val to = target ?: return false
        // пустую базу не пишем: после переустановки она затёрла бы хорошую копию
        if (!force && !due(today) || app.book.wallets.isEmpty()) return false
        try {
            if (folder) newFile(to, today) else Backup.write(app, { app.base }, to)
            prefs.edit().putLong("last", today.toEpochDay()).remove("error").apply()
            return true
        } catch (e: Exception) {
            prefs.edit().putString("error", if (e is SecurityException || e is java.io.FileNotFoundException || e is IllegalArgumentException) "Место для копии недоступно, выберите его заново"
                else "Копия не записалась: ${e.message ?: e.javaClass.simpleName}").apply()
            return false
        }
    }

    private fun newFile(tree: Uri, today: LocalDate) {
        val r = app.contentResolver
        val dir = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val file = DocumentsContract.createDocument(r, dir, "application/octet-stream", "budget-auto-$today.db") ?: throw java.io.FileNotFoundException()
        try { Backup.write(app, { app.base }, file) } catch (e: Exception) { drop(file); throw e }
        val files = (prefs.getString("files", "") ?: "").split('\n').filter { it.isNotEmpty() } + file.toString()
        // удаляются только файлы, созданные здесь же
        files.dropLast(AutoCopy.KEEP).forEach { drop(Uri.parse(it)) }
        prefs.edit().putString("files", files.takeLast(AutoCopy.KEEP).joinToString("\n")).apply()
    }

    private fun drop(file: Uri) { try { DocumentsContract.deleteDocument(app.contentResolver, file) } catch (_: Exception) {} }
}
