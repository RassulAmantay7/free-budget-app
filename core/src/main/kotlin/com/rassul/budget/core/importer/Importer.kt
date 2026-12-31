package com.rassul.budget.core.importer

import com.rassul.budget.core.ledger.Ledger
import com.rassul.budget.core.model.Book
import com.rassul.budget.core.model.BookError
import com.rassul.budget.core.model.Category
import com.rassul.budget.core.model.DefaultCategories
import com.rassul.budget.core.model.ImportAdjust
import com.rassul.budget.core.model.ImportAlias
import com.rassul.budget.core.model.ImportBatch
import com.rassul.budget.core.model.ImportKey
import com.rassul.budget.core.model.Kind
import com.rassul.budget.core.model.Txn
import com.rassul.budget.core.model.Wallet
import com.rassul.budget.core.model.foldName
import com.rassul.budget.core.money.Currency
import com.rassul.budget.core.money.Money
import com.rassul.budget.core.period.Period
import java.text.Normalizer
import java.time.LocalDate
import java.time.format.DateTimeParseException

/**
 * Импорт CSV с колонками Date;Type;Category;Amount;Currency;Wallet;Note.
 * Разбор, ключи, дубли, сверка и отмена: docs/math.md, разделы 6–8.
 */
object Importer {
    const val MAX_ROWS = 50_000
    private val HEADER = listOf("date", "type", "category", "amount", "currency", "wallet", "note")

    data class Row(val line: Int, val date: LocalDate, val kind: Kind, val category: String, val amount: Long,
                   val currency: Currency, val wallet: String, val note: String)
    class Skipped(val line: Int, val reason: String, val raw: String)
    class Parsed(val rows: List<Row>, val skipped: List<Skipped>)

    fun parse(bytes: ByteArray): Parsed {
        if (bytes.isEmpty()) throw Csv.FormatError("Файл пустой")
        val text = Csv.decode(bytes)
        val first = text.lineSequence().first()
        val sep = listOf(';', ',', '\t').maxBy { s -> first.count { it == s } }
        val recs = Csv.parse(text, sep)
        val head = recs.firstOrNull()?.fields?.map { it.trim().lowercase() } ?: throw Csv.FormatError("Файл пустой")
        val missing = HEADER.filter { it !in head }
        if (missing.isNotEmpty()) throw Csv.FormatError("В файле нет колонок: " + missing.joinToString(", "))
        if (recs.size - 1 > MAX_ROWS) throw Csv.FormatError("В файле больше $MAX_ROWS строк")
        val ix = HEADER.map { head.indexOf(it) }
        val rows = ArrayList<Row>(); val skipped = ArrayList<Skipped>()
        for (r in recs.drop(1)) try { rows += row(r, head.size, ix) } catch (e: BadRow) { skipped += Skipped(r.line, e.message!!, r.raw) }
        return Parsed(rows, skipped)
    }

    private class BadRow(m: String) : RuntimeException(m)

    private fun row(r: Csv.Record, n: Int, ix: List<Int>): Row {
        if (r.fields.size != n) throw BadRow("Полей ${r.fields.size}, а должно быть $n")
        val f = ix.map { r.fields[it] }
        val date = try { LocalDate.parse(f[0].trim()) } catch (e: DateTimeParseException) { throw BadRow("Неверная дата «${f[0]}»") }
        if (date !in Period.MIN_DATE..Period.MAX_DATE) throw BadRow("Дата вне допустимых пределов")
        val kind = when (f[1].trim().lowercase()) { "income" -> Kind.INCOME; "expense" -> Kind.EXPENSE; else -> throw BadRow("Неизвестный вид «${f[1]}»") }
        val cat = norm(f[2]).ifEmpty { "Без категории" }
        val cur = try { Currency.of(f[4].trim()) } catch (e: IllegalArgumentException) { throw BadRow("Неверная валюта «${f[4]}»") }
        val amount = Money.parsePlain(f[3].trim(), cur.exp) ?: throw BadRow("Неверная сумма «${f[3]}»")
        if (amount == 0L) throw BadRow("Нулевая сумма")
        if ((amount > 0) != (kind == Kind.INCOME)) throw BadRow("Знак суммы не совпадает с видом операции")
        val wallet = norm(f[5]).ifEmpty { throw BadRow("Не указан кошелёк") }
        return Row(r.line, date, kind, cat, amount, cur, wallet, norm(f[6]))
    }

    private fun norm(s: String) = Normalizer.normalize(s, Normalizer.Form.NFC).replace("\r\n", "\n").trim()

