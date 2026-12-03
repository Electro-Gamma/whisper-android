package com.whispercppdemo.ui.library

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.whispercppdemo.data.Kind
import com.whispercppdemo.data.Transcript
import com.whispercppdemo.data.TranscriptSummary
import com.whispercppdemo.export.ExportFormat
import com.whispercppdemo.export.Exporter
import com.whispercppdemo.text.Correction
import com.whispercppdemo.ui.main.ChoiceChip
import com.whispercppdemo.ui.main.Panel
import com.whispercppdemo.ui.main.Pill
import com.whispercppdemo.ui.main.prettyModelName
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun dateText(ms: Long): String = SimpleDateFormat("d MMM yyyy, HH:mm", Locale.getDefault()).format(Date(ms))

@Composable
fun HistoryTab(library: LibraryViewModel, finishedCounter: Int) {
    LaunchedEffect(library.query, library.kindFilter, finishedCounter) {
        library.refreshHistory()
        library.reloadSelected()
    }
    val open = library.selected
    if (open == null) {
        HistoryList(library)
    } else {
        HistoryDetail(library, open)
    }
}

@Composable
private fun HistoryList(library: LibraryViewModel) {
    val scheme = MaterialTheme.colorScheme
    val exportAll = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
        if (uri != null) {
            library.exportAllJson(uri)
        }
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        NoticeBanner(library)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = library.query,
                onValueChange = { library.query = it },
                modifier = Modifier.weight(1f),
                label = { Text("Search transcripts") },
                singleLine = true
            )
            OutlinedButton(
                onClick = { exportAll.launch("whisper-live-history.json") },
                enabled = library.history.isNotEmpty()
            ) { Text("Export all") }
        }
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ChoiceChip("All", library.kindFilter == null, true) { library.kindFilter = null }
            Kind.values().forEach { kind ->
                ChoiceChip(kind.label, library.kindFilter == kind, true) { library.kindFilter = kind }
            }
        }
        if (library.history.isEmpty()) {
            Text(
                text = if (library.query.isNotBlank() || library.kindFilter != null) {
                    "Nothing matches."
                } else {
                    "Nothing here yet. Live sessions, recordings and transcribed files are saved here automatically."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 12.dp)
            )
        }
        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(library.history, key = { it.id }) { item ->
                HistoryRow(item) { library.open(item.id) }
            }
        }
    }
}

