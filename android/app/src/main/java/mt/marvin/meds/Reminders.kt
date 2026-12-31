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

/** One alarm per used time of day. It only shows a notification when something is still unticked. */
object Reminders {
    const val DUE = "mt.marvin.meds.DUE"
    const val TAKEN = "mt.marvin.meds.TAKEN"
    private const val CHANNEL = "reminders"

    private fun intent(c: Context, action: String, slot: String, day: LocalDate? = null): PendingIntent =
        PendingIntent.getBroadcast(c, SLOTS.indexOf(slot),
            Intent(c, ReminderReceiver::class.java).setAction(action).putExtra("slot", slot).putExtra("day", day?.toString()),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    fun nm(c: Context): NotificationManager = c.getSystemService(NotificationManager::class.java)

    fun onTime(c: Context) = c.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

    fun schedule(c: Context) {
        val am = c.getSystemService(AlarmManager::class.java)
        val next = Store.book(c).nextAlarms(LocalDateTime.now())
        for (s in SLOTS) {
            val pi = intent(c, DUE, s)
            val at = next[s]?.atZone(ZoneId.systemDefault())?.toInstant()?.toEpochMilli()
            when {
                at == null -> am.cancel(pi)
                am.canScheduleExactAlarms() -> am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
                else -> am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            }
        }
    }

    fun show(c: Context, slot: String) {
        val b = Store.book(c)
        val day = LocalDate.now()
        val left = b.pending(day, slot)
        if (!b.remind || left.isEmpty()) return
        nm(c).createNotificationChannel(NotificationChannel(CHANNEL, "Reminders", NotificationManager.IMPORTANCE_HIGH))
        val open = PendingIntent.getActivity(c, 10, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        fun base() = Notification.Builder(c, CHANNEL).setSmallIcon(R.drawable.ic_note).setContentIntent(open).setAutoCancel(true)
        val names = left.joinToString("\n") { x -> x.med.name + if (x.med.dose.isEmpty()) "" else ", " + x.med.dose }
        nm(c).notify(SLOTS.indexOf(slot) + 1, base()
            .setContentTitle(if (slot == ANY) "Not ticked yet today" else "$slot: not ticked yet")
            .setContentText(names.replace("\n", " · "))
            .setStyle(Notification.BigTextStyle().bigText(names))
            .setCategory(Notification.CATEGORY_REMINDER)
            // Names stay hidden on a locked screen when the phone hides sensitive notifications.
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setPublicVersion(base().setContentTitle("Reminder").build())
            .addAction(Notification.Action.Builder(null, "Taken", intent(c, TAKEN, slot, day)).build())
            .build())
    }

    /** Removes reminders that no longer apply. */
    fun tidy(c: Context) {
        val b = Store.book(c)
        for ((i, s) in SLOTS.withIndex()) if (b.pending(LocalDate.now(), s).isEmpty()) nm(c).cancel(i + 1)
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val slot = i.getStringExtra("slot") ?: return
        if (i.action == Reminders.TAKEN) {
            val day = LocalDate.parse(i.getStringExtra("day") ?: return)
            val b = Store.book(c)
            b.pending(day, slot).forEach { b.tick(day, it, true, LocalDateTime.now()) }
            Store.save(c)
            Reminders.nm(c).cancel(SLOTS.indexOf(slot) + 1)
            MainActivity.visible?.draw()
        } else {
            Reminders.show(c, slot)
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
        for ((s, t) in Store.book(c).times) {
            val at = now.toLocalDate().atTime(t)
            if (at <= now && at > now.minusHours(3)) Reminders.show(c, s)
        }
    }
}
