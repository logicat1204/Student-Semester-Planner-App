package com.alvadev.semestralstudentplanner

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews

class StudySpaceWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        render(context, appWidgetManager, appWidgetIds)
    }

    override fun onAppWidgetOptionsChanged(context: Context, appWidgetManager: AppWidgetManager, appWidgetId: Int, newOptions: android.os.Bundle) {
        render(context, appWidgetManager, intArrayOf(appWidgetId))
    }

    companion object {
        fun updateAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, StudySpaceWidgetProvider::class.java))
            if (ids.isNotEmpty()) render(context, manager, ids)
        }

        private fun render(context: Context, manager: AppWidgetManager, ids: IntArray) {
            if (ids.isEmpty()) return
            val semester = PlannerRepository(context).currentSemester
            val summary = semester?.studySpaceSummary() ?: StudySpaceSummary(0, 0, 0, 0)
            val accent = when (context.getSharedPreferences("planner_appearance", Context.MODE_PRIVATE).getInt("accent", 0)) {
                1 -> 0xFFB9D2BF.toInt()
                2 -> 0xFFD8C6E7.toInt()
                else -> 0xFFB9CCE6.toInt()
            }
            val openApp = PendingIntent.getActivity(
                context, 0,
                Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            ids.forEach { id ->
                val views = RemoteViews(context.packageName, R.layout.widget_study_space)
                views.setTextViewText(R.id.widgetSemester, semester?.let { "Semestre ${it.code}" } ?: "Sin semestre")
                views.setTextViewText(R.id.widgetCareer, semester?.career?.ifBlank { "Todo en orden, a tu ritmo." } ?: "Toca para crear tu primer semestre")
                views.setTextViewText(R.id.widgetPendingTasks, summary.pendingTasks.toString())
                views.setTextViewText(R.id.widgetUpcomingExams, summary.upcomingExams.toString())
                views.setProgressBar(R.id.widgetProgress, 100, summary.progressPercent, false)
                views.setTextViewText(R.id.widgetProgressText, "${summary.completedTasks} de ${summary.totalTasks} tareas completadas")
                views.setTextColor(R.id.widgetEyebrow, accent)
                views.setInt(R.id.widgetAccentBar, "setBackgroundColor", accent)
                views.setOnClickPendingIntent(R.id.widgetRoot, openApp)
                manager.updateAppWidget(id, views)
            }
        }
    }
}
