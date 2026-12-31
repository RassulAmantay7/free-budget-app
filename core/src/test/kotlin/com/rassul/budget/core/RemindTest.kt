package com.rassul.budget.core

import com.rassul.budget.core.ledger.*
import com.rassul.budget.core.model.*
import com.rassul.budget.core.money.Currency
import com.rassul.budget.core.period.PeriodType
import com.rassul.budget.core.schema.Schema
import org.junit.Assert.*
import org.junit.Test
import java.time.*
import kotlin.random.Random

/** Таблицы и правила docs/math.md, разделы 16–18. Все данные выдуманы. */
class RemindTest {
    private val EUR = Fx.EUR; private val KZT = Currency.of("KZT"); private val USD = Currency.of("USD")
    private val UTC: ZoneId = ZoneOffset.UTC; private val BERLIN = ZoneId.of("Europe/Berlin"); private val ALMATY = ZoneId.of("Asia/Almaty")
    private fun d(s: String) = LocalDate.parse(s)
    private fun at(s: String, z: ZoneId = UTC): Instant = LocalDateTime.parse(s).atZone(z).toInstant()
    private fun fails(part: String, f: () -> Unit) { val e = assertThrows(BookError::class.java) { f() }; assertTrue(e.message, e.message!!.contains(part)) }
    private fun rem(start: String, time: String, every: Int = 1, unit: RepeatUnit = RepeatUnit.MONTH, seen: Int = 0, on: Boolean = true, id: Long = 0) =
        Reminder(id, "Полить цветы", d(start), LocalTime.parse(time).let { it.hour * 60 + it.minute }, every, unit, seen, on)
    private fun Book.only() = reminders.values.single()
    private fun check(r: Reminder, now: Instant, due: Int?, next: Instant?, z: ZoneId = UTC) { assertEquals("наступило", due, Reminders.due(r, now, z)); assertEquals("следующий", next, Reminders.next(r, now, z)) }

    // --- 16. Напоминания ---
    @Test fun monthlyTable() {
        val b = Book().putReminder(rem("2027-01-31", "09:00"), at("2027-01-01T00:00"), UTC); val r = b.only(); assertEquals(0, r.seen)
        check(r, at("2027-01-31T08:59"), null, at("2027-01-31T09:00")); check(r, at("2027-01-31T09:00"), 0, at("2027-02-28T09:00"))
        val now = at("2027-04-01T10:00"); check(r, now, 2, at("2027-04-30T09:00")); assertEquals(at("2027-03-31T09:00"), Reminders.at(r, 2, UTC))
        val done = b.doneReminder(r.id, 2).only(); assertEquals(3, done.seen); check(done, now, null, at("2027-04-30T09:00"))
    }

    @Test fun onceTable() {
        val b = Book().putReminder(rem("2027-03-05", "18:30", 0), at("2027-03-05T18:29"), UTC); val r = b.only(); val now = at("2027-03-05T18:30")
        check(r, at("2027-03-05T18:29"), null, now); check(r, now, 0, null); check(r, at("2030-01-01T00:00"), 0, null)
        val x = b.doneReminder(r.id, 0); assertEquals(1, x.reminders.size); assertEquals(1, x.only().seen); check(x.only(), now, null, null)
    }

    @Test fun dailyTable() {
        val now = at("2027-01-10T08:00")
        val r = Book().putReminder(rem("2027-01-01", "08:00", unit = RepeatUnit.DAY, seen = 99), now, UTC).only(); assertEquals(10, r.seen); check(r, now, null, at("2027-01-11T08:00"))
        assertEquals(9, Book().putReminder(rem("2027-01-01", "08:00", unit = RepeatUnit.DAY), now.minusMillis(1), UTC).only().seen)
        // «Готово» для показанного k = 0, когда уже наступил k = 1.
        val b = Book().putReminder(rem("2027-01-01", "08:00", unit = RepeatUnit.DAY), at("2026-12-31T00:00"), UTC); val id = b.only().id
        val x = b.doneReminder(id, 0); assertEquals(1, x.only().seen); check(x.only(), at("2027-01-02T08:00"), 1, at("2027-01-03T08:00"))
        // Повторное «Готово» и неизвестный номер ничего не меняют.
        val y = b.doneReminder(id, 4); assertSame(y, y.doneReminder(id, 2)); assertSame(y, y.doneReminder(id, 4)); assertSame(y, y.doneReminder(999, 7))
        // Дата телефона ушла вперёд и вернулась: молчит до обработанной даты, выключение и включение лечит.
        val back = at("2027-01-02T09:00"); check(y.only(), back, null, at("2027-01-06T08:00"))
        val cured = y.putReminder(y.only().copy(on = false), back, UTC).let { it.putReminder(it.only().copy(on = true), back, UTC) }.only()
        assertEquals(2, cured.seen); check(cured, back, null, at("2027-01-03T08:00"))
    }

