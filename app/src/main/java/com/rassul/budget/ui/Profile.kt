package com.rassul.budget.ui

import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.view.Gravity
import android.view.View
import android.widget.CheckBox
import android.widget.LinearLayout
import com.rassul.budget.MainActivity
import com.rassul.budget.core.importer.Importer
import com.rassul.budget.core.model.Book
import com.rassul.budget.core.model.BookError
import com.rassul.budget.core.money.Calculator
import com.rassul.budget.core.money.Money
import com.rassul.budget.data.Backup
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

private const val PICK_IMPORT = 1
private const val SAVE_COPY = 2
private const val OPEN_COPY = 3
private const val AUTO_FOLDER = 4
private const val AUTO_FILE = 5

private fun Screen.menuRow(icon: String, title: String, f: () -> Unit): View = a.row().apply {
    setBackgroundColor(C.CARD)
    minimumHeight = a.dp(52)
    setPadding(a.dp(22), a.dp(8), a.dp(18), a.dp(8))
    addView(a.image(IconDrawable(icon, C.TEXT, a.dp(24))), lp(a.dp(24), a.dp(24)).margins(a, r = 19))
    addView(a.tv(title, 16f), lp(0, WRAP, 1f))
    addView(a.image(IconDrawable("right", C.SUB, a.dp(18))))
    click { f() }
}

class ProfileScreen(a: MainActivity, st: Bundle) : Screen(a, st) {
    override fun view(): View {
        val body = a.col().apply { setBackgroundColor(C.CARD); setPadding(0, a.dp(8), 0, a.dp(24)) }
        body.addView(menuRow("ops", "Мои кошельки") { a.tab("wallets") }, lp())
        body.addView(menuRow("box", "Категории") { a.push("cats") }, lp())
        body.addView(menuRow("globe", "Валюты и курсы") { a.push("rates") }, lp())
        body.addView(menuRow("date", "Регулярные операции") { a.push("rules") }, lp())
        body.addView(menuRow("bell", "Напоминания") { a.push("reminders") }, lp())
        body.addView(menuRow("family", "Должники") { a.push("debts") }, lp())
        body.addView(a.line(65))
        body.addView(menuRow("import", "Импорт из Money Lover") { a.push("import") }, lp())
        body.addView(menuRow("backup", "Резервная копия") { a.push("backup") }, lp())
        body.addView(menuRow("info", "О приложении") { a.push("about") }, lp())
        return page(a.topBar("Профиль", null), body)
    }
}

class AboutScreen(a: MainActivity, st: Bundle) : Screen(a, st) {
    override fun view(): View {
        val version = a.packageManager.getPackageInfo(a.packageName, 0).versionName ?: ""
        val body = a.col().apply { setBackgroundColor(C.CARD); setPadding(a.dp(20), a.dp(20), a.dp(20), a.dp(24)) }
        body.addView(a.tv("Бюджет", 22f, bold = true), lp())
        body.addView(a.tv("Версия $version", 14f, C.SUB), lp())
        body.addView(a.tv("Учёт доходов и расходов. Приложение не выходит в интернет: данные хранятся только на телефоне. " +
            "Чтобы не потерять их, включите автоматическую копию: «Профиль» → «Резервная копия». Уведомления нужны только для напоминаний."), lp().margins(a, t = 16))
        return page(a.topBar("О приложении", { a.pop() }), body)
    }
}

/** Выбор файла и прошлые импорты. */
class ImportScreen(a: MainActivity, st: Bundle) : Screen(a, st) {
    override fun view(): View {
        val body = a.col().apply { setPadding(a.dp(16), a.dp(16), a.dp(16), a.dp(24)) }
        body.addView(a.tv("Выгрузите операции из Money Lover в файл CSV и выберите его здесь. Перед записью вы увидите, что будет добавлено."), lp())
        body.addView(a.button("Выбрать файл") { a.openFile(PICK_IMPORT) }, lp().margins(a, t = 16, b = 20))
        val list = book.imports.values.sortedByDescending { it.id }
        if (list.isNotEmpty()) body.addView(a.tv("Прошлые импорты", 15f, C.SUB, true).apply { isAccessibilityHeading = true }, lp().margins(a, b = 8))
        for (i in list) body.addView(a.card().apply {
            setPadding(a.dp(16), a.dp(12), a.dp(8), a.dp(8))
            addView(a.tv(i.fileName, 16f, bold = true))
            addView(a.tv("${i.createdAt} · добавлено ${i.added}, дублей ${i.duplicates}, пропущено ${i.skipped}", 13f, C.SUB))
            if (i.cancelled) addView(a.tv("Отменён", 14f, C.SUB).apply { setPadding(0, a.dp(8), 0, a.dp(8)) })
            else addView(a.link("Отменить импорт", C.RED) {
                a.ask("Отменить импорт?", "Добавленные из этого файла операции (${i.added}) будут удалены, поправки остатков сняты.", "Отменить импорт") {
                    a.background("Отменяю импорт…", { a.app.change { b -> Importer.revert(b, i.id) } }) { a.render() }
                }
            }.apply { gravity = Gravity.CENTER_VERTICAL }, lp(WRAP, WRAP))
        }, lp().margins(a, b = 10))
        return page(a.topBar("Импорт из Money Lover", { a.pop() }), body)
    }

