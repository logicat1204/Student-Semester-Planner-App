package com.alvadev.semestralstudentplanner

import java.util.UUID

data class Semester(
    val id: String = UUID.randomUUID().toString(),
    var term: Int,
    var year: Int,
    var career: String = "",
    val subjects: MutableList<Subject> = mutableListOf()
) {
    val code: String
        get() = String.format("%02d/%02d", term, year % 100)

    val chronologicalIndex: Int
        get() = year * 2 + term
}

data class ClassSchedule(
    val id: String = UUID.randomUUID().toString(),
    var day: String,
    var startTime: String,
    var endTime: String,
    var room: String = ""
)

data class Topic(
    val id: String = UUID.randomUUID().toString(),
    var name: String,
    var difficulty: String,
    var mastery: String
)

data class BibliographyEntry(
    val id: String = UUID.randomUUID().toString(),
    var type: String,
    var title: String,
    var author: String = "",
    var publicationDate: Long = 0L,
    var link: String = ""
)

data class PlannerTask(
    val id: String = UUID.randomUUID().toString(),
    var name: String,
    var description: String = "",
    var imageUri: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    var dueAt: Long,
    var completed: Boolean = false
)

data class Exam(
    val id: String = UUID.randomUUID().toString(),
    var name: String,
    var description: String = "",
    var topicId: String = "",
    var dateTime: Long,
    var grade: String = ""
)

data class GalleryPhoto(
    val id: String = UUID.randomUUID().toString(),
    var uri: String,
    var name: String,
    var topicId: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

data class Subject(
    val id: String = UUID.randomUUID().toString(),
    var name: String,
    var title: String,
    var backgroundImageUri: String = "",
    var archived: Boolean = false,
    val schedules: MutableList<ClassSchedule> = mutableListOf(),
    val topics: MutableList<Topic> = mutableListOf(),
    val bibliography: MutableList<BibliographyEntry> = mutableListOf(),
    val tasks: MutableList<PlannerTask> = mutableListOf(),
    val exams: MutableList<Exam> = mutableListOf(),
    val photos: MutableList<GalleryPhoto> = mutableListOf()
)
