package com.rassul.budget.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.rassul.budget.core.model.*
import com.rassul.budget.core.money.Currency
import com.rassul.budget.core.period.PeriodType
import com.rassul.budget.core.schema.Schema
import java.time.LocalDate

/** Тонкая обёртка SQLite: читает снимок [Book] и пишет разницу снимков. Правил здесь нет. */
class Db(context: Context, name: String = NAME) : SQLiteOpenHelper(context, name, null, Schema.VERSION) {
    override fun onConfigure(db: SQLiteDatabase) { db.setForeignKeyConstraintsEnabled(true) }
    override fun onCreate(db: SQLiteDatabase) = migrate(db, 0, Schema.VERSION)
    override fun onUpgrade(db: SQLiteDatabase, from: Int, to: Int) = migrate(db, from, to)
    private fun migrate(db: SQLiteDatabase, from: Int, to: Int) { for (v in from until to) Schema.steps[v].forEach(db::execSQL) }

    fun load(): Book = readableDatabase.let { db ->
        Book(
            wallets = db.rows("SELECT id,name,currency,initial,icon,color,exclude_total,archived,sort,import_id FROM wallet ORDER BY sort,id") {
                Wallet(getLong(0), getString(1), Currency.of(getString(2)), getLong(3), getString(4), getInt(5), flag(6), flag(7), getInt(8), longOrNull(9))
            }.associateBy { it.id },
            categories = db.rows("SELECT id,kind,name,parent_id,icon,color,sort,system_key,import_id FROM category ORDER BY sort,id") {
                Category(getLong(0), Kind.valueOf(getString(1)), getString(2), longOrNull(3), getString(4), getInt(5), getInt(6),
                    if (isNull(7)) null else getString(7), longOrNull(8))
            }.associateBy { it.id },
            txns = db.rows("SELECT id,wallet_id,category_id,amount,date,seq,note,exclude_report,import_id,transfer_id,orig_amount,orig_currency,orig_rate,person,rule_id FROM txn ORDER BY id") {
                Txn(getLong(0), getLong(1), getLong(2), getLong(3), LocalDate.parse(getString(4)), getLong(5), getString(6), flag(7), longOrNull(8),
                    longOrNull(9), if (isNull(10)) null else Original(getLong(10), Currency.of(getString(11)), getString(12)), textOrNull(13), longOrNull(14))
            }.associateBy { it.id },
            imports = db.rows("SELECT id,file_name,created_at,added,duplicates,skipped,cancelled FROM import_batch ORDER BY id") {
                ImportBatch(getLong(0), getString(1), getString(2), getInt(3), getInt(4), getInt(5), flag(6))
            }.associateBy { it.id },
            adjusts = db.rows("SELECT id,import_id,wallet_id,delta FROM import_adjust ORDER BY id") {
                ImportAdjust(getLong(0), getLong(1), getLong(2), getLong(3))
            }.associateBy { it.id },
            keys = db.rows("SELECT id,import_id,wallet_id,key,txn_id,added FROM import_key ORDER BY id") {
                ImportKey(getLong(0), getLong(1), getLong(2), getString(3), longOrNull(4), flag(5))
            }.associateBy { it.id },
            aliases = db.rows("SELECT id,kind,name,target_id FROM import_alias ORDER BY id") {
                ImportAlias(getLong(0), if (isNull(1)) null else Kind.valueOf(getString(1)), getString(2), getLong(3))
            }.associateBy { it.id },
            rates = db.rows("SELECT id,currency,per_eur,updated,main FROM rate ORDER BY id") {
                Rate(getLong(0), Currency.of(getString(1)), if (isNull(2)) null else getString(2), getString(3), flag(4))
            }.associateBy { it.id },
            budgets = db.rows("SELECT id,category_id,wallet_id,period,amount,currency FROM budget ORDER BY id") {
                Budget(getLong(0), longOrNull(1), longOrNull(2), PeriodType.valueOf(getString(3)), getLong(4), Currency.of(getString(5)))
            }.associateBy { it.id },
            rules = db.rows("SELECT id,wallet_id,category_id,amount,currency,every,unit,start,finish,note,exclude_report,to_wallet_id,into_amount,fee,done FROM rule ORDER BY id") {
                Rule(getLong(0), getLong(1), longOrNull(2), getLong(3), Currency.of(getString(4)), getInt(5), RepeatUnit.valueOf(getString(6)),
                    LocalDate.parse(getString(7)), textOrNull(8)?.let(LocalDate::parse), getString(9), flag(10), longOrNull(11), longOrNull(12), getLong(13), getInt(14))
            }.associateBy { it.id },
            photos = db.rows("SELECT id,data FROM photo ORDER BY id") { Photo(getLong(0), getString(1)) }.associateBy { it.id },
            reminders = db.rows("SELECT id,text,start,minute,every,unit,seen,active FROM reminder ORDER BY id") {
                Reminder(getLong(0), getString(1), LocalDate.parse(getString(2)), getInt(3), getInt(4), RepeatUnit.valueOf(getString(5)), getInt(6), flag(7))
            }.associateBy { it.id },
            nextId = db.rows("SELECT value FROM meta WHERE key='next_id'") { getString(0).toLong() }.firstOrNull() ?: 1L,
        )
    }