    @Test fun berlinClockChange() {
        val s = rem("2027-03-28", "02:30", 0); val m = Instant.parse("2027-03-28T01:30:00Z")
        check(s, at("2027-03-28T03:00", BERLIN), null, m, BERLIN); assertEquals(m, at("2027-03-28T03:30", BERLIN)); check(s, m, 0, null, BERLIN)
        val a = rem("2027-10-31", "02:30", 0); val f = Instant.parse("2027-10-31T00:30:00Z")
        check(a, f.minusMillis(1), null, f, BERLIN); check(a, f, 0, null, BERLIN); check(a, Instant.parse("2027-10-31T01:10:00Z"), 0, null, BERLIN)
        // Повтор держит местное время по обе стороны перехода.
        val r = rem("2027-03-27", "08:00", unit = RepeatUnit.DAY)
        assertEquals(listOf("2027-03-27T07:00:00Z", "2027-03-28T06:00:00Z", "2027-03-29T06:00:00Z"), (0..2).map { Reminders.at(r, it, BERLIN).toString() })
    }

    @Test fun zoneChangeAndLimits() {
        val r = rem("2027-01-01", "08:00", unit = RepeatUnit.DAY); val now = Instant.parse("2027-01-01T05:00:00Z")
        check(r, now, 0, at("2027-01-02T08:00", ALMATY), ALMATY); check(r, now, null, Instant.parse("2027-01-01T07:00:00Z"), BERLIN)
        val e = rem("2100-12-30", "23:59", unit = RepeatUnit.DAY); assertEquals(at("2100-12-31T23:59"), Reminders.at(e, 1, UTC)); assertNull(Reminders.at(e, 2, UTC))
        check(e, at("2101-06-01T00:00"), 1, null); assertNull(Reminders.at(rem("2027-01-01", "00:00", 0), 1, UTC))
        assertNull(Reminders.at(rem("2100-01-01", "00:00", 999, RepeatUnit.YEAR), 1, UTC))
        val off = r.copy(on = false); check(off, now, null, null, ALMATY)
        assertEquals(at("2027-01-15T08:00"), Reminders.at(rem("2027-01-01", "08:00", 2, RepeatUnit.WEEK), 1, UTC)); assertEquals(at("2029-02-28T08:00"), Reminders.at(rem("2028-02-29", "08:00", 1, RepeatUnit.YEAR), 1, UTC))
    }

