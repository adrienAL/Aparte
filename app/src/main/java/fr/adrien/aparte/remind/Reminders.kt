package fr.adrien.aparte.remind

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import fr.adrien.aparte.AparteApp
import fr.adrien.aparte.MainActivity
import fr.adrien.aparte.R
import fr.adrien.aparte.logic.AppData
import fr.adrien.aparte.logic.Message
import fr.adrien.aparte.logic.Ops
import fr.adrien.aparte.logic.When
import java.time.LocalDateTime
import kotlin.concurrent.thread

/** Une seule alarme système : la prochaine échéance. */
object Reminders {
    const val CHANNEL = "rappels"
    const val FIRE = "fr.adrien.aparte.FIRE"
    const val DONE = "fr.adrien.aparte.DONE"
    const val SNOOZE = "fr.adrien.aparte.SNOOZE"

    fun createChannel(c: Context) = c.getSystemService(NotificationManager::class.java).createNotificationChannel(
        NotificationChannel(CHANNEL, "Rappels et messages planifiés", NotificationManager.IMPORTANCE_HIGH)
    )

    private fun alarmIntent(c: Context) = PendingIntent.getBroadcast(
        c, 1, Intent(c, AlarmReceiver::class.java).setAction(FIRE), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    fun schedule(c: Context, d: AppData) {
        val am = c.getSystemService(AlarmManager::class.java)
        val at = Ops.nextDue(d)
        if (at == null) { am.cancel(alarmIntent(c)); return }
        if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, alarmIntent(c))
        else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, alarmIntent(c))
    }

    fun canNotify(c: Context) = enabled(c) &&
        (Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(c, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)

    private fun enabled(c: Context) = c.getSystemService(NotificationManager::class.java).areNotificationsEnabled()

    /** Traite les échéances passées : le message revient en fin de conversation, puis notification. */
    fun fire(app: AparteApp) {
        var fired = emptyList<Message>()
        app.store.update { d -> val (n, f) = Ops.fireDue(d, System.currentTimeMillis()); fired = f; n }
        val d = app.store.data.value
        fired.filter { it.notify }.forEach { show(app, d, it) }
        fired.filter { it.email }.forEach { app.mailer.enqueue(it) }
        schedule(app, d)
    }

    private fun show(c: Context, d: AppData, m: Message) {
        if (!canNotify(c)) return
        val open = PendingIntent.getActivity(
            c, m.id.toInt(), Intent(c, MainActivity::class.java).putExtra("conv", m.conv).putExtra("msg", m.id),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        fun action(a: String) = PendingIntent.getBroadcast(
            c, m.id.toInt(), Intent(c, AlarmReceiver::class.java).setAction(a).putExtra("msg", m.id),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val n = NotificationCompat.Builder(c, CHANNEL)
            .setSmallIcon(R.drawable.ic_notif).setColor(0xFF1F4557.toInt())
            .setContentTitle(d.conv(m.conv)?.title ?: "Aparté").setContentText(Ops.preview(m))
            .setStyle(NotificationCompat.BigTextStyle().bigText(m.text.ifEmpty { Ops.preview(m) }))
            .setCategory(NotificationCompat.CATEGORY_REMINDER).setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true).setContentIntent(open)
            .apply { if (m.todo && !m.done) addAction(0, "Fait", action(DONE)) }
            .addAction(0, "Dans 1 h", action(SNOOZE))
            .build()
        c.getSystemService(NotificationManager::class.java).notify(m.id.toInt(), n)
    }
}

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val app = c.applicationContext as AparteApp
        val id = i.getLongExtra("msg", -1)
        when (i.action) {
            Reminders.FIRE -> Reminders.fire(app)
            Reminders.DONE -> app.store.update { d -> if (d.message(id)?.let { it.todo && !it.done } == true) Ops.toggleDone(d, id) else d }
            Reminders.SNOOZE -> app.store.update { d -> Ops.remind(d, setOf(id), When.millis(When.roundUp(LocalDateTime.now().plusHours(1)))) }
        }
        if (i.action != Reminders.FIRE) c.getSystemService(NotificationManager::class.java).cancel(id.toInt())
        val r = goAsync()
        thread { try { app.store.flush() } finally { r.finish() } }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val app = c.applicationContext as AparteApp
        Reminders.fire(app)
        val r = goAsync()
        thread { try { app.store.flush() } finally { r.finish() } }
    }
}
