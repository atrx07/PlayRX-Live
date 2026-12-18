package com.playrx.live.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.playrx.live.audio.*

private data class Entry(val id: String, val name: String, val detail: String, val file: Boolean)
private val entryOrder = compareBy<Entry> { it.file }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }

private fun PlayRxState.entries(search: Boolean): List<Entry> {
    val rows = mutableListOf<Entry>()
    val folders = sampleFolders.associateBy { it.id }
    if (!search) {
        val childCounts = sampleFolders.groupingBy { it.parentId }.eachCount()
        val fileCounts = samples.groupingBy { it.folderId }.eachCount()
        for (folder in sampleFolders.filter { it.parentId == sampleFolder }) {
            val total = (childCounts[folder.id] ?: 0) + (fileCounts[folder.id] ?: 0)
            rows += Entry(folder.id, folder.name, if (total == 1) "1 item" else "$total items", false)
        }
    }
    val query = samplesSearch.trim()
    for (sample in samples) {
        if (search) {
            if (!sample.name.contains(query, ignoreCase = true)) continue
            if (samplesCategory != "All" && samplesCategory != sample.category.name) continue
        } else if (sample.folderId != sampleFolder) continue
        val detail = buildList {
            add("%.1f s".format(sample.durationSeconds))
            sample.originalBpm?.let { add("${bpmText(it)} BPM") }
            sample.originalKeyMidi?.let { add(pitchName(it) + if (sample.originalKeyMode == KeyMode.MINOR) "m" else "") }
            if (search) add(folders[sample.folderId]?.name ?: "Library")
        }
        rows += Entry(sample.id, sample.name, detail.joinToString("  ·  "), true)
    }
    return rows.sortedWith(entryOrder)
}