    @Test fun editAndSwitch() {
        val b = Book().putReminder(rem("2027-01-31", "09:00"), at("2027-01-01T00:00"), UTC); val r = b.only(); val now = at("2027-04-01T10:00")
        fun put(x: Reminder, t: Instant = now, from: Book = b) = from.putReminder(x, t, UTC)
        // Только текст: наступившее остаётся наступившим, номер не из формы, новых записей нет.
        val t = put(r.copy(text = "  Счётчики ", seen = 77)); assertEquals(r.copy(text = "Счётчики"), t.only()); assertEquals(b.nextId, t.nextId); assertEquals(2, Reminders.due(t.only(), now, UTC))
        // Каждое поле расписания: прошлое не срабатывает.
        for (x in listOf(r.copy(start = d("2027-01-30")), r.copy(minute = 541), r.copy(every = 2), r.copy(unit = RepeatUnit.WEEK))) put(x).only().let { assertEquals(Reminders.passed(x, now, UTC), it.seen); assertNull(Reminders.due(it, now, UTC)); assertNotNull(Reminders.next(it, now, UTC)) }
        // Выключить и включить.
        val off = put(r.copy(on = false)); assertEquals(0, off.only().seen); check(off.only(), now, null, null)
        val on = put(off.only().copy(on = true), from = off).only(); assertEquals(3, on.seen); check(on, now, null, at("2027-04-30T09:00"))
        // «Один раз»: в прошлом нельзя создать, включить и перенести; текст прошедшего и выключенное — можно.
        val past = rem("2027-03-05", "18:30", 0); val same = rem("2027-04-01", "10:00", 0)
        fails("уже прошло") { put(past) }; fails("уже прошло") { put(same) }; assertEquals(0, put(same.copy(minute = 601), from = Book()).only().seen); fails("уже прошло") { put(r.copy(every = 0)) }
        val o = put(past, at("2027-03-01T00:00"), Book()).let { it.doneReminder(it.only().id, 0) }; val p = o.only()
        put(p.copy(text = "Другое", unit = RepeatUnit.DAY), from = o).only().let { assertEquals("Другое", it.text); assertEquals(1, it.seen) }
        fails("уже прошло") { put(p.copy(minute = 5), from = o) }; assertNotNull(Reminders.next(put(p.copy(start = d("2027-05-05")), from = o).only(), now, UTC))
        val z = put(p.copy(on = false, minute = 5), from = o); assertFalse(z.only().on); fails("уже прошло") { put(z.only().copy(on = true), from = z) }
        assertFalse(put(past.copy(on = false), from = Book()).only().on); fails("уже прошло") { put(rem("2100-12-31", "10:00"), at("2101-01-01T00:00")) }
        assertTrue(b.deleteReminder(r.id).reminders.isEmpty()); assertEquals(b, b.deleteReminder(999))
    }

    @Test fun inputErrors() {
        val now = at("2027-01-01T00:00"); val r = rem("2027-02-01", "09:00"); fun put(x: Reminder) = Book().putReminder(x, now, UTC)
        fails("о чём напомнить") { put(r.copy(text = " \n ")) }; fails("200") { put(r.copy(text = "я".repeat(201))) }; assertEquals(200, put(r.copy(text = " " + "я".repeat(200))).only().text.length)
        fails("999") { put(r.copy(every = 1000)) }; fails("999") { put(r.copy(every = -1)) }; assertEquals(999, put(r.copy(every = 999)).only().every)
        fails("пределов") { put(r.copy(start = d("2101-01-01"))) }; fails("пределов") { put(r.copy(start = d("1899-12-31"))) }; fails("не найдено") { put(r.copy(id = 5)) }
        for (m in listOf(-1, 1440)) assertThrows(IllegalArgumentException::class.java) { put(r.copy(minute = m)) }
        assertEquals(at("2027-02-01T23:59"), Reminders.at(put(r.copy(minute = 1439)).only(), 0, UTC)); assertEquals(at("2027-02-01T00:00"), Reminders.at(put(r.copy(minute = 0)).only(), 0, UTC))
    }

    /** Сверка с прямым перебором моментов по определению; часы идут и вперёд, и назад. */
    @Test fun remindersRandom() {
        val rnd = Random(16); val zones = listOf(UTC, BERLIN, ALMATY, ZoneId.of("America/New_York"))
        repeat(1500) {
            val z = zones[rnd.nextInt(4)]; val once = rnd.nextInt(5) == 0; val u = RepeatUnit.entries[rnd.nextInt(4)]; val n = rnd.nextInt(1, 5); val start = d("2027-01-01").plusDays(rnd.nextLong(400)); val min = rnd.nextInt(1440)
            val ms = (0 until if (once) 1 else 1200).map { k -> val i = k.toLong() * n
                val day = when (u) { RepeatUnit.DAY -> start.plusDays(i); RepeatUnit.WEEK -> start.plusDays(7 * i); RepeatUnit.MONTH -> start.plusMonths(i); RepeatUnit.YEAR -> start.plusMonths(12 * i) }
                day.atTime(min / 60, min % 60).atZone(z).toInstant() to day }.filter { it.second.year <= 2100 }.map { it.first }
            var b = Book().putReminder(Reminder(0, "Х", start, min, if (once) 0 else n, u), at("2026-12-01T00:00"), z); var seen = 0
            repeat(6) {
                val now = at("2027-01-01T00:00").plusSeconds(rnd.nextLong(800L * 86400)); val r = b.only(); val due = ms.indices.lastOrNull { it >= seen && ms[it] <= now }
                check(r, now, due, ms.indices.firstOrNull { it >= seen && ms[it] > now }?.let { ms[it] }, z)
                if (due != null && rnd.nextBoolean()) { b = b.doneReminder(r.id, due); seen = due + 1; assertEquals(seen, b.only().seen) }
            }
        }
    }