    // Поля склеиваются с длиной, чтобы разделитель внутри заметки не смешал разные ключи.
    private fun glue(vararg s: Any) = s.joinToString("|") { it.toString().let { v -> "${v.length}:$v" } }
    private fun k1(r: Row) = glue(r.date, r.amount, r.currency.code, r.category, r.note)
    private fun k2(date: LocalDate, amount: Long, cur: Currency, categoryId: Long, note: String) = glue(date, amount, cur.code, categoryId, norm(note))

    enum class Status { ADD, DUPLICATE }
    class PlannedRow(val row: Row, val walletId: Long, val categoryId: Long, val status: Status, internal val matched: Txn?)

    /** Состояние одного кошелька после импорта; [calculated] — остаток на сегодня до поправки. */
    class WalletCheck(val wallet: Wallet, val isNew: Boolean, val rows: Int, val inflow: Long, val outflow: Long, val calculated: Long)

    /**
     * Предпросмотр. [staged] — снимок с уже созданными кошельками и категориями, но без операций.
     * [missing] — операции прошлых импортов, которых в этом файле больше нет.
     */
    class Plan internal constructor(internal val base: Book, internal val staged: Book, internal val importId: Long,
                                    val rows: List<PlannedRow>, val skipped: List<Skipped>,
                                    val newWallets: List<Wallet>, val newCategories: List<Category>, val missing: List<Txn>) {
        val added get() = rows.count { it.status == Status.ADD }
        val duplicates get() = rows.count { it.status == Status.DUPLICATE }
    }

