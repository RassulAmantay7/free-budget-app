package com.rassul.budget

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import com.rassul.budget.core.ledger.Alerts
import com.rassul.budget.core.ledger.Reminders
import com.rassul.budget.core.money.Money
import com.rassul.budget.ui.long
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** Одна строка «Напоминаний» на «Обзоре» и одно уведомление телефона. [route] и [id] — что открыть. */
class Notice(val key: String, val title: String, val text: String, val route: String, val id: Long, val moment: Int = -1)

/**
 * Собирает наступившие напоминания и предупреждения, показывает уведомления и ставит будильник на следующий момент.
 * Расчёты — в core (docs/math.md, 16–18).
 */
class Notices(private val app: App) {
    private val prefs = app.getSharedPreferences("notices", Context.MODE_PRIVATE)
    private val manager get() = app.getSystemService(NotificationManager::class.java)!!

    /** Порог бюджета в процентах и срок до оплаты в днях; 0 — выключено. */
    var percent: Int
        get() = prefs.getInt("percent", 0)
        set(v) { prefs.edit().putInt("percent", v).apply(); schedule() }
    var days: Int
        get() = prefs.getInt("days", 0)
        set(v) { prefs.edit().putInt("days", v).apply(); schedule() }
    /** Время, раньше которого предупреждения о бюджете и оплатах телефон не присылает; минут от полуночи. */
    var minute: Int
        get() = prefs.getInt("minute", 9 * 60)
        set(v) { prefs.edit().putInt("minute", v).apply(); schedule() }

    val allowed get() = app.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED && manager.areNotificationsEnabled()

    private fun set(key: String): Set<String> = prefs.getStringSet(key, emptySet())!!
    private fun add(name: String, keys: Collection<String>, today: LocalDate) {
        val old = set(name)
        if (old.containsAll(keys)) return
        // у ключей бюджетов и оплат внутри дата: старше двух лет уже не понадобятся
        val fresh = old.filter { k -> k.split(':').firstNotNullOfOrNull { p -> DATE.matchEntire(p)?.let { LocalDate.parse(p) } }.let { it == null || it > today.minusYears(2) } }
        prefs.edit().putStringSet(name, (fresh + keys).toSet()).apply()
    }

    /** [hide] — без сумм: на «Обзоре» они скрыты глазком. */
    fun list(now: Instant = Instant.now(), zone: ZoneId = ZoneId.systemDefault(), hide: Boolean = false): List<Notice> {
        fun money(x: Long, c: com.rassul.budget.core.money.Currency) = if (hide) "••••" else Money.show(x, c, symbol = true)
        val book = app.book
        val today = now.atZone(zone).toLocalDate()
        val out = ArrayList<Notice>()
        app.copies.error?.let { if (app.copies.target != null) out += Notice("copy", "Копия не сделана", it, "backup", 0) }
        for (r in book.reminders.values) {
            val k = Reminders.due(r, now, zone) ?: continue
            val at = Reminders.at(r, k, zone)!!.atZone(zone)
            out += Notice("m:${r.id}:${at.toEpochSecond()}", r.text, whenText(at.toLocalDate(), today) + ", %02d:%02d".format(at.hour, at.minute), "reminder", r.id, k)
        }
        if (days > 0) for (p in Alerts.payments(book, today, days)) {
            val r = p.rule
            val title = if (r.toWalletId == null) book.categories[r.categoryId]?.name ?: "?" else "Перевод на ${book.wallets[r.toWalletId]?.name}"
            out += Notice(p.key, title, whenText(p.date, today) + " · " + money(r.amount, r.currency) + if (r.note.isEmpty()) "" else " · ${r.note}", "rule", r.id)
        }
        if (percent > 0) for (l in Alerts.limits(book, today, percent)) {
            val name = l.budget.categoryId?.let { book.categories[it]?.name } ?: "Все расходы"
            out += Notice(l.key, "Бюджет: $name", if (l.state.over > 0) "Перерасход ${money(l.state.over, l.currency)}" else "Потрачено ${l.state.percent}, осталось ${money(l.state.left, l.currency)}", "budget", l.budget.id)
        }
        val gone = set("gone")
        return out.filter { it.key !in gone }
    }

    private fun whenText(d: LocalDate, today: LocalDate) = when (d) { today -> "Сегодня"; today.plusDays(1) -> "Завтра"; today.minusDays(1) -> "Вчера"; else -> d.long() }

    /** «Готово». */
    fun done(n: Notice) {
        if (n.moment >= 0) app.change { it.doneReminder(n.id, n.moment) } else if (n.key != "copy") add("gone", listOf(n.key), LocalDate.now())
        manager.cancel(n.key, 1)
        schedule()
    }

