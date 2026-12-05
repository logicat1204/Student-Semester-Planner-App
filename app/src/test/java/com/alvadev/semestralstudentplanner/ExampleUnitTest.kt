package com.alvadev.semestralstudentplanner

import org.junit.Test

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue

class PlannerModelsTest {
    @Test
    fun semesterCode_usesPeriodAndShortYear() {
        assertEquals("01/26", Semester(term = 1, year = 2026).code)
        assertEquals("02/27", Semester(term = 2, year = 2027).code)
    }

    @Test
    fun semesters_keepTheirSubjectsIsolated() {
        val first = Semester(term = 1, year = 2026)
        val second = Semester(term = 2, year = 2026)
        first.subjects += Subject(name = "Cálculo", title = "MAT-101")

        assertEquals(1, first.subjects.size)
        assertTrue(second.subjects.isEmpty())
    }

    @Test
    fun semesters_sortNewestYearAndTermFirst() {
        val semesters = listOf(
            Semester(term = 2, year = 2026),
            Semester(term = 1, year = 2027),
            Semester(term = 1, year = 2026),
            Semester(term = 2, year = 2027)
        )

        val orderedCodes = semesters.sortedByDescending { it.chronologicalIndex }.map { it.code }

        assertEquals(listOf("02/27", "01/27", "02/26", "01/26"), orderedCodes)
    }

    @Test
    fun completedTasks_areSortedAfterPendingTasks() {
        val completed = PlannerTask(name = "Entregada", dueAt = 1L, completed = true)
        val pendingLater = PlannerTask(name = "Pendiente 2", dueAt = 3L)
        val pendingSooner = PlannerTask(name = "Pendiente 1", dueAt = 2L)

        val ordered = listOf(completed, pendingLater, pendingSooner)
            .sortedWith(compareBy<PlannerTask> { it.completed }.thenBy { it.dueAt })

        assertEquals(listOf("Pendiente 1", "Pendiente 2", "Entregada"), ordered.map { it.name })
    }

    @Test
    fun examGrade_isOptionalAndCanBeRecorded() {
        val exam = Exam(name = "Final", dateTime = 1L)
        assertTrue(exam.grade.isBlank())

        exam.grade = "87/100"

        assertEquals("87/100", exam.grade)
    }

    @Test
    fun studySpaceSummary_countsOnlyActiveSubjectsAndUpcomingExams() {
        val semester = Semester(term = 2, year = 2026)
        val active = Subject(name = "Cálculo", title = "MAT-101")
        active.tasks += PlannerTask(name = "Entregada", dueAt = 2L, completed = true)
        active.tasks += PlannerTask(name = "Pendiente", dueAt = 3L)
        active.exams += Exam(name = "Futuro", dateTime = 200L)
        active.exams += Exam(name = "Pasado", dateTime = 50L)
        val archived = Subject(name = "Historia", title = "HIS-101", archived = true)
        archived.tasks += PlannerTask(name = "Archivada", dueAt = 4L)
        archived.exams += Exam(name = "Archivado", dateTime = 300L)
        semester.subjects += active
        semester.subjects += archived

        val summary = semester.studySpaceSummary(now = 100L)

        assertEquals(1, summary.pendingTasks)
        assertEquals(1, summary.upcomingExams)
        assertEquals(1, summary.completedTasks)
        assertEquals(2, summary.totalTasks)
        assertEquals(50, summary.progressPercent)
    }

    @Test
    fun emptySemester_hasZeroProgress() {
        assertEquals(0, Semester(term = 1, year = 2026).studySpaceSummary().progressPercent)
    }
}