    /** Всё или ничего: при любой ошибке база остаётся прежней. */
    fun save(old: Book, new: Book) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.put("wallet", BookDiff.table(old.wallets, new.wallets)) {
                cv("id" to it.id, "name" to it.name, "currency" to it.currency.code, "initial" to it.initial, "icon" to it.icon, "color" to it.color,
                    "exclude_total" to it.excludeTotal, "archived" to it.archived, "sort" to it.sort, "import_id" to it.importId)
            }
            db.put("category", BookDiff.table(old.categories, new.categories)) {
                cv("id" to it.id, "kind" to it.kind.name, "name" to it.name, "parent_id" to it.parentId, "icon" to it.icon, "color" to it.color,
                    "sort" to it.sort, "system_key" to it.systemKey, "import_id" to it.importId)
            }
            db.put("txn", BookDiff.table(old.txns, new.txns)) {
                cv("id" to it.id, "wallet_id" to it.walletId, "category_id" to it.categoryId, "amount" to it.amount, "date" to it.date.toString(),
                    "seq" to it.seq, "note" to it.note, "exclude_report" to it.excludeReport, "import_id" to it.importId, "transfer_id" to it.transferId,
                    "orig_amount" to it.orig?.amount, "orig_currency" to it.orig?.currency?.code, "orig_rate" to it.orig?.rate,
                    "person" to it.person, "rule_id" to it.ruleId)
            }
            db.put("import_batch", BookDiff.table(old.imports, new.imports)) {
                cv("id" to it.id, "file_name" to it.fileName, "created_at" to it.createdAt, "added" to it.added, "duplicates" to it.duplicates,
                    "skipped" to it.skipped, "cancelled" to it.cancelled)
            }
            db.put("import_adjust", BookDiff.table(old.adjusts, new.adjusts)) {
                cv("id" to it.id, "import_id" to it.importId, "wallet_id" to it.walletId, "delta" to it.delta)
            }
            db.put("import_key", BookDiff.table(old.keys, new.keys)) {
                cv("id" to it.id, "import_id" to it.importId, "wallet_id" to it.walletId, "key" to it.key, "txn_id" to it.txnId, "added" to it.added)
            }
            db.put("import_alias", BookDiff.table(old.aliases, new.aliases)) {
                cv("id" to it.id, "kind" to it.kind?.name, "name" to it.name, "target_id" to it.targetId)
            }
            db.put("rate", BookDiff.table(old.rates, new.rates)) {
                cv("id" to it.id, "currency" to it.currency.code, "per_eur" to it.perEur, "updated" to it.updated, "main" to it.main)
            }
            db.put("budget", BookDiff.table(old.budgets, new.budgets)) {
                cv("id" to it.id, "category_id" to it.categoryId, "wallet_id" to it.walletId, "period" to it.period.name, "amount" to it.amount, "currency" to it.currency.code)
            }
            db.put("rule", BookDiff.table(old.rules, new.rules)) {
                cv("id" to it.id, "wallet_id" to it.walletId, "category_id" to it.categoryId, "amount" to it.amount, "currency" to it.currency.code,
                    "every" to it.every, "unit" to it.unit.name, "start" to it.start, "finish" to it.end, "note" to it.note, "exclude_report" to it.excludeReport,
                    "to_wallet_id" to it.toWalletId, "into_amount" to it.into, "fee" to it.fee, "done" to it.done)
            }
            db.put("photo", BookDiff.table(old.photos, new.photos)) { cv("id" to it.id, "data" to it.data) }
            db.put("reminder", BookDiff.table(old.reminders, new.reminders)) {
                cv("id" to it.id, "text" to it.text, "start" to it.start, "minute" to it.minute, "every" to it.every, "unit" to it.unit.name,
                    "seen" to it.seen, "active" to it.on)
            }
            db.replaceOrThrow("meta", null, cv("key" to "next_id", "value" to new.nextId.toString()))
            // Отказ внешних ключей на COMMIT оставил бы транзакцию открытой, поэтому проверяем заранее.
            check(db.rows("PRAGMA foreign_key_check") { 1 }.isEmpty()) { "Нарушены связи в базе" }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    private fun <T> SQLiteDatabase.put(table: String, d: TableDiff<T>, row: (T) -> ContentValues) {
        for (id in d.delete) delete(table, "id=?", arrayOf(id.toString()))
        for (v in d.upsert) row(v).let { cv ->
            // Не REPLACE: он удаляет строку и нарушил бы внешние ключи.
            if (update(table, cv, "id=?", arrayOf(cv.getAsString("id"))) == 0) insertOrThrow(table, null, cv)
        }
    }

    private fun cv(vararg p: Pair<String, Any?>) = ContentValues(p.size).apply {
        for ((k, v) in p) when (v) {
            null -> putNull(k); is Long -> put(k, v); is Int -> put(k, v); is Boolean -> put(k, if (v) 1 else 0); else -> put(k, v.toString())
        }
    }

    private fun Cursor.flag(i: Int) = getInt(i) != 0
    private fun Cursor.textOrNull(i: Int) = if (isNull(i)) null else getString(i)
    private fun Cursor.longOrNull(i: Int) = if (isNull(i)) null else getLong(i)
    private fun <T> SQLiteDatabase.rows(sql: String, f: Cursor.() -> T): List<T> = rawQuery(sql, null).use { c ->
        ArrayList<T>(c.count).apply { while (c.moveToNext()) add(c.f()) }
    }

    companion object { const val NAME = "budget.db" }
}
