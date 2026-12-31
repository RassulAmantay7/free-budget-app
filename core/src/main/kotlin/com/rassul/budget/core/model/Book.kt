package com.rassul.budget.core.model

import com.rassul.budget.core.ledger.Budgets
import com.rassul.budget.core.ledger.Debts
import com.rassul.budget.core.ledger.Ledger
import com.rassul.budget.core.ledger.Reminders
import com.rassul.budget.core.ledger.Repeats
import com.rassul.budget.core.money.Currency
import com.rassul.budget.core.money.Money
import com.rassul.budget.core.period.Period
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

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
    val budgets: Map<Long, Budget> = emptyMap(),
    val rules: Map<Long, Rule> = emptyMap(),
    val photos: Map<Long, Photo> = emptyMap(),
    val reminders: Map<Long, Reminder> = emptyMap(),
    val nextId: Long = 1,
    /** Только у приведённого снимка: исходные данные, из которых он посчитан. */ val source: Book? = null,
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
        if (w.currency != old.currency && rules.values.any { it.walletId == w.id || it.toWalletId == w.id })
            throw BookError("Валюту нельзя сменить: для кошелька есть регулярная операция")
        return copy(wallets = wallets + (w.id to w.copy(name = walletName(w.name, w.id)))).let { if (rates.isEmpty()) it else it.withRate(w.currency) }.prunePhotos()
    }

    /** Своя картинка вместо значка; [data] — JPEG в Base64. */
    fun setWalletPhoto(walletId: Long, data: String): Book {
        val w = wallets[walletId] ?: throw BookError("Кошелёк не найден")
        if (data.length > 400_000) throw BookError("Картинка слишком большая")
        val p = Photo(nextId, data)
        return copy(photos = photos + (p.id to p), wallets = wallets + (walletId to w.copy(icon = PHOTO + p.id)), nextId = nextId + 1).prunePhotos()
    }

    fun photoOf(w: Wallet): Photo? = if (w.icon.startsWith(PHOTO)) photos[w.icon.removePrefix(PHOTO).toLongOrNull()] else null

    internal fun prunePhotos(): Book {
        val used = wallets.values.mapNotNullTo(HashSet()) { photoOf(it)?.id }
        return if (photos.keys.all { it in used }) this else copy(photos = photos.filterKeys { it in used })
    }

    fun deleteWallet(id: Long): Book = copy(
        wallets = wallets - id, txns = txns.filterValues { it.walletId != id },
        keys = keys.filterValues { it.walletId != id }, adjusts = adjusts.filterValues { it.walletId != id },
        aliases = aliases.filterValues { it.kind != null || it.targetId != id },
        budgets = budgets.filterValues { it.walletId != id }, rules = rules.filterValues { it.walletId != id && it.toWalletId != id },
    ).prunePhotos()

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
        if (p.systemKey != null) throw BookError("В служебную категорию нельзя добавить подкатегорию")
        if (p.kind != c.kind) throw BookError("Подкатегория должна быть того же вида, что и родительская")
    }

    /** Операции категории [from] (и её подкатегорий) переходят в [to], сама [from] удаляется. */
    fun mergeCategory(from: Long, to: Long): Book {
        val a = removable(from)
        val b = categories[to] ?: throw BookError("Категория не найдена")
        if (b.systemKey != null) throw BookError("В служебную категорию нельзя перенести операции")
        if (a.kind != b.kind) throw BookError("Объединять можно только категории одного вида")
        val gone = subtree(from)
        if (to in gone) throw BookError("Выберите другую категорию")
        return copy(
            categories = categories - gone,
            txns = txns.mapValues { (_, t) -> if (t.categoryId in gone) t.copy(categoryId = to) else t },
            aliases = aliases.mapValues { (_, a) -> if (a.kind != null && a.targetId in gone) a.copy(targetId = to) else a },
            rules = rules.mapValues { (_, r) -> if (r.categoryId in gone) r.copy(categoryId = to) else r },
            // Бюджет переходит к новой категории; если у неё такой уже есть, остаётся он. Бюджет самой [from] важнее бюджетов её подкатегорий.
            budgets = budgets.values.sortedBy { if (it.categoryId == from) 1 else if (it.categoryId in gone) 2 else 0 }.map { if (it.categoryId in gone) it.copy(categoryId = to) else it }
                .distinctBy { Triple(it.categoryId, it.walletId, it.period) }.associateBy { it.id },
        )
    }

    fun deleteCategoryWithTxns(id: Long): Book {
        removable(id)
        val gone = subtree(id)
        return deleteTxns(txns.values.filter { it.categoryId in gone }.map { it.id }.toSet()).copy(categories = categories - gone, aliases = aliases.filterValues { it.kind == null || it.targetId !in gone },
            rules = rules.filterValues { it.categoryId !in gone }, budgets = budgets.filterValues { it.categoryId !in gone })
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
        ordinary(categoryId)
        return added(walletId, categoryId, units, date, note, excludeReport, entry)
    }

    private fun ordinary(categoryId: Long) { if (categories[categoryId]?.systemKey != null) throw BookError("Выберите другую категорию") }

    private fun added(walletId: Long, categoryId: Long, units: Long, date: LocalDate, note: String, excludeReport: Boolean, entry: Currency?): Book {
        val (x, orig) = entered(walletId, units, entry)
        val t = Txn(nextId, walletId, categoryId, signed(categoryId, x), date, nextSeq(), note.trim(), excludeReport, orig = orig)
        checkTxn(t)
        return copy(txns = txns + (t.id to t), nextId = nextId + 1)
    }

    fun editTxn(id: Long, walletId: Long, categoryId: Long, units: Long, date: LocalDate, note: String, excludeReport: Boolean, entry: Currency? = null): Book {
        val old = txns[id] ?: throw BookError("Операция не найдена")
        if (categories[old.categoryId]?.kind == Kind.ADJUST) throw BookError("Корректировку можно только удалить")
        if (old.transferId != null) throw BookError("Перевод правится целиком")
        if (old.person != null) throw BookError("Долг правится на своём экране")
        ordinary(categoryId)
        return edited(old, walletId, categoryId, units, date, note, excludeReport, entry)
    }

    private fun edited(old: Txn, walletId: Long, categoryId: Long, units: Long, date: LocalDate, note: String, excludeReport: Boolean, entry: Currency?): Book {
        // Прежняя пересчитанная сумма остаётся, пока не изменились исходная сумма, валюта или валюта кошелька (docs/math.md, 11.4).
        val same = old.orig != null && old.orig.amount == units && old.orig.currency == entry && wallets[old.walletId]?.currency == wallets[walletId]?.currency
        val (x, orig) = if (same) Math.abs(old.amount) to old.orig else entered(walletId, units, entry)
        val t = old.copy(walletId = walletId, categoryId = categoryId, amount = signed(categoryId, x), date = date, orig = orig,
            seq = if (date == old.date) old.seq else nextSeq(), note = note.trim(), excludeReport = excludeReport)
        checkTxn(t)
        return copy(txns = txns + (t.id to t))
    }

    // --- Долги (docs/math.md, 15) ---
    /**
     * Дал в долг ([back] = false) или мне вернули ([back] = true). [units] — в валюте долга [entry], кошелёк любой.
     * [id] != null — правка.
     */
    fun putDebt(id: Long?, back: Boolean, person: String, walletId: Long, units: Long, entry: Currency, date: LocalDate, today: LocalDate, note: String = "", excludeReport: Boolean = false): Book {
        val name = person.trim()
        if (name.isEmpty()) throw BookError("Введите имя")
        val old = id?.let { txns[it] ?: throw BookError("Операция не найдена") }
        val key = if (back) BACK_KEY else LEND_KEY
        if (old != null && categories[old.categoryId]?.systemKey != key) throw BookError("Вид долга изменить нельзя")
        if (back) {
            val left = Debts.returnable(this, name, entry, date, today, id)
            if (units > left) throw BookError(if (left <= 0) "$name сейчас ничего не должен вам в этой валюте"
                else "Сумма больше долга: осталось ${Money.show(left, entry, symbol = true)}. Излишек запишите отдельным доходом")
        }
        val b = if (back) system(BACK_KEY, Kind.INCOME, "Вернули долг", "wallet_in") else system(LEND_KEY, Kind.EXPENSE, "Долг", "handcoin")
        val cat = b.systemId(key)!!
        val n = if (old == null) b.added(walletId, cat, units, date, note, excludeReport, entry) else b.edited(old, walletId, cat, units, date, note, excludeReport, entry)
        val tid = old?.id ?: b.nextId
        return n.copy(txns = n.txns + (tid to n.txns.getValue(tid).copy(person = name)))
    }

    // --- Бюджеты (docs/math.md, 13) ---
    /** [Budget.id] = 0 — новый. Валюта — кошелька или, для «Итого», основная; при правке прежняя сумма остаётся в своей валюте. */
    fun putBudget(b: Budget): Book {
        if (b.amount <= 0) throw BookError("Сумма должна быть больше нуля")
        checkAmount(b.amount)
        if (b.period !in Budgets.PERIODS) throw BookError("Выберите период")
        if (b.categoryId != null && categories[b.categoryId]?.kind != Kind.EXPENSE) throw BookError("Выберите категорию расходов")
        if (b.walletId != null && b.walletId !in wallets) throw BookError("Выберите кошелёк")
        if (budgets.values.any { it.id != b.id && it.categoryId == b.categoryId && it.walletId == b.walletId && it.period == b.period })
            throw BookError("Такой бюджет уже есть")
        if (b.id != 0L && b.id !in budgets) throw BookError("Бюджет не найден")
        val n = if (b.id == 0L) b.copy(id = nextId) else b
        return copy(budgets = budgets + (n.id to n), nextId = if (b.id == 0L) nextId + 1 else nextId)
    }

    fun deleteBudget(id: Long): Book = copy(budgets = budgets - id)

    // --- Регулярные операции (docs/math.md, 14) ---
    /** [Rule.id] = 0 — новое. Счётчик обработанных дат ведётся здесь, [Rule.done] на входе не важен. */
    fun putRule(rule: Rule, today: LocalDate): Book {
        val w = wallets[rule.walletId] ?: throw BookError("Выберите кошелёк")
        if (rule.amount <= 0) throw BookError("Сумма должна быть больше нуля")
        checkAmount(rule.amount)
        var r = rule.copy(note = rule.note.trim())
        if (r.toWalletId != null) {
            val z = wallets[r.toWalletId] ?: throw BookError("Выберите кошелёк, на который переводите")
            if (z.id == w.id) throw BookError("Выберите два разных кошелька")
            if (r.fee < 0 || r.into != null && r.into!! <= 0) throw BookError("Сумма должна быть больше нуля")
            checkAmount(r.fee); r.into?.let(::checkAmount)
            r = r.copy(categoryId = null, currency = w.currency, into = if (z.currency == w.currency) null else r.into)
        } else {
            val c = categories[r.categoryId] ?: throw BookError("Выберите категорию")
            ordinary(c.id)
            if (c.kind != Kind.INCOME && c.kind != Kind.EXPENSE) throw BookError("Выберите категорию")
            r = r.copy(into = null, fee = 0)
        }
        if (r.every !in 1..999) throw BookError("Повтор — от 1 до 999")
        if (r.start !in Period.MIN_DATE..Period.MAX_DATE) throw BookError("Дата вне допустимых пределов")
        if (r.end != null && r.end!! < r.start) throw BookError("Дата окончания раньше начала")
        val old = if (r.id == 0L) null else rules[r.id] ?: throw BookError("Регулярная операция не найдена")
        r = when {
            old == null -> r.copy(id = nextId, done = 0)
            old.start != r.start || old.unit != r.unit || old.every != r.every -> {
                val last = if (old.done > 0) Repeats.date(old, old.done - 1) else null
                if (r.start < today) throw BookError("Дата следующей операции уже прошла")
                if (last != null && r.start <= last) throw BookError("Операция на эту дату уже создана, выберите дату позже")
                r.copy(done = 0)
            }
            // Законченное правило продлили: даты, прошедшие за это время, не создаются.
            old.end != null && Repeats.next(old) == null && old.end != r.end -> r.copy(done = maxOf(old.done, Repeats.countBefore(r, today)))
            else -> r.copy(done = old.done)
        }
        return copy(rules = rules + (r.id to r), nextId = if (old == null) nextId + 1 else nextId)
    }

    fun deleteRule(id: Long): Book = copy(rules = rules - id)

    // --- Напоминания (docs/math.md, 16) ---
    fun putReminder(reminder: Reminder, now: Instant, zone: ZoneId): Book {
        val r = reminder.copy(text = reminder.text.trim())
        if (r.text.isEmpty()) throw BookError("Напишите, о чём напомнить")
        if (r.text.length > 200) throw BookError("Слишком длинный текст: до 200 знаков")
        if (r.every !in 0..999) throw BookError("Повтор — от 1 до 999")
        require(r.minute in 0..1439)
        if (r.start !in Period.MIN_DATE..Period.MAX_DATE) throw BookError("Дата вне допустимых пределов")
        val old = if (r.id == 0L) null else reminders[r.id] ?: throw BookError("Напоминание не найдено")
        val same = old != null && old.start == r.start && old.minute == r.minute && old.every == r.every && (r.every == 0 || old.unit == r.unit)
        val seen = if (same && (old!!.on || !r.on)) old.seen else {
            val past = Reminders.passed(r, now, zone)
            if (r.on && Reminders.at(r, past, zone) == null) throw BookError("Это время уже прошло, выберите другое")
            past
        }
        val id = old?.id ?: nextId
        return copy(reminders = reminders + (id to r.copy(id = id, seen = seen)), nextId = if (old == null) nextId + 1 else nextId)
    }

    /** «Готово» для показанного момента [k]. */
    fun doneReminder(id: Long, k: Int): Book = reminders[id]?.takeIf { it.seen <= k }?.let { copy(reminders = reminders + (id to it.copy(seen = k + 1))) } ?: this

    fun deleteReminder(id: Long): Book = copy(reminders = reminders - id)

    /** Операция правила на дату [date] вместе с отметкой о ней. */
    internal fun perform(r: Rule, date: LocalDate): Book {
        val before = txns.keys
        val b = if (r.toWalletId == null) added(r.walletId, r.categoryId!!, r.amount, date, r.note, r.excludeReport, r.currency) else {
            val from = wallets.getValue(r.walletId).currency
            val to = wallets.getValue(r.toWalletId).currency
            val into = r.into ?: Fx.convert(this, r.amount, from, to) ?: throw BookError("Укажите курс ${from.code} и ${to.code}")
            if (into == 0L) throw BookError("После пересчёта сумма равна нулю: увеличьте её или проверьте курс")
            putTransfer(r.walletId, r.toWalletId, r.amount, into, r.fee, date, r.note)
        }
        return b.copy(txns = b.txns.mapValues { (id, t) -> if (id in before) t else t.copy(ruleId = r.id) }, rules = b.rules + (r.id to r.copy(done = r.done + 1)))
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
            Txn(was?.id ?: id++, w, cat, x, date, kept?.seq ?: seq++, note.trim(), transferId = group, ruleId = was?.ruleId)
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

    companion object { const val ADJUST_KEY = "adjust"; const val TRANSFER_KEY = "transfer"; const val FEE_KEY = "transfer_fee"
        const val LEND_KEY = "lend"; const val BACK_KEY = "lend_back"; const val PHOTO = "photo:" }
}

/** Изменения одной таблицы между снимками. */
class TableDiff<T>(val upsert: List<T>, val delete: List<Long>) { val isEmpty get() = upsert.isEmpty() && delete.isEmpty() }

object BookDiff {
    fun <T> table(old: Map<Long, T>, new: Map<Long, T>): TableDiff<T> =
        if (old === new) TableDiff(emptyList(), emptyList())
        else TableDiff(new.filter { (id, v) -> old[id] != v }.values.toList(), old.keys.filter { it !in new })
}
