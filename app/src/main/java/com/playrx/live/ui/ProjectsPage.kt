package com.playrx.live.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.playrx.live.audio.ProjectMeta
import java.text.DateFormat
import java.text.NumberFormat
import java.util.Date

private enum class Starter(val title: String, val detail: String) {
    Blank("Blank project", "Empty pads and sequence"),
    NightDrive("Night Drive", "100 BPM  ·  G minor  ·  Sample demo"),
    Arranger("Arranger Starter", "108 BPM  ·  Verse and chorus"),
}

@Composable
internal fun ProjectsOverlay(state: PlayRxState, actions: PlayRxActions) {
    var recordings by rememberSaveable { mutableStateOf(false) }
    var search by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var liveSet by rememberSaveable { mutableStateOf(false) }
    var newProject by rememberSaveable { mutableStateOf(false) }
    var creatingBlank by rememberSaveable { mutableStateOf(false) }
    var naming by rememberSaveable { mutableStateOf(false) }
    var draft by rememberSaveable { mutableStateOf("") }
    var confirmStarter by rememberSaveable { mutableStateOf<Starter?>(null) }
    var load by rememberSaveable { mutableStateOf<String?>(null) }
    var cue by rememberSaveable { mutableStateOf<String?>(null) }
    var delete by rememberSaveable { mutableStateOf<String?>(null) }
    val canCue = state.isPlaying && state.recordMode in listOf("OFF", "MASTER") && !state.preparingProject
    val canCreate = !state.isRecording && !state.sampleImportInProgress && !state.sampleAssignInProgress
    val open: (String) -> Unit = { if (state.hasUnsavedWork) load = it else actions.onProjectLoad(it) }
    val queue: (String) -> Unit = { if (state.hasUnsavedWork) cue = it else actions.onQueueProject(it) }
    fun start(choice: Starter) {
        when (choice) {
            Starter.Blank -> { draft = ""; creatingBlank = true; naming = true }
            Starter.NightDrive -> actions.onOpenDemo()
            Starter.Arranger -> actions.onOpenStarter()
        }
    }
    fun choose(choice: Starter) {
        newProject = false
        if (state.hasUnsavedWork) confirmStarter = choice else start(choice)
    }
    fun back() {
        when {
            recordings -> recordings = false
            search -> { search = false; query = "" }
            else -> actions.onProjectsToggle()
        }
    }
    if (naming) {
        val copy = !creatingBlank && state.activeProjectName != null
        val title = if (creatingBlank) "New blank project" else if (copy) "Save a copy" else "Save project"
        val action = if (creatingBlank) "Create" else if (copy) "Save copy" else "Save"
        val canSubmit = !copy || draft.isNotBlank()
        val focus = LocalFocusManager.current
        fun submit() {
            if (!canSubmit) return
            focus.clearFocus()
            naming = false
            if (creatingBlank) actions.onNewBlankProject(draft.trim()) else actions.onProjectSave(draft.trim())
        }
        BackHandler { naming = false }
        Column(Modifier.fillMaxSize().background(DarkBg).imePadding().verticalScroll(rememberScrollState())) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { naming = false }) { Icon(Icons.Default.ArrowBack, "Back") }
                Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            }
            HorizontalDivider(color = DarkTab)
            Column(Modifier.align(Alignment.CenterHorizontally).widthIn(max = 560.dp).fillMaxWidth().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(draft, { draft = it }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text("Project name") }, placeholder = { if (!copy) Text("Automatic name") },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { submit() }))
                Button(onClick = ::submit, enabled = canSubmit, modifier = Modifier.align(Alignment.End)) { Text(action) }
            }
        }
        return
    }
    BackHandler(recordings || search) { back() }
    BoxWithConstraints(Modifier.fillMaxSize().background(DarkBg), contentAlignment = Alignment.TopCenter) {
        val narrow = maxWidth < 560.dp
        Column(Modifier.widthIn(max = 1060.dp).fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = ::back) { Icon(Icons.Default.ArrowBack, "Back") }
                Text(if (recordings) "Recordings" else "Projects", Modifier.weight(1f),
                    style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                if (!recordings) {
                    TextButton(onClick = { recordings = true }) { Text("Recordings", color = TextDim) }
                    TextButton(onClick = {
                        if (state.activeProjectName == null) { draft = ""; creatingBlank = false; naming = true }
                        else actions.onProjectSave("")
                    }) { Text("Save", color = AccentAmber) }
                }
            }
            HorizontalDivider(color = DarkTab)
            Column(Modifier.padding(horizontal = if (narrow) 12.dp else 30.dp)) {
                if (recordings) {
                    RecordingsList(state, actions)
                } else {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        if (!narrow) Text("Recent projects", Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                        Row(Modifier.toggleable(value = liveSet, role = Role.Switch, onValueChange = { liveSet = it })
                            .heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("Live set", color = TextDim, fontSize = 14.sp)
                            Spacer(Modifier.width(6.dp))
                            Switch(checked = liveSet, onCheckedChange = null)
                        }
                        if (narrow) Spacer(Modifier.weight(1f)) else Spacer(Modifier.width(24.dp))
                        TextButton(enabled = canCreate, onClick = { newProject = true }) {
                            Icon(Icons.Default.Add, null, Modifier.size(18.dp))
                            Text("New project")
                        }
                        IconButton(onClick = { search = !search; query = "" }) {
                            Icon(if (search) Icons.Default.Close else Icons.Default.Search, if (search) "Close search" else "Search projects")
                        }
                    }
                    if (search) {
                        val focus = LocalFocusManager.current
                        OutlinedTextField(query, { query = it }, label = { Text("Search projects") },
                            singleLine = true, modifier = Modifier.fillMaxWidth(),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }))
                    }
                    if (narrow) Text("Recent projects", Modifier.padding(vertical = 6.dp), fontWeight = FontWeight.SemiBold)
                    HorizontalDivider(color = DarkTab)
                    if (liveSet) Text(if (canCue) "Tap a project to cue it on the next bar."
                        else if (!state.isPlaying) "Start playback to cue projects on the next bar."
                        else "Cueing is unavailable during recording or project preparation.",
                        Modifier.padding(vertical = 6.dp), color = TextDim, fontSize = 13.sp)
                    state.queuedProjectName?.let {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Next · $it", Modifier.weight(1f), color = PlayingTeal)
                            TextButton(onClick = actions.onCancelQueuedProject) { Text("Cancel cue") }
                        }
                    }
                    state.projectMessage?.let { Text(it, Modifier.padding(top = 5.dp), color = PlayingTeal, fontSize = 13.sp) }
                    val matches = remember(state.projects, query) { state.projects.filter { it.name.contains(query.trim(), true) } }
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(vertical = 10.dp)) {
                        items(matches, key = { it.name }) { project ->
                            ProjectRow(project, state.activeProjectName == project.name, state.queuedProjectName == project.name,
                                openEnabled = !liveSet || canCue, canCue = canCue, onTap = {
                                    if (liveSet) queue(project.name) else open(project.name)
                                }, onOpen = { open(project.name) }, onCue = { queue(project.name) },
                                onCopy = { draft = project.name; creatingBlank = false; naming = true }, onDelete = { delete = project.name })
                        }
                        if (matches.isEmpty()) item {
                            Text(if (!state.projectListReady) "Loading projects…" else if (state.projects.isEmpty()) "No saved projects yet." else "No matching projects.",
                                Modifier.padding(vertical = 8.dp), color = TextDim)
                        }
                        if (state.projectListReady && state.projects.isEmpty() && query.isBlank()) item {
                            Text("Start from a template", Modifier.padding(vertical = 8.dp), fontWeight = FontWeight.SemiBold)
                            StarterRow(Starter.NightDrive, canCreate, ::choose)
                            StarterRow(Starter.Arranger, canCreate, ::choose)
                        }
                    }
                }
            }
        }
    }
    if (newProject) AlertDialog(onDismissRequest = { newProject = false }, title = { Text("New project") },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) { Starter.entries.forEach { StarterRow(it, canCreate, ::choose) } } },
        confirmButton = { TextButton(onClick = { newProject = false }) { Text("Cancel") } })
    confirmStarter?.let { choice -> ProjectConfirmation("Open ${choice.title}?", "Opening it discards your unsaved edits.",
        "Discard and open", { confirmStarter = null }) { start(choice) } }
    load?.let { ProjectConfirmation("Load $it?", "Loading this project discards your unsaved edits.",
        "Discard and load", { load = null }) { actions.onProjectLoad(it) } }
    cue?.let { ProjectConfirmation("Cue $it?", "The next project replaces your unsaved edits on the next bar.",
        "Cue project", { cue = null }) { actions.onQueueProject(it) } }
    delete?.let { ProjectConfirmation("Delete $it?", "This removes the saved project from this device.",
        "Delete", { delete = null }) { actions.onProjectDelete(it) } }
}

