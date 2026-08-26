package com.alvadev.semestralstudentplanner

import android.Manifest
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.view.DragEvent
import android.view.GestureDetector
import android.view.Gravity
import android.view.Menu
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CalendarView
import android.widget.CheckBox
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.abs

class MainActivity : AppCompatActivity() {
    private enum class Screen { SEMESTERS, HOME, ALL_TASKS, ALL_EXAMS, ARCHIVED, SUBJECT, TOPICS, BIBLIOGRAPHY, TASKS, EXAMS, PHOTOS }

    private lateinit var repository: PlannerRepository
    private lateinit var toolbar: MaterialToolbar
    private lateinit var content: FrameLayout
    private lateinit var fab: ExtendedFloatingActionButton
    private lateinit var bottomAction: MaterialButton
    private lateinit var gestureDetector: GestureDetector
    private var screen = Screen.HOME
    private var currentSubjectId: String? = null
    private var examsCalendarMode = true
    private var pendingPhotoUri: Uri? = null
    private var pendingLocalSaveUri: Uri? = null
    private var taskImageUri = ""
    private var activeImageButton: Button? = null
    private var subjectImageUri = ""
    private var activeSubjectImageButton: Button? = null
    private var activeSubjectRemoveButton: Button? = null

    private val dateFormat = SimpleDateFormat("dd/MM/yyyy", Locale.getDefault())
    private val dateTimeFormat = SimpleDateFormat("dd/MM/yyyy · HH:mm", Locale.getDefault())

    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }
    private val taskImagePicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching { contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            taskImageUri = uri.toString()
            activeImageButton?.text = "Imagen seleccionada"
        }
    }
    private val subjectImagePicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching { contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            subjectImageUri = uri.toString()
            activeSubjectImageButton?.text = "Imagen de fondo seleccionada"
            activeSubjectRemoveButton?.isEnabled = true
        }
    }
    private val takePhoto = registerForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        if (success) pendingPhotoUri?.let { showPhotoMetadataDialog(it) }
        else pendingPhotoUri = null
    }
    private val legacyPhotoSaver = registerForActivityResult(ActivityResultContracts.CreateDocument("image/jpeg")) { destination ->
        val source = pendingLocalSaveUri
        if (destination != null && source != null) {
            if (copyPhoto(source, destination)) toast("Foto guardada en el dispositivo")
            else toast("No se pudo guardar la foto")
        }
        pendingLocalSaveUri = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_main)
        repository = PlannerRepository(this)
        toolbar = findViewById(R.id.toolbar)
        content = findViewById(R.id.content)
        fab = findViewById(R.id.fab)
        bottomAction = findViewById(R.id.bottomAction)
        gestureDetector = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(event: MotionEvent): Boolean = true

            override fun onFling(e1: MotionEvent?, e2: MotionEvent, velocityX: Float, velocityY: Float): Boolean {
                if (e1 == null) return false
                val horizontal = e1.x - e2.x
                val vertical = e1.y - e2.y
                if (abs(horizontal) < dp(110) || abs(horizontal) < abs(vertical) * 1.4f) return false
                return when (screen) {
                    Screen.HOME -> { if (horizontal > 0) showAllTasks() else showAllExams(); true }
                    Screen.ALL_TASKS -> if (horizontal < 0) { showHome(); true } else false
                    Screen.ALL_EXAMS -> if (horizontal > 0) { showHome(); true } else false
                    else -> false
                }
            }
        })

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        toolbar.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                100 -> { showSettings(); true }
                101 -> { currentSubject()?.let { showSubjectDialog(it) }; true }
                102 -> { showSemesterSelector(); true }
                else -> false
            }
        }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when (screen) {
                    Screen.HOME -> finish()
                    Screen.SEMESTERS -> if (repository.currentSemester != null) showHome() else finish()
                    Screen.ALL_TASKS, Screen.ALL_EXAMS -> showHome()
                    Screen.ARCHIVED -> showHome()
                    Screen.SUBJECT -> showHome()
                    Screen.BIBLIOGRAPHY -> showTopics()
                    else -> showSubject(currentSubjectId)
                }
            }
        })

        NotificationScheduler.createChannels(this)
        NotificationScheduler.rescheduleAll(this)
        requestNotificationPermissionIfNeeded()
        if (repository.currentSemester == null) showSemesterSelector() else showHome()
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (screen == Screen.HOME || screen == Screen.ALL_TASKS || screen == Screen.ALL_EXAMS) {
            val handled = gestureDetector.onTouchEvent(event)
            if (handled && event.actionMasked == MotionEvent.ACTION_UP) return true
        }
        return super.dispatchTouchEvent(event)
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(
                this, Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    private fun configureToolbar(title: String, back: Boolean, allowEdit: Boolean = false) {
        toolbar.title = title
        if (back) toolbar.setNavigationIcon(R.drawable.ic_back) else toolbar.navigationIcon = null
        toolbar.setNavigationOnClickListener { onBackPressedDispatcher.onBackPressed() }
        toolbar.menu.clear()
        if (allowEdit) toolbar.menu.add(Menu.NONE, 101, Menu.NONE, "Editar").setShowAsAction(2)
        toolbar.menu.add(Menu.NONE, 100, Menu.NONE, "Ajustes").setShowAsAction(2)
    }

    private fun showSemesterSelector() {
        screen = Screen.SEMESTERS
        currentSubjectId = null
        configureToolbar("Semestres", repository.currentSemester != null)
        fab.visibility = View.VISIBLE; fab.text = "Semestre"; fab.setIconResource(R.drawable.ic_add)
        fab.setOnClickListener { showSemesterDialog(null) }
        bottomAction.visibility = View.GONE

        val root = verticalContainer()
        root.addView(header("Tus semestres", "Cada semestre conserva sus propias materias. Pulsa uno para abrirlo."))
        if (repository.semesters.isEmpty()) {
            root.addView(emptyState("Aún no hay semestres", "Crea el primero para comenzar a organizar tus materias."))
        } else {
            val grid = GridLayout(this).apply { columnCount = 2; alignmentMode = GridLayout.ALIGN_BOUNDS }
            val semesterColors = intArrayOf(R.color.subject_blue_1, R.color.subject_blue_2, R.color.subject_blue_3, R.color.subject_blue_4)
            repository.semesters.sortedWith(compareByDescending<Semester> { it.year }.thenByDescending { it.term }).forEachIndexed { index, semester ->
                val selected = repository.currentSemester?.id == semester.id
                val card = cardView().apply {
                    setCardBackgroundColor(ContextCompat.getColor(this@MainActivity, semesterColors[index % semesterColors.size]))
                    strokeWidth = if (selected) dp(2) else 0
                    if (selected) strokeColor = ContextCompat.getColor(this@MainActivity, R.color.planner_accent)
                    setOnClickListener { repository.selectSemester(semester.id); showHome() }
                    setOnLongClickListener { showSemesterDialog(semester); true }
                    addView(LinearLayout(this@MainActivity).apply {
                        orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(18), dp(18), dp(14))
                        addView(label(semester.code, 25f, true).apply { setTextColor(Color.WHITE) })
                        addView(label(semester.career.ifBlank { "Carrera no especificada" }, 13f).apply { setTextColor(Color.WHITE); alpha = .82f; maxLines = 2 })
                        addView(label("${semester.subjects.count { !it.archived }} materias${if (selected) " · ACTUAL" else ""}", 12f, selected).apply {
                            setTextColor(Color.WHITE); setPadding(0, dp(14), 0, dp(6)); alpha = .82f
                        })
                        addView(label("Editar", 12f, true).apply {
                            setTextColor(Color.WHITE); setPadding(0, dp(6), 0, 0); setOnClickListener { showSemesterDialog(semester) }
                        })
                    })
                }
                grid.addView(card, GridLayout.LayoutParams().apply {
                    width = 0; height = ViewGroup.LayoutParams.WRAP_CONTENT
                    columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f); setMargins(dp(6), dp(6), dp(6), dp(6))
                })
            }
            root.addView(grid)
        }
        setScrollable(root)
    }

    private fun showSemesterDialog(existing: Semester?) {
        val now = Calendar.getInstance()
        val year = existing?.year ?: now.get(Calendar.YEAR)
        val automaticTerm = if (now.get(Calendar.MONTH) < Calendar.JULY) 1 else 2
        val layout = dialogLayout()
        val term = spinner(listOf("Semestre 1", "Semestre 2"), "Semestre ${existing?.term ?: automaticTerm}")
        val career = input("Carrera (opcional)", existing?.career ?: "")
        layout.addView(label("Año $year", 18f, true).apply { setPadding(0, dp(4), 0, dp(10)) })
        layout.addView(label("El periodo se eligió automáticamente; puedes cambiarlo.", 13f).apply { alpha = .72f })
        layout.addView(term); layout.addView(career)

        val builder = MaterialAlertDialogBuilder(this)
            .setTitle(if (existing == null) "Nuevo semestre" else "Editar semestre")
            .setView(layout).setNegativeButton("Cancelar", null)
        if (existing != null) builder.setNeutralButton("Eliminar") { _, _ -> confirmDelete("semestre") {
            existing.subjects.flatMap { it.exams }.forEach { NotificationScheduler.cancelExam(this, it) }
            repository.deleteSemester(existing.id)
            showSemesterSelector()
        } }
        builder.setPositiveButton("Guardar") { _, _ ->
            val selectedTerm = term.selectedItemPosition + 1
            if (existing == null) {
                repository.addSemester(Semester(term = selectedTerm, year = year, career = career.editText?.text?.toString()?.trim().orEmpty()))
                showHome()
            } else {
                existing.term = selectedTerm; existing.career = career.editText?.text?.toString()?.trim().orEmpty()
                repository.save(); showSemesterSelector()
            }
        }.show()
    }

    private fun showHome() {
        val semester = repository.currentSemester ?: return showSemesterSelector()
        screen = Screen.HOME
        currentSubjectId = null
        configureToolbar("Planificador", false)
        toolbar.menu.add(Menu.NONE, 102, 0, "Cambiar semestre").setShowAsAction(2)
        fab.visibility = View.VISIBLE; fab.text = "Materia"; fab.setIconResource(R.drawable.ic_add)
        fab.setOnClickListener { showSubjectDialog(null) }
        bottomAction.visibility = View.VISIBLE; bottomAction.text = "Materias finalizadas"
        bottomAction.setOnClickListener { showArchived() }

        val active = repository.subjects.filterNot { it.archived }
        val root = verticalContainer()
        root.addView(horizontalRow(Gravity.CENTER_VERTICAL).apply {
            addView(MaterialButton(this@MainActivity).apply {
                text = "← Tareas próximas"; textSize = 9f; minWidth = 0; minimumHeight = dp(34)
                setPadding(dp(7), 0, dp(7), 0)
                setOnClickListener { showAllTasks() }
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(View(this@MainActivity), LinearLayout.LayoutParams(0, dp(1), 1f))
            addView(MaterialButton(this@MainActivity).apply {
                text = "Exámenes próximos →"; textSize = 9f; minWidth = 0; minimumHeight = dp(34)
                setPadding(dp(7), 0, dp(7), 0)
                setOnClickListener { showAllExams() }
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        })
        root.addView(header("Semestre ${semester.code}", semester.career.ifBlank { "Organiza tus materias, entregas y evaluaciones." }))
        if (active.isEmpty()) root.addView(emptyState("Aún no hay materias", "Pulsa “Materia” para crear la primera."))
        else root.addView(subjectGrid(active))
        setScrollable(root)
    }

    private fun showArchived() {
        screen = Screen.ARCHIVED
        configureToolbar("Materias finalizadas", true)
        fab.visibility = View.GONE; bottomAction.visibility = View.GONE
        val archived = repository.subjects.filter { it.archived }
        val root = verticalContainer()
        root.addView(header("Archivo", "Aquí se conserva toda la información de las materias finalizadas."))
        if (archived.isEmpty()) root.addView(emptyState("El archivo está vacío", "Las materias finalizadas aparecerán aquí."))
        else root.addView(subjectGrid(archived))
        setScrollable(root)
    }

    private fun showAllTasks() {
        screen = Screen.ALL_TASKS
        currentSubjectId = null
        configureToolbar("Tareas próximas", true)
        fab.visibility = View.GONE; bottomAction.visibility = View.GONE
        val tasks = repository.subjects.filterNot { it.archived }
            .flatMap { subject -> subject.tasks.map { subject to it } }
            .sortedBy { it.second.dueAt }
        val root = verticalContainer()
        root.addView(header("Centralizador de tareas", "Todas las materias, ordenadas por fecha de entrega. Desliza a la derecha para volver."))
        if (tasks.isEmpty()) root.addView(emptyState("No hay tareas", "Las tareas de tus materias aparecerán aquí."))
        tasks.forEach { (subject, task) -> root.addView(globalTaskCard(subject, task), marginParams()) }
        setScrollable(root)
    }

    private fun globalTaskCard(subject: Subject, task: PlannerTask): MaterialCardView = cardView().apply {
        setOnClickListener {
            currentSubjectId = subject.id
            showTaskDialog(task)
        }
        addView(horizontalRow().apply {
            addView(CheckBox(this@MainActivity).apply {
                isChecked = task.completed
                setOnCheckedChangeListener { _, checked ->
                    task.completed = checked; repository.save(); showAllTasks()
                }
            })
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL; setPadding(dp(4), dp(10), dp(12), dp(10))
                addView(label(task.name, 17f, true).apply { alpha = if (task.completed) .55f else 1f })
                addView(label(subject.name, 13f, true).apply { alpha = .72f })
                addView(label("Entrega: ${dateTimeFormat.format(Date(task.dueAt))}", 13f).apply { alpha = .72f })
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        })
    }

    private fun showAllExams() {
        screen = Screen.ALL_EXAMS
        currentSubjectId = null
        configureToolbar("Exámenes próximos", true)
        fab.visibility = View.GONE; bottomAction.visibility = View.GONE
        val exams = repository.subjects.filterNot { it.archived }
            .flatMap { subject -> subject.exams.map { subject to it } }
            .sortedBy { it.second.dateTime }
        val root = verticalContainer()
        root.addView(header("Centralizador de exámenes", "Todos los exámenes, ordenados cronológicamente. Desliza a la izquierda para volver."))
        if (exams.isEmpty()) root.addView(emptyState("No hay exámenes", "Los exámenes de tus materias aparecerán aquí."))
        exams.forEach { (subject, exam) -> root.addView(globalExamCard(subject, exam), marginParams()) }
        setScrollable(root)
    }

    private fun globalExamCard(subject: Subject, exam: Exam): MaterialCardView = cardView().apply {
        setOnClickListener {
            currentSubjectId = subject.id
            showExamDialog(exam, exam.dateTime)
        }
        val status = if (exam.dateTime >= System.currentTimeMillis()) "PENDIENTE" else "PASADO"
        addView(horizontalRow().apply {
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(14), dp(8), dp(14))
                addView(label(exam.name, 17f, true))
                addView(label(subject.name, 13f, true).apply { alpha = .72f })
                addView(label(dateTimeFormat.format(Date(exam.dateTime)), 13f).apply { alpha = .72f })
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(label(status, 11f, true).apply { setPadding(dp(8), dp(20), dp(16), dp(16)); alpha = .68f })
        })
    }

    private fun subjectGrid(subjects: List<Subject>): GridLayout = GridLayout(this).apply {
        columnCount = 2
        alignmentMode = GridLayout.ALIGN_BOUNDS
        val subjectColors = intArrayOf(R.color.subject_blue_1, R.color.subject_blue_2, R.color.subject_blue_3, R.color.subject_blue_4)
        subjects.forEachIndexed { index, subject ->
            val hasImage = subject.backgroundImageUri.isNotBlank()
            val card = cardView().apply {
                setCardBackgroundColor(ContextCompat.getColor(this@MainActivity, subjectColors[index % subjectColors.size]))
                strokeWidth = 0
                setOnClickListener { showSubject(subject.id) }
                addView(FrameLayout(this@MainActivity).apply {
                    if (hasImage) {
                        addView(ImageView(this@MainActivity).apply {
                            scaleType = ImageView.ScaleType.CENTER_CROP
                            runCatching { setImageURI(Uri.parse(subject.backgroundImageUri)) }
                        }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                        addView(View(this@MainActivity).apply { setBackgroundColor(Color.argb(165, 0, 0, 0)) },
                            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                    }
                    addView(LinearLayout(this@MainActivity).apply {
                        orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(18), dp(18), dp(18))
                        addView(label(subject.name, 20f, true).apply { setTextColor(Color.WHITE) })
                        addView(label(subject.title.ifBlank { "Sin título" }, 14f).apply {
                            alpha = .86f; setTextColor(Color.WHITE)
                        })
                        val next = subject.schedules.firstOrNull()
                        if (next != null) addView(label("${next.day} · ${next.startTime}–${next.endTime}${if (next.room.isBlank()) "" else " · ${next.room}"}", 12f).apply {
                            setPadding(0, dp(18), 0, 0); setTextColor(Color.WHITE); alpha = .9f
                        })
                    })
                }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(150)))
            }
            val params = GridLayout.LayoutParams().apply {
                width = 0; height = dp(150)
                columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                setMargins(dp(6), dp(6), dp(6), dp(6))
            }
            addView(card, params)
        }
    }

    private fun showSubject(id: String?) {
        val subject = repository.subject(id) ?: return showHome()
        screen = Screen.SUBJECT; currentSubjectId = subject.id
        configureToolbar(subject.name, true, true)
        fab.visibility = View.GONE
        bottomAction.visibility = View.VISIBLE
        bottomAction.text = if (subject.archived) "Restaurar materia" else "Finalizar materia"
        bottomAction.setOnClickListener { confirmArchive(subject) }

        val root = verticalContainer()
        root.addView(header(subject.title.ifBlank { subject.name }, subjectScheduleSummary(subject)))
        val grid = GridLayout(this).apply {
            columnCount = 2; rowCount = 2
            addSectionTile("Temario", "Temas y dominio", "01") { showTopics() }
            addSectionTile("Tareas", pendingTaskLabel(subject), "02") { showTasks() }
            addSectionTile("Galería", "${subject.photos.size} fotos", "03") { showPhotos() }
            addSectionTile("Exámenes", upcomingExamLabel(subject), "04") { showExams() }
        }
        root.addView(grid, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        content.removeAllViews(); content.addView(root)
    }

    private fun GridLayout.addSectionTile(title: String, subtitle: String, number: String, click: () -> Unit) {
        val sectionColor = when (number) {
            "01" -> R.color.section_blue_1
            "02" -> R.color.section_blue_2
            "03" -> R.color.section_blue_3
            else -> R.color.section_blue_4
        }
        val card = cardView().apply {
            setCardBackgroundColor(ContextCompat.getColor(this@MainActivity, sectionColor)); strokeWidth = 0
            setOnClickListener { click() }
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(18), dp(18), dp(18), dp(18))
                addView(label(number, 13f, true).apply { setTextColor(Color.WHITE); alpha = .68f })
                addView(label(title, 22f, true).apply { setTextColor(Color.WHITE); setPadding(0, dp(10), 0, dp(4)) })
                addView(label(subtitle, 13f).apply { setTextColor(Color.WHITE); alpha = .82f })
            })
        }
        addView(card, GridLayout.LayoutParams().apply {
            width = 0; height = 0
            columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f); rowSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
            setMargins(dp(6), dp(6), dp(6), dp(6))
        })
    }

    private fun showTopics() {
        val subject = currentSubject() ?: return
        screen = Screen.TOPICS; configureToolbar("Temario · ${subject.name}", true)
        bottomAction.visibility = View.VISIBLE; bottomAction.text = "Bibliografía"
        bottomAction.setOnClickListener { showBibliography() }
        fab.visibility = View.VISIBLE; fab.text = "Tema"
        fab.setIconResource(R.drawable.ic_add); fab.setOnClickListener { showTopicDialog(null) }
        val root = verticalContainer()
        root.addView(header("${subject.topics.size} temas", "Mantén pulsado y arrastra para cambiar el orden."))
        if (subject.topics.isEmpty()) root.addView(emptyState("Sin temas", "Agrega temas para construir el temario."))
        subject.topics.forEachIndexed { index, topic ->
            val card = cardView().apply {
                tag = topic.id
                isLongClickable = true
                setOnClickListener { showTopicDialog(topic) }
                setOnLongClickListener {
                    startDragAndDrop(ClipData.newPlainText("topic", topic.id), View.DragShadowBuilder(this), topic.id, 0); true
                }
                setOnDragListener { target, event -> handleTopicDrag(target, event) }
                addView(horizontalRow().apply {
                    addView(label("${index + 1}", 20f, true).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(dp(44), dp(56)))
                    addView(LinearLayout(this@MainActivity).apply {
                        orientation = LinearLayout.VERTICAL
                        addView(label(topic.name, 17f, true))
                        addView(label("Dificultad: ${topic.difficulty}  ·  Dominio: ${topic.mastery}", 13f).apply { alpha = .72f })
                    }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                    addView(label("☰", 23f).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(dp(42), dp(56)))
                })
            }
            root.addView(card, marginParams())
        }
        setScrollable(root)
    }

    private fun handleTopicDrag(target: View, event: DragEvent): Boolean {
        if (event.action == DragEvent.ACTION_DROP) {
            val subject = currentSubject() ?: return false
            val fromId = event.localState as? String ?: return false
            val toId = target.tag as? String ?: return false
            val from = subject.topics.indexOfFirst { it.id == fromId }
            val to = subject.topics.indexOfFirst { it.id == toId }
            if (from >= 0 && to >= 0 && from != to) {
                val moved = subject.topics.removeAt(from); subject.topics.add(to, moved)
                repository.save(); showTopics()
            }
        }
        return true
    }

    private fun showBibliography() {
        val subject = currentSubject() ?: return
        screen = Screen.BIBLIOGRAPHY; configureToolbar("Bibliografía · ${subject.name}", true)
        bottomAction.visibility = View.GONE
        fab.visibility = View.VISIBLE; fab.text = "Libro o web"; fab.setIconResource(R.drawable.ic_add)
        fab.setOnClickListener { showBibliographyDialog(null) }

        val root = verticalContainer()
        root.addView(header("${subject.bibliography.size} referencias", "Libros y sitios web relacionados con esta materia."))
        if (subject.bibliography.isEmpty()) {
            root.addView(emptyState("Sin bibliografía", "Agrega un libro o una fuente web para consultarla después."))
        }
        subject.bibliography.forEach { entry ->
            val card = cardView().apply {
                setOnClickListener { showBibliographyDialog(entry) }
                addView(LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(14), dp(16), dp(14))
                    addView(label(entry.type.uppercase(Locale.getDefault()), 11f, true).apply {
                        setTextColor(ContextCompat.getColor(this@MainActivity, R.color.planner_primary)); alpha = .9f
                    })
                    addView(label(entry.title, 18f, true).apply { setPadding(0, dp(5), 0, dp(3)) })
                    val details = buildList {
                        if (entry.author.isNotBlank()) add(entry.author)
                        if (entry.publicationDate > 0) add(dateFormat.format(Date(entry.publicationDate)))
                    }.joinToString(" · ")
                    if (details.isNotBlank()) addView(label(details, 13f).apply { alpha = .72f })
                    if (entry.link.isNotBlank()) addView(label("Abrir enlace  ↗", 13f, true).apply {
                        setTextColor(ContextCompat.getColor(this@MainActivity, R.color.planner_primary))
                        setPadding(0, dp(10), 0, 0); setOnClickListener { openBibliographyLink(entry.link) }
                    })
                })
            }
            root.addView(card, marginParams())
        }
        setScrollable(root)
    }

    private fun showBibliographyDialog(existing: BibliographyEntry?) {
        val layout = dialogLayout()
        val type = spinner(listOf("Libro", "Sitio web"), existing?.type ?: "Libro")
        val title = input("Título", existing?.title ?: "")
        val author = input("Autor (opcional)", existing?.author ?: "")
        val link = input("Enlace (opcional)", existing?.link ?: "")
        link.editText?.inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI
        var publicationDate = existing?.publicationDate ?: 0L
        val dateButton = MaterialButton(this).apply {
            text = if (publicationDate > 0) "Fecha: ${dateFormat.format(Date(publicationDate))}" else "Agregar fecha (opcional)"
        }
        val clearDateButton = MaterialButton(this).apply {
            text = "Quitar fecha"; isEnabled = publicationDate > 0
            setOnClickListener {
                publicationDate = 0L; dateButton.text = "Agregar fecha (opcional)"; isEnabled = false
            }
        }
        dateButton.setOnClickListener {
            pickPublicationDate(publicationDate) { selected ->
                publicationDate = selected; dateButton.text = "Fecha: ${dateFormat.format(Date(selected))}"; clearDateButton.isEnabled = true
            }
        }
        layout.addView(fieldCaption("Tipo de referencia")); layout.addView(type)
        layout.addView(title); layout.addView(author); layout.addView(dateButton); layout.addView(clearDateButton); layout.addView(link)

        val builder = MaterialAlertDialogBuilder(this)
            .setTitle(if (existing == null) "Nueva bibliografía" else "Editar bibliografía")
            .setView(scrollDialog(layout)).setNegativeButton("Cancelar", null)
        if (existing != null) builder.setNeutralButton("Eliminar") { _, _ -> confirmDelete("referencia") {
            currentSubject()?.bibliography?.removeAll { it.id == existing.id }; repository.save(); showBibliography()
        } }
        builder.setPositiveButton("Guardar") { _, _ ->
            val titleValue = title.editText?.text?.toString()?.trim().orEmpty()
            if (titleValue.isBlank()) toast("El título es obligatorio") else {
                val entry = existing ?: BibliographyEntry(type = "Libro", title = titleValue)
                entry.type = type.selectedItem.toString(); entry.title = titleValue
                entry.author = author.editText?.text?.toString()?.trim().orEmpty()
                entry.publicationDate = publicationDate; entry.link = link.editText?.text?.toString()?.trim().orEmpty()
                if (existing == null) currentSubject()?.bibliography?.add(entry)
                repository.save(); showBibliography()
            }
        }.show()
    }

    private fun pickPublicationDate(initial: Long, onSelected: (Long) -> Unit) {
        val calendar = Calendar.getInstance().apply { if (initial > 0) timeInMillis = initial }
        DatePickerDialog(this, { _, year, month, day ->
            calendar.set(year, month, day, 12, 0, 0); calendar.set(Calendar.MILLISECOND, 0)
            onSelected(calendar.timeInMillis)
        }, calendar.get(Calendar.YEAR), calendar.get(Calendar.MONTH), calendar.get(Calendar.DAY_OF_MONTH)).show()
    }

    private fun openBibliographyLink(link: String) {
        val raw = link.trim()
        val normalized = if (raw.startsWith("https://", true) || raw.startsWith("http://", true)) raw else "https://$raw"
        runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(normalized))) }
            .onFailure { toast("No se pudo abrir el enlace") }
    }

    private fun showTasks() {
        val subject = currentSubject() ?: return
        screen = Screen.TASKS; configureToolbar("Tareas · ${subject.name}", true)
        bottomAction.visibility = View.GONE; fab.visibility = View.VISIBLE; fab.text = "Tarea"
        fab.setIconResource(R.drawable.ic_add); fab.setOnClickListener { showTaskDialog(null) }
        val tasks = subject.tasks.sortedWith(compareBy<PlannerTask> { it.completed }.thenBy { it.dueAt })
        val pending = tasks.count { !it.completed }
        val root = verticalContainer()
        root.addView(header("$pending pendientes", "Ordenadas automáticamente por fecha de entrega."))
        if (tasks.isEmpty()) root.addView(emptyState("Sin tareas", "Agrega una tarea y su fecha de entrega."))
        tasks.forEach { task ->
            val card = cardView().apply {
                setOnClickListener { showTaskDialog(task) }
                addView(horizontalRow().apply {
                    val check = CheckBox(this@MainActivity).apply {
                        isChecked = task.completed
                        setOnCheckedChangeListener { _, checked -> task.completed = checked; repository.save(); showTasks() }
                    }
                    addView(check)
                    addView(LinearLayout(this@MainActivity).apply {
                        orientation = LinearLayout.VERTICAL; setPadding(dp(4), dp(10), dp(12), dp(10))
                        addView(label(task.name, 17f, true).apply { alpha = if (task.completed) .55f else 1f })
                        addView(label("Entrega: ${dateTimeFormat.format(Date(task.dueAt))}", 13f).apply { alpha = .72f })
                        if (task.description.isNotBlank()) addView(label(task.description, 13f).apply { alpha = .72f; maxLines = 2 })
                        if (task.imageUri.isNotBlank()) addView(label("📎 Imagen adjunta", 12f).apply { alpha = .72f })
                    }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                })
            }
            root.addView(card, marginParams())
        }
        setScrollable(root)
    }

    private fun showExams() {
        val subject = currentSubject() ?: return
        screen = Screen.EXAMS; configureToolbar("Exámenes · ${subject.name}", true)
        bottomAction.visibility = View.GONE; fab.visibility = View.GONE
        val root = verticalContainer()
        root.addView(horizontalRow(Gravity.CENTER).apply {
            addView(MaterialButton(this@MainActivity).apply {
                text = "Calendario"; isEnabled = !examsCalendarMode
                setOnClickListener { examsCalendarMode = true; showExams() }
            })
            addView(MaterialButton(this@MainActivity).apply {
                text = "Resumen"; isEnabled = examsCalendarMode
                setOnClickListener { examsCalendarMode = false; showExams() }
            })
        })
        if (examsCalendarMode) {
            root.addView(header("Calendario de exámenes", "Pulsa un día para registrar un examen."))
            root.addView(CalendarView(this).apply {
                minDate = Calendar.getInstance().apply { add(Calendar.YEAR, -1) }.timeInMillis
                setOnDateChangeListener { _, year, month, day ->
                    val selected = Calendar.getInstance().apply {
                        set(year, month, day, 9, 0, 0); set(Calendar.MILLISECOND, 0)
                    }.timeInMillis
                    showExamDialog(null, selected)
                }
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            val upcoming = subject.exams.filter { it.dateTime >= System.currentTimeMillis() }.sortedBy { it.dateTime }.take(3)
            if (upcoming.isNotEmpty()) {
                root.addView(label("Próximos", 18f, true).apply { setPadding(dp(8), dp(20), dp(8), dp(6)) })
                upcoming.forEach { root.addView(examCard(it), marginParams()) }
            }
        } else {
            val sorted = subject.exams.sortedBy { it.dateTime }
            root.addView(header("${sorted.size} exámenes", "Pendientes y pasados, en orden cronológico."))
            if (sorted.isEmpty()) root.addView(emptyState("Sin exámenes", "Registra uno desde la vista Calendario."))
            sorted.forEach { root.addView(examCard(it), marginParams()) }
        }
        setScrollable(root)
    }

    private fun examCard(exam: Exam): MaterialCardView = cardView().apply {
        setOnClickListener { showExamDialog(exam, exam.dateTime) }
        val status = if (exam.dateTime >= System.currentTimeMillis()) "PENDIENTE" else "PASADO"
        addView(horizontalRow().apply {
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(14), dp(8), dp(14))
                addView(label(exam.name, 17f, true))
                addView(label(dateTimeFormat.format(Date(exam.dateTime)), 13f).apply { alpha = .72f })
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(label(status, 11f, true).apply { setPadding(dp(8), dp(20), dp(16), dp(16)); alpha = .68f })
        })
    }

    private fun showPhotos() {
        val subject = currentSubject() ?: return
        screen = Screen.PHOTOS; configureToolbar("Galería · ${subject.name}", true)
        bottomAction.visibility = View.GONE; fab.visibility = View.VISIBLE; fab.text = "Cámara"
        fab.setIconResource(R.drawable.ic_add); fab.setOnClickListener { launchCamera() }
        val root = verticalContainer()
        root.addView(header("${subject.photos.size} fotos", "Agrupadas por la fecha en que fueron tomadas."))
        if (subject.photos.isEmpty()) root.addView(emptyState("Galería vacía", "Pulsa “Cámara” para tomar una foto."))
        subject.photos.sortedByDescending { it.createdAt }.groupBy { dateFormat.format(Date(it.createdAt)) }.forEach { (day, photos) ->
            root.addView(label(day, 18f, true).apply { setPadding(dp(8), dp(18), dp(8), dp(6)) })
            val grid = GridLayout(this).apply { columnCount = 2 }
            photos.forEach { photo ->
                val card = cardView().apply {
                    setOnClickListener { showPhotoDetails(photo) }
                    addView(LinearLayout(this@MainActivity).apply {
                        orientation = LinearLayout.VERTICAL
                        addView(ImageView(this@MainActivity).apply {
                            scaleType = ImageView.ScaleType.CENTER_CROP
                            runCatching { setImageURI(Uri.parse(photo.uri)) }
                            setBackgroundColor(Color.LTGRAY)
                        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(130)))
                        addView(label(photo.name, 15f, true).apply { setPadding(dp(12), dp(10), dp(12), dp(12)); maxLines = 2 })
                    })
                }
                grid.addView(card, GridLayout.LayoutParams().apply {
                    width = 0; height = ViewGroup.LayoutParams.WRAP_CONTENT
                    columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f); setMargins(dp(6), dp(6), dp(6), dp(6))
                })
            }
            root.addView(grid)
        }
        setScrollable(root)
    }

    private fun showSubjectDialog(existing: Subject?) {
        subjectImageUri = existing?.backgroundImageUri ?: ""
        val schedules = existing?.schedules?.map { it.copy() }?.toMutableList() ?: mutableListOf()
        val layout = dialogLayout()
        val name = input("Nombre de la materia", existing?.name ?: "")
        val title = input("Título (opcional)", existing?.title ?: "")
        val imageButton = MaterialButton(this).apply {
            text = if (subjectImageUri.isBlank()) "Elegir imagen de fondo (opcional)" else "Imagen de fondo seleccionada"
            setOnClickListener { activeSubjectImageButton = this; subjectImagePicker.launch(arrayOf("image/*")) }
        }
        val removeImageButton = MaterialButton(this).apply {
            text = "Quitar imagen"
            isEnabled = subjectImageUri.isNotBlank()
            setOnClickListener {
                subjectImageUri = ""; imageButton.text = "Elegir imagen de fondo (opcional)"; isEnabled = false
            }
        }
        activeSubjectImageButton = imageButton; activeSubjectRemoveButton = removeImageButton
        val scheduleList = verticalContainer(0)
        fun redrawSchedules() {
            scheduleList.removeAllViews()
            schedules.forEach { entry ->
                scheduleList.addView(label("${entry.day}: ${entry.startTime}–${entry.endTime}${if (entry.room.isBlank()) "" else " · Aula ${entry.room}"}", 14f).apply {
                    setPadding(dp(8), dp(6), dp(8), dp(6)); setOnClickListener { showScheduleDialog(entry, schedules, ::redrawSchedules) }
                })
            }
        }
        layout.addView(name); layout.addView(title); layout.addView(imageButton); layout.addView(removeImageButton)
        layout.addView(label("Horarios (opcional)", 14f, true).apply { setPadding(0, dp(10), 0, dp(4)) })
        layout.addView(scheduleList)
        layout.addView(MaterialButton(this).apply { text = "Añadir horario y aula"; setOnClickListener { showScheduleDialog(null, schedules, ::redrawSchedules) } })
        redrawSchedules()
        val builder = MaterialAlertDialogBuilder(this).setTitle(if (existing == null) "Nueva materia" else "Editar materia")
            .setView(scrollDialog(layout)).setNegativeButton("Cancelar", null)
        if (existing != null) builder.setNeutralButton("Eliminar") { _, _ -> confirmDelete("materia") {
            existing.exams.forEach { NotificationScheduler.cancelExam(this, it) }
            repository.subjects.removeAll { it.id == existing.id }
            repository.save(); showHome()
        } }
        builder.setPositiveButton("Guardar") { _, _ ->
                val value = name.editText?.text?.toString()?.trim().orEmpty()
                if (value.isBlank()) toast("El nombre es obligatorio") else {
                    val subject = existing ?: Subject(name = value, title = "")
                    subject.name = value; subject.title = title.editText?.text?.toString()?.trim().orEmpty()
                    subject.backgroundImageUri = subjectImageUri
                    subject.schedules.clear(); subject.schedules.addAll(schedules)
                    if (existing == null) repository.subjects += subject
                    repository.save(); if (existing == null) showHome() else showSubject(subject.id)
                }
            }.show()
    }

    private fun showScheduleDialog(existing: ClassSchedule?, list: MutableList<ClassSchedule>, refresh: () -> Unit) {
        val days = arrayOf("Lunes", "Martes", "Miércoles", "Jueves", "Viernes", "Sábado", "Domingo")
        val layout = dialogLayout(); val day = spinner(days.toList(), existing?.day ?: days[0])
        val start = input("Hora de inicio", existing?.startTime ?: "08:00")
        val end = input("Hora de fin", existing?.endTime ?: "10:00")
        val room = input("Aula (opcional)", existing?.room ?: "")
        start.editText?.isFocusable = false; end.editText?.isFocusable = false
        start.endIconMode = TextInputLayout.END_ICON_CUSTOM; start.setEndIconDrawable(android.R.drawable.ic_menu_recent_history)
        end.endIconMode = TextInputLayout.END_ICON_CUSTOM; end.setEndIconDrawable(android.R.drawable.ic_menu_recent_history)
        start.setEndIconOnClickListener { pickTime(start.editText as TextInputEditText) }
        end.setEndIconOnClickListener { pickTime(end.editText as TextInputEditText) }
        layout.addView(day); layout.addView(start); layout.addView(end); layout.addView(room)
        val builder = MaterialAlertDialogBuilder(this).setTitle("Horario").setView(layout).setNegativeButton("Cancelar", null)
        if (existing != null) builder.setNeutralButton("Eliminar") { _, _ -> list.removeAll { it.id == existing.id }; refresh() }
        builder.setPositiveButton("Guardar") { _, _ ->
            val item = existing ?: ClassSchedule(day = days[0], startTime = "08:00", endTime = "10:00")
            item.day = day.selectedItem.toString(); item.startTime = start.editText?.text.toString(); item.endTime = end.editText?.text.toString()
            item.room = room.editText?.text?.toString()?.trim().orEmpty()
            if (existing == null) list += item
            refresh()
        }.show()
    }

    private fun showTopicDialog(existing: Topic?) {
        val layout = dialogLayout(); val name = input("Nombre del tema", existing?.name ?: "")
        val difficulty = spinner(listOf("Baja", "Media", "Alta"), existing?.difficulty ?: "Media")
        val mastery = spinner(listOf("Bajo", "Medio", "Dominado"), existing?.mastery ?: "Bajo")
        layout.addView(name); layout.addView(fieldCaption("Dificultad")); layout.addView(difficulty)
        layout.addView(fieldCaption("Nivel de dominio")); layout.addView(mastery)
        val builder = MaterialAlertDialogBuilder(this).setTitle(if (existing == null) "Nuevo tema" else "Editar tema")
            .setView(layout).setNegativeButton("Cancelar", null)
        if (existing != null) builder.setNeutralButton("Eliminar") { _, _ -> confirmDelete("tema") {
            currentSubject()?.topics?.removeAll { it.id == existing.id }; repository.save(); showTopics()
        } }
        builder.setPositiveButton("Guardar") { _, _ ->
            val value = name.editText?.text?.toString()?.trim().orEmpty()
            if (value.isBlank()) toast("El nombre es obligatorio") else {
                val topic = existing ?: Topic(name = value, difficulty = "Media", mastery = "Bajo")
                topic.name = value; topic.difficulty = difficulty.selectedItem.toString(); topic.mastery = mastery.selectedItem.toString()
                if (existing == null) currentSubject()?.topics?.add(topic)
                repository.save(); showTopics()
            }
        }.show()
    }

    private fun showTaskDialog(existing: PlannerTask?) {
        val returnScreen = screen
        taskImageUri = existing?.imageUri ?: ""
        val layout = dialogLayout(); val name = input("Nombre", existing?.name ?: "")
        val description = input("Descripción (opcional)", existing?.description ?: "", multiline = true)
        var due = existing?.dueAt ?: Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, 1); set(Calendar.HOUR_OF_DAY, 18); set(Calendar.MINUTE, 0) }.timeInMillis
        val dueButton = MaterialButton(this).apply { text = "Entrega: ${dateTimeFormat.format(Date(due))}" }
        dueButton.setOnClickListener { pickDateTime(due) { due = it; dueButton.text = "Entrega: ${dateTimeFormat.format(Date(due))}" } }
        val imageButton = MaterialButton(this).apply {
            text = if (taskImageUri.isBlank()) "Seleccionar imagen (opcional)" else "Imagen seleccionada"
            setOnClickListener { activeImageButton = this; taskImagePicker.launch(arrayOf("image/*")) }
        }
        activeImageButton = imageButton
        layout.addView(name); layout.addView(description); layout.addView(dueButton); layout.addView(imageButton)
        if (existing != null) layout.addView(label("Creada: ${dateTimeFormat.format(Date(existing.createdAt))}", 12f).apply { alpha = .7f })
        val builder = MaterialAlertDialogBuilder(this).setTitle(if (existing == null) "Nueva tarea" else "Editar tarea")
            .setView(scrollDialog(layout)).setNegativeButton("Cancelar", null)
        if (existing != null) builder.setNeutralButton("Eliminar") { _, _ -> confirmDelete("tarea") {
            currentSubject()?.tasks?.removeAll { it.id == existing.id }; repository.save()
            if (returnScreen == Screen.ALL_TASKS) showAllTasks() else showTasks()
        } }
        builder.setPositiveButton("Guardar") { _, _ ->
            activeImageButton = null
            val value = name.editText?.text?.toString()?.trim().orEmpty()
            if (value.isBlank()) toast("El nombre es obligatorio") else {
                val task = existing ?: PlannerTask(name = value, dueAt = due)
                task.name = value; task.description = description.editText?.text?.toString()?.trim().orEmpty()
                task.imageUri = taskImageUri; task.dueAt = due
                if (existing == null) currentSubject()?.tasks?.add(task)
                repository.save(); if (returnScreen == Screen.ALL_TASKS) showAllTasks() else showTasks()
            }
        }.show()
    }

    private fun showExamDialog(existing: Exam?, initialDate: Long) {
        val returnScreen = screen
        val subject = currentSubject() ?: return
        val layout = dialogLayout(); val name = input("Nombre del examen", existing?.name ?: "")
        val description = input("Descripción (opcional)", existing?.description ?: "", multiline = true)
        val topicNames = listOf("Sin tema") + subject.topics.map { it.name }
        val selectedTopicName = subject.topics.firstOrNull { it.id == existing?.topicId }?.name ?: "Sin tema"
        val topic = spinner(topicNames, selectedTopicName)
        var date = existing?.dateTime ?: initialDate
        val dateButton = MaterialButton(this).apply { text = dateTimeFormat.format(Date(date)) }
        dateButton.setOnClickListener { pickDateTime(date) { date = it; dateButton.text = dateTimeFormat.format(Date(date)) } }
        layout.addView(name); layout.addView(description); layout.addView(fieldCaption("Tema (opcional)")); layout.addView(topic); layout.addView(dateButton)
        val builder = MaterialAlertDialogBuilder(this).setTitle(if (existing == null) "Nuevo examen" else "Editar examen")
            .setView(scrollDialog(layout)).setNegativeButton("Cancelar", null)
        if (existing != null) builder.setNeutralButton("Eliminar") { _, _ -> confirmDelete("examen") {
            NotificationScheduler.cancelExam(this, existing); subject.exams.removeAll { it.id == existing.id }; repository.save()
            if (returnScreen == Screen.ALL_EXAMS) showAllExams() else showExams()
        } }
        builder.setPositiveButton("Guardar") { _, _ ->
            val value = name.editText?.text?.toString()?.trim().orEmpty()
            if (value.isBlank()) toast("El nombre es obligatorio") else {
                if (existing != null) NotificationScheduler.cancelExam(this, existing)
                val exam = existing ?: Exam(name = value, dateTime = date)
                exam.name = value; exam.description = description.editText?.text?.toString()?.trim().orEmpty(); exam.dateTime = date
                exam.topicId = if (topic.selectedItemPosition == 0) "" else subject.topics[topic.selectedItemPosition - 1].id
                if (existing == null) subject.exams += exam
                repository.save(); NotificationScheduler.scheduleExam(this, exam)
                if (returnScreen == Screen.ALL_EXAMS) showAllExams() else showExams()
            }
        }.show()
    }

    private fun launchCamera() {
        val directory = getExternalFilesDir(android.os.Environment.DIRECTORY_PICTURES) ?: filesDir
        val file = File.createTempFile("planner_${System.currentTimeMillis()}_", ".jpg", directory)
        pendingPhotoUri = FileProvider.getUriForFile(this, "$packageName.files", file)
        pendingPhotoUri?.let { takePhoto.launch(it) }
    }

    private fun showPhotoMetadataDialog(uri: Uri) {
        val subject = currentSubject() ?: return
        val layout = dialogLayout(); val defaultName = "Foto ${dateTimeFormat.format(Date())}"
        val name = input("Nombre (opcional)", "")
        val topicNames = listOf("Sin tema") + subject.topics.map { it.name }
        val topic = spinner(topicNames, "Sin tema")
        layout.addView(name); layout.addView(fieldCaption("Tema (opcional)")); layout.addView(topic)
        MaterialAlertDialogBuilder(this).setTitle("Guardar foto").setView(layout)
            .setNegativeButton("Descartar", null).setPositiveButton("Guardar") { _, _ ->
                val photo = GalleryPhoto(uri = uri.toString(), name = name.editText?.text?.toString()?.trim().orEmpty().ifBlank { defaultName })
                photo.topicId = if (topic.selectedItemPosition == 0) "" else subject.topics[topic.selectedItemPosition - 1].id
                subject.photos += photo; repository.save(); pendingPhotoUri = null; showPhotos()
            }.show()
    }

    private fun showPhotoDetails(photo: GalleryPhoto) {
        val subject = currentSubject() ?: return
        val layout = dialogLayout().apply {
            addView(ImageView(this@MainActivity).apply { setImageURI(Uri.parse(photo.uri)); adjustViewBounds = true; maxHeight = dp(420) })
            addView(label(photo.name, 18f, true).apply { setPadding(0, dp(12), 0, dp(4)) })
            val topicName = subject.topics.firstOrNull { it.id == photo.topicId }?.name
            addView(label("${dateTimeFormat.format(Date(photo.createdAt))}${topicName?.let { " · $it" } ?: ""}", 13f).apply { alpha = .72f })
        }
        MaterialAlertDialogBuilder(this).setView(scrollDialog(layout))
            .setNegativeButton("Cerrar", null)
            .setNeutralButton("Eliminar") { _, _ -> confirmDelete("foto") {
                subject.photos.removeAll { it.id == photo.id }; repository.save(); showPhotos()
            } }
            .setPositiveButton("Compartir / guardar") { _, _ -> showPhotoActions(photo) }
            .show()
    }

    private fun showPhotoActions(photo: GalleryPhoto) {
        MaterialAlertDialogBuilder(this)
            .setTitle("Compartir foto")
            .setItems(arrayOf("Guardar en el dispositivo", "Compartir con otra aplicación")) { _, option ->
                if (option == 0) savePhotoLocally(photo) else sharePhoto(photo)
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun sharePhoto(photo: GalleryPhoto) {
        val uri = Uri.parse(photo.uri)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "image/*"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            clipData = ClipData.newUri(contentResolver, photo.name, uri)
        }
        runCatching { startActivity(Intent.createChooser(intent, "Compartir foto con…")) }
            .onFailure { toast("No hay una aplicación disponible para compartir") }
    }

    private fun savePhotoLocally(photo: GalleryPhoto) {
        val source = Uri.parse(photo.uri)
        val fileName = safePhotoName(photo.name)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            pendingLocalSaveUri = source
            legacyPhotoSaver.launch(fileName)
            return
        }

        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Planificador semestral")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val destination = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
        if (destination == null) return toast("No se pudo crear el archivo")
        if (copyPhoto(source, destination)) {
            values.clear(); values.put(MediaStore.Images.Media.IS_PENDING, 0)
            contentResolver.update(destination, values, null, null)
            toast("Foto guardada en Imágenes/Planificador semestral")
        } else {
            contentResolver.delete(destination, null, null)
            toast("No se pudo guardar la foto")
        }
    }

    private fun copyPhoto(source: Uri, destination: Uri): Boolean = runCatching {
        val input = contentResolver.openInputStream(source) ?: error("No se pudo abrir la foto")
        val output = contentResolver.openOutputStream(destination) ?: error("No se pudo crear la copia")
        input.use { sourceStream -> output.use { destinationStream -> sourceStream.copyTo(destinationStream) } }
    }.isSuccess

    private fun safePhotoName(name: String): String {
        val clean = name.replace(Regex("[^A-Za-z0-9áéíóúÁÉÍÓÚñÑ _.-]"), "_").trim().ifBlank { "Foto" }
        return if (clean.endsWith(".jpg", true) || clean.endsWith(".jpeg", true)) clean else "$clean.jpg"
    }

    private fun showSettings() {
        val prefs = getSharedPreferences("planner_settings", Context.MODE_PRIVATE)
        var morningHour = prefs.getInt("morning_hour", 8); var morningMinute = prefs.getInt("morning_minute", 0)
        var nightHour = prefs.getInt("night_hour", 20); var nightMinute = prefs.getInt("night_minute", 0)
        val layout = dialogLayout()
        layout.addView(label("Resumen diario de tareas", 16f, true))
        layout.addView(label("Recibirás la cantidad de tareas pendientes cada mañana y noche.", 13f).apply { alpha = .72f })
        val morning = MaterialButton(this).apply { text = "Mañana: ${timeText(morningHour, morningMinute)}" }
        val night = MaterialButton(this).apply { text = "Noche: ${timeText(nightHour, nightMinute)}" }
        morning.setOnClickListener { pickTime(morningHour, morningMinute) { h, m -> morningHour = h; morningMinute = m; morning.text = "Mañana: ${timeText(h, m)}" } }
        night.setOnClickListener { pickTime(nightHour, nightMinute) { h, m -> nightHour = h; nightMinute = m; night.text = "Noche: ${timeText(h, m)}" } }
        layout.addView(morning); layout.addView(night)
        layout.addView(label("Los exámenes se notifican automáticamente 7 días y 1 día antes.", 13f).apply { setPadding(0, dp(14), 0, 0); alpha = .72f })
        MaterialAlertDialogBuilder(this).setTitle("Ajustes de notificaciones").setView(layout).setNegativeButton("Cancelar", null)
            .setPositiveButton("Guardar") { _, _ ->
                prefs.edit().putInt("morning_hour", morningHour).putInt("morning_minute", morningMinute)
                    .putInt("night_hour", nightHour).putInt("night_minute", nightMinute).apply()
                NotificationScheduler.scheduleDaily(this); toast("Horarios actualizados")
            }.show()
    }

    private fun confirmArchive(subject: Subject) {
        val restoring = subject.archived
        MaterialAlertDialogBuilder(this).setTitle(if (restoring) "¿Restaurar materia?" else "¿Finalizar materia?")
            .setMessage(if (restoring) "Volverá al semestre actual." else "Se moverá a Materias finalizadas sin perder información.")
            .setNegativeButton("Cancelar", null).setPositiveButton(if (restoring) "Restaurar" else "Finalizar") { _, _ ->
                subject.archived = !restoring
                if (subject.archived) subject.exams.forEach { NotificationScheduler.cancelExam(this, it) }
                else subject.exams.forEach { NotificationScheduler.scheduleExam(this, it) }
                repository.save(); if (restoring) showArchived() else showHome()
            }.show()
    }

    private fun confirmDelete(item: String, action: () -> Unit) {
        MaterialAlertDialogBuilder(this).setTitle("¿Eliminar $item?").setMessage("Esta acción no se puede deshacer.")
            .setNegativeButton("Cancelar", null).setPositiveButton("Eliminar") { _, _ -> action() }.show()
    }

    private fun pickDateTime(initial: Long, onSelected: (Long) -> Unit) {
        val calendar = Calendar.getInstance().apply { timeInMillis = initial }
        DatePickerDialog(this, { _, year, month, day ->
            TimePickerDialog(this, { _, hour, minute ->
                calendar.set(year, month, day, hour, minute, 0); calendar.set(Calendar.MILLISECOND, 0); onSelected(calendar.timeInMillis)
            }, calendar.get(Calendar.HOUR_OF_DAY), calendar.get(Calendar.MINUTE), true).show()
        }, calendar.get(Calendar.YEAR), calendar.get(Calendar.MONTH), calendar.get(Calendar.DAY_OF_MONTH)).show()
    }

    private fun pickTime(field: TextInputEditText) {
        val parts = field.text?.toString()?.split(":") ?: listOf("8", "0")
        pickTime(parts.getOrNull(0)?.toIntOrNull() ?: 8, parts.getOrNull(1)?.toIntOrNull() ?: 0) { h, m -> field.setText(timeText(h, m)) }
    }

    private fun pickTime(hour: Int, minute: Int, onSelected: (Int, Int) -> Unit) {
        TimePickerDialog(this, { _, h, m -> onSelected(h, m) }, hour, minute, true).show()
    }

    private fun input(hint: String, value: String, multiline: Boolean = false): TextInputLayout = TextInputLayout(this).apply {
        this.hint = hint; boxBackgroundMode = TextInputLayout.BOX_BACKGROUND_OUTLINE
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { setMargins(0, dp(6), 0, dp(6)) }
        addView(TextInputEditText(context).apply {
            setText(value)
            if (multiline) { minLines = 3; maxLines = 5; gravity = Gravity.TOP }
        })
    }

    private fun spinner(options: List<String>, selected: String): Spinner = Spinner(this).apply {
        adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, options)
        setSelection(options.indexOf(selected).coerceAtLeast(0)); minimumHeight = dp(48)
    }

    private fun verticalContainer(padding: Int = 10) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; setPadding(dp(padding), dp(padding), dp(padding), dp(100))
    }

    private fun horizontalRow(gravityValue: Int = Gravity.CENTER_VERTICAL) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = gravityValue
    }

    private fun dialogLayout() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; setPadding(dp(24), dp(8), dp(24), dp(4))
    }

    private fun scrollDialog(child: View) = ScrollView(this).apply { addView(child); isFillViewport = true }

    private fun label(text: String, size: Float, bold: Boolean = false) = TextView(this).apply {
        this.text = text; textSize = size
        if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
        setTextColor(com.google.android.material.color.MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurface))
    }

    private fun fieldCaption(text: String) = label(text, 13f, true).apply { setPadding(0, dp(10), 0, 0) }

    private fun header(title: String, subtitle: String) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(8), dp(12), dp(8), dp(18))
        addView(View(this@MainActivity).apply {
            background = GradientDrawable().apply {
                setColor(ContextCompat.getColor(this@MainActivity, R.color.planner_primary)); cornerRadius = dp(4).toFloat()
            }
        }, LinearLayout.LayoutParams(dp(5), dp(48)).apply { marginEnd = dp(13) })
        addView(LinearLayout(this@MainActivity).apply {
            orientation = LinearLayout.VERTICAL
            addView(label(title, 25f, true))
            if (subtitle.isNotBlank()) addView(label(subtitle, 14f).apply { alpha = .72f; setPadding(0, dp(4), 0, 0) })
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    }

    private fun emptyState(title: String, subtitle: String) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(dp(30), dp(70), dp(30), dp(70))
        addView(label("✓", 25f, true).apply {
            gravity = Gravity.CENTER; setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL; setColor(ContextCompat.getColor(this@MainActivity, R.color.planner_primary))
            }
        }, LinearLayout.LayoutParams(dp(54), dp(54)))
        addView(label(title, 19f, true).apply { gravity = Gravity.CENTER; setPadding(0, dp(10), 0, dp(4)) })
        addView(label(subtitle, 14f).apply { gravity = Gravity.CENTER; alpha = .7f })
    }

    private fun cardView() = MaterialCardView(this).apply {
        radius = dp(18).toFloat(); cardElevation = dp(2).toFloat(); strokeWidth = dp(1)
        setCardBackgroundColor(com.google.android.material.color.MaterialColors.getColor(this, com.google.android.material.R.attr.colorSurfaceContainerLow))
        strokeColor = com.google.android.material.color.MaterialColors.getColor(this, com.google.android.material.R.attr.colorOutlineVariant)
        isClickable = true; isFocusable = true
    }

    private fun marginParams() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
        setMargins(dp(6), dp(6), dp(6), dp(6))
    }

    private fun setScrollable(child: View) {
        content.removeAllViews(); content.addView(ScrollView(this).apply { isFillViewport = true; addView(child) })
    }

    private fun currentSubject() = repository.subject(currentSubjectId)
    private fun subjectScheduleSummary(subject: Subject): String = if (subject.schedules.isEmpty()) "Sin horarios registrados" else subject.schedules.joinToString("  •  ") {
        "${it.day} ${it.startTime}–${it.endTime}${if (it.room.isBlank()) "" else " · Aula ${it.room}"}"
    }
    private fun pendingTaskLabel(subject: Subject): String {
        val count = subject.tasks.count { !it.completed }; return if (count == 1) "1 pendiente" else "$count pendientes"
    }
    private fun upcomingExamLabel(subject: Subject): String {
        val count = subject.exams.count { it.dateTime >= System.currentTimeMillis() }; return if (count == 1) "1 próximo" else "$count próximos"
    }
    private fun timeText(hour: Int, minute: Int) = String.format(Locale.getDefault(), "%02d:%02d", hour, minute)
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
}
