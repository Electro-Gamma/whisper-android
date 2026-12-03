package com.whispercppdemo.ui.library

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.google.accompanist.permissions.ExperimentalPermissionsApi
import com.google.accompanist.permissions.isGranted
import com.google.accompanist.permissions.rememberPermissionState
import com.whispercppdemo.data.Kind
import com.whispercppdemo.export.Exporter
import com.whispercppdemo.jobs.JobStatus
import com.whispercppdemo.jobs.TranscriptionJob
import com.whispercppdemo.ui.main.AppTab
import com.whispercppdemo.ui.main.ChoiceChip
import com.whispercppdemo.ui.main.LabeledSwitch
import com.whispercppdemo.ui.main.MainScreenViewModel
import com.whispercppdemo.ui.main.MicButton
import com.whispercppdemo.ui.main.Panel
import com.whispercppdemo.ui.main.Pill
import com.whispercppdemo.ui.main.SectionTitle
import com.whispercppdemo.ui.theme.Amber
import com.whispercppdemo.ui.theme.Coral
import com.whispercppdemo.ui.theme.Emerald

@Composable
fun NoticeBanner(library: LibraryViewModel) {
    val notice = library.notice ?: return
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = notice,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = { library.notice = null }) { Text("OK") }
        }
    }
}

@OptIn(ExperimentalPermissionsApi::class)
@Composable
fun FilesTab(main: MainScreenViewModel, library: LibraryViewModel) {
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val recorder = library.recorder
    val jobs = library.jobs

    val micPermission = rememberPermissionState(Manifest.permission.RECORD_AUDIO) { granted ->
        if (granted) {
            library.startRecording()
        }
    }
    var askedNotifications by rememberSaveable { mutableStateOf(false) }
    val startAfterNotificationPrompt = {
        if (micPermission.status.isGranted) {
            library.startRecording()
        } else {
            micPermission.launchPermissionRequest()
        }
    }
    val notificationLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { _ ->
        startAfterNotificationPrompt()
    }
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        library.addFiles(uris)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        NoticeBanner(library)

        // ---------------------------------------------------------------- record
        Panel {
            SectionTitle("Record")
            Spacer(modifier = Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ChoiceChip("Voice note", library.recordKind == Kind.NOTE, !recorder.isRecording) { library.recordKind = Kind.NOTE }
                ChoiceChip("Meeting", library.recordKind == Kind.MEETING, !recorder.isRecording) { library.recordKind = Kind.MEETING }
            }
            Spacer(modifier = Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (recorder.isRecording) Exporter.formatClock(recorder.elapsedMs) else "Ready",
                        style = MaterialTheme.typography.headlineSmall,
                        color = if (recorder.isRecording) scheme.error else scheme.onSurface
                    )
                    Text(
                        text = if (recorder.isRecording) {
                            "Recording continues with the screen off"
                        } else if (main.liveActive) {
                            "Stop live transcription first"
                        } else {
                            "Transcribed automatically when you stop"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant
                    )
                }
                MicButton(
                    active = recorder.isRecording,
                    enabled = recorder.isRecording || !main.liveActive,
                    onClick = {
                        if (recorder.isRecording) {
                            library.stopRecording()
                        } else {
                            val needsNotificationPrompt = Build.VERSION.SDK_INT >= 33 && !askedNotifications &&
                                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                            if (needsNotificationPrompt) {
                                askedNotifications = true
                                notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                startAfterNotificationPrompt()
                            }
                        }
                    }
                )
            }
            if (recorder.isRecording) {
                Spacer(modifier = Modifier.height(10.dp))
                LinearProgressIndicator(
                    progress = recorder.level,
                    modifier = Modifier.fillMaxWidth(),
                    color = scheme.error,
                    trackColor = scheme.surfaceVariant
                )
            }
        }

        // ---------------------------------------------------------------- import
        Panel {
            SectionTitle("Transcribe audio files")
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Pick one or many audio or video files. You can also share audio to Whisper Live from WhatsApp, " +
                    "your file manager or a voice recorder: choose Whisper Live in the Share menu.",
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(10.dp))
            OutlinedButton(onClick = { filePicker.launch(arrayOf("audio/*", "video/*", "application/ogg")) }) {
                Text("Select audio files...")
            }
            Spacer(modifier = Modifier.height(6.dp))
            LabeledSwitch(
                label = "Keep a copy of the audio for playback",
                checked = library.keepAudio,
                enabled = true,
                onChange = { library.updateKeepAudio(it) }
            )
        }

        // ---------------------------------------------------------------- queue
        val list = jobs.jobs
        if (list.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Queue",
                    style = MaterialTheme.typography.titleMedium,
                    color = scheme.onBackground
                )
                Row {
                    if (list.count { it.status == JobStatus.DONE } > 1) {
                        TextButton(onClick = {
                            val all = list.filter { it.status == JobStatus.DONE }
                                .joinToString("\n\n") { it.title + "\n" + it.resultText }
                            clipboard.setText(AnnotatedString(all))
                            library.notice = "Copied all results"
                        }) { Text("Copy all") }
                    }
                    TextButton(
                        onClick = { jobs.clearFinished() },
                        enabled = list.any { it.status == JobStatus.DONE || it.status == JobStatus.FAILED }
                    ) { Text("Clear finished") }
                }
            }
            list.forEach { job -> JobCard(job, main, library) }
        }
        Spacer(modifier = Modifier.height(12.dp))
    }
}

@Composable
private fun JobCard(job: TranscriptionJob, main: MainScreenViewModel, library: LibraryViewModel) {
    val scheme = MaterialTheme.colorScheme
    val clipboard = LocalClipboardManager.current
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = job.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = job.kind.label,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant
                )
            }
            when (job.status) {
                JobStatus.COPYING -> Pill("Copying", Amber)
                JobStatus.WAITING -> Pill("Waiting", Amber)
                JobStatus.RUNNING -> Pill(
                    if (job.progress >= 0f) "Transcribing " + (job.progress * 100).toInt() + "%" else "Transcribing",
                    scheme.primary
                )
                JobStatus.DONE -> Pill("Done", Emerald)
                JobStatus.FAILED -> Pill("Failed", Coral)
            }
        }
        if (job.status == JobStatus.RUNNING) {
            Spacer(modifier = Modifier.height(8.dp))
            if (job.progress >= 0f) {
                LinearProgressIndicator(progress = job.progress, modifier = Modifier.fillMaxWidth())
            } else {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        }
        val error = job.error
        if (job.status == JobStatus.FAILED && error != null) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(text = error, style = MaterialTheme.typography.bodySmall, color = scheme.error)
        }
        if (job.status == JobStatus.DONE) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = job.resultText,
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurface,
                maxLines = 6,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (job.status == JobStatus.DONE) {
                Button(onClick = { clipboard.setText(AnnotatedString(job.resultText)); library.notice = "Copied" }) { Text("Copy") }
                val id = job.resultId
                if (id != null) {
                    OutlinedButton(onClick = {
                        library.open(id)
                        main.currentTab = AppTab.HISTORY
                    }) { Text("Open") }
                }
            }
            if (job.status == JobStatus.FAILED) {
                Button(onClick = { library.jobs.retry(job) }) { Text("Retry") }
            }
            TextButton(onClick = { library.jobs.cancelOrRemove(job) }) {
                Text(
                    if (job.status == JobStatus.RUNNING) "Cancel" else "Remove",
                    color = scheme.onSurfaceVariant
                )
            }
        }
    }
}