    /** [forceAdd] — номера строк файла, которые пользователь велел добавить, хотя они похожи на дубли. */
    fun plan(book: Book, parsed: Parsed, forceAdd: Set<Int> = emptySet()): Plan {
        val importId = book.nextId
        var b = book.copy(nextId = book.nextId + 1)
        val skipped = ArrayList(parsed.skipped)
        val walletOf = HashMap<String, Long>(); 
        // Запомненное соответствие важнее нынешнего названия: иначе после переименования история задвоится.
        for (a in book.aliases.values) if (a.kind == null) walletOf[a.name] = a.targetId
        for (w in book.wallets.values) walletOf.putIfAbsent(foldName(w.name), w.id)
        // Одно название бывает и доходом, и расходом; верхний уровень важнее подкатегории.
        val catOf = HashMap<Pair<Kind, String>, Long>()
        for (a in book.aliases.values) if (a.kind != null) catOf[a.kind to a.name] = a.targetId
        for (c in book.categories.values.sortedBy { if (it.parentId == null) 0 else 1 }) if (c.systemKey == null) catOf.putIfAbsent(c.kind to foldName(c.name), c.id)
        val newW = ArrayList<Long>(); val newC = ArrayList<Long>()
        val usable = ArrayList<Triple<Row, Long, Long>>()
        for (r in parsed.rows) {
            val wid = walletOf[foldName(r.wallet)] ?: run {
                val id = b.nextId
                b = b.addWallet(r.wallet, r.currency, 0)
                b = b.copy(wallets = b.wallets + (id to b.wallets.getValue(id).copy(importId = importId)))
                walletOf[foldName(r.wallet)] = id; newW += id; id
            }
            if (b.wallets.getValue(wid).currency != r.currency) {
                skipped += Skipped(r.line, "Валюта ${r.currency.code} не совпадает с валютой кошелька", "${r.date} ${r.category}"); continue
            }
            val cid = catOf.getOrPut(r.kind to foldName(r.category)) {
                val id = b.nextId
                b = b.addCategory(r.kind, r.category)
                b = b.copy(categories = b.categories + (id to b.categories.getValue(id).copy(importId = importId)))
                newC += id; id
            }
            usable += Triple(r, wid, cid)
        }

        fun curOf(t: Txn) = book.wallets.getValue(t.walletId).currency
        fun k2t(t: Txn) = k2(t.date, t.amount, curOf(t), t.categoryId, t.note)
        val matched = arrayOfNulls<Any>(usable.size) // ImportKey (проход 1) или Txn (проход 2)
        // Проход 1: исходные ключи. Одна операция гасит не больше одной строки, даже если у неё ключи нескольких импортов.
        // Очередность: неправленая операция, удалённая, правленая. Пары подбираются увеличивающими путями (алгоритм Куна),
        // чтобы строка не осталась без пары из-за порядка перебора.
        val byKey = book.keys.values.groupBy { it.walletId to it.key }
        class Edge(val key: ImportKey, val node: Long, val rank: Int)
        val edges = usable.map { (r, wid, cid) ->
            val want = k2(r.date, r.amount, r.currency, cid, r.note)
            (byKey[wid to k1(r)] ?: emptyList()).map { k ->
                val t = k.txnId?.let { book.txns[it] }
                Edge(k, k.txnId ?: -k.id, if (t == null) 1 else if (t.walletId == wid && k2t(t) == want) 0 else 2)
            }.sortedBy { it.rank }
        }
        val owner = HashMap<Long, Int>()
        fun assign(i: Int, rank: Int, seen: HashSet<Long>): Boolean {
            for (e in edges[i]) if (e.rank <= rank && e.node !in owner) { owner[e.node] = i; matched[i] = e.key; return true }
            for (e in edges[i]) if (e.rank <= rank && seen.add(e.node) && assign(owner.getValue(e.node), rank, seen)) {
                owner[e.node] = i; matched[i] = e.key; return true
            }
            return false
        }
        for (rank in 0..2) for (i in usable.indices) if (matched[i] == null && edges[i].isNotEmpty()) assign(i, rank, HashSet())
        val takenTxns = owner.keys.filterTo(HashSet()) { it > 0 }
        // Проход 2: текущие поля свободных операций, в том числе введённых вручную.
        val free = HashMap<Pair<Long, String>, ArrayDeque<Txn>>()
        for (t in book.txns.values.sortedBy { it.id }) if (t.id !in takenTxns) free.getOrPut(t.walletId to k2t(t)) { ArrayDeque() } += t
        for (i in usable.indices) if (matched[i] == null) {
            val (r, wid, cid) = usable[i]
            free[wid to k2(r.date, r.amount, r.currency, cid, r.note)]?.removeFirstOrNull()?.let { matched[i] = it; takenTxns += it.id }
        }
        val rows = usable.mapIndexed { i, (r, wid, cid) ->
            val dup = matched[i] != null && r.line !in forceAdd
            PlannedRow(r, wid, cid, if (dup) Status.DUPLICATE else Status.ADD, if (dup) matched[i] as? Txn else null)
        }
        val span = usable.groupBy { it.second }.mapValues { (_, l) -> l.minOf { it.first.date }..l.maxOf { it.first.date } }
        // Дата берётся из исходного ключа: операцию могли перенести на другой день.
        val missing = book.keys.values.asSequence().filter { it.txnId != null && it.txnId !in takenTxns }
            .filter { k -> span[k.walletId]?.contains(LocalDate.parse(k.key.substring(3, 13))) == true }
            .mapNotNull { book.txns[it.txnId] }.distinctBy { it.id }.toList()
        // Категории, нужные только строкам-дублям, не создаём.
        val usedCats = rows.filter { it.status == Status.ADD }.mapTo(HashSet()) { it.categoryId }
        newC.retainAll(usedCats)
        b = b.copy(categories = b.categories.filterKeys { it in book.categories || it in usedCats })
        b = DefaultCategories.refresh(b) // значки и вложенность известных категорий: в файле их нет
        return Plan(book, b, importId, rows, skipped.sortedBy { it.line }, newW.map { b.wallets.getValue(it) }, newC.map { b.categories.getValue(it) }, missing)
    }

    fun check(plan: Plan, today: LocalDate): List<WalletCheck> {
        val after = apply(plan, "", "", emptyMap(), today)
        return plan.rows.groupBy { it.walletId }.map { (wid, all) ->
            val add = all.filter { it.status == Status.ADD }
            val w = after.wallets.getValue(wid)
            WalletCheck(w, plan.newWallets.any { it.id == wid }, add.size,
                add.fold(0L) { s, r -> if (r.row.amount > 0) Math.addExact(s, r.row.amount) else s },
                add.fold(0L) { s, r -> if (r.row.amount < 0) Math.subtractExact(s, r.row.amount) else s },
                Ledger.balance(listOf(w), after.txns.values, today, today))
        }
    }

