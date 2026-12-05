package com.alvadev.semestralstudentplanner

data class StudySpaceSummary(
    val pendingTasks: Int,
    val upcomingExams: Int,
    val completedTasks: Int,
    val totalTasks: Int
) {
    val progressPercent: Int
        get() = if (totalTasks == 0) 0 else completedTasks * 100 / totalTasks
}

fun Semester.studySpaceSummary(now: Long = System.currentTimeMillis()): StudySpaceSummary {
    val activeSubjects = subjects.filterNot { it.archived }
    val tasks = activeSubjects.flatMap { it.tasks }
    val completed = tasks.count { it.completed }
    return StudySpaceSummary(
        pendingTasks = tasks.size - completed,
        upcomingExams = activeSubjects.sumOf { subject -> subject.exams.count { it.dateTime >= now } },
        completedTasks = completed,
        totalTasks = tasks.size
    )
}