    /** Показанное на экране телефон второй раз не присылает. */
    fun shown(list: List<Notice>) = add("sent", list.map { it.key }, LocalDate.now())

    /** Уведомления о новом. Бюджет и оплаты — не раньше [minute]; напоминания — сразу. */
    fun push(now: Instant = Instant.now(), zone: ZoneId = ZoneId.systemDefault()) {
        val local = now.atZone(zone)
        val calm = local.hour * 60 + local.minute < minute
        val sent = set("sent")
        val all = list(now, zone)
        // снять то, что больше не актуально
        manager.activeNotifications.filter { s -> s.tag != null && all.none { it.key == s.tag } }.forEach { manager.cancel(it.tag, it.id) }
        if (allowed) {
            val fresh = all.filter { it.key !in sent && (it.moment >= 0 || !calm) }
            if (fresh.isNotEmpty()) {
                manager.createNotificationChannel(NotificationChannel("main", "Напоминания", NotificationManager.IMPORTANCE_HIGH))
                for (n in fresh) manager.notify(n.key, 1, build(n))
                add("sent", fresh.map { it.key }, local.toLocalDate())
            }
        }
    }

    // рисунок тот же, что в приложении: система берёт из него только форму
    private val icon by lazy {
        val size = (24 * app.resources.displayMetrics.density).toInt()
        val b = android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888)
        com.rassul.budget.ui.IconDrawable("bell", -1, size).apply { setBounds(0, 0, size, size) }.draw(android.graphics.Canvas(b))
        android.graphics.drawable.Icon.createWithBitmap(b)
    }

    private fun build(n: Notice): Notification {
        // разные data — разные PendingIntent для каждого уведомления
        val data = Uri.fromParts("budget", n.key, null)
        val open = PendingIntent.getActivity(app, 0, Intent(app, MainActivity::class.java).setData(data).putExtra("route", n.route).putExtra("id", n.id), FLAGS)
        val ok = PendingIntent.getBroadcast(app, 0, Intent(app, NoticeReceiver::class.java).setAction(DONE).setData(data), FLAGS)
        return Notification.Builder(app, "main").setSmallIcon(icon).setContentTitle(n.title).setContentText(n.text)
            .setContentIntent(open).setAutoCancel(true).setVisibility(Notification.VISIBILITY_PRIVATE).setCategory(Notification.CATEGORY_REMINDER)
            .apply { if (n.key != "copy") addAction(Notification.Action.Builder(null, "Готово", ok).build()) }.build()
    }

    /** Один будильник на ближайшее: напоминание или ежедневную проверку бюджетов, оплат и срока копии. */
    fun schedule(now: Instant = Instant.now(), zone: ZoneId = ZoneId.systemDefault()) {
        val times = app.book.reminders.values.mapNotNullTo(ArrayList()) { Reminders.next(it, now, zone) }
        if (percent > 0 || days > 0 || app.copies.target != null) {
            val time = LocalTime.of(minute / 60, minute % 60)
            val day = now.atZone(zone).toLocalDate()
            times += listOf(day, day.plusDays(1)).map { it.atTime(time).atZone(zone).toInstant() }.first { it > now }
        }
        val intent = PendingIntent.getBroadcast(app, 0, Intent(app, NoticeReceiver::class.java).setAction(TICK), FLAGS)
        val alarms = app.getSystemService(AlarmManager::class.java)!!
        val at = times.minOrNull()
        if (at == null) alarms.cancel(intent) else alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at.toEpochMilli(), intent)
    }

    /** После восстановления копии номера записей другие. */
    fun reset() { manager.cancelAll(); prefs.edit().remove("gone").remove("sent").apply(); schedule() }

    companion object {
        const val DONE = "com.rassul.budget.DONE"
        const val TICK = "com.rassul.budget.TICK"
        private const val FLAGS = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        private val DATE = Regex("\\d{4}-\\d{2}-\\d{2}")
    }
}

/** Будильник, кнопка «Готово», перезагрузка телефона, обновление приложения, перевод часов. */
class NoticeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as App
        val result = goAsync()
        Thread {
            try {
                val n = app.notices
                if (intent.action == Notices.DONE) n.list().firstOrNull { it.key == intent.data?.schemeSpecificPart }?.let(n::done)
                else {
                    n.schedule() // сначала следующий будильник, чтобы сбой ниже не оборвал цепочку
                    app.copies.run(LocalDate.now())
                    n.push()
                }
            } catch (e: Exception) { android.util.Log.w("budget", e) } finally { result?.finish() }
        }.start()
    }
}
