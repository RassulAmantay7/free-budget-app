package com.rassul.budget.core.model

import com.rassul.budget.core.money.Currency
import java.time.LocalDate

/** Вид категории. ADJUST — служебная «Корректировка», в доход и расход не входит. */
enum class Kind { INCOME, EXPENSE, ADJUST }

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

/** [amount] — со знаком: доход +, расход −. [seq] задаёт порядок внутри дня: больше — выше. */
data class Txn(
    val id: Long, val walletId: Long, val categoryId: Long, val amount: Long, val date: LocalDate,
    val seq: Long, val note: String = "", val excludeReport: Boolean = false, val importId: Long? = null,
)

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
