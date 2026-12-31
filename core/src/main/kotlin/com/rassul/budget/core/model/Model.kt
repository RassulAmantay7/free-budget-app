package com.rassul.budget.core.model

import com.rassul.budget.core.money.Currency
import com.rassul.budget.core.period.PeriodType
import java.time.LocalDate

/** Вид категории. ADJUST («Корректировка») и TRANSFER («Перевод») — служебные, в доход и расход не входят. */
enum class Kind { INCOME, EXPENSE, ADJUST, TRANSFER }

data class Wallet(
    val id: Long, val name: String, val currency: Currency, val initial: Long,
    val icon: String = "wallet", val color: Int = 0, val excludeTotal: Boolean = false,
    val archived: Boolean = false, val sort: Int = 0,
    /** Импорт, создавший кошелёк (нужно для отмены). */ val importId: Long? = null,
)

data class Category(
    val id: Long, val kind: Kind, val name: String, val parentId: Long? = null,
    val icon: String = "other", val color: Int = 0, val sort: Int = 0,
    val systemKey: String? = null, val importId: Long? = null,
)

/**
 * [amount] — со знаком, в валюте кошелька: доход +, расход −. [seq] задаёт порядок внутри дня: больше — выше.
 * [transferId] — общий номер строк одного перевода: списание, зачисление, комиссия (docs/math.md, 11.3).
 * [orig] — как сумма была введена, если в другой валюте (11.4).
 */
data class Txn(
    val id: Long, val walletId: Long, val categoryId: Long, val amount: Long, val date: LocalDate,
    val seq: Long, val note: String = "", val excludeReport: Boolean = false, val importId: Long? = null,
    val transferId: Long? = null, val orig: Original? = null,
    /** Кому дано в долг или кто вернул (docs/math.md, 15). */ val person: String? = null,
    /** Правило, создавшее операцию; самого правила может уже не быть. */ val ruleId: Long? = null,
)

/** Бюджет на категорию с подкатегориями; [categoryId] = null — все расходы, [walletId] = null — «Итого» (docs/math.md, 13). */
data class Budget(val id: Long, val categoryId: Long?, val walletId: Long?, val period: PeriodType, val amount: Long, val currency: Currency)

enum class RepeatUnit { DAY, WEEK, MONTH, YEAR }

/**
 * Регулярная операция (docs/math.md, 14). Перевод, если задан [toWalletId]: тогда [categoryId] = null, [into] — сколько
 * зачислить (null — по курсу дня), [fee] — комиссия. [amount] > 0 в валюте [currency]. [done] — сколько дат обработано.
 */
data class Rule(
    val id: Long, val walletId: Long, val categoryId: Long?, val amount: Long, val currency: Currency,
    val every: Int, val unit: RepeatUnit, val start: LocalDate, val end: LocalDate? = null, val note: String = "",
    val excludeReport: Boolean = false, val toWalletId: Long? = null, val into: Long? = null, val fee: Long = 0, val done: Int = 0,
)

/**
 * Напоминание (docs/math.md, 16). [minute] — местное время, минут от полуночи; [every] = 0 — один раз.
 * [seen] — сколько первых моментов уже обработано.
 */
data class Reminder(
    val id: Long, val text: String, val start: LocalDate, val minute: Int, val every: Int, val unit: RepeatUnit,
    val seen: Int = 0, val on: Boolean = true,
)

/** Картинка кошелька: JPEG в Base64. Кошелёк ссылается на неё значком «photo:номер». */
data class Photo(val id: Long, val data: String)

/** Исходная сумма (> 0), её валюта и курс: сколько единиц валюты кошелька за 1 единицу [currency], для показа. */
data class Original(val amount: Long, val currency: Currency, val rate: String)

/** Валюта и её курс: [perEur] единиц за 1 EUR, null — не задан. [main] — валюта общего итога (одна). */
data class Rate(val id: Long, val currency: Currency, val perEur: String?, val updated: String, val main: Boolean = false)

data class ImportBatch(
    val id: Long, val fileName: String, val createdAt: String,
    val added: Int, val duplicates: Int, val skipped: Int, val cancelled: Boolean = false,
)

/** Поправка начального остатка, сделанная импортом. */
data class ImportAdjust(val id: Long, val importId: Long, val walletId: Long, val delta: Long)

/** Исходный ключ одной строки файла (docs/math.md, раздел 6). txnId = null — операцию удалил пользователь. */
data class ImportKey(val id: Long, val importId: Long, val walletId: Long, val key: String, val txnId: Long?, val added: Boolean)

/** Какому кошельку ([kind] = null) или категории соответствует название из файла. Переживает переименование и объединение. */
data class ImportAlias(val id: Long, val kind: Kind?, val name: String, val targetId: Long)

/** Единое сравнение названий: без регистра, крайних пробелов и различий Unicode-записи. */
fun foldName(s: String): String = java.text.Normalizer.normalize(s.trim(), java.text.Normalizer.Form.NFC)
    .map { it.uppercaseChar().lowercaseChar() }.joinToString("")

class BookError(message: String) : RuntimeException(message)