@Composable
internal fun SamplesPanel(state: PlayRxState, actions: PlayRxActions) {
    val parent = state.sampleFolder
    val clip = state.sampleClipboard
    val busy = state.sampleImportInProgress || state.sampleAssignInProgress
    var search by remember(parent) { mutableStateOf(state.samplesSearch.isNotEmpty() || state.samplesCategory != "All") }
    var selecting by remember(parent) { mutableStateOf(false) }
    var selection by remember(parent) { mutableStateOf(emptySet<String>()) }
    var naming by remember { mutableStateOf<Entry?>(null) }
    var deleting by remember { mutableStateOf(emptySet<String>()) }
    val rows = remember(state.samples, state.sampleFolders, parent, search, state.samplesSearch, state.samplesCategory) {
        state.entries(search)
    }
    fun select(ids: Set<String>) {
        selecting = true
        selection = ids
    }
    fun finishSelection() {
        selecting = false
        selection = emptySet()
    }
    fun stage(ids: Set<String>, cut: Boolean) {
        actions.onSampleClipboard(SampleClipboard(ids, cut))
        finishSelection()
        search = false
    }
    fun back() {
        when {
            selecting -> finishSelection()
            search -> { search = false; actions.onBrowseFolder(parent) }
            parent.isNotEmpty() -> actions.onBrowseFolder(state.sampleFolders.find { it.id == parent }?.parentId.orEmpty())
            else -> actions.onPanelSelect(null)
        }
    }
    BackHandler(selecting || search || parent.isNotEmpty()) { back() }
    // Keep prompts in the tool pane so the pad grid stays visible on small screens.
    naming?.let { entry ->
        NameForm(entry, state, { naming = null }) { name ->
            naming = null
            search = false
            actions.onLibraryEdit(if (entry.id.isEmpty()) LibraryEdit.NewFolder(parent, name) else LibraryEdit.Rename(entry.id, name))
        }
        return
    }
    if (deleting.isNotEmpty()) {
        val total = remember(deleting) { SampleLibrary(state.samples, state.sampleFolders).subtree(deleting).size }
        BackHandler { deleting = emptySet() }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(if (total == 1) "Delete 1 item?" else "Delete $total items?", style = MaterialTheme.typography.titleMedium)
            Text("This removes the selection and all its contents from PlayRX. Pads and saved projects using these files will lose their samples.",
                color = TextDim, style = MaterialTheme.typography.bodyMedium)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { deleting = emptySet() }) { Text("Cancel") }
                TextButton(onClick = {
                    actions.onLibraryEdit(LibraryEdit.Delete(deleting))
                    deleting = emptySet()
                    finishSelection()
                }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            }
        }
        return
    }
    Row(Modifier.fillMaxWidth().height(48.dp), verticalAlignment = Alignment.CenterVertically) {
        when {
            selecting -> {
                IconButton(onClick = ::finishSelection) { Icon(Icons.Default.Close, "Cancel selection") }
                Text("${selection.size} selected", Modifier.weight(1f), color = PlayingTeal, fontSize = 14.sp)
                TextButton(onClick = {
                    select(if (selection.size == rows.size) emptySet() else rows.mapTo(mutableSetOf()) { it.id })
                }) { Text(if (selection.size == rows.size) "None" else "All", color = TextMain) }
                Options("Selection options") { close ->
                    val enabled = selection.isNotEmpty() && !busy
                    Option("Copy", enabled) { close(); stage(selection, false) }
                    Option("Cut", enabled) { close(); stage(selection, true) }
                    Option("Delete", enabled) { close(); deleting = selection }
                }
            }
            search -> {
                IconButton(onClick = ::back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Close search") }
                BasicTextField(
                    state.samplesSearch, actions.onSamplesSearch, Modifier.weight(1f),
                    textStyle = TextStyle(color = TextMain, fontSize = 14.sp), singleLine = true,
                    cursorBrush = SolidColor(PlayingTeal),
                    decorationBox = { field ->
                        if (state.samplesSearch.isEmpty()) Text("Search all samples", color = TextDim, fontSize = 13.sp)
                        field()
                    },
                )
                var filter by remember { mutableStateOf(false) }
                Box {
                    TextButton(onClick = { filter = true }) { Text("${state.samplesCategory} ▾", color = PlayingTeal) }
                    DropdownMenu(filter, { filter = false }) {
                        val suggested = SampleStore.categoryForColumn(SampleBank.columnOf(state.selectedPad))
                        Option("For ${state.padNames[state.selectedPad]} · ${suggested.name}") {
                            filter = false
                            actions.onSamplesCategory(suggested.name)
                        }
                        for (category in listOf("All") + SampleCategory.entries.map { it.name }) {
                            Option(category) { filter = false; actions.onSamplesCategory(category) }
                        }
                    }
                }
            }
            else -> {
                Text("Samples", Modifier.weight(1f).padding(start = 14.dp), color = TextMain, fontSize = 17.sp,
                    fontWeight = FontWeight.Bold, maxLines = 1)
                IconButton(onClick = { search = true }) { Icon(Icons.Default.Search, "Search samples", tint = TextDim) }
                Options("Sample options") { close ->
                    Option("Import samples", !busy) { close(); actions.onLibraryImport() }
                    Option("New folder", !busy) { close(); naming = Entry("", "", "", false) }
                    Option("Select", !busy && rows.isNotEmpty()) { close(); select(emptySet()) }
                    if (clip != null) Option("Paste here", !busy) { close(); actions.onLibraryEdit(LibraryEdit.Paste(parent, clip)) }
                }
                IconButton(onClick = { actions.onPanelSelect(null) }) { Icon(Icons.Default.Close, "Close samples", tint = TextDim) }
            }
        }
    }
    if (!search) Breadcrumbs(state, actions)
    if (clip != null && !selecting && !search) {
        Row(Modifier.fillMaxWidth().background(PlayingTeal.copy(alpha = .10f)), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { actions.onSampleClipboard(null) }, enabled = !busy) { Icon(Icons.Default.Close, "Clear clipboard") }
            Text(if (clip.cut) "Move ${clip.ids.size}" else "Copy ${clip.ids.size}", Modifier.weight(1f), fontSize = 13.sp)
            TextButton(enabled = !busy, onClick = { actions.onLibraryEdit(LibraryEdit.Paste(parent, clip)) }) {
                Text("Paste here", color = PlayingTeal)
            }
        }
    }
    HorizontalDivider(color = DarkTab)
    key(parent, search, state.samplesSearch, state.samplesCategory) {
        val scroll = rememberLazyListState()
        LaunchedEffect(busy, state.sampleImportError, state.sampleImportMessage) {
            if (state.sampleImportError != null || state.sampleImportMessage != null) scroll.scrollToItem(0)
        }
        LazyColumn(Modifier.fillMaxSize(), state = scroll) {
            if (busy || state.sampleImportMessage != null || state.sampleImportError != null) item {
                Box(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) { SampleImportFeedback(state) }
            }
            if (rows.isEmpty()) item {
                Column(Modifier.fillMaxWidth().padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(if (search) "No matching samples" else "This folder is empty", color = TextDim, fontSize = 14.sp)
                    if (!search && clip == null) TextButton(onClick = actions.onLibraryImport, enabled = !busy) {
                        Text("Import samples", color = PlayingTeal)
                    }
                }
            }
            items(rows, key = { it.id }) { row ->
                val ids = setOf(row.id)
                val checked = row.id in selection
                val preview = state.audioPreviewId == row.id
                fun open() {
                    if (selecting) select(if (checked) selection - row.id else selection + row.id)
                    else if (!row.file) actions.onBrowseFolder(row.id)
                    else if (!busy) actions.onOpenSampleSetup(row.id)
                }
                BrowserRow(row, selecting, checked, preview, ::open, { select(ids) }, { actions.onSamplePreview(row.id) }) {
                    Options("Options for ${row.name}") { close ->
                        if (row.file) Option("Assign to ${state.padNames[state.selectedPad]}", !busy) { close(); open() }
                        Option("Select", !busy) { close(); select(ids) }
                        Option("Rename", !busy) { close(); naming = row }
                        Option("Copy", !busy) { close(); stage(ids, false) }
                        Option("Cut", !busy) { close(); stage(ids, true) }
                        Option("Delete", !busy) { close(); deleting = ids }
                    }
                }
            }
        }
    }
}

