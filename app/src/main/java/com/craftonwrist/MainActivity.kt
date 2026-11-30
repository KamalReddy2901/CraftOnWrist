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
import androidx.compose.ui.platform.LocalDensity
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

private val background = Color(0xFF070B14)
private val surface = Color(0xFF0B1020)
private val ink = Color(0xFFF8FAFC)
private val muted = Color(0xFFA6B1CB)
private val violet = Color(0xFFA49BFF)
private val pink = Color(0xFFFF7895)
private val mint = Color(0xFF71DEB5)
private val rounded = FontFamily(android.graphics.Typeface.create("google-sans", android.graphics.Typeface.NORMAL))
private val dayFormat = DateTimeFormatter.ofPattern("EEE, d MMM uuuu", Locale.ENGLISH)
private val shortDayFormat = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
private val shortYearFormat = DateTimeFormatter.ofPattern("d MMM yy", Locale.ENGLISH)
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
        var prefs by remember { mutableStateOf(ReminderSettings.load(this)) }
        var formError by remember { mutableStateOf<String?>(null) }
        var pendingMove by remember { mutableStateOf<TaskEdit.Move?>(null) }
        var dragInProgress by remember { mutableStateOf(false) }
        var editInFlight by remember { mutableStateOf(false) }
        val editable = sync.connected && sync.snapshot != null
        val editingEnabled = editable && !sync.busy && !editInFlight
        val askPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
            notificationsReady.value = reminderNotificationsEnabled(this)
            if (it) {
                scheduleReminders(this)
                checkReminders(this)
            }
        }
        val sampleActive = demo && !sync.connected && sync.snapshot == null
        val tasks = sync.snapshot?.tasks ?: if (sampleActive) sample else null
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
                        Toast.makeText(this@MainActivity, error, Toast.LENGTH_LONG).show()
                    } else {
                        confirmed = true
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
        MaterialTheme(colorScheme = ColorScheme(background = background, surfaceContainer = surface, onBackground = ink,
            onSurface = ink, primary = violet)) {
            AppScaffold(containerColor = background) {
                AnimatedContent(targetState = screen, transitionSpec = {
                    if (initialState == "connect" || targetState == "connect") {
                        EnterTransition.None togetherWith ExitTransition.None
                    } else {
                        fadeIn(tween(180)) togetherWith fadeOut(tween(110))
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
                                    DraggableTask(task, section.id, section.accent, section.taskMetadata(task, today.value))
                                }
                            }.associateBy { it.task.id }
                        } else emptyMap()
                        val activeScreen = screen == route.value
                        if (activeScreen) SideEffect { dragInProgress = drag.lift != null }
                        WatchList(drag, rows, editingEnabled && activeScreen,
                            savingOrder = groups.any { it.id == pendingMove?.sectionId }, onDrop = { submit(it) }) {
                            when {
                                screen == "home" -> {
                                    item {
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            Label("CRAFT ON WRIST", if (sampleActive) violet else muted)
                                            if (tasks != null) {
                                                Text(tasks.pendingCount.toString(), color = ink, fontFamily = rounded,
                                                    fontSize = 45.sp, fontWeight = FontWeight.Bold, lineHeight = 49.sp)
                                                Text("pending tasks", fontSize = 12.sp, color = muted)
                                            } else {
                                                Heading("Things to do")
                                            }
                                        }
                                    }
                                    if (sampleActive) item { Note("Demo data", violet) }
                                    if (tasks != null) {
                                        item {
                                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                Action("All tasks", Modifier.weight(1f), accent = violet) { route.value = "all" }
                                                Action("Settings", Modifier.weight(1f)) { route.value = "settings" }
                                            }
                                        }
                                        if (tasks.pendingCount == 0) item { Note("You’re all caught up.") }
                                        tasks.sections.forEach { section ->
                                            item(key = section.id) {
                                                Action(section.name, value = section.pending.size.toString(), accent = section.accent,
                                                    mono = true) { route.value = "section/${section.id}" }
                                            }
                                        }
                                    }
                                    if (!sync.connected) {
                                        item { Action("Connect Craft", accent = violet) { route.value = "connect" } }
                                        if (tasks == null && !sync.busy) item { Action("Preview demo") { demo = true } }
                                    } else {
                                        item { Action(if (sync.busy) "Syncing…" else "Refresh", enabled = !sync.busy) {
                                            scope.launch { craftStore.refresh(force = true); checkReminders(this@MainActivity) }
                                        } }
                                    }
                                    status(sync)
                                    if (tasks == null) item { Action("Settings") { route.value = "settings" } }
                                }
                                screen == "connect" -> {
                                    item { Heading("Connect Craft") }
                                    item { Note("Select Things to do in Craft. Use Read and write to edit tasks.") }
                                    item {
                                        var url by remember { mutableStateOf("") }
                                        var token by remember { mutableStateOf("") }
                                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                            ConnectionField("API URL", url) { url = it }
                                            ConnectionField("API key", token) { token = it }
                                            Action("Save connection", accent = violet, enabled = url.isNotBlank() && !sync.busy) {
                                                formError = null
                                                scope.launch {
                                                    try {
                                                        craftStore.configure(url, token)
                                                        activateSchedules()
                                                        route.value = "home"
                                                    } catch (_: Exception) {
                                                        formError = "Enter a valid Craft API URL and key."
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    formError?.let { item { Note(it, pink) } }
                                    item { Note("On a Mac, you can also use the local setup script.") }
                                }
                                screen == "settings" -> {
                                    item { Heading("Settings") }
                                    item { Label("DISPLAY", violet) }
                                    item { Action("Completed tasks", value = if (showCompleted) "On" else "Off") {
                                        showCompleted = !showCompleted
                                        displayPreferences.edit().putBoolean("completed", showCompleted).apply()
                                    } }
                                    item { Label("REMINDERS · IST", mint) }
                                    item {
                                        if (notificationsReady.value) {
                                            Action("Test notification", accent = mint) {
                                                val sent = sendTestReminder(this@MainActivity)
                                                notificationsReady.value = reminderNotificationsEnabled(this@MainActivity)
                                                Toast.makeText(this@MainActivity,
                                                    if (sent) "Test notification sent" else "Turn on Craft reminders",
                                                    Toast.LENGTH_SHORT).show()
                                            }
                                        } else {
                                            Action("Allow notifications", accent = mint) {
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
                                    item { Action("Morning briefing", value = onOff(prefs.briefing)) { saveSettings(prefs.copy(briefing = !prefs.briefing)) } }
                                    item { Action("Day before", value = onOff(prefs.dayBefore)) { saveSettings(prefs.copy(dayBefore = !prefs.dayBefore)) } }
                                    item { Action("Scheduled day", value = onOff(prefs.sameDay)) { saveSettings(prefs.copy(sameDay = !prefs.sameDay)) } }
                                    item { Action("Unfinished priority", value = onOff(prefs.priority)) { saveSettings(prefs.copy(priority = !prefs.priority)) } }
                                    item {
                                        Action("Reminder time", subtitle = "%02d:%02d IST".format(Locale.ENGLISH, prefs.hour, prefs.minute),
                                            accent = mint) { route.value = "reminder-time" }
                                    }
                                    item { Label("CRAFT CONNECTION", violet) }
                                    item { Action(if (sync.connected) "Change Craft connection" else "Connect Craft") { route.value = "connect" } }
                                }
                                screen == "deadlines" -> {
                                    item { Heading("Upcoming") }
                                    val deadlines = tasks?.upcoming(today.value)
                                    if (deadlines.isNullOrEmpty()) item { Note(if (tasks == null) "Open Craft on Wrist to sync." else "No upcoming deadlines.") }
                                    deadlines?.forEach { task ->
                                        item(key = task.id) {
                                            TaskRow(task, pink, countdown(requireNotNull(task.date), today.value),
                                                editable, editingEnabled, onToggle = { submit(TaskEdit.SetCompleted(task.id, task.pending)) }
                                            ) { openTask(task) }
                                        }
                                    }
                                    status(sync)
                                }
                                screen == "all" || screen == "priority" || screen.startsWith("section/") -> {
                                    item {
                                        val section = groups.firstOrNull()
                                        when {
                                            screen == "all" -> Heading("All tasks")
                                            section == null -> Heading(if (screen == "priority") "Priority" else "Section")
                                            else -> Heading(section.name, accent = section.accent, monospace = true)
                                        }
                                    }
                                    if (groups.isEmpty()) item { Note(if (tasks == null) "Open Craft on Wrist to sync." else "Section unavailable.") }
                                    groups.forEach { section ->
                                        if (screen == "all") item { Label(section.name, section.accent) }
                                        val visible = section.visibleTasks(showCompleted, recentCompletions).let { current ->
                                            pendingMove?.takeIf { it.sectionId == section.id }?.previewOrder(current) ?: current
                                        }
                                        val reorderable = visible.filter(Task::canReorder)
                                        if (visible.isEmpty()) item { Note("No ${if (showCompleted) "" else "pending "}tasks.") }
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
                                                TaskRow(task, section.accent, section.taskMetadata(task, today.value), editable, editingEnabled,
                                                    modifier = Modifier.alpha(if (lifted) 0.25f else 1f),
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
                                    item { Label("TASK DETAILS", violet) }
                                    if (task == null) item {
                                        Note(when {
                                            tasks != null -> "This task is no longer available."
                                            sync.error != null -> sync.error ?: "Couldn’t load this task."
                                            else -> "Loading task…"
                                        })
                                    } else {
                                        task.title.chunkedForWatch().forEach { part ->
                                            item {
                                                Text(part, color = if (task.pending) ink else muted, fontFamily = rounded,
                                                    fontSize = 20.sp, lineHeight = 25.sp,
                                                    textDecoration = if (task.completed) TextDecoration.LineThrough else null)
                                            }
                                        }
                                        if (!task.pending) item { Note(if (task.state == "canceled" || task.state == "cancelled") "Cancelled" else "Completed") }
                                        task.date?.let { date -> item {
                                            Column(horizontalAlignment = Alignment.CenterHorizontally,
                                                verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                Label(countdown(date, today.value), pink)
                                                Note(date.format(dayFormat))
                                            }
                                        } }
                                        if (editable && task.canChangeCompletion) item {
                                            Action(if (task.pending) "Mark complete" else "Reopen task",
                                                accent = mint, enabled = editingEnabled) {
                                                submit(TaskEdit.SetCompleted(task.id, task.pending))
                                            }
                                        }
                                        task.links.forEachIndexed { index, url ->
                                            item {
                                                if (Uri.parse(url).scheme in listOf("http", "https", "block")) {
                                                    Action("Open link ${index + 1}", subtitle = Uri.parse(url).host, accent = violet) { openLink(url) }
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
            item { Note(error, pink) }
            if (sync.snapshot != null) item { Note("Showing cached tasks") }
        }
        sync.snapshot?.let { snapshot -> item { Note("Synced ${syncFormat.format(snapshot.synced)}") } }
        if (sync.snapshot == null && sync.connected && sync.error == null) item { Note("Syncing tasks…") }
    }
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

private fun onOff(value: Boolean) = if (value) "On" else "Off"

private val Section.accent get() = runCatching { lerp(Color(android.graphics.Color.parseColor(color)), ink, 0.34f) }
    .getOrDefault(muted)

private fun Section.visibleTasks(showCompleted: Boolean, recentCompletions: Set<String>) =
    if (showCompleted) tasks else tasks.filter { it.pending || it.id in recentCompletions }

private fun Section.taskMetadata(task: Task, today: LocalDate) = task.date?.let { date ->
    if (deadline) {
        val format = if (date.year == today.year) shortDayFormat else shortYearFormat
        "${countdown(date, today)} · ${date.format(format)}"
    } else date.format(dayFormat)
}

@Composable
private fun WatchList(
    drag: WatchDrag,
    rows: Map<String, DraggableTask>,
    reorderEnabled: Boolean,
    savingOrder: Boolean,
    onDrop: (TaskEdit.Move) -> Unit,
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

    val padding = PaddingValues(start = 17.dp, end = 17.dp, top = 38.dp, bottom = 40.dp)
    ScreenScaffold(scrollState = state, contentPadding = padding) { contentPadding ->
        val gesture = if (rows.isEmpty()) Modifier else Modifier.holdToReorder(
            state, drag, { currentRows }, { canReorder },
            onLift = { haptics.performHapticFeedback(HapticFeedbackType.LongPress) },
            onDrop = { move ->
                haptics.performHapticFeedback(HapticFeedbackType.VirtualKey)
                drop(move)
            },
        )
        Box(Modifier.fillMaxSize().clipToBounds().then(gesture).drawWithContent {
            drawContent()
            val move = drag.target ?: return@drawWithContent
            val anchor = state.layoutInfo.visibleItemsInfo.firstOrNull { it.key == move.siblingId }
                ?: return@drawWithContent
            val accent = rows[move.siblingId]?.accent ?: violet
            val y = size.height / 2f + anchor.offset + (if (move.before) -1 else 1) * (anchor.size / 2f + 2.dp.toPx())
            if (y in 30.dp.toPx()..(size.height - 24.dp.toPx())) {
                val inset = if (y in size.height * 0.27f..size.height * 0.73f) 25.dp.toPx() else 42.dp.toPx()
                drawLine(accent, Offset(inset, y), Offset(size.width - inset, y),
                    strokeWidth = 3.dp.toPx(), cap = StrokeCap.Round)
            }
        }) {
            ScalingLazyColumn(
                modifier = Modifier.fillMaxSize(),
                state = state,
                contentPadding = contentPadding,
                verticalArrangement = Arrangement.spacedBy(7.dp),
                autoCentering = null,
                content = content,
            )
            if (savingOrder) {
                Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp).zIndex(2f)
                    .background(surface, RoundedCornerShape(20.dp))
                    .border(1.dp, violet.copy(alpha = 0.40f), RoundedCornerShape(20.dp))
                    .padding(horizontal = 12.dp, vertical = 5.dp)) {
                    Note("Saving order…", ink)
                }
            }
            drag.lift?.let { active ->
                Box(Modifier.align(Alignment.TopCenter).zIndex(1f)
                    .offset { IntOffset(0, (active.centerY - active.rowHeight / 2f).roundToInt()) }
                    .padding(horizontal = 17.dp).clearAndSetSemantics { }) {
                    TaskRow(active.row.task, active.row.accent, active.row.metadata,
                        editable = true, editingEnabled = false, lifted = true, showGrip = true, onToggle = {}, click = {})
                }
            }
        }
    }
}

@Composable
private fun Heading(text: String, accent: Color = ink, monospace: Boolean = false) =
    Text(text, fontFamily = if (monospace) FontFamily.Monospace else rounded, fontWeight = FontWeight.Bold,
        fontSize = if (monospace) 19.sp else 22.sp, lineHeight = 24.sp, color = accent, textAlign = TextAlign.Center)

@Composable
private fun Label(text: String, color: Color) = Text(text, color = color, fontFamily = FontFamily.Monospace,
    fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp, textAlign = TextAlign.Center)

@Composable
private fun Note(text: String, color: Color = muted) =
    Text(text, color = color, fontSize = 12.sp, lineHeight = 15.sp, textAlign = TextAlign.Center)

@Composable
private fun Action(
    text: String, modifier: Modifier = Modifier, value: String? = null, subtitle: String? = null,
    accent: Color = muted, enabled: Boolean = true, mono: Boolean = false, click: () -> Unit,
) {
    val shape = RoundedCornerShape(19.dp)
    val haptics = LocalHapticFeedback.current
    Row(
        modifier.fillMaxWidth().heightIn(min = 48.dp).clip(shape)
            .background(lerp(surface, accent, 0.08f)).border(1.dp, accent.copy(alpha = 0.18f), shape)
            .alpha(if (enabled) 1f else 0.5f)
            .clickable(enabled = enabled, role = Role.Button) {
                haptics.performHapticFeedback(HapticFeedbackType.VirtualKey)
                click()
            }
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(text, fontFamily = if (mono) FontFamily.Monospace else rounded,
                fontWeight = FontWeight.SemiBold, color = if (mono) accent else ink,
                fontSize = 13.sp, lineHeight = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            subtitle?.let { Text(it, color = accent, fontSize = 11.sp, lineHeight = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        if (value != null) Text(value, fontFamily = FontFamily.Monospace, color = accent, fontSize = 13.sp)
    }
}

@Composable
private fun TaskRow(
    task: Task,
    accent: Color,
    metadata: String?,
    editable: Boolean,
    editingEnabled: Boolean,
    modifier: Modifier = Modifier,
    lifted: Boolean = false,
    showGrip: Boolean = false,
    accessibilityMoves: List<CustomAccessibilityAction> = emptyList(),
    onToggle: () -> Unit,
    click: () -> Unit,
) {
    val shape = RoundedCornerShape(20.dp)
    val haptics = LocalHapticFeedback.current
    val elevation = if (lifted) Modifier.shadow(6.dp, shape) else Modifier
    Row(
        modifier.fillMaxWidth().heightIn(min = 50.dp).then(elevation).clip(shape)
            .background(lerp(surface, accent, if (lifted) 0.24f else 0.09f))
            .border(1.dp, accent.copy(alpha = if (lifted) 0.85f else 0.20f), shape),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val hasCheckbox = editable && task.canChangeCompletion
        if (hasCheckbox) {
            val checked = !task.pending
            Box(
                Modifier.size(48.dp)
                    .semantics { contentDescription = if (checked) "Reopen ${task.title}" else "Complete ${task.title}" }
                    .toggleable(value = checked, enabled = editingEnabled, role = Role.Checkbox) {
                        haptics.performHapticFeedback(HapticFeedbackType.VirtualKey)
                        onToggle()
                    },
                contentAlignment = Alignment.Center,
            ) {
                val checkShape = RoundedCornerShape(5.dp)
                Box(Modifier.size(19.dp)
                    .background(if (checked) accent else surface, checkShape)
                    .border(1.dp, accent, checkShape), contentAlignment = Alignment.Center) {
                    if (checked) Text("✓", color = background, fontSize = 12.sp)
                }
            }
        }
        Column(
            Modifier.weight(1f).heightIn(min = 50.dp)
                .semantics { customActions = accessibilityMoves }
                .clickable(enabled = !lifted, role = Role.Button) {
                    haptics.performHapticFeedback(HapticFeedbackType.VirtualKey)
                    click()
                }
                .padding(start = if (hasCheckbox) 0.dp else 14.dp, end = if (showGrip) 5.dp else 13.dp,
                    top = 7.dp, bottom = 7.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Text(task.title, color = if (task.pending) ink else muted, fontFamily = rounded,
                fontSize = 14.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
                textDecoration = if (task.completed) TextDecoration.LineThrough else null)
            val subtitle = when {
                task.pending -> metadata
                task.completed -> "Completed"
                else -> "Cancelled"
            }
            subtitle?.let {
                Text(it, color = accent, fontSize = 11.sp, lineHeight = 13.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (showGrip) {
            Canvas(Modifier.padding(end = 13.dp).size(width = 10.dp, height = 16.dp)) {
                for (column in 1..2) {
                    for (row in 1..3) {
                        drawCircle(accent.copy(alpha = if (lifted) 1f else 0.56f), 1.15.dp.toPx(),
                            Offset(size.width * column / 3f, size.height * row / 4f))
                    }
                }
            }
        }
    }
}

@Composable
private fun ConnectionField(label: String, text: String, update: (String) -> Unit) {
    BasicTextField(
        value = text, onValueChange = update, singleLine = true,
        modifier = Modifier.fillMaxWidth().background(surface, RoundedCornerShape(12.dp)),
        textStyle = TextStyle(color = ink, fontSize = 14.sp),
        cursorBrush = SolidColor(violet),
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password),
        decorationBox = { field ->
            Box(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 9.dp), contentAlignment = Alignment.CenterStart) {
                if (text.isEmpty()) Text(label, color = muted, fontSize = 13.sp)
                field()
            }
        },
    )
}
