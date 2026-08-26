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
}
