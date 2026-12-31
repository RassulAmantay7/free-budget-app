package com.rassul.budget.core.schema

/** Схема SQLite. Деньги — целые минимальные единицы, даты — текст ГГГГ-ММ-ДД. */
object Schema {
    const val VERSION = 2

    /** Шаги миграций: элемент i переводит базу из версии i в i + 1. */
    val steps: List<List<String>> = listOf(
        listOf(
            """CREATE TABLE wallet(id INTEGER PRIMARY KEY, name TEXT NOT NULL, currency TEXT NOT NULL, initial INTEGER NOT NULL,
               icon TEXT NOT NULL, color INTEGER NOT NULL, exclude_total INTEGER NOT NULL, archived INTEGER NOT NULL, sort INTEGER NOT NULL, import_id INTEGER)""",
            """CREATE TABLE category(id INTEGER PRIMARY KEY, kind TEXT NOT NULL, name TEXT NOT NULL, parent_id INTEGER, icon TEXT NOT NULL,
               color INTEGER NOT NULL, sort INTEGER NOT NULL, system_key TEXT, import_id INTEGER)""",
            """CREATE TABLE txn(id INTEGER PRIMARY KEY, wallet_id INTEGER NOT NULL REFERENCES wallet(id) DEFERRABLE INITIALLY DEFERRED,
               category_id INTEGER NOT NULL REFERENCES category(id) DEFERRABLE INITIALLY DEFERRED, amount INTEGER NOT NULL CHECK(amount <> 0),
               date TEXT NOT NULL, seq INTEGER NOT NULL, note TEXT NOT NULL, exclude_report INTEGER NOT NULL, import_id INTEGER)""",
            "CREATE INDEX txn_date ON txn(date)",
            """CREATE TABLE import_batch(id INTEGER PRIMARY KEY, file_name TEXT NOT NULL, created_at TEXT NOT NULL, added INTEGER NOT NULL,
               duplicates INTEGER NOT NULL, skipped INTEGER NOT NULL, cancelled INTEGER NOT NULL)""",
            "CREATE TABLE import_adjust(id INTEGER PRIMARY KEY, import_id INTEGER NOT NULL, wallet_id INTEGER NOT NULL, delta INTEGER NOT NULL)",
            """CREATE TABLE import_key(id INTEGER PRIMARY KEY, import_id INTEGER NOT NULL, wallet_id INTEGER NOT NULL, key TEXT NOT NULL,
               txn_id INTEGER, added INTEGER NOT NULL)""",
            "CREATE TABLE import_alias(id INTEGER PRIMARY KEY, kind TEXT, name TEXT NOT NULL, target_id INTEGER NOT NULL)",
            "CREATE TABLE meta(key TEXT PRIMARY KEY, value TEXT NOT NULL)",
        ),
        // 0.3: переводы, ввод в другой валюте, курсы
        listOf(
            "ALTER TABLE txn ADD COLUMN transfer_id INTEGER",
            "ALTER TABLE txn ADD COLUMN orig_amount INTEGER",
            "ALTER TABLE txn ADD COLUMN orig_currency TEXT",
            "ALTER TABLE txn ADD COLUMN orig_rate TEXT",
            "CREATE TABLE rate(id INTEGER PRIMARY KEY, currency TEXT NOT NULL UNIQUE, per_eur TEXT, updated TEXT NOT NULL, main INTEGER NOT NULL)",
        ),
    )
}
