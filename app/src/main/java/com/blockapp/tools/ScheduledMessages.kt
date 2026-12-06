package com.blockapp.tools

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.blockapp.R
import com.blockapp.data.Prefs
import org.json.JSONArray
import org.json.JSONObject

/** Mensaje de WhatsApp programado: a la hora, una notificación abre el chat con el texto escrito. */
data class ScheduledMsg(
    val id: Long,
    val at: Long,
    val phone: String,
    val name: String,
    val text: String,
    val business: Boolean,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("at", at).put("phone", phone).put("name", name)
        .put("text", text).put("business", business)

    val recipient: String get() = name.ifBlank { if (phone.isBlank()) "elegir contacto al enviar" else "+$phone" }

    companion object {
        fun from(o: JSONObject) = ScheduledMsg(
            id = o.optLong("id"),
            at = o.optLong("at"),
            phone = o.optString("phone"),
            name = o.optString("name"),
            text = o.optString("text"),
            business = o.optBoolean("business"),
        )
    }
}

object ScheduledMessages {
    private const val CHANNEL = "mensajes_programados"
    const val EXTRA_ID = "scheduled_id"

    fun list(): List<ScheduledMsg> = try {
        val a = JSONArray(Prefs.scheduledMessages)
        (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let(ScheduledMsg::from) }.sortedBy { it.at }
    } catch (_: Exception) {
        emptyList()
    }

    private fun save(list: List<ScheduledMsg>) {
        Prefs.scheduledMessages = JSONArray(list.map { it.toJson() }).toString()
    }

    fun add(context: Context, msg: ScheduledMsg) {
        save(list().filter { it.id != msg.id } + msg)
        schedule(context, msg)
    }

    fun remove(context: Context, id: Long) {
        save(list().filter { it.id != id })
        alarmManager(context).cancel(pending(context, id))
    }

    /** Tras reiniciar el móvil hay que volver a programar las alarmas. */
    fun rescheduleAll(context: Context) {
        val now = System.currentTimeMillis()
        list().forEach { m ->
            if (m.at > now) schedule(context, m) else fire(context, m.id)
        }
    }

    /** Solo dígitos: el número con código de país, sin «+». */
    fun normalizePhone(raw: String): String = raw.filter { it.isDigit() }

    private fun alarmManager(context: Context) = context.getSystemService(AlarmManager::class.java)

    private fun pending(context: Context, id: Long): PendingIntent = PendingIntent.getBroadcast(
        context,
        id.toInt(),
        Intent(context, ScheduledMessageReceiver::class.java).putExtra(EXTRA_ID, id),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    private fun schedule(context: Context, msg: ScheduledMsg) {
        val am = alarmManager(context)
        val pi = pending(context, msg.id)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !am.canScheduleExactAlarms()) {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, msg.at, pi)
            } else {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, msg.at, pi)
            }
        } catch (_: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, msg.at, pi)
        }
    }

    /** Intent que abre WhatsApp con el mensaje ya escrito. */
    fun whatsappIntent(context: Context, msg: ScheduledMsg): Intent {
        val pkg = if (msg.business) "com.whatsapp.w4b" else "com.whatsapp"
        val installed = context.packageManager.getLaunchIntentForPackage(pkg) != null
        val intent = if (msg.phone.isNotBlank()) {
            Intent(
                Intent.ACTION_VIEW,
                Uri.parse("https://api.whatsapp.com/send?phone=${msg.phone}&text=${Uri.encode(msg.text)}")
            )
        } else {
            Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, msg.text)
        }
        if (installed) intent.setPackage(pkg)
        return intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    /** Llega la hora: notificación que abre el chat. */
    fun fire(context: Context, id: Long) {
        val msg = list().firstOrNull { it.id == id } ?: return
        save(list().filter { it.id != id })
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) return
        val nm = context.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "Mensajes programados", NotificationManager.IMPORTANCE_HIGH)
            )
        }
        val open = PendingIntent.getActivity(
            context, id.toInt(), whatsappIntent(context, msg),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_logo)
            .setContentTitle("Enviar mensaje a ${msg.recipient}")
            .setContentText(msg.text)
            .setStyle(NotificationCompat.BigTextStyle().bigText("${msg.text}\n\nToca para abrir WhatsApp y pulsa Enviar."))
            .setContentIntent(open)
            .addAction(0, "Abrir WhatsApp", open)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(id.toInt(), n)
        } catch (_: SecurityException) {
        }
    }
}

class ScheduledMessageReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getLongExtra(ScheduledMessages.EXTRA_ID, -1L)
        if (id >= 0) ScheduledMessages.fire(context, id)
    }
}
