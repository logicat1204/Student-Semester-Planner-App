package com.alvadev.semestralstudentplanner

import android.Manifest
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.view.DragEvent
import android.view.GestureDetector
import android.view.Gravity
import android.view.Menu
import android.view.MenuItem
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CalendarView
import android.widget.CheckBox
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.graphics.ColorUtils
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
    private enum class Screen { SEMESTERS, HOME, TIMETABLE, ALL_TASKS, ALL_EXAMS, ARCHIVED, SUBJECT, TOPICS, BIBLIOGRAPHY, TASKS, EXAMS, PHOTOS }

    private data class TimetableItem(
        val subject: Subject,
        val schedule: ClassSchedule,
        val start: Int,
        val end: Int,
        var lane: Int = 0
    )

    private lateinit var repository: PlannerRepository
    private lateinit var toolbar: MaterialToolbar
    private lateinit var content: FrameLayout
    private lateinit var fab: ExtendedFloatingActionButton
    private lateinit var bottomAction: MaterialButton
    private lateinit var gestureDetector: GestureDetector
    private val examWeekScrollViews = mutableListOf<HorizontalScrollView>()
    private var touchStartedInExamWeek = false
    private var screen = Screen.HOME
    private var currentSubjectId: String? = null
    private var examsCalendarMode = true
    private var pendingPhotoUri: Uri? = null
    private var pendingPhotoSubjectId: String? = null
    private var photoMetadataPending = false
    private var pendingLocalSaveUri: Uri? = null
    private var taskImageUri = ""
    private var activeImageButton: Button? = null
    private var activeTaskImagePreview: ImageView? = null
    private var activeTaskRemoveButton: Button? = null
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
            activeImageButton?.text = "Cambiar imagen"
            activeTaskImagePreview?.apply {
                setImageURI(uri)
                visibility = View.VISIBLE
            }
            activeTaskRemoveButton?.isEnabled = true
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
        val uri = pendingPhotoUri ?: return@registerForActivityResult
        if (success || capturedPhotoExists(uri)) {
            if (!photoMetadataPending) {
                photoMetadataPending = true
                currentSubjectId = pendingPhotoSubjectId
                showPhotos()
                showPhotoMetadataDialog(uri)
            }
        } else {
            pendingPhotoUri = null
            pendingPhotoSubjectId = null
            toast("No se guardó la foto de la cámara")
        }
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
        val appearance = getSharedPreferences("planner_appearance", Context.MODE_PRIVATE)
        val requestedMode = appearance.getInt("night_mode", AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM)
        AppCompatDelegate.setDefaultNightMode(requestedMode)
        setTheme(when (appearance.getInt("accent", 0)) {
            1 -> R.style.Theme_SemestralStudentPlanner_Sage
            2 -> R.style.Theme_SemestralStudentPlanner_Violet
            else -> R.style.Theme_SemestralStudentPlanner
        })
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_main)
        repository = PlannerRepository(this)
        if (savedInstanceState != null) {
            currentSubjectId = savedInstanceState.getString("current_subject_id")
            pendingPhotoSubjectId = savedInstanceState.getString("pending_photo_subject_id")
            pendingPhotoUri = savedInstanceState.getString("pending_photo_uri")?.let(Uri::parse)
            photoMetadataPending = savedInstanceState.getBoolean("photo_metadata_pending")
        }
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
                    Screen.TIMETABLE -> showHome()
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
        if (repository.currentSemester == null) showSemesterSelector()
        else when (savedInstanceState?.getString("screen")?.let { runCatching { Screen.valueOf(it) }.getOrNull() }) {
            Screen.SEMESTERS -> showSemesterSelector()
            Screen.TIMETABLE -> showTimetable()
            Screen.ALL_TASKS -> showAllTasks()
            Screen.ALL_EXAMS -> showAllExams()
            Screen.ARCHIVED -> showArchived()
            Screen.SUBJECT -> showSubject(currentSubjectId)
            Screen.TOPICS -> if (currentSubject() != null) showTopics() else showHome()
            Screen.BIBLIOGRAPHY -> if (currentSubject() != null) showBibliography() else showHome()
            Screen.TASKS -> if (currentSubject() != null) showTasks() else showHome()
            Screen.EXAMS -> if (currentSubject() != null) showExams() else showHome()
            Screen.PHOTOS -> if (currentSubject() != null) showPhotos() else showHome()
            else -> showHome()
        }
        if (photoMetadataPending) pendingPhotoUri?.let { showPhotoMetadataDialog(it) }
        runCatching { StudySpaceWidgetProvider.updateAll(this) }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("screen", screen.name)
        outState.putString("current_subject_id", currentSubjectId)
        outState.putString("pending_photo_subject_id", pendingPhotoSubjectId)
        outState.putString("pending_photo_uri", pendingPhotoUri?.toString())
        outState.putBoolean("photo_metadata_pending", photoMetadataPending)
        super.onSaveInstanceState(outState)
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            touchStartedInExamWeek = screen == Screen.ALL_EXAMS && examWeekScrollViews.any { week ->
                val bounds = Rect()
                if (!week.getLocalVisibleRect(bounds)) return@any false
                val screenLocation = IntArray(2)
                week.getLocationOnScreen(screenLocation)
                bounds.offset(screenLocation[0], screenLocation[1])
                bounds.contains(event.rawX.toInt(), event.rawY.toInt())
            }
        }
        if (!touchStartedInExamWeek && (screen == Screen.HOME || screen == Screen.ALL_TASKS || screen == Screen.ALL_EXAMS)) {
            val handled = gestureDetector.onTouchEvent(event)
            if (handled && event.actionMasked == MotionEvent.ACTION_UP) {
                touchStartedInExamWeek = false
                return true
            }
        }
        val result = super.dispatchTouchEvent(event)
        if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
            touchStartedInExamWeek = false
        }
        return result
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(
                this, Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    private fun configureToolbar(title: String, back: Boolean, allowEdit: Boolean = false) {
        if (screen != Screen.ALL_EXAMS) examWeekScrollViews.clear()
        toolbar.title = title
        if (back) toolbar.setNavigationIcon(R.drawable.ic_back) else toolbar.navigationIcon = null
        toolbar.setNavigationOnClickListener { onBackPressedDispatcher.onBackPressed() }
        toolbar.menu.clear()
        if (allowEdit) toolbar.menu.add(Menu.NONE, 101, Menu.NONE, "Editar").apply {
            setIcon(R.drawable.ic_edit_planner); icon?.setTint(themeColor(com.google.android.material.R.attr.colorOnSurface))
            setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
        }
        toolbar.menu.add(Menu.NONE, 100, Menu.NONE, "Ajustes").apply {
            setIcon(R.drawable.ic_settings_planner); icon?.setTint(themeColor(com.google.android.material.R.attr.colorOnSurface))
            setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
        }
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
            repository.semesters.sortedByDescending { it.chronologicalIndex }.forEach { semester ->
                val selected = repository.currentSemester?.id == semester.id
                val textColor = if (selected) Color.WHITE else themeColor(com.google.android.material.R.attr.colorOnSurface)
                val card = cardView().apply {
                    if (selected) {
                        setCardBackgroundColor(ContextCompat.getColor(this@MainActivity, R.color.planner_hero))
                        strokeWidth = 0
                    }
                    setOnClickListener { repository.selectSemester(semester.id); showHome() }
                    setOnLongClickListener { showSemesterDialog(semester); true }
                    addView(LinearLayout(this@MainActivity).apply {
                        orientation = LinearLayout.VERTICAL; setPadding(dp(17), dp(18), dp(17), dp(16))
                        addView(label(if (selected) "●  EN CURSO" else "SEMESTRE", 10f, true).apply {
                            letterSpacing = .12f
                            setTextColor(if (selected) ColorUtils.blendARGB(themeColor(androidx.appcompat.R.attr.colorPrimary), Color.WHITE, .5f) else themeColor(androidx.appcompat.R.attr.colorPrimary))
                        })
                        addView(label(semester.code, 28f, true).apply { setTextColor(textColor); setPadding(0, dp(15), 0, dp(4)) })
                        addView(label(semester.career.ifBlank { "Carrera no especificada" }, 12f).apply {
                            setTextColor(textColor); alpha = .77f; maxLines = 2
                        })
                        addView(label("${semester.subjects.count { !it.archived }} materias  ·  Editar ↗", 11f, true).apply {
                            setTextColor(textColor); setPadding(0, dp(22), 0, 0); alpha = .74f
                            setOnClickListener { showSemesterDialog(semester) }
                        })
                    })
                }
                grid.addView(card, GridLayout.LayoutParams().apply {
                    width = 0; height = ViewGroup.LayoutParams.WRAP_CONTENT
                    columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f); setMargins(dp(3), dp(5), dp(3), dp(5))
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
        toolbar.menu.add(Menu.NONE, 102, 0, "Cambiar semestre").apply {
            setIcon(R.drawable.ic_semesters_planner); icon?.setTint(themeColor(com.google.android.material.R.attr.colorOnSurface))
            setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
        }
        fab.visibility = View.VISIBLE; fab.text = "Materia"; fab.setIconResource(R.drawable.ic_add)
        fab.setOnClickListener { showSubjectDialog(null) }
        bottomAction.visibility = View.VISIBLE; bottomAction.text = "Materias finalizadas"
        bottomAction.setOnClickListener { showArchived() }

        val active = repository.subjects.filterNot { it.archived }
        val root = verticalContainer()
        root.addView(label("ACCESOS RÁPIDOS", 10f, true).apply {
            letterSpacing = .14f; setPadding(dp(4), dp(22), 0, dp(8))
            setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurfaceVariant))
        })
        root.addView(horizontalRow(Gravity.CENTER_VERTICAL).apply {
            listOf(
                Triple("←  Tareas\npróximas", 0, { showAllTasks() }),
                Triple("◷  Horario", 1, { showTimetable() }),
                Triple("Exámenes\npróximos  →", 2, { showAllExams() })
            ).forEach { (caption, _, action) ->
                addView(MaterialButton(this@MainActivity).apply {
                    text = caption; textSize = 10f; isAllCaps = false
                    minWidth = 0; minimumHeight = dp(58); cornerRadius = dp(17)
                    setPadding(dp(5), dp(5), dp(5), dp(5))
                    backgroundTintList = ColorStateList.valueOf(themeColor(com.google.android.material.R.attr.colorSurface))
                    setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurface))
                    strokeColor = ColorStateList.valueOf(themeColor(com.google.android.material.R.attr.colorOutlineVariant))
                    strokeWidth = dp(1)
                    setOnClickListener { action() }
                }, LinearLayout.LayoutParams(0, dp(62), 1f).apply { setMargins(dp(2), 0, dp(2), 0) })
            }
        })
        root.addView(header("Tus materias", "${active.size} activas en el semestre ${semester.code}"))
        if (active.isEmpty()) root.addView(emptyState("Aún no hay materias", "Pulsa “Materia” para crear la primera."))
        else root.addView(subjectGrid(active))
        root.addView(label("PANORAMA DEL SEMESTRE", 10f, true).apply {
            letterSpacing = .14f; setPadding(dp(4), dp(26), 0, dp(8))
            setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurfaceVariant))
        })
        root.addView(semesterHero(semester), marginParams())
        setScrollable(root)
    }

    private fun semesterHero(semester: Semester): MaterialCardView = cardView().apply {
        val summary = semester.studySpaceSummary()
        val softAccent = ColorUtils.blendARGB(themeColor(androidx.appcompat.R.attr.colorPrimary), Color.WHITE, .48f)
        setCardBackgroundColor(ContextCompat.getColor(this@MainActivity, R.color.planner_hero))
        strokeWidth = 0; isClickable = false; isFocusable = false
        addView(LinearLayout(this@MainActivity).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(22), dp(22), dp(22), dp(22))
            addView(label("TU ESPACIO DE ESTUDIO", 10f, true).apply {
                letterSpacing = .17f; setTextColor(softAccent)
            })
            addView(label("Semestre ${semester.code}", 29f, true).apply {
                setTextColor(Color.WHITE); letterSpacing = -.03f; setPadding(0, dp(14), 0, dp(5))
            })
            addView(label(semester.career.ifBlank { "Todo en orden, a tu ritmo." }, 14f).apply {
                setTextColor(Color.WHITE); alpha = .75f; maxLines = 2
            })
            addView(View(this@MainActivity).apply {
                setBackgroundColor(Color.argb(42, 255, 255, 255))
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)).apply {
                setMargins(0, dp(20), 0, dp(18))
            })
            addView(horizontalRow().apply {
                listOf("${summary.pendingTasks}" to "TAREAS PENDIENTES", "${summary.upcomingExams}" to "EXÁMENES PRÓXIMOS").forEach { (value, caption) ->
                    addView(LinearLayout(this@MainActivity).apply {
                        orientation = LinearLayout.VERTICAL
                        addView(label(value, 25f, true).apply { setTextColor(Color.WHITE) })
                        addView(label(caption, 9f, true).apply {
                            letterSpacing = .08f; setTextColor(Color.WHITE); alpha = .64f
                        })
                    }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                }
            })
            addView(ProgressBar(this@MainActivity, null, android.R.attr.progressBarStyleHorizontal).apply {
                max = 100; this.progress = summary.progressPercent
                progressTintList = ColorStateList.valueOf(softAccent)
                progressBackgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(this@MainActivity, R.color.planner_hero_soft))
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(5)).apply {
                setMargins(0, dp(20), 0, dp(6))
            })
            addView(label("${summary.completedTasks} de ${summary.totalTasks} tareas completadas", 11f).apply {
                setTextColor(Color.WHITE); alpha = .68f
            })
        })
    }

    private fun showTimetable() {
        val semester = repository.currentSemester ?: return showSemesterSelector()
        screen = Screen.TIMETABLE
        configureToolbar("Horario · ${semester.code}", true)
        fab.visibility = View.GONE; bottomAction.visibility = View.GONE

        val activeSubjects = repository.subjects.filterNot { it.archived }
        val colors = activeSubjects.mapIndexed { index, subject -> subject.id to timetableColor(index) }.toMap()
        val items = activeSubjects.flatMap { subject ->
            subject.schedules.mapNotNull { schedule ->
                val start = parseMinutes(schedule.startTime)
                val end = parseMinutes(schedule.endTime)
                if (start == null || end == null || end <= start) null else TimetableItem(subject, schedule, start, end)
            }
        }

        val root = verticalContainer()
        root.addView(header("Horario semanal", "Todas las materias del semestre. Desliza horizontalmente para recorrer la semana."))
        if (items.isEmpty()) {
            root.addView(emptyState("No hay horarios", "Agrega días y horas al editar una materia."))
            return setScrollable(root)
        }

        root.addView(label("Materias", 13f, true).apply { setPadding(dp(8), 0, dp(8), dp(6)) })
        root.addView(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(horizontalRow().apply {
                activeSubjects.filter { subject -> items.any { it.subject.id == subject.id } }.forEach { subject ->
                    addView(horizontalRow().apply {
                        background = GradientDrawable().apply {
                            setColor(ContextCompat.getColor(this@MainActivity, R.color.planner_surface)); cornerRadius = dp(18).toFloat()
                            setStroke(dp(1), ContextCompat.getColor(this@MainActivity, R.color.planner_outline))
                        }
                        setPadding(dp(9), dp(6), dp(11), dp(6))
                        addView(View(this@MainActivity).apply {
                            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(colors.getValue(subject.id)) }
                        }, LinearLayout.LayoutParams(dp(12), dp(12)).apply { marginEnd = dp(6) })
                        addView(label(subject.name, 12f, true))
                    }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        setMargins(dp(4), 0, dp(4), dp(8))
                    })
                }
            })
        })

        val earliest = (items.minOf { it.start } / 30) * 30
        val latest = ((items.maxOf { it.end } + 29) / 30) * 30
        val slotCount = ((latest - earliest) / 30).coerceAtLeast(1)
        val slotHeight = dp(40)
        val dayWidth = dp(132)
        val headerHeight = dp(42)
        val days = listOf(
            "Lunes" to "LUN", "Martes" to "MAR", "Miércoles" to "MIÉ", "Jueves" to "JUE",
            "Viernes" to "VIE", "Sábado" to "SÁB", "Domingo" to "DOM"
        )

        val week = horizontalRow(Gravity.TOP)
        week.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(timetableHeader("HORA", dp(64), headerHeight))
            repeat(slotCount) { slot ->
                val minutes = earliest + slot * 30
                addView(TextView(this@MainActivity).apply {
                    text = timetableTime(minutes); textSize = 10f; gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                    setTextColor(ContextCompat.getColor(this@MainActivity, R.color.planner_on_surface_muted))
                    setPadding(0, dp(4), 0, 0)
                }, LinearLayout.LayoutParams(dp(64), slotHeight))
            }
        })

        days.forEach { (fullDay, shortDay) ->
            val dayItems = items.filter { it.schedule.day == fullDay }.sortedBy { it.start }
            val laneCount = assignTimetableLanes(dayItems)
            week.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                addView(timetableHeader(shortDay, dayWidth, headerHeight))
                addView(FrameLayout(this@MainActivity).apply {
                    repeat(slotCount) { slot ->
                        addView(View(this@MainActivity).apply {
                            background = GradientDrawable().apply {
                                setColor(ContextCompat.getColor(this@MainActivity, R.color.planner_surface))
                                setStroke(dp(1), ContextCompat.getColor(this@MainActivity, R.color.planner_outline))
                            }
                        }, FrameLayout.LayoutParams(dayWidth, slotHeight).apply { topMargin = slot * slotHeight })
                    }
                    dayItems.forEach { item ->
                        val top = ((item.start - earliest) / 30f * slotHeight).toInt()
                        val height = (((item.end - item.start) / 30f * slotHeight).toInt() - dp(4)).coerceAtLeast(dp(28))
                        val laneWidth = dayWidth / laneCount
                        addView(LinearLayout(this@MainActivity).apply {
                            orientation = LinearLayout.VERTICAL; setPadding(dp(6), dp(5), dp(4), dp(4))
                            background = GradientDrawable().apply {
                                setColor(colors.getValue(item.subject.id)); cornerRadius = dp(8).toFloat()
                                setStroke(dp(1), Color.argb(110, 255, 255, 255))
                            }
                            addView(TextView(this@MainActivity).apply {
                                text = item.subject.name; textSize = 11f; setTypeface(typeface, android.graphics.Typeface.BOLD)
                                setTextColor(Color.WHITE); maxLines = if (height >= dp(62)) 2 else 1
                                ellipsize = android.text.TextUtils.TruncateAt.END
                            })
                            if (height >= dp(62)) addView(TextView(this@MainActivity).apply {
                                text = "${item.schedule.startTime}–${item.schedule.endTime}${if (item.schedule.room.isBlank()) "" else " · ${item.schedule.room}"}"
                                textSize = 9f; setTextColor(Color.WHITE); alpha = .9f; maxLines = 2
                            })
                        }, FrameLayout.LayoutParams(laneWidth - dp(4), height).apply {
                            leftMargin = item.lane * laneWidth + dp(2); topMargin = top + dp(2)
                        })
                    }
                }, LinearLayout.LayoutParams(dayWidth, slotCount * slotHeight))
            })
        }
        root.addView(HorizontalScrollView(this).apply { isFillViewport = false; addView(week) })
        setScrollable(root)
    }

    private fun timetableHeader(text: String, width: Int, height: Int) = TextView(this).apply {
        this.text = text; textSize = 11f; gravity = Gravity.CENTER; setTypeface(typeface, android.graphics.Typeface.BOLD)
        setTextColor(Color.WHITE); setBackgroundColor(ContextCompat.getColor(this@MainActivity, R.color.planner_toolbar))
        layoutParams = LinearLayout.LayoutParams(width, height)
    }

    private fun assignTimetableLanes(items: List<TimetableItem>): Int {
        val laneEnds = mutableListOf<Int>()
        items.forEach { item ->
            val available = laneEnds.indexOfFirst { it <= item.start }
            item.lane = if (available >= 0) available else laneEnds.size.also { laneEnds += 0 }
            laneEnds[item.lane] = item.end
        }
        return laneEnds.size.coerceAtLeast(1)
    }

    private fun timetableColor(index: Int): Int = ColorUtils.HSLToColor(
        floatArrayOf((214f + index * 137.508f) % 360f, .47f, .33f)
    )

    private fun parseMinutes(value: String): Int? {
        val parts = value.split(":")
        val hour = parts.getOrNull(0)?.toIntOrNull() ?: return null
        val minute = parts.getOrNull(1)?.toIntOrNull() ?: return null
        if (hour !in 0..23 || minute !in 0..59) return null
        return hour * 60 + minute
    }

    private fun timetableTime(minutes: Int) = String.format(Locale.getDefault(), "%02d:%02d", minutes / 60, minutes % 60)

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
            .sortedWith(compareBy<Pair<Subject, PlannerTask>> { it.second.completed }.thenBy { it.second.dueAt })
        val semesterTasks = repository.currentSemester?.subjects.orEmpty().flatMap { it.tasks }
        val completedCount = semesterTasks.count { it.completed }
        val pendingCount = tasks.count { !it.second.completed }
        val root = verticalContainer()
        root.addView(header("Centralizador de tareas", "Las pendientes aparecen primero por fecha de entrega; las completadas quedan al final."))
        root.addView(cardView().apply {
            isClickable = false; isFocusable = false
            addView(horizontalRow().apply {
                addView(LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(14), dp(12), dp(14))
                    addView(label("Completadas este semestre", 14f, true).apply { alpha = .72f })
                    addView(label("$completedCount de ${semesterTasks.size}", 25f, true).apply {
                        setTextColor(themeColor(androidx.appcompat.R.attr.colorPrimary))
                    })
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(label("$pendingCount pendientes", 12f, true).apply {
                    setPadding(dp(8), dp(22), dp(18), dp(18)); alpha = .68f
                })
            })
        }, marginParams())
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
            if (task.imageUri.isNotBlank()) addView(taskThumbnail(task), LinearLayout.LayoutParams(dp(72), dp(72)).apply {
                setMargins(0, dp(8), dp(10), dp(8))
            })
        })
    }

    private fun showAllExams() {
        screen = Screen.ALL_EXAMS
        examWeekScrollViews.clear()
        currentSubjectId = null
        configureToolbar("Exámenes próximos", true)
        fab.visibility = View.GONE; bottomAction.visibility = View.GONE
        val now = System.currentTimeMillis()
        val exams = repository.subjects.filterNot { it.archived }
            .flatMap { subject -> subject.exams.map { subject to it } }
            .filter { it.second.dateTime >= now }
            .sortedBy { it.second.dateTime }
        val root = verticalContainer()
        root.addView(header("Rol de exámenes", "Próximos exámenes agrupados por semana y día. Los pasados y sus notas siguen en el resumen de cada materia."))
        if (exams.isEmpty()) root.addView(emptyState("Sin exámenes próximos", "Los próximos exámenes de tus materias aparecerán aquí."))
        val dayNameFormat = SimpleDateFormat("EEE dd/MM", Locale.forLanguageTag("es"))
        val hourFormat = SimpleDateFormat("HH:mm", Locale.getDefault())
        exams.groupBy { examWeekStart(it.second.dateTime) }.forEach { (weekStart, weeklyExams) ->
            val weekEnd = Calendar.getInstance().apply { timeInMillis = weekStart; add(Calendar.DAY_OF_YEAR, 6) }.timeInMillis
            root.addView(label("Semana del ${dateFormat.format(Date(weekStart))} al ${dateFormat.format(Date(weekEnd))}", 18f, true).apply {
                setPadding(dp(8), dp(18), dp(8), dp(6))
            })
            val byDay = weeklyExams.groupBy { examDayStart(it.second.dateTime) }
            val weekScroller = HorizontalScrollView(this).apply {
                isHorizontalScrollBarEnabled = false
                addView(horizontalRow(Gravity.TOP).apply {
                    repeat(7) { offset ->
                        val dayStart = Calendar.getInstance().apply {
                            timeInMillis = weekStart; add(Calendar.DAY_OF_YEAR, offset)
                        }.timeInMillis
                        val dailyExams = byDay[dayStart].orEmpty()
                        addView(cardView().apply {
                            isClickable = false; isFocusable = false
                            addView(LinearLayout(this@MainActivity).apply {
                                orientation = LinearLayout.VERTICAL
                                setPadding(dp(9), dp(12), dp(9), dp(12))
                                addView(label(dayNameFormat.format(Date(dayStart)).replaceFirstChar { it.uppercase() }, 13f, true).apply {
                                    setTextColor(themeColor(androidx.appcompat.R.attr.colorPrimary))
                                })
                                if (dailyExams.isEmpty()) addView(label("Sin examen", 11f).apply {
                                    alpha = .55f; setPadding(0, dp(16), 0, dp(4))
                                })
                                dailyExams.forEach { (subject, exam) ->
                                    addView(cardView().apply {
                                        setOnClickListener {
                                            currentSubjectId = subject.id
                                            showExamDialog(exam, exam.dateTime)
                                        }
                                        addView(LinearLayout(this@MainActivity).apply {
                                            orientation = LinearLayout.VERTICAL
                                            setPadding(dp(9), dp(9), dp(9), dp(9))
                                            addView(label(hourFormat.format(Date(exam.dateTime)), 13f, true).apply {
                                                setTextColor(themeColor(androidx.appcompat.R.attr.colorPrimary))
                                            })
                                            addView(label(exam.name, 13f, true).apply { maxLines = 2 })
                                            addView(label(subject.name, 11f).apply { alpha = .72f; maxLines = 2 })
                                        })
                                    }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                                        setMargins(0, dp(7), 0, 0)
                                    })
                                }
                            })
                        }, LinearLayout.LayoutParams(dp(144), ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                            setMargins(dp(4), dp(2), dp(4), dp(8))
                        })
                    }
                })
                if (weekStart == examWeekStart(now)) {
                    val today = Calendar.getInstance().get(Calendar.DAY_OF_WEEK)
                    post { scrollTo(dp(152) * (((today + 5) % 7) - 1).coerceAtLeast(0), 0) }
                }
            }
            examWeekScrollViews += weekScroller
            root.addView(weekScroller)
        }
        setScrollable(root)
    }

    private fun examDayStart(dateTime: Long): Long = Calendar.getInstance().apply {
        timeInMillis = dateTime
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    private fun examWeekStart(dateTime: Long): Long = Calendar.getInstance().apply {
        timeInMillis = examDayStart(dateTime)
        add(Calendar.DAY_OF_YEAR, -((get(Calendar.DAY_OF_WEEK) + 5) % 7))
    }.timeInMillis

    private fun subjectGrid(subjects: List<Subject>): GridLayout = GridLayout(this).apply {
        columnCount = 2
        alignmentMode = GridLayout.ALIGN_BOUNDS
        subjects.forEachIndexed { index, subject ->
            val hasImage = subject.backgroundImageUri.isNotBlank()
            val foreground = if (hasImage) Color.WHITE else themeColor(com.google.android.material.R.attr.colorOnSurface)
            val card = cardView().apply {
                setCardBackgroundColor(themeColor(com.google.android.material.R.attr.colorSurface))
                setOnClickListener { showSubject(subject.id) }
                addView(FrameLayout(this@MainActivity).apply {
                    if (hasImage) {
                        addView(ImageView(this@MainActivity).apply {
                            scaleType = ImageView.ScaleType.CENTER_CROP
                            runCatching { setImageURI(Uri.parse(subject.backgroundImageUri)) }
                        }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                        addView(View(this@MainActivity).apply { setBackgroundColor(Color.argb(172, 8, 13, 20)) },
                            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                    }
                    addView(LinearLayout(this@MainActivity).apply {
                        orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(16), dp(14), dp(14))
                        addView(label("MATERIA  ${String.format(Locale.getDefault(), "%02d", index + 1)}", 10f, true).apply {
                            letterSpacing = .12f
                            setTextColor(if (hasImage) Color.WHITE else themeColor(androidx.appcompat.R.attr.colorPrimary))
                            alpha = if (hasImage) .85f else 1f
                        })
                        addView(label(subject.name, 18f, true).apply {
                            setTextColor(foreground); maxLines = 2; setPadding(0, dp(14), 0, dp(3))
                        })
                        addView(label(subject.title.ifBlank { "Sin título" }, 12f).apply {
                            alpha = .76f; setTextColor(foreground); maxLines = 1
                        })
                        val next = subject.schedules.firstOrNull()
                        if (next != null) addView(label("${next.day}  ·  ${next.startTime}", 11f).apply {
                            setPadding(0, dp(12), 0, 0); setTextColor(foreground); alpha = .72f; maxLines = 1
                        })
                    })
                }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(150)))
            }
            val params = GridLayout.LayoutParams().apply {
                width = 0; height = dp(150)
                columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                setMargins(dp(3), dp(4), dp(3), dp(4))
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
        val featured = number == "01"
        val foreground = if (featured) Color.WHITE else themeColor(com.google.android.material.R.attr.colorOnSurface)
        val card = cardView().apply {
            if (featured) {
                setCardBackgroundColor(ContextCompat.getColor(this@MainActivity, R.color.planner_hero))
                strokeWidth = 0
            }
            setOnClickListener { click() }
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(17), dp(18), dp(14), dp(16))
                addView(horizontalRow().apply {
                    addView(label(number, 11f, true).apply {
                        letterSpacing = .12f
                        setTextColor(if (featured) ColorUtils.blendARGB(themeColor(androidx.appcompat.R.attr.colorPrimary), Color.WHITE, .48f) else themeColor(androidx.appcompat.R.attr.colorPrimary))
                    })
                    addView(View(this@MainActivity), LinearLayout.LayoutParams(0, dp(1), 1f))
                    addView(label("↗", 15f).apply { setTextColor(foreground); alpha = .62f })
                })
                addView(label(title, 20f, true).apply { setTextColor(foreground); setPadding(0, dp(18), 0, dp(5)) })
                addView(label(subtitle, 12f).apply { setTextColor(foreground); alpha = .72f; maxLines = 2 })
            })
        }
        addView(card, GridLayout.LayoutParams().apply {
            width = 0; height = 0
            columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f); rowSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
            setMargins(dp(3), dp(3), dp(3), dp(3))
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
                        setTextColor(themeColor(androidx.appcompat.R.attr.colorPrimary)); alpha = .9f
                    })
                    addView(label(entry.title, 18f, true).apply { setPadding(0, dp(5), 0, dp(3)) })
                    val details = buildList {
                        if (entry.author.isNotBlank()) add(entry.author)
                        if (entry.publicationDate > 0) add(dateFormat.format(Date(entry.publicationDate)))
                    }.joinToString(" · ")
                    if (details.isNotBlank()) addView(label(details, 13f).apply { alpha = .72f })
                    if (entry.link.isNotBlank()) addView(label("Abrir enlace  ↗", 13f, true).apply {
                        setTextColor(themeColor(androidx.appcompat.R.attr.colorPrimary))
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
                    }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                    if (task.imageUri.isNotBlank()) addView(taskThumbnail(task), LinearLayout.LayoutParams(dp(72), dp(72)).apply {
                        setMargins(0, dp(8), dp(10), dp(8))
                    })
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
                if (status == "PASADO" && exam.grade.isNotBlank()) addView(label("Nota: ${exam.grade}", 13f, true).apply {
                    setPadding(0, dp(4), 0, 0)
                })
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
            text = if (taskImageUri.isBlank()) "Seleccionar imagen (opcional)" else "Cambiar imagen"
            setOnClickListener { activeImageButton = this; taskImagePicker.launch(arrayOf("image/*")) }
        }
        val imagePreview = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            adjustViewBounds = false
            visibility = if (taskImageUri.isBlank()) View.GONE else View.VISIBLE
            if (taskImageUri.isNotBlank()) runCatching { setImageURI(Uri.parse(taskImageUri)) }
            setOnClickListener {
                if (taskImageUri.isNotBlank()) showTaskImage(
                    taskImageUri,
                    name.editText?.text?.toString()?.trim().orEmpty().ifBlank { "Imagen adjunta" }
                )
            }
        }
        val removeImageButton = MaterialButton(this).apply {
            text = "Quitar imagen"
            isEnabled = taskImageUri.isNotBlank()
            setOnClickListener {
                taskImageUri = ""
                imagePreview.setImageDrawable(null)
                imagePreview.visibility = View.GONE
                imageButton.text = "Seleccionar imagen (opcional)"
                isEnabled = false
            }
        }
        activeImageButton = imageButton
        activeTaskImagePreview = imagePreview
        activeTaskRemoveButton = removeImageButton
        layout.addView(name); layout.addView(description)
        layout.addView(imagePreview, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(190)).apply {
            setMargins(0, dp(8), 0, dp(8))
        })
        layout.addView(dueButton); layout.addView(imageButton); layout.addView(removeImageButton)
        if (existing != null) layout.addView(label("Creada: ${dateTimeFormat.format(Date(existing.createdAt))}", 12f).apply { alpha = .7f })
        val builder = MaterialAlertDialogBuilder(this).setTitle(if (existing == null) "Nueva tarea" else "Editar tarea")
            .setView(scrollDialog(layout)).setNegativeButton("Cancelar", null)
        if (existing != null) builder.setNeutralButton("Eliminar") { _, _ -> confirmDelete("tarea") {
            currentSubject()?.tasks?.removeAll { it.id == existing.id }; repository.save()
            if (returnScreen == Screen.ALL_TASKS) showAllTasks() else showTasks()
        } }
        builder.setPositiveButton("Guardar") { _, _ ->
            val value = name.editText?.text?.toString()?.trim().orEmpty()
            if (value.isBlank()) toast("El nombre es obligatorio") else {
                val task = existing ?: PlannerTask(name = value, dueAt = due)
                task.name = value; task.description = description.editText?.text?.toString()?.trim().orEmpty()
                task.imageUri = taskImageUri; task.dueAt = due
                if (existing == null) currentSubject()?.tasks?.add(task)
                repository.save(); if (returnScreen == Screen.ALL_TASKS) showAllTasks() else showTasks()
            }
        }
        val dialog = builder.show()
        dialog.setOnDismissListener {
            activeImageButton = null
            activeTaskImagePreview = null
            activeTaskRemoveButton = null
        }
    }

    private fun taskThumbnail(task: PlannerTask) = ImageView(this).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        contentDescription = "Ver imagen adjunta de ${task.name}"
        runCatching { setImageURI(Uri.parse(task.imageUri)) }
        setOnClickListener { showTaskImage(task.imageUri, task.name) }
    }

    private fun showTaskImage(uriString: String, title: String) {
        if (uriString.isBlank()) return
        val image = ImageView(this).apply {
            adjustViewBounds = true
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = title
        }
        val loaded = runCatching { image.setImageURI(Uri.parse(uriString)) }.isSuccess
        if (!loaded) {
            toast("No se pudo abrir la imagen adjunta")
            return
        }
        val frame = FrameLayout(this).apply {
            setPadding(dp(16), dp(8), dp(16), dp(8))
            addView(image, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                gravity = Gravity.CENTER
            })
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(title)
            .setView(scrollDialog(frame))
            .setPositiveButton("Cerrar", null)
            .show()
    }

    private fun showExamDialog(existing: Exam?, initialDate: Long) {
        val returnScreen = screen
        val subject = currentSubject() ?: return
        val layout = dialogLayout(); val name = input("Nombre del examen", existing?.name ?: "")
        val description = input("Descripción (opcional)", existing?.description ?: "", multiline = true)
        val topicNames = listOf("Sin tema") + subject.topics.map { it.name }
        val selectedTopicName = subject.topics.firstOrNull { it.id == existing?.topicId }?.name ?: "Sin tema"
        val topic = spinner(topicNames, selectedTopicName)
        val grade = input("Nota obtenida (opcional)", existing?.grade ?: "")
        var date = existing?.dateTime ?: initialDate
        val dateButton = MaterialButton(this).apply { text = dateTimeFormat.format(Date(date)) }
        fun updateGradeVisibility() {
            grade.visibility = if (date < System.currentTimeMillis()) View.VISIBLE else View.GONE
        }
        dateButton.setOnClickListener { pickDateTime(date) {
            date = it
            dateButton.text = dateTimeFormat.format(Date(date))
            updateGradeVisibility()
        } }
        layout.addView(name); layout.addView(description); layout.addView(fieldCaption("Tema (opcional)")); layout.addView(topic); layout.addView(dateButton); layout.addView(grade)
        updateGradeVisibility()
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
                exam.grade = if (date < System.currentTimeMillis()) grade.editText?.text?.toString()?.trim().orEmpty() else ""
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
        pendingPhotoSubjectId = currentSubjectId
        photoMetadataPending = false
        pendingPhotoUri?.let { takePhoto.launch(it) }
    }

    private fun capturedPhotoExists(uri: Uri): Boolean = runCatching {
        contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize > 0L } == true
    }.getOrDefault(false)

    private fun showPhotoMetadataDialog(uri: Uri) {
        val subject = repository.subject(pendingPhotoSubjectId) ?: currentSubject() ?: return
        currentSubjectId = subject.id
        photoMetadataPending = true
        val layout = dialogLayout(); val defaultName = "Foto ${dateTimeFormat.format(Date())}"
        val name = input("Nombre (opcional)", "")
        val topicNames = listOf("Sin tema") + subject.topics.map { it.name }
        val topic = spinner(topicNames, "Sin tema")
        layout.addView(name); layout.addView(fieldCaption("Tema (opcional)")); layout.addView(topic)
        val dialog = MaterialAlertDialogBuilder(this).setTitle("Guardar foto").setView(layout)
            .setNegativeButton("Descartar") { _, _ ->
                photoMetadataPending = false
                pendingPhotoUri = null
                pendingPhotoSubjectId = null
            }.setPositiveButton("Guardar") { _, _ ->
                val photo = GalleryPhoto(uri = uri.toString(), name = name.editText?.text?.toString()?.trim().orEmpty().ifBlank { defaultName })
                photo.topicId = if (topic.selectedItemPosition == 0) "" else subject.topics[topic.selectedItemPosition - 1].id
                subject.photos += photo; repository.save()
                photoMetadataPending = false; pendingPhotoUri = null; pendingPhotoSubjectId = null
                showPhotos()
            }.show()
        dialog.setOnDismissListener {
            if (pendingPhotoUri == uri) {
                photoMetadataPending = false
                pendingPhotoUri = null
                pendingPhotoSubjectId = null
            }
        }
    }

    private fun showPhotoDetails(photo: GalleryPhoto) {
        val subject = currentSubject() ?: return
        val layout = dialogLayout().apply {
            addView(ImageView(this@MainActivity).apply {
                setImageURI(Uri.parse(photo.uri)); adjustViewBounds = true; maxHeight = dp(420)
                contentDescription = "Abrir ${photo.name} en el visor de imágenes"
                setOnClickListener { openPhotoInViewer(photo) }
            })
            addView(MaterialButton(this@MainActivity).apply {
                text = "Abrir en visor de imágenes / zoom"
                setOnClickListener { openPhotoInViewer(photo) }
            })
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

    private fun openPhotoInViewer(photo: GalleryPhoto) {
        val uri = Uri.parse(photo.uri)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "image/jpeg")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            clipData = ClipData.newUri(contentResolver, photo.name, uri)
        }
        runCatching { startActivity(Intent.createChooser(intent, "Abrir foto con…")) }
            .onFailure { toast("No hay un visor de imágenes disponible") }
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
        val appearance = getSharedPreferences("planner_appearance", Context.MODE_PRIVATE)
        var morningHour = prefs.getInt("morning_hour", 8); var morningMinute = prefs.getInt("morning_minute", 0)
        var nightHour = prefs.getInt("night_hour", 20); var nightMinute = prefs.getInt("night_minute", 0)
        val layout = dialogLayout()
        val modes = listOf("Sistema", "Claro", "Oscuro")
        val modeValues = listOf(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM, AppCompatDelegate.MODE_NIGHT_NO, AppCompatDelegate.MODE_NIGHT_YES)
        val selectedMode = modeValues.indexOf(appearance.getInt("night_mode", AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM)).coerceAtLeast(0)
        var chosenMode = selectedMode
        val modeButtons = mutableListOf<MaterialButton>()
        fun refreshModeButtons() {
            modeButtons.forEachIndexed { index, button ->
                val chosen = index == chosenMode
                button.backgroundTintList = ColorStateList.valueOf(themeColor(if (chosen) com.google.android.material.R.attr.colorPrimaryContainer else com.google.android.material.R.attr.colorSurface))
                button.setTextColor(themeColor(if (chosen) com.google.android.material.R.attr.colorOnPrimaryContainer else com.google.android.material.R.attr.colorOnSurface))
                button.strokeColor = ColorStateList.valueOf(themeColor(if (chosen) androidx.appcompat.R.attr.colorPrimary else com.google.android.material.R.attr.colorOutlineVariant))
                button.strokeWidth = dp(1)
            }
        }
        val accents = listOf("Azul pizarra", "Salvia", "Violeta suave")
        val selectedAccent = appearance.getInt("accent", 0).coerceIn(0, 2)
        var chosenAccent = selectedAccent
        val accentCards = mutableListOf<MaterialCardView>()
        fun refreshAccentCards() {
            accentCards.forEachIndexed { index, card ->
                card.strokeColor = themeColor(if (index == chosenAccent) androidx.appcompat.R.attr.colorPrimary else com.google.android.material.R.attr.colorOutlineVariant)
                card.strokeWidth = dp(if (index == chosenAccent) 2 else 1)
            }
        }
        layout.addView(label("APARIENCIA", 11f, true).apply {
            letterSpacing = .15f; setTextColor(themeColor(androidx.appcompat.R.attr.colorPrimary))
        })
        layout.addView(fieldCaption("Modo de pantalla"))
        layout.addView(horizontalRow().apply {
            modes.forEachIndexed { index, caption ->
                addView(MaterialButton(this@MainActivity).apply {
                    text = caption; textSize = 11f; isAllCaps = false
                    minWidth = 0; cornerRadius = dp(14)
                    setPadding(dp(3), dp(4), dp(3), dp(4))
                    setOnClickListener { chosenMode = index; refreshModeButtons() }
                    modeButtons += this
                }, LinearLayout.LayoutParams(0, dp(46), 1f).apply { setMargins(dp(2), 0, dp(2), 0) })
            }
        })
        refreshModeButtons()
        layout.addView(fieldCaption("Color de acento"))
        layout.addView(horizontalRow(Gravity.TOP).apply {
            val swatches = intArrayOf(R.color.planner_primary, R.color.planner_sage, R.color.planner_violet)
            accents.forEachIndexed { index, caption ->
                addView(cardView().apply {
                    setOnClickListener { chosenAccent = index; refreshAccentCards() }
                    addView(LinearLayout(this@MainActivity).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(dp(10), dp(10), dp(6), dp(8))
                        addView(View(this@MainActivity).apply {
                            background = GradientDrawable().apply {
                                shape = GradientDrawable.OVAL
                                setColor(ContextCompat.getColor(this@MainActivity, swatches[index]))
                            }
                        }, LinearLayout.LayoutParams(dp(16), dp(16)))
                        addView(label(caption, 11f, true).apply {
                            maxLines = 2; setPadding(0, dp(7), 0, 0)
                        })
                    })
                    accentCards += this
                }, LinearLayout.LayoutParams(0, dp(75), 1f).apply { setMargins(dp(2), dp(4), dp(2), 0) })
            }
        })
        refreshAccentCards()
        layout.addView(label("Tres tonos sobrios para concentrarte en lo importante.", 13f).apply {
            alpha = .7f; setPadding(0, dp(4), 0, dp(22))
        })
        layout.addView(label("Resumen diario de tareas", 16f, true))
        layout.addView(label("Recibirás la cantidad de tareas pendientes cada mañana y noche.", 13f).apply { alpha = .72f })
        val morning = MaterialButton(this).apply { text = "Mañana: ${timeText(morningHour, morningMinute)}" }
        val night = MaterialButton(this).apply { text = "Noche: ${timeText(nightHour, nightMinute)}" }
        morning.setOnClickListener { pickTime(morningHour, morningMinute) { h, m -> morningHour = h; morningMinute = m; morning.text = "Mañana: ${timeText(h, m)}" } }
        night.setOnClickListener { pickTime(nightHour, nightMinute) { h, m -> nightHour = h; nightMinute = m; night.text = "Noche: ${timeText(h, m)}" } }
        layout.addView(morning); layout.addView(night)
        layout.addView(label("Los exámenes se notifican automáticamente 7 días y 1 día antes.", 13f).apply { setPadding(0, dp(14), 0, 0); alpha = .72f })
        MaterialAlertDialogBuilder(this).setTitle("Ajustes").setView(scrollDialog(layout)).setNegativeButton("Cancelar", null)
            .setPositiveButton("Guardar") { _, _ ->
                prefs.edit().putInt("morning_hour", morningHour).putInt("morning_minute", morningMinute)
                    .putInt("night_hour", nightHour).putInt("night_minute", nightMinute).apply()
                NotificationScheduler.scheduleDaily(this)
                val newMode = modeValues[chosenMode]
                val newAccent = chosenAccent
                val appearanceChanged = newMode != modeValues[selectedMode] || newAccent != selectedAccent
                appearance.edit().putInt("night_mode", newMode).putInt("accent", newAccent).apply()
                runCatching { StudySpaceWidgetProvider.updateAll(this) }
                if (appearanceChanged) {
                    AppCompatDelegate.setDefaultNightMode(newMode)
                    recreate()
                } else toast("Ajustes guardados")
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
        orientation = LinearLayout.VERTICAL
        val inset = if (padding == 10) 16 else padding
        setPadding(dp(inset), dp(10), dp(inset), dp(104))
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
        typeface = android.graphics.Typeface.create(if (bold) "sans-serif-medium" else "sans-serif", android.graphics.Typeface.NORMAL)
        includeFontPadding = false
        setTextColor(com.google.android.material.color.MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurface))
    }

    private fun fieldCaption(text: String) = label(text, 13f, true).apply { setPadding(0, dp(10), 0, 0) }

    private fun header(title: String, subtitle: String) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(4), dp(18), dp(4), dp(20))
        addView(label(title, 27f, true).apply { letterSpacing = -.025f })
        if (subtitle.isNotBlank()) addView(label(subtitle, 13f).apply {
            setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurfaceVariant))
            setPadding(0, dp(5), 0, 0)
        })
    }

    private fun emptyState(title: String, subtitle: String) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
        setPadding(dp(28), dp(54), dp(28), dp(54))
        background = GradientDrawable().apply {
            setColor(themeColor(com.google.android.material.R.attr.colorSurface))
            cornerRadius = dp(24).toFloat()
            setStroke(dp(1), themeColor(com.google.android.material.R.attr.colorOutlineVariant))
        }
        addView(label("✦", 22f, true).apply {
            gravity = Gravity.CENTER
            setTextColor(themeColor(androidx.appcompat.R.attr.colorPrimary))
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(themeColor(com.google.android.material.R.attr.colorPrimaryContainer))
            }
        }, LinearLayout.LayoutParams(dp(52), dp(52)))
        addView(label(title, 19f, true).apply { gravity = Gravity.CENTER; setPadding(0, dp(18), 0, dp(5)) })
        addView(label(subtitle, 13f).apply { gravity = Gravity.CENTER; alpha = .72f })
    }

    private fun cardView() = MaterialCardView(this).apply {
        radius = dp(22).toFloat(); cardElevation = 0f; strokeWidth = dp(1)
        setCardBackgroundColor(themeColor(com.google.android.material.R.attr.colorSurface))
        strokeColor = themeColor(com.google.android.material.R.attr.colorOutlineVariant)
        isClickable = true; isFocusable = true
    }

    private fun marginParams() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
        setMargins(dp(2), dp(5), dp(2), dp(5))
    }

    private fun themeColor(attribute: Int): Int = com.google.android.material.color.MaterialColors.getColor(content, attribute)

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