    override fun onFile(code: Int, uri: Uri) {
        if (code != PICK_IMPORT) return
        a.background("Читаю файл…", {
            var name = "файл.csv"
            a.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) name = it.getString(0) ?: name }
            val out = File(a.cacheDir, "import.csv")
            (a.contentResolver.openInputStream(uri) ?: throw BookError("Не удалось открыть файл")).use { i ->
                out.outputStream().use { o ->
                    val buf = ByteArray(65536)
                    var total = 0L
                    while (true) {
                        val n = i.read(buf)
                        if (n < 0) break
                        total += n
                        if (total > 20_000_000) throw BookError("Файл больше 20 МБ — это не похоже на выгрузку операций")
                        o.write(buf, 0, n)
                    }
                }
            }
            Importer.parse(out.readBytes()) // ошибки формата — сразу здесь
            name
        }) { name -> a.push("preview") { putString("name", name) } }
    }
}

/** Проверка перед импортом. Файл лежит копией в cache, поэтому экран переживает гибель процесса. */
class PreviewScreen(a: MainActivity, st: Bundle) : Screen(a, st) {
    private class Data(val book: Book, val plan: Importer.Plan, val checks: List<Importer.WalletCheck>)

    private val force get() = st.getIntArray("force")?.toSet() ?: emptySet()

    override fun view(): View {
        val holder = a.col()
        holder.addView(a.topBar("Проверка импорта", { a.pop() }), lp())
        if (st.containsKey("done")) {
            holder.addView(result(), lp(MATCH, 0, 1f))
            return holder
        }
        val body = a.col().apply { setPadding(a.dp(16), a.dp(12), a.dp(16), a.dp(24)) }
        holder.addView(scroll(body), lp(MATCH, 0, 1f))
        val cached = cache?.takeIf { it.first == key() }?.second
        if (cached != null && cached.book === book) fill(body, cached)
        else {
            // после этого вызова render(); расчёт идёт в фоне
            holder.post {
                val k = key()
                val b = book
                val f = force
                a.background("Проверяю файл…", {
                    val plan = Importer.plan(b, Importer.parse(File(a.cacheDir, "import.csv").readBytes()), f)
                    Data(b, plan, Importer.check(plan, today))
                }, { a.message(it); a.pop() }) { cache = k to it; a.render() }
            }
        }
        return holder
    }

    private fun key() = File(a.cacheDir, "import.csv").let { "${st.getString("name")} ${it.lastModified()} ${it.length()} ${force.sorted()}" }

    private fun actualKey(wallet: String) = "fact:$wallet"

