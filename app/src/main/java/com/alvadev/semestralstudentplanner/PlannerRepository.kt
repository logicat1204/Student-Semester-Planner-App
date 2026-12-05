package com.alvadev.semestralstudentplanner

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar

class PlannerRepository(context: Context) {
    private val appContext = context.applicationContext
    private val preferences = context.getSharedPreferences("planner_data", Context.MODE_PRIVATE)
    val semesters: MutableList<Semester> = mutableListOf()
    private var selectedSemesterId: String? = null
    private val noSubjects = mutableListOf<Subject>()

    val currentSemester: Semester?
        get() = semesters.firstOrNull { it.id == selectedSemesterId }

    val subjects: MutableList<Subject>
        get() = currentSemester?.subjects ?: noSubjects

    init {
        load()
    }

    fun save() {
        val array = JSONArray()
        semesters.forEach { array.put(it.toJson()) }
        preferences.edit()
            .putString("semesters", array.toString())
            .putString("selected_semester", selectedSemesterId)
            .apply()
        runCatching { StudySpaceWidgetProvider.updateAll(appContext) }
    }

    fun selectSemester(id: String): Boolean {
        if (semesters.none { it.id == id }) return false
        selectedSemesterId = id
        save()
        return true
    }

    fun addSemester(semester: Semester) {
        semesters += semester
        selectedSemesterId = semester.id
        save()
    }

    fun deleteSemester(id: String) {
        semesters.removeAll { it.id == id }
        if (selectedSemesterId == id) selectedSemesterId = semesters.lastOrNull()?.id
        save()
    }

    fun subject(id: String?): Subject? = subjects.firstOrNull { it.id == id }

    fun allSubjects(): List<Subject> = semesters.flatMap { it.subjects }

    private fun load() {
        semesters.clear()
        val semestersRaw = preferences.getString("semesters", null)
        if (semestersRaw != null) {
            runCatching {
                val array = JSONArray(semestersRaw)
                repeat(array.length()) { semesters += array.getJSONObject(it).toSemester() }
            }
        } else {
            migrateLegacySubjects()
        }

        selectedSemesterId = preferences.getString("selected_semester", null)
        if (semesters.none { it.id == selectedSemesterId }) selectedSemesterId = semesters.lastOrNull()?.id
        if (semestersRaw == null && semesters.isNotEmpty()) save()
    }

    private fun migrateLegacySubjects() {
        val oldRaw = preferences.getString("subjects", "[]") ?: "[]"
        runCatching {
            val oldSubjects = JSONArray(oldRaw).mapObjects { it.toSubject() }
            if (oldSubjects.isNotEmpty()) {
                val now = Calendar.getInstance()
                semesters += Semester(
                    term = if (now.get(Calendar.MONTH) < Calendar.JULY) 1 else 2,
                    year = now.get(Calendar.YEAR),
                    subjects = oldSubjects
                )
            }
        }
    }

    private fun Semester.toJson() = JSONObject().apply {
        put("id", id); put("term", term); put("year", year); put("career", career)
        put("subjects", JSONArray().apply { subjects.forEach { put(it.toJson()) } })
    }

    private fun JSONObject.toSemester() = Semester(
        id = optString("id"), term = optInt("term", 1), year = optInt("year", Calendar.getInstance().get(Calendar.YEAR)),
        career = optString("career"), subjects = optJSONArray("subjects").mapObjects { it.toSubject() }
    )

    private fun Subject.toJson() = JSONObject().apply {
        put("id", id); put("name", name); put("title", title); put("backgroundImage", backgroundImageUri); put("archived", archived)
        put("schedules", JSONArray().apply { schedules.forEach { put(it.toJson()) } })
        put("topics", JSONArray().apply { topics.forEach { put(it.toJson()) } })
        put("bibliography", JSONArray().apply { bibliography.forEach { put(it.toJson()) } })
        put("tasks", JSONArray().apply { tasks.forEach { put(it.toJson()) } })
        put("exams", JSONArray().apply { exams.forEach { put(it.toJson()) } })
        put("photos", JSONArray().apply { photos.forEach { put(it.toJson()) } })
    }

    private fun ClassSchedule.toJson() = JSONObject().apply {
        put("id", id); put("day", day); put("start", startTime); put("end", endTime); put("room", room)
    }

    private fun Topic.toJson() = JSONObject().apply {
        put("id", id); put("name", name); put("difficulty", difficulty); put("mastery", mastery)
    }

    private fun BibliographyEntry.toJson() = JSONObject().apply {
        put("id", id); put("type", type); put("title", title); put("author", author)
        put("publicationDate", publicationDate); put("link", link)
    }

    private fun PlannerTask.toJson() = JSONObject().apply {
        put("id", id); put("name", name); put("description", description); put("image", imageUri)
        put("created", createdAt); put("due", dueAt); put("completed", completed)
    }

    private fun Exam.toJson() = JSONObject().apply {
        put("id", id); put("name", name); put("description", description); put("topic", topicId); put("date", dateTime); put("grade", grade)
    }

    private fun GalleryPhoto.toJson() = JSONObject().apply {
        put("id", id); put("uri", uri); put("name", name); put("topic", topicId); put("created", createdAt)
    }

    private fun JSONObject.toSubject() = Subject(
        id = optString("id"), name = optString("name"), title = optString("title"),
        backgroundImageUri = optString("backgroundImage"), archived = optBoolean("archived"),
        schedules = optJSONArray("schedules").mapObjects { it.toSchedule() },
        topics = optJSONArray("topics").mapObjects { it.toTopic() },
        bibliography = optJSONArray("bibliography").mapObjects { it.toBibliography() },
        tasks = optJSONArray("tasks").mapObjects { it.toTask() },
        exams = optJSONArray("exams").mapObjects { it.toExam() },
        photos = optJSONArray("photos").mapObjects { it.toPhoto() }
    )

    private fun JSONObject.toSchedule() = ClassSchedule(
        optString("id"), optString("day"), optString("start"), optString("end"), optString("room")
    )

    private fun JSONObject.toTopic() = Topic(
        optString("id"), optString("name"), optString("difficulty"), optString("mastery")
    )

    private fun JSONObject.toBibliography() = BibliographyEntry(
        optString("id"), optString("type", "Libro"), optString("title"), optString("author"),
        optLong("publicationDate"), optString("link")
    )

    private fun JSONObject.toTask() = PlannerTask(
        optString("id"), optString("name"), optString("description"), optString("image"),
        optLong("created"), optLong("due"), optBoolean("completed")
    )

    private fun JSONObject.toExam() = Exam(
        optString("id"), optString("name"), optString("description"), optString("topic"), optLong("date"), optString("grade")
    )

    private fun JSONObject.toPhoto() = GalleryPhoto(
        optString("id"), optString("uri"), optString("name"), optString("topic"), optLong("created")
    )

    private fun <T> JSONArray?.mapObjects(transform: (JSONObject) -> T): MutableList<T> {
        val result = mutableListOf<T>()
        if (this != null) repeat(length()) { result += transform(getJSONObject(it)) }
        return result
    }
}