    /** [actual] — фактические остатки по кошелькам; разница уходит в начальный остаток (Δ = факт − C). */
    fun apply(plan: Plan, fileName: String, createdAt: String, actual: Map<Long, Long>, today: LocalDate): Book {
        var id = plan.staged.nextId
        val txns = LinkedHashMap(plan.staged.txns); val keys = LinkedHashMap(plan.staged.keys)
        // Выше в файле — выше в списке дня, поэтому номер порядка убывает.
        val top = plan.staged.nextSeq() + plan.rows.size
        plan.rows.forEachIndexed { i, p ->
            if (p.status == Status.ADD) {
                val t = Txn(id++, p.walletId, p.categoryId, p.row.amount, p.row.date, top - i, p.row.note, importId = plan.importId)
                txns[t.id] = t
                val k = ImportKey(id++, plan.importId, p.walletId, k1(p.row), t.id, true); keys[k.id] = k
            } else if (p.matched != null) {
                val k = ImportKey(id++, plan.importId, p.walletId, k1(p.row), p.matched.id, false); keys[k.id] = k
            }
        }
        val wallets = LinkedHashMap(plan.staged.wallets); val adjusts = LinkedHashMap(plan.staged.adjusts)
        for ((wid, fact) in actual) {
            val w = wallets[wid] ?: throw BookError("Кошелёк не найден")
            val delta = Math.subtractExact(fact, Ledger.balance(listOf(w), txns.values, today, today))
            if (delta == 0L) continue
            val initial = Math.addExact(w.initial, delta)
            if (!Money.inRange(initial) || !Money.inRange(fact)) throw BookError("Слишком большая сумма")
            wallets[wid] = w.copy(initial = initial)
            val a = ImportAdjust(id++, plan.importId, wid, delta); adjusts[a.id] = a
        }
        val aliases = LinkedHashMap(plan.staged.aliases)
        val known = aliases.values.mapTo(HashSet()) { it.kind to it.name }
        fun remember(kind: Kind?, name: String, target: Long) {
            if (known.add(kind to foldName(name))) { val a = ImportAlias(id++, kind, foldName(name), target); aliases[a.id] = a }
        }
        for (r in plan.rows) {
            remember(null, r.row.wallet, r.walletId)
            if (r.categoryId in plan.staged.categories) remember(r.row.kind, r.row.category, r.categoryId)
        }
        val batch = ImportBatch(plan.importId, fileName, createdAt, plan.added, plan.duplicates, plan.skipped.size)
        return plan.staged.copy(wallets = wallets, txns = txns, keys = keys, adjusts = adjusts, aliases = aliases,
            imports = plan.staged.imports + (batch.id to batch), nextId = id)
    }

    /** Отмена импорта (docs/math.md, раздел 8). */
    fun revert(book: Book, importId: Long): Book {
        val batch = book.imports[importId] ?: throw BookError("Импорт не найден")
        if (batch.cancelled) return book
        val gone = book.txns.values.filter { it.importId == importId }.mapTo(HashSet()) { it.id }
        val txns = book.txns - gone
        // Записи других импортов о тех же операциях тоже стираем: иначе строка навсегда останется «дублем».
        val keys = book.keys.filterValues { it.importId != importId && !(it.txnId != null && it.txnId in gone) }
        val wallets = LinkedHashMap(book.wallets)
        for (a in book.adjusts.values) if (a.importId == importId)
            wallets[a.walletId]?.let { wallets[a.walletId] = it.copy(initial = Math.subtractExact(it.initial, a.delta)) }
        val imports = book.imports + (importId to batch.copy(cancelled = true))
        val dead = imports.values.filter { it.cancelled }.mapTo(HashSet()) { it.id }
        val usedCats = txns.values.mapTo(HashSet<Long?>()) { it.categoryId }.apply { book.rules.values.mapTo(this) { it.categoryId }; book.budgets.values.mapTo(this) { it.categoryId } }
        val cats = LinkedHashMap(book.categories)
        fun sweep(children: Boolean) = cats.values.filter { c ->
            c.importId in dead && c.id !in usedCats && (c.parentId != null) == children && cats.values.none { it.parentId == c.id }
        }.forEach { cats.remove(it.id) }
        sweep(true); sweep(false)
        val usedWallets = txns.values.mapTo(HashSet<Long?>()) { it.walletId }.apply {
            book.rules.values.forEach { add(it.walletId); add(it.toWalletId) }; book.budgets.values.mapTo(this) { it.walletId }
        }
        wallets.values.filter { it.importId in dead && it.id !in usedWallets && it.initial == 0L }.map { it.id }.forEach { wallets.remove(it) }
        return book.copy(wallets = wallets, categories = cats, txns = txns, keys = keys.filterValues { it.walletId in wallets },
            adjusts = book.adjusts.filterValues { it.importId != importId }, imports = imports,
            aliases = book.aliases.filterValues { if (it.kind == null) it.targetId in wallets else it.targetId in cats }).prunePhotos()
    }
}