    private fun fill(body: LinearLayout, d: Data) {
        val plan = d.plan
        fun head(text: String) = body.addView(a.tv(text, 15f, C.SUB, true).apply { isAccessibilityHeading = true }, lp().margins(a, t = 16, b = 6))
        fun card() = a.card().apply { setPadding(a.dp(16), a.dp(10), a.dp(16), a.dp(10)) }.also { body.addView(it, lp().margins(a, b = 8)) }
        body.addView(a.tv(st.getString("name")!!, 17f, bold = true), lp())
        body.addView(a.tv("Добавится: ${plan.added}\nДублей (не добавятся): ${plan.duplicates}\nПропущено строк: ${plan.skipped.size}"), lp().margins(a, t = 6))
        if (plan.missing.isNotEmpty()) body.addView(a.tv("Есть в приложении, но нет в файле: ${plan.missing.size}. Они останутся как есть.", 14f, C.AMBER), lp().margins(a, t = 6))

        if (plan.skipped.isNotEmpty()) {
            head("Пропущенные строки")
            val c = card()
            plan.skipped.take(50).forEach { c.addView(a.tv("Строка ${it.line}: ${it.reason}", 14f)) }
            if (plan.skipped.size > 50) c.addView(a.tv("и ещё ${plan.skipped.size - 50}", 14f, C.SUB))
        }
        if (plan.newWallets.isNotEmpty()) { head("Новые кошельки"); card().addView(a.tv(plan.newWallets.joinToString(", ") { "${it.name} (${it.currency.code})" })) }
        if (plan.newCategories.isNotEmpty()) { head("Новые категории (${plan.newCategories.size})"); card().addView(a.tv(plan.newCategories.joinToString(", ") { it.name })) }
        val fields = ArrayList<() -> Boolean>()
        lateinit var go: android.widget.TextView
        for (w in d.checks) {
            head(w.wallet.name + if (w.isNew) " (новый)" else "")
            val c = card()
            val cur = w.wallet.currency
            fun pair(n: String, v: String, color: Int = C.TEXT) = c.addView(a.row().apply {
                addView(a.tv(n, 15f, C.SUB), lp(0, WRAP, 1f))
                addView(a.tv(v, 15f, color))
            }, lp())
            pair("Строк к добавлению", "${w.rows}")
            pair("Приход", Money.show(w.inflow, cur), C.BLUE)
            pair("Расход", Money.show(w.outflow, cur), C.RED)
            pair("Расчётный остаток", Money.show(w.calculated, cur, symbol = true))
            val key = actualKey(w.wallet.name)
            lateinit var field: Field
            fun ok(): Boolean {
                val s = st.getString(key, "")
                val r = if (s.isBlank()) null else Calculator.eval(s, cur.exp, signed = true)
                field.error((r as? Calculator.Bad)?.let { Calculator.message(it.error, cur) })
                return r !is Calculator.Bad
            }
            field = Field(a, "Фактический остаток, ${cur.code} (можно не заполнять)", st.getString(key, ""), SIGNED) {
                st.putString(key, it); ok(); go.enable(fields.all { f -> f() })
            }
            c.addView(field.view, lp().margins(a, t = 8))
            fields += ::ok
        }

        val dups = plan.rows.filter { it.status == Importer.Status.DUPLICATE || it.row.line in force }
        if (dups.isNotEmpty()) {
            head("Возможные дубли")
            val c = card()
            c.addView(a.tv("Отметьте те, что всё же нужно добавить.", 13f, C.SUB))
            for (p in dups.take(200)) c.addView(CheckBox(a).apply {
                val r = p.row
                text = "${r.date.slash()} · ${r.category} · ${Money.show(r.amount, r.currency)}" + if (r.note.isEmpty()) "" else "\n${r.note}"
                textSize = 14f
                setTextColor(C.TEXT)
                minHeight = a.dp(48)
                isChecked = r.line in force
                setOnCheckedChangeListener { _, v ->
                    st.putIntArray("force", (if (v) force + r.line else force - r.line).toIntArray())
                    a.render()
                }
            }, lp())
            if (dups.size > 200) c.addView(a.tv("и ещё ${dups.size - 200} — они не добавятся", 13f, C.SUB))
        }
        go = a.button("Импортировать") { run(d) }
        body.addView(go, lp().margins(a, t = 20))
        go.enable(fields.all { it() })
    }

    private fun run(d: Data) {
        val facts = HashMap<Long, Long>()
        for (w in d.checks) {
            val s = st.getString(actualKey(w.wallet.name), "")
            if (s.isNotBlank()) facts[w.wallet.id] = (Calculator.eval(s, w.wallet.currency.exp, signed = true) as? Calculator.Ok)?.units ?: return
        }
        val name = st.getString("name")!!
        val time = LocalDateTime.now().format(DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm"))
        a.background("Импортирую…", {
            a.app.change { b ->
                if (b !== d.book) throw BookError("Данные изменились, проверьте файл ещё раз")
                Importer.apply(d.plan, name, time, facts, today)
            }
        }, { a.message(it); cache = null; a.render() }) {
            cache = null
            st.putString("done", "Добавлено: ${d.plan.added}\nДублей пропущено: ${d.plan.duplicates}\nСтрок с ошибками: ${d.plan.skipped.size}")
            st.remove("sy")
            a.render()
        }
    }

    private fun result(): View = a.col().apply {
        setPadding(a.dp(20), a.dp(32), a.dp(20), a.dp(20))
        addView(a.tv("Импорт выполнен", 22f, bold = true), lp())
        addView(a.tv(st.getString("done")!!), lp().margins(a, t = 12, b = 24))
        addView(a.button("Готово") { a.tab("home") }, lp())
    }

    companion object {
        /** Готовый предпросмотр, чтобы не пересчитывать при каждой перерисовке. */
        private var cache: Pair<String, Data>? = null
    }
}

class BackupScreen(a: MainActivity, st: Bundle) : Screen(a, st) {
    override fun view(): View {
        val body = a.col().apply { setPadding(a.dp(16), a.dp(16), a.dp(16), a.dp(24)) }
        body.addView(a.tv("Копия — это все ваши данные одним файлом."), lp())
        body.addView(a.tv("Файл не зашифрован: кто получит его, увидит все операции.", 15f, C.AMBER), lp().margins(a, t = 8))
        if (book.wallets.isNotEmpty()) body.addView(a.button("Сохранить копию") { a.createFile("budget-$today.db", SAVE_COPY) }, lp().margins(a, t = 20))
        body.addView(a.button("Восстановить из копии", false) { a.openFile(OPEN_COPY) }, lp().margins(a, t = 12))
        if (book.wallets.isNotEmpty()) body.addView(auto(), lp().margins(a, t = 24))
        return page(a.topBar("Резервная копия", { a.pop() }), body)
    }

