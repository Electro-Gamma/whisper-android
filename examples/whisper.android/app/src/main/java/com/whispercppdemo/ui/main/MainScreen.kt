package com.whispercppdemo.ui.main

import android.Manifest
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.google.accompanist.permissions.ExperimentalPermissionsApi
import com.google.accompanist.permissions.isGranted
import com.google.accompanist.permissions.rememberPermissionState
import com.whispercppdemo.ui.library.DictationTab
import com.whispercppdemo.ui.library.FilesTab
import com.whispercppdemo.ui.library.HistoryTab
import com.whispercppdemo.ui.library.LibraryViewModel
import com.whispercppdemo.ui.theme.Amber

@Composable
fun MainScreen(viewModel: MainScreenViewModel, library: LibraryViewModel) {
    val tab = viewModel.currentTab
    Scaffold(containerColor = MaterialTheme.colorScheme.background) { innerPadding ->
        Column(
            modifier = Modifier
                .padding(innerPadding)
                .fillMaxSize()
        ) {
            Header(viewModel)
            AppTabBar(listOf("Live", "Files", "History", "Dictation", "Models", "Monitor", "Log"), tab) { viewModel.currentTab = it }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                when (tab) {
                    AppTab.LIVE -> LiveTab(viewModel, library, onOpenModels = { viewModel.currentTab = AppTab.MODELS })
                    AppTab.FILES -> FilesTab(viewModel, library)
                    AppTab.HISTORY -> HistoryTab(library, library.jobs.finishedCounter)
                    AppTab.DICTATION -> DictationTab(library)
                    AppTab.MODELS -> ModelsTab(viewModel)
                    AppTab.MONITOR -> MonitorTab(viewModel)
                    else -> LogTab(viewModel)
                }
            }
        }
    }
}

@Composable
private fun Header(viewModel: MainScreenViewModel) {
    val scheme = MaterialTheme.colorScheme
    val stats = viewModel.stats
    val loading = viewModel.loadingModel
    val loaded = viewModel.loadedModel
    val subtitle = when {
        loading != null -> "Loading " + prettyModelName(loading) + "..."
        loaded != null -> "Model: " + prettyModelName(loaded)
        else -> "No model loaded"
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "Whisper Live",
                style = MaterialTheme.typography.headlineSmall,
                color = scheme.onBackground
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (stats != null) {
            Column(horizontalAlignment = Alignment.End) {
                Pill("CPU " + stats.cpuPercent.toInt() + "%", usageColor(stats.cpuPercent / stats.cores))
                Spacer(modifier = Modifier.height(4.dp))
                Pill("RAM " + stats.rssMb.toInt() + " MB", scheme.secondary)
            }
        }
    }
}

