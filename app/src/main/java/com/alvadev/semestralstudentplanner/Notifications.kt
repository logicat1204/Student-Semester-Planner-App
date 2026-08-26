package com.alvadev.semestralstudentplanner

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
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import java.util.Calendar

object NotificationScheduler {
    const val CHANNEL_TASKS = "pending_tasks"
    const val CHANNEL_EXAMS = "upcoming_exams"
    const val ACTION_DAILY = "com.alvadev.semestralstudentplanner.DAILY_TASKS"
    const val ACTION_EXAM = "com.alvadev.semestralstudentplanner.EXAM_REMINDER"

    fun createChannels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_TASKS, "Tareas pendientes", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Resumen diario de tareas pendientes"
            }
        )
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_EXAMS, "Exámenes próximos", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Avisos siete días y un día antes de cada examen"
            }
        )
    }

    fun rescheduleAll(context: Context) {
        scheduleDaily(context)
        PlannerRepository(context).allSubjects().filterNot { it.archived }.flatMap { it.exams }.forEach { scheduleExam(context, it) }
    }

    fun scheduleDaily(context: Context) {
        val prefs = context.getSharedPreferences("planner_settings", Context.MODE_PRIVATE)
        scheduleRepeating(context, 9001, prefs.getInt("morning_hour", 8), prefs.getInt("morning_minute", 0))
        scheduleRepeating(context, 9002, prefs.getInt("night_hour", 20), prefs.getInt("night_minute", 0))
    }

    private fun scheduleRepeating(context: Context, requestCode: Int, hour: Int, minute: Int) {
        val alarm = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pending = PendingIntent.getBroadcast(
            context, requestCode, Intent(context, PlannerAlarmReceiver::class.java).setAction(ACTION_DAILY),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        alarm.cancel(pending)
        val next = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, hour); set(Calendar.MINUTE, minute); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            if (timeInMillis <= System.currentTimeMillis()) add(Calendar.DAY_OF_YEAR, 1)
        }
        alarm.setInexactRepeating(AlarmManager.RTC_WAKEUP, next.timeInMillis, AlarmManager.INTERVAL_DAY, pending)
    }

    fun scheduleExam(context: Context, exam: Exam) {
        scheduleExamOffset(context, exam, 7)
        scheduleExamOffset(context, exam, 1)
    }

    fun cancelExam(context: Context, exam: Exam) {
        val alarm = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        listOf(7, 1).forEach { days ->
            alarm.cancel(examPendingIntent(context, exam, days))
        }
    }

    private fun scheduleExamOffset(context: Context, exam: Exam, days: Int) {
        val trigger = exam.dateTime - days * AlarmManager.INTERVAL_DAY
        val alarm = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pending = examPendingIntent(context, exam, days)
        alarm.cancel(pending)
        if (trigger > System.currentTimeMillis()) {
            alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger, pending)
        }
    }

    private fun examPendingIntent(context: Context, exam: Exam, days: Int): PendingIntent {
        val code = 31 * exam.id.hashCode() + days
        val intent = Intent(context, PlannerAlarmReceiver::class.java).setAction(ACTION_EXAM).apply {
            putExtra("exam_name", exam.name)
            putExtra("days", days)
        }
        return PendingIntent.getBroadcast(
            context, code, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}

class PlannerAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        NotificationScheduler.createChannels(context)
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return

        when (intent.action) {
            NotificationScheduler.ACTION_DAILY -> notifyTasks(context)
            NotificationScheduler.ACTION_EXAM -> notifyExam(context, intent)
        }
    }

    private fun notifyTasks(context: Context) {
        val count = PlannerRepository(context).allSubjects()
            .filterNot { it.archived }
            .sumOf { subject -> subject.tasks.count { !it.completed } }
        val text = if (count == 1) "Tienes 1 tarea pendiente" else "Tienes $count tareas pendientes"
        show(context, NotificationScheduler.CHANNEL_TASKS, 7001, "Resumen de tareas", text)
    }

    private fun notifyExam(context: Context, intent: Intent) {
        val name = intent.getStringExtra("exam_name") ?: "Examen"
        val days = intent.getIntExtra("days", 1)
        val text = if (days == 1) "$name es mañana" else "$name es dentro de $days días"
        show(context, NotificationScheduler.CHANNEL_EXAMS, intent.hashCode(), "Examen próximo", text)
    }

    private fun show(context: Context, channel: String, id: Int, title: String, text: String) {
        val openApp = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title).setContentText(text).setAutoCancel(true).setContentIntent(openApp)
            .build()
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) {
            runCatching { NotificationManagerCompat.from(context).notify(id, notification) }
        }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            NotificationScheduler.rescheduleAll(context)
        }
    }
}