@Composable
private fun Breadcrumbs(state: PlayRxState, actions: PlayRxActions) {
    val path = remember(state.sampleFolders, state.sampleFolder) {
        val folders = state.sampleFolders.associateBy { it.id }
        val result = mutableListOf<SampleFolder>()
        var folder = folders[state.sampleFolder]
        while (folder != null && folder !in result) {
            result += folder
            folder = folders[folder.parentId]
        }
        result += SampleFolder("", "Library")
        result.reversed()
    }
    val scroll = rememberScrollState()
    LaunchedEffect(path, scroll.maxValue) { scroll.scrollTo(scroll.maxValue) }
    Row(Modifier.fillMaxWidth().background(DarkBg.copy(alpha = .6f)).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).horizontalScroll(scroll), verticalAlignment = Alignment.CenterVertically) {
            for (folder in path) {
                if (folder.id.isNotEmpty()) Text("›", fontSize = 16.sp, color = TextDim)
                Text(folder.name, Modifier.clickable { actions.onBrowseFolder(folder.id) }.padding(horizontal = 7.dp, vertical = 12.dp),
                    fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                    color = if (folder.id == state.sampleFolder) PlayingTeal else TextDim)
            }
        }
        PadSelector(state, state.selectedPad, prefix = "Pad  ", onSelect = actions.onPadSelect)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BrowserRow(
    row: Entry, selecting: Boolean, checked: Boolean, preview: Boolean,
    open: () -> Unit, select: () -> Unit, play: () -> Unit, menu: @Composable () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().background(if (checked || preview) PlayingTeal.copy(alpha = .09f) else Color.Transparent)
            .combinedClickable(onClick = open, onLongClick = if (selecting) null else select)
            .semantics { if (selecting) selected = checked }.heightIn(min = 56.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
            when {
                selecting -> Checkbox(checked, onCheckedChange = null, colors = CheckboxDefaults.colors(checkedColor = PlayingTeal))
                !row.file -> ToolIcon("SAMPLES", AccentAmber)
                else -> IconButton(onClick = play) {
                    Box(Modifier.size(32.dp).background(if (preview) PlayingTeal else DarkTab, CircleShape),
                        contentAlignment = Alignment.Center) {
                        if (preview) Box(Modifier.size(11.dp).background(DarkBg)
                            .semantics { contentDescription = "Stop preview" })
                        else Icon(Icons.Default.PlayArrow, "Preview ${row.name}", Modifier.size(20.dp), tint = PlayingTeal)
                    }
                }
            }
        }
        Column(Modifier.weight(1f).padding(start = 4.dp, top = 5.dp, bottom = 5.dp)) {
            Text(row.name, color = if (preview) PlayingTeal else TextMain, fontWeight = FontWeight.SemiBold,
                fontSize = 14.sp, lineHeight = 19.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(row.detail, color = TextDim, fontSize = 12.sp, lineHeight = 17.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (!selecting) menu()
    }
    HorizontalDivider(Modifier.padding(start = 52.dp), color = DarkTab)
}

@Composable
private fun Options(label: String, content: @Composable (close: () -> Unit) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }) { Icon(Icons.Default.MoreVert, label, tint = TextDim) }
        DropdownMenu(expanded, { expanded = false }, containerColor = DarkTab) {
            content { expanded = false }
        }
    }
}

@Composable
private fun Option(label: String, enabled: Boolean = true, click: () -> Unit) {
    DropdownMenuItem(text = { Text(label) }, enabled = enabled, onClick = click)
}

@Composable
private fun NameForm(entry: Entry, state: PlayRxState, dismiss: () -> Unit, save: (String) -> Unit) {
    var value by remember { mutableStateOf(entry.name) }
    var error by remember { mutableStateOf<String?>(null) }
    val create = entry.id.isEmpty()
    fun submit() {
        val library = SampleLibrary(state.samples, state.sampleFolders)
        val parent = library.byId[entry.id]?.folderId
            ?: state.sampleFolders.find { it.id == entry.id }?.parentId ?: state.sampleFolder
        try {
            library.validName(value, parent, entry.id)
        } catch (e: IllegalArgumentException) {
            error = e.message
            return
        }
        save(value.trim())
    }
    BackHandler(onBack = dismiss)
    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(if (create) "New folder" else "Rename", style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(value, { value = it; error = null }, Modifier.fillMaxWidth(), singleLine = true,
            label = { Text(if (entry.file) "Sample name" else "Folder name") }, isError = error != null,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { submit() }))
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = dismiss) { Text("Cancel") }
            ConsoleButton(if (create) "Create" else "Save", Modifier.width(90.dp),
                highlighted = true, enabled = value.isNotBlank(), onClick = ::submit)
        }
    }
}