    // --- 17. Предупреждения ---
    private val T = d("2027-04-10")
    /** Кошельки 1 (EUR), 2 (KZT, q = 500); категории 3 Еда, 4 Транспорт. */
    private fun base() = Book().setMain(EUR).setRate(KZT, "500", T).addWallet("Е", EUR, 0).addWallet("К", KZT, 0).addCategory(Kind.EXPENSE, "Еда").addCategory(Kind.EXPENSE, "Транспорт")
    private fun Book.budget(x: Long, cat: Long? = 3, w: Long? = 1, c: Currency = EUR, p: PeriodType = PeriodType.MONTH) = putBudget(Budget(0, cat, w, p, x, c))
    private fun Book.spend(x: Long, cat: Long = 3, day: LocalDate = T) = addTxn(1, cat, x, day)

    @Test fun limitTable() {
        val b = base().budget(20000); val id = b.budgets.keys.single()
        fun one(s: Long, p: Int = 80) = Alerts.limits(b.spend(s), T, p).singleOrNull()
        assertTrue(Alerts.limits(b, T, 50).isEmpty()); assertNull(one(15999))
        fun row(s: Long, pct: String, left: Long, over: Long, key: String) = one(s)!!.let { assertEquals(listOf(pct, left, over), listOf(it.state.percent, it.state.left, it.state.over)); assertEquals("b:$id:MONTH:2027-04-01:$key", it.key); assertEquals(EUR, it.currency) }
        row(16000, "80%", 4000, 0, "80"); row(20000, "100%", 0, 0, "80"); row(20001, "100%", 0, 1, "over")
        assertNull(one(19999, 100)); assertEquals("b:$id:MONTH:2027-04-01:100", one(20000, 100)!!.key)
        for (p in Alerts.PERCENTS) { assertNull(one(200L * p - 1, p)); assertNotNull(one(200L * p, p)) }
        // Без округления: 2 из 3 — это 66,7 %, до 70 % не дотягивает.
        val t = base().budget(3).spend(2); assertTrue(Alerts.limits(t, T, 70).isEmpty()); assertEquals(1, Alerts.limits(t, T, 50).size)
    }

    @Test fun limitKeysAndRates() {
        // Новый период — новый ключ и новый счёт; сумма и бюджет не влияют на ключ убранного предупреждения.
        val b = base().budget(100).spend(90).spend(95, day = d("2027-05-02")); fun keys(x: Book, day: String) = Alerts.limits(x, d(day), 80).map { it.key }
        assertNotEquals(keys(b, "2027-04-10"), keys(b, "2027-05-02")); assertEquals(keys(b, "2027-04-10"), keys(b.spend(5), "2027-04-30")); assertTrue(keys(b, "2027-05-01").isEmpty())
        // Разные кошельки, виды периода и категории — отдельные предупреждения.
        val m = base().budget(100).budget(100, p = PeriodType.WEEK).budget(100, w = null).budget(100, cat = null).budget(100, cat = 4).spend(90)
        assertEquals(4, Alerts.limits(m, T, 80).size); assertEquals(4, keys(m, "2027-04-10").toSet().size); assertTrue(keys(m, "2027-04-10").any { ":WEEK:2027-04-05:" in it })
        // Лимит в другой валюте: 50 000.00 KZT = 100.00 EUR; без курса и с нулём после пересчёта — молчит, остальные работают.
        val k = base().budget(5000000, w = null, c = KZT); assertTrue(Alerts.limits(k.spend(7999), T, 80).isEmpty())
        Alerts.limits(k.spend(8000), T, 80).single().let { assertEquals(10000L to 2000L, it.state.limit to it.state.left); assertEquals(EUR, it.currency) }
        val u = base().budget(100, w = null, c = USD).budget(249, cat = 4, w = null, c = KZT).budget(100, cat = null).spend(90).spend(90, 4)
        assertNull(Alerts.limits(u, T, 50).single().budget.categoryId); assertEquals(2, Alerts.limits(u.setRate(USD, "1.25", T), T, 50).size)
    }