@OptIn(ExperimentalPermissionsApi::class)
@Composable
private fun LiveTab(viewModel: MainScreenViewModel, library: LibraryViewModel, onOpenModels: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val clipboard = LocalClipboardManager.current
    val micPermission = rememberPermissionState(Manifest.permission.RECORD_AUDIO) { granted ->
        if (granted) {
            viewModel.startLive()
        }
    }
    val transcriptScroll = rememberScrollState()
    val changeKey = viewModel.liveLines.size * 1000 + viewModel.livePartial.length
    LaunchedEffect(changeKey) {
        transcriptScroll.scrollTo(Int.MAX_VALUE)
    }
    val multilingual = viewModel.isMultilingual
    val hasText = viewModel.liveLines.isNotEmpty() || viewModel.livePartial.isNotEmpty()
    val modelReady = viewModel.loadedModel != null

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
            .padding(bottom = 12.dp)
    ) {
        // ---- transcript ----
        Surface(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            color = scheme.surface
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                if (!hasText) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = if (modelReady) {
                                "Tap the microphone and start talking.\nYour words appear here while you speak."
                            } else {
                                "Load a model to begin."
                            },
                            style = MaterialTheme.typography.bodyLarge,
                            color = scheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                        if (!modelReady) {
                            TextButton(onClick = onOpenModels) { Text("Open Models") }
                        }
                    }
                }
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(transcriptScroll)
                        .padding(16.dp)
                ) {
                    SelectionContainer {
                        Column {
                            viewModel.liveLines.forEach { line ->
                                Text(
                                    text = line,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = scheme.onSurface
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                            }
                            if (viewModel.livePartial.isNotEmpty()) {
                                Text(
                                    text = viewModel.livePartial,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = scheme.primary
                                )
                            }
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // ---- language + options ----
        Panel {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                LIVE_LANGUAGES.forEach { (code, label) ->
                    ChoiceChip(
                        label = label,
                        selected = if (multilingual) viewModel.language == code else code == "en",
                        enabled = multilingual && !viewModel.liveActive,
                        onClick = { viewModel.updateLanguage(code) }
                    )
                }
            }
            if (!multilingual) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "English-only model: language is fixed to English. Load a multilingual model (no \".en\") for other languages.",
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                LabeledSwitch(
                    label = "Translate to English",
                    checked = viewModel.translate && multilingual,
                    enabled = multilingual && !viewModel.liveActive,
                    onChange = { viewModel.updateTranslate(it) }
                )
                LabeledSwitch(
                    label = "Speed boost",
                    checked = viewModel.speedBoost,
                    enabled = !viewModel.liveActive,
                    onChange = { viewModel.updateSpeedBoost(it) }
                )
            }
            LabeledSwitch(
                label = "Save sessions to History",
                checked = library.autoSaveLive,
                enabled = !viewModel.liveActive,
                onChange = { library.updateAutoSaveLive(it) }
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        // ---- level meter + controls ----
        LevelBars(
            levels = viewModel.liveLevels,
            active = viewModel.liveActive,
            color = scheme.primary,
            modifier = Modifier
                .fillMaxWidth()
                .height(34.dp)
        )
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                OutlinedButton(
                    onClick = { viewModel.clearLive() },
                    enabled = !viewModel.liveActive && hasText
                ) { Text("Clear") }
            }
            MicButton(
                active = viewModel.liveActive,
                enabled = (viewModel.canTranscribe || viewModel.liveActive) && !viewModel.liveStopping,
                onClick = {
                    if (viewModel.liveActive) {
                        viewModel.stopLive()
                    } else if (micPermission.status.isGranted) {
                        viewModel.startLive()
                    } else {
                        micPermission.launchPermissionRequest()
                    }
                }
            )
            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                OutlinedButton(
                    onClick = {
                        val all = (viewModel.liveLines + viewModel.livePartial).filter { it.isNotEmpty() }
                        clipboard.setText(AnnotatedString(all.joinToString("\n")))
                    },
                    enabled = hasText
                ) { Text("Copy") }
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        val seconds = viewModel.liveAudioSec
        val millis = viewModel.liveInferMs
        val status = when {
            viewModel.loadingModel != null -> "Loading model..."
            !modelReady -> "No model loaded"
            viewModel.liveStopping -> "Finishing the last sentence..."
            viewModel.liveActive && millis > 0L && seconds > 0f ->
                "Listening - last pass " + formatNumber(millis / 1000f, 1) + " s for " +
                    formatNumber(seconds, 1) + " s of audio"
            viewModel.liveActive -> "Listening..."
            viewModel.liveBlockedReason != null -> viewModel.liveBlockedReason + " - live transcription is paused"
            else -> "Ready"
        }
        Text(
            text = status,
            modifier = Modifier.fillMaxWidth(),
            style = MaterialTheme.typography.bodySmall,
            color = if (viewModel.liveActive) scheme.primary else scheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        if (viewModel.liveActive && millis > 0L && seconds > 0f && millis / 1000f > seconds) {
            Text(
                text = "The model is slower than real time on this phone - try a smaller model (tiny / q5_1).",
                modifier = Modifier.fillMaxWidth(),
                style = MaterialTheme.typography.bodySmall,
                color = Amber,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun LogTab(viewModel: MainScreenViewModel) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
            .padding(bottom = 12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Activity log",
                style = MaterialTheme.typography.titleMedium,
                color = scheme.onBackground
            )
            TextButton(onClick = { viewModel.clearLog() }) { Text("Clear") }
        }
        Surface(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = scheme.surface
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(12.dp)
            ) {
                SelectionContainer {
                    Text(
                        text = viewModel.dataLog,
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Normal,
                        color = scheme.onSurface
                    )
                }
            }
        }
    }
}
