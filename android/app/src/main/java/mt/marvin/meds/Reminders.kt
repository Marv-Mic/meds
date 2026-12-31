package mt.marvin.meds

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * One alarm per used time of day, plus one per item with its own clock time. It only shows a notification when something is still unticked.
 * A group is a time of day ("Morning") or an item with its own time ("#12").
 */
object Reminders {
    const val DUE = "mt.marvin.meds.DUE"
    const val DONE = "mt.marvin.meds.TAKEN"
    private const val CHANNEL = "reminders"

    private fun number(group: String) = if (group.startsWith("#")) 1000 + group.drop(1).toInt() else SLOTS.indexOf(group)
    private fun groups(b: Book) = SLOTS + b.items.map { "#${it.id}" }
    fun left(b: Book, day: LocalDate, group: String) =
        if (group.startsWith("#")) b.left(day, EXACT).filter { "#${it.item.id}" == group } else b.left(day, group)

    private fun intent(c: Context, action: String, group: String, day: LocalDate? = null): PendingIntent =
        PendingIntent.getBroadcast(c, number(group),
            Intent(c, ReminderReceiver::class.java).setAction(action).putExtra("slot", group).putExtra("day", day?.toString()),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    fun nm(c: Context): NotificationManager = c.getSystemService(NotificationManager::class.java)

    fun onTime(c: Context) = c.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

    fun schedule(c: Context) {
        val am = c.getSystemService(AlarmManager::class.java)
        val b = Store.book(c)
        val now = LocalDateTime.now()
        val next = b.nextAlarms(now) + b.nextExact(now).mapKeys { "#${it.key}" }
        for (g in groups(b)) {
            val pi = intent(c, DUE, g)
            val at = next[g]?.atZone(ZoneId.systemDefault())?.toInstant()?.toEpochMilli()
            when {
                at == null -> am.cancel(pi)
                am.canScheduleExactAlarms() -> am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
                else -> am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            }
        }
    }

    fun show(c: Context, group: String) {
        val b = Store.book(c)
        val day = LocalDate.now()
        val left = left(b, day, group)
        if (!b.remind || left.isEmpty()) return
        nm(c).createNotificationChannel(NotificationChannel(CHANNEL, "Reminders", NotificationManager.IMPORTANCE_HIGH))
        val open = PendingIntent.getActivity(c, 10, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        fun base() = Notification.Builder(c, CHANNEL).setSmallIcon(R.drawable.ic_note).setColor(c.getColor(R.color.accent)).setContentIntent(open).setAutoCancel(true)
        fun more(x: Due) = listOf(x.item.note, Words.about(x.item, x.event, day)).filter { it.isNotEmpty() }.joinToString(". ")
        val one = left.singleOrNull()
        val lines = if (one != null) more(one) else left.joinToString("\n") { it.item.title + more(it).let { m -> if (m.isEmpty()) "" else ", $m" } }
        nm(c).notify(number(group) + 1, base()
            .setContentTitle(one?.item?.title ?: "${left.size} things to do")
            .setContentText(if (one != null) lines else left.joinToString(", ") { it.item.title })
            .setStyle(Notification.BigTextStyle().bigText(lines))
            .setCategory(Notification.CATEGORY_REMINDER)
            // Names stay hidden on a locked screen when the phone hides sensitive notifications.
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setPublicVersion(base().setContentTitle("Reminder").build())
            .addAction(Notification.Action.Builder(null, if (left.size == 1) "Done" else "All done", intent(c, DONE, group, day)).build())
            .build())
    }

    fun hide(c: Context, group: String) = nm(c).cancel(number(group) + 1)

    /** Removes reminders that no longer apply. */
    fun tidy(c: Context) {
        val b = Store.book(c)
        for (g in groups(b)) if (left(b, LocalDate.now(), g).isEmpty()) hide(c, g)
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val group = i.getStringExtra("slot") ?: return
        if (i.action == Reminders.DONE) {
            val day = LocalDate.parse(i.getStringExtra("day") ?: return)
            val b = Store.book(c)
            Reminders.left(b, day, group).forEach { b.tick(it, true, LocalDateTime.now()) }
            Store.save(c)
            Reminders.hide(c, group)
            MainActivity.visible?.draw()
        } else {
            Reminders.show(c, group)
            Reminders.schedule(c)
        }
    }
}

/** Android forgets alarms after a restart or an update, so set them again. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        Reminders.schedule(c)
        if (i.action != Intent.ACTION_BOOT_COMPLETED) return
        // The phone was off at reminder time: catch up if that was in the last three hours.
        val now = LocalDateTime.now()
        val b = Store.book(c)
        val all = b.times.toList() + b.items.filter { EXACT in it.slots }.map { "#${it.id}" to it.at }
        for ((g, t) in all) {
            val at = now.toLocalDate().atTime(t)
            if (at <= now && at > now.minusHours(3)) Reminders.show(c, g)
        }
    }
}