@Composable
private fun ProjectConfirmation(title: String, message: String, action: String, dismiss: () -> Unit, confirm: () -> Unit) {
    AlertDialog(onDismissRequest = dismiss, title = { Text(title) }, text = { Text(message) },
        confirmButton = { TextButton(onClick = { dismiss(); confirm() }) { Text(action) } },
        dismissButton = { TextButton(onClick = dismiss) { Text("Cancel") } })
}

@Composable
private fun StarterRow(starter: Starter, enabled: Boolean, choose: (Starter) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(enabled = enabled, role = Role.Button) { choose(starter) }
        .padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        ProjectSleeve(starter.title, Modifier.size(40.dp))
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(starter.title, fontWeight = FontWeight.SemiBold)
            Text(starter.detail, color = TextDim, fontSize = 12.sp)
        }
    }
}

@Composable
private fun ProjectRow(project: ProjectMeta, current: Boolean, queued: Boolean, openEnabled: Boolean, canCue: Boolean,
    onTap: () -> Unit, onOpen: () -> Unit, onCue: () -> Unit, onCopy: () -> Unit, onDelete: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(6.dp)
    val metadata = listOfNotNull(project.bpm?.let { "${NumberFormat.getNumberInstance().format(it)} BPM" },
        project.key?.let(::pitchName), if (queued) "Queued" else if (current) "Current" else null).joinToString("  ·  ")
    val date = remember(project.lastModified) {
        val age = System.currentTimeMillis() - project.lastModified
        if (age in 0..59_999L) "Just now" else DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(project.lastModified))
    }
    Row(Modifier.fillMaxWidth().clip(shape).background(DarkPanel)
        .then(if (current || queued) Modifier.border(1.dp, if (queued) PlayingTeal else AccentAmber, shape) else Modifier),
        verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).clickable(enabled = openEnabled, role = Role.Button, onClick = onTap)
            .padding(start = 10.dp, top = 9.dp, bottom = 9.dp), verticalAlignment = Alignment.CenterVertically) {
            ProjectSleeve(project.name, Modifier.size(46.dp))
            Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                Text(project.name, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (metadata.isNotEmpty()) Text(metadata, color = TextDim, fontSize = 12.sp)
            }
            Text(date, color = TextDim, fontSize = 12.sp)
        }
        Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "Actions for ${project.name}") }
            DropdownMenu(menu, { menu = false }) {
                DropdownMenuItem(text = { Text("Open") }, onClick = { menu = false; onOpen() })
                if (canCue) DropdownMenuItem(text = { Text("Cue on next bar") }, onClick = { menu = false; onCue() })
                if (current) DropdownMenuItem(text = { Text("Save a copy") }, onClick = { menu = false; onCopy() })
                DropdownMenuItem(text = { Text("Delete") }, onClick = { menu = false; onDelete() })
            }
        }
    }
}