@Composable
private fun HistoryRow(item: TranscriptSummary, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Panel(modifier = Modifier.clickable { onClick() }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = item.title,
                style = MaterialTheme.typography.titleSmall,
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Pill(item.kind.label, scheme.secondary)
        }
        Text(
            text = dateText(item.createdAt) + if (item.durationMs > 0) "  -  " + Exporter.formatClock(item.durationMs) else "",
            style = MaterialTheme.typography.bodySmall,
            color = scheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = item.snippet,
            style = MaterialTheme.typography.bodyMedium,
            color = scheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun HistoryDetail(library: LibraryViewModel, t: Transcript) {
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current

    var showTimestamps by remember(t.id) { mutableStateOf(false) }
    var editText by remember(t.id, t.text) { mutableStateOf(t.text) }
    var showRename by remember { mutableStateOf(false) }
    var renameText by remember { mutableStateOf("") }
    var showExport by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var pendingExport by remember { mutableStateOf<String?>(null) }
    val createDocument = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
        val content = pendingExport
        if (uri != null && content != null) {
            library.writeExport(uri, content)
        }
        pendingExport = null
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        NoticeBanner(library)
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { library.close() }) { Text("< History") }
            Spacer(modifier = Modifier.weight(1f))
            TextButton(onClick = {
                renameText = t.title
                showRename = true
            }) { Text("Rename") }
        }
        Panel {
            Text(text = t.title, style = MaterialTheme.typography.titleMedium, color = scheme.onSurface)
            Spacer(modifier = Modifier.height(4.dp))
            val facts = ArrayList<String>()
            facts.add(dateText(t.createdAt))
            if (t.durationMs > 0) facts.add(Exporter.formatClock(t.durationMs))
            if (t.model.isNotEmpty()) facts.add(prettyModelName(t.model))
            if (t.language.isNotEmpty()) facts.add(t.language)
            Text(text = facts.joinToString("  -  "), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            Spacer(modifier = Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Pill(t.kind.label, scheme.secondary)
                if (t.edited) Pill("Edited", scheme.tertiary)
            }
            if (t.audioPath != null) {
                Spacer(modifier = Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (library.isPlaying) {
                        Button(onClick = { library.stopPlayback() }) { Text("Stop") }
                    } else {
                        Button(onClick = { library.play(0) }) { Text("Play audio") }
                    }
                    if (library.isPlaying) {
                        Text(text = Exporter.formatClock(library.playPositionMs), color = scheme.primary)
                    }
                }
            }
        }

        if (library.editing) {
            Panel {
                OutlinedTextField(
                    value = editText,
                    onValueChange = { editText = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(240.dp),
                    label = { Text("Transcript") }
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { library.saveEdit(editText) }) { Text("Save") }
                    TextButton(onClick = {
                        editText = t.text
                        library.editing = false
                    }) { Text("Cancel") }
                }
                if (t.segments.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "The timestamped view and subtitle exports keep the original wording.",
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant
                    )
                }
            }
        } else {
            if (t.segments.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ChoiceChip("Text", !showTimestamps, true) { showTimestamps = false }
                    ChoiceChip("Timestamps", showTimestamps, true) { showTimestamps = true }
                }
            }
            Panel {
                if (showTimestamps && t.segments.isNotEmpty()) {
                    t.segments.forEach { seg ->
                        val playingNow = library.isPlaying && library.playPositionMs >= seg.startMs && library.playPositionMs < seg.endMs
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(enabled = t.audioPath != null) { library.play(seg.startMs) }
                                .padding(vertical = 5.dp)
                        ) {
                            Text(
                                text = Exporter.formatClock(seg.startMs),
                                style = MaterialTheme.typography.labelLarge,
                                color = scheme.primary,
                                modifier = Modifier.padding(end = 10.dp)
                            )
                            Text(
                                text = seg.text,
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (playingNow) scheme.primary else scheme.onSurface,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                    if (t.audioPath != null) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Tap a line to play the audio from there.",
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant
                        )
                    }
                } else {
                    SelectionContainer {
                        Text(text = t.text, style = MaterialTheme.typography.bodyLarge, color = scheme.onSurface)
                    }
                }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(
                onClick = {
                    editText = t.text
                    library.editing = true
                },
                enabled = !library.editing,
                modifier = Modifier.weight(1f)
            ) { Text("Edit") }
            OutlinedButton(
                onClick = {
                    clipboard.setText(AnnotatedString(t.text))
                    library.notice = "Copied"
                },
                modifier = Modifier.weight(1f)
            ) { Text("Copy") }
            OutlinedButton(
                onClick = {
                    val send = Intent(Intent.ACTION_SEND).setType("text/plain")
                        .putExtra(Intent.EXTRA_SUBJECT, t.title).putExtra(Intent.EXTRA_TEXT, t.text)
                    context.startActivity(Intent.createChooser(send, "Share transcript"))
                },
                modifier = Modifier.weight(1f)
            ) { Text("Share") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(onClick = { showExport = true }, modifier = Modifier.weight(1f)) { Text("Export...") }
            if (t.audioPath != null) {
                OutlinedButton(onClick = { library.retranscribe() }, modifier = Modifier.weight(1f)) { Text("Transcribe again") }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            if (t.audioPath != null) {
                TextButton(onClick = { library.deleteAudio() }, modifier = Modifier.weight(1f)) {
                    Text("Delete audio", color = scheme.onSurfaceVariant)
                }
            }
            TextButton(onClick = { confirmDelete = true }, modifier = Modifier.weight(1f)) {
                Text("Delete", color = scheme.error)
            }
        }
        Spacer(modifier = Modifier.height(12.dp))
    }

    if (showRename) {
        AlertDialog(
            onDismissRequest = { showRename = false },
            title = { Text("Rename") },
            text = {
                OutlinedTextField(value = renameText, onValueChange = { renameText = it }, singleLine = true)
            },
            confirmButton = {
                TextButton(onClick = {
                    library.rename(renameText)
                    showRename = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showRename = false }) { Text("Cancel") } }
        )
    }

    if (showExport) {
        AlertDialog(
            onDismissRequest = { showExport = false },
            title = { Text("Export as") },
            text = {
                Column {
                    ExportFormat.values().forEach { format ->
                        val available = !format.needsSegments || t.segments.isNotEmpty()
                        TextButton(
                            enabled = available,
                            onClick = {
                                pendingExport = library.exportText(format)
                                showExport = false
                                val safe = t.title.replace(Regex("[^A-Za-z0-9._ -]"), "_").trim().ifEmpty { "transcript" }
                                createDocument.launch(safe + "." + format.extension)
                            }
                        ) {
                            Text(format.label + if (available) "" else " - needs timestamps")
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showExport = false }) { Text("Close") } }
        )
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete transcript?") },
            text = { Text("\"" + t.title + "\" and its stored audio will be deleted from this phone.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    library.deleteSelected()
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } }
        )
    }

    if (library.pendingCorrections.isNotEmpty()) {
        CorrectionsDialog(library, library.pendingCorrections)
    }
}

@Composable
private fun CorrectionsDialog(library: LibraryViewModel, found: List<Correction>) {
    var chosen by remember(found) { mutableStateOf(found.toSet()) }
    AlertDialog(
        onDismissRequest = { library.dismissCorrections() },
        title = { Text("Learn from your edits?") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    text = "These words were changed. Add them to your dictionary so they come out right next time.",
                    style = MaterialTheme.typography.bodySmall
                )
                Spacer(modifier = Modifier.height(8.dp))
                found.forEach { c ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = c in chosen,
                            onCheckedChange = { on -> chosen = if (on) chosen + c else chosen - c }
                        )
                        Text("\"" + c.from + "\"  ->  \"" + c.to + "\"")
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { library.learnCorrections(found.filter { it in chosen }) }) { Text("Add to dictionary") }
        },
        dismissButton = { TextButton(onClick = { library.dismissCorrections() }) { Text("Skip") } }
    )
}
