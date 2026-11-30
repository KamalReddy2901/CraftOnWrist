package com.craftonwrist

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.runtime.mutableIntStateOf
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.EdgeButton
import androidx.wear.compose.material3.EdgeButtonSize
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.ScalingLazyListScope
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.ColorScheme
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.TimePicker
import androidx.wear.compose.material3.TimePickerType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

private val dayFormat = DateTimeFormatter.ofPattern("EEE, d MMM uuuu", Locale.ENGLISH)
private val weekdayFormat = DateTimeFormatter.ofPattern("EEE d\u00A0MMM", Locale.ENGLISH)
private val shortDayFormat = DateTimeFormatter.ofPattern("d\u00A0MMM", Locale.ENGLISH)
private val shortYearFormat = DateTimeFormatter.ofPattern("d\u00A0MMM\u00A0yy", Locale.ENGLISH)
private val syncFormat = DateTimeFormatter.ofPattern("d MMM · HH:mm 'IST'", Locale.ENGLISH).withZone(craftZone)

class MainActivity : ComponentActivity() {
    private val route = mutableStateOf("home")
    private var taskBackRoute = "home"
    private val today = mutableStateOf(LocalDate.now(craftZone))
    private val notificationsReady = mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        openIntentRoute(intent)
        setContent { WristScreens() }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        openIntentRoute(intent)
    }

    override fun onResume() {
        super.onResume()
        today.value = LocalDate.now(craftZone)
        notificationsReady.value = reminderNotificationsEnabled(this)
        lifecycleScope.launch {
            val imported = if (BuildConfig.DEBUG) importConnection() else false
            if (!imported) craftStore.refresh()
            if (craftStore.state.value.connected) activateSchedules()
        }
    }

    private suspend fun importConnection(): Boolean {
        val staged = filesDir.resolve("craft-connection.import")
        return try {
            val credentials = withContext(Dispatchers.IO) {
                if (!staged.exists()) return@withContext null
                try { JSONObject(staged.readText()) } finally { staged.delete() }
            } ?: return false
            craftStore.configure(credentials.getString("url"), credentials.optString("token"))
            true
        } catch (_: Exception) {
            Toast.makeText(this, "Couldn’t import the Craft connection", Toast.LENGTH_LONG).show()
            false
        }
    }

    private fun activateSchedules() {
        scheduleSync(this)
        scheduleReminders(this)
        checkReminders(this)
    }

    private fun openIntentRoute(intent: Intent) {
        val destination = intent.getStringExtra("screen").orEmpty()
        route.value = when {
            destination.startsWith("task/") && destination.substringAfter('/').isNotBlank() -> {
                taskBackRoute = "deadlines"
                destination
            }
            destination == "priority" || destination == "deadlines" -> destination
            else -> "home"
        }
    }

    private fun openLink(url: String) {
        val publicLink = Uri.parse(url)
        if (publicLink.scheme !in listOf("https", "http")) {
            if (publicLink.scheme == "block") {
                openLink("https://s.craft.me/fMrdlAAjLKehxP")
            }
            return
        }
        try {
            startActivity(Intent(Intent.ACTION_VIEW, publicLink).addCategory(Intent.CATEGORY_BROWSABLE))
        } catch (_: ActivityNotFoundException) {
            getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Task link", url))
            Toast.makeText(this, "Link copied", Toast.LENGTH_SHORT).show()
        }
    }

    @Composable
    private fun WristScreens() {
        val sync by craftStore.state.collectAsState()
        val scope = rememberCoroutineScope()
        val displayPreferences = remember { getSharedPreferences("display", MODE_PRIVATE) }
        var showCompleted by remember { mutableStateOf(displayPreferences.getBoolean("completed", false)) }
        var demo by rememberSaveable { mutableStateOf(false) }
        var demoTasks by remember { mutableStateOf(sample.reorderable()) }
        var prefs by remember { mutableStateOf(ReminderSettings.load(this)) }
        var formError by remember { mutableStateOf<String?>(null) }
        var pendingMove by remember { mutableStateOf<TaskEdit.Move?>(null) }
        var dragInProgress by remember { mutableStateOf(false) }
        var editInFlight by remember { mutableStateOf(false) }
        var completionFlash by remember { mutableIntStateOf(0) }
        var connectUrl by remember { mutableStateOf("") }
        var connectToken by remember { mutableStateOf("") }
        val haptics = LocalHapticFeedback.current
        val sampleActive = demo && !sync.connected && sync.snapshot == null
        val editable = (sync.connected && sync.snapshot != null) || sampleActive
        val editingEnabled = editable && !sync.busy && !editInFlight
        val askPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
            notificationsReady.value = reminderNotificationsEnabled(this)
            if (it) {
                scheduleReminders(this)
                checkReminders(this)
            }
        }
        val tasks = sync.snapshot?.tasks ?: if (sampleActive) demoTasks else null
        val screen = route.value
        var recentCompletions by remember(screen) { mutableStateOf(emptySet<String>()) }
        val listPositions = rememberSaveableStateHolder()
        DisposableEffect(screen) {
            if (screen == "connect") window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            onDispose { if (screen == "connect") window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
        }
        fun openTask(task: Task) {
            taskBackRoute = route.value
            route.value = "task/${task.id}"
        }
        fun submit(change: TaskEdit) {
            if (sampleActive) {
                // The demo edits its sample list in memory so every interaction can be tried before connecting.
                (change as? TaskEdit.SetCompleted)?.takeIf { it.completed }?.let {
                    recentCompletions += it.taskId
                    completionFlash++
                    haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                }
                demoTasks = demoTasks.apply(change)
                return
            }
            if (!editingEnabled || editInFlight) return
            editInFlight = true
            pendingMove = change as? TaskEdit.Move
            val completion = change as? TaskEdit.SetCompleted
            if (completion?.completed == true) recentCompletions += completion.taskId
            scope.launch {
                var confirmed = false
                try {
                    val error = craftStore.edit(change)
                    if (error != null) {
                        haptics.performHapticFeedback(HapticFeedbackType.Reject)
                        Toast.makeText(this@MainActivity, error, Toast.LENGTH_LONG).show()
                    } else {
                        confirmed = true
                        if (completion?.completed == true) {
                            completionFlash++
                            haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                        }
                        checkReminders(this@MainActivity)
                    }
                } finally {
                    if (completion != null && (!confirmed || !completion.completed)) {
                        recentCompletions -= completion.taskId
                    }
                    pendingMove = null
                    editInFlight = false
                }
            }
        }
        fun saveSettings(settings: ReminderSettings) {
            prefs = settings
            settings.save(this)
            if (sync.connected) activateSchedules()
        }
        BackHandler(screen != "home") {
            if (!dragInProgress) {
                route.value = when {
                    screen == "reminder-time" -> "settings"
                    screen.startsWith("task/") -> taskBackRoute
                    else -> "home"
                }
            }
        }
        MaterialTheme(colorScheme = ColorScheme(background = Tone.black, surfaceContainer = Tone.surface,
            onBackground = Tone.ink, onSurface = Tone.ink, primary = Tone.ink, onPrimary = Tone.black,
            error = Tone.signal, onSurfaceVariant = Tone.muted)) {
            AppScaffold(containerColor = Tone.black) {
                AnimatedContent(targetState = screen, transitionSpec = {
                    if (initialState == "connect" || targetState == "connect") {
                        EnterTransition.None togetherWith ExitTransition.None
                    } else {
                        fadeIn(tween(Motion.SCREEN, easing = Motion.ease)) togetherWith
                            fadeOut(tween(Motion.STANDARD, easing = Motion.ease))
                    }
                }, label = "Watch navigation") { screen ->
                    listPositions.SaveableStateProvider(screen) {
                        if (screen == "reminder-time") {
                            TimePicker(
                                initialTime = LocalTime.of(prefs.hour, prefs.minute),
                                onTimePicked = { time ->
                                    saveSettings(prefs.copy(hour = time.hour, minute = time.minute))
                                    route.value = "settings"
                                },
                                timePickerType = TimePickerType.HoursMinutes24H,
                                modifier = Modifier.fillMaxSize(),
                            )
                            return@SaveableStateProvider
                        }
                        val groups = when {
                            screen == "all" -> tasks?.sections.orEmpty()
                            screen == "priority" -> listOfNotNull(tasks?.priority)
                            screen.startsWith("section/") -> tasks?.sections.orEmpty().filter { it.id == screen.substringAfter('/') }
                            else -> emptyList()
                        }
                        val drag = remember { WatchDrag() }
                        val rows = if (editable) {
                            groups.flatMap { section ->
                                val candidates = section.visibleTasks(showCompleted, recentCompletions).filter(Task::canReorder)
                                if (candidates.size < 2) emptyList() else candidates.map { task ->
                                    DraggableTask(task, section.id, Tone.ink, section.taskMetadata(task, today.value))
                                }
                            }.associateBy { it.task.id }
                        } else emptyMap()
                        val activeScreen = screen == route.value
                        if (activeScreen) SideEffect { dragInProgress = drag.lift != null }
                        fun isChecked(task: Task) = !task.pending || task.id in recentCompletions
                        // The Glyph ring shows progress for whatever the screen lists: everything on home, the group elsewhere.
                        val ringSections = if (screen == "home") tasks?.sections else groups.takeIf { it.isNotEmpty() }
                        val ring: (@Composable () -> Unit)? = ringSections?.let { sections ->
                            {
                                val done = sections.sumOf { section -> section.tasks.count(Task::completed) }
                                val total = done + sections.sumOf { it.pending.size }
                                GlyphRing(if (total == 0) 0f else done.toFloat() / total,
                                    overdue = sections.any { section -> section.pending.any { it.isOverdue(today.value) } },
                                    flash = completionFlash)
                            }
                        }
                        val taskOnScreen = if (screen.startsWith("task/"))
                            tasks?.sections?.flatMap { it.tasks }?.firstOrNull { it.id == screen.substringAfter('/') } else null
                        val edgeAction: (@Composable BoxScope.() -> Unit)? = when {
                            screen == "home" && !sync.connected -> { { Edge("Connect") { route.value = "connect" } } }
                            screen == "home" -> { {
                                Edge(if (sync.busy) "Syncing" else "Sync", enabled = !sync.busy) {
                                    scope.launch { craftStore.refresh(force = true); checkReminders(this@MainActivity) }
                                }
                            } }
                            screen == "connect" -> { {
                                Edge("Save", enabled = connectUrl.isNotBlank() && !sync.busy) {
                                    formError = null
                                    scope.launch {
                                        try {
                                            craftStore.configure(connectUrl, connectToken)
                                            connectUrl = ""
                                            connectToken = ""
                                            activateSchedules()
                                            route.value = "home"
                                        } catch (_: Exception) {
                                            formError = "Enter a valid Craft API URL and key."
                                        }
                                    }
                                }
                            } }
                            taskOnScreen != null && editable && taskOnScreen.canChangeCompletion -> { {
                                Edge(if (taskOnScreen.pending) "Complete" else "Reopen", enabled = editingEnabled) {
                                    submit(TaskEdit.SetCompleted(taskOnScreen.id, taskOnScreen.pending))
                                }
                            } }
                            else -> null
                        }
                        WatchList(drag, rows, editingEnabled && activeScreen,
                            savingOrder = groups.any { it.id == pendingMove?.sectionId }, onDrop = { submit(it) },
                            ring = ring, edgeButton = edgeAction) {
                            when {
                                screen == "home" -> {
                                    item {
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            Kicker(if (sampleActive) "Demo · Things to do" else "Things to do")
                                            if (tasks != null) {
                                                Figure(tasks.pendingCount.toString(), size = 64)
                                                val priorityOpen = tasks.priority?.pending?.size ?: 0
                                                Kicker(if (priorityOpen > 0) "Open · $priorityOpen priority" else "Open")
                                            } else {
                                                Spacer(Modifier.height(6.dp))
                                                Title("Craft on Wrist")
                                                Spacer(Modifier.height(2.dp))
                                                Note("Craft tasks, on your wrist.")
                                            }
                                        }
                                    }
                                    if (tasks != null) {
                                        val late = tasks.overdue(today.value)
                                        val next = tasks.upcoming(today.value)
                                        item {
                                            val first = late.firstOrNull() ?: next.firstOrNull()
                                            ListRow("Upcoming", value = (late.size + next.size).toString(),
                                                subtitle = first?.let { task ->
                                                    val date = requireNotNull(task.date)
                                                    val late = today.value.toEpochDay() - date.toEpochDay()
                                                    "${if (late > 0) "${late}d late" else countdown(date, today.value)} · ${task.title}"
                                                },
                                                valueColor = if (late.isNotEmpty()) Tone.signal else Tone.muted,
                                            ) { route.value = "deadlines" }
                                        }
                                        if (tasks.pendingCount == 0) item { EmptyState(checkGlyph, "All caught up") }
                                        if (tasks.sections.isNotEmpty()) item { Kicker("Sections", modifier = Modifier.padding(top = 6.dp)) }
                                        tasks.sections.forEach { section ->
                                            item(key = section.id) {
                                                val (index, name) = splitSectionName(section.name)
                                                val open = section.pending.size
                                                val done = section.tasks.count(Task::completed)
                                                ListRow(name, index = index, value = open.toString(),
                                                    meter = if (open + done > 0) {
                                                        { DotMeter(open, done, section.pending.count { it.isOverdue(today.value) }) }
                                                    } else null,
                                                    valueColor = if (open == 0) Tone.faint else Tone.ink,
                                                ) { route.value = "section/${section.id}" }
                                            }
                                        }
                                        item { ListRow("All tasks", value = tasks.pendingCount.toString()) { route.value = "all" } }
                                    }
                                    if (!sync.connected && tasks == null && !sync.busy) {
                                        item { Pill("Preview demo", Modifier.fillMaxWidth()) { demo = true } }
                                    }
                                    item { ListRow("Settings") { route.value = "settings" } }
                                    status(sync)
                                }
                                screen == "connect" -> {
                                    item { Kicker("Connect Craft") }
                                    item { Note("In Craft, add an API connection for Things to do. Choose Read and write to edit from the watch.") }
                                    item { ConnectionField("API URL", connectUrl) { connectUrl = it } }
                                    item { ConnectionField("API key", connectToken) { connectToken = it } }
                                    formError?.let { item { Note(it, Tone.signal) } }
                                    item { Kicker("Or run the Mac setup script") }
                                }
                                screen == "settings" -> {
                                    item { Kicker("Settings") }
                                    item { GroupLabel("Display") }
                                    item { SwitchRow("Completed tasks", showCompleted) {
                                        showCompleted = !showCompleted
                                        displayPreferences.edit().putBoolean("completed", showCompleted).apply()
                                    } }
                                    item { GroupLabel("Reminders") }
                                    item {
                                        if (notificationsReady.value) {
                                            Pill("Send test", Modifier.fillMaxWidth()) {
                                                val sent = sendTestReminder(this@MainActivity)
                                                notificationsReady.value = reminderNotificationsEnabled(this@MainActivity)
                                                Toast.makeText(this@MainActivity,
                                                    if (sent) "Test notification sent" else "Turn on Craft reminders",
                                                    Toast.LENGTH_SHORT).show()
                                            }
                                        } else {
                                            Pill("Allow notifications", Modifier.fillMaxWidth(), primary = true) {
                                                if (Build.VERSION.SDK_INT >= 33 &&
                                                    checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
                                                    android.content.pm.PackageManager.PERMISSION_GRANTED
                                                ) {
                                                    askPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                                                } else {
                                                    startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                                        .putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
                                                }
                                            }
                                        }
                                    }
                                    item { SwitchRow("Morning briefing", prefs.briefing) { saveSettings(prefs.copy(briefing = !prefs.briefing)) } }
                                    item { SwitchRow("Day before", prefs.dayBefore) { saveSettings(prefs.copy(dayBefore = !prefs.dayBefore)) } }
                                    item { SwitchRow("On the day", prefs.sameDay) { saveSettings(prefs.copy(sameDay = !prefs.sameDay)) } }
                                    item { SwitchRow("Open priorities", prefs.priority) { saveSettings(prefs.copy(priority = !prefs.priority)) } }
                                    item {
                                        ListRow("Time", value = "%02d:%02d".format(Locale.ENGLISH, prefs.hour, prefs.minute),
                                            subtitle = "IST", valueColor = Tone.ink) { route.value = "reminder-time" }
                                    }
                                    item { GroupLabel("Craft") }
                                    item { ListRow(if (sync.connected) "Change connection" else "Connect Craft") { route.value = "connect" } }
                                }
                                screen == "deadlines" -> {
                                    item { Kicker("Upcoming") }
                                    val late = tasks?.overdue(today.value).orEmpty()
                                    val deadlines = tasks?.upcoming(today.value).orEmpty()
                                    if (late.isEmpty() && deadlines.isEmpty()) item {
                                        if (tasks == null) Note("Open Craft on Wrist to sync.") else EmptyState(emptyGlyph, "Nothing scheduled")
                                    }
                                    if (late.isNotEmpty()) item { GroupLabel("Overdue") }
                                    late.forEach { task ->
                                        item(key = task.id) {
                                            val date = requireNotNull(task.date)
                                            val days = today.value.toEpochDay() - date.toEpochDay()
                                            TaskRow(task, "${days}d late · ${date.format(shortDayFormat)}", editable, editingEnabled,
                                                overdue = true, checked = isChecked(task),
                                                onToggle = { submit(TaskEdit.SetCompleted(task.id, task.pending)) }) { openTask(task) }
                                        }
                                    }
                                    if (late.isNotEmpty() && deadlines.isNotEmpty()) item { GroupLabel("Next") }
                                    deadlines.forEach { task ->
                                        item(key = task.id) {
                                            val date = requireNotNull(task.date)
                                            TaskRow(task, "${countdown(date, today.value)} · ${date.format(shortDayFormat)}",
                                                editable, editingEnabled, checked = isChecked(task),
                                                onToggle = { submit(TaskEdit.SetCompleted(task.id, task.pending)) }) { openTask(task) }
                                        }
                                    }
                                    status(sync)
                                }
                                screen == "all" || screen == "priority" || screen.startsWith("section/") -> {
                                    item {
                                        val section = groups.firstOrNull()
                                        when {
                                            screen == "all" -> Kicker("All tasks")
                                            section == null -> Kicker(if (screen == "priority") "Priority" else "Section")
                                            else -> {
                                                val (index, name) = splitSectionName(section.name)
                                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                                    Kicker(index?.let { "Section $it" } ?: if (section.priority) "Priority" else "Section",
                                                        Tone.muted)
                                                    Title(name)
                                                }
                                            }
                                        }
                                    }
                                    if (groups.isEmpty()) item { Note(if (tasks == null) "Open Craft on Wrist to sync." else "Section unavailable.") }
                                    groups.forEach { section ->
                                        if (screen == "all") item {
                                            val (index, name) = splitSectionName(section.name)
                                            GroupLabel(listOfNotNull(index, name).joinToString("  "),
                                                Tone.muted)
                                        }
                                        val visible = section.visibleTasks(showCompleted, recentCompletions).let { current ->
                                            pendingMove?.takeIf { it.sectionId == section.id }?.previewOrder(current) ?: current
                                        }
                                        val reorderable = visible.filter(Task::canReorder)
                                        if (visible.isEmpty()) item { EmptyState(if (showCompleted) emptyGlyph else checkGlyph, if (showCompleted) "No tasks" else "All done here") }
                                        visible.forEach { task ->
                                            item(key = task.id) {
                                                val lifted = drag.lift?.row?.task?.id == task.id
                                                val index = reorderable.indexOf(task)
                                                val accessibilityMoves = if (editingEnabled && index >= 0) {
                                                    listOfNotNull(
                                                        reorderable.getOrNull(index - 1)?.let {
                                                            CustomAccessibilityAction("Move up") {
                                                                submit(TaskEdit.Move(section.id, task.id, it.id, before = true))
                                                                true
                                                            }
                                                        },
                                                        reorderable.getOrNull(index + 1)?.let {
                                                            CustomAccessibilityAction("Move down") {
                                                                submit(TaskEdit.Move(section.id, task.id, it.id, before = false))
                                                                true
                                                            }
                                                        },
                                                    )
                                                } else emptyList()
                                                TaskRow(task, section.taskMetadata(task, today.value), editable, editingEnabled,
                                                    modifier = Modifier.alpha(if (lifted) 0.2f else 1f),
                                                    overdue = task.isOverdue(today.value), checked = isChecked(task),
                                                    showGrip = task.id in rows, accessibilityMoves = accessibilityMoves,
                                                    onToggle = { submit(TaskEdit.SetCompleted(task.id, task.pending)) },
                                                ) { openTask(task) }
                                            }
                                        }
                                    }
                                    status(sync)
                                }
                                screen.startsWith("task/") -> {
                                    val task = tasks?.sections?.flatMap { it.tasks }?.firstOrNull { it.id == screen.substringAfter('/') }
                                    val home = tasks?.sections?.firstOrNull { section -> section.tasks.any { it.id == task?.id } }
                                    item { Kicker(home?.let { splitSectionName(it.name).second } ?: "Task") }
                                    if (task == null) item {
                                        Note(when {
                                            tasks != null -> "This task is no longer available."
                                            sync.error != null -> sync.error ?: "Couldn’t load this task."
                                            else -> "Loading task…"
                                        })
                                    } else {
                                        task.title.chunkedForWatch().forEach { part ->
                                            item {
                                                Text(part, color = if (task.pending) Tone.ink else Tone.muted, fontFamily = Type.sans,
                                                    fontWeight = FontWeight.SemiBold, fontSize = 17.sp, lineHeight = 21.sp,
                                                    textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
                                                    textDecoration = if (task.completed) TextDecoration.LineThrough else null)
                                            }
                                        }
                                        if (!task.pending) item { Kicker(if (task.state == "canceled" || task.state == "cancelled") "Cancelled" else "Done", Tone.muted) }
                                        task.date?.let { date -> item {
                                            Column(horizontalAlignment = Alignment.CenterHorizontally,
                                                verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                val late = today.value.toEpochDay() - date.toEpochDay()
                                                val overdue = late > 0 && task.pending
                                                Figure(if (overdue) "${late}d late" else countdown(date, today.value),
                                                    if (overdue) Tone.signal else Tone.ink, size = 32)
                                                Kicker(date.format(dayFormat))
                                            }
                                        } }
                                        task.links.forEachIndexed { index, url ->
                                            item {
                                                val uri = Uri.parse(url)
                                                if (uri.scheme in listOf("http", "https", "block")) {
                                                    ListRow(if (task.links.size > 1) "Open link ${index + 1}" else "Open link",
                                                        subtitle = uri.host ?: "Craft", value = "↗") { openLink(url) }
                                                } else Note(url)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun ScalingLazyListScope.status(sync: SyncState) {
        sync.error?.let { error ->
            item { Note(error, Tone.ink) }
            if (sync.snapshot != null) item { Kicker("Showing cached tasks") }
        }
        sync.snapshot?.let { snapshot -> item { Kicker("Synced ${syncFormat.format(snapshot.synced)}", modifier = Modifier.padding(top = 4.dp)) } }
        if (sync.snapshot == null && sync.connected && sync.error == null) item { Working("Syncing") }
    }
}

private fun TaskList.reorderable() = TaskList(sections.map { section ->
    section.copy(tasks = section.tasks.map { it.copy(canReorder = true) })
})

private fun TaskList.apply(change: TaskEdit) = TaskList(sections.map { section ->
    when (change) {
        is TaskEdit.SetCompleted -> section.copy(tasks = section.tasks.map {
            if (it.id == change.taskId) it.copy(state = if (change.completed) "done" else "todo") else it
        })
        is TaskEdit.Move -> if (section.id == change.sectionId) section.copy(tasks = change.previewOrder(section.tasks)) else section
    }
})

@Composable
private fun EmptyState(glyph: List<String>, text: String) =
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        DotGlyph(glyph, cell = 5)
        Kicker(text, Tone.muted)
    }

@Composable
private fun GroupLabel(text: String, color: Color = Tone.muted) =
    Kicker(text, color, Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 2.dp))

private fun Task.isOverdue(today: LocalDate) = pending && date != null && date < today

@Composable
private fun BoxScope.Edge(text: String, enabled: Boolean = true, click: () -> Unit) =
    EdgeButton(onClick = click, enabled = enabled, buttonSize = EdgeButtonSize.Small,
        colors = ButtonDefaults.buttonColors(containerColor = Tone.ink, contentColor = Tone.black)) {
        Text(text, fontFamily = Type.sans, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
    }

private fun String.chunkedForWatch(): List<String> {
    if (length <= 80) return listOf(this)
    val result = mutableListOf<String>()
    var remaining = this
    while (remaining.length > 80) {
        val split = remaining.lastIndexOfAny(charArrayOf(' ', '\n'), 80).takeIf { it > 0 } ?: 80
        result += remaining.take(split).trimEnd()
        remaining = remaining.drop(split).trimStart()
    }
    if (remaining.isNotEmpty()) result += remaining
    return result
}

private fun Section.visibleTasks(showCompleted: Boolean, recentCompletions: Set<String>) =
    if (showCompleted) tasks else tasks.filter { it.pending || it.id in recentCompletions }

private fun Section.taskMetadata(task: Task, today: LocalDate) = task.date?.let { date ->
    val format = if (date.year == today.year) shortDayFormat else shortYearFormat
    val late = today.toEpochDay() - date.toEpochDay()
    if (late > 0) "${late}d late · ${date.format(format)}"
    else if (deadline || date <= today.plusDays(1)) "${countdown(date, today)} · ${date.format(format)}"
    else date.format(weekdayFormat)
}

@Composable
private fun WatchList(
    drag: WatchDrag,
    rows: Map<String, DraggableTask>,
    reorderEnabled: Boolean,
    savingOrder: Boolean,
    onDrop: (TaskEdit.Move) -> Unit,
    ring: (@Composable () -> Unit)? = null,
    edgeButton: (@Composable BoxScope.() -> Unit)? = null,
    content: ScalingLazyListScope.() -> Unit,
) {
    val state = rememberScalingLazyListState(initialCenterItemIndex = 0)
    val haptics = LocalHapticFeedback.current
    val scrollStep = with(LocalDensity.current) { 10.dp.toPx() }
    val currentRows by rememberUpdatedState(rows)
    val canReorder by rememberUpdatedState(reorderEnabled)
    val drop by rememberUpdatedState(onDrop)
    LaunchedEffect(drag.moving) {
        while (drag.moving) {
            withFrameNanos { }
            val active = drag.lift ?: break
            val height = state.layoutInfo.viewportSize.height
            if (height == 0) continue
            val edge = height * 0.19f
            val top = (active.fingerY / edge - 1f).coerceIn(-1f, 0f)
            val bottom = ((active.fingerY - height + edge) / edge).coerceIn(0f, 1f)
            if (top != 0f || bottom != 0f) {
                if (state.scrollBy((top + bottom) * scrollStep) != 0f) {
                    drag.update(state, currentRows, active.fingerY, height)
                }
            }
        }
    }

    // Side margins scale with the screen (about 5 % each side), so 192 dp watches keep their rows inside the circle.
    val side = (LocalConfiguration.current.screenWidthDp * 0.052f).dp
    val padding = PaddingValues(start = side, end = side, top = 34.dp, bottom = if (edgeButton == null) 44.dp else 12.dp)
    val body: @Composable BoxScope.(PaddingValues) -> Unit = { contentPadding ->
        val gesture = if (rows.isEmpty()) Modifier else Modifier.holdToReorder(
            state, drag, { currentRows }, { canReorder },
            onLift = { haptics.performHapticFeedback(HapticFeedbackType.LongPress) },
            onDrop = { move ->
                haptics.performHapticFeedback(HapticFeedbackType.GestureEnd)
                drop(move)
            },
        )
        Box(Modifier.fillMaxSize().background(Tone.black).clipToBounds().then(gesture).drawWithContent {
            drawContent()
            val move = drag.target ?: return@drawWithContent
            val anchor = state.layoutInfo.visibleItemsInfo.firstOrNull { it.key == move.siblingId }
                ?: return@drawWithContent
            val y = size.height / 2f + anchor.offset + (if (move.before) -1 else 1) * (anchor.size / 2f + 2.dp.toPx())
            if (y in 30.dp.toPx()..(size.height - 24.dp.toPx())) {
                val inset = if (y in size.height * 0.27f..size.height * 0.73f) 25.dp.toPx() else 42.dp.toPx()
                drawLine(Tone.ink, Offset(inset, y), Offset(size.width - inset, y),
                    strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
            }
        }) {
            ring?.invoke()
            ScalingLazyColumn(
                modifier = Modifier.fillMaxSize(),
                state = state,
                contentPadding = contentPadding,
                verticalArrangement = Arrangement.spacedBy(6.dp),
                autoCentering = null,
                content = content,
            )
            if (savingOrder) {
                Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp).zIndex(2f)
                    .background(Tone.surfaceHigh, RoundedCornerShape(20.dp))
                    .padding(horizontal = 12.dp, vertical = 6.dp)) {
                    Working("Saving order")
                }
            }
            drag.lift?.let { active ->
                Box(Modifier.align(Alignment.TopCenter).zIndex(1f)
                    .offset { IntOffset(0, (active.centerY - active.rowHeight / 2f).roundToInt()) }
                    .padding(horizontal = side).clearAndSetSemantics { }) {
                    TaskRow(active.row.task, active.row.metadata,
                        editable = true, editingEnabled = false, lifted = true, showGrip = true, onToggle = {}, click = {})
                }
            }
        }
    }
    if (edgeButton != null) {
        ScreenScaffold(scrollState = state, edgeButton = edgeButton, contentPadding = padding, content = body)
    } else {
        ScreenScaffold(scrollState = state, contentPadding = padding, content = body)
    }
}