private val sleeveColors = listOf(Color(0xFFECA774), Color(0xFF75C6BC), Color(0xFFADA4E2), Color(0xFFF0C777), Color(0xFF91BBDC))

@Composable
private fun ProjectSleeve(name: String, modifier: Modifier) {
    val tint = sleeveColors[name.hashCode().mod(sleeveColors.size)]
    Canvas(modifier.clip(RoundedCornerShape(3.dp)).background(tint.copy(alpha = 0.85f))) {
        val unit = size.minDimension
        val center = Offset(unit * 0.57f, unit * 0.5f)
        drawCircle(DarkBg, unit * 0.43f, center)
        for (ring in 2..4) drawCircle(tint.copy(alpha = 0.36f), unit * ring * 0.09f, center, style = Stroke(unit * 0.012f))
        drawCircle(tint, unit * 0.13f, center)
        drawCircle(DarkBg, unit * 0.03f, center)
    }
}

@Composable
private fun RecordingsList(state: PlayRxState, actions: PlayRxActions) {
    LazyColumn(contentPadding = PaddingValues(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        state.projectMessage?.let { message -> item { Text(message, color = TextDim, fontSize = 13.sp) } }
        if (state.masterCaptureFull) item { Text("Master capture reached its 5-minute limit.", color = AccentAmber) }
        if (state.recordings.isEmpty()) item {
            Text("No recordings yet. Choose Rec → Master Audio to record a WAV.", color = TextDim)
        }
        items(state.recordings, key = { it }) { file ->
            Row(Modifier.fillMaxWidth().background(DarkPanel).padding(start = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(file, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (!file.endsWith(".zip")) TextButton(onClick = { actions.onRecordingPreview(file) }) {
                    Text(if (state.audioPreviewId == file) "Stop take" else "Play take")
                }
                TextButton(onClick = { actions.onRecordingShare(file) }) { Text("Share") }
            }
        }
    }
}
