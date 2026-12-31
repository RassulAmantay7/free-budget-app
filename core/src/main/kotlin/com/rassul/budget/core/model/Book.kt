package com.rassul.budget.core.model

import com.rassul.budget.core.ledger.Ledger
import com.rassul.budget.core.money.Currency
import com.rassul.budget.core.money.Money
import com.rassul.budget.core.period.Period
import java.time.LocalDate

/**
 * Неизменяемый снимок всех данных. Каждое действие возвращает новый снимок, а :app записывает
 * разницу ([diff]) одной транзакцией. Поэтому правила живут только здесь и проверяются без телефона,
 * а «Отменить» — это запись прежнего снимка.
 */
data class Book(
    val wallets: Map<Long, Wallet> = emptyMap(),
    val categories: Map<Long, Category> = emptyMap(),
    val txns: Map<Long, Txn> = emptyMap(),
    val imports: Map<Long, ImportBatch> = emptyMap(),
    val adjusts: Map<Long, ImportAdjust> = emptyMap(),
    val keys: Map<Long, ImportKey> = emptyMap(),
    val aliases: Map<Long, ImportAlias> = emptyMap(),
    val rates: Map<Long, Rate> = emptyMap(),
    val nextId: Long = 1,
) {
    /** Кошельки общего итога в основной валюте; считается один раз на снимок (docs/math.md, 11.2). */
    val total: Fx.Total by lazy(LazyThreadSafetyMode.PUBLICATION) { Fx.total(this) }

    /** Данные для расчётов: одного кошелька — в его валюте, всех (null) — приведённый снимок. */
    fun view(walletId: Long?): Book = if (walletId != null) this else total.book

    val main: Currency get() = rates.values.firstOrNull { it.main }?.currency
        ?: wallets.values.minWithOrNull(compareBy({ it.sort }, { it.id }))?.currency ?: Fx.EUR

    // --- Валюты ---
    fun setMain(c: Currency): Book = withRate(c).let { b -> b.copy(rates = b.rates.mapValues { (_, r) -> r.copy(main = r.currency == c) }) }

    /** [perEur] — единиц валюты за 1 EUR. Уже записанные операции не меняются. */
    fun setRate(c: Currency, perEur: String, today: LocalDate): Book {
        if (c == Fx.EUR) throw BookError("Курс евро к евро всегда 1")
        val q = Fx.parse(perEur) ?: throw BookError("Курс — число больше нуля, до 8 знаков после запятой")
        val b = withRate(c)
        val old = b.rates.values.first { it.currency == c }
        if (old.perEur != null && java.math.BigDecimal(old.perEur).compareTo(q) == 0) return b
        return b.copy(rates = b.rates + (old.id to old.copy(perEur = q.toPlainString(), updated = today.toString())))
    }

    private fun withRate(c: Currency): Book = if (rates.values.any { it.currency == c }) this else
        copy(rates = rates + (Fx.id(c) to Rate(Fx.id(c), c, if (c == Fx.EUR) "1" else null, "")))

    // --- Кошельки ---
    fun addWallet(name: String, currency: Currency, initial: Long, icon: String = "wallet", color: Int = 0, excludeTotal: Boolean = false): Book {
        checkAmount(initial)
        val w = Wallet(nextId, walletName(name, null), currency, initial, icon, color, excludeTotal, sort = wallets.size)
        val b = copy(wallets = wallets + (w.id to w), nextId = nextId + 1)
        return if (rates.isEmpty()) b else if (wallets.isEmpty()) b.setMain(currency) else b.withRate(currency) // валюта первого кошелька — основная
    }

    fun editWallet(w: Wallet): Book {
        val old = wallets[w.id] ?: throw BookError("Кошелёк не найден")
        checkAmount(w.initial)
        if (w.currency != old.currency && txns.values.any { it.walletId == w.id })
            throw BookError("Валюту нельзя сменить: в кошельке уже есть операции")
        return copy(wallets = wallets + (w.id to w.copy(name = walletName(w.name, w.id)))).let { if (rates.isEmpty()) it else it.withRate(w.currency) }
    }

    fun deleteWallet(id: Long): Book = copy(
        wallets = wallets - id, txns = txns.filterValues { it.walletId != id },
        keys = keys.filterValues { it.walletId != id }, adjusts = adjusts.filterValues { it.walletId != id },
        aliases = aliases.filterValues { it.kind != null || it.targetId != id },
    )

    private fun walletName(name: String, self: Long?): String {
        val n = name.trim()
        if (n.isEmpty()) throw BookError("Введите название кошелька")
        if (wallets.values.any { it.id != self && foldName(it.name) == foldName(n) }) throw BookError("Кошелёк «$n» уже есть")
        return n
    }

    // --- Категории ---
    fun addCategory(kind: Kind, name: String, parentId: Long? = null, icon: String = "other", color: Int = 0, systemKey: String? = null): Book {
        val c = Category(nextId, kind, name.trim(), parentId, icon, color, categories.size, systemKey)
        checkCategory(c)
        return copy(categories = categories + (c.id to c), nextId = nextId + 1)
    }

    fun editCategory(c: Category): Book {
        val old = categories[c.id] ?: throw BookError("Категория не найдена")
        if (old.systemKey != null) throw BookError("Служебную категорию изменить нельзя")
        if (old.kind != c.kind) throw BookError("Вид категории изменить нельзя")
        val n = c.copy(name = c.name.trim(), systemKey = null)
        checkCategory(n)
        return copy(categories = categories + (n.id to n))
    }

    private fun checkCategory(c: Category) {
        if (c.name.isEmpty()) throw BookError("Введите название категории")
        // Служебные не в счёт: иначе импорт файла с категорией «Комиссия за перевод» прерывался бы.
        if (categories.values.any { it.id != c.id && it.systemKey == null && it.kind == c.kind && it.parentId == c.parentId && foldName(it.name) == foldName(c.name) })
            throw BookError("Категория «${c.name}» уже есть")
        val pid = c.parentId ?: return
        val p = categories[pid] ?: throw BookError("Родительская категория не найдена")
        if (pid == c.id || p.parentId != null || categories.values.any { it.parentId == c.id })
            throw BookError("Вложенность — не больше двух уровней")
        if (p.kind != c.kind) throw BookError("Подкатегория должна быть того же вида, что и родительская")
    }

    /** Операции категории [from] (и её подкатегорий) переходят в [to], сама [from] удаляется. */
    fun mergeCategory(from: Long, to: Long): Book {
        val a = removable(from)
        val b = categories[to] ?: throw BookError("Категория не найдена")
        if (a.kind != b.kind) throw BookError("Объединять можно только категории одного вида")
        val gone = subtree(from)
        if (to in gone) throw BookError("Выберите другую категорию")
        return copy(
            categories = categories - gone,
            txns = txns.mapValues { (_, t) -> if (t.categoryId in gone) t.copy(categoryId = to) else t },
            aliases = aliases.mapValues { (_, a) -> if (a.kind != null && a.targetId in gone) a.copy(targetId = to) else a },
        )
    }

    fun deleteCategoryWithTxns(id: Long): Book {
        removable(id)
        val gone = subtree(id)
        return deleteTxns(txns.values.filter { it.categoryId in gone }.map { it.id }.toSet()).copy(categories = categories - gone, aliases = aliases.filterValues { it.kind == null || it.targetId !in gone })
    }

    private fun removable(id: Long): Category {
        val c = categories[id] ?: throw BookError("Категория не найдена")
        if (c.systemKey != null) throw BookError("Служебную категорию удалить нельзя")
        return c
    }

    private fun subtree(id: Long) = categories.values.filter { it.id == id || it.parentId == id }.map { it.id }.toSet()

    // --- Операции ---
    /** [units] — положительная сумма в валюте [entry] (null — валюта кошелька); знак ставится по виду категории. */
    fun addTxn(walletId: Long, categoryId: Long, units: Long, date: LocalDate, note: String = "", excludeReport: Boolean = false, entry: Currency? = null): Book {
        val (x, orig) = entered(walletId, units, entry)
        val t = Txn(nextId, walletId, categoryId, signed(categoryId, x), date, nextSeq(), note.trim(), excludeReport, orig = orig)
        checkTxn(t)
        return copy(txns = txns + (t.id to t), nextId = nextId + 1)
    }

    fun editTxn(id: Long, walletId: Long, categoryId: Long, units: Long, date: LocalDate, note: String, excludeReport: Boolean, entry: Currency? = null): Book {
        val old = txns[id] ?: throw BookError("Операция не найдена")
        if (categories[old.categoryId]?.kind == Kind.ADJUST) throw BookError("Корректировку можно только удалить")
        if (old.transferId != null) throw BookError("Перевод правится целиком")
        // Прежняя пересчитанная сумма остаётся, пока не изменились исходная сумма, валюта или валюта кошелька (docs/math.md, 11.4).
        val same = old.orig != null && old.orig.amount == units && old.orig.currency == entry && wallets[old.walletId]?.currency == wallets[walletId]?.currency
        val (x, orig) = if (same) Math.abs(old.amount) to old.orig else entered(walletId, units, entry)
        val t = old.copy(walletId = walletId, categoryId = categoryId, amount = signed(categoryId, x), date = date, orig = orig,
            seq = if (date == old.date) old.seq else nextSeq(), note = note.trim(), excludeReport = excludeReport)
        checkTxn(t)
        return copy(txns = txns + (id to t))
    }

    private fun entered(walletId: Long, units: Long, entry: Currency?): Pair<Long, Original?> {
        val cur = wallets[walletId]?.currency ?: throw BookError("Выберите кошелёк")
        if (entry == null || entry == cur) return units to null
        checkAmount(units)
        val x = Fx.convert(this, units, entry, cur) ?: throw BookError("Укажите курс ${entry.code} и ${cur.code}, чтобы пересчитать сумму")
        if (x == 0L && units > 0) throw BookError("После пересчёта сумма равна нулю: увеличьте её или проверьте курс")
        return x to Original(units, entry, Fx.shown(this, entry, cur)!!)
    }

    /**
     * Перевод между кошельками (docs/math.md, 11.3). [out] списывается, [into] зачисляется (при одной валюте равно [out]),
     * [fee] — расход первого кошелька. [transferId] != null — правка существующего перевода: номера строк сохраняются.
     */
    fun putTransfer(from: Long, to: Long, out: Long, into: Long, fee: Long, date: LocalDate, note: String = "", transferId: Long? = null): Book {
        val a = wallets[from] ?: throw BookError("Выберите кошелёк, с которого переводите")
        val z = wallets[to] ?: throw BookError("Выберите кошелёк, на который переводите")
        if (from == to) throw BookError("Выберите два разных кошелька")
        if (out <= 0 || into <= 0) throw BookError("Сумма должна быть больше нуля")
        if (fee < 0) throw BookError("Сумма комиссии не может быть отрицательной")
        if (a.currency == z.currency && out != into) throw BookError("В одной валюте суммы перевода должны совпадать")
        val old = transferId?.let(::transfer)
        if (transferId != null && old?.whole != true) throw BookError("Второй кошелёк удалён: перевод можно только удалить")
        var b = system(TRANSFER_KEY, Kind.TRANSFER, "Перевод", "transfer")
        if (fee > 0) b = b.system(FEE_KEY, Kind.EXPENSE, "Комиссия за перевод", "percent", 0xFFC0392B.toInt())
        var id = b.nextId
        val group = transferId ?: id++
        val move = b.systemId(TRANSFER_KEY)!!
        val keep = old?.takeIf { it.out!!.date == date }
        var seq = b.nextSeq()
        fun leg(was: Txn?, kept: Txn?, w: Long, cat: Long, x: Long) =
            Txn(was?.id ?: id++, w, cat, x, date, kept?.seq ?: seq++, note.trim(), transferId = group)
        // Порядок нового перевода внутри дня: сверху зачисление, под ним списание и комиссия. Правка порядок не меняет.
        val rows = listOfNotNull(
            if (fee > 0) leg(old?.fee, keep?.fee, from, b.systemId(FEE_KEY)!!, -fee) else null,
            leg(old?.out, keep?.out, from, move, -out), leg(old?.into, keep?.into, to, move, into),
        )
        rows.forEach(b::checkTxn)
        return b.copy(txns = b.txns.filterValues { transferId == null || it.transferId != transferId } + rows.associateBy { it.id }, nextId = id)
    }

    /** Строки одного перевода; без стороны, чей кошелёк удалён. */
    class Transfer(val out: Txn?, val into: Txn?, val fee: Txn?) { val whole get() = out != null && into != null }

    fun transfer(id: Long): Transfer {
        val rows = txns.values.filter { it.transferId == id }
        val (legs, fee) = rows.partition { categories[it.categoryId]?.kind == Kind.TRANSFER }
        return Transfer(legs.firstOrNull { it.amount < 0 }, legs.firstOrNull { it.amount > 0 }, fee.firstOrNull())
    }

    private fun systemId(key: String) = categories.values.firstOrNull { it.systemKey == key }?.id

    /** Служебная категория; одноимённая категория пользователя ей не мешает. */
    private fun system(key: String, kind: Kind, name: String, icon: String, color: Int = 0): Book {
        if (systemId(key) != null) return this
        val c = Category(nextId, kind, name, null, icon, color, categories.size, key)
        return copy(categories = categories + (c.id to c), nextId = nextId + 1)
    }

    private fun signed(categoryId: Long, units: Long): Long {
        if (units <= 0) throw BookError("Сумма должна быть больше нуля")
        return when (categories[categoryId]?.kind) {
            Kind.INCOME -> units
            Kind.EXPENSE -> -units
            else -> throw BookError("Выберите категорию")
        }
    }

    private fun checkTxn(t: Txn) {
        if (t.walletId !in wallets) throw BookError("Выберите кошелёк")
        checkAmount(t.amount)
        if (t.date !in Period.MIN_DATE..Period.MAX_DATE) throw BookError("Дата вне допустимых пределов")
    }

    /** Ключи импорта остаются, чтобы удалённая операция не вернулась при повторном импорте. */
    fun deleteTxns(ids: Set<Long>): Book {
        if (ids.isEmpty()) return this
        val gone = withPairs(ids)
        return copy(
            txns = txns - gone,
            keys = keys.mapValues { (_, k) -> if (k.txnId != null && k.txnId in gone) k.copy(txnId = null) else k },
        )
    }

    /** Перевод удаляется целиком. */
    fun withPairs(ids: Set<Long>): Set<Long> {
        val groups = ids.mapNotNullTo(HashSet()) { txns[it]?.transferId }
        return if (groups.isEmpty()) ids else ids + txns.values.filter { it.transferId in groups }.map { it.id }
    }

    /** Корректировка до фактического остатка (docs/math.md, раздел 5). Остаток уже верен → тот же снимок. */
    fun adjustBalance(walletId: Long, actual: Long, today: LocalDate): Book {
        val w = wallets[walletId] ?: throw BookError("Кошелёк не найден")
        checkAmount(actual)
        val x = Math.subtractExact(actual, Ledger.balance(listOf(w), txns.values, today, today))
        if (x == 0L) return this
        checkAmount(x)
        val b = system(ADJUST_KEY, Kind.ADJUST, "Корректировка", "adjust")
        val cat = b.systemId(ADJUST_KEY)!!
        val t = Txn(b.nextId, walletId, cat, x, today, b.nextSeq())
        return b.copy(txns = b.txns + (t.id to t), nextId = b.nextId + 1)
    }

    fun nextSeq(): Long = (txns.values.maxOfOrNull { it.seq } ?: 0L) + 1

    private fun checkAmount(x: Long) { if (!Money.inRange(x)) throw BookError("Слишком большая сумма") }

    companion object { const val ADJUST_KEY = "adjust"; const val TRANSFER_KEY = "transfer"; const val FEE_KEY = "transfer_fee" }
}

/** Изменения одной таблицы между снимками. */
class TableDiff<T>(val upsert: List<T>, val delete: List<Long>) { val isEmpty get() = upsert.isEmpty() && delete.isEmpty() }

object BookDiff {
    fun <T> table(old: Map<Long, T>, new: Map<Long, T>): TableDiff<T> =
        if (old === new) TableDiff(emptyList(), emptyList())
        else TableDiff(new.filter { (id, v) -> old[id] != v }.values.toList(), old.keys.filter { it !in new })
}