    /** Автоматическая копия: место, как часто, когда была последняя. */
    private fun auto(): View = a.card().apply {
        val copies = a.app.copies
        setPadding(a.dp(16), a.dp(12), a.dp(16), a.dp(16))
        addView(a.tv("Автоматическая копия", 17f, bold = true).apply { isAccessibilityHeading = true })
        if (copies.target == null) {
            addView(a.tv("Приложение само будет сохранять копию раз в неделю. Срок можно поменять.", 14f, C.SUB), lp().margins(a, t = 4, b = 14))
            addView(a.button("Включить", f = ::choosePlace), lp())
            return@apply
        }
        addView(a.tv((if (copies.folder) "Папка: ${copies.name}. Хранятся 5 последних копий." else "Файл: ${copies.name}. Каждая копия заменяет прежнюю."), 14f, C.SUB), lp().margins(a, t = 4))
        addView(a.tv(copies.last?.let { "Последняя копия: ${it.long()}" } ?: "Копии ещё не было", 14f, C.SUB), lp())
        copies.error?.let { addView(a.tv(it, 14f, C.AMBER), lp().margins(a, t = 4)) }
        val every = com.rassul.budget.core.ledger.AutoCopy.DAYS
        addView(a.chips(listOf("День", "Неделя", "Месяц"), every.indexOf(copies.days), live = true) { copies.days = every[it] }, lp().margins(a, t = 12))
        addView(a.button("Сделать копию сейчас", false, f = ::copyNow), lp().margins(a, t = 12))
        addView(a.link("Другое место", f = ::choosePlace), lp().margins(a, t = 4))
        addView(a.link("Выключить", C.RED) { copies.off(); a.app.notices.schedule(); a.render() }, lp())
    }

    private fun choosePlace() {
        a.sheet("Куда сохранять", listOf(
            Item("Папка на телефоне", sub = "5 последних копий. Если телефон потеряется, они пропадут вместе с ним") { a.pickFolder(AUTO_FOLDER) },
            Item("Один файл", sub = "Можно в облаке, если его приложение есть в списке выбора") { a.createFile("budget-auto.db", AUTO_FILE) },
        ))
    }

    private fun copyNow() = a.background("Сохраняю копию…", { a.app.copies.run(today, force = true) }) { ok ->
        a.app.notices.schedule()
        a.render()
        if (ok) a.snackbar("Копия сохранена")
    }

    private fun nameOf(uri: Uri, folder: Boolean): String {
        val doc = if (folder) DocumentsContract.buildDocumentUriUsingTree(uri, DocumentsContract.getTreeDocumentId(uri)) else uri
        return try { a.contentResolver.query(doc, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } } catch (_: Exception) { null }
            ?: "выбранное место"
    }

    override fun onFile(code: Int, uri: Uri) {
        val app = a.app
        val context = a.applicationContext
        if (code == AUTO_FOLDER || code == AUTO_FILE) {
            try { app.copies.choose(uri, code == AUTO_FOLDER, nameOf(uri, code == AUTO_FOLDER)) }
            catch (e: SecurityException) { a.message("Это место не разрешает сохранять копии без вас. Выберите другое."); return }
            copyNow()
        }
        if (code == SAVE_COPY) a.background("Сохраняю копию…", { Backup.write(context, { app.base }, uri) }) { a.snackbar("Копия сохранена") }
        if (code == OPEN_COPY) a.ask("Восстановить из копии?", "Все данные в приложении будут заменены данными из файла.", "Заменить") {
            a.background("Восстанавливаю…", {
                synchronized(app) {
                    try { Backup.restore(context, app.base, uri) } finally { app.reopen() }
                }
            }) {
                app.notices.reset()
                a.prefs.edit().remove("opsWallet").remove("lastWallet").apply()
                a.tab("home")
                a.snackbar("Данные восстановлены")
            }
        }
    }
}