    private fun rule(start: String, unit: RepeatUnit = RepeatUnit.MONTH, end: String? = null, done: Int = 0, id: Long = 9) = Rule(id, 1, 3, 100, EUR, 1, unit, d(start), end?.let(::d), done = done)
    private fun pays(t: String, n: Int, vararg r: Rule) = Alerts.payments(base().copy(rules = r.associateBy { it.id }), d(t), n)

    @Test fun paymentTable() {
        val r = rule("2027-01-15"); fun dates(t: String, n: Int, x: Rule = r) = pays(t, n, x).map { it.date.toString() }
        pays("2027-01-14", 1, r).single().let { assertEquals(d("2027-01-15"), it.date); assertEquals("r:9:2027-01-15", it.key); assertEquals(r, it.rule) }
        assertTrue(dates("2027-01-13", 1).isEmpty()); assertTrue(dates("2027-01-15", 1).isEmpty()); assertEquals(listOf("2027-02-15"), dates("2027-02-14", 1, r.copy(done = 1)))
        for (n in Alerts.DAYS) { assertEquals(1, pays(d("2027-01-15").minusDays(n.toLong()).toString(), n, r).size); assertTrue(pays(d("2027-01-14").minusDays(n.toLong()).toString(), n, r).isEmpty()) }
        // Правило стоит из-за ошибки: сегодняшняя и прошлые даты не считаются, берётся первая будущая.
        assertEquals(listOf("2027-04-15"), dates("2027-04-13", 2))
        // Дата уже обработана (телефон переводили назад) — следующая, а она далеко.
        assertTrue(dates("2027-01-14", 7, r.copy(done = 1)).isEmpty())
        // Законченное правило: последняя дата включительно, дальше тишина; то же после 2100 года.
        val e = rule("2027-01-15", end = "2027-02-15"); assertEquals(listOf("2027-02-15"), dates("2027-02-14", 1, e.copy(done = 1))); assertTrue(dates("2027-02-15", 7, e.copy(done = 2)).isEmpty()); assertTrue(dates("2027-03-14", 7, e).isEmpty())
        assertTrue(dates("2027-02-14", 1, e.copy(end = d("2027-02-14"), done = 1)).isEmpty()); assertTrue(dates("2100-12-31", 7, rule("2100-12-30", RepeatUnit.DAY)).isEmpty())
        // Одна ближайшая дата на правило, порядок — по дате.
        assertEquals(listOf(8L to "2027-01-11", 9L to "2027-01-15"), pays("2027-01-10", 7, r, rule("2027-01-01", RepeatUnit.DAY, id = 8)).map { it.rule.id to it.date.toString() })
    }

    // --- 18. Копия, схема ---
    @Test fun autoCopy() {
        val last = d("2027-01-01"); fun due(t: String, n: Int = 7) = AutoCopy.due(last, d(t), n)
        assertFalse(due("2027-01-07")); assertTrue(due("2027-01-08")); assertTrue(due("2026-12-31")); assertFalse(due("2027-01-01")); assertTrue(AutoCopy.due(null, last, 30))
        assertFalse(due("2027-01-01", 1)); assertTrue(due("2027-01-02", 1)); assertFalse(due("2027-01-30", 30)); assertTrue(due("2027-01-31", 30)); assertEquals(5, AutoCopy.KEEP); assertEquals(listOf(1, 7, 30), AutoCopy.DAYS)
    }

    @Test fun yuanAndSchema() {
        val b = Fx.seed(Book()); assertEquals("7.06230848", b.rates.values.single { it.currency.code == "CNY" }.perEur)
        // 483.98 KZT = 1 EUR = 7.06 CNY; 100 CNY = 6853 KZT.
        val y = Currency.of("CNY"); assertEquals(706L, Fx.convert(b, 100, EUR, y)); assertEquals(685300L, Fx.convert(b, 10000, y, KZT))
        val own = b.setRate(y, "8", T); assertSame(own, Fx.seed(own))
        assertEquals(4, Schema.VERSION); assertEquals(Schema.VERSION, Schema.steps.size); assertTrue(Schema.steps[3].single().startsWith("CREATE TABLE reminder("))
    }
}
